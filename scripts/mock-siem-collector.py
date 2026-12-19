#!/usr/bin/env python3
"""Minimal local mock SIEM collector for local/Postman verification.

Usage:
  python3 scripts/mock-siem-collector.py --port 18300 --out /tmp/ce-siem-audit.jsonl
Then start a runtime with CE_AUDIT_SIEM_URL=http://127.0.0.1:18300/audit
and CE_AUDIT_SIEM_TOKEN/CE_AUDIT_SIEM_SECRET optionally; events are appended as JSON lines.
"""
import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path


def make_handler(out_path: Path, required_token: str):
    class Handler(BaseHTTPRequestHandler):
        def do_POST(self):
            if self.path != "/audit":
                self.send_response(404)
                self.end_headers()
                return
            if required_token:
                auth = self.headers.get("Authorization", "")
                if auth != f"Bearer {required_token}":
                    self.send_response(401)
                    self.end_headers()
                    return
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length)
            try:
                event = json.loads(raw.decode("utf-8"))
            except Exception:
                self.send_response(400)
                self.end_headers()
                return
            with out_path.open("a", encoding="utf-8") as fh:
                fh.write(json.dumps(event, ensure_ascii=False) + "\n")
            print(f"[mock-siem] {event.get('tenantId')} {event.get('action')} {event.get('outcome')} {event.get('detail')}")
            self.send_response(204)
            self.end_headers()

        def log_message(self, fmt, *args):
            return

    return Handler


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=18300)
    parser.add_argument("--out", default="/tmp/ce-siem-audit.jsonl")
    parser.add_argument("--token", default="")
    args = parser.parse_args()
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    server = ThreadingHTTPServer((args.host, args.port), make_handler(out, args.token))
    print(f"[mock-siem] listening on http://{args.host}:{args.port}/audit -> {out}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
