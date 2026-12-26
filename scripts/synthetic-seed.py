#!/usr/bin/env python3
"""Idempotent synthetic-data initializer/verifier for the Commerce Engine local stack.

Requires the runtime stack started with CE_SYNTHETIC_ENABLED=true (see
scripts/run-local-h2-verify.sh). It only writes through the public management
API via the dev login; it never inserts real customer data or production
credentials. `--reset` restarts the local H2 stack (in-memory databases) before
re-seeding. Repeated runs must return the same synthetic seed version and
resource counts.
"""

import argparse
import base64
import hashlib
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ADMIN_URL = os.environ.get("CE_ADMIN_URL", "http://127.0.0.1:8104").rstrip("/")
MGMT_URL = os.environ.get("CE_MANAGEMENT_URL", "http://127.0.0.1:8113").rstrip("/")
COMMERCE_URL = os.environ.get("CE_COMMERCE_URL", "http://127.0.0.1:8110").rstrip("/")
INTEGRATION_URL = os.environ.get("CE_INTEGRATION_URL", "http://127.0.0.1:8112").rstrip("/")
SEED_VERSION = "synthetic-v1.1"


ALLOWED_ENVIRONMENTS = {"local", "dev", "test", "ci", "sit", "staging", "nonprod", "non-production"}


def guard_non_production():
    env_name = (os.environ.get("CE_ENV") or "local").strip().lower()
    if env_name in {"prod", "production"} or env_name not in ALLOWED_ENVIRONMENTS:
        sys.exit(
            f"Refusing to run synthetic seed with CE_ENV={env_name!r}; "
            f"allowed environments: {sorted(ALLOWED_ENVIRONMENTS)}"
        )
    for name, url in (
        ("CE_ADMIN_URL", ADMIN_URL),
        ("CE_MANAGEMENT_URL", MGMT_URL),
        ("CE_COMMERCE_URL", COMMERCE_URL),
        ("CE_INTEGRATION_URL", INTEGRATION_URL),
    ):
        if "prod" in url.lower() and "nonprod" not in url.lower():
            sys.exit(f"Refusing to use a production-looking {name}: {url}")
        if not url.startswith(("http://127.0.0.1", "http://localhost", "https://", "http://")):
            sys.exit(f"Invalid {name}: {url}")


def jwt_claims(token):
    """Read non-sensitive routing claims (tenant/workspace) from a dev JWT without verifying it here."""
    try:
        part = token.split(".")[1]
        padded = part + "=" * ((4 - len(part) % 4) % 4)
        raw = base64.urlsafe_b64decode(padded.encode())
        claims = json.loads(raw.decode())
        return claims if isinstance(claims, dict) else {}
    except Exception:
        return {}


def call(method, url, token=None, tenant=None, body=None, headers=None):
    h = {"Content-Type": "application/json"}
    if token:
        h["Authorization"] = f"Bearer {token}"
    if tenant:
        h["X-CE-Tenant-Id"] = tenant
        h["X-CE-Maison-Id"] = tenant
    if headers:
        h.update(headers)
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, headers=h, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            raw = resp.read().decode()
            return resp.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as e:
        raw = e.read().decode()
        try:
            return e.code, json.loads(raw)
        except Exception:
            return e.code, raw
    except urllib.error.URLError as e:
        sys.exit(f"Cannot reach {url}: {e.reason}. Start the local stack first.")


def login(username, password):
    status, payload = call("POST", f"{ADMIN_URL}/admin/api/v1/auth/login",
                           body={"username": username, "password": password})
    if status != 200 or not payload or not payload.get("data", {}).get("success"):
        sys.exit(f"Dev login failed ({status}): {payload}")
    return payload["data"]["token"]


def admin_tenant(token):
    claims = jwt_claims(token)
    return str(claims.get("tenant") or os.environ.get("CE_SEED_TENANT") or "maison-a").strip()


def workspaces(token):
    status, payload = call("GET", f"{MGMT_URL}/api/v1/workspaces", token=token, tenant=admin_tenant(token))
    if status != 200:
        sys.exit(f"Unable to list workspaces ({status}): {payload}")
    return payload.get("data") or []


def session(token, workspace_id):
    status, payload = call("POST", f"{MGMT_URL}/api/v1/workspaces/{workspace_id}/session",
                           token=token, tenant=admin_tenant(token), body={})
    if status != 200:
        sys.exit(f"Unable to open workspace session {workspace_id} ({status}): {payload}")
    return payload["data"]


