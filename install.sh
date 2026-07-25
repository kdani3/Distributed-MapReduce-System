#!/usr/bin/env bash
# ═══════════════════════════════════════════════════════════════
#  MapReduce Platform — One-Command Kubernetes Installer
#
#  Deploys the full distributed MapReduce system to a Kubernetes
#  cluster (Minikube or Okeanos/generic).
#
#  Usage:
#    ./install.sh                    # auto-detect Minikube
#    ./install.sh --node-ip <IP>     # use a specific node IP
#    ./install.sh --registry <REG>   # push to a remote registry
#    ./install.sh --skip-build       # skip Docker image builds
#    ./install.sh --uninstall        # tear down everything
#
#  Prerequisites:
#    - kubectl configured and pointing to your cluster
#    - Docker (or Minikube's Docker daemon)
#    - Java 21+ and Maven (for building JARs and the CLI)
# ═══════════════════════════════════════════════════════════════

set -euo pipefail

# ── Color helpers ────────────────────────────────────────────
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[0;33m'
BLUE='\033[0;34m'
BOLD='\033[1m'
DIM='\033[2m'
NC='\033[0m'

header()  { echo -e "\n${BOLD}${BLUE}══════════════════════════════════════════${NC}"; echo -e "${BOLD}${BLUE}  $1${NC}"; echo -e "${BOLD}${BLUE}══════════════════════════════════════════${NC}"; }
step()    { echo -e "\n${BOLD}▸ $1${NC}"; }
ok()      { echo -e "  ${GREEN}✓${NC} $1"; }
warn()    { echo -e "  ${YELLOW}!${NC} $1"; }
fail()    { echo -e "  ${RED}✗${NC} $1"; exit 1; }
info()    { echo -e "  ${DIM}$1${NC}"; }

# ── Parse arguments ──────────────────────────────────────────
NODE_IP=""
REGISTRY=""
SKIP_BUILD=false
UNINSTALL=false
NAMESPACE="mapreduce"

while [[ $# -gt 0 ]]; do
    case "$1" in
        --node-ip)     NODE_IP="$2"; shift 2 ;;
        --registry)    REGISTRY="$2"; shift 2 ;;
        --skip-build)  SKIP_BUILD=true; shift ;;
        --uninstall)   UNINSTALL=true; shift ;;
        --namespace)   NAMESPACE="$2"; shift 2 ;;
        -h|--help)
            echo "Usage: $0 [OPTIONS]"
            echo ""
            echo "Options:"
            echo "  --node-ip <IP>       Node IP for NodePort services (auto-detected for Minikube)"
            echo "  --registry <REG>     Docker registry prefix (e.g. docker.io/myuser)"
            echo "  --skip-build         Skip building Docker images"
            echo "  --uninstall          Tear down the entire system"
            echo "  --namespace <NS>     Kubernetes namespace (default: mapreduce)"
            echo "  -h, --help           Show this help"
            exit 0
            ;;
        *) fail "Unknown option: $1" ;;
    esac
done

# ── Resolve paths ────────────────────────────────────────────
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$SCRIPT_DIR"
K8S_DIR="$PROJECT_DIR/k8s"

# ── Uninstall mode ───────────────────────────────────────────
if [ "$UNINSTALL" = true ]; then
    header "Uninstalling MapReduce Platform"

    step "Deleting all worker jobs"
    kubectl delete jobs -n "$NAMESPACE" -l app=mapreduce-worker --ignore-not-found 2>/dev/null || true

    step "Deleting application services"
    kubectl delete -f "$K8S_DIR/ui/" --ignore-not-found 2>/dev/null || true
    kubectl delete -f "$K8S_DIR/manager/" --ignore-not-found 2>/dev/null || true

    step "Deleting infrastructure"
    kubectl delete -f "$K8S_DIR/keycloak/" --ignore-not-found 2>/dev/null || true
    kubectl delete -f "$K8S_DIR/minio/" --ignore-not-found 2>/dev/null || true
    kubectl delete -f "$K8S_DIR/postgres/" --ignore-not-found 2>/dev/null || true

    step "Deleting PVCs"
    kubectl delete pvc -n "$NAMESPACE" --all --ignore-not-found 2>/dev/null || true

    step "Deleting namespace"
    kubectl delete namespace "$NAMESPACE" --ignore-not-found 2>/dev/null || true

    ok "MapReduce system fully removed."
    exit 0
