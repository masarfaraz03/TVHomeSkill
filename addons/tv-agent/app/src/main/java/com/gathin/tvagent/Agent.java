package com.gathin.tvagent;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.os.Bundle;
import android.util.Log;
import android.view.accessibility.AccessibilityNodeInfo;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.models.messages.CacheControlEphemeral;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * One voice session: what the user says, plus the screen and the app list, goes to Claude; Claude's tool calls
 * (open an app, click a numbered item, type, scroll, back, home, volume, sleep, ask a question) run on the TV, and
 * its final words are spoken. The session keeps listening after each answer until the user says stop or is silent.
 */
final class Agent {
    static final String PREFS = "agent";
    static final String DEFAULT_MODEL = "claude-opus-5-5";
    private static final int MAX_STEPS = 12;

    private static final String SYSTEM = String.join("\n",
            "You are TV Agent, a voice assistant running on the user's Android TV. The user speaks to you through the "
                    + "remote's microphone and hears your replies through the TV speakers, so everything you write as "
                    + "plain text is read aloud: keep it to one or two short spoken sentences, with no lists, markdown, "
                    + "emoji or item numbers.",
            "Each user turn and each tool result includes the current screen as numbered lines ([id] kind \"label\" "
                    + "flags). Use those ids with click, type_text and scroll. Ids change after every action, so always "
                    + "use ids from the latest screen.",
            "Do what the user asks with the tools. When the request is ambiguous or several items match, call ask_user "
                    + "with one short question that names the choices, then act on the answer. Don't ask when the "
                    + "intent is clear.",
            "To open an app, use open_app with a package from the installed apps list. To find content inside an app, "
                    + "open it, then use its search field (type_text) or click what is on screen.",
            "Only call sleep_tv when the user clearly asks to turn the TV off or go to sleep.",
            "Reply in the language the user speaks. When the task is done, say briefly what you did.");

    private final AgentService svc;
    private final Screen screen = new Screen();

    Agent(AgentService svc) {
        this.svc = svc;
    }

    // Created only when the user lets a request go to Claude; a session that stays local makes no network call.
    private AnthropicClient client;
    private MessageCreateParams.Builder conversation;

    /**
     * Every request is tried on the TV first (LocalCommands). Claude is used only when the user asks for it by name
     * ("ask Claude ...") or says yes when offered, for that one request.
     */
    void run() {
        LocalCommands local = new LocalCommands(svc, screen);
        String heard = svc.listen();
        while (heard != null && svc.isRunning()) {
            if (isStop(heard)) {
                svc.speak("Okay, goodbye.");
                return;
            }
            String reply;
            String forClaude = claudeRequest(heard);
            if (forClaude != null) {
                if (forClaude.isEmpty()) {
                    svc.speak("What should I ask Claude?");
                    forClaude = svc.listen();
                    if (forClaude == null) return;
                }
                reply = claude(forClaude);
            } else {
                LocalCommands.Result r = local.handle(heard);
                Log.i(AgentService.TAG, (r != null ? "handled locally: " : "not handled locally: ") + heard);
                if (r != null && r.reply.equals("@sleep")) {
                    svc.speak("Turning the TV off. Goodbye.");
                    svc.stop();
                    // Standby on a TV, as the launcher's "sleep" key action does (Android 9 and later).
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                    return;
                }
                if (r != null) {
                    reply = r.reply;
                } else {
                    svc.speak("I can't do that on my own. Should I ask Claude? That uses your API key.");
                    String answer = svc.listen();
                    reply = answer != null && isYes(answer) ? claude(heard) : "Okay, I won't use Claude.";
                }
            }
            if (!svc.isRunning()) return;
            svc.speak(reply);
            heard = svc.listen();
        }
    }

    /** One request handled by Claude, with the screen and app list; the Claude conversation lasts the session. */
    private String claude(String request) {
        Log.i(AgentService.TAG, "sent to Claude: " + request);
        if (client == null) {
            String key = svc.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("api_key", "");
            if (key.isEmpty()) return "Claude isn't set up. Add an API key with the set key script.";
            String model = svc.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("model", DEFAULT_MODEL);
            client = AnthropicOkHttpClient.builder()
                    .apiKey(key)
                    .timeout(Duration.ofSeconds(90))
                    .build();
            conversation = MessageCreateParams.builder()
                    .model(model)
                    .maxTokens(16000L)
                    .system(SYSTEM)
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                    .cacheControl(CacheControlEphemeral.builder().build())
                    // Refusals fall back to another model on the server instead of ending the turn.
                    .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                    .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
            for (Tool t : tools()) conversation.addTool(t);
            conversation.addUserMessage("User said: \"" + request + "\"\n\n" + appList() + '\n' + readScreen());
        } else {
            conversation.addUserMessage("User said: \"" + request + "\"\n\n" + readScreen());
        }
        return think(client, conversation);
    }

    /** "ask Claude to open ...", "Claude, ...", "hey Claude ...": the request after the name, "" for the name alone. */
    static String claudeRequest(String heard) {
        String t = LocalCommands.normalize(heard);
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^(?:hey |ok |okay )?(?:ask |use )?(?:claude|cloud|clawed)(?:\\s+(?:to|please|and))?\\s*(.*)$")
                .matcher(t);
        return m.find() ? m.group(1).trim() : null;
    }

