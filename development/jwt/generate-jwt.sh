#!/bin/sh
set -eu

# Mints a short-lived dev JWT using the active algorithm and credentials from .env.
# Requires .env (copy it from .env.example); use configure-jwt.sh to switch algorithms.

usage() {
  cat <<'EOF'
Usage: development/jwt/generate-jwt.sh [options]

Mints a development JWT using the algorithm configured in .env.
Requires .env; create it first with: cp .env.example .env
Use configure-jwt.sh --hs256/--rs256 to switch algorithms or generate credentials.

Options:
  -a, --account <id>        Account id (default: 1)
  -t, --ttl <seconds>       Token lifetime in seconds (default: 28800)
  -i, --interactive         Prompt for values not given on the command line
  -h, --help                Show this help

Examples:
  development/jwt/generate-jwt.sh                 # account 1, 8-hour TTL
  development/jwt/generate-jwt.sh -a 2 -t 3600
  development/jwt/generate-jwt.sh -i              # prompt for account and TTL
EOF
}

usage_error() {
  echo "$1" >&2
  usage >&2
  exit 2
}

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
repo_root=$(CDPATH= cd -- "$script_dir/../.." && pwd)
cd "$repo_root"
keys_dir=development/jwt/keys

account_id=''
ttl=''
interactive=0

while [ "$#" -gt 0 ]; do
  case "$1" in
    -a|--account)
      [ "$#" -ge 2 ] || usage_error "Missing value for $1"
      account_id=$2
      shift 2
      ;;
    --account=*)
      account_id=${1#*=}
      shift
      ;;
    -t|--ttl)
      [ "$#" -ge 2 ] || usage_error "Missing value for $1"
      ttl=$2
      shift 2
      ;;
    --ttl=*)
      ttl=${1#*=}
      shift
      ;;
    -i|--interactive)
      interactive=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    --)
      shift
      [ "$#" -eq 0 ] || usage_error "Unexpected argument: $1. Use --account."
      ;;
    -*)
      usage_error "Unknown option: $1"
      ;;
    *)
      usage_error "Unexpected argument: $1. Use --account."
      ;;
  esac
done

if [ ! -f .env ]; then
  echo ".env not found. Create it first with:" >&2
  echo "  cp .env.example .env" >&2
  exit 1
fi

set -a
. ./.env
set +a

is_valid_hmac_secret() {
  [ -n "$1" ] || return 1
  len=$(printf '%s' "$1" | openssl base64 -d -A 2>/dev/null | wc -c | tr -d '[:space:]')
  case "$len" in
    ''|*[!0-9]*) return 1 ;;
  esac
  [ "$len" -ge 32 ]
}

algorithm=$(printf '%s' "${JWT_ALGORITHM:-}" | tr '[:lower:]' '[:upper:]')
case "$algorithm" in
  HS|HS256) algorithm=HS256 ;;
  RS|RS256) algorithm=RS256 ;;
  '')
    echo "JWT_ALGORITHM is not set. Run development/jwt/configure-jwt.sh --hs256 or --rs256." >&2
    exit 1
    ;;
  *)
    echo "Unsupported JWT_ALGORITHM: $algorithm. Run development/jwt/configure-jwt.sh --hs256 or --rs256." >&2
    exit 1
    ;;
esac

hmac_secret="${JWT_HMAC_SECRET:-}"
private_key="${JWT_RSA_PRIVATE_KEY:-$keys_dir/dev-private.pem}"

case "$algorithm" in
  HS256)
    if ! is_valid_hmac_secret "$hmac_secret"; then
      echo "JWT_HMAC_SECRET is missing or invalid. Run development/jwt/configure-jwt.sh --hs256." >&2
      exit 1
    fi
    ;;
  RS256)
    if [ ! -f "$private_key" ]; then
      echo "Missing $private_key. Run development/jwt/configure-jwt.sh --rs256." >&2
      exit 1
    fi
    ;;
esac

prompt() {
  printf '%s' "$1" >&2
  if ! IFS= read -r reply; then
    echo "No input on stdin" >&2
    exit 2
  fi
}

is_positive_integer() {
  case "$1" in
    ''|*[!0-9]*) return 1 ;;
  esac
  [ "$1" -gt 0 ]
}

if [ "$interactive" -eq 1 ]; then
  if [ -z "$account_id" ]; then
    while :; do
      prompt "Account id [1]: "
      account_id=${reply:-1}
      if is_positive_integer "$account_id"; then
        break
      fi
      echo "Account id must be a positive integer" >&2
    done
  fi

  if [ -z "$ttl" ]; then
    while :; do
      prompt "TTL seconds [28800]: "
      ttl=${reply:-28800}
      if is_positive_integer "$ttl"; then
        break
      fi
      echo "TTL must be a positive integer" >&2
    done
  fi
else
  account_id=${account_id:-1}
  ttl=${ttl:-28800}
fi

is_positive_integer "$account_id" || usage_error "accountId must be a positive integer"
is_positive_integer "$ttl" || usage_error "TTL must be a positive integer"
account_id=$(printf '%s' "$account_id" | sed 's/^0*//')
ttl=$(printf '%s' "$ttl" | sed 's/^0*//')

iat=$(date +%s)
exp=$((iat + ttl))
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
    signature=$(printf '%s' "$signing_input" \
      | openssl dgst -sha256 -sign "$private_key" -binary \
      | b64url)
    ;;
esac

printf '%s.%s\n' "$signing_input" "$signature"
echo "Generated $algorithm token for account $account_id (TTL ${ttl}s)." >&2
