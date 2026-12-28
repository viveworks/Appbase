# appbase-client-cloud-azure-common

Shared Azure credential construction for Appbase cloud leaves. This module owns the narrow adapter
from Appbase's factory convention to the Azure Identity SDK default credential chain. It accepts no
raw access token, client secret, or secret-bearing configuration.

## Usage

```java
AzureTokenCredentialFactory factory = new DefaultAzureTokenCredentialFactory();
TokenCredential credential = factory.getInstance();
```

Each call creates an independent `TokenCredential`. Construction is local; identity discovery and
token acquisition remain lazy inside the Azure SDK. Azure service clients, tenant policy, identity
validation, secrets access, retries, and telemetry belong to their concern-specific leaves and are
outside this module.

## Capability and portability

| Capability | Azure | AWS/GCP portability |
| --- | --- | --- |
| Default workload/developer credential discovery | Azure SDK default chain | Provider-specific common modules own their native chains |
| Raw token or client-secret input | Prohibited | Prohibited by the shared cloud credential boundary |
| Managed-provider proof | `NOT_MEASURED` in ordinary CI | Requires a separately authorized hosted identity |

The returned Azure credential exposes the SDK's native reactive token API. This factory neither
subscribes nor blocks. Cancellation and acquisition failures therefore remain owned by the Azure
SDK call initiated by the consuming leaf. Factory construction fails closed if its credential
builder returns no credential.

Focused verification:

```shell
mvn test -pl appbase-java/appbase-client/appbase-client-cloud/appbase-client-cloud-azure/appbase-client-cloud-azure-common -am
```

Unit tests inject local suppliers and never contact Azure IMDS or an identity provider. No Docker
backend is applicable to default-chain credential discovery.
