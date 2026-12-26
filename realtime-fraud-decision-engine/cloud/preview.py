"""Run on your computer with a signed-in AWS profile. Only localhost can connect."""
import json
from http.server import BaseHTTPRequestHandler, HTTPServer

import boto3

client = boto3.client("lambda", region_name="us-east-1")


def invoke(data):
    result = client.invoke(FunctionName="satvik-fraud-lab-v1", Payload=json.dumps(data).encode())
    if result.get("FunctionError"):
        raise RuntimeError("Function failed")
    return json.load(result["Payload"])


class Preview(BaseHTTPRequestHandler):
    def respond(self, event, html=False):
        if self.headers.get("Host") not in ("127.0.0.1:8080", "localhost:8080"):
            return self.send_error(403)
        try:
            answer = invoke(event)
            content = (answer["body"] if html else json.dumps(answer["body"])).encode()
        except Exception:
            return self.send_error(502, "Check AWS sign-in and lambda:InvokeFunction permission")
        self.send_response(answer["statusCode"])
        self.send_header("Content-Type", "text/html; charset=utf-8" if html else "application/json")
        self.send_header("Content-Length", str(len(content)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Frame-Options", "DENY")
        self.end_headers()
        self.wfile.write(content)

    def do_GET(self):
        if self.path == "/":
            return self.respond({"op": "dashboard"}, True)
        if self.path == "/recent/lab":
            return self.respond({"op": "recent", "tenant": "lab"})
        self.send_error(404)

    def do_POST(self):
        if self.path != "/decisions" or self.headers.get_content_type() != "application/json":
            return self.send_error(400)
        if self.headers.get("Origin") != "http://" + self.headers["Host"]:
            return self.send_error(403)
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if not 0 < n <= 4096:
                raise ValueError
            event = json.loads(self.rfile.read(n))
            if not isinstance(event, dict) or "op" in event or event.get("tenant") != "lab":
                raise ValueError
        except ValueError:
            return self.send_error(400)
        self.respond(event)


if __name__ == "__main__":
    print("Open http://127.0.0.1:8080")
    HTTPServer(("127.0.0.1", 8080), Preview).serve_forever()
