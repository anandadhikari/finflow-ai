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

# Both Alertmanager configs must load: the Slack one and the local-sink one. A broken route or a receiver that
# appears in only one of them would otherwise be found at notification time, not in CI.
for config in alertmanager.yml alertmanager-local.yml; do
  docker run --rm --entrypoint sh \
    -v "$ROOT/infrastructure/alertmanager:/etc/alertmanager" prom/alertmanager:v0.28.1 -c \
    "sed -e 's|\${SLACK_WEBHOOK_URL}|https://hooks.slack.com/services/PLACEHOLDER|g' \
         -e 's|\${ALERT_WEBHOOK_URL}|http://alert-sink:8080/webhook|g' \
         /etc/alertmanager/$config > /tmp/check.yml && amtool check-config /tmp/check.yml"
done
echo "alerts: rules, config and rule tests pass"
