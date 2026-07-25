#!/bin/bash
# ─────────────────────────────────────────────────────────────
# run-wordcount.sh — Full MapReduce test for a single user
#
# Registers a user, logs in, runs the wordcount example,
# polls until completion, and fetches results.
#
# Usage:
#   ./run-wordcount.sh [BASE_URL]
#
# Example:
#   ./run-wordcount.sh
#   ./run-wordcount.sh http://192.168.49.2:30080
# ─────────────────────────────────────────────────────────────

set -euo pipefail

BASE_URL="${1:-http://192.168.49.2:30080}"
USERNAME="testrunner"
PASSWORD="123456"
EMAIL="testrunner@test.tuc.gr"
FIRST_NAME="Test"
LAST_NAME="Runner"
REDUCERS=2
POLL_INTERVAL=5

# Paths
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
DATA_FILE="$PROJECT_DIR/examples/wordcount/src/main/resources/input.txt"
CODE_JAR="$PROJECT_DIR/examples/wordcount/target/wordcount-1.0.0-SNAPSHOT.jar"
CLI_JAR="$PROJECT_DIR/cli/target/mr.jar"

GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[0;33m'
DIM='\033[2m'
BOLD='\033[1m'
NC='\033[0m'

header() { echo -e "\n${BOLD}═══ $1 ═══${NC}"; }
ok()     { echo -e "  ${GREEN}✓${NC} $1"; }
fail()   { echo -e "  ${RED}✗${NC} $1"; exit 1; }
info()   { echo -e "  ${DIM}$1${NC}"; }

# ── Validate prerequisites ──────────────────────────────────
header "Checking prerequisites"

if [ ! -f "$CLI_JAR" ]; then
    info "CLI JAR not found, building..."
    (cd "$PROJECT_DIR" && mvn -pl common,cli -am package -DskipTests -q 2>/dev/null) || fail "Failed to build CLI"
fi
ok "CLI JAR: $CLI_JAR"

if [ ! -f "$CODE_JAR" ]; then
    info "Wordcount JAR not found, building..."
    (cd "$PROJECT_DIR" && mvn -pl examples/wordcount -am package -DskipTests -q 2>/dev/null) || fail "Failed to build wordcount"
fi
ok "Code JAR: $CODE_JAR"

# If no sample data file exists, create one
if [ ! -f "$DATA_FILE" ]; then
    info "Creating sample input data..."
    mkdir -p "$(dirname "$DATA_FILE")"
    cat > "$DATA_FILE" << 'EOF'
the quick brown fox jumps over the lazy dog
the dog barked at the fox and the fox ran away
a quick brown dog outfoxed the lazy fox
the lazy brown fox slept under the big tree
brown leaves fell from the big tree in autumn
the fox and the dog became friends in the end
a lazy dog is not always a bad dog
the quick fox jumped over the brown fence
EOF
    ok "Created sample data: $DATA_FILE"
else
    ok "Data file: $DATA_FILE"
fi

# ── Step 1: Register user ───────────────────────────────────
header "Step 1: Register user '${USERNAME}'"

REG_RESPONSE=$(curl -s -w "\n%{http_code}" -X POST "${BASE_URL}/api/auth/register" \
    -H "Content-Type: application/json" \
    -d "{
        \"username\": \"${USERNAME}\",
        \"password\": \"${PASSWORD}\",
        \"email\": \"${EMAIL}\",
        \"firstName\": \"${FIRST_NAME}\",
        \"lastName\": \"${LAST_NAME}\"
    }" 2>&1)

REG_CODE=$(echo "$REG_RESPONSE" | tail -1)
if [ "$REG_CODE" = "201" ]; then
    ok "User registered"
elif [ "$REG_CODE" = "409" ]; then
    ok "User already exists — continuing"
else
    fail "Registration failed (HTTP $REG_CODE): $(echo "$REG_RESPONSE" | head -n -1)"
fi

# ── Step 2: Login ───────────────────────────────────────────
header "Step 2: Login"

LOGIN_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/auth/token" \
    -H "Content-Type: application/json" \
    -d "{\"username\": \"${USERNAME}\", \"password\": \"${PASSWORD}\"}")

TOKEN=$(echo "$LOGIN_RESPONSE" | python3 -c "import sys,json; print(json.load(sys.stdin).get('access_token',''))" 2>/dev/null || echo "")

if [ -z "$TOKEN" ]; then
    fail "Login failed: $LOGIN_RESPONSE"
fi
ok "Got JWT token"

# ── Step 3: Upload data ────────────────────────────────────
header "Step 3: Upload data"

UPLOAD_DATA=$(curl -s -X POST "${BASE_URL}/api/v1/data" \
    -H "Authorization: Bearer ${TOKEN}" \
    -F "file=@${DATA_FILE}")

DATA_ID=$(echo "$UPLOAD_DATA" | python3 -c "
import sys, json
d = json.load(sys.stdin)
print(d.get('id', d.get('fileId', '')))
" 2>/dev/null || echo "")

if [ -z "$DATA_ID" ]; then
    fail "Data upload failed: $UPLOAD_DATA"
fi
ok "Data uploaded (id: ${DATA_ID})"

# ── Step 4: Upload code ────────────────────────────────────
header "Step 4: Upload code JAR"

UPLOAD_CODE=$(curl -s -X POST "${BASE_URL}/api/v1/code" \
    -H "Authorization: Bearer ${TOKEN}" \
    -F "file=@${CODE_JAR}")

CODE_ID=$(echo "$UPLOAD_CODE" | python3 -c "
import sys, json
d = json.load(sys.stdin)
print(d.get('id', d.get('fileId', '')))
" 2>/dev/null || echo "")

if [ -z "$CODE_ID" ]; then
    fail "Code upload failed: $UPLOAD_CODE"
fi
ok "Code uploaded (id: ${CODE_ID})"

# ── Step 5: Submit job ──────────────────────────────────────
header "Step 5: Submit MapReduce job"

SUBMIT_RESPONSE=$(curl -s -X POST "${BASE_URL}/api/v1/jobs" \
    -H "Authorization: Bearer ${TOKEN}" \
    -H "Content-Type: application/json" \
    -d "{\"dataId\": \"${DATA_ID}\", \"codeId\": \"${CODE_ID}\", \"numReducers\": ${REDUCERS}}")

JOB_ID=$(echo "$SUBMIT_RESPONSE" | python3 -c "import sys,json; print(json.load(sys.stdin).get('jobId',''))" 2>/dev/null || echo "")

if [ -z "$JOB_ID" ]; then
    fail "Submit failed: $SUBMIT_RESPONSE"
fi
ok "Job submitted (id: ${JOB_ID})"

# ── Step 6: Poll until completion ───────────────────────────
header "Step 6: Waiting for job to complete"
info "Polling every ${POLL_INTERVAL}s ..."

while true; do
    STATUS_RESPONSE=$(curl -s -X GET "${BASE_URL}/api/v1/jobs/${JOB_ID}" \
        -H "Authorization: Bearer ${TOKEN}")

    STATUS=$(echo "$STATUS_RESPONSE" | python3 -c "import sys,json; print(json.load(sys.stdin).get('status','UNKNOWN'))" 2>/dev/null || echo "UNKNOWN")

    printf "\r  Status: %-20s" "$STATUS"

    case "$STATUS" in
        COMPLETED)
            echo ""
            ok "Job completed!"
            break
            ;;
        FAILED)
            echo ""
            ERROR_MSG=$(echo "$STATUS_RESPONSE" | python3 -c "import sys,json; print(json.load(sys.stdin).get('errorMessage','unknown'))" 2>/dev/null || echo "")
            fail "Job failed: ${ERROR_MSG}"
            ;;
        CANCELLED)
            echo ""
            fail "Job was cancelled"
            ;;
        *)
            sleep "$POLL_INTERVAL"
            ;;
    esac
done

# ── Step 7: Fetch results ──────────────────────────────────
header "Step 7: Results"

OUTPUT_URLS=$(echo "$STATUS_RESPONSE" | python3 -c "
import sys, json
urls = json.load(sys.stdin).get('outputUrls', [])
for u in urls:
    print(u)
" 2>/dev/null)

if [ -z "$OUTPUT_URLS" ]; then
    fail "No output URLs found"
fi

echo ""
while IFS= read -r url; do
    
    CONTENT=$(curl -s "$url")
    echo "$CONTENT"
    echo ""
done <<< "$OUTPUT_URLS"

# ── Summary ─────────────────────────────────────────────────
header "Done"
ok "User:    ${USERNAME}"
ok "Job ID:  ${JOB_ID}"
ok "Status:  COMPLETED"
echo ""
