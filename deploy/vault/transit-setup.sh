#!/usr/bin/env bash
# Vault Transit Setup Script (R1-1501)
# Enables the transit secrets engine and creates the commerce-pii key.
# Usage: source your VAULT_ADDR and VAULT_TOKEN, then run ./transit-setup.sh

set -euo pipefail

: "${VAULT_ADDR:?Environment variable VAULT_ADDR is required}"
: "${VAULT_TOKEN:?Environment variable VAULT_TOKEN is required}"

echo "==> Vault transit setup starting..."
echo "    VAULT_ADDR: ${VAULT_ADDR}"

# 1. Enable transit secrets engine if not already enabled
echo "==> Enabling transit secrets engine..."
if vault secrets list | grep -q "^transit/"; then
  echo "    transit/ already enabled."
else
  vault secrets enable transit
  echo "    transit/ enabled."
fi

# 2. Create the commerce-pii transit key
echo "==> Creating transit key 'commerce-pii'..."
vault write -f transit/keys/commerce-pii \
  type=aes256-gcm96 \
  auto_rotate_period=2160h
# 2160h = 90 days

echo "==> Reading back transit key metadata..."
vault read transit/keys/commerce-pii

echo "==> Vault transit setup complete."
