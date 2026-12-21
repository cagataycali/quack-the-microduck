import http.client
import json
import os
from urllib.parse import urlsplit


def main():
    host = urlsplit(os.environ["DUCK_ORIGIN"]).netloc
    conn = http.client.HTTPConnection("127.0.0.1", int(os.environ["DUCK_PORT"]), timeout=3)
    try:
        conn.request("GET", "/api/health", headers={"Host": host})
        response = conn.getresponse()
        if response.status != 200 or json.loads(response.read()).get("ok") is not True:
            raise SystemExit(1)
    finally:
        conn.close()


if __name__ == "__main__":
    main()
