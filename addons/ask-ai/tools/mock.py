#!/usr/bin/env python3
"""Pretends to be both AI services, for testing the debug build in the emulator. No key and no cost. Prints what the app sent, minus keys."""
import json, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

LONG = ("**The Moon** is Earth's only natural satellite. It formed about 4.5 billion years ago. " * 3 + "\n\n- First point\n- Second point\n\n") * 4

def last_text(items, mine):
    for m in reversed(items):
        if mine(m):
            c = m["content"]
            return c if isinstance(c, str) else " ".join(x.get("text", "") for x in c)
    return ""

class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass

    def sse(self, events):
        self.send_response(200); self.send_header("content-type", "text/event-stream"); self.end_headers()
        for kind, e in events:
            self.wfile.write(f"event: {kind}\ndata: {json.dumps(e)}\n\n".encode()); self.wfile.flush(); time.sleep(.05)

    def fail(self, code, body):
        b = json.dumps(body).encode()
        self.send_response(code); self.send_header("content-length", str(len(b))); self.end_headers(); self.wfile.write(b)

    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers["content-length"])))
        claude = self.path == "/v1/messages"
        turns = body["messages"] if claude else body["input"]
        print(json.dumps({"path": self.path, "beta": self.headers.get("anthropic-beta"), "model": body["model"], "keys": sorted(body), "tools": len(body["tools"]),
              "turns": [{**t, "content": str(t.get("content"))[:300]} if "content" in t else t for t in turns]}, ensure_ascii=False)[:3000], flush=True)
        q = last_text(turns, lambda m: (m.get("role") == "user" and any(x.get("type") == "text" for x in m["content"])) if claude else m["type"] == "user_input").lower()
        done = (turns[-1]["role"] == "user" and turns[-1]["content"][0].get("type") == "tool_result") if claude else turns[-1]["type"] == "function_result"
        if "bad key" in q:
            return self.fail(401 if claude else 400, {"error": {"message": "API key not valid." if not claude else "invalid x-api-key"}})
        if "limit" in q: return self.fail(429, {"error": {"message": "rate"}})
        tool = None if done else ("open_app", {"name": "settings"}) if "settings" in q else ("get_weather", {"city": "Dallas"}) if "weather" in q else ("remember", {"fact": "Tea without sugar"}) if "remember" in q else None
        text = LONG if "long" in q else ("Done, using the tool result." if done else f"You asked: {q}. This is a test answer. It has three sentences.")
        (self.claude if claude else self.gemini)(tool, text, "cut" in q, "refuse" in q)

    def claude(self, tool, text, cut, refuse):
        u = {"input_tokens": 3000, "output_tokens": 1}
        ev = [("message_start", {"type": "message_start", "message": {"id": "m", "role": "assistant", "content": [], "usage": u}}),
              ("content_block_start", {"type": "content_block_start", "index": 0, "content_block": {"type": "thinking", "thinking": "", "signature": ""}}),
              ("content_block_delta", {"type": "content_block_delta", "index": 0, "delta": {"type": "signature_delta", "signature": "SIG"}}),
              ("content_block_stop", {"type": "content_block_stop", "index": 0})]
        if tool:
            s = json.dumps(tool[1])
            ev += [("content_block_start", {"type": "content_block_start", "index": 1, "content_block": {"type": "tool_use", "id": "t1", "name": tool[0], "input": {}}})]
            ev += [("content_block_delta", {"type": "content_block_delta", "index": 1, "delta": {"type": "input_json_delta", "partial_json": p}}) for p in ("", s[:5], s[5:])]
        else:
            ev += [("content_block_start", {"type": "content_block_start", "index": 1, "content_block": {"type": "text", "text": ""}})]
            ev += [("content_block_delta", {"type": "content_block_delta", "index": 1, "delta": {"type": "text_delta", "text": w + " "}}) for w in text.split(" ")]
        ev += [("content_block_stop", {"type": "content_block_stop", "index": 1})]
        if not cut:
            ev += [("message_delta", {"type": "message_delta", "delta": {"stop_reason": "refusal" if refuse else "tool_use" if tool else "end_turn"}, "usage": {"output_tokens": 200}}), ("message_stop", {"type": "message_stop"})]
        self.sse(ev)

    def gemini(self, tool, text, cut, refuse):
        ev = [("step.start", {"event_type": "step.start", "index": 0, "step": {"type": "thought"}}),
              ("step.delta", {"event_type": "step.delta", "index": 0, "delta": {"type": "thought_signature", "signature": "SIG"}}), ("step.stop", {"event_type": "step.stop", "index": 0})]
        if tool:
            s = json.dumps(tool[1])
            ev += [("step.start", {"event_type": "step.start", "index": 1, "step": {"type": "function_call", "id": "c1", "name": tool[0], "arguments": {}}})]
            ev += [("step.delta", {"event_type": "step.delta", "index": 1, "delta": {"type": "arguments_delta", "arguments": p}}) for p in (s[:5], s[5:])]
        elif not refuse:
            ev += [("step.start", {"event_type": "step.start", "index": 1, "step": {"type": "model_output"}})]
            ev += [("step.delta", {"event_type": "step.delta", "index": 1, "delta": {"type": "text", "text": w + " "}}) for w in text.split(" ")]
        if not cut: ev += [("interaction.completed", {"event_type": "interaction.completed", "interaction": {"id": "i", "status": "requires_action" if tool else "completed"}})]
        self.sse(ev)

ThreadingHTTPServer(("127.0.0.1", 8099), H).serve_forever()
