#!/usr/bin/env bash
set -euo pipefail

# run-ab.sh - simple wrapper to run Apache Bench (ab) against the UI service
# Usage: run-ab.sh [-h host] [-p port] [-s scheme] [-u path] [-t token] [-n requests] [-c concurrency] [-o out]
# Example:
#   ./scripts/run-ab.sh -h localhost -p 30080 -u /api/v1/jobs -t "MYTOKEN" -n 1000 -c 50 -o out.txt


HOST="192.168.49.2"
PORT="30080"
SCHEME="http"
PATH_URI="/api/v1/jobs"
TOKEN=""
REQUESTS=10000
CONCURRENCY=500
OUT="ab-$(date +%s).log"

usage() {
  cat <<EOF
Usage: $0 [-h host] [-p port] [-s scheme] [-u path] [-t token] [-n requests] [-c concurrency] [-o out]
  -h host        Host (default: ${HOST})
  -p port        Port (default: ${PORT})
  -s scheme      http or https (default: ${SCHEME})
  -u path        Request path (default: ${PATH_URI})
  -t token       Authorization bearer token (optional)
  -n requests    Total requests (default: ${REQUESTS})
  -c concurrency Concurrency level (default: ${CONCURRENCY})
  -o out         Output file (default: ${OUT})

Example:
  $0 -h localhost -p 30080 -u /api/v1/jobs -t "MYTOKEN" -n 1000 -c 50
EOF
  exit 1
}

while getopts ":h:p:s:u:t:n:c:o:" opt; do
  case ${opt} in
    h) HOST="$OPTARG" ;;
    p) PORT="$OPTARG" ;;
    s) SCHEME="$OPTARG" ;;
    u) PATH_URI="$OPTARG" ;;
    t) TOKEN="$OPTARG" ;;
    n) REQUESTS="$OPTARG" ;;
    c) CONCURRENCY="$OPTARG" ;;
    o) OUT="$OPTARG" ;;
    *) usage ;;
  esac
done

# Basic checks
if ! command -v ab >/dev/null 2>&1; then
  echo "Error: 'ab' (Apache Bench) not found in PATH. Install apache2-utils or httpd-tools." >&2
  exit 2
fi

# Normalize path
if [[ "${PATH_URI}" != /* ]]; then
  PATH_URI="/${PATH_URI}"
fi

URL="${SCHEME}://${HOST}:${PORT}${PATH_URI}"

echo "Running Apache Bench against: ${URL}" >&2
echo "Requests: ${REQUESTS}, Concurrency: ${CONCURRENCY}, Output: ${OUT}" >&2

HEADER_ARGS=()
if [[ -n "${TOKEN}" ]]; then
  HEADER_ARGS+=( -H "Authorization: Bearer ${TOKEN}" )
fi

# Run ab and capture stdout/stderr to file while also streaming summary to console
set +e
ab -n "${REQUESTS}" -c "${CONCURRENCY}" "${HEADER_ARGS[@]}" "${URL}" >"${OUT}" 2>&1
RC=$?
set -e

if [[ ${RC} -ne 0 ]]; then
  echo "Apache Bench exited with code ${RC}. See ${OUT} for details." >&2
  exit ${RC}
fi

# Print a short summary (first 40 lines) to stdout
echo "--- ab output (head) ---"
head -n 40 "${OUT}"
echo "--- full output saved to ${OUT} ---"

exit 0
