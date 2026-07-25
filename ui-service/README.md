# MapReduce UI Service

Web UI and API gateway service for the distributed MapReduce system. Provides an interactive dashboard for job submission, data management, and code upload, along with REST API endpoints for programmatic access.

## Overview

The UI Service is a Spring Boot 3.3.4 application that:
- Serves the web dashboard on `/` (static HTML/CSS/JavaScript)
- Exposes REST APIs for job submission, data file uploads, and code artifact discovery
- Acts as an API gateway, proxying requests to downstream manager-service
- Integrates with Keycloak for OAuth2/OIDC authentication and authorization
- Provides code jar auto-detection and optional Maven build assistance

## Architecture & Topology

```
┌──────────────────────────────────────────────────────┐
│ Browser / CLI Client                                 │
└────────────────┬─────────────────────────────────────┘
                 │
                 ▼
┌──────────────────────────────────────────────────────┐
│ UI Service (Port 8080)                               │
├──────────────────────────────────────────────────────┤
│ ┌─────────────────────────────────────────────────┐  │
│ │ Web Layer (Controllers)                         │  │
│ │ ├─ AuthController (session/login)              │  │
│ │ ├─ JobController (submit/list/status)          │  │
│ │ ├─ DataController (upload input files)         │  │
│ │ ├─ CodeController (upload code jars + assist) │  │
│ │ ├─ AdminController (cluster management)        │  │
│ │ └─ GlobalExceptionHandler                      │  │
│ └─────────────────────────────────────────────────┘  │
│ ┌─────────────────────────────────────────────────┐  │
│ │ Service Layer                                   │  │
│ │ ├─ CodeAssistService (jar discovery, builds)   │  │
│ │ └─ (Other domain services)                      │  │
│ └─────────────────────────────────────────────────┘  │
│ ┌─────────────────────────────────────────────────┐  │
│ │ HTTP Clients                                    │  │
│ │ ├─ ManagerClient (→ manager-service:8081)     │  │
│ │ └─ KeycloakAdminClient (→ keycloak:8080)      │  │
│ └─────────────────────────────────────────────────┘  │
│ ┌─────────────────────────────────────────────────┐  │
│ │ Web Content                                     │  │
│ │ ├─ static/index.html (main dashboard)          │  │
│ │ └─ static/* (CSS, JS, assets)                  │  │
│ └─────────────────────────────────────────────────┘  │
└──────────────────────────────────────────────────────┘
         ▲              │              │
         │              ▼              ▼
    Auth │        Proxy │         Proxy │
         │              ▼              ▼
    ┌────┴──────┐  ┌──────────────────────────┐
    │ Keycloak  │  │ Manager Service          │
    │ :30180    │  │ (Port 8081)              │
    └───────────┘  ├──────────────────────────┤
                   │ Orchestrates workers     │
                   │ Manages job scheduling   │
                   │ Stores metadata (DB)     │
                   └──────────────────────────┘
                        │         ▲
                        ▼         │
                   ┌──────────────────────────┐
                   │ Worker Nodes             │
                   │ (Running MapReduce jobs) │
                   └──────────────────────────┘
```

## Prerequisites

- **Java 21** (JDK for building, JRE for running)
- **Maven 3.8+** (for building from source)
- **Keycloak** (for authentication, running at `http://keycloak:8080` or `http://192.168.49.2:30180`)
- **Manager Service** (running at `http://manager-service:8081` or configured via `MANAGER_BASE_URL`)
- **Workspace access** (for Maven builds of example modules)

## Installation

### Build from Source

```bash
cd /home/marios/Distributed-System/ui-service

# Build the UI service module directly
mvn clean package -DskipTests

# Or build from the repo root with an explicit module POM
mvn -f ui-service/pom.xml clean package -DskipTests
```

This clone does not include the root reactor POM, so `mvn -pl ui-service -am ...` from `/home/marios/Distributed-System` will fail unless the missing top-level Maven parent is restored outside `ui-service/`.

The built JAR will be at:
```
ui-service/target/ui-service-1.0.0-SNAPSHOT.jar
```

### Docker Build

```bash
# From the workspace root
docker build -f ui-service/Dockerfile -t mapreduce-ui-service:latest .
```

## Running the Service

### Locally (Direct JAR)

```bash
export KEYCLOAK_ISSUER_URI="http://192.168.49.2:30180/realms/mapreduce"
export KEYCLOAK_ADMIN_URL="http://192.168.49.2:30180"
export KEYCLOAK_ADMIN_USERNAME="admin"
export KEYCLOAK_ADMIN_PASSWORD="admin-secret"
export MANAGER_BASE_URL="http://localhost:8081"

java -jar ui-service/target/ui-service-1.0.0-SNAPSHOT.jar
```