fi

# ═══════════════════════════════════════════════════════════════
#  INSTALLATION
# ═══════════════════════════════════════════════════════════════
header "MapReduce Platform — Kubernetes Installer"
echo ""
info "Project:   $PROJECT_DIR"
info "K8s dir:   $K8S_DIR"
info "Namespace: $NAMESPACE"

# ── Step 0: Prerequisites check ──────────────────────────────
step "Step 0: Checking prerequisites"

command -v kubectl >/dev/null 2>&1 || fail "kubectl not found. Install: https://kubernetes.io/docs/tasks/tools/"
ok "kubectl found"

command -v docker >/dev/null 2>&1 || fail "docker not found."
ok "docker found"

# Check cluster connectivity
kubectl cluster-info >/dev/null 2>&1 || fail "Cannot connect to Kubernetes cluster. Is your kubeconfig correct?"
ok "Kubernetes cluster reachable"

# ── Detect Minikube or resolve Node IP ───────────────────────
step "Step 1: Detecting cluster type"

IS_MINIKUBE=false
if command -v minikube >/dev/null 2>&1 && minikube status --format='{{.Host}}' 2>/dev/null | grep -q "Running"; then
    IS_MINIKUBE=true
    ok "Minikube detected (running)"

    if [ -z "$NODE_IP" ]; then
        NODE_IP=$(minikube ip)
        ok "Minikube IP: $NODE_IP"
    fi
else
    info "Minikube not detected — using generic Kubernetes cluster"
    if [ -z "$NODE_IP" ]; then
        NODE_IP=$(kubectl get nodes -o jsonpath='{.items[0].status.addresses[?(@.type=="InternalIP")].address}' 2>/dev/null || echo "")
        if [ -z "$NODE_IP" ]; then
            NODE_IP=$(kubectl get nodes -o jsonpath='{.items[0].status.addresses[?(@.type=="ExternalIP")].address}' 2>/dev/null || echo "")
        fi
        if [ -z "$NODE_IP" ]; then
            fail "Cannot detect node IP. Use --node-ip <IP>"
        fi
        ok "Node IP detected: $NODE_IP"
    else
        ok "Node IP (provided): $NODE_IP"
    fi
fi

# ── Determine image names ────────────────────────────────────
if [ -n "$REGISTRY" ]; then
    IMG_UI="$REGISTRY/mapreduce-ui-service:latest"
    IMG_MANAGER="$REGISTRY/mapreduce-manager-service:latest"
    IMG_WORKER="$REGISTRY/mapreduce-worker:latest"
else
    IMG_UI="mapreduce/ui-service:latest"
    IMG_MANAGER="mapreduce/manager-service:latest"
    IMG_WORKER="mapreduce/worker:latest"
fi
info "Images: $IMG_UI, $IMG_MANAGER, $IMG_WORKER"

