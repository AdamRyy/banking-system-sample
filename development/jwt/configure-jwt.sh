#!/bin/sh
set -eu

# Generates development JWT credentials and keeps .env in sync with the selected algorithm.
# Requires .env (copy it from .env.example); the app reads the same settings.

usage() {
  cat <<'EOF'
Usage: development/jwt/configure-jwt.sh --hs256|--rs256

Generates development credentials and updates .env.
Requires .env; create it first with: cp .env.example .env

Options:
  -s, --hs256   Generate JWT_HMAC_SECRET; .env uses HS256
  -g, --rs256   Generate RSA keys; .env uses RS256
  -h, --help    Show this help

Examples:
  cp .env.example .env
  development/jwt/configure-jwt.sh --hs256
  development/jwt/configure-jwt.sh --rs256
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

tmp=''
cleanup() {
  if [ -n "$tmp" ]; then
    rm -f "$tmp"
  fi
}
trap cleanup 0
trap 'exit 1' HUP INT TERM

hs256=0
rs256=0

while [ "$#" -gt 0 ]; do
  case "$1" in
    -s|--hs256)
      hs256=1
      shift
      ;;
    -g|--rs256)
      rs256=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    --)
      shift
      [ "$#" -eq 0 ] || usage_error "Unexpected argument: $1"
      ;;
    -*)
      usage_error "Unknown option: $1"
      ;;
    *)
      usage_error "Unexpected argument: $1"
      ;;
  esac
done

if [ "$hs256" -eq 1 ] && [ "$rs256" -eq 1 ]; then
  usage_error "Choose either --hs256 or --rs256"
fi

if [ "$hs256" -eq 0 ] && [ "$rs256" -eq 0 ]; then
  usage_error "Choose --hs256 or --rs256"
fi

if [ ! -f .env ]; then
  echo ".env not found. Create it first with:" >&2
  echo "  cp .env.example .env" >&2
  exit 1
fi

if [ ! -r .env ] || [ ! -w .env ]; then
  echo ".env must be readable and writable." >&2
  exit 1
fi

env_get_any() {
  key=$1
  awk -v key="$key" '
    $0 ~ "^#?[[:space:]]*" key "=" {
      line=$0
      sub("^#?[[:space:]]*", "", line)
      sub("^" key "=", "", line)
      print line
      exit
    }
  ' .env
}

generate_new_secret() {
  generated_secret=$(openssl rand -base64 32)
  if [ -z "$generated_secret" ]; then
    echo "Failed to generate JWT_HMAC_SECRET" >&2
    exit 1
  fi
}

create_rsa_keys() {
  mkdir -p "$keys_dir"
  openssl genrsa -out "$keys_dir/dev-private.pem" 2048
  openssl rsa -in "$keys_dir/dev-private.pem" -pubout -out "$keys_dir/dev-public.pem"
  chmod 600 "$keys_dir/dev-private.pem"
}

sync_env() {
  alg=$1
  secret=$2
  public_key="file:$keys_dir/dev-public.pem"
  private_key="$keys_dir/dev-private.pem"
  secret_prefix=''
  rsa_prefix=''
  if [ "$alg" = HS256 ]; then
    rsa_prefix='#'
  else
    secret_prefix='#'
  fi

  tmp=$(mktemp "./.env.tmp.XXXXXX")
  awk -v alg="$alg" -v secret="$secret" \
      -v public_key="$public_key" -v private_key="$private_key" \
      -v secret_prefix="$secret_prefix" -v rsa_prefix="$rsa_prefix" '
    BEGIN { alg_seen=0; secret_seen=0; public_seen=0; private_seen=0 }
    {
      if ($0 ~ "^#?[[:space:]]*JWT_ALGORITHM=") {
        if (!alg_seen) { print "JWT_ALGORITHM=" alg; alg_seen=1 }
        next
      }
      if ($0 ~ "^#?[[:space:]]*JWT_HMAC_SECRET=") {
        if (!secret_seen) { print secret_prefix "JWT_HMAC_SECRET=" secret; secret_seen=1 }
        next
      }
      if ($0 ~ "^#?[[:space:]]*JWT_RSA_PUBLIC_KEY=") {
        if (!public_seen) { print rsa_prefix "JWT_RSA_PUBLIC_KEY=" public_key; public_seen=1 }
        next
      }
      if ($0 ~ "^#?[[:space:]]*JWT_RSA_PRIVATE_KEY=") {
        if (!private_seen) { print rsa_prefix "JWT_RSA_PRIVATE_KEY=" private_key; private_seen=1 }
        next
      }
      print
    }
    END {
      if (!alg_seen) print "JWT_ALGORITHM=" alg
      if (!secret_seen) print secret_prefix "JWT_HMAC_SECRET=" secret
      if (!public_seen) print rsa_prefix "JWT_RSA_PUBLIC_KEY=" public_key
      if (!private_seen) print rsa_prefix "JWT_RSA_PRIVATE_KEY=" private_key
    }
  ' .env > "$tmp"
  mv "$tmp" .env
  tmp=''
  chmod 600 .env
}

if [ "$hs256" -eq 1 ]; then
  generate_new_secret
  sync_env HS256 "$generated_secret"
  echo "Generated JWT_HMAC_SECRET; .env now uses HS256" >&2
else
  create_rsa_keys
  secret=$(env_get_any JWT_HMAC_SECRET)
  sync_env RS256 "$secret"
  echo "Generated RSA keys; .env now uses RS256" >&2
fi

echo "Restart the app to apply the change." >&2
