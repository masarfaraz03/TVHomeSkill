package com.askai.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Anthropic's Messages API over plain HTTP: the official Java SDK brings Kotlin, Jackson and OkHttp, too much for a TV with little memory.
 * Earlier turns go as text only, so no thinking block outlives the turn it belongs to; inside a turn every block is returned unchanged.
 */
final class Claude implements Brain {
    static final String[][] MODELS = {   // id, name, dollars per million tokens in and out
        {"claude-opus-5-6", "Claude Opus 5.6", "4", "20"},
        {"claude-sonnet-5-6", "Claude Sonnet 5.6", "2", "10"},
        {"claude-haiku-5-5", "Claude Haiku 5.5", "0.1", "0.5"},
    };
    private final Http http = new Http();
    private final Store store;
    private final String key;
    private final int model;

    Claude(Store store, String key) {
        this.store = store;
        this.key = key;
        this.model = store.claudeModel();
    }

    @Override public void cancel() { http.cancel(); }

    @Override
    public void answer(List<Msg> chat, Tools tools, Out out) throws Exception {
        JSONArray messages = new JSONArray();
        for (Msg m : chat) {
            if (m.text.isEmpty()) continue;
            JSONArray c = new JSONArray();
            if (m.photo != null) c.put(new JSONObject().put("type", "image").put("source",
                    new JSONObject().put("type", "base64").put("media_type", "image/jpeg").put("data", m.photo)));
            c.put(new JSONObject().put("type", "text").put("text", m.text));
            messages.put(new JSONObject().put("role", m.mine ? "user" : "assistant").put("content", c));
        }
        JSONArray specs = new JSONArray()
                .put(new JSONObject().put("type", "web_search_20260318").put("name", "web_search").put("max_uses", 4))
                .put(new JSONObject().put("type", "web_fetch_20260318").put("name", "web_fetch").put("max_uses", 3).put("max_content_tokens", 15000));
        for (JSONObject t : Tools.specs(true))
            specs.put(new JSONObject().put("name", t.getString("name")).put("description", t.getString("description")).put("input_schema", t.getJSONObject("schema")));

        boolean haiku = MODELS[model][0].contains("haiku");
        JSONObject body = new JSONObject().put("model", MODELS[model][0]).put("max_tokens", 16000).put("stream", true)
                .put("system", store.instructions(true)).put("messages", messages).put("tools", specs)
                .put("output_config", new JSONObject().put("effort", "low"));   // a spoken question should not wait long
        if (!haiku) body.put("fallbacks", "default");
        String[][] headers = haiku
                ? new String[][] {{"x-api-key", key}, {"anthropic-version", "2026-10-21"}}
                : new String[][] {{"x-api-key", key}, {"anthropic-version", "2026-10-21"}, {"anthropic-beta", "server-side-fallback-2026-07-01"}};

        for (int round = 0; round < 8 && !out.stopped(); round++) {
            Turn turn = new Turn(out);
            String[] error = new String[1];
            int code = http.stream((BuildConfig.TEST_SERVER.isEmpty() ? "https://api.anthropic.com" : BuildConfig.TEST_SERVER) + "/v1/messages", headers, body.toString(), error, turn);
            if (code != 200) throw trouble(code, error[0]);
            store.spend(cost(turn.usage));
            if (turn.container != null) body.put("container", turn.container);
            JSONArray content = turn.content();
            switch (String.valueOf(turn.stop)) {
                case "pause_turn":
                    messages.put(new JSONObject().put("role", "assistant").put("content", content));
                    continue;
                case "tool_use":
                    JSONArray results = new JSONArray();
                    for (int i = 0; i < content.length(); i++) {
                        JSONObject b = content.getJSONObject(i);
                        if (!"tool_use".equals(b.optString("type"))) continue;
                        out.status(Tools.doing(b.getString("name")));
                        String r = tools.run(b.getString("name"), b.getJSONObject("input"));
                        results.put(new JSONObject().put("type", "tool_result").put("tool_use_id", b.getString("id")).put("content", r).put("is_error", r.startsWith("Error:")));
                    }
                    messages.put(new JSONObject().put("role", "assistant").put("content", content));
                    messages.put(new JSONObject().put("role", "user").put("content", results));
                    out.text("\n\n");
                    continue;
                case "refusal":
                    throw new Trouble("Claude declined to answer that one.");
                case "max_tokens":
                    out.text("\n\n(The answer was cut off because it got too long.)");
                    return;
                case "null":
                    throw new Trouble("The connection ended before the answer was complete.");
                default:
                    return;
            }
        }
        if (!out.stopped()) throw new Trouble("That took too many steps, so I stopped.");
    }