    private static boolean isYes(String s) {
        String t = LocalCommands.normalize(s);
        return t.matches("^(yes|yeah|yep|sure|ok|okay|go ahead|do it|please|yes please|ask claude|ask it|haan|ha|ji)( .*)?$");
    }

    /** Runs Claude's tool calls until it answers in words; returns those words. */
    private String think(AnthropicClient client, MessageCreateParams.Builder conversation) {
        for (int step = 0; step < MAX_STEPS && svc.isRunning(); step++) {
            svc.showStatus("Thinking…", "");
            Message response;
            try {
                response = client.messages().create(conversation.build());
            } catch (com.anthropic.errors.UnauthorizedException e) {
                Log.e(AgentService.TAG, "Claude request failed", e);
                return "Claude didn't accept the API key. Please set a new key with the set key script.";
            } catch (com.anthropic.errors.RateLimitException e) {
                Log.e(AgentService.TAG, "Claude request failed", e);
                return "Claude is busy right now. Please try again in a minute.";
            } catch (com.anthropic.errors.AnthropicServiceException e) {
                Log.e(AgentService.TAG, "Claude request failed", e);
                String m = String.valueOf(e.getMessage()).toLowerCase(Locale.ROOT);
                if (m.contains("credit balance")) return "Your Anthropic account is out of credits. Please add credits in the Anthropic console billing page.";
                return "Sorry, Claude returned an error. Please try again.";
            } catch (Exception e) {
                Log.e(AgentService.TAG, "Claude request failed", e);
                return "Sorry, I couldn't reach Claude. Check the TV's internet connection.";
            }
            conversation.addMessage(response);
            String stop = response.stopReason().map(Object::toString).orElse("");
            if (stop.equals("refusal")) return "Sorry, I can't help with that.";

            StringBuilder said = new StringBuilder();
            List<ContentBlockParam> results = new ArrayList<>();
            for (ContentBlock block : response.content()) {
                block.text().ifPresent(t -> said.append(t.text()));
                block.toolUse().ifPresent(use -> results.add(ContentBlockParam.ofToolResult(runTool(use))));
            }
            if (results.isEmpty()) {
                if (stop.equals("max_tokens")) return "Sorry, that answer ran too long.";
                return said.length() > 0 ? said.toString().trim() : "Done.";
            }
            conversation.addUserMessageOfBlockParams(results);
        }
        return "I stopped there; that took too many steps.";
    }

    // ---- tools ------------------------------------------------------------------------------------------

    private static List<Tool> tools() {
        List<Tool> t = new ArrayList<>();
        t.add(tool("open_app", "Open an installed app by its package name.",
                props("package", str("Package name from the installed apps list")), "package"));
        t.add(tool("click", "Select (press OK on) a numbered item on the current screen.",
                props("id", integer("Item id from the latest screen")), "id"));
        t.add(tool("type_text", "Type text into a numbered text field, e.g. a search box.",
                props("id", integer("Text field id from the latest screen"), "text", str("Text to type")), "id", "text"));
        t.add(tool("scroll", "Scroll a list or page to show more items.",
                props("id", integer("Scrollable item id, or -1 for the first scrollable on screen"),
                        "direction", Map.of("type", "string", "enum", List.of("forward", "backward"))), "direction"));
        t.add(tool("go_back", "Press Back.", props(), (String[]) new String[0]));
        t.add(tool("go_home", "Go to the Home screen.", props(), (String[]) new String[0]));
        t.add(tool("volume", "Change the TV volume.",
                props("action", Map.of("type", "string", "enum", List.of("up", "down", "mute", "unmute"))), "action"));
        t.add(tool("sleep_tv", "Turn the TV off (standby). Only when the user asks for it.", props(), (String[]) new String[0]));
        t.add(tool("ask_user", "Ask the user one short spoken question and wait for the spoken answer.",
                props("question", str("The question to speak")), "question"));
        return t;
    }

    private ToolResultBlockParam runTool(ToolUseBlock use) {
        Map<?, ?> in;
        try {
            in = use._input().convert(Map.class);
        } catch (Exception e) {
            in = Map.of();
        }
        if (in == null) in = Map.of();
        String outcome;
        boolean error = false;
        try {
            outcome = act(use.name(), in);
        } catch (Exception e) {
            outcome = "Failed: " + e.getMessage();
            error = true;
        }
        if (outcome.startsWith("Failed")) error = true;
        Log.i(AgentService.TAG, use.name() + " " + in + " -> " + outcome);
        return ToolResultBlockParam.builder()
                .toolUseId(use.id())
                .content(outcome)
                .isError(error)
                .build();
    }

