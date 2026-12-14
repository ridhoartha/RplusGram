package org.telegram.messenger.rplus;

import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import androidx.collection.LongSparseArray;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ChatObject;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;

public final class RPlusBroadcastManager {

    public interface Listener {
        void onBroadcastStateChanged(int account);
    }

    private static final long TARGET_DELAY_MS = 2000L;
    private static final int TARGET_JITTER_MS = 1500;
    private static final long SPAM_GUARD_MS = 24L * 60L * 60L * 1000L;
    private static final RPlusBroadcastManager[] INSTANCES = new RPlusBroadcastManager[UserConfig.MAX_ACCOUNT_COUNT];

    public static RPlusBroadcastManager getInstance(int account) {
        synchronized (RPlusBroadcastManager.class) {
            RPlusBroadcastManager result = INSTANCES[account];
            if (result == null) {
                result = new RPlusBroadcastManager(account);
                INSTANCES[account] = result;
            }
            return result;
        }
    }

    private final int currentAccount;
    private final ArrayList<Listener> listeners = new ArrayList<>();
    private final LinkedHashMap<String, Integer> failureReasons = new LinkedHashMap<>();
    private ArrayList<RPlusTarget> targets = new ArrayList<>();
    private ArrayList<TLRPC.MessageEntity> entities = new ArrayList<>();
    private boolean running;
    private boolean paused;
    private boolean cancelRequested;
    private boolean limitPaused;
    private boolean requestInFlight;
    private boolean nextScheduled;
    private int generation;
    private int mode;
    private int index;
    private int sent;
    private int failed;
    private int skipped;
    private long startedAt;
    private long finishedAt;
    private String text;
    private RPlusMedia media;
    private TLRPC.InputMedia inputMedia;
    private boolean preparingMedia;
    private String currentTarget;
    private String pauseReason;
    private int retryTargetIndex = -1;
    private long retryRandomId;
    private long requestStartedAt;
    private long lastSendDurationMs;
    private int completed;
    private String lastTargetName;
    private boolean lastTargetSuccess;
    private String lastFailureReason;
    private String nextTargetName;
    private final ArrayList<RPlusTargetResult> recentResults = new ArrayList<>();
    private static final int MAX_RECENT_RESULTS = 4;

    private final Handler watchdog = new Handler(Looper.getMainLooper());
    private final Runnable watchdogTick = new Runnable() {
        @Override
        public void run() {
            boolean inFlight;
            synchronized (RPlusBroadcastManager.this) {
                inFlight = running && requestInFlight;
            }
            if (!inFlight) {
                return;
            }
            // The request is queued but the MTProto connection is not delivering it.
            // Actively resume the connection instead of letting it sit paused/offline,
            // which is what previously made a single send look like a frozen server.
            ConnectionsManager cm = ConnectionsManager.getInstance(currentAccount);
            if (cm.getConnectionState() != ConnectionsManager.ConnectionStateConnected) {
                FileLog.d("RPlus watchdog: connection state " + cm.getConnectionState() + ", resuming");
                cm.setAppPaused(false, false);
                cm.checkConnection();
            }
            watchdog.postDelayed(this, 5000);
        }
    };

    private RPlusBroadcastManager(int account) {
        currentAccount = account;
    }

    /**
     * Ensures the MTProto connection is active and aware of the current network.
     * LaunchActivity pauses MTProto when another Activity covers it, so the
     * broadcast (running in a foreground service / panel Activity) must resume it
     * itself. Without this the send request sits in the queue forever and looks
     * like an extremely slow server.
     */
    private void ensureConnection() {
        ConnectionsManager cm = ConnectionsManager.getInstance(currentAccount);
        cm.setAppPaused(false, false);
        if (cm.getConnectionState() != ConnectionsManager.ConnectionStateConnected) {
            cm.checkConnection();
        }
    }

    private void armWatchdog() {
        watchdog.removeCallbacks(watchdogTick);
        watchdog.postDelayed(watchdogTick, 5000);
    }

    private void disarmWatchdog() {
        watchdog.removeCallbacks(watchdogTick);
    }

    public synchronized void addListener(Listener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public synchronized void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        ArrayList<Listener> copy;
        synchronized (this) {
            copy = new ArrayList<>(listeners);
        }
        AndroidUtilities.runOnUIThread(() -> {
            for (Listener listener : copy) {
                try {
                    listener.onBroadcastStateChanged(currentAccount);
                } catch (Throwable e) {
                    FileLog.e(e);
                }
            }
        });
    }

