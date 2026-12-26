#!/usr/bin/env python3
"""Mint an HS256 development JWT for local Commerce Engine verification.

This helper uses only the Python standard library (no external dependencies) and
is intended for LOCAL/DEV use only. It signs a token with a shared HMAC secret
that matches the dev auth configuration of admin-bff/management-runtime
(`CE_AUTH_HMAC_SECRET`) and commerce-runtime (`CE_IDENTITY_HMAC_SECRET`).

Examples:
  # Admin/management token (issuer ce-local-dev, audience admin-bff, acr mfa)
  python3 scripts/mint-dev-jwt.py \\
    --secret "$CE_AUTH_HMAC_SECRET" \\
    --sub dev-admin --tenant maison-a --roles sys_admin \\
    --issuer ce-local-dev --audience admin-bff --kind SERVICE \\
    --scope "order:read order:write" --acr mfa --ttl 3600

  # Commerce runtime service token (audience commerce-api, scope order:write)
  python3 scripts/mint-dev-jwt.py \\
    --secret "$CE_AUTH_HMAC_SECRET" \\
    --sub local-service --tenant maison-a --roles ops \\
    --issuer ce-local-dev --audience commerce-api --kind SERVICE \\
    --scope order:write --acr mfa --ttl 3600

The signed token is printed to stdout; diagnostics/errors go to stderr.
"""

import argparse
import base64
import hashlib
import hmac
import json
import os
import sys
import time
import uuid

DEFAULT_SECRET = os.environ.get(
    "CE_AUTH_HMAC_SECRET", "local-dev-hmac-secret-change-me-32bytes"
)
MIN_SECRET_BYTES = 32


def b64url(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def split_list(value: str):
    if value is None:
        return []
    return [part.strip() for part in value.replace(",", " ").split() if part.strip()]


def parse_args(argv=None):
    parser = argparse.ArgumentParser(
        description="Mint a signed HS256 dev JWT for local Commerce Engine verification.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=(
            "Claims include sub, preferred_username, iss, aud, iat, nbf, exp, jti, "
            "tenant, kind, roles, realm_access.roles, scope and acr.\n"
            "The secret must be at least 32 bytes for Nimbus MACVerifier compatibility."
        ),
    )
    parser.add_argument(
        "--secret",
        default=DEFAULT_SECRET,
        help=(
            "HS256 signing secret (default: $CE_AUTH_HMAC_SECRET or "
            "the local-dev default; must be >= 32 bytes)"
        ),
    )
    parser.add_argument("--sub", default="dev-admin", help="JWT subject (default: dev-admin)")
    parser.add_argument(
        "--username",
        default=None,
        help="preferred_username claim (default: value of --sub)",
    )
    parser.add_argument("--tenant", default="maison-a", help="tenant claim (default: maison-a)")
    parser.add_argument(
        "--roles",
        default="sys_admin",
        help="comma/space separated roles (default: sys_admin; pass '' for none)",
    )
    parser.add_argument(
        "--issuer", default="ce-local-dev", help="iss claim (default: ce-local-dev)"
    )
    parser.add_argument(
        "--audience", default="admin-bff", help="aud claim (default: admin-bff)"
    )
    parser.add_argument(
        "--kind",
        default="SERVICE",
        choices=["SERVICE", "CUSTOMER", "GUEST", "service", "customer", "guest"],
        help="kind claim (default: SERVICE)",
    )
    parser.add_argument(
        "--scope",
        default="",
        help="comma/space separated scope claims (e.g. 'order:write')",
    )
    parser.add_argument(
        "--acr",
        default="mfa",
        help="acr claim; include 'mfa' when MFA is required (default: mfa)",
    )
    parser.add_argument(
        "--ttl",
        type=int,
        default=3600,
        help="token lifetime in seconds (default: 3600)",
    )
    return parser.parse_args(argv)


def mint(args):
    secret_bytes = args.secret.encode("utf-8")
    if len(secret_bytes) < MIN_SECRET_BYTES:
        raise ValueError(
            f"secret must be at least {MIN_SECRET_BYTES} bytes for HS256 "
            f"(got {len(secret_bytes)} bytes)"
        )
    if args.ttl <= 0:
        raise ValueError("--ttl must be a positive integer of seconds")

    now = int(time.time())
    roles = split_list(args.roles)
    scopes = split_list(args.scope)
    username = args.username if args.username is not None else args.sub

    header = {"alg": "HS256", "typ": "JWT"}
    payload = {
        "sub": args.sub,
        "preferred_username": username,
        "iss": args.issuer,
        "aud": args.audience,
        "iat": now,
        "nbf": now,
        "exp": now + args.ttl,
        "jti": str(uuid.uuid4()),
        "tenant": args.tenant,
        "kind": args.kind.upper(),
        "roles": roles,
        "realm_access": {"roles": roles},
        "scope": " ".join(scopes),
        "acr": args.acr,
    }

    header_b64 = b64url(json.dumps(header, separators=(",", ":"), sort_keys=True).encode("utf-8"))
    payload_b64 = b64url(json.dumps(payload, separators=(",", ":"), sort_keys=True).encode("utf-8"))
    signing_input = f"{header_b64}.{payload_b64}".encode("ascii")
    signature = hmac.new(secret_bytes, signing_input, hashlib.sha256).digest()
    return f"{header_b64}.{payload_b64}.{b64url(signature)}"


def main(argv=None):
    args = parse_args(argv)
    try:
        token = mint(args)
    except ValueError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 2
    print(token)
    return 0


if __name__ == "__main__":
    sys.exit(main())