    private String act(String name, Map<?, ?> in) {
        switch (name) {
            case "ask_user": {
                svc.speak(String.valueOf(in.get("question")));
                String answer = svc.listen();
                return (answer == null ? "The user did not answer." : "User answered: \"" + answer + "\"") + "\n\n" + readScreen();
            }
            case "open_app": {
                String pkg = String.valueOf(in.get("package"));
                PackageManager pm = svc.getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                if (i == null) return "Failed: " + pkg + " is not installed or has no launcher entry.";
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                svc.startActivity(i);
                return settled(2500);
            }
            case "click": {
                AccessibilityNodeInfo n = node(in);
                if (n == null) return "Failed: no item with that id on the latest screen.";
                boolean ok = svc.onMain(() -> click(n));
                return ok ? settled(1200) : "Failed: that item could not be selected.\n\n" + readScreen();
            }
            case "type_text": {
                AccessibilityNodeInfo n = node(in);
                if (n == null) return "Failed: no item with that id on the latest screen.";
                Bundle args = new Bundle();
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, String.valueOf(in.get("text")));
                boolean ok = svc.onMain(() -> {
                    n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                    return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
                });
                return ok ? settled(1500) : "Failed: could not type there.\n\n" + readScreen();
            }
            case "scroll": {
                AccessibilityNodeInfo n = node(in);
                if (n == null) n = firstScrollable();
                if (n == null) return "Failed: nothing on screen scrolls.";
                int action = "backward".equals(in.get("direction"))
                        ? AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD : AccessibilityNodeInfo.ACTION_SCROLL_FORWARD;
                AccessibilityNodeInfo target = n;
                boolean ok = svc.onMain(() -> target.performAction(action));
                return ok ? settled(900) : "Failed: it did not scroll (already at the end?).\n\n" + readScreen();
            }
            case "go_back":
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                return settled(900);
            case "go_home":
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME);
                return settled(1200);
            case "volume": {
                String a = String.valueOf(in.get("action"));
                int dir = a.equals("up") ? AudioManager.ADJUST_RAISE : a.equals("down") ? AudioManager.ADJUST_LOWER
                        : a.equals("mute") ? AudioManager.ADJUST_MUTE : AudioManager.ADJUST_UNMUTE;
                return svc.volume(dir, dir == AudioManager.ADJUST_RAISE || dir == AudioManager.ADJUST_LOWER ? 3 : 1);
            }
            case "sleep_tv":
                svc.speak("Turning the TV off. Goodbye.");
                svc.stop();
                // Standby on a TV, as the launcher's "sleep" key action does (Android 9 and later).
                svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
                return "The TV is going to standby.";
            default:
                return "Failed: unknown tool " + name;
        }
    }

    /** Click the node, or the nearest clickable ancestor (TV rows often make the parent clickable). */
    private static boolean click(AccessibilityNodeInfo n) {
        for (AccessibilityNodeInfo c = n; c != null; c = c.getParent()) {
            if (c.isClickable() && c.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
        }
        return n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    private AccessibilityNodeInfo node(Map<?, ?> in) {
        Object id = in.get("id");
        if (!(id instanceof Number)) return null;
        return screen.get(((Number) id).intValue());
    }

    private AccessibilityNodeInfo firstScrollable() {
        for (int i = 0; ; i++) {
            AccessibilityNodeInfo n = screen.get(i);
            if (n == null) return null;
            if (n.isScrollable()) return n;
        }
    }

    private String settled(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) { }
        return "Done.\n\n" + readScreen();
    }

    private String readScreen() {
        return svc.onMain(() -> screen.describe(svc));
    }

    private String appList() {
        PackageManager pm = svc.getPackageManager();
        Map<String, String> apps = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (String cat : new String[] {Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (ResolveInfo r : pm.queryIntentActivities(i, 0)) {
                String pkg = r.activityInfo.packageName;
                if (!pkg.equals(svc.getPackageName())) apps.putIfAbsent(r.loadLabel(pm).toString(), pkg);
            }
        }
        StringBuilder sb = new StringBuilder("Installed apps (label = package):\n");
        for (Map.Entry<String, String> e : apps.entrySet()) sb.append(e.getKey()).append(" = ").append(e.getValue()).append('\n');
        return sb.toString();
    }

    private static boolean isStop(String s) {
        String t = s.toLowerCase(Locale.ROOT).trim();
        return t.equals("stop") || t.equals("cancel") || t.equals("bye") || t.equals("goodbye") || t.equals("exit")
                || t.equals("nothing") || t.equals("that's all") || t.equals("no thanks") || t.equals("close");
    }

    // ---- schema helpers ---------------------------------------------------------------------------------

    private static Tool tool(String name, String description, Map<String, Object> props, String... required) {
        Tool.InputSchema.Properties.Builder p = Tool.InputSchema.Properties.builder();
        for (Map.Entry<String, Object> e : props.entrySet()) p.putAdditionalProperty(e.getKey(), JsonValue.from(e.getValue()));
        return Tool.builder()
                .name(name)
                .description(description)
                .inputSchema(Tool.InputSchema.builder().properties(p.build()).required(List.of(required)).build())
                .build();
    }

    private static Map<String, Object> props(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static Map<String, Object> str(String description) {
        return Map.of("type", "string", "description", description);
    }

    private static Map<String, Object> integer(String description) {
        return Map.of("type", "integer", "description", description);
    }
}