The service will start on **http://localhost:8080**

### Docker Container

```bash
docker run -d \
  -p 8080:8080 \
  -e KEYCLOAK_ISSUER_URI="http://keycloak:8080/realms/mapreduce" \
  -e KEYCLOAK_ADMIN_URL="http://keycloak:8080" \
  -e KEYCLOAK_ADMIN_USERNAME="admin" \
  -e KEYCLOAK_ADMIN_PASSWORD="admin-secret" \
  -e MANAGER_BASE_URL="http://manager-service:8081" \
  --name ui-service \
  mapreduce-ui-service:latest
```

### Kubernetes

```bash
kubectl apply -f k8s/ui/ui-deployment.yaml
kubectl apply -f k8s/ui/ui-configmap.yaml

# Check deployment
kubectl -n mapreduce get pods,svc -l app=ui-service
```

## Configuration

### Environment Variables

| Variable | Default | Purpose |
|----------|---------|---------|
| `KEYCLOAK_ISSUER_URI` | `http://keycloak:8080/realms/mapreduce` | Keycloak realm URL for JWT validation |
| `KEYCLOAK_ADMIN_URL` | `http://keycloak:8080` | Keycloak admin console URL |
| `KEYCLOAK_ADMIN_USERNAME` | `admin` | Keycloak admin user |
| `KEYCLOAK_ADMIN_PASSWORD` | `admin-secret` | Keycloak admin password |
| `KEYCLOAK_CLIENT_ID` | `mapreduce-cli` | OAuth2 client ID |
| `KEYCLOAK_REALM` | `mapreduce` | Keycloak realm name |
| `MANAGER_BASE_URL` | `http://manager-service:8081` | Manager service base URL |

All variables are sourced from environment at runtime. See `src/main/resources/application.yml` for property mapping.

### File Uploads

The service accepts file uploads up to **1GB** (configurable in `application.yml`):
- Data files: `/api/v1/data/upload` (max 1GB per file)
- Code JARs: `/api/v1/code/upload` (max 1GB per file)

## K8s Builder & Artifacts (new)

- The UI service supports an "artifact-based" K8s build flow used by the `CodeAssistService`:
     - The UI can create a module artifact (a tar.gz) and return a download `url`.
     - A Kubernetes Job (created by the service) downloads that artifact, extracts the module, runs `mvn -DskipTests package`, and uploads produced `target/*.jar` back to the UI via the upload callback endpoint.

- Important endpoints and example commands:

```bash
# create artifact for module
curl -sS -X POST "http://localhost:8080/api/v1/code/assist/artifacts/create?module=manager-service"

# trigger a k8s build (namespace defaults to 'default')
curl -sS -X POST "http://localhost:8080/api/v1/code/assist/modules/build-k8s?module=manager-service&namespace=default"
```

- Internal notes:
     - Artifacts are persisted under the service directory: `.ui-artifacts/<id>.tar.gz`.
     - Generated Job YAMLs are written for debugging to `/tmp/ui-job-*.yaml`.
     - The Job template posts build results to `/api/v1/code/assist/artifacts/upload-result?module=<module>`.
     - If the cluster cannot pull the configured Maven builder image, enable the test mode below to validate the flow without `maven`.

### Builder toggles & troubleshooting

- Environment toggles (use during local testing or to control behavior):
     - `ENABLE_K8S_BUILDS=true` — enable K8s build endpoints (default: disabled)
     - `DISABLE_UI_SECURITY=true` — disable Keycloak checks for local testing (use carefully)
     - `K8S_BUILDER_TEST=true` — use a lightweight `busybox` test command inside Job pods instead of the Maven image; helpful when images are not pullable from the cluster.

- Common issues
     - `ImagePullBackOff` on Job Pods: either use `K8S_BUILDER_TEST=true` to validate YAML/flow, or ensure the builder image (for example `maven:3.9.4-openjdk-21`) is accessible from the cluster (private registry, network policies, air-gapped environment).
     - Jobs cannot reach UI URLs: expose the UI to the cluster (NodePort/Ingress) or adapt the flow to upload artifacts to an in-cluster object store (e.g., MinIO) and have Jobs use that instead.

## Health & Status

### Health Check

```bash
curl http://localhost:8080/actuator/health
# Response: { "status": "UP", "components": {...} }
```

### Prometheus Metrics

```bash
curl http://localhost:8080/actuator/prometheus
# Prometheus-formatted metrics
```

