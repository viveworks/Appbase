# Appbase Client Cloud Azure Identity

`AzureAdIdentityValidator` binds the neutral N03 `IdentityValidator` contract to one Microsoft
Entra directory tenant. It reuses `appbase-client-cloud-identity-jwks`; this module has no second
JWT parser, Azure SDK dependency, raw credential configuration, or service dependency.

## Configuration

Construct the validator with an Appbase tenant, connection, and exact Entra directory GUID or
verified domain. The directory selector excludes `common`, `organizations`, and `consumers`.
Configure `IdentityPolicy` with the same Appbase scope, `access` token type, exactly `RS256`, an
exact resource audience, and the canonical v2 endpoints:

```
issuer:   https://login.microsoftonline.com/<directory>/v2.0
JWKS URI: https://login.microsoftonline.com/<directory>/discovery/v2.0/keys
```

The shared engine checks the token's signature, exact issuer and audience, `ver=2.0`, expiry,
not-before/issued-at bounds, bounded JWKS cache and rotation grace. Only allowlisted string claims
enter the immutable result. Bearer bytes and provider error text never enter results or failures.
Verification starts on demand on a bounded-elastic scheduler and cancellation before demand does
no provider work. The caller must configure a resource audience distinct from its sign-in client
ID. Entra v2 JWTs do not carry a reliable access-versus-ID token-kind claim; issuer and signature
alone cannot establish that distinction. The adapter rejects an `id` policy selector, but a caller
must still use a distinct resource audience to exclude ID tokens.

## Evidence and applicability

The local fixture extends the neutral `IdentityValidatorContractTest` and checks endpoint pinning,
scope isolation, version policy, failure mapping, and cancellation without contacting Entra.
Managed Entra account/workload-identity execution is `NOT_MEASURED` in ordinary CI and needs a
separately authorized hosted identity. No Docker backend applies to the JWKS endpoint. Canonical
hosted CI owns compilation, unit tests, and generated API inventory. This is an N03 increment;
the secrets concern and the N03 aggregate remain open.