    private double cost(JSONObject u) {
        double in = Double.parseDouble(MODELS[model][2]), o = Double.parseDouble(MODELS[model][3]);
        JSONObject s = u.optJSONObject("server_tool_use");
        return ((u.optLong("input_tokens") + 1.25 * u.optLong("cache_creation_input_tokens") + 0.1 * u.optLong("cache_read_input_tokens")) * in
                + u.optLong("output_tokens") * o) / 1e6 + (s == null ? 0 : s.optLong("web_search_requests") * 0.01);
    }

    private static Trouble trouble(int code, String body) {
        String said = "";
        try { said = new JSONObject(body).getJSONObject("error").getString("message"); } catch (JSONException ignored) { }
        if (code == 401) return new Trouble("Anthropic did not accept the key. Check it in Settings.");
        if (said.contains("credit balance")) return new Trouble("The Anthropic account has no credit left. Add some under Billing at platform.claude.com.");
        if (code == 429) return new Trouble("Too many questions for the moment. Try again in a minute.");
        if (code >= 500) return new Trouble("Claude is busy right now. Try again in a moment.");
        return new Trouble("Claude answered with an error (" + code + "): " + said);
    }

    /** Puts one streamed reply back together, block by block. */
    private static final class Turn implements Http.Event {
        final Out out;
        final Map<Integer, JSONObject> blocks = new java.util.TreeMap<>();
        final Map<Integer, StringBuilder> json = new HashMap<>(), text = new HashMap<>();
        JSONObject usage = new JSONObject();
        String stop, container;

        Turn(Out out) { this.out = out; }

        @Override
        public void data(String d) throws Exception {
            JSONObject e = new JSONObject(d);
            int i = e.optInt("index");
            switch (e.getString("type")) {
                case "message_start":
                    merge(e.getJSONObject("message").optJSONObject("usage"));
                    box(e.getJSONObject("message"));
                    break;
                case "content_block_start":
                    JSONObject b = e.getJSONObject("content_block");
                    blocks.put(i, b);
                    if (b.optString("type").equals("server_tool_use")) out.status(Tools.doing(b.optString("name")));
                    if (b.optString("type").equals("thinking")) out.status("Thinking…");
                    if (b.optString("type").equals("text") && !b.optString("text").isEmpty()) out.text(b.getString("text"));
                    break;
                case "content_block_delta":
                    JSONObject x = e.getJSONObject("delta"), t = blocks.get(i);
                    if (t == null) break;
                    switch (x.getString("type")) {
                        case "text_delta":
                            text.computeIfAbsent(i, k -> new StringBuilder(t.optString("text"))).append(x.getString("text"));
                            out.text(x.getString("text"));
                            break;
                        case "input_json_delta": json.computeIfAbsent(i, k -> new StringBuilder()).append(x.getString("partial_json")); break;
                        case "thinking_delta": t.put("thinking", t.optString("thinking") + x.getString("thinking")); break;
                        case "signature_delta": t.put("signature", t.optString("signature") + x.getString("signature")); break;
                        case "citations_delta":
                            if (t.optJSONArray("citations") == null) t.put("citations", new JSONArray());
                            t.getJSONArray("citations").put(x.getJSONObject("citation"));
                            break;
                        default:
                    }
                    break;
                case "message_delta":
                    JSONObject m = e.getJSONObject("delta");
                    if (!m.isNull("stop_reason")) stop = m.getString("stop_reason");
                    box(m);
                    merge(e.optJSONObject("usage"));
                    break;
                case "error":
                    throw new Trouble("Claude is busy right now. Try again in a moment.");
                default:
            }
        }

        private void box(JSONObject o) {
            JSONObject c = o.optJSONObject("container");
            if (c != null && !c.optString("id").isEmpty()) container = c.optString("id");
        }

        private void merge(JSONObject u) throws JSONException {
            if (u == null) return;
            for (java.util.Iterator<String> k = u.keys(); k.hasNext(); ) { String n = k.next(); if (!u.isNull(n)) usage.put(n, u.get(n)); }
        }

        JSONArray content() throws Exception {
            JSONArray a = new JSONArray();
            for (Map.Entry<Integer, JSONObject> b : blocks.entrySet()) {
                StringBuilder t = text.get(b.getKey()), j = json.get(b.getKey());
                if (t != null) b.getValue().put("text", t.toString());
                if (j != null && j.length() > 0) {
                    try { b.getValue().put("input", new JSONObject(j.toString())); }
                    catch (JSONException cut) { if ("tool_use".equals(stop)) throw new Trouble("The answer arrived damaged. Please ask again."); }
                }
                a.put(b.getValue());
            }
            return a;
        }
    }
}
