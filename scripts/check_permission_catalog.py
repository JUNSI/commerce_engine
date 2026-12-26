#!/usr/bin/env python3
"""Validate the canonical permission catalog against Role.java, controllers, and frontend model."""
import re
import sys
from pathlib import Path

import yaml

ROOT = Path(__file__).resolve().parent.parent
CATALOG = ROOT / "contracts/permissions/catalog.yaml"
ROLE_JAVA = ROOT / "platform/common-security/src/main/java/com/deepcommerce/platform/security/role/Role.java"
CATALOG_JAVA = ROOT / "platform/common-security/src/main/java/com/deepcommerce/platform/security/permission/PermissionCatalog.java"
FRONTEND = ROOT / "admin-console/src/services/permissions.ts"
PERM_RE = re.compile(r'"([a-z]+:[a-z]+:[a-z]+)"')


def main() -> int:
    errors = []
    data = yaml.safe_load(CATALOG.read_text(encoding="utf-8")) or {}
    entries = data.get("permissions") or []
    if not isinstance(entries, list) or not entries:
        print("permission catalog FAILED: permissions list missing", file=sys.stderr)
        return 1
    by_key = {}
    for entry in entries:
        key = entry.get("key") if isinstance(entry, dict) else None
        if not key or key in by_key:
            errors.append(f"invalid or duplicate catalog key: {key}")
            continue
        by_key[key] = entry
        if entry.get("risk") not in ("LOW", "MEDIUM", "HIGH"):
            errors.append(f"{key}: invalid risk {entry.get('risk')}")
        if not isinstance(entry.get("stepUp"), bool):
            errors.append(f"{key}: stepUp must be boolean")
    catalog_keys = set(by_key)

    role_text = ROLE_JAVA.read_text(encoding="utf-8")
    role_perms = set(PERM_RE.findall(role_text))
    missing_role = sorted(role_perms - catalog_keys)
    if missing_role:
        errors.append(f"Role.java permissions missing from catalog: {missing_role}")

    controller_perms = set()
    for base in ("apps", "services", "platform"):
        for path in (ROOT / base).rglob("*.java"):
            if "/src/test/" in str(path):
                continue
            text = path.read_text(encoding="utf-8", errors="ignore")
            for match in re.finditer(r'@RequirePermission\("([^"]+)"\)', text):
                for key in match.group(1).split("|"):
                    key = key.strip()
                    if key:
                        controller_perms.add(key)
    missing_ctrl = sorted(controller_perms - catalog_keys)
    if missing_ctrl:
        errors.append(f"controller @RequirePermission keys missing from catalog: {missing_ctrl}")

    frontend_text = FRONTEND.read_text(encoding="utf-8")
    frontend_perms = set(re.findall(r"'([a-z]+:[a-z]+:[a-z]+)'", frontend_text))
    # '*' is the sys_admin wildcard and not a permission key.
    missing_fe = sorted(frontend_perms - catalog_keys)
    if missing_fe:
        errors.append(f"frontend permissions missing from catalog: {missing_fe}")
    extra_role = sorted(set(role_perms) - frontend_perms)
    extra_frontend = sorted(frontend_perms - role_perms)
    if extra_role or extra_frontend:
        errors.append(f"role/frontend permission drift: backend-only={extra_role} frontend-only={extra_frontend}")

    catalog_java = CATALOG_JAVA.read_text(encoding="utf-8")
    high_block = catalog_java.split("HIGH_RISK =", 1)
    if len(high_block) < 2:
        errors.append("PermissionCatalog.java HIGH_RISK set not found")
    else:
        high_keys = set(re.findall(r'"([a-z]+:[a-z]+:[a-z]+)"', high_block[1].split(";", 1)[0]))
        yaml_high = {k for k, v in by_key.items() if v.get("stepUp") is True}
        if high_keys != yaml_high:
            errors.append(
                f"PermissionCatalog HIGH_RISK drift: java-only={sorted(high_keys - yaml_high)} "
                f"yaml-only={sorted(yaml_high - high_keys)}"
            )

    if errors:
        print("permission catalog check FAILED:", file=sys.stderr)
        for item in errors:
            print(" -", item, file=sys.stderr)
        return 1
    print(f"Permission catalog OK ({len(catalog_keys)} keys, {len(controller_perms)} controller refs, "
          f"{sum(1 for v in by_key.values() if v.get('stepUp'))} step-up permissions)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
