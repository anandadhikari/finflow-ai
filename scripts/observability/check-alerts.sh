#!/usr/bin/env bash
# Checks the alert rules and runs the rule tests with promtool, in the same Prometheus image the stack uses.
#
#   scripts/observability/check-alerts.sh
#
# The rule tests feed synthetic series into the real rules and assert which alerts fire, so a rule that reads a
# series nobody exports, or a wrong threshold, fails here instead of silently never firing in production.
set -euo pipefail

IMAGE="${IMAGE:-prom/prometheus:v3.1.0}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"

run_promtool() {
  if command -v promtool >/dev/null 2>&1; then
    promtool "$@"
  else
    docker run --rm --entrypoint promtool \
      -v "$ROOT/infrastructure/prometheus:/etc/prometheus" "$IMAGE" "$@"
  fi
}

run_promtool check rules /etc/prometheus/alerts.yml
run_promtool check config /etc/prometheus/prometheus.yml
run_promtool test rules /etc/prometheus/tests/alerts_test.yml
echo "alerts: rules, config and rule tests pass"