### OpenAPI / Swagger

```
http://localhost:8080/swagger-ui.html
```

Full OpenAPI spec at `/v3/api-docs`

## REST API Endpoints

### Job Management

- `GET /api/v1/jobs` - List all jobs
- `POST /api/v1/jobs` - Submit new job
- `GET /api/v1/jobs/{id}` - Get job details
- `PUT /api/v1/jobs/{id}` - Update job status
- `DELETE /api/v1/jobs/{id}` - Cancel job

### Data Uploads

- `POST /api/v1/data/upload` - Upload input data file
- `GET /api/v1/data/files` - List uploaded files
- `GET /api/v1/data/files/{id}` - Download file

### Code Management

- `POST /api/v1/code/upload` - Upload code JAR
- `GET /api/v1/code/assist/candidates` - Discover built JARs in workspace
- `POST /api/v1/code/assist/candidates/{id}/upload` - Use detected JAR
- `POST /api/v1/code/assist/build?module={module}` - Build example module via Maven

### Admin

- `POST /api/v1/admin/cluster/start` - Start cluster
- `POST /api/v1/admin/cluster/stop` - Stop cluster
- `GET /api/v1/admin/cluster/status` - Cluster status
- `GET /api/v1/admin/logs` - System logs

### Authentication

- `GET /auth/login` - Redirect to Keycloak login
- `GET /auth/logout` - Logout
- `GET /auth/callback` - OAuth2 callback (handled internally)

## Key Components

### Controllers

| Class | Purpose |
|-------|---------|
| `AuthController` | OAuth2 login/logout flow, session management |
| `JobController` | Job submission, listing, status updates |
| `DataController` | Input file uploads and retrieval |
| `CodeController` | Code JAR uploads, artifact discovery, build assistance |
| `AdminController` | Cluster operations (start/stop/status) |
| `GlobalExceptionHandler` | Centralized error handling & response formatting |

### Services

| Class | Purpose |
|-------|---------|
| `CodeAssistService` | JAR discovery (filesystem walk), Maven build execution, artifact validation |

### HTTP Clients

| Class | Purpose |
|-------|---------|
| `ManagerClient` | REST client for manager-service communication (job creation, metadata fetch) |
| `KeycloakAdminClient` | REST client for Keycloak admin operations |

### Configuration

| Class | Purpose |
|-------|---------|
| `SecurityConfig` | OAuth2 resource server setup, JWT validation, CORS, endpoint authorization |
| `WebClientConfig` | Spring RestClient bean configuration for HTTP clients |
| `OpenApiConfig` | Swagger/OpenAPI documentation setup |

## Development

### Project Structure

```
ui-service/
├── src/main/
│   ├── java/gr/tuc/distributed/ui/
│   │   ├── UiApplication.java                 (Main entry point)
│   │   ├── controller/                        (REST endpoints)
│   │   ├── service/                           (Business logic)
│   │   ├── client/                            (External API clients)
│   │   └── config/                            (Spring configuration)
│   └── resources/
│       ├── application.yml                    (Configuration)
│       ├── static/
│       │   ├── index.html                     (Main dashboard)
│       │   └── *.css, *.js                    (Assets)
│       └── db/
│           └── migration/                     (Flyway SQL scripts)
├── pom.xml                                   (Maven dependencies)
├── Dockerfile                                (Multi-stage container build)
└── README.md                                 (This file)
```

### Building with Hot Reload (Development)

```bash
# Terminal 1: Start Spring Boot DevTools (auto-reload on file changes)
mvn -f ui-service/pom.xml spring-boot:run

# Terminal 2: Watch and rebuild static assets (if using build tool)
# Or simply refresh browser after editing HTML/CSS/JS
```

### Running Tests

```bash
mvn -f ui-service/pom.xml test
```

## Code Split Compliance

This service is owned by Marios (Frontend/UI) as per `code_split_plan.md` with 30% ownership of frontend UI and controllers. All backend modifications remain scoped to this module to avoid conflicts with other teams' code.

## Troubleshooting

### Service won't start
- **Check Keycloak is reachable**: `curl -i http://192.168.49.2:30180`
- **Check MANAGER_BASE_URL**: `curl -i http://manager-service:8081/actuator/health`
- **Check port 8080**: `lsof -i :8080` (kill conflicting process if needed)

### JAR detection returns empty list
- **Ensure examples are built**: build the example module you want, for example `mvn -f examples/wordcount/pom.xml clean package -DskipTests`
- **Check workspace structure**: `find examples -name "*.jar" | grep target`
- **Clear cache**: Service rescans on every request; no caching

