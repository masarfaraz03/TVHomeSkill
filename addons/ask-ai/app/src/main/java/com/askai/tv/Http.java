package com.askai.tv;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Small HTTP helpers: event streams for the AI services, capped reads for everything else. */
final class Http {
    interface Event { void data(String json) throws Exception; }

    static final String AGENT = "AskAI-TV/0.1";
    private volatile HttpURLConnection open;
    volatile String retryAfter;

    void cancel() {
        HttpURLConnection c = open;
        if (c != null) new Thread(c::disconnect).start();
    }

    /** Posts JSON and hands over each "data:" line. Returns 200, or the error status with its body in error[0]. */
    int stream(String url, String[][] headers, String body, String[] error, Event each) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        open = c;
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(120000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Accept", "text/event-stream");
            for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
            try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode();
            retryAfter = c.getHeaderField("Retry-After");
            if (code != 200) {
                InputStream e = c.getErrorStream();
                error[0] = e == null ? "" : read(e, 20000);
                return code;
            }
            try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = r.readLine()) != null) {
                    if (!line.startsWith("data:")) continue;
                    String d = line.substring(5).trim();
                    if (d.startsWith("{")) each.data(d);
                }
            }
            return 200;
        } finally {
            open = null;
            c.disconnect();
        }
    }

    static String get(String url, int max) throws IOException {
        return get(url, max, false);
    }

    /** For addresses the model chose: https only, and never a machine on the home network, also after a redirect. */
    static String getPublic(String url, int max) throws IOException {
        return get(url, max, true);
    }

    private static String get(String url, int max, boolean guarded) throws IOException {
        for (int hop = 0; hop < 5; hop++) {
            URL u = new URL(url);
            if (!"https".equals(u.getProtocol())) throw new IOException("Only https pages can be read");
            if (guarded) {
                for (InetAddress a : InetAddress.getAllByName(u.getHost())) {
                    if (athome(a)) throw new IOException("Private addresses are not allowed");
                }
            }
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            try {
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setRequestProperty("User-Agent", AGENT);
                int code = c.getResponseCode();
                if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                    url = new URL(u, c.getHeaderField("Location")).toString();
                    continue;
                }
                if (code != 200) throw new IOException("The site answered " + code);
                return read(c.getInputStream(), max);
            } finally {
                c.disconnect();
            }
        }
        throw new IOException("Too many redirects");
    }

    /** True for this TV itself and anything on the home network. */
    static boolean athome(InetAddress a) {
        byte[] b = a.getAddress();
        boolean uniqueLocal = b.length == 16 && (b[0] & 0xfe) == 0xfc;
        boolean shared = b.length == 4 && (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;
        return a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress() || a.isMulticastAddress() || uniqueLocal || shared;
    }

    static String read(InputStream in, int max) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while (o.size() < max && (n = in.read(b, 0, Math.min(b.length, max - o.size()))) > 0) o.write(b, 0, n);
        return o.toString("UTF-8");
    }
}
