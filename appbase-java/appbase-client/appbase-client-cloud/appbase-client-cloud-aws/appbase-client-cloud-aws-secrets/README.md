# Appbase Client Cloud AWS Secrets

`AwsSecretsManagerResolver` adapts AWS Secrets Manager metadata to the neutral, reference-only
`SecretResolver` contract. A trusted caller supplies an exact map from tenant-scoped neutral
locators to provider secret IDs. Those IDs remain inside this adapter; returned references contain
only a neutral locator and version ID. There is no `GetSecretValue` call or secret material path.

The adapter uses the asynchronous `ListSecretVersionIds` paginator. It selects `AWSCURRENT` for
current resolution and scans all pages for exact-version resolution. A bounded local current
reference cache follows `SecretPolicy`; invalidation fences in-flight fetches, and exact-version
requests bypass it. A missing binding fails closed. Provider failures are sanitized without SDK
causes or coordinates. SDK credentials, region, transport, and retry policy belong to the injected
`SecretsManagerAsyncClient`, which the adapter does not close.

A deterministic metadata backend runs the neutral shared conformance suite without AWS credentials.
Hosted compile/unit/quality gates and managed AWS account rotation, outage, and tenant evidence
remain separate; managed AWS and Entra rows are `NOT_MEASURED` here. No Docker or stacktest
service is introduced by this reference-only slice.
