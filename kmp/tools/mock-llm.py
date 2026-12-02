#!/usr/bin/env python3
"""A mock OpenAI-compatible chat endpoint for local UI verification.

First call asks for `read_page(1)`; the follow-up (which contains a tool result) answers with
text that quotes the tool output, so the app's whole stream + tool loop can be exercised
without an API key.
"""
import json
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, fmt, *args):
        pass

    def _send_event(self, payload: str):
        data = f"data: {payload}\n\n".encode()
        self.wfile.write(data)
        self.wfile.flush()

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0") or 0)
        body = json.loads(self.rfile.read(length) or b"{}")
        messages = body.get("messages", [])
        has_tool_result = any(m.get("role") == "tool" for m in messages)

        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-cache")
        self.send_header("Connection", "close")
        self.end_headers()

        if not has_tool_result:
            self._send_event(json.dumps({
                "choices": [{"delta": {"tool_calls": [{
                    "index": 0,
                    "id": "call_mock_1",
                    "type": "function",
                    "function": {"name": "read_page", "arguments": "{\"page\":1}"},
                }]}}],
            }))
            self._send_event(json.dumps({"choices": [{"delta": {}, "finish_reason": "tool_calls"}]}))
        else:
            tool_text = next(m.get("content", "") for m in messages if m.get("role") == "tool")
            answer = "这是 mock 模型的回答。工具返回的开头是：" + tool_text[:80].replace("\n", " ")
            for piece in [answer[i:i + 12] for i in range(0, len(answer), 12)]:
                self._send_event(json.dumps({"choices": [{"delta": {"content": piece}}]}))
            self._send_event(json.dumps({"choices": [{"delta": {}, "finish_reason": "stop"}]}))

        self._send_event(json.dumps({"choices": [], "usage": {"prompt_tokens": 10, "completion_tokens": 20}}))
        self._send_event("[DONE]")
        self.close_connection = True


if __name__ == "__main__":
    port = int(os.environ.get("LLM_PORT", "8081"))
    print(f"mock LLM on http://127.0.0.1:{port}/v1", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
