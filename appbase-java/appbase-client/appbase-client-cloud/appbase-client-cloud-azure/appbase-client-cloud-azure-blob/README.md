# Appbase Azure Blob Storage leaf

`appbase-client-cloud-azure-blob` binds the provider-neutral `ObjectStoreAccessor` contract to
Azure Blob Storage. Callers inject a configured `BlobContainerAsyncClient`, so workload identity,
emulator endpoints, retry policy, and transport configuration remain deployment concerns. The
production leaf does not accept or retain a key, token, or connection string.

The leaf maps create-only writes to `If-None-Match: *`, ETag compare-and-set to `If-Match`, opaque
page cursors to Azure continuation tokens, and provider failures to sanitized neutral failures.
Ordinary uploads use the SDK's backpressure-aware streaming API. Multipart parts are bounded by
the portable neutral limits and buffered process-locally; completion performs one conditional
atomic Azure upload. Abort therefore has no staged remote blocks to clean up.

Focused tests mock the SDK boundary. The shared provider-leaf conformance kit is bound in
`AzureBlobObjectStoreAccessorIT`, but is disabled unless managed integration/staging supplies:

```text
APPBASE_AZURE_BLOB_ENDPOINT=https://<account>.blob.core.windows.net
APPBASE_AZURE_BLOB_ACCOUNT=<account>
APPBASE_AZURE_BLOB_TEST_CONTAINER=<existing-test-container>
```

The managed row uses `DefaultAzureCredential`, including workload identity when configured:

```bash
mvn -pl appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-azure/appbase-client-cloud-azure-blob \
  -am verify -P develop-profile
```

## Stacktest / Docker applicability

No Docker or stacktest backend is required for this leaf's focused hosted-CI tests: they mock the
Azure Blob SDK boundary and exercise the neutral leaf contract deterministically. The shared
live-provider row targets managed Azure Blob Storage rather than a repository-owned container.
Because ordinary CI has neither managed workload identity nor an existing test container, that
row is formally **NOT_MEASURED** there; a disabled row is not reported as a pass. Run the command
above only in a managed environment that supplies all three named variables and
`DefaultAzureCredential`.
