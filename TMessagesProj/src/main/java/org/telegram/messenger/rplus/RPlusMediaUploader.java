package org.telegram.messenger.rplus;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.NotificationCenter;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

/**
 * Uploads a broadcast attachment once and turns it into a reusable
 * {@link TLRPC.InputMedia} (photo/document by id), so every target gets the same
 * server-side file without uploading it again.
 */
public final class RPlusMediaUploader {

    public interface Callback {
        /** Exactly one of {@code media} / {@code error} is non-null. Runs on the UI thread. */
        void onResult(TLRPC.InputMedia media, String error);
    }

    private RPlusMediaUploader() {
    }

    public static void upload(int account, RPlusMedia media, Callback callback) {
        AndroidUtilities.runOnUIThread(() -> uploadOnUi(account, media, callback));
    }

    private static void uploadOnUi(int account, RPlusMedia media, Callback callback) {
        if (media == null || !media.exists()) {
            callback.onResult(null, "File lampiran tidak ditemukan");
            return;
        }
        final String path = media.path;
        final NotificationCenter center = NotificationCenter.getInstance(account);
        final NotificationCenter.NotificationCenterDelegate[] observer = new NotificationCenter.NotificationCenterDelegate[1];
        final boolean[] done = new boolean[1];
        final Runnable unlisten = () -> {
            center.removeObserver(observer[0], NotificationCenter.fileUploaded);
            center.removeObserver(observer[0], NotificationCenter.fileUploadFailed);
        };
        observer[0] = (id, acc, args) -> {
            if (done[0] || args == null || args.length == 0 || !path.equals(args[0])) {
                return;
            }
            if (id == NotificationCenter.fileUploaded) {
                done[0] = true;
                AndroidUtilities.runOnUIThread(unlisten);
                TLRPC.InputFile file = args.length > 1 && args[1] instanceof TLRPC.InputFile
                    ? (TLRPC.InputFile) args[1]
                    : null;
                if (file == null) {
                    callback.onResult(null, "Unggah media gagal");
                    return;
                }
                registerMedia(account, media, file, callback);
            } else if (id == NotificationCenter.fileUploadFailed) {
                done[0] = true;
                AndroidUtilities.runOnUIThread(unlisten);
                callback.onResult(null, "Unggah media gagal");
            }
        };
        center.addObserver(observer[0], NotificationCenter.fileUploaded);
        center.addObserver(observer[0], NotificationCenter.fileUploadFailed);
        int fileType;
        switch (media.type) {
            case RPlusMedia.TYPE_PHOTO:
                fileType = ConnectionsManager.FileTypePhoto;
                break;
            case RPlusMedia.TYPE_VIDEO:
                fileType = ConnectionsManager.FileTypeVideo;
                break;
            default:
                fileType = ConnectionsManager.FileTypeFile;
                break;
        }
        ConnectionsManager.getInstance(account).setAppPaused(false, false);
        FileLoader.getInstance(account).uploadFile(path, false, media.type == RPlusMedia.TYPE_PHOTO, fileType);
    }

    private static void registerMedia(int account, RPlusMedia media, TLRPC.InputFile file, Callback callback) {
        TLRPC.InputMedia uploaded;
        if (media.type == RPlusMedia.TYPE_PHOTO) {
            uploaded = new TLRPC.TL_inputMediaUploadedPhoto();
            uploaded.file = file;
        } else {
            TLRPC.TL_inputMediaUploadedDocument document = new TLRPC.TL_inputMediaUploadedDocument();
            document.file = file;
            document.mime_type = media.mime != null ? media.mime : "application/octet-stream";
            if (media.type == RPlusMedia.TYPE_VIDEO) {
                TLRPC.TL_documentAttributeVideo video = new TLRPC.TL_documentAttributeVideo();
                video.supports_streaming = true;
                video.duration = media.duration;
                video.w = media.width;
                video.h = media.height;
                document.attributes.add(video);
            } else {
                document.force_file = true;
            }
            TLRPC.TL_documentAttributeFilename filename = new TLRPC.TL_documentAttributeFilename();
            filename.file_name = media.name != null ? media.name : "file";
            document.attributes.add(filename);
            uploaded = document;
        }

        TLRPC.TL_messages_uploadMedia request = new TLRPC.TL_messages_uploadMedia();
        request.peer = new TLRPC.TL_inputPeerSelf();
        request.media = uploaded;
        ConnectionsManager.getInstance(account).sendRequest(request, (response, error) -> AndroidUtilities.runOnUIThread(() -> {
            if (error != null) {
                FileLog.d("RPlus uploadMedia error " + error.text);
                callback.onResult(null, "Server menolak media (" + error.text + ")");
                return;
            }
            TLRPC.InputMedia reusable = toReusable(response);
            if (reusable == null) {
                callback.onResult(null, "Format media tidak didukung");
                return;
            }
            callback.onResult(reusable, null);
        }));
    }

    private static TLRPC.InputMedia toReusable(Object response) {
        if (response instanceof TLRPC.TL_messageMediaPhoto && ((TLRPC.TL_messageMediaPhoto) response).photo != null) {
            TLRPC.Photo photo = ((TLRPC.TL_messageMediaPhoto) response).photo;
            TLRPC.TL_inputMediaPhoto media = new TLRPC.TL_inputMediaPhoto();
            TLRPC.TL_inputPhoto inputPhoto = new TLRPC.TL_inputPhoto();
            inputPhoto.id = photo.id;
            inputPhoto.access_hash = photo.access_hash;
            inputPhoto.file_reference = photo.file_reference != null ? photo.file_reference : new byte[0];
            media.id = inputPhoto;
            return media;
        }
        if (response instanceof TLRPC.MessageMedia && ((TLRPC.MessageMedia) response).document != null) {
            TLRPC.Document document = ((TLRPC.MessageMedia) response).document;
            TLRPC.TL_inputMediaDocument media = new TLRPC.TL_inputMediaDocument();
            TLRPC.TL_inputDocument inputDocument = new TLRPC.TL_inputDocument();
            inputDocument.id = document.id;
            inputDocument.access_hash = document.access_hash;
            inputDocument.file_reference = document.file_reference != null ? document.file_reference : new byte[0];
            media.id = inputDocument;
            return media;
        }
        return null;
    }
}
