#!/bin/bash
# ─────────────────────────────────────────────────────────────
# delete-users.sh — Delete all users from the mapreduce realm
#
# Usage:
#   ./delete-users.sh [KEYCLOAK_URL]
#
# Example:
#   ./delete-users.sh
#   ./delete-users.sh http://192.168.49.2:30080
#
# Uses the Keycloak Admin REST API directly via port-forward.
# ─────────────────────────────────────────────────────────────

set -euo pipefail

KEYCLOAK_URL="${1:-http://$(minikube ip):30180}"
REALM="mapreduce"
ADMIN_USER="admin"
ADMIN_PASS="admin-secret"

GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[0;33m'
NC='\033[0m'

# ── Get admin token ─────────────────────────────────────────
echo "Getting admin token from ${KEYCLOAK_URL} ..."
RESPONSE=$(curl -s -X POST "${KEYCLOAK_URL}/realms/master/protocol/openid-connect/token" \
    -d "grant_type=password" \
    -d "client_id=admin-cli" \
    -d "username=${ADMIN_USER}" \
    -d "password=${ADMIN_PASS}")

TOKEN=$(echo "$RESPONSE" | python3 -c "import sys,json; d=json.load(sys.stdin); print(d.get('access_token',''))" 2>/dev/null || echo "")

if [ -z "$TOKEN" ]; then
    echo -e "${RED}✗${NC} Failed to get admin token. Check credentials."
    exit 1
fi
echo -e "${GREEN}✓${NC} Got admin token"

# ── List test users only ────────────────────────────────────
echo "Fetching users from realm '${REALM}' ..."
USERS=$(curl -s -X GET "${KEYCLOAK_URL}/admin/realms/${REALM}/users?max=1000" \
    -H "Authorization: Bearer ${TOKEN}")

# Filter: only testuser1, testuser2, … (created by register-users.sh)
FILTERED=$(echo "$USERS" | python3 -c "
import sys, json, re
users = [u for u in json.load(sys.stdin) if re.fullmatch(r'testuser\d+', u.get('username',''))]
for u in users:
    print(u['id'] + ':' + u['username'])
print('COUNT:' + str(len(users)))
")

COUNT=$(echo "$FILTERED" | grep '^COUNT:' | cut -d: -f2)
echo "Found ${COUNT} test users (other users will NOT be touched)"
echo ""

if [ "$COUNT" = "0" ]; then
    echo "Nothing to delete."
    exit 0
fi

# ── Delete each test user ───────────────────────────────────
deleted=0
skipped=0

for row in $(echo "$FILTERED" | grep -v '^COUNT:'); do
    user_id="${row%%:*}"
    username="${row#*:}"

    http_code=$(curl -s -o /dev/null -w "%{http_code}" -X DELETE \
        "${KEYCLOAK_URL}/admin/realms/${REALM}/users/${user_id}" \
        -H "Authorization: Bearer ${TOKEN}")

    if [ "$http_code" = "204" ]; then
        echo -e "  ${GREEN}✓${NC} Deleted ${username}"
        ((deleted++)) || true
    else
        echo -e "  ${RED}✗${NC} Failed to delete ${username} — HTTP ${http_code}"
        ((skipped++)) || true
    fi
done

echo ""
echo "Done: ${deleted} deleted, ${skipped} failed"
