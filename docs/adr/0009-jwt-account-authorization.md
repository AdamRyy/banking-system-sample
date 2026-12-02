# 0009. JWT authentication and account-scoped authorization

Status: Accepted
Date: 2026-11-19

## Context
The old shared bearer token authenticated a request but could not say which account the caller owns.
Account endpoints and transfers must only be usable by the account they belong to.

## Decision
- Requests carry a signed JWT with an `accountId` claim and an `exp`. Missing, malformed, expired,
  badly signed or wrong-algorithm tokens get 401 `UNAUTHORIZED`.
- HS256 is the default, using `app.security.jwt.hmac-secret` (Base64, at least 256 bits).
- RS256 is the alternative: set `app.security.jwt.algorithm=RS256` and point
  `app.security.jwt.rsa-public-key` at a PEM resource. The app never reads the private key; only the
  dev token script uses it. Dev RSA keys live in git-ignored `keys/`.
- Only one algorithm is active at a time. The token header has no `kid`; switching algorithms is a
  configuration change and a restart.
- `JwtTokenValidator` exposes synchronous `validate` and asynchronous `validateAsync`
  (`CompletableFuture` on a virtual-thread executor). The MVC interceptor uses the sync path.
- `RequestHeadersInterceptor` authenticates the token, stores the account id in a request attribute,
  and for a positive `{accountId}` URI-template variable requires it to match the token account.
  `TransferController` requires the token account to match `sourceId`. A mismatch returns
  403 `FORBIDDEN`. Malformed or non-positive path ids are left to the controller's 400 validation.
- `X-Correlation-Id` remains required and is echoed, as before.

## Consequences
- Clients need a token per account, minted by the auth service in production or
  `scripts/dev-token.sh` in development. Tokens from the other algorithm are rejected.
- A 403 means the token is valid but not for the requested account; a 401 means authentication failed.
- The async validator is currently not wired into the servlet interceptor; it is available for future
  non-blocking callers and is covered by tests.
- Adding `kid` and a key registry later would allow HS256 and RS256 to be active together and support
  key rotation, at the cost of more configuration and validation logic.
