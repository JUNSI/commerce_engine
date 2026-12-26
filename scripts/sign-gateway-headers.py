#!/usr/bin/env python3
"""Sign admin-bff trusted gateway headers for local/Postman verification.

Canonical string fields (LF separated, empty for missing):
 userId, username, roles, tenant, maison, storeScope, channelScope, brandScope,
 method, path, timestamp
Signature = lowercase hex HMAC-SHA256(gatewaySecret, canonical)
"""
import argparse
import hashlib
import hmac
import time


def canonical(user_id, username, roles, tenant, maison, store_scope, channel_scope,
              brand_scope, method, path, timestamp):
    return "\n".join([
        user_id or "", username or "", roles or "", tenant or "", maison or "",
        store_scope or "", channel_scope or "", brand_scope or "",
        method or "", path or "", timestamp or "",
    ])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--secret", required=True)
    parser.add_argument("--user-id", default="gw-admin")
    parser.add_argument("--username", default="gw-admin")
    parser.add_argument("--roles", default="sys_admin")
    parser.add_argument("--tenant", default="maison-a")
    parser.add_argument("--maison", default="")
    parser.add_argument("--store-scope", default="")
    parser.add_argument("--channel-scope", default="")
    parser.add_argument("--brand-scope", default="")
    parser.add_argument("--method", default="GET")
    parser.add_argument("--path", default="/admin/api/v1/orders")
    parser.add_argument("--timestamp", default="")
    args = parser.parse_args()
    ts = args.timestamp or str(int(time.time()))
    msg = canonical(args.user_id, args.username, args.roles, args.tenant, args.maison,
                    args.store_scope, args.channel_scope, args.brand_scope,
                    args.method, args.path, ts)
    sig = hmac.new(args.secret.encode(), msg.encode(), hashlib.sha256).hexdigest()
    print(f"X-Gateway-Timestamp: {ts}")
    print(f"X-Gateway-Signature: sha256={sig}")
    print(f"X-User-Id: {args.user_id}")
    print(f"X-Username: {args.username}")
    print(f"X-Roles: {args.roles}")
    print(f"X-CE-Tenant-Id: {args.tenant}")


if __name__ == "__main__":
    main()
