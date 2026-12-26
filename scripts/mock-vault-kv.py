#!/usr/bin/env python3
"""Minimal local mock of HashiCorp Vault KV v2 for local/Postman verification.

Usage:
  python3 scripts/mock-vault-kv.py --port 18200 --token local-vault-token
Endpoints (matching PiiVaultService):
  POST   /v1/secret/data/commerce/pii/{id}   body {"data":{"value":"..."}}
  GET    /v1/secret/data/commerce/pii/{id}   -> {"data":{"data":{"value":"..."}}}
  DELETE /v1/secret/data/commerce/pii/{id}   -> 204
All requests require X-Vault-Token.
"""
import argparse
import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse

KV = {}


def make_handler(token: str):
    class Handler(BaseHTTPRequestHandler):
        def _check_token(self):
            if self.headers.get("X-Vault-Token") != token:
                self._json(403, {"errors": ["permission denied"]})
                return False
            return True

        def _json(self, status, payload):
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def _id(self):
            path = urlparse(self.path).path
            prefix = "/v1/secret/data/commerce/pii/"
            if not path.startswith(prefix):
                self._json(404, {"errors": []})
                return None
            return path[len(prefix):]

        def do_POST(self):
            if not self._check_token():
                return
            key = self._id()
            if key is None:
                return
            length = int(self.headers.get("Content-Length", "0"))
            try:
                body = json.loads(self.rfile.read(length).decode("utf-8"))
                KV[key] = body["data"]["value"]
            except Exception:
                self._json(400, {"errors": ["invalid body"]})
                return
            self._json(200, {"data": {"version": 1}})

        def do_GET(self):
            if not self._check_token():
                return
            key = self._id()
            if key is None:
                return
            if key not in KV:
                self._json(404, {"errors": []})
                return
            self._json(200, {"data": {"data": {"value": KV[key]}}})

        def do_DELETE(self):
            if not self._check_token():
                return
            key = self._id()
            if key is None:
                return
            KV.pop(key, None)
            self.send_response(204)
            self.end_headers()

        def log_message(self, fmt, *args):
            return

    return Handler


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=18200)
    parser.add_argument("--token", default="local-vault-token")
    args = parser.parse_args()
    server = ThreadingHTTPServer((args.host, args.port), make_handler(args.token))
    print(f"[mock-vault] listening on http://{args.host}:{args.port}/v1/secret/data/commerce/pii/<id> token={args.token}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
