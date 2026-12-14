# Operations

Runbooks for the parts of running FinFlow that are not code: alerts, releases, backups and certificates.
Each page states what was actually run and what was not.

| Page | What it covers |
|---|---|
| [alerts.md](alerts.md) | Alert rules, Alertmanager routing, and how to check the path locally |
| [releases.md](releases.md) | Building images, deploying to Kubernetes, rolling back |
| [backup-restore.md](backup-restore.md) | Dumping and restoring one service database |
| [secrets.md](secrets.md) | Secret handling, the RS256 key pair, who holds which key, and rotation |
| [tls.md](tls.md) | The Ingress certificate, local self-signed setup and the public-hostname path |

The ADRs behind these choices are in `docs/decisions/`; the release-operations decision is ADR 0028.
