package com.askai.tv;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Google's Interactions API. store=false: the conversation is sent each time and not kept as a stored interaction. */
final class Gemini implements Brain {
    static final String MODEL = "gemini-helium", NAME = "Gemini Helium";
    private final Http http = new Http();
    private final Store store;
    private final String key;

    Gemini(Store store, String key) {
        this.store = store;
        this.key = key;
    }

    @Override public void cancel() { http.cancel(); }

    @Override
    public void answer(List<Msg> chat, Tools tools, Out out) throws Exception {
        JSONArray input = new JSONArray();
        for (Msg m : chat) {
            if (m.text.isEmpty()) continue;
            JSONArray c = new JSONArray();
            if (m.photo != null) c.put(new JSONObject().put("type", "image").put("mime_type", "image/jpeg").put("data", m.photo));
            c.put(new JSONObject().put("type", "text").put("text", m.text));
            input.put(new JSONObject().put("type", m.mine ? "user_input" : "model_output").put("content", c));
        }
        JSONArray specs = new JSONArray();
        for (JSONObject t : Tools.specs(false))
            specs.put(new JSONObject().put("type", "function").put("name", t.getString("name")).put("description", t.getString("description")).put("parameters", t.getJSONObject("schema")));
        JSONObject body = new JSONObject().put("model", MODEL).put("store", false).put("stream", true)
                .put("system_instruction", store.instructions(false)).put("input", input).put("tools", specs);
        String[][] headers = {{"x-goog-api-key", key}, {"Api-Revision", "2026-05-20"}};

        for (int round = 0; round < 8 && !out.stopped(); round++) {
            Turn turn = new Turn(out);
            String[] error = new String[1];
            int code = http.stream((BuildConfig.TEST_SERVER.isEmpty() ? "https://generativelanguage.googleapis.com" : BuildConfig.TEST_SERVER)
                    + "/v1beta/interactions?alt=sse", headers, body.toString(), error, turn);
            if (code != 200) throw trouble(code, error[0]);
            if (turn.status == null) throw new Trouble("The connection ended before the answer was complete.");
            JSONArray results = new JSONArray();
            for (JSONObject s : turn.steps()) {
                input.put(s);
                if (!"function_call".equals(s.optString("type"))) continue;
                out.status(Tools.doing(s.getString("name")));
                String r = tools.run(s.getString("name"), s.getJSONObject("arguments"));
                results.put(new JSONObject().put("type", "function_result").put("name", s.getString("name")).put("call_id", s.getString("id"))
                        .put("result", new JSONArray().put(new JSONObject().put("type", "text").put("text", r))));
            }
            if (results.length() == 0) {
                if (!turn.spoke) throw new Trouble("Gemini did not give an answer to that one.");
                return;
            }
            for (int i = 0; i < results.length(); i++) input.put(results.get(i));
            if (turn.spoke) out.text("\n\n");
        }
        if (!out.stopped()) throw new Trouble("That took too many steps, so I stopped.");
    }

    private static Trouble trouble(int code, String body) {
        String said = "";
        try {
            Object o = new org.json.JSONTokener(body).nextValue();
            JSONObject e = o instanceof JSONArray ? ((JSONArray) o).getJSONObject(0) : (JSONObject) o;
            said = e.getJSONObject("error").getString("message");
        } catch (Exception ignored) { }
        if (said.contains("API key") || code == 401 || code == 403) return new Trouble("Google did not accept the key. Check it in Settings.");
        if (code == 429) return new Trouble("The free limit is used up for now. Try again in a minute, or tomorrow if it keeps happening.");
        if (code >= 500) return new Trouble("Gemini is busy right now. Try again in a moment.");
        return new Trouble("Gemini answered with an error (" + code + "): " + said);
    }

    private static final class Turn implements Http.Event {
        final Out out;
        final Map<Integer, JSONObject> steps = new TreeMap<>();
        final Map<Integer, StringBuilder> args = new HashMap<>(), text = new HashMap<>();
        String status;
        boolean spoke;

        Turn(Out out) { this.out = out; }

        @Override
        public void data(String d) throws Exception {
            JSONObject e = new JSONObject(d);
            int i = e.optInt("index");
            switch (e.optString("event_type")) {
                case "step.start":
                    JSONObject s = e.getJSONObject("step");
                    steps.put(i, s);
                    if (s.optString("type").equals("thought")) out.status("Thinking…");
                    break;
                case "step.delta":
                    JSONObject x = e.getJSONObject("delta"), t = steps.get(i);
                    if (t == null) break;
                    switch (x.optString("type")) {
                        case "text":
                            text.computeIfAbsent(i, k -> new StringBuilder()).append(x.getString("text"));
                            spoke = true;
                            out.text(x.getString("text"));
                            break;
                        case "arguments_delta": args.computeIfAbsent(i, k -> new StringBuilder()).append(x.getString("arguments")); break;
                        case "thought_signature": t.put("signature", x.getString("signature")); break;
                        default:
                    }
                    break;
                case "interaction.completed":
                    status = e.getJSONObject("interaction").optString("status", "completed");
                    break;
                case "error":
                    throw new Trouble("Gemini is busy right now. Try again in a moment.");
                default:
            }
        }

        Iterable<JSONObject> steps() throws Exception {
            for (Map.Entry<Integer, JSONObject> s : steps.entrySet()) {
                StringBuilder t = text.get(s.getKey()), a = args.get(s.getKey());
                if (t != null) s.getValue().put("content", new JSONArray().put(new JSONObject().put("type", "text").put("text", t.toString())));
                if (a != null && a.length() > 0) {
                    try { s.getValue().put("arguments", new JSONObject(a.toString())); }
                    catch (JSONException cut) { throw new Trouble("The answer arrived damaged. Please ask again."); }
                }
            }
            return steps.values();
        }
    }
}
