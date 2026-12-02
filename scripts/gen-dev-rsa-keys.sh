#!/bin/sh
set -eu

# Dev-only RSA key pair for the RS256 example. Never use these keys outside local development.
mkdir -p keys
openssl genrsa -out keys/dev-private.pem 2048
openssl rsa -in keys/dev-private.pem -pubout -out keys/dev-public.pem
chmod 600 keys/dev-private.pem

echo "Generated keys/dev-private.pem and keys/dev-public.pem"
echo "Enable RS256 with: JWT_ALGORITHM=RS256 JWT_RSA_PUBLIC_KEY=file:keys/dev-public.pem"
