package com.askai.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.format.DateUtils;
import android.text.style.StyleSpan;
import android.util.Base64;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The conversation, a row of buttons under it, and pages (settings, history, phone) over it. Opened from the Apps row it
 * fills the screen; MainActivity is the same thing as a small panel on top of whatever is on.
 */
public class Screen extends Activity {
    private static final int GOLD = 0xFFE9B15B, INK = 0xFF13212A, PAPER = 0xFFF4F1EA, SOFT = 0xFFB7C3C9, CARD = 0xFF1E303B;
    private static final int LISTEN = 7;
    private static final String[][] TONGUES = {{"", "the TV's language"}, {"en-IN", "English (India)"}, {"hi-IN", "Hindi"}, {"ur-PK", "Urdu"}};
    private static final String[] IDEAS = {"What can you do?", "What's in the news today?", "Weather in Dallas", "Open YouTube", "Tell me about the Hubble telescope"};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newCachedThreadPool();
    private Store store;
    private Voice voice;
    private FrameLayout root;
    private LinearLayout home, talk;
    private ScrollView scroll;
    private TextView service, speak, aloud, note;
    private View page;
    private Phone phone;

    private List<Msg> chat = new ArrayList<>();
    private String id = newId();
    private Job job;
    private boolean front;
    private boolean talking;   // a spoken conversation: listen again after each answer

    private SpeechRecognizer ear;   // not null while listening
    private boolean sound;          // the microphone has sent something louder than silence
    private final boolean small = this instanceof MainActivity;
    private boolean permit;    // the TV is asking whether Ask AI may use the microphone

    private static String newId() { return String.valueOf(System.currentTimeMillis()); }

    // ---- building the screen ----

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        store = new Store(this);
        voice = new Voice(this);
        voice.onBlocked = () -> note("Something is playing, so I'm not reading this aloud.");

        root = new FrameLayout(this);
        home = column();
        home.setPadding(dp(56), dp(30), dp(56), dp(28));

        if (small) { panel(); if (b == null) listenIfAsked(getIntent()); return; }

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(text("Ask AI", 24, PAPER, true), new LinearLayout.LayoutParams(0, -2, 1));
        service = text("", 14, SOFT, false);
        top.addView(service);
        home.addView(top);

        conversation();
        LinearLayout.LayoutParams grow = new LinearLayout.LayoutParams(-1, 0, 1);
        grow.setMargins(0, dp(10), 0, dp(6));
        home.addView(scroll, grow);

        note = text("", 14, GOLD, false);
        note.setMinHeight(dp(22));
        home.addView(note);

        LinearLayout bar = new LinearLayout(this);
        bar.setPadding(0, dp(8), 0, 0);
        bar.setClipToPadding(false);
        speak = button("Speak", v -> { if (ear != null) deaf(""); else if (job != null) stop(); else listen(); });
        bar.addView(speak);
        bar.addView(button("Type", v -> type()));
        bar.addView(button("Phone", v -> phonePage()));
        aloud = button("", v -> { store.aloud(!store.aloud()); if (!store.aloud()) voice.stop(); refresh(); });
        bar.addView(aloud);
        bar.addView(button("New chat", v -> fresh()));
        bar.addView(button("History", v -> historyPage()));
        bar.addView(button("Settings", v -> settingsPage()));
        home.addView(bar);