# ── Step 2: Build Docker images ──────────────────────────────
if [ "$SKIP_BUILD" = false ]; then
    step "Step 2: Building Docker images"

    if [ "$IS_MINIKUBE" = true ]; then
        info "Pointing Docker CLI to Minikube's daemon"
        eval "$(minikube docker-env)"
    fi

    info "Building UI Service image..."
    docker build -t "$IMG_UI" -f "$PROJECT_DIR/ui-service/Dockerfile" "$PROJECT_DIR" --quiet
    ok "Built $IMG_UI"

    info "Building Manager Service image..."
    docker build -t "$IMG_MANAGER" -f "$PROJECT_DIR/manager-service/Dockerfile" "$PROJECT_DIR" --quiet
    ok "Built $IMG_MANAGER"

    info "Building Worker image..."
    docker build -t "$IMG_WORKER" -f "$PROJECT_DIR/worker/Dockerfile" "$PROJECT_DIR" --quiet
    ok "Built $IMG_WORKER"

    # Push to registry if specified
    if [ -n "$REGISTRY" ]; then
        info "Pushing images to $REGISTRY ..."
        docker push "$IMG_UI"
        docker push "$IMG_MANAGER"
        docker push "$IMG_WORKER"
        ok "All images pushed"
    fi
else
    step "Step 2: Skipping Docker builds (--skip-build)"
fi

# ── Step 3: Patch manifests for this cluster ─────────────────
step "Step 3: Configuring manifests for node IP ${NODE_IP}"

# Update MinIO public endpoint
sed -i "s|http://[0-9.]*:30900|http://${NODE_IP}:30900|g" \
    "$K8S_DIR/minio/minio-statefulset.yaml" \
    "$K8S_DIR/manager/manager-configmap.yaml"
ok "Patched MinIO public endpoint → http://${NODE_IP}:30900"

# Update worker image if using a custom registry
if [ -n "$REGISTRY" ]; then
    sed -i "s|WORKER_IMAGE:.*|WORKER_IMAGE: $IMG_WORKER|" "$K8S_DIR/manager/manager-configmap.yaml"
    ok "Patched worker image → $IMG_WORKER"
fi

# ── Step 4: Apply namespace ──────────────────────────────────
step "Step 4: Creating namespace"

kubectl apply -f "$K8S_DIR/namespace/namespace.yaml"
ok "Namespace '$NAMESPACE' created"

# ── Step 5: Deploy infrastructure ────────────────────────────
step "Step 5: Deploying infrastructure"

info "Deploying PostgreSQL..."
kubectl apply -f "$K8S_DIR/postgres/"
ok "PostgreSQL manifests applied"

info "Deploying MinIO..."
kubectl apply -f "$K8S_DIR/minio/"
ok "MinIO manifests applied"

info "Deploying Keycloak..."
kubectl apply -f "$K8S_DIR/keycloak/"
ok "Keycloak manifests applied"

# ── Step 6: Wait for infrastructure ──────────────────────────
step "Step 6: Waiting for infrastructure pods"

info "Waiting for PostgreSQL..."
kubectl rollout status statefulset/postgres -n "$NAMESPACE" --timeout=180s
ok "PostgreSQL ready"

info "Waiting for MinIO..."
kubectl rollout status statefulset/minio -n "$NAMESPACE" --timeout=180s
ok "MinIO ready"

info "Waiting for Keycloak..."
kubectl rollout status deployment/keycloak -n "$NAMESPACE" --timeout=300s
ok "Keycloak ready"

# ── Step 7: Configure Keycloak ───────────────────────────────
step "Step 7: Configuring Keycloak (realm, client, roles)"

KEYCLOAK_POD=$(kubectl get pod -n "$NAMESPACE" -l app=keycloak -o jsonpath='{.items[0].metadata.name}')
KCADM="kubectl exec -n $NAMESPACE $KEYCLOAK_POD -- /opt/keycloak/bin/kcadm.sh"
KCADM_AUTH="--no-config --server http://localhost:8080 --realm master --user admin --password admin-secret"

# Wait for kcadm to be ready (Keycloak may need a moment after readiness)
for i in $(seq 1 10); do
    if $KCADM get realms/master $KCADM_AUTH &>/dev/null; then
        break
    fi
    info "Waiting for Keycloak Admin CLI ($i/10)..."
    sleep 5
done

# Create the mapreduce realm if it doesn't exist
if ! $KCADM get realms/mapreduce $KCADM_AUTH 2>/dev/null | grep -q mapreduce; then
    $KCADM create realms -s realm=mapreduce -s enabled=true $KCADM_AUTH
    ok "Created 'mapreduce' realm"
