# Appbase Client Cloud Identity

`appbase-client-cloud-identity` is the provider-neutral, reactive identity-validation boundary for
P02-E01 N03. It owns the opaque bearer input, exact tenant/connection policy, sanitized failure
taxonomy, allowlisted result projection, deterministic fake, and shared provider conformance suite.
It does not implement AWS, GCP, Azure, Firebase, OAuth service adapters, secrets, or a blocking API.

## Dependencies and configuration

The module depends only on Appbase cloud core/client core/core. Reactor Core arrives transitively
through client core; `reactor-test` is test scope. A module-local Maven Enforcer rule rejects direct
provider, Firebase, and service dependencies so the neutral dependency direction cannot silently
regress.

Construct an `IdentityPolicy` for one tenant and connection with exact issuer, audience, HTTPS JWKS
source, signing-algorithm allowlist, JWKS cache TTL, key-rotation grace, token type, clock skew,
maximum token age, and returned-claim allowlist. Every collection is defensively copied and every
time/cache value is finitely bounded.

## Safe bearer boundary

`IdentityToken` is an opaque final type, not a record or value key. It has no raw-value getter,
value equality, or bearer-derived hash code, and its diagnostic form is always redacted. A provider
may consume the bearer only inside `useBearer` and must not retain it or place it in logs, metrics,
traces, failures, results, cancellation diagnostics, or provider messages.

## Reactive contract and result model

`IdentityValidator.validate(IdentityToken, IdentityPolicy)` returns
`Mono<ValidatedIdentity>`. Validation is deferred until demand, cancellation before demand performs
no work, and implementations must never block the subscriber thread. `ValidatedIdentity` contains
only a bounded subject and the immutable, normalized claim projection permitted by policy; its
diagnostic form omits values.

## Failure contract

`IdentityValidationException` exposes only a stable `IdentityValidationFailureReason`:

| Reason | Meaning |
|---|---|
| `UNKNOWN_TOKEN` | The selected validator has no such bearer. |
| `INVALID_SIGNATURE` | Cryptographic verification failed. |
| `INVALID_ISSUER` / `INVALID_AUDIENCE` | Exact policy match failed. |
| `DISALLOWED_ALGORITHM` / `INVALID_TOKEN_TYPE` | An allowlisted selector failed. |
| `KEY_UNAVAILABLE` | No active verification key matched. |
| `TOKEN_NOT_YET_VALID` / `TOKEN_EXPIRED` | Bounded time policy failed. |
| `CLAIM_REJECTED` | Returned claims exceeded the allowlist/bounds. |
| `POLICY_MISMATCH` | Tenant or connection context differed. |

Messages never include a bearer, claim value, provider text, issuer, audience, key id, or tenant.

## Deterministic fake and shared suite

`InMemoryIdentityValidator` stores SHA-256 bearer fingerprints, accepts a fixed `Clock`, supports
scoped active-key replacement for deterministic rotation/cache invalidation, and applies every
neutral policy gate. Provider leaf tests extend `IdentityValidatorContractTest` from this module's
`tests` classifier so success, stable failures, demand, and cancellation remain identical.

## Evidence and applicability

Lightweight source checks may validate this module's POM, package boundary, license, README, and
generated API ledgers. Canonical hosted CI owns compilation, unit tests, Checkstyle, license/DCO,
and generated-ledger drift.

This neutral-only slice has no provider account, Docker service, emulator, stacktest, or managed
identity integration. Those rows are `NOT_MEASURED`/not applicable here and remain required on the
later AWS/GCP/Azure leaves and Firebase/service adapters. No provider readiness is claimed.
