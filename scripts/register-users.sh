#!/bin/bash
# ─────────────────────────────────────────────────────────────
# register-users.sh — Bulk-register N test users via the API
#
# Usage:
#   ./register-users.sh <N> [BASE_URL]
#
# Examples:
#   ./register-users.sh 10
#   ./register-users.sh 5 http://192.168.49.2:30080
#
# Creates users: testuser1, testuser2, … testuser<N>
# All with password: 123456
# ─────────────────────────────────────────────────────────────

set -euo pipefail

N="${1:?Usage: $0 <number_of_users> [base_url]}"
BASE_URL="${2:-http://192.168.49.2:30080}"
PASSWORD="123456"

GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[0;33m'
NC='\033[0m'

echo "Registering ${N} users at ${BASE_URL} ..."
echo ""

success=0
failed=0

for i in $(seq 1 "$N"); do
    username="testuser${i}"
    email="testuser${i}@test.tuc.gr"
    first_name="Test"
    last_name="User${i}"

    response=$(curl -s -w "\n%{http_code}" -X POST "${BASE_URL}/api/auth/register" \
        -H "Content-Type: application/json" \
        -d "{
            \"username\": \"${username}\",
            \"password\": \"${PASSWORD}\",
            \"email\": \"${email}\",
            \"firstName\": \"${first_name}\",
            \"lastName\": \"${last_name}\"
        }" 2>&1)

    http_code=$(echo "$response" | tail -1)
    body=$(echo "$response" | head -n -1)

    if [ "$http_code" = "201" ]; then
        echo -e "  ${GREEN}✓${NC} ${username} (${email})"
        ((success++)) || true
    elif [ "$http_code" = "409" ]; then
        echo -e "  ${YELLOW}⊘${NC} ${username} — already exists, skipping"
        ((success++)) || true
    else
        echo -e "  ${RED}✗${NC} ${username} — HTTP ${http_code}: ${body}"
        ((failed++)) || true
    fi
done

echo ""
echo "Done: ${success} OK, ${failed} failed"
echo "Password for all users: ${PASSWORD}"
