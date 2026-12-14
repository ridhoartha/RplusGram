package org.telegram.messenger.rplus;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;

import com.google.gson.Gson;

import org.telegram.messenger.FileLog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * One attachment (photo, video or file) carried by a GCAST/UCAST broadcast.
 *
 * <p>The picked content is copied into app-private storage so that scheduled
 * broadcasts can still read it hours later, after the picker grant expired.</p>
 */
public final class RPlusMedia {

    public static final int TYPE_PHOTO = 1;
    public static final int TYPE_VIDEO = 2;
    public static final int TYPE_FILE = 3;

    /** Telegram rejects uploaded photos above 10 MB; larger images go as a file. */
    private static final long MAX_PHOTO_BYTES = 10L * 1024L * 1024L;
    /** Regular (non-premium) accounts can upload up to 2 GB. */
    public static final long MAX_FILE_BYTES = 2000L * 1024L * 1024L;
    /** Caption limit for non-premium accounts. */
    public static final int MAX_CAPTION_LENGTH = 1024;

    private static final Gson GSON = new Gson();

    public int type;
    public String path;
    public String mime;
    public String name;
    public long size;
    public int width;
    public int height;
    public double duration;

    public String encode() {
        return GSON.toJson(this);
    }

    public static RPlusMedia decode(String value) {
        if (TextUtils.isEmpty(value)) {
            return null;
        }
        try {
            RPlusMedia media = GSON.fromJson(value, RPlusMedia.class);
            return media != null && media.exists() ? media : null;
        } catch (Throwable e) {
            FileLog.e(e);
            return null;
        }
    }

    public boolean exists() {
        return !TextUtils.isEmpty(path) && new File(path).exists();
    }

    public String typeLabel() {
        switch (type) {
            case TYPE_PHOTO:
                return "Foto";
            case TYPE_VIDEO:
                return "Video";
            default:
                return "File";
        }
    }

    public String sizeLabel() {
        if (size >= 1024L * 1024L) {
            return String.format(Locale.US, "%.1f MB", size / (1024f * 1024f));
        }
        return Math.max(1, size / 1024L) + " KB";
    }

    /**
     * Copies the picked content into {@code files/rplus_media} and reads its metadata.
     * Must run off the UI thread. Returns {@code null} when the content can't be read.
     */
    public static RPlusMedia importFromUri(Context context, Uri uri, int requestedType) {
        if (context == null || uri == null) {
            return null;
        }
        ContentResolver resolver = context.getContentResolver();
        String displayName = null;
        long declaredSize = -1;
        try (Cursor cursor = resolver.query(uri, null, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (nameIndex >= 0) {
                    displayName = cursor.getString(nameIndex);
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    declaredSize = cursor.getLong(sizeIndex);
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
        }
        if (declaredSize > MAX_FILE_BYTES) {
            return null;
        }
        String mime = resolver.getType(uri);
        if (TextUtils.isEmpty(mime)) {
            mime = "application/octet-stream";
        }
        if (TextUtils.isEmpty(displayName)) {
            displayName = "rplus_" + System.currentTimeMillis();
        }
        String safeName = displayName.replaceAll("[\\\\/:*?\"<>|]", "_");

        File dir = new File(context.getFilesDir(), "rplus_media");
        if (!dir.exists() && !dir.mkdirs()) {
            return null;
        }
        File target = new File(dir, System.currentTimeMillis() + "_" + safeName);
        long copied = 0;
        try (InputStream in = resolver.openInputStream(uri);
             OutputStream out = new FileOutputStream(target)) {
            if (in == null) {
                return null;
            }
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
                copied += read;
                if (copied > MAX_FILE_BYTES) {
                    break;
                }
            }
        } catch (Throwable e) {
            FileLog.e(e);
            target.delete();
            return null;
        }
        if (copied <= 0 || copied > MAX_FILE_BYTES) {
            target.delete();
            return null;
        }

        RPlusMedia media = new RPlusMedia();
        media.path = target.getAbsolutePath();
        media.mime = mime;
        media.name = displayName;
        media.size = copied;

        boolean isImage = mime.startsWith("image/");
        boolean isVideo = mime.startsWith("video/");
        if (requestedType == TYPE_FILE) {
            media.type = TYPE_FILE;
        } else if (isImage && !mime.equals("image/gif") && copied <= MAX_PHOTO_BYTES) {
            media.type = TYPE_PHOTO;
        } else if (isVideo) {
            media.type = TYPE_VIDEO;
        } else {
            media.type = TYPE_FILE;
        }

        if (media.type == TYPE_PHOTO) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(media.path, options);
            media.width = options.outWidth;
            media.height = options.outHeight;
            if (media.width <= 0 || media.height <= 0) {
                media.type = TYPE_FILE;
            }
        } else if (media.type == TYPE_VIDEO) {
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            try {
                retriever.setDataSource(media.path);
                media.width = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
                media.height = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
                int rotation = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
                if (rotation == 90 || rotation == 270) {
                    int w = media.width;
                    media.width = media.height;
                    media.height = w;
                }
                media.duration = parseInt(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)) / 1000.0;
            } catch (Throwable e) {
                FileLog.e(e);
            } finally {
                try {
                    retriever.release();
                } catch (Throwable ignore) {
                }
            }
        }
        return media;
    }

    public void deleteFile() {
        if (!TextUtils.isEmpty(path)) {
            try {
                new File(path).delete();
            } catch (Throwable e) {
                FileLog.e(e);
            }
        }
    }

    private static int parseInt(String value) {
        if (TextUtils.isEmpty(value)) {
            return 0;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