def summarize(admin_token):
    ws_list = workspaces(admin_token)
    if not ws_list:
        sys.exit("No synthetic workspaces found. Start the stack with CE_SYNTHETIC_ENABLED=true.")
    summary = {"seedVersion": SEED_VERSION, "workspaces": [], "syntheticOnly": True}
    for ws in ws_list:
        if not ws.get("synthetic"):
            sys.exit(f"Workspace {ws.get('id')} is not marked synthetic=true; refusing to mix with real data")
        summary["workspaces"].append({
            "id": ws["id"],
            "type": ws["type"],
            "tenantId": ws["tenantId"],
            "brands": [b.get("id") for b in ws.get("brands") or []],
        })
    group_token = None
    price_session = None
    for ws in ws_list:
        data = session(admin_token, ws["id"])
        if not isinstance(data.get("token"), str) or not data["token"].strip():
            sys.exit(f"Workspace session {ws['id']} did not return a scoped token")
        claims = jwt_claims(data["token"])
        if claims.get("workspaceId") and claims.get("workspaceId") != ws["id"]:
            sys.exit(f"Workspace session token scope mismatch for {ws['id']}: {claims.get('workspaceId')}")
        if ws["type"] == "group":
            group_token = data["token"]
        if ws["type"] == "maison":
            tenant = ws["tenantId"]
            if price_session is None:
                price_session = (data["token"], tenant)
            maison = ws.get("maisonId") or tenant
            st, cfg = call("GET", f"{MGMT_URL}/api/v1/config/effective?tenantId={tenant}&maisonId={maison}&channelType=web",
                           token=data["token"], tenant=tenant)
            if st != 200:
                sys.exit(f"Effective config failed for {ws['id']}: {cfg}")
            st, rel = call("GET", f"{MGMT_URL}/api/v1/policy-releases?tenantId={tenant}&maisonId={maison}",
                           token=data["token"], tenant=tenant)
            if st != 200 or not any(r.get("status") == "ACTIVE" for r in rel.get("data") or []):
                sys.exit(f"Active policy release missing for {ws['id']}: {rel}")
            st, land = call("GET", f"{INTEGRATION_URL}/api/v1/integrations/landscape",
                            token=data["token"], tenant=tenant)
            if st != 200 or not land.get("data"):
                sys.exit(f"Connector landscape missing for {ws['id']}: {land}")
            entry = {
                "tenantId": tenant,
                "capabilityRows": len(data.get("capabilities") or []),
                "brands": len(data.get("brands") or []),
                "effectiveConfigKeys": len(cfg.get("data") or []),
                "policyReleases": len(rel.get("data") or []),
                "connectors": len(land.get("data") or []),
            }
            summary.setdefault("maisons", {})[ws["id"]] = entry
        else:
            summary["groupCapabilityRows"] = len(data.get("capabilities") or [])
    if not group_token:
        sys.exit("Synthetic group workspace session is required to verify reference data")
    st, ref = call("GET", f"{MGMT_URL}/api/v1/synthetic/reference-data",
                   token=group_token, tenant="group")
    if st != 200 or not ref or not ref.get("data"):
        sys.exit(f"Synthetic reference data missing ({st}): {ref}")
    reference = ref["data"]
    if not reference.get("syntheticOnly") or reference.get("seedVersion") != SEED_VERSION:
        sys.exit(f"Unexpected synthetic reference seed metadata: {reference.get('seedVersion')}")
    maisons = reference.get("maisons") or []
    if len(maisons) != 2:
        sys.exit(f"Expected 2 synthetic maisons, found {len(maisons)}")
    reference_counts = {
        "seedVersion": reference.get("seedVersion"),
        "source": reference.get("source"),
        "maisons": len(maisons),
        "channelsPerMaison": len(reference.get("channels") or []),
        "storesPerBrand": {},
        "registeredIdentities": 0,
        "vicIdentities": 0,
        "sellingEntities": 0,
        "merchants": 0,
        "products": len(reference.get("products") or []),
        "omsBindings": {},
        "ownershipFacts": len(reference.get("ownershipFacts") or []),
    }
    for maison in maisons:
        if not maison.get("synthetic") or maison.get("source") != "SYNTHETIC_SEED":
            sys.exit(f"Maison is not marked synthetic: {maison.get('maisonId')}")
        if set(maison.get("channels") or []) != {"web", "crc", "retail"}:
            sys.exit(f"Maison {maison.get('maisonId')} does not cover 3 channels")
        stores = maison.get("stores") or []
        if len(stores) < 1 or any(not s.get("synthetic") for s in stores):
            sys.exit(f"Maison {maison.get('maisonId')} is missing synthetic stores")
        if not any(s.get("channel") == "retail" for s in stores):
            sys.exit(f"Maison {maison.get('maisonId')} is missing a retail store")
        reference_counts["storesPerBrand"][maison.get("brandId")] = len(stores)
        identities = maison.get("identities") or []
        registered = [i for i in identities if i.get("type") == "registered"]
        vic = [i for i in identities if i.get("type") == "vic"]
        if not registered or not vic:
            sys.exit(f"Maison {maison.get('maisonId')} requires registered and VIC identities")
        reference_counts["registeredIdentities"] += len(registered)
        reference_counts["vicIdentities"] += len(vic)
        selling_entities = maison.get("sellingEntities") or []
        if not selling_entities or not all(s.get("synthetic") for s in selling_entities):
            sys.exit(f"Maison {maison.get('maisonId')} is missing synthetic selling entity")
        reference_counts["sellingEntities"] += len(selling_entities)
        merchants = maison.get("merchants") or []
        if not merchants or not all(m.get("synthetic") and m.get("simulated") for m in merchants):
            sys.exit(f"Maison {maison.get('maisonId')} is missing simulated synthetic merchants")
        reference_counts["merchants"] += len(merchants)
        oms = maison.get("oms") or {}
        connector_id = oms.get("connectorId")
        if connector_id not in {"oms-baison", "oms-baozun"}:
            sys.exit(f"Unexpected OMS binding for {maison.get('maisonId')}: {connector_id}")
        reference_counts["omsBindings"][maison.get("maisonId")] = connector_id
        products = maison.get("products") or []
        if not products or any(p.get("priceSource") != "SYNTHETIC_PRICE_BOOK" or not p.get("synthetic") for p in products):
            sys.exit(f"Maison {maison.get('maisonId')} products lack explicit synthetic price source")
    for fact in reference.get("ownershipFacts") or []:
        if not fact.get("synthetic") or not fact.get("tenantId") or not fact.get("maisonId"):
            sys.exit(f"Ownership fact is incomplete or not synthetic: {fact}")
    summary["referenceData"] = reference_counts
    if price_session is None:
        sys.exit("At least one synthetic Maison workspace is required to verify the price book")
    price_token, price_tenant = price_session
    st, price = call("GET", f"{COMMERCE_URL}/api/v1/quotes/price-book", token=price_token, tenant=price_tenant)
    if st != 200 or not price.get("data"):
        sys.exit(f"Price book seed missing ({st}): {price}")
    for row in price["data"]:
        if row.get("source") != "SYNTHETIC_PRICE_BOOK" or not row.get("priceVersion"):
            sys.exit(f"Price book row lacks explicit synthetic test source/version: {row}")
    summary["priceBookSkus"] = sorted(row["sku"] for row in price["data"])
    summary["priceSource"] = {
        "source": "SYNTHETIC_PRICE_BOOK",
        "version": sorted({row.get("priceVersion") for row in price["data"]}),
    }
    summary["syntheticCounts"] = {
        "workspaces": len(ws_list),
        "maisons": len(summary.get("maisons") or {}),
        "channelsPerMaison": len(reference.get("channels") or []),
        "storesPerBrand": reference_counts["storesPerBrand"],
        "registeredIdentities": reference_counts["registeredIdentities"],
        "vicIdentities": reference_counts["vicIdentities"],
        "sellingEntities": reference_counts["sellingEntities"],
        "merchants": reference_counts["merchants"],
        "omsConnectors": 2,
        "ownershipFacts": reference_counts["ownershipFacts"],
        "pspSimulatorEnabled": True,
    }
    return summary