else
    ok "Realm 'mapreduce' already exists"
fi

# Create mapreduce-cli client
if ! $KCADM get clients -r mapreduce -q clientId=mapreduce-cli $KCADM_AUTH 2>/dev/null | grep -q mapreduce-cli; then
    $KCADM create clients -r mapreduce \
        -s clientId=mapreduce-cli -s publicClient=true \
        -s directAccessGrantsEnabled=true -s standardFlowEnabled=false \
        -s fullScopeAllowed=true $KCADM_AUTH
    ok "Created 'mapreduce-cli' client"
else
    ok "Client 'mapreduce-cli' already exists"
fi

# Create realm roles
for role in admin user; do
    if ! $KCADM get roles -r mapreduce $KCADM_AUTH 2>/dev/null | grep -q "\"$role\""; then
        $KCADM create roles -r mapreduce -s name="$role" $KCADM_AUTH
        ok "Created role: $role"
    else
        ok "Role '$role' already exists"
    fi
done

# Composite admin role with realm-management permissions
for mgmt_role in manage-users view-users query-users; do
    $KCADM add-roles -r mapreduce --rname admin \
        --cclientid realm-management --rolename "$mgmt_role" $KCADM_AUTH 2>/dev/null || true
done
ok "Admin role composites configured"

# Remove required-field constraints from user profile
kubectl exec -n "$NAMESPACE" "$KEYCLOAK_POD" -- bash -c '
    TOKEN=$(curl -sf http://localhost:8080/realms/master/protocol/openid-connect/token \
        -d "grant_type=password&client_id=admin-cli&username=admin&password=admin-secret" \
        | python3 -c "import sys,json; print(json.load(sys.stdin)[\"access_token\"])")
    PROFILE=$(curl -sf http://localhost:8080/admin/realms/mapreduce/users/profile \
        -H "Authorization: Bearer $TOKEN")
    FIXED=$(echo "$PROFILE" | python3 -c "
import sys, json
p = json.load(sys.stdin)
for a in p.get(\"attributes\", []):
    a.pop(\"required\", None)
print(json.dumps(p))")
    curl -sf -X PUT http://localhost:8080/admin/realms/mapreduce/users/profile \
        -H "Authorization: Bearer $TOKEN" \
        -H "Content-Type: application/json" \
        -d "$FIXED" > /dev/null
' 2>/dev/null || warn "Could not patch user profile (may already be clean)"
ok "User profile constraints removed"

# Create admin user
ADMIN_EXISTS=$($KCADM get users -r mapreduce -q username=admin $KCADM_AUTH 2>/dev/null | grep -c '"username"' || echo "0")
if [ "$ADMIN_EXISTS" = "0" ]; then
    $KCADM create users -r mapreduce \
        -s username=admin -s enabled=true $KCADM_AUTH
    $KCADM set-password -r mapreduce --username admin --new-password admin-secret $KCADM_AUTH
    $KCADM add-roles -r mapreduce --uusername admin --rolename admin $KCADM_AUTH
    ok "Created admin user (admin / admin-secret)"
else
    ok "Admin user already exists"
fi

# ── Step 8: Deploy application services ──────────────────────
step "Step 8: Deploying application services"

info "Deploying Manager Service..."
kubectl apply -f "$K8S_DIR/manager/"
ok "Manager Service manifests applied"

info "Waiting for Manager Service..."
kubectl rollout status statefulset/manager-service -n "$NAMESPACE" --timeout=300s
ok "Manager Service ready"

info "Deploying UI Service..."
kubectl apply -f "$K8S_DIR/ui/"
ok "UI Service manifests applied"

info "Waiting for UI Service..."
kubectl rollout status deployment/ui-service -n "$NAMESPACE" --timeout=180s
ok "UI Service ready"

# ── Step 9: Build CLI tool ───────────────────────────────────
step "Step 9: Building CLI tool"

if command -v mvn >/dev/null 2>&1; then
    (cd "$PROJECT_DIR" && mvn -pl common,cli -am package -DskipTests -q 2>/dev/null) && \
        ok "CLI JAR built: $PROJECT_DIR/cli/target/mr.jar" || \
        warn "CLI build failed — you can build manually: mvn -pl common,cli -am package -DskipTests"
else
    warn "Maven not found — install Maven and run: mvn -pl common,cli -am package -DskipTests"
fi

# ── Step 10: Build example JARs ──────────────────────────────
step "Step 10: Building example JARs"

if command -v mvn >/dev/null 2>&1; then
    EXAMPLES="examples/wordcount,examples/invertedindex,examples/termvector,examples/selfjoin"
    (cd "$PROJECT_DIR" && mvn -pl common,$EXAMPLES -am package -DskipTests -q 2>/dev/null) && \
        ok "All example JARs built (wordcount, invertedindex, termvector, selfjoin)" || \
        warn "Example build failed — build manually: mvn -pl common,$EXAMPLES -am package -DskipTests"
else
    warn "Skipping (Maven not available)"
fi

# ── Step 11: Verify deployment ───────────────────────────────
step "Step 11: Verifying deployment"
echo ""

echo -e "${BOLD}  Pod Status:${NC}"
kubectl get pods -n "$NAMESPACE" -o wide --no-headers | while read -r line; do
    POD_STATUS=$(echo "$line" | awk '{print $3}')
    if [ "$POD_STATUS" = "Running" ] || [ "$POD_STATUS" = "Completed" ]; then
        echo -e "  ${GREEN}●${NC} $line"
    else
        echo -e "  ${YELLOW}●${NC} $line"
    fi
done

echo ""
echo -e "${BOLD}  Service Endpoints:${NC}"
echo -e "  ${GREEN}●${NC} UI Service (API):      http://${NODE_IP}:30080"
echo -e "  ${GREEN}●${NC} Swagger UI:            http://${NODE_IP}:30080/swagger-ui.html"
echo -e "  ${GREEN}●${NC} Keycloak Console:      http://${NODE_IP}:30180"
echo -e "  ${GREEN}●${NC} MinIO Console:         http://${NODE_IP}:30901"
echo -e "  ${GREEN}●${NC} MinIO S3 API:          http://${NODE_IP}:30900"

# ═══════════════════════════════════════════════════════════════
#  SUMMARY
# ═══════════════════════════════════════════════════════════════
echo ""
header "Installation Complete!"
echo ""
echo -e "  ${BOLD}Quick Start:${NC}"
echo ""
echo -e "  ${DIM}# Use the CLI:${NC}"
echo -e "  java -jar cli/target/mr.jar"
echo ""
echo -e "  ${DIM}# Or in interactive shell mode:${NC}"
echo -e "  java -jar cli/target/mr.jar"
echo -e "  mr> login --url http://${NODE_IP}:30080"
echo -e "  mr> run data.txt examples/wordcount/target/wordcount-1.0.0-SNAPSHOT.jar"
echo ""
echo -e "  ${DIM}# Run benchmark examples:${NC}"
echo -e "  ./scripts/run-wordcount.sh http://${NODE_IP}:30080"
echo -e "  ./scripts/run-invertedindex.sh http://${NODE_IP}:30080"
echo -e "  ./scripts/run-termvector.sh http://${NODE_IP}:30080"
echo -e "  ./scripts/run-selfjoin.sh http://${NODE_IP}:30080"
echo ""
echo -e "  ${DIM}# Apache Bench concurrency test:${NC}"
echo -e "  ab -n 100 -c 10 -H 'Authorization: Bearer <TOKEN>' http://${NODE_IP}:30080/api/v1/jobs"
echo ""
echo -e "  ${DIM}# Uninstall:${NC}"
echo -e "  ./install.sh --uninstall"
echo ""
