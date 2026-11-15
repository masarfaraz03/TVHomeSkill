package com.gathin.nowplaying;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The picture a player gives for what it plays (a video's thumbnail, an album cover), kept as one small PNG in the
 * app's cache for Home's "Continue watching" card. A picture in the metadata is used as it is; a web link is
 * downloaded once. Nothing else is fetched or kept.
 */
final class Art {
    /** Changes whenever the picture does, so Home knows to load it again; 0 means there is none. */
    static volatile long version;
    private static volatile String forKey = "";
    private static final ExecutorService NET = Executors.newSingleThreadExecutor();

    private Art() {
    }

    static File file(Context ctx) {
        return new File(ctx.getCacheDir(), "art.png");
    }

    /**
     * Called for the session being shown; does the work only when the picture changed. The picture itself is part
     * of the key: players such as YouTube send the new title before the new picture, and a key of the title alone
     * kept the previous video's picture.
     */
    static void update(Context ctx, String pkg, String title, MediaMetadata m) {
        Bitmap bmp = null;
        String url = null;
        if (m != null) {
            for (String k : new String[] {MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
                if (bmp == null) bmp = m.getBitmap(k);
            }
            for (String k : new String[] {MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
                String u = m.getString(k);
                if (url == null && u != null && u.startsWith("http")) url = u;
            }
        }
        String key = pkg + "\u0000" + title + "\u0000"
                + (bmp != null ? bmp.getGenerationId() + "x" + bmp.getWidth() + "x" + bmp.getHeight() + "x" + bmp.hashCode()
                : url != null ? url : "none");
        if (key.equals(forKey)) return;
        forKey = key;
        Context app = ctx.getApplicationContext();
        if (bmp != null) {
            save(app, bmp, key);
        } else if (url != null) {
            String u = url;
            NET.execute(() -> {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(10000);
                    try (InputStream in = c.getInputStream()) {
                        Bitmap b = BitmapFactory.decodeStream(in);
                        if (b != null) save(app, b, key);
                    } finally {
                        c.disconnect();
                    }
                } catch (Exception ignored) {
                    // No picture: the card shows the title alone.
                }
            });
        } else {
            version = 0;
            app.getContentResolver().notifyChange(Now.NOW, null);
        }
    }

    private static void save(Context ctx, Bitmap bmp, String key) {
        if (!key.equals(forKey)) return;   // the track changed meanwhile
        int w = Math.min(640, bmp.getWidth());
        Bitmap small = w == bmp.getWidth() ? bmp
                : Bitmap.createScaledBitmap(bmp, w, Math.max(1, bmp.getHeight() * w / bmp.getWidth()), true);
        try (FileOutputStream out = new FileOutputStream(file(ctx))) {
            small.compress(Bitmap.CompressFormat.PNG, 100, out);
            version = System.currentTimeMillis();
        } catch (Exception e) {
            version = 0;
        }
        ctx.getContentResolver().notifyChange(Now.NOW, null);
    }
}
