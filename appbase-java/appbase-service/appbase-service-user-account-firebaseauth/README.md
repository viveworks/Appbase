# Appbase Service User Account Firebase Auth

This module keeps Firebase user creation and account management in the existing service boundary.
It also supplies `FirebaseIdentityValidator`, the N03 adapter from Firebase Auth to the
provider-neutral `appbase-client-cloud-identity` contract.

## Identity adapter

The adapter reuses the module's existing `FirebaseAuthClientIntegrationService` and invokes the
Firebase Admin SDK's `verifyIdTokenAsync` operation. It does not parse JWTs, cache signing keys, or
create a second Firebase verifier. Tenant/connection policy is checked before provider work, the
Firebase SDK remains responsible for signature/key verification, and the decoded token is then
checked against the neutral issuer, audience, algorithm, type, time, and claim-projection policy.

Only allowlisted scalar claims enter `ValidatedIdentity`. Provider messages, the raw bearer, and
unbounded or structured claims never enter neutral results or errors. Firebase failures map to the
stable `IdentityValidationFailureReason` taxonomy.

## Reactive and cancellation behavior

Verification starts only after downstream demand. Cancellation before demand performs no Firebase
work; cancellation after the SDK future starts cancels that future. The adapter inherits the
published `IdentityValidatorContractTest` suite and adds focused policy, redaction, and active-future
cancellation evidence.

## Scope and applicability

Firebase user creation, account mutation, and the existing synchronous `IdpTokenVerifier` behavior
remain unchanged and outside the neutral SPI. No web OAuth, Cognito, Azure AD, secrets, provider
credentials, or blocking/N08 implementation is introduced here. Unit evidence uses the existing
Firebase client seam with deterministic SDK futures; live Firebase/emulator evidence remains
`NOT_MEASURED` for this bounded adapter checkpoint.