    public synchronized boolean start(int mode, String text, ArrayList<TLRPC.MessageEntity> entities) {
        return start(mode, text, entities, null);
    }

    public synchronized boolean start(int mode, String text, ArrayList<TLRPC.MessageEntity> entities, RPlusMedia media) {
        if (media != null && !media.exists()) {
            media = null;
        }
        if (running || (TextUtils.isEmpty(text) && media == null) || RPlusStore.isLimitLocked(currentAccount)) {
            return false;
        }
        TargetSnapshot snapshot = buildTargets(currentAccount, mode);
        if (snapshot.targets.isEmpty()) {
            return false;
        }
        this.mode = mode;
        this.text = text != null ? text : "";
        this.media = media;
        this.inputMedia = null;
        this.preparingMedia = media != null;
        this.entities = entities != null ? new ArrayList<>(entities) : new ArrayList<>();
        this.targets = snapshot.targets;
        this.skipped = snapshot.blacklisted;
        this.index = 0;
        this.sent = 0;
        this.failed = 0;
        this.startedAt = System.currentTimeMillis();
        this.finishedAt = 0;
        generation++;
        requestInFlight = false;
        nextScheduled = false;
        this.running = true;
        this.paused = false;
        this.cancelRequested = false;
        this.limitPaused = false;
        this.pauseReason = null;
        this.currentTarget = null;
        this.retryTargetIndex = -1;
        this.retryRandomId = 0;
        this.requestStartedAt = 0;
        this.lastSendDurationMs = 0;
        this.completed = 0;
        this.lastTargetName = null;
        this.lastTargetSuccess = false;
        this.lastFailureReason = null;
        this.nextTargetName = null;
        recentResults.clear();
        failureReasons.clear();
        ensureConnection();
        notifyListeners();
        if (media != null) {
            uploadMediaThenSend(generation);
        } else {
            sendNext();
        }
        return true;
    }

    /** Uploads the attachment once; every target then reuses the same server file. */
    private void uploadMediaThenSend(final int runGeneration) {
        final RPlusMedia toUpload = media;
        RPlusMediaUploader.upload(currentAccount, toUpload, (uploaded, error) -> {
            synchronized (RPlusBroadcastManager.this) {
                if (runGeneration != generation || !running) {
                    return;
                }
                preparingMedia = false;
                if (uploaded == null) {
                    pauseReason = error != null ? error : "Unggah media gagal";
                    failureReasons.put(pauseReason, targets.size());
                    failed = targets.size();
                    completed = targets.size();
                }
                inputMedia = uploaded;
            }
            if (uploaded == null) {
                FileLog.d("RPlus media upload failed: " + error);
                finish(false);
                return;
            }
            notifyListeners();
            sendNext();
        });
    }

