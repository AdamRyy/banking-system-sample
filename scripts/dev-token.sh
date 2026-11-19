#!/bin/sh
set -eu

# Mints a short-lived dev JWT for the given account: scripts/dev-token.sh <accountId> [HS256|RS256]
# Reads optional JWT_* settings from .env; the defaults match application.properties.

if [ "$#" -lt 1 ]; then
  echo "Usage: $0 <accountId> [HS256|RS256]" >&2
  exit 2
fi

account_id="$1"
algorithm="${2:-${JWT_ALGORITHM:-HS256}}"
algorithm=$(printf '%s' "$algorithm" | tr '[:lower:]' '[:upper:]')

case "$account_id" in
  ''|*[!0-9]*)
    echo "accountId must be a positive integer" >&2
    exit 2
    ;;
esac
if [ "$account_id" -le 0 ]; then
  echo "accountId must be a positive integer" >&2
  exit 2
fi

if [ -f .env ]; then
  set -a
  . ./.env
  set +a
fi

hmac_secret="${JWT_HMAC_SECRET:-nL6zyAR9gQKTxhtSgnil5FvLBfTxNTCDMAo7pJmWxYg=}"
private_key="${JWT_RSA_PRIVATE_KEY:-keys/dev-private.pem}"

iat=$(date +%s)
exp=$((iat + 28800)) # 8 hours
payload=$(printf '{"accountId":%s,"iat":%s,"exp":%s}' "$account_id" "$iat" "$exp")

b64url() {
  openssl base64 -A | tr '+/' '-_' | tr -d '='
}

case "$algorithm" in
  HS256)
    header='{"alg":"HS256","typ":"JWT"}'
    signing_input="$(printf '%s' "$header" | b64url).$(printf '%s' "$payload" | b64url)"
    hex_key=$(printf '%s' "$hmac_secret" | openssl base64 -d -A | od -An -v -tx1 | tr -d ' \n')
    signature=$(printf '%s' "$signing_input" \
      | openssl dgst -sha256 -mac HMAC -macopt "hexkey:$hex_key" -binary \
      | b64url)
    ;;
  RS256)
    header='{"alg":"RS256","typ":"JWT"}'
    signing_input="$(printf '%s' "$header" | b64url).$(printf '%s' "$payload" | b64url)"
    if [ ! -f "$private_key" ]; then
      echo "Missing $private_key. Run scripts/gen-dev-rsa-keys.sh first." >&2
      exit 1
    fi
    signature=$(printf '%s' "$signing_input" \
      | openssl dgst -sha256 -sign "$private_key" -binary \
      | b64url)
    ;;
  *)
    echo "Algorithm must be HS256 or RS256, got: $algorithm" >&2
    exit 2
    ;;
esac

printf '%s.%s\n' "$signing_input" "$signature"
