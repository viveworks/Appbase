# Appbase Google Cloud Storage leaf

`appbase-client-cloud-gcp-storage` binds the provider-neutral `ObjectStoreAccessor` contract to
Google Cloud Storage. Production construction uses `GcsObjectStoreConfiguration` plus Google
Application Default Credentials; callers may instead inject a configured `Storage` client for
workload identity, an emulator endpoint, or tests. No credential value is stored in this module.

The leaf maps create-only writes to `doesNotExist`, ETag compare-and-set to an ETag check followed
by an atomic generation match, opaque page cursors to GCS page tokens, and provider failures to
sanitized neutral failures. SDK channel I/O runs on Reactor's bounded-elastic scheduler. Multipart
parts are bounded by the neutral portable limits, remain process-local and invisible, and are
streamed to one conditional GCS write only at completion; cancellation or abort discards them.

Focused tests use mocked SDK boundaries. The shared provider-leaf conformance kit is also bound in
`GcsObjectStoreAccessorIT`, but is disabled unless managed integration/staging supplies both:

```text
APPBASE_GCS_PROJECT_ID=<project>
APPBASE_GCS_TEST_BUCKET=<existing-test-bucket>
```

With those variables and Application Default Credentials configured, the managed row is:

```bash
mvn -pl appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-gcp/appbase-client-cloud-gcp-storage \
  -am verify -P develop-profile
```

## Stacktest / Docker applicability

No Docker or stacktest backend is required for this leaf's focused hosted-CI tests: they mock the
Google Cloud Storage SDK boundary and exercise the neutral leaf contract deterministically. The
shared live-provider row targets managed GCS rather than a repository-owned container. Because
ordinary CI has neither managed credentials nor an existing test bucket, that row is formally
**NOT_MEASURED** there; a disabled row is not reported as a pass. Run the command above only in a
managed environment that supplies both named variables and Application Default Credentials.
