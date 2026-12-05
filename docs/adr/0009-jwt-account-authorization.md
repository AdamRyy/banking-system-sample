# 0009. JWT authentication and account-scoped authorization

Status: Accepted
Date: 2026-12-05

## Context
The API needs authentication and account-scoped authorization: a token belongs to one account, and
account endpoints and transfers must only be usable by that account. The first version of this ADR
used a hand-written JWT validator. Spring Security already provides a standard OAuth2 Resource
Server, so keeping custom signature parsing and algorithm handling duplicates framework code and
creates avoidable security surface.

## Decision
- Authentication is handled by Spring Security's OAuth2 Resource Server
  (`spring-boot-starter-security-oauth2-resource-server`). A `JwtDecoder` bean in `JwtConfig`
  validates the bearer token. There is no custom JWT parser and no JJWT dependency in production.
- Requests carry a signed JWT with an `accountId` claim and an `exp`. Missing, malformed, expired,
  badly signed or wrong-algorithm tokens get 401 `UNAUTHORIZED`.
- `exp` is mandatory. `accountId` must be a positive JSON number; strings, missing claims, zero and
  negative values are rejected.
- The active algorithm comes from `JWT_ALGORITHM`; `.env.example` uses HS256 and there are no defaults
  in `application.properties`.
- HS256 uses `app.security.jwt.hmac-secret` from `JWT_HMAC_SECRET` (Base64, at least 256 bits).
- RS256 is the alternative: set `JWT_ALGORITHM=RS256` and point `JWT_RSA_PUBLIC_KEY` at a PEM resource.
  The app never reads the private key; only the dev token script uses it. RSA keys must be at least
  2048 bits. Dev RSA keys live in git-ignored `development/jwt/keys/`.
- Only one algorithm is active at a time. The token header has no `kid`; switching algorithms is a
  configuration change and a restart.
- `SecurityConfig` builds a stateless `SecurityFilterChain`: CSRF and form/basic login are disabled,
  `/error` is public, and every other request is authenticated. Security failures use
  `SecurityErrorWriter`, which writes the same `ErrorResponse` JSON as the MVC exception handler.
  A 401 response carries `WWW-Authenticate: Bearer`.
- `RequestHeadersInterceptor` runs after Spring Security. It reads the account id from the
  authenticated `JwtAuthenticationToken`, stores it in a request attribute, and for a positive
  `{accountId}` URI-template variable requires it to match the token account.
  `TransferController` requires the token account to match `sourceId`. A mismatch returns
  403 `FORBIDDEN`. Malformed or non-positive path ids are left to the controller's 400 validation.
- `X-Correlation-Id` remains required and is echoed, as before.
- Account authorization stays in the interceptor rather than in method security: Spring Security
  has no built-in mapping from the `accountId` claim to a URI-template variable, and method security
  would obscure the exact 403 messages. There is no async token validation; nothing used it.

## Consequences
- Clients need a token per account, minted by the auth service in production or
  `development/jwt/generate-jwt.sh` in development. It reads the active algorithm and credentials
  from `.env`; tokens from the other algorithm are rejected.
- `development/jwt/configure-jwt.sh` is the only dev script that mutates `.env`: it generates the
  HMAC secret or RSA keys, switches `JWT_ALGORITHM`, and comments out the unused credentials. It
  refuses to run without `.env`.
- A 403 means the token is valid but not for the requested account; a 401 means authentication failed.
  Authentication failures are written by Spring Security before MVC runs; account mismatches still
  go through `GlobalExceptionHandler`.
- Tests mint real tokens with Spring Security's `NimbusJwtEncoder`; `JwtConfigTest` covers decoder
  configuration and key validation. There is no second JWT library in the test stack either.
- Adding `kid` and a key registry later would allow HS256 and RS256 to be active together and support
  key rotation, at the cost of more configuration and validation logic.
