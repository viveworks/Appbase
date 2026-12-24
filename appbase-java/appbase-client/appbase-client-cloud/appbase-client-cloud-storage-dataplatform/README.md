# Data-platform client contract

`appbase-client-cloud-storage-dataplatform` is the provider-neutral, reactive and read-only
contract shared by the future Snowflake and Databricks leaves. It does not contain either
provider's SDK, JDBC/R2DBC types, credentials, configuration, or service wiring.

The public client has four explicit operations: submit a structured query request, stream rows,
read status, and request cancellation. SQL text and typed bindings are separate values. A request
uses named parameters or positional parameters, never both, and this module never interpolates a
binding into SQL.

The local classifier allows only `SELECT` and `WITH ... SELECT`. It fails closed before provider
invocation on `SHOW`, `DESCRIBE`, `EXPLAIN`, `CALL`, DML, DDL, multiple statements, comments used
for token evasion, provider-specific statements, and unknown input.

Canonical values cover null, boolean, signed integer, decimal, text, binary, date, time, and
timestamp-with-zone without losing precision or zone. Provider values that cannot be represented
losslessly must produce a typed, sanitized mapping error.

Lifecycle state is one of `QUEUED`, `RUNNING`, `CANCEL_REQUESTED`, `SUCCEEDED`, `FAILED`,
`CANCELLED`, `RESULT_EXPIRED`, or `OUTCOME_UNKNOWN`. Local cancellation and deadlines request a
remote cancellation but never assert that the remote query is cancelled. A late provider terminal
state may resolve `OUTCOME_UNKNOWN`. Row delivery preserves Reactor demand and cancellation.
Continuation tokens are opaque and bound to query, principal, and configuration context.

Telemetry is allowlist-only. SQL, bindings, credentials, rows, provider messages, and opaque page
tokens are never telemetry fields or exception text.

The test jar publishes `DataPlatformClientContractTest`, which provider leaves extend with their
own driver. The N01 tests use only the in-memory fake. They are not live Snowflake or Databricks
evidence and must never be reported as such. Docker and external-service execution are not
applicable to N01; live provider receipts belong to N02 and N03.

When execution is authorized, the module-scoped unit command is:

```sh
./build.sh --mode quick --modules appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-storage-dataplatform
```

No local execution was authorized for the initial N01 implementation; hosted PR CI is the
executable evidence source.
