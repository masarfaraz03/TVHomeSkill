package com.gathin.tvhome;

import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * info_package (config.xml): headlines, the day's exchange rate and a word to learn, from an add-on such as Home
 * Info that does the fetching. The launcher only reads the add-on's provider (content://<package>/items, columns
 * kind and text) and stays offline, as with game_day.
 */
final class InfoFeed {
    /** What Home shows: the headlines for the ticker, and the short lines (rate, word) for the line under it. */
    static final class Items {
        final List<String> news = new ArrayList<>();
        final List<String> lines = new ArrayList<>();
    }

    private final Context ctx;
    private final Uri uri;
    private final Handler main;
    private final Consumer onChange;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ContentObserver observer;
    private boolean watching;

    interface Consumer {
        void accept(Items items);
    }

    private InfoFeed(Context ctx, Uri uri, Handler main, Consumer onChange) {
        this.ctx = ctx;
        this.uri = uri;
        this.main = main;
        this.onChange = onChange;
        observer = new ContentObserver(main) {
            @Override
            public void onChange(boolean selfChange) {
                read();
            }
        };
    }

    /** Null when the key is empty or the package has no provider of its own under its package name. */
    static InfoFeed create(Context ctx, String pkg, Handler main, Consumer onChange) {
        if (pkg == null || pkg.trim().isEmpty()) return null;
        ProviderInfo provider = ctx.getPackageManager().resolveContentProvider(pkg.trim(), 0);
        if (provider == null || !pkg.trim().equals(provider.packageName)) return null;
        Uri uri = new Uri.Builder().scheme(ContentResolver.SCHEME_CONTENT).authority(pkg.trim()).appendPath("items").build();
        return new InfoFeed(ctx, uri, main, onChange);
    }

    void start() {
        if (!watching) {
            try {
                ctx.getContentResolver().registerContentObserver(uri, false, observer);
                watching = true;
            } catch (SecurityException e) {
                // The add-on went away; Home keeps what it shows.
            }
        }
        read();
    }

    void stop() {
        if (watching) ctx.getContentResolver().unregisterContentObserver(observer);
        watching = false;
    }

    void shutdown() {
        stop();
        io.shutdownNow();
    }

    /** One query off the main thread; the add-on refreshes its own data when it is stale. */
    void read() {
        try {
            io.execute(() -> {
                Items items = new Items();
                try (Cursor c = ctx.getContentResolver().query(uri, new String[] {"kind", "text"}, null, null, null)) {
                    while (c != null && c.moveToNext()) {
                        String kind = c.getString(0), text = c.getString(1);
                        if (text == null || text.trim().isEmpty()) continue;
                        if ("news".equals(kind)) items.news.add(text.trim());
                        else items.lines.add(text.trim());
                    }
                } catch (RuntimeException gone) {
                    return;
                }
                main.post(() -> onChange.accept(items));
            });
        } catch (RejectedExecutionException shutDown) {
            // Home is being destroyed.
        }
    }
}
