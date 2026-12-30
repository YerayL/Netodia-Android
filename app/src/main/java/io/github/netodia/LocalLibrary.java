// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.netodia;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore.Audio.Media;
import android.provider.OpenableColumns;

import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Blocking operations. Call from a worker, including when fetching a single thumbnail. */
final class LocalLibrary {
    private LocalLibrary() {}

    // Use the external aggregate volume so removable storage is included when mounted.
    static List<Track> scan(Context context) throws IOException {
        String[] projection = {Media._ID, Media.TITLE, Media.ARTIST, Media.ALBUM,
                Media.DURATION, Media.ALBUM_ID, Media.DISPLAY_NAME};
        List<Track> result = new ArrayList<>();
        Cursor rows = null;
        try {
            rows = context.getContentResolver().query(Media.EXTERNAL_CONTENT_URI, projection,
                    Media.IS_MUSIC + " != 0", null, Media.TITLE + " ASC");
            if (rows == null) throw new IOException("无法打开系统媒体库");
            while (rows.moveToNext()) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                Uri uri = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, rows.getLong(0));
                result.add(new Track(uri.toString(),
                        clean(rows.getString(1), titleOf(rows.getString(6))),
                        clean(rows.getString(2), "未知歌手"), clean(rows.getString(3), "未知专辑"),
                        Math.max(0L, rows.getLong(4)), rows.isNull(5) ? -1 : rows.getLong(5)));
            }
            return result;
        } catch (SecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("无法读取系统媒体库", e);
        } finally {
            if (rows != null) rows.close();
        }
    }

    static Track importTrack(Context context, Uri uri) throws IOException {
        if (!isLocal(uri)) throw new IOException("请选择本机音频文件");
        ContentResolver resolver = context.getContentResolver();
        String fallback = titleOf(displayName(resolver, uri));
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            open(resolver, uri, retriever);
            String mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);
            String hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
            // Some older extractors omit HAS_AUDIO for audio-only containers.
            if (!"yes".equalsIgnoreCase(hasAudio) && mime != null
                    && !mime.toLowerCase(Locale.US).startsWith("audio/") && !mime.equals("application/ogg")) {
                throw new IOException("文件不含可播放的音频");
            }
            String title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            String artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            String album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM);
            long duration = 0;
            try {
                String raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                if (raw != null) duration = Math.max(0L, Long.parseLong(raw));
            } catch (NumberFormatException ignored) {
                // The player can fill in the duration when prepared.
            }
            return new Track(uri.toString(), clean(title, fallback), clean(artist, "未知歌手"),
                    clean(album, "未知专辑"), duration, -1);
        } catch (SecurityException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new IOException("音频文件无法读取，或系统不支持该格式", e);
        } finally {
            release(retriever);
        }
    }

    static boolean isLocal(Uri uri) {
        return uri != null && (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())
                || (ContentResolver.SCHEME_FILE.equals(uri.getScheme())
                && uri.getPath() != null && uri.getPath().startsWith("/")));
    }

    private static String displayName(ContentResolver resolver, Uri uri) {
        if (ContentResolver.SCHEME_CONTENT.equals(uri.getScheme())) {
            Cursor cursor = null;
            try {
                cursor = resolver.query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null);
                if (cursor != null && cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getString(0);
            } catch (RuntimeException ignored) {
                // The display name is optional, and some file pickers omit the column.
            } finally {
                if (cursor != null) cursor.close();
            }
        }
        return uri.getLastPathSegment();
    }

    private static String titleOf(String name) {
        if (name == null) return "未命名音频";
        int dot = name.lastIndexOf('.');
        return clean(dot > 0 ? name.substring(0, dot) : name, "未命名音频");
    }

    private static String clean(String value, String fallback) {
        if (value == null) return fallback;
        value = value.trim();
        return value.isEmpty() || "<unknown>".equalsIgnoreCase(value) ? fallback : value;
    }

    // Supply the descriptor directly so a failed content URI cannot be retried as a URL.
    private static void open(ContentResolver resolver, Uri uri, MediaMetadataRetriever retriever)
            throws IOException {
        AssetFileDescriptor file = resolver.openAssetFileDescriptor(uri, "r");
        if (file == null) throw new IOException("无法打开音频文件");
        try {
            if (file.getDeclaredLength() < 0) retriever.setDataSource(file.getFileDescriptor());
            else retriever.setDataSource(file.getFileDescriptor(), file.getStartOffset(), file.getDeclaredLength());
        } finally {
            file.close();
        }
    }

    private static void release(MediaMetadataRetriever retriever) {
        try {
            retriever.release();
        } catch (Exception ignored) {
            // Older systems throw RuntimeException, newer ones may throw IOException.
        }
    }

    static Bitmap cover(Context context, Track track, int sizePx) {
        if (track == null || track.uri == null || Thread.currentThread().isInterrupted()) return null;
        Uri uri = Uri.parse(track.uri);
        if (!isLocal(uri)) return null;
        ContentResolver resolver = context.getContentResolver();
        int size = Math.max(32, Math.min(768, sizePx));
        try {
            if (track.albumId > 0) {
                try {
                    Bitmap thumb = Build.VERSION.SDK_INT >= 29
                            ? ModernArt.thumbnail(resolver, uri, size)
                            : legacyArt(resolver, track.albumId, size);
                    if (thumb != null) return thumb;
                } catch (IOException | RuntimeException ignored) {
                    // An album thumbnail isn't guaranteed even for indexed audio.
                }
            }
            if (Thread.currentThread().isInterrupted()) return null;
            MediaMetadataRetriever retriever = new MediaMetadataRetriever();
            byte[] picture;
            try {
                open(resolver, uri, retriever);
                picture = retriever.getEmbeddedPicture();
            } finally {
                release(retriever);
            }
            if (picture == null || picture.length == 0) return null;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(picture, 0, picture.length, opts);
            if (!sample(opts, size)) return null;
            return BitmapFactory.decodeByteArray(picture, 0, picture.length, opts);
        } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
            // Very large embedded artwork may not fit on a low-memory phone.
            return null;
        }
    }

    // Kept separate so Dalvik can verify the rest of LocalLibrary without android.util.Size.
    @android.annotation.TargetApi(29)
    private static final class ModernArt {
        static Bitmap thumbnail(ContentResolver resolver, Uri uri, int size) throws IOException {
            return resolver.loadThumbnail(uri, new android.util.Size(size, size), null);
        }
    }

    private static Bitmap legacyArt(ContentResolver resolver, long albumId, int size) throws IOException {
        Uri art = ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), albumId);
        ParcelFileDescriptor file = resolver.openFileDescriptor(art, "r");
        if (file == null) return null;
        try {
            FileDescriptor fd = file.getFileDescriptor();
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inJustDecodeBounds = true;
            BitmapFactory.decodeFileDescriptor(fd, null, opts);
            if (!sample(opts, size)) return null;
            return BitmapFactory.decodeFileDescriptor(fd, null, opts);
        } finally {
            file.close();
        }
    }

    private static boolean sample(BitmapFactory.Options opts, int size) {
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return false;
        opts.inJustDecodeBounds = false;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        opts.inSampleSize = 1;
        int longest = Math.max(opts.outWidth, opts.outHeight);
        while (longest / opts.inSampleSize >= 2 * size) opts.inSampleSize *= 2;
        return true;
    }
}
