#!/usr/bin/env bash
set -euo pipefail

# TEMPORARY (VisualVM lab): fires a series of GET /api/v1/accounts/{id}/transfers requests with random pages and
# sorts, so the CPU load can be watched in VisualVM. Needs the app running with data-large-history.sql loaded.

usage() {
  cat <<'EOF'
Usage: development/load/transfers-load.sh [options]

Options:
  -n <count>        Number of requests (default: 500)
  -c <parallel>     Requests in flight at once (default: 8)
  -a <account>      Account id; a JWT for it is generated (default: 1)
  -s <size>         Page size, 1-100 (default: 100)
  -p <maxPage>      Pages are drawn from 0..maxPage (default: 9999)
  -o <sort>         Only this sort, e.g. amount,asc (default: a mix of sorts)
  -u <baseUrl>      Default: http://localhost:8080
  -h                Show this help

Examples:
  development/load/transfers-load.sh                       # 500 requests, 8 in parallel
  development/load/transfers-load.sh -n 2000 -c 16         # heavier load
  development/load/transfers-load.sh -o amount,asc -p 0    # one query shape, for comparing sorts
EOF
}

count=500
parallel=8
account=1
size=100
max_page=9999
only_sort=''
base_url=http://localhost:8080

while getopts 'n:c:a:s:p:o:u:h' opt; do
  case "$opt" in
    n) count=$OPTARG ;;
    c) parallel=$OPTARG ;;
    a) account=$OPTARG ;;
    s) size=$OPTARG ;;
    p) max_page=$OPTARG ;;
    o) only_sort=$OPTARG ;;
    u) base_url=$OPTARG ;;
    h) usage; exit 0 ;;
    *) usage >&2; exit 2 ;;
  esac
done

script_dir=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
token=$("$script_dir/../jwt/generate-jwt.sh" -a "$account" -t 3600 | tail -n 1)

if [ -n "$only_sort" ]; then
  sorts=("$only_sort")
else
  sorts=('timestamp,desc' 'timestamp,asc' 'amount,asc' 'amount,desc' 'id,desc' 'counterpartyAccountNumber,asc')
fi

work_dir=$(mktemp -d)
trap 'rm -rf "$work_dir"' EXIT

# One URL per line; xargs then runs them with $parallel curls at a time.
for ((i = 1; i <= count; i++)); do
  page=$(( (RANDOM * 32768 + RANDOM) % (max_page + 1) ))
  sort=${sorts[RANDOM % ${#sorts[@]}]}
  echo "$base_url/api/v1/accounts/$account/transfers?page=$page&size=$size&sort=$sort"
done > "$work_dir/urls"

echo "Sending $count requests ($parallel in parallel) to $base_url for account $account..."
start=$(date +%s)

xargs -P "$parallel" -I '{}' curl -s -o /dev/null \
  -H "Authorization: Bearer $token" \
  -H 'X-Correlation-Id: load-test' \
  -w '%{http_code} %{time_total} %{url_effective}\n' \
  '{}' < "$work_dir/urls" > "$work_dir/results" || true

elapsed=$(( $(date +%s) - start ))

# Summary: status codes, then response times (seconds) and the slowest request.
awk -v elapsed="$elapsed" '
  { codes[$1]++; t = $2 + 0; sum += t; n++; if (t > max) { max = t; slowest = $3 } times[n] = t }
  END {
    if (n == 0) { print "No responses. Is the app running?"; exit 1 }
    asort(times)
    printf "Done in %ds (%.1f req/s)\n", elapsed, (elapsed > 0 ? n / elapsed : n)
    for (c in codes) printf "  HTTP %s: %d\n", c, codes[c]
    printf "  avg %.3fs  p50 %.3fs  p95 %.3fs  max %.3fs\n", sum / n, times[int(n * 0.5) + (n * 0.5 > int(n * 0.5))], times[int(n * 0.95) + (n * 0.95 > int(n * 0.95))], max
    printf "  slowest: %s\n", slowest
    if ("000" in codes) print "HTTP 000 = no connection: start the app (Banking (Memory Lab)) first."
  }' "$work_dir/results"