        root.addView(home);
        setContentView(root);
        draw();
        speak.requestFocus();
        if (b == null) listenIfAsked(getIntent());
    }

    private void conversation() {
        scroll = new ScrollView(this) {
            @Override public boolean onKeyDown(int k, KeyEvent e) {   // Up and Down read through the conversation, then leave it
                int d = k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : k == KeyEvent.KEYCODE_DPAD_UP ? -1 : 0;
                if (d != 0 && isFocused()) {
                    if (canScrollVertically(d)) { smoothScrollBy(0, d * getHeight() / 3); return true; }
                    if (d > 0) speak.requestFocus();
                    return true;
                }
                return super.onKeyDown(k, e);
            }

            @Override protected void onMeasure(int w, int h) {   // the panel grows with the answer, up to a part of the screen
                super.onMeasure(w, small ? View.MeasureSpec.makeMeasureSpec(dp(230), View.MeasureSpec.AT_MOST) : h);
            }
        };
        scroll.setVerticalFadingEdgeEnabled(true);
        scroll.setFadingEdgeLength(dp(28));
        scroll.setPadding(dp(4), dp(8), dp(4), dp(8));
        scroll.setBackground(rim(0, GOLD, 14));
        scroll.setDefaultFocusHighlightEnabled(false);
        talk = column();
        talk.setPadding(dp(8), dp(8), dp(8), dp(8));
        scroll.addView(talk);
    }

    /**
     * Words over a soft fade along the bottom edge. No box: what was on stays visible, and nothing at the top is covered.
     * The fade is dark enough behind the words for white text over a white picture; each word also has a shadow.
     */
    private void panel() {
        GradientDrawable fade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0x000A1218, 0xA80A1218, 0xC80A1218, 0xD00A1218, 0xDC0A1218});
        home.setBackground(fade);
        home.setPadding(dp(56), dp(64), dp(56), dp(24));
        conversation();
        scroll.setVisibility(View.GONE);
        scroll.setBackground(rim(0, 0x66FFFFFF, 14));
        home.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(12), 0, 0);
        bar.setClipToPadding(false);
        bar.setClipChildren(false);
        home.setClipChildren(false);
        home.setClipToPadding(false);
        orb = new ImageView(this);
        orb.setImageResource(R.drawable.mic);
        orb.setPadding(dp(9), dp(9), dp(9), dp(9));
        orb.setBackground(shape(GOLD, 0, 22));
        LinearLayout.LayoutParams o = new LinearLayout.LayoutParams(dp(42), dp(42));
        o.setMargins(dp(8), 0, dp(18), 0);
        bar.addView(orb, o);
        note = shadow(text("", 20, PAPER, false));
        note.setMaxLines(2);
        note.setEllipsize(android.text.TextUtils.TruncateAt.START);   // the newest words of a long question
        bar.addView(note, new LinearLayout.LayoutParams(0, -2, 1));
        service = shadow(text("", 12, SOFT, false));
        service.setPadding(dp(14), 0, dp(16), 0);
        bar.addView(service);
        speak = clear("Speak", v -> { if (ear != null) deaf(""); else if (job != null) stop(); else listen(); });
        bar.addView(speak);
        bar.addView(clear("Type", v -> type()));
        bar.addView(clear("More", v -> startActivity(new Intent(this, Screen.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))));
        aloud = button("", v -> { });
        home.addView(bar);
        root.addView(home, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);
        home.setAlpha(0);
        home.setTranslationY(dp(40));
        home.animate().alpha(1).translationY(0).setDuration(220);
        if (last != null && System.currentTimeMillis() - lastAt < 3 * 60000) { chat = last; id = lastId; }   // "how long did it take?" still makes sense
        note("");
        refresh();
        speak.requestFocus();
        soon();
    }

    private ImageView orb;

    /** A button that lets the picture through until it is the chosen one. */
    private TextView clear(String s, View.OnClickListener click) {
        TextView b = button(s, click);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_focused}, shape(GOLD, 0, 22));
        d.addState(new int[0], shape(0x2EFFFFFF, 0, 22));
        b.setBackground(d);
        return b;
    }

    private TextView shadow(TextView t) {
        t.setShadowLayer(dp(3), 0, dp(1), 0xE6000000);
        return t;
    }

    /** The microphone grows with the voice, so it is plain to see that something is heard. */
    private void pulse(float db) {
        if (orb == null) return;
        float f = 1 + Math.max(0, Math.min(10, db)) / 28f;
        orb.animate().scaleX(f).scaleY(f).setDuration(90);
    }

    private static List<Msg> last;
    private static String lastId;
    private static long lastAt;

    /** The panel leaves by itself when nobody uses it. */
    private final Runnable leave = () -> {
        if (ear != null || job != null || voice.speaking() || permit || !hasWindowFocus()) soon();
        else finishAndRemoveTask();
    };

    private void soon() {
        main.removeCallbacks(leave);
        if (small) main.postDelayed(leave, 25000);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        soon();
        return super.dispatchKeyEvent(e);
    }

    /** The remote's button (Home Plus sends this): start listening at once. */
    static final String LISTEN_NOW = "com.askai.tv.LISTEN";

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        listenIfAsked(i);
    }

    private void listenIfAsked(Intent i) {
        if (i == null || !LISTEN_NOW.equals(i.getAction())) return;
        if (job != null) stop();
        closePage();
        listen();
    }

    private void refresh() {
        service.setText(small && store.service().equals(Store.FREE) ? "Free AI: OVHcloud or Pollinations" : store.brainName());
        speak.setText(job != null || ear != null ? "Stop" : "Speak");
        if (orb != null) orb.setAlpha(ear != null ? 1f : 0.6f);
        aloud.setText(store.aloud() ? "Read aloud: on" : "Read aloud: off");
    }

    /** The conversation from the start, or the welcome when there is none. */
    private void draw() {
        talk.removeAllViews();
        scroll.setFocusable(!chat.isEmpty());
        if (chat.isEmpty()) {
            TextView t = text("What would you like to know?", 32, PAPER, false);
            t.setPadding(0, dp(18), 0, dp(4));
            talk.addView(t);
            talk.addView(text("Press Speak and talk into the remote, or pick one of these."
                    + (store.service().equals(Store.FREE) ? "\n" + Free.NOTICE : ""), 16, SOFT, false));
            LinearLayout line = null;
            java.util.LinkedHashSet<String> ideas = new java.util.LinkedHashSet<>(store.usual());   // the person's own usual questions first
            for (String s : IDEAS) if (ideas.stream().noneMatch(x -> x.equalsIgnoreCase(s.replace("?", "")))) ideas.add(s);
            int i = -1;
            for (String s : ideas) {
                if (++i == 6) break;
                if (i % 3 == 0) {
                    line = new LinearLayout(this);
                    line.setPadding(0, dp(i == 0 ? 20 : 10), 0, 0);
                    talk.addView(line);
                }
                line.addView(button(s, v -> ask(s, null)));
            }
        } else for (Msg m : chat) bubble(m);
        refresh();
        scroll.post(() -> scroll.scrollTo(0, chat.isEmpty() ? 0 : talk.getHeight()));   // not fullScroll: that also moves the highlight
    }

    private TextView bubble(Msg m) {
        if (m.photo != null) {
            byte[] jpg = Base64.decode(m.photo, 0);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = 2;
            ImageView v = new ImageView(this);
            v.setImageBitmap(BitmapFactory.decodeByteArray(jpg, 0, jpg.length, o));
            v.setAdjustViewBounds(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(150));
            lp.topMargin = dp(12);
            talk.addView(v, lp);
        }
        TextView t = text("", m.mine ? small ? 16 : 18 : 22, m.mine ? GOLD : PAPER, false);
        if (small) shadow(t);
        t.setText(m.mine ? m.text : pretty(m.text));
        t.setLineSpacing(0, 1.18f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(m.mine ? 18 : 4);
        lp.rightMargin = dp(60);
        talk.addView(t, lp);
        return t;
    }

    /** Markdown the model lets slip: bold, headings and bullets; everything else as it came. */
    private static CharSequence pretty(String s) {
        s = s.replaceAll("(?m)^#{1,6}\\s*(.+)$", "**$1**").replaceAll("(?m)^\\s*[-*]\\s+", "•  ").trim();
        SpannableStringBuilder b = new SpannableStringBuilder();
        String[] part = s.split("\\*\\*", -1);
        for (int i = 0; i < part.length; i++) {
            int at = b.length();
            b.append(part[i]);
            if (i % 2 == 1) b.setSpan(new StyleSpan(Typeface.BOLD), at, b.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return b;
    }

    // ---- asking ----

    /**
     * Listens inside this screen. Google's own voice bar is not used: it cannot listen for this app, and it
     * covers the screen with a box where typing goes nowhere.
     */
    private void listen() {
        voice.stop();
        if (ear != null) return;
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permit = true;
            requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, LISTEN);
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { noEar(); return; }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        String t = TONGUES[store.tongue() % TONGUES.length][0];
        if (!t.isEmpty()) i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, t);
        sound = false;
        SpeechRecognizer r = ear = SpeechRecognizer.createSpeechRecognizer(this);
        r.setRecognitionListener(new Hearing(r));
        note.setTextSize(small ? 20 : 22);
        note("Starting the microphone…");
        speak.requestFocus();
        refresh();
        try { r.startListening(i); } catch (RuntimeException e) { deaf(""); noEar(); return; }
        main.postDelayed(() -> { if (ear == r) unheard(SpeechRecognizer.ERROR_SPEECH_TIMEOUT); }, 20000);   // never listen for ever
    }

    private void noEar() { note("Voice input is not available on this TV. Use Type or Phone."); }

    /** Stops listening and lets the microphone go. */
    private void deaf(String why) {
        SpeechRecognizer r = ear;
        ear = null;
        pulse(0);
        if (r != null) try { r.cancel(); r.destroy(); } catch (RuntimeException gone) { /* the speech service has ended by itself */ }
        if (!small) note.setTextSize(14);
        note(why);
        refresh();
    }

    private void unheard(int error) {
        boolean again = talking;
        talking = false;
        android.util.Log.i("AskAI", "listening ended, code " + error + ", sound " + sound);   // never the words
        String why;
        if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER)
            why = "The TV's speech service can't be reached. Check the internet connection, or use Type.";
        else if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) why = "The TV did not let Ask AI use the microphone. Use Type or Phone.";
        else if (error != SpeechRecognizer.ERROR_NO_MATCH && error != SpeechRecognizer.ERROR_SPEECH_TIMEOUT) why = "The microphone did not start (code " + error + "). Press Speak to try again, or use Type.";
        else if (again) why = "Press Speak to go on.";
        else why = "I didn't hear any words. Press Speak and talk close to the remote, or use Type.";
        deaf(why);
    }

    private final class Hearing implements RecognitionListener {
        final SpeechRecognizer mine;
        boolean words;

        Hearing(SpeechRecognizer mine) { this.mine = mine; }

        private String first(Bundle b) {
            ArrayList<String> l = b == null ? null : b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
            return l == null || l.isEmpty() || l.get(0) == null ? "" : l.get(0).trim();
        }

        @Override public void onReadyForSpeech(Bundle b) { if (ear == mine) note("Listening. Talk into the remote now."); }
        @Override public void onBeginningOfSpeech() { sound = true; }
        @Override public void onRmsChanged(float db) { if (db > 2) sound = true; if (ear == mine) pulse(db); }
        @Override public void onBufferReceived(byte[] b) { }
        @Override public void onEndOfSpeech() { if (ear == mine && !words) note("One moment…"); }
        @Override public void onEvent(int type, Bundle b) { }
        @Override public void onError(int error) { if (ear == mine) unheard(error); }

        @Override public void onPartialResults(Bundle b) {
            String s = first(b);
            if (ear != mine || s.isEmpty()) return;
            words = true;
            note("“" + s + "”");
        }

        @Override public void onResults(Bundle b) {
            if (ear != mine) return;
            String s = first(b);
            if (s.isEmpty()) { unheard(SpeechRecognizer.ERROR_NO_MATCH); return; }
            deaf("");
            ask(s, null);
            talking = store.goOn();
        }
    }

    @Override
    public void onRequestPermissionsResult(int request, String[] names, int[] given) {
        super.onRequestPermissionsResult(request, names, given);
        permit = false;
        if (request != LISTEN || given.length == 0) return;
        if (given[0] == PackageManager.PERMISSION_GRANTED) main.postDelayed(() -> { if (!isFinishing()) listen(); }, 500);
        else note("Ask AI can't hear you until you allow the microphone. Press Speak to be asked again, or use Type.");
    }

    private void type() {
        if (ear != null) deaf("");
        EditText e = field("Type a question", false);
        AlertDialog d = new AlertDialog.Builder(this).setTitle("Your question").setView(framed(e))
                .setPositiveButton("Ask", (x, w) -> ask(e.getText().toString(), null)).setNegativeButton("Cancel", null).create();
        showTyping(d, e);
    }

    private void ask(String q, String photo) {
        q = q.trim();
        if (q.isEmpty() && photo == null) return;
        if (q.isEmpty()) q = "What is in this photo?";
        if (ear != null) deaf("");
        store.asked(q);
        talking = false;
        if (job != null) stop();
        closePage();
        if (chat.isEmpty() || small) talk.removeAllViews();   // the panel shows one question at a time; the AI still gets the others
        scroll.setVisibility(View.VISIBLE);
        for (Msg m : chat) if (photo != null) m.photo = null;   // one photo at a time is enough to hold
        Msg mine = new Msg(true, q);
        mine.photo = photo;
        chat.add(mine);
        bubble(mine);
        Msg answer = new Msg(false, "");
        TextView view = bubble(answer);
        scroll.setFocusable(!small);
        note("");
        voice.begin(store.aloud());
        job = new Job(answer, view, new ArrayList<>(chat));
        chat.add(answer);
        speak.requestFocus();
        refresh();
        follow(view);
        io.execute(job);
    }

    private void stop() {
        if (ear != null) deaf("");
        Job j = job;
        talking = false;
        voice.stop();
        if (j == null) return;
        j.halted = true;
        if (j.brain != null) j.brain.cancel();
        finish(j, "Stopped.");
    }

    /** One question on its way to an answer. Text is gathered and shown at most ten times a second. */
    private final class Job implements Runnable, Brain.Out {
        final Msg answer;
        final TextView view;
        final List<Msg> sent;
        final StringBuilder fresh = new StringBuilder();
        volatile Brain brain;
        volatile boolean halted;
        boolean queued;
        Tools tools;

        Job(Msg answer, TextView view, List<Msg> sent) {
            this.answer = answer;
            this.view = view;
            this.sent = sent.size() > 24 ? sent.subList(sent.size() - 23, sent.size()) : sent;   // 23: starts with a question
        }

        @Override
        public void run() {
            String wrong = "";
            try {
                tools = new Tools(getApplicationContext(), store);
                Msg q = sent.get(sent.size() - 1);
                if (q.photo == null && Commands.run(q.text, tools, this)) return;
                brain = store.brain();
                brain.answer(sent, tools, this);
            } catch (Brain.Trouble t) {
                wrong = t.getMessage();
            } catch (java.io.IOException e) {
                wrong = "I can't reach the internet service right now. Check the TV's connection and try again.";
            } catch (Exception e) {
                wrong = "Something went wrong with that answer. Please try again.";
            } finally {
                String w = wrong;
                main.post(() -> { show(); if (!halted) finish(this, w); });
            }
        }

        @Override public void text(String more) {
            synchronized (fresh) {
                fresh.append(more);
                if (queued) return;
                queued = true;
            }
            main.postDelayed(this::show, 100);
        }

        @Override public void status(String s) { main.post(() -> { if (job == this) note(s); }); }
        @Override public boolean stopped() { return halted; }

        private int shown;
        private boolean typing;

        /** Types the answer out letter by letter, faster when a lot is waiting. */
        private void typed() {
            int all = answer.text.length();
            shown = Math.min(all, shown + Math.max(2, (all - shown) / 40));
            view.setText(pretty(answer.text.substring(0, shown)));
            follow(view);
            if (shown < all) main.postDelayed(this::typed, 33);
            else typing = false;
        }

        private void show() {
            String s;
            synchronized (fresh) {
                queued = false;
                s = fresh.toString();
                fresh.setLength(0);
            }
            if (s.isEmpty() || halted) return;
            if (answer.text.isEmpty()) { note(""); s = s.replaceFirst("^\\s+", ""); }
            answer.text += s;
            voice.more(s);
            if (!typing) { typing = true; typed(); }
        }
    }

    /** Keeps the newest words in view, but never pushes the start of the answer off the screen, and leaves someone reading alone. */
    private void follow(View answer) {
        scroll.post(() -> {
            if (small) scroll.setFocusable(talk.getHeight() > scroll.getHeight());   // nothing to scroll, nothing to choose
            if (scroll.isFocused()) return;
            int end = talk.getHeight() + scroll.getPaddingTop() + scroll.getPaddingBottom() - scroll.getHeight();
            scroll.scrollTo(0, Math.max(0, Math.min(end, answer.getTop() - dp(40))));
        });
    }

    private void finish(Job j, String wrong) {
        if (job != j) return;
        job = null;
        soon();
        j.answer.text = j.answer.text.trim();
        note(wrong);
        voice.end();
        if (j.answer.text.isEmpty()) {
            chat.remove(j.answer);
            talk.removeView(j.view);
            chat.remove(chat.size() - 1);   // the unanswered question stays on screen but is not sent again
            if (!wrong.isEmpty() && !j.halted) voice.stop();
        } else {
            List<Msg> copy = new ArrayList<>(chat);
            String now = id;
            io.execute(() -> store.save(now, copy));
        }
        refresh();
        if (j.tools != null && !j.halted && (j.tools.press != null || j.tools.media != 0)) { talking = false; behind(j.tools, 0); return; }
        Intent go = j.tools == null || j.halted ? null : j.tools.launch;
        if (go != null) { talking = false; open(go, 0); }
        else if (talking) main.postDelayed(() -> goOn(j.answer), 400);
    }

    /** After a spoken question: once the answer has been read out, listen for the next one. Silence ends the conversation. */
    private void goOn(Msg after) {
        if (!talking || !front || job != null || page != null || chat.isEmpty() || chat.get(chat.size() - 1) != after) return;
        if (voice.speaking()) main.postDelayed(() -> goOn(after), 300);
        else if (store.aloud()) listen();   // when nothing is read out, the person is still reading
    }

    /** Steps back to the app that was on, then sends it the media key or presses the button asked for. */
    private void behind(Tools t, int waited) {
        if (!front || job != null) return;
        if (waited < 900 || voice.speaking() && waited < 8000) { main.postDelayed(() -> behind(t, waited + 300), 300); return; }
        moveTaskToBack(true);
        if (t.press != null) { Press.later(t.press); return; }
        main.postDelayed(() -> {
            android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
            for (int a : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) am.dispatchMediaKeyEvent(new KeyEvent(a, t.media));
        }, 900);
    }

    /** Opens the app asked for once the last words are spoken. */
    private void open(Intent go, int waited) {
        if (!front || job != null) return;
        if (voice.speaking() && waited < 8000) { main.postDelayed(() -> open(go, waited + 300), 300); return; }
        if (waited < 900) { main.postDelayed(() -> open(go, waited + 900), 900); return; }
        try { startActivity(go); } catch (RuntimeException e) { note("That app would not open."); }
    }

    private void fresh() {
        stop();
        chat = new ArrayList<>();
        id = newId();
        note("");
        draw();
    }

    private void note(String s) { note.setText(small && s.isEmpty() ? "Ask AI" : s); }

    // ---- pages over the conversation ----

    private LinearLayout openPage(String title, String under) {
        closePage();
        if (ear != null) deaf("");
        voice.stop();
        LinearLayout p = column();
        p.setBackgroundResource(R.drawable.bg);
        p.setPadding(dp(56), dp(30), dp(56), 0);
        p.addView(text(title, 26, PAPER, false));
        if (under != null) {
            TextView u = text(under, 15, SOFT, false);
            u.setPadding(0, dp(4), dp(120), 0);
            p.addView(u);
        }
        ScrollView s = new ScrollView(this);
        s.setFocusable(false);
        s.setClipToPadding(false);
        s.setPadding(0, dp(12), 0, dp(28));
        LinearLayout rows = column();
        s.addView(rows);
        p.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        page = p;
        root.addView(p);
        home.setVisibility(View.INVISIBLE);   // so the remote cannot wander behind the page
        return rows;
    }

    private void closePage() {
        if (phone != null) { phone.close(); phone = null; }
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (page == null) return;
        root.removeView(page);
        page = null;
        home.setVisibility(View.VISIBLE);
        speak.requestFocus();
        if (chat.isEmpty()) draw(); else refresh();
    }

    private void row(LinearLayout rows, String name, String detail, View.OnClickListener click) {
        LinearLayout r = column();
        r.setPadding(dp(18), dp(11), dp(18), dp(11));
        r.setFocusable(true);
        r.setDefaultFocusHighlightEnabled(false);
        r.setBackground(rim(CARD, GOLD, 12));
        r.addView(text(name, 18, PAPER, false));
        if (detail != null) r.addView(text(detail, 14, SOFT, false));
        r.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(640), -2);
        lp.bottomMargin = dp(8);
        rows.addView(r, lp);
        if (rows.getChildCount() == 1) r.requestFocus();
    }

    private void settingsPage() {
        LinearLayout r = openPage("Settings", null);
        String on = store.service();
        row(r, (on.equals(Store.FREE) ? "✓  " : "") + "Free AI, no sign-in", "About two questions a minute. " + Free.NOTICE, v -> { store.service(Store.FREE); settingsPage(); });
        row(r, (on.equals(Store.GEMINI) ? "✓  " : "") + "Google Gemini", store.hasKey(Store.GEMINI)
                ? "Connected. Free; Google may use what you ask to improve its products. OK to use it." : "Free with a Google account. Not connected.", v -> choose(Store.GEMINI));
        row(r, (on.equals(Store.CLAUDE) ? "✓  " : "") + "Claude", store.hasKey(Store.CLAUDE)
                ? String.format(java.util.Locale.US, "Connected. About $%.2f used from this TV this month. OK to use it.", store.spent()) : "Paid, with web search. Not connected.", v -> choose(Store.CLAUDE));
        row(r, "Claude model: " + Claude.MODELS[store.claudeModel()][1], "Press OK to change. Opus is the strongest; Haiku is the fastest and cheapest.", v -> {
            store.claudeModel((store.claudeModel() + 1) % Claude.MODELS.length);
            ((TextView) ((ViewGroup) v).getChildAt(0)).setText("Claude model: " + Claude.MODELS[store.claudeModel()][1]);
        });
        row(r, "I speak: " + TONGUES[store.tongue() % TONGUES.length][1], "Press OK to change the language the microphone listens for.", v -> {
            store.tongue((store.tongue() + 1) % TONGUES.length);
            ((TextView) ((ViewGroup) v).getChildAt(0)).setText("I speak: " + TONGUES[store.tongue()][1]);
        });
        row(r, "Keep listening after an answer: " + (store.goOn() ? "on" : "off"), "For a conversation without pressing Speak each time. Works with Read aloud on.", v -> {
            store.goOn(!store.goOn());
            ((TextView) ((ViewGroup) v).getChildAt(0)).setText("Keep listening after an answer: " + (store.goOn() ? "on" : "off"));
        });
        row(r, "Learning: " + (store.learning() ? "on" : "off"), "Remembers what you tell it, past conversations and your usual questions. Kept only on this TV.", v -> {
            store.learning(!store.learning());
            ((TextView) ((ViewGroup) v).getChildAt(0)).setText("Learning: " + (store.learning() ? "on" : "off"));
        });
        row(r, "Things I remember", store.facts().size() + " saved. OK to see or remove them.", v -> factsPage());
        for (String s : new String[] {Store.GEMINI, Store.CLAUDE}) if (store.hasKey(s))
            row(r, "Remove the " + (s.equals(Store.GEMINI) ? "Gemini" : "Claude") + " key from this TV", null, v -> sure("Remove this key from the TV?", () -> { store.dropKey(s); settingsPage(); }));
        row(r, "Press buttons in other apps: " + (Press.ready() ? "on" : "off"), "Say \"press\" and the button's name. OK opens the TV's Accessibility settings, where only you can switch Ask AI on. It asks for OK before anything that may cost money or can't be undone.", v -> {
            try { startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)); } catch (RuntimeException e) { note("This TV has no such page."); }
        });
        row(r, "Changes saved for Claude to build", "Bigger wishes for the TV. Nothing here is done yet.", v -> wishesPage());
        row(r, "What this app can't do", "Buy things, sign in, send messages, type passwords, or write programs. Many apps, Netflix among them, don't show the TV their buttons, so it can't press them. Answers can be wrong, so check what matters.", v -> { });
    }

    private void wishesPage() {
        LinearLayout r = openPage("Saved for Claude to build", null);
        java.io.File f = HomeScreen.file(this);
        String all = "";
        try { if (f.exists()) all = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).trim(); } catch (java.io.IOException e) { note("The list can't be read."); }
        if (!all.isEmpty()) {
            for (String s : all.split("\n")) row(r, s.length() > 18 ? s.substring(18) : s, s.length() > 16 ? s.substring(0, 16) : null, v -> { });
            row(r, "Clear this list", null, v -> sure("Clear the list of saved changes?", () -> { f.delete(); wishesPage(); }));
        }
        row(r, all.isEmpty() ? "Nothing saved. Back to settings" : "Back to settings", null, v -> settingsPage());
    }

    private void choose(String s) {
        if (store.hasKey(s)) { store.service(s); settingsPage(); }
        else connectPage(s);
    }

    private void connectPage(String s) {
        boolean g = s.equals(Store.GEMINI);
        LinearLayout r = openPage(g ? "Connect Google Gemini" : "Connect Claude", g
                ? "On your phone, open aistudio.google.com/apikey, sign in with Google and create a key. No card is needed. Then give the key to this TV:"
                : "On your phone, open platform.claude.com, add credit under Billing ($5 minimum) and create a key under API keys. Then give the key to this TV:");
        row(r, "Paste it from my phone", "The easy way: scan a code and paste.", v -> phonePage());
        row(r, "Type it with the remote", "Keys are long, so this takes a while.", v -> {
            EditText e = field("Key", true);
            AlertDialog d = new AlertDialog.Builder(this).setTitle("Key").setView(framed(e))
                    .setPositiveButton("Save", (x, w) -> { String k = e.getText().toString().trim(); io.execute(() -> { String said = saveKey(s, k); main.post(() -> { closePage(); note(said); }); }); })
                    .setNegativeButton("Cancel", null).create();
            showTyping(d, e);
        });
    }

    /** Off the main thread. */
    private String saveKey(String s, String key) {
        if (!s.equals(Store.GEMINI) && !s.equals(Store.CLAUDE)) return "Choose a service first.";
        if (key.length() < 20 || key.length() > 400 || !key.matches("[\\x21-\\x7e]+")) return "That doesn't look like a complete key. Copy it again and paste all of it.";
        if (s.equals(Store.GEMINI) && key.startsWith("sk-ant")) return "That is a Claude key. Choose Claude in the list and paste it again.";
        if (s.equals(Store.CLAUDE) && !key.startsWith("sk-ant-")) return "Claude keys start with sk-ant-. Copy it again and paste all of it.";
        try {
            store.saveKey(s, key);
        } catch (Exception e) {
            return "The TV could not save the key.";
        }
        main.post(() -> { if (phone == null) refresh(); });
        return "Saved on the TV. Ask a question to try it.";
    }

    private void factsPage() {
        List<String> f = store.facts();
        LinearLayout r = openPage("Things I remember", f.isEmpty() ? "Nothing yet. Say \"remember that…\", or just tell me things about yourself." : "OK on one to remove it. Stored only on this TV; Gemini or Claude see them with each question, the free AI only those that fit it.");
        for (String s : f) row(r, s, null, v -> sure("Forget this?\n\n" + s, () -> { store.forget(s); factsPage(); }));
        row(r, "Clear everything learned", null, v -> sure("Forget all facts, the weather city and your usual questions? This can't be undone. Conversations are deleted under History.", () -> { store.clearLearned(); factsPage(); }));
        row(r, "Back to settings", null, v -> settingsPage());
    }

    private void historyPage() {
        LinearLayout r = openPage("History", "The last 100 conversations, kept only on this TV.");
        io.execute(() -> {
            List<Store.Saved> all = store.saved();
            main.post(() -> {
                if (page == null || r.getParent() == null || r.getParent().getParent() != page) return;
                for (Store.Saved s : all) row(r, s.title.length() > 70 ? s.title.substring(0, 70) + "…" : s.title,
                        DateUtils.getRelativeTimeSpanString(s.when).toString(), v -> { stop(); id = s.id; chat = store.load(s.id); note(""); closePage(); draw(); });
                if (!all.isEmpty()) row(r, "Delete all conversations", null, v -> sure("Delete all conversations from this TV? This can't be undone.", () -> {
                    for (Store.Saved s : store.saved()) store.delete(s.id);
                    fresh();
                    closePage();
                }));
                else row(r, "No conversations yet", null, v -> closePage());
            });
        });
    }

    private void phonePage() {
        LinearLayout r = openPage("Use your phone", "Paste a key, type a question or send a photo. Your phone must be on the same Wi-Fi as the TV. This works only while this screen is open.");
        try {
            phone = new Phone(this, new Phone.Got() {
                @Override public String key(String s, String k) {
                    String said = saveKey(s, k);
                    if (said.startsWith("Saved")) main.postDelayed(() -> { if (phone != null) { closePage(); note(said); } }, 1200);
                    return said;
                }
                @Override public String ask(String q, String photo) {
                    if (q.isEmpty() && photo == null) return "Type a question or choose a photo first.";
                    if (q.length() > 4000) return "That is too long.";
                    main.postDelayed(() -> { if (phone != null) Screen.this.ask(q, photo); }, 400);   // after the phone has its reply
                    return "Sent. The answer is on the TV. To send another, open Phone there again.";
                }
            });
            String a = phone.address();
            BitMatrix m = new QRCodeWriter().encode(a, BarcodeFormat.QR_CODE, 0, 0);
            int n = m.getWidth(), k = 8;
            Bitmap bmp = Bitmap.createBitmap(n * k, n * k, Bitmap.Config.RGB_565);
            for (int y = 0; y < n * k; y++) for (int x = 0; x < n * k; x++) bmp.setPixel(x, y, m.get(x / k, y / k) ? Color.BLACK : Color.WHITE);
            LinearLayout line = new LinearLayout(this);
            line.setGravity(Gravity.CENTER_VERTICAL);
            ImageView v = new ImageView(this);
            v.setImageBitmap(bmp);
            line.addView(v, new LinearLayout.LayoutParams(dp(230), dp(230)));
            LinearLayout side = column();
            side.setPadding(dp(32), 0, 0, 0);
            side.addView(text("Scan this with your phone's camera", 20, PAPER, false));
            side.addView(text("or open this address in its browser:", 16, SOFT, false));
            side.addView(text(a, 22, GOLD, false));
            line.addView(side);
            r.addView(line);
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } catch (Exception e) {
            r.addView(text("This needs the TV to be on your home network. " + (e.getMessage() == null ? "" : e.getMessage()), 18, PAPER, false));
        }
        TextView done = button("Done", v -> closePage());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(16);
        r.addView(done, lp);
        done.requestFocus();
    }

    private void sure(String what, Runnable yes) {
        new AlertDialog.Builder(this).setMessage(what).setPositiveButton("Yes", (d, w) -> yes.run()).setNegativeButton("No", null).show()
                .getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus();
    }

    // ---- life of the screen ----

    @Override
    public void onBackPressed() {
        if (page != null) closePage();
        else if (small) { stop(); finishAndRemoveTask(); }   // one Back and it is gone
        else if (job != null || ear != null || voice.speaking()) stop();
        else super.onBackPressed();
    }

    @Override protected void onResume() { super.onResume(); front = true; refresh(); }

    @Override
    protected void onPause() {
        front = false;
        if (ear != null) deaf("");   // never listens behind another screen
        super.onPause();
    }

    @Override
    protected void onStop() {
        voice.stop();
        if (phone != null) closePage();
        super.onStop();
        if (small && !permit) finishAndRemoveTask();
    }

    @Override
    protected void onDestroy() {
        if (job != null) { job.halted = true; if (job.brain != null) job.brain.cancel(); }
        if (phone != null) phone.close();
        if (small && !chat.isEmpty() && job == null) { last = chat; lastId = id; lastAt = System.currentTimeMillis(); }
        main.removeCallbacks(leave);
        voice.close();
        io.shutdown();
        super.onDestroy();
    }

    // ---- small pieces ----

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView text(String s, int sp, int color, boolean strong) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (strong) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private GradientDrawable shape(int fill, int line, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (line != 0) g.setStroke(dp(2), line);
        return g;
    }

    private StateListDrawable rim(int fill, int focus, int radius) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[] {android.R.attr.state_focused}, shape(fill, focus, radius));
        s.addState(new int[0], shape(fill, 0, radius));
        return s;
    }

    private TextView button(String s, View.OnClickListener click) {
        TextView b = text(s, 16, PAPER, false);
        b.setPadding(dp(18), dp(9), dp(18), dp(10));
        b.setFocusable(true);
        b.setDefaultFocusHighlightEnabled(false);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_focused}, shape(GOLD, 0, 22));
        d.addState(new int[0], shape(CARD, 0, 22));
        b.setBackground(d);
        b.setTextColor(new ColorStateList(new int[][] {{android.R.attr.state_focused}, {}}, new int[] {INK, PAPER}));
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(10);
        b.setLayoutParams(lp);
        return b;
    }

    private EditText field(String hint, boolean secret) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextSize(20);
        e.setInputType(secret ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setImeOptions(EditorInfo.IME_ACTION_DONE);
        return e;
    }

    private View framed(View v) {
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(22), dp(8), dp(22), 0);
        f.addView(v);
        return f;
    }

    private void showTyping(AlertDialog d, EditText e) {
        boolean[] done = new boolean[1];   // some keyboards report Enter twice
        e.setOnEditorActionListener((v, a, k) -> { if (!done[0]) d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); return done[0] = true; });
        d.show();
        e.requestFocus();
        e.postDelayed(() -> getSystemService(InputMethodManager.class).showSoftInput(e, 0), 250);
    }
}
