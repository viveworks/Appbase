# Appbase Client Cloud AWS Cognito

`CognitoIdentityValidator` binds the provider-neutral identity contract to canonical Cognito user-pool
issuers and JWKS endpoints. It uses the single `appbase-client-cloud-identity-jwks` Nimbus engine; this
module contains no second JWT/JWKS implementation and no AWS SDK dependency.

Policies select `access` or `id` tokens. Access tokens match the configured audience against
`client_id`; ID tokens match `aud`. Both require exact `token_use`, issuer, algorithm, cache, rotation,
clock, and age policy. Verification runs on the bounded-elastic scheduler, starts only on demand, and
projects only string claims explicitly allowlisted by policy. Failures retain only the neutral stable
reason. Managed Cognito evidence remains a later gated row; focused hosted tests use the shared verifier
seam without credentials or provider traffic.