    private void sendNext() {
        final int targetIndex;
        final RPlusTarget target;
        final int runGeneration;
        final long randomId;
        synchronized (this) {
            if (!running || paused || cancelRequested || requestInFlight || preparingMedia) {
                return;
            }
            if (index >= targets.size()) {
                finish(false);
                return;
            }
            if (RPlusStore.isLimitLocked(currentAccount)) {
                pauseReason = RPlusStore.getLimitReason(currentAccount);
                limitPaused = true;
                paused = true;
                notifyListeners();
                return;
            }
            targetIndex = index++;
            target = targets.get(targetIndex);
            currentTarget = target.name;
            nextTargetName = null;
            runGeneration = generation;
            if (retryTargetIndex == targetIndex) {
                randomId = retryRandomId;
                retryTargetIndex = -1;
            } else {
                randomId = Utilities.random.nextLong();
            }
            notifyListeners();
        }

        TLRPC.InputPeer inputPeer;
        try {
            inputPeer = MessagesController.getInstance(currentAccount).getInputPeer(target.dialogId);
        } catch (Throwable e) {
            FileLog.e(e);
            inputPeer = null;
        }
        if (inputPeer == null || inputPeer instanceof TLRPC.TL_inputPeerEmpty) {
            recordFailure("Chat tidak tersedia", target.name, runGeneration);
            scheduleNext();
            return;
        }

        ensureConnection();

        FileLog.d("RPlus send -> " + target.name);
        TLObject request;
        TLRPC.InputMedia sendMedia;
        synchronized (this) {
            sendMedia = inputMedia;
        }
        if (sendMedia != null) {
            TLRPC.TL_messages_sendMedia mediaRequest = new TLRPC.TL_messages_sendMedia();
            mediaRequest.peer = inputPeer;
            mediaRequest.media = sendMedia;
            mediaRequest.message = text != null ? text : "";
            mediaRequest.random_id = randomId;
            if (entities != null && !entities.isEmpty()) {
                mediaRequest.entities = new ArrayList<>(entities);
                mediaRequest.flags |= 8;
            }
            request = mediaRequest;
        } else {
            TLRPC.TL_messages_sendMessage textRequest = new TLRPC.TL_messages_sendMessage();
            textRequest.peer = inputPeer;
            textRequest.message = text;
            textRequest.random_id = randomId;
            if (entities != null && !entities.isEmpty()) {
                textRequest.entities = new ArrayList<>(entities);
                textRequest.flags |= 8;
            }
            request = textRequest;
        }

        synchronized (this) {
            if (runGeneration != generation || !running || cancelRequested) {
                return;
            }
            requestInFlight = true;
            requestStartedAt = System.currentTimeMillis();
        }
        armWatchdog();
        try {
            ConnectionsManager.getInstance(currentAccount).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
                long durationMs;
                synchronized (RPlusBroadcastManager.this) {
                    if (runGeneration != generation || !running) {
                        return;
                    }
                    durationMs = requestStartedAt > 0
                        ? System.currentTimeMillis() - requestStartedAt
                        : 0;
                    requestInFlight = false;
                    requestStartedAt = 0;
                }
                if (error != null) {
                    FileLog.d("RPlus error " + error.text + " -> " + target.name);
                    handleSendError(error, targetIndex, randomId, runGeneration);
                    return;
                }
                synchronized (RPlusBroadcastManager.this) {
                    if (runGeneration != generation || !running) {
                        return;
                    }
                    sent++;
                    completed++;
                    lastSendDurationMs = durationMs;
                    lastTargetName = target.name;
                    lastTargetSuccess = true;
                    lastFailureReason = null;
                    currentTarget = null;
                    nextTargetName = index < targets.size() ? targets.get(index).name : null;
                    addRecentResult(target.name, true, null, durationMs);
                }
                FileLog.d("RPlus sent -> " + target.name);
                notifyListeners();
                // Schedule the next target before applying the server updates. Processing
                // updates can be expensive on the UI thread and previously made progress
                // look frozen even though the message had already been sent.
                scheduleNext();
                if (response instanceof TLRPC.Updates) {
                    try {
                        MessagesController.getInstance(currentAccount).processUpdates((TLRPC.Updates) response, false);
                    } catch (Throwable e) {
                        FileLog.e(e);
                    }
                }
            }), null, ConnectionsManager.RequestFlagDoNotWaitFloodWait | ConnectionsManager.RequestFlagCanCompress);
        } catch (Throwable e) {
            FileLog.e(e);
            synchronized (this) {
                if (runGeneration == generation) {
                    requestInFlight = false;
                }
            }
            recordFailure("Gagal mengirim", target.name, runGeneration);
            scheduleNext();
        }
    }

    private void handleSendError(TLRPC.TL_error errorObject, int targetIndex, long randomId, int runGeneration) {
        String error = errorObject != null ? errorObject.text : null;
        final boolean transportError = errorObject == null
            || errorObject.code < 0
            || TextUtils.isEmpty(errorObject.text);
        if (TextUtils.isEmpty(error)) {
            error = "UNKNOWN";
        }
        final int floodSeconds = parseFloodWaitSeconds(error);
        synchronized (this) {
            if (runGeneration != generation || !running) {
                return;
            }
            requestInFlight = false;
            requestStartedAt = 0;
            if (transportError) {
                FileLog.d("RPlus transport error -> " + (errorObject != null ? errorObject.text : "null"));
                // Transport error/timeout: retry the same target with the same random_id
                // instead of burning through the list or creating a duplicate.
                index = targetIndex;
                retryTargetIndex = targetIndex;
                retryRandomId = randomId;
                currentTarget = null;
                paused = true;
                pauseReason = "Koneksi terputus";
                notifyListeners();
                return;
            }
            if (floodSeconds >= 0) {
                index = targetIndex;
                retryTargetIndex = targetIndex;
                retryRandomId = randomId;
                currentTarget = null;
                nextTargetName = targetIndex >= 0 && targetIndex < targets.size()
                    ? targets.get(targetIndex).name
                    : null;
                paused = true;
                limitPaused = true;
                pauseReason = "R+ Gram meminta jeda " + floodSeconds + " detik";
                RPlusStore.setLimitLock(
                    currentAccount,
                    System.currentTimeMillis() + floodSeconds * 1000L,
                    pauseReason
                );
                notifyListeners();
                return;
            }
            if ("PEER_FLOOD".equals(error) || "USER_RESTRICTED".equals(error)) {
                index = targetIndex;
                retryTargetIndex = targetIndex;
                retryRandomId = randomId;
                currentTarget = null;
                nextTargetName = targetIndex >= 0 && targetIndex < targets.size()
                    ? targets.get(targetIndex).name
                    : null;
                paused = true;
                limitPaused = true;
                pauseReason = "Akun terindikasi dibatasi Telegram";
                RPlusStore.setLimitLock(
                    currentAccount,
                    System.currentTimeMillis() + SPAM_GUARD_MS,
                    pauseReason
                );
                notifyListeners();
                return;
            }
        }
        String failedName;
        synchronized (this) {
            failedName = targetIndex >= 0 && targetIndex < targets.size()
                ? targets.get(targetIndex).name
                : "Chat";
            if (runGeneration != generation || !running) {
                return;
            }
        }
        recordFailure(reasonForError(error), failedName, runGeneration);
        scheduleNext();
    }

    private void recordFailure(String reason, String targetName, int runGeneration) {
        synchronized (this) {
            if (runGeneration != generation || !running) {
                return;
            }
            long durationMs = requestStartedAt > 0
                ? System.currentTimeMillis() - requestStartedAt
                : 0;
            requestInFlight = false;
            requestStartedAt = 0;
            lastSendDurationMs = durationMs;
            failed++;
            completed++;
            lastTargetName = targetName;
            lastTargetSuccess = false;
            lastFailureReason = reason;
            currentTarget = null;
            nextTargetName = index < targets.size() ? targets.get(index).name : null;
            addRecentResult(targetName, false, reason, durationMs);
            Integer count = failureReasons.get(reason);
            failureReasons.put(reason, count == null ? 1 : count + 1);
        }
        notifyListeners();
    }

    private void addRecentResult(String name, boolean success, String reason, long durationMs) {
        recentResults.add(0, new RPlusTargetResult(name, success, reason, durationMs));
        while (recentResults.size() > MAX_RECENT_RESULTS) {
            recentResults.remove(recentResults.size() - 1);
        }
    }

    private static int parseFloodWaitSeconds(String error) {
        if (error == null) {
            return -1;
        }
        final String[] prefixes = {"FLOOD_WAIT_", "FLOOD_PREMIUM_WAIT_"};
        for (String prefix : prefixes) {
            if (error.startsWith(prefix)) {
                try {
                    return Integer.parseInt(error.substring(prefix.length()));
                } catch (Throwable ignore) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private void scheduleNext() {
        long base;
        int jitter;
        switch (RPlusStore.getDelayMode(currentAccount)) {
            case RPlusStore.DELAY_FAST:
                base = 800L;
                jitter = 700;
                break;
            case RPlusStore.DELAY_SAFE:
                base = 3500L;
                jitter = 2000;
                break;
            case RPlusStore.DELAY_NORMAL:
            default:
                base = TARGET_DELAY_MS;
                jitter = TARGET_JITTER_MS;
                break;
        }
        scheduleNext(base + Utilities.random.nextInt(jitter));
    }

    private void scheduleNext(long delay) {
        final int runGeneration;
        synchronized (this) {
            if (!running || paused || cancelRequested || requestInFlight || nextScheduled) {
                return;
            }
            nextScheduled = true;
            runGeneration = generation;
        }
        AndroidUtilities.runOnUIThread(() -> {
            synchronized (RPlusBroadcastManager.this) {
                if (runGeneration != generation) {
                    return;
                }
                nextScheduled = false;
            }
            sendNext();
        }, delay);
    }

    public synchronized void pause() {
        if (running && !paused) {
            paused = true;
            pauseReason = "Dijeda oleh pengguna";
            notifyListeners();
        }
    }

    public synchronized void resume() {
        if (!running || !paused) {
            return;
        }
        if (RPlusStore.isLimitLocked(currentAccount)) {
            pauseReason = RPlusStore.getLimitReason(currentAccount);
            notifyListeners();
            return;
        }
        paused = false;
        limitPaused = false;
        pauseReason = null;
        notifyListeners();
        scheduleNext(0);
    }

    public synchronized void cancel() {
        if (!running) {
            return;
        }
        cancelRequested = true;
        paused = false;
        notifyListeners();
        finish(true);
    }

    private void finish(boolean cancelled) {
        RPlusStore.RPlusHistory history;
        synchronized (this) {
            if (!running) {
                return;
            }
            running = false;
            paused = false;
            cancelRequested = false;
            finishedAt = System.currentTimeMillis();
            generation++;
            requestInFlight = false;
            requestStartedAt = 0;
            nextScheduled = false;
            retryTargetIndex = -1;
            retryRandomId = 0;
            currentTarget = null;
            preparingMedia = false;
            inputMedia = null;
            disarmWatchdog();
            history = new RPlusStore.RPlusHistory();
            history.id = startedAt;
            history.mode = mode;
            history.withMedia = media != null;
            history.startedAt = startedAt;
            history.finishedAt = finishedAt;
            history.total = targets.size() + skipped;
            history.sent = sent;
            history.failed = failed;
            history.skipped = skipped;
            history.cancelled = cancelled;
            history.floodWait = limitPaused;
            history.failureReasons = new LinkedHashMap<>(failureReasons);
        }
        RPlusStore.addHistory(currentAccount, history);
        notifyListeners();
    }

    public static String reasonForError(String error) {
        if (TextUtils.isEmpty(error)) {
            return "Kesalahan tidak diketahui";
        }
        if ("CHAT_WRITE_FORBIDDEN".equals(error)
            || "CHAT_ADMIN_REQUIRED".equals(error)
            || "CHAT_RESTRICTED".equals(error)
            || "CHAT_FORBIDDEN".equals(error)
            || "CHAT_SEND_PLAIN_FORBIDDEN".equals(error)
            || "CHANNEL_PRIVATE".equals(error)) {
            return "Akses chat sedang ditutup";
        }
        if ("USER_IS_BLOCKED".equals(error) || "YOU_BLOCKED_USER".equals(error)) {
            return "Chat diblokir";
        }
        if ("INPUT_USER_DEACTIVATED".equals(error) || "USER_DEACTIVATED".equals(error)) {
            return "Akun pengguna tidak aktif";
        }
        if ("PEER_ID_INVALID".equals(error)) {
            return "Chat tidak tersedia";
        }
        if (error.startsWith("SLOWMODE_WAIT_")) {
            return "Slow mode aktif";
        }
        return error;
    }

    public static TargetSnapshot buildTargets(int account, int mode) {
        try {
            return buildTargetsInternal(account, mode);
        } catch (Throwable e) {
            FileLog.e(e);
            return new TargetSnapshot();
        }
    }

    private static TargetSnapshot buildTargetsInternal(int account, int mode) {
        TargetSnapshot snapshot = new TargetSnapshot();
        ArrayList<TLRPC.Dialog> dialogs = new ArrayList<>(MessagesController.getInstance(account).getAllDialogs());
        Collections.sort(dialogs, (a, b) -> Integer.compare(b.last_message_date, a.last_message_date));
        LongSparseArray<RPlusTarget> seen = new LongSparseArray<>();
        ArrayList<RPlusTarget> ordered = new ArrayList<>();
        long selfId = UserConfig.getInstance(account).getClientUserId();

        for (TLRPC.Dialog dialog : dialogs) {
            long dialogId = dialog.id;
            if (DialogObject.isEncryptedDialog(dialogId)) {
                continue;
            }
            if (mode == RPlusStore.MODE_GCAST) {
                if (!DialogObject.isChatDialog(dialogId)) {
                    continue;
                }
                TLRPC.Chat chat = MessagesController.getInstance(account).getChat(-dialogId);
                if (chat == null || ChatObject.isNotInChat(chat) || chat.deactivated) {
                    snapshot.unavailable++;
                    continue;
                }
                // GCAST is for groups only (megagroups / basic groups). Broadcast
                // channels (one-way, no members) are not groups, so exclude them even
                // when the account can post in them.
                if (ChatObject.isChannel(chat) && !chat.megagroup) {
                    snapshot.unavailable++;
                    continue;
                }
                if (RPlusStore.isGroupBlacklisted(account, dialogId)) {
                    snapshot.blacklisted++;
                    RPlusTarget excludedTarget = new RPlusTarget();
                    excludedTarget.dialogId = dialogId;
                    excludedTarget.name = DialogObject.getDialogTitle(chat);
                    excludedTarget.date = dialog.last_message_date;
                    snapshot.excluded.add(excludedTarget);
                    continue;
                }
                if (seen.get(dialogId) == null) {
                    RPlusTarget target = new RPlusTarget();
                    target.dialogId = dialogId;
                    target.name = DialogObject.getDialogTitle(chat);
                    target.date = dialog.last_message_date;
                    seen.put(dialogId, target);
                    ordered.add(target);
                }
            } else {
                if (!DialogObject.isUserDialog(dialogId)) {
                    continue;
                }
                TLRPC.User user = MessagesController.getInstance(account).getUser(dialogId);
                if (user == null || user.id == selfId || user.bot || user.support || user.deleted) {
                    continue;
                }
                if (RPlusStore.isUserBlacklisted(account, dialogId)) {
                    snapshot.blacklisted++;
                    RPlusTarget excludedTarget = new RPlusTarget();
                    excludedTarget.dialogId = dialogId;
                    excludedTarget.name = UserObject.getUserName(user);
                    excludedTarget.date = dialog.last_message_date;
                    snapshot.excluded.add(excludedTarget);
                    continue;
                }
                if (seen.get(dialogId) == null) {
                    RPlusTarget target = new RPlusTarget();
                    target.dialogId = dialogId;
                    target.name = UserObject.getUserName(user);
                    target.date = dialog.last_message_date;
                    seen.put(dialogId, target);
                    ordered.add(target);
                }
            }
        }

        // Keep the recency order produced by the sort above. LongSparseArray would
        // iterate by ascending id instead, which used to pick the wrong 500 users.
        for (RPlusTarget target : ordered) {
            if (mode == RPlusStore.MODE_UCAST && snapshot.targets.size() >= 500) {
                break;
            }
            snapshot.targets.add(target);
        }
        snapshot.totalDiscoverable = snapshot.targets.size() + snapshot.blacklisted + snapshot.unavailable;
        return snapshot;
    }

    public synchronized boolean isRunning() {
        return running;
    }

    public synchronized boolean isPreparingMedia() {
        return running && preparingMedia;
    }

    public synchronized boolean hasMedia() {
        return media != null;
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    public synchronized boolean isLimitPaused() {
        return limitPaused;
    }

    public synchronized int getMode() {
        return mode;
    }

    public synchronized int getIndex() {
        return index;
    }

    public synchronized int getTotal() {
        return targets.size();
    }

    public synchronized int getSent() {
        return sent;
    }

    public synchronized int getCompleted() {
        return completed;
    }

    public synchronized long getRequestStartedAt() {
        return requestStartedAt;
    }

    public synchronized long getLastSendDurationMs() {
        return lastSendDurationMs;
    }

    public synchronized String getLastTarget() {
        return lastTargetName;
    }

    public synchronized boolean wasLastTargetSuccess() {
        return lastTargetSuccess;
    }

    public synchronized String getLastFailureReason() {
        return lastFailureReason;
    }

    public synchronized String getNextTarget() {
        return nextTargetName;
    }

    public synchronized ArrayList<RPlusTargetResult> getRecentResults() {
        return new ArrayList<>(recentResults);
    }

    public synchronized int getFailed() {
        return failed;
    }

    public synchronized int getSkipped() {
        return skipped;
    }

    public synchronized String getCurrentTarget() {
        return currentTarget;
    }

    public synchronized String getPauseReason() {
        return pauseReason;
    }

    public synchronized long getStartedAt() {
        return startedAt;
    }

    public synchronized LinkedHashMap<String, Integer> getFailureReasons() {
        return new LinkedHashMap<>(failureReasons);
    }

    public synchronized String getProgressText() {
        String base = (mode == RPlusStore.MODE_GCAST ? "GCAST" : "UCAST")
            + " - " + Math.min(completed, targets.size()) + "/" + targets.size();
        return preparingMedia ? base + " · Mengunggah media…" : base;
    }

    public static final class RPlusTarget {
        public long dialogId;
        public String name;
        public int date;
    }

    public static final class RPlusTargetResult {
        public final String name;
        public final boolean success;
        public final String reason;
        public final long durationMs;

        RPlusTargetResult(String name, boolean success, String reason, long durationMs) {
            this.name = name;
            this.success = success;
            this.reason = reason;
            this.durationMs = durationMs;
        }
    }

    public static final class TargetSnapshot {
        public final ArrayList<RPlusTarget> targets = new ArrayList<>();
        /** Targets the user excluded through the blacklist, so the picker can re-include them. */
        public final ArrayList<RPlusTarget> excluded = new ArrayList<>();
        public int blacklisted;
        public int unavailable;
        public int totalDiscoverable;
    }
}
