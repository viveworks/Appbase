# Appbase Client Cloud Identity JWKS

This lower-layer component owns the single Nimbus JWKS/JWT verification engine shared by service
OAuth adapters and cloud identity leaves. It verifies allowlisted algorithms and exact issuer,
audience, token-type, time, and subject claims; maintains the bounded Nimbus key cache; refreshes on
unknown key ids; and permits a bounded stale-key rotation grace during a provider outage.

The public failure is a stable reason only. Bearers, claims, issuers, audiences, key ids, and provider
messages are never copied into failures. The engine is synchronous because Nimbus and its remote key
source are synchronous; reactive provider leaves must schedule it away from subscriber threads.

This component contains no AWS, Azure, Firebase, servlet, or service dependency. Provider adapters
remain responsible for canonical endpoint shape and for projecting only policy-allowlisted claims.