### Build assist fails
- **Ensure Maven is installed**: `which mvn`
- **Check module exists**: Must be one of `wordcount|loggrep|arraylookup`
- **Review build output**: Response includes last 120 lines of Maven build log

### Authentication issues
- **Check token expiry**: Keycloak tokens expire after ~15 minutes; login again
- **Verify issuer-uri**: Must match exactly: `http://192.168.49.2:30180/realms/mapreduce`
- **Check scope**: Ensure OAuth2 client `mapreduce-cli` has proper realm roles

## Expanded Examples

Below are concrete examples and step-by-step guidance for working with the UI service, artifacts, and K8s builder.

1) Create an artifact for a module and inspect response

```bash
MODULE=manager-service
curl -sS -X POST "http://localhost:8080/api/v1/code/assist/artifacts/create?module=${MODULE}" -H "Accept: application/json" | jq .
# Response includes: { "id": "<id>", "path": ".../.ui-artifacts/<id>.tar.gz", "url": "http://.../api/v1/code/assist/artifacts/<id>" }
```

2) Trigger a K8s build (service will generate Job YAML and call `kubectl apply`)

```bash
# ensure the UI is reachable from this controller process (or from cluster)
curl -sS -X POST "http://localhost:8080/api/v1/code/assist/modules/build-k8s?module=${MODULE}&namespace=default" -w "\nHTTP:%{http_code}\n"

# If successful, check generated YAML under /tmp/ui-job-*.yaml and check cluster objects:
kubectl -n default get jobs
kubectl -n default describe job <job-name>
kubectl -n default get pods -l job-name=<job-name>
kubectl -n default logs <pod-name> -c builder
```

3) Manually inspect the generated Job YAML (helpful when Job Pods fail to start)

```bash
ls -1 /tmp/ui-job-*.yaml
sed -n '1,240p' /tmp/ui-job-<timestamp>.yaml
```

Search for the `command` field to verify the generated script includes:
- `curl -fSL '<artifactUrl>' -o /workspace/artifact.tar.gz`
- `tar -xzf /workspace/artifact.tar.gz -C /workspace`
- `mvn -DskipTests package`
- upload loop posting `target/*.jar` to `/api/v1/code/assist/artifacts/upload-result?module=<module>`

4) When cluster images are not pullable

- Use the lightweight test mode to validate YAML generation and the controller flow without requiring the Maven image:

```bash
export K8S_BUILDER_TEST=true
# re-run the build-k8s POST from step 2
```

- Alternatively ensure the builder image is reachable (pullable) by the cluster. Consider using an available Maven image tag (for example `maven:3.9.4-jdk-17`) or push the image to a registry accessible to the cluster.

## Artifact Upload Callback

K8s builder Jobs POST build artifacts back to the UI using the `upload-result` endpoint. The endpoint expects a multipart `file` form field and an associated `module` query parameter. Example (from inside a pod):

```bash
curl -sS -X POST "${UI_BASE}/api/v1/code/assist/artifacts/upload-result?module=${MODULE}" -F file=@target/my-module-1.0.0.jar
```

The service stores uploaded artifacts in `.ui-artifacts/` and returns JSON with stored path information.

## Exposing UI to the Cluster

If a Job running in-cluster needs to download artifacts from the UI, the cluster must be able to reach the UI base URL used in the artifact `url`.

Options:
- Expose the UI via a Kubernetes `Service` + `Ingress` or `NodePort` so the cluster can reach it.
- Use an in-cluster object store (MinIO) for artifact hosting; upload artifacts from UI to MinIO and update Jobs to download from MinIO.

## Developer Notes and Debugging Tips

- `createModuleArtifact()` stores artifacts under the service working directory in `.ui-artifacts/` and returns a JSON map containing `id`, `path`, and `url`.
- Generated Job YAMLs are written to `/tmp/ui-job-*.yaml` — inspect these if `kubectl` reports errors or Pods fail (image pull, command quoting, resource format issues).
- If Jobs fail immediately with `ImagePullBackOff`, inspect `kubectl describe pod` for the image and the registry error. Use `K8S_BUILDER_TEST=true` to bypass.
- For reproducible local development, run the UI with `DISABLE_UI_SECURITY=true` to bypass Keycloak during iterative testing.

## Contributing

- Follow the repository `code_split_plan.md` for ownership boundaries.
- Add unit tests for new controller endpoints under `ui-service/src/test/java/...` and run `mvn -f ui-service/pom.xml test`.

## License

Part of the distributed MapReduce system. See LICENSE in workspace root.