def main():
    parser = argparse.ArgumentParser(description="Idempotent synthetic seed initializer/verifier")
    parser.add_argument("--reset", action="store_true", help="Restart local H2 stack before seeding")
    parser.add_argument("--check-idempotent", action="store_true", help="Run verification twice and compare")
    parser.add_argument("--username", default=os.environ.get("CE_SEED_USER", "admin"))
    parser.add_argument("--password", default=os.environ.get("CE_SEED_PASSWORD", "local-dev"))
    args = parser.parse_args()

    guard_non_production()
    if args.reset:
        script = ROOT / "scripts" / "run-local-h2-verify.sh"
        if not script.exists():
            sys.exit("Reset is only supported for the local H2 stack (scripts/run-local-h2-verify.sh missing)")
        subprocess.run([str(script), "stop"], check=False)
        subprocess.run([str(script), "start"], check=True)

    token = login(args.username, args.password)
    first = summarize(token)
    if args.check_idempotent:
        token2 = login(args.username, args.password)
        second = summarize(token2)
        if first != second:
            sys.exit("Synthetic seed is not idempotent: two runs returned different summaries")
    digest = hashlib.sha256(json.dumps(first, sort_keys=True).encode()).hexdigest()[:16]
    print(json.dumps({"summary": first, "summaryHash": digest}, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
