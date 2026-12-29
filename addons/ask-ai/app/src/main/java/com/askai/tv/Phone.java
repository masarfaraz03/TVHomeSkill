package com.askai.tv;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A page for the phone, only while its screen is open on the TV: paste a key, type a question, send a photo. Reachable only with the code in the address. */
final class Phone {
    interface Got {
        /** Both run off the main thread; the return value is shown on the phone. */
        String key(String service, String key);
        String ask(String question, String photo);
    }

    private static final int MAX = 4_000_000;
    private final ServerSocket server;
    private final ExecutorService io = Executors.newFixedThreadPool(2);
    private final Got got;
    private final String code;
    private final String host;
    private final long until = android.os.SystemClock.elapsedRealtime() + 10 * 60000;
    private int misses;
    private boolean used;   // the address works for one key or one question

    Phone(Context c, Got got) throws IOException {
        this.got = got;
        InetAddress me = null;
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
        if (lp != null) for (LinkAddress a : lp.getLinkAddresses()) if (a.getAddress() instanceof Inet4Address) me = a.getAddress();
        if (me == null) throw new IOException("The TV is not on a home network.");
        String letters = "abcdefghjkmnpqrstuvwxyz23456789";
        StringBuilder s = new StringBuilder();
        SecureRandom r = new SecureRandom();
        for (int i = 0; i < 8; i++) s.append(letters.charAt(r.nextInt(letters.length())));
        code = s.toString();
        server = new ServerSocket(0, 8, me);
        host = me.getHostAddress() + ":" + server.getLocalPort();
        Thread t = new Thread(this::listen, "phone");
        t.setDaemon(true);
        t.start();
    }

    String address() { return "http://" + host + "/" + code; }

    void close() {
        try { server.close(); } catch (IOException ignored) { }
        io.shutdown();
    }

    private void listen() {
        while (!server.isClosed()) {
            try {
                Socket s = server.accept();
                io.execute(() -> { try (Socket x = s) { serve(x); } catch (Exception ignored) { } });
            } catch (Exception e) {
                if (server.isClosed()) return;
            }
        }
    }

    private void serve(Socket s) throws Exception {
        s.setSoTimeout(15000);
        InputStream in = s.getInputStream();
        StringBuilder head = new StringBuilder();
        int b;
        while (head.length() < 16000 && (b = in.read()) >= 0) {
            head.append((char) b);
            if (head.length() >= 4 && head.substring(head.length() - 4).equals("\r\n\r\n")) break;
        }
        String[] lines = head.toString().split("\r\n");
        String[] first = lines[0].split(" ");
        int length = 0;
        boolean here = false, json = false;
        for (String l : lines) {
            String low = l.toLowerCase(java.util.Locale.ROOT);
            if (low.startsWith("content-length:")) length = Integer.parseInt(low.substring(15).trim());
            if (low.startsWith("host:")) here = low.substring(5).trim().equals(host);
            if (low.startsWith("content-type:")) json = low.contains("application/json");
        }
        if (first.length < 2 || !here || misses > 20) { reply(s, "403 Forbidden", "text/plain", "No"); return; }
        if (!first[1].equals("/" + code)) {
            if (!first[1].equals("/favicon.ico")) misses++;
            reply(s, "404 Not Found", "text/plain", "That address is not right. Use the one on the TV.");
            return;
        }
        if (first[0].equals("GET")) { reply(s, "200 OK", "text/html; charset=utf-8", PAGE); return; }
        if (!first[0].equals("POST") || !json || length <= 0 || length > MAX) { reply(s, "400 Bad Request", "text/plain", "That is too large or not understood."); return; }
        byte[] body = new byte[length];
        int at = 0, n;
        while (at < length && (n = in.read(body, at, length - at)) > 0) at += n;
        JSONObject o = new JSONObject(new String(body, 0, at, StandardCharsets.UTF_8));
        String answer;
        synchronized (this) {
            if (used || android.os.SystemClock.elapsedRealtime() > until) { reply(s, "403 Forbidden", "text/plain", "This address has been used or is too old. Open Phone on the TV again."); return; }
        if (o.has("key")) answer = got.key(o.optString("service"), o.getString("key").trim());
        else answer = got.ask(o.optString("question").trim(), o.optString("photo").isEmpty() ? null : o.optString("photo"));
            used = answer.startsWith("S");   // "Saved…" or "Sent…"; after a typing mistake the person may try again
        }
        reply(s, "200 OK", "text/plain; charset=utf-8", answer);
    }

    private static void reply(Socket s, String status, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        o.write(b);
        o.flush();
    }

    private static final String PAGE = "<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>Ask AI on your TV</title>"
            + "<style>body{font:17px/1.5 system-ui,sans-serif;margin:0 auto;max-width:34rem;padding:20px;background:#13212a;color:#f4f1ea}h1{font-size:24px}h2{font-size:19px;margin-top:36px}"
            + "textarea,input,select,button{font:inherit;width:100%;box-sizing:border-box;padding:13px;border-radius:10px;border:1px solid #45606e;background:#0c161c;color:#f4f1ea;margin:6px 0}"
            + "button{background:#e9b15b;color:#13212a;border:0;font-weight:600}a{color:#e9b15b}p.s{color:#b7c3c9;font-size:15px}output{display:block;min-height:1.5em;color:#e9b15b}</style>"
            + "<h1>Ask AI on your TV</h1><form id=q><textarea name=question rows=3 placeholder='Type a question' aria-label=Question></textarea>"
            + "<label>Photo (optional)<input type=file name=photo accept='image/*'></label><button>Send to the TV</button><output></output></form>"
            + "<h2>Connect an AI service</h2><form id=k><select name=service aria-label=Service><option value=gemini>Google Gemini (free)<option value=claude>Claude by Anthropic (paid)</select>"
            + "<p class=s id=h></p><input name=key type=password autocomplete=off placeholder='Paste the key' aria-label=Key><button>Save on the TV</button><output></output>"
            + "<p class=s>The key goes over your home Wi-Fi straight to the TV, unencrypted on the way, and is stored encrypted there. Don't do this on a public or shared network.</p></form>"
            + "<script>const H={gemini:\"Create a key at <a href='https://aistudio.google.com/apikey' target=_blank rel=noreferrer>aistudio.google.com/apikey</a> with your Google account. No card is needed. On the free plan Google may use what you ask to improve its products, so keep private things out.\","
            + "claude:\"Create a key at <a href='https://platform.claude.com/settings/keys' target=_blank rel=noreferrer>platform.claude.com</a>. You pay Anthropic for use; the smallest top-up is $5.\"};"
            + "const send=async(f,o)=>{const u=f.querySelector('output');u.textContent='Sending\u2026';try{const r=await fetch(location.pathname,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(o)});u.textContent=await r.text()}catch(e){u.textContent='The TV did not answer. Is the phone screen still open there?'}};"
            + "k.service.onchange=()=>h.innerHTML=H[k.service.value];k.service.onchange();"
            + "k.onsubmit=async e=>{e.preventDefault();await send(k,{service:k.service.value,key:k.key.value});k.key.value=''};"
            + "q.onsubmit=async e=>{e.preventDefault();let photo='';const f=q.photo.files[0];if(f){const i=await createImageBitmap(f),s=Math.min(1,1280/Math.max(i.width,i.height)),c=document.createElement('canvas');c.width=i.width*s;c.height=i.height*s;c.getContext('2d').drawImage(i,0,0,c.width,c.height);photo=c.toDataURL('image/jpeg',.82).split(',')[1]}"
            + "await send(q,{question:q.question.value,photo});q.reset()}</script></html>";
}
