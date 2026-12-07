#!/usr/bin/env bash
# Test de fumée de bout en bout : interroge le moniteur jusqu'à ce que CHAQUE philosophe ait mangé
# au moins MIN_MEALS fois, sans aucune violation d'exclusion mutuelle.
#   ./deploy/smoke-test.sh http://localhost:8080 5 3
set -euo pipefail

MONITOR_URL="${1:-http://localhost:8080}"
EXPECTED="${2:-5}"
MIN_MEALS="${3:-3}"
DEADLINE=$((SECONDS + ${TIMEOUT_SECONDS:-180}))

while (( SECONDS < DEADLINE )); do
  if state=$(curl -sf "$MONITOR_URL/api/state"); then
    count=$(echo "$state" | jq '.philosopherCount')
    hungriest=$(echo "$state" | jq '[.philosophers[].meals] | min // 0')
    violations=$(echo "$state" | jq '.anomalyCounts.MUTUAL_EXCLUSION // 0')
    echo "philosophes=$count  repas minimum=$hungriest  violations=$violations"
    if (( violations > 0 )); then
      echo "ÉCHEC : violation d'exclusion mutuelle"; exit 1
    fi
    if (( count == EXPECTED && hungriest >= MIN_MEALS )); then
      echo "SUCCÈS : tous les philosophes mangent, aucune violation"; exit 0
    fi
  else
    echo "moniteur pas encore joignable…"
  fi
  sleep 5
done
echo "ÉCHEC : délai dépassé"; exit 1
