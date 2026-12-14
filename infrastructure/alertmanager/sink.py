"""Local alert receiver for the Compose observability profile.

It prints every webhook body Alertmanager posts, so an alert can be followed from Prometheus through Alertmanager
to a receiver without any outside service. It is a demo sink, not a delivery channel: nothing is stored or retried.
"""

import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer


class Handler(BaseHTTPRequestHandler):
    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        body = self.rfile.read(length).decode("utf-8", "replace")
        try:
            payload = json.loads(body)
            for alert in payload.get("alerts", []):
                labels = alert.get("labels", {})
                print(
                    "ALERT %s status=%s severity=%s application=%s summary=%s"
                    % (
                        labels.get("alertname"),
                        alert.get("status"),
                        labels.get("severity"),
                        labels.get("application", "-"),
                        alert.get("annotations", {}).get("summary", "-"),
                    ),
                    flush=True,
                )
        except ValueError:
            print("ALERT-BODY %s" % body, flush=True)
        self.send_response(200)
        self.end_headers()
        self.wfile.write(b"ok")

    def log_message(self, fmt, *args):
        sys.stderr.write("sink: " + (fmt % args) + "\n")


if __name__ == "__main__":
    print("alert sink listening on 0.0.0.0:8080", flush=True)
    HTTPServer(("0.0.0.0", 8080), Handler).serve_forever()
