# Vault Policy for Commerce Engine (R1-1501)
# Applies to the 'commerce-engine' AppRole / Kubernetes auth role.

# Allow reading secrets under secret/data/commerce/*
path "secret/data/commerce/*" {
  capabilities = ["read", "list"]
}

# Allow listing secret metadata under secret/metadata/commerce/*
path "secret/metadata/commerce/*" {
  capabilities = ["list"]
}

# Allow transit operations for PII encryption/decryption
path "transit/encrypt/commerce-pii" {
  capabilities = ["update"]
}

path "transit/decrypt/commerce-pii" {
  capabilities = ["update"]
}

path "transit/rewrap/commerce-pii" {
  capabilities = ["update"]
}

path "transit/datakey/plaintext/commerce-pii" {
  capabilities = ["update"]
}

path "transit/datakey/wrapped/commerce-pii" {
  capabilities = ["update"]
}

# Allow reading key information (e.g. to verify key exists)
path "transit/keys/commerce-pii" {
  capabilities = ["read"]
}

path "transit/keys" {
  capabilities = ["list"]
}
