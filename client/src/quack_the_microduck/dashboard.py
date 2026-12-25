"""The one connection this program makes: to the dashboard at QUACK_URL, with the key from QUACK_API_KEY."""

import json
import re
import socket
import ssl
from contextlib import asynccontextmanager
from ipaddress import ip_address
from urllib.parse import urlsplit

import httpx2
from mcp import Client, MCPError, types
from mcp.client.streamable_http import streamable_http_client
from mcp.shared.exceptions import ConnectionClosedError, RequestTimeoutError
from pydantic import TypeAdapter, ValidationError

from . import __version__

HERE = "http://127.0.0.1:8098"
# This version of MCP has no sessions, so a dashboard that restarts simply answers the next request.
PROTOCOL = "2026-07-28"
WHERE = "in the dashboard under Settings, “Connect an AI app”"
# What Cloudflare and other proxies say when the computer behind them does not answer.
GATEWAY = {502, 503, 504, *range(520, 531)}
LOOK = " Your duck may still be doing this, so look before you ask again, or press Stop."
# A camera picture arrives as one event, and the SDK stops at 1 MiB unless told otherwise.
LARGEST = 32 * 1024 * 1024
CALLED = TypeAdapter(types.CallToolResult | types.InputRequiredResult)


class Trouble(httpx2.RequestError):
    """Something went wrong that a person can put right, in words for that person.

    It is an HTTP error as well, so the SDK carries one that is raised inside a request back to its caller.
    `down` says that waiting may help.
    """

    def __init__(self, message, *, down=False):
        super().__init__(message)
        self.down = down


class BadSettings(ValueError):
    """QUACK_URL or QUACK_API_KEY cannot work, whatever the dashboard does."""


def address(url):
    """The dashboard's own address, from what somebody put in QUACK_URL."""
    try:
        parts = urlsplit(url.strip())
        host, port = parts.hostname, parts.port
    except ValueError:
        host = None
    if not host or parts.scheme not in ("http", "https"):
        raise BadSettings("QUACK_URL needs a whole address, such as https://duck.example.com.")
    if parts.username is not None:
        raise BadSettings("QUACK_URL must hold only the address, without a name or password in it.")
    if host == "localhost":
        host = "127.0.0.1"  # A dashboard on this computer answers only to this name, and nobody can point it elsewhere.
    if parts.scheme == "http" and not loopback(host):
        raise BadSettings(
            "QUACK_URL starts with http://, so others on the network could read your key and move your duck. "
            "Use the https:// address of your dashboard. Only a dashboard on this computer can do without."
        )
    host = f"[{host}]" if ":" in host else host
    path = parts.path.rstrip("/").removesuffix("/mcp")
    return f"{parts.scheme}://{host}{f':{port}' if port else ''}{path}"


def loopback(host):
    try:
        return ip_address(host).is_loopback
    except ValueError:
        return False


def credential(key):
    key = key.strip()
    if key and not re.fullmatch(r"quack_[A-Za-z0-9_-]+", key):
        raise BadSettings(
            f"QUACK_API_KEY is not a key from a dashboard. Those start with quack_. Make one {WHERE}."
        )
    return key


class Dashboard:
    def __init__(self, url="", key=""):
        self.url = address(url or HERE)
        self._key = credential(key)

    @asynccontextmanager
    async def connected(self):
        """Hold the network connections open, so that one request after another is quick."""
        self.http = httpx2.AsyncClient(
            headers={"User-Agent": f"quack-the-microduck/{__version__}"}
            | ({"Authorization": f"Bearer {self._key}"} if self._key else {}),
            # A call lasts as long as the duck walks. The dashboard sends a sign of life every 15 seconds meanwhile, so
            # five minutes of silence mean that the connection is gone.
            timeout=httpx2.Timeout(15, read=300),
            event_hooks={"response": [self._inspect]},
            # A proxy from the environment would get to read what goes to this computer in the clear.
            trust_env=self.url.startswith("https://"),
        )
        async with self.http:
            yield self

    async def greet(self):
        """What the dashboard says about itself."""
        said = await self._ask(lambda session: session.send_discover(PROTOCOL))
        return types.DiscoverResult.model_validate(said)

    async def tools(self, cursor=None):
        """One page of the tools, as the dashboard describes them."""
        request = types.ListToolsRequest(params=types.PaginatedRequestParams(cursor=cursor))
        return await self._ask(lambda session: session.send_request(request, types.ListToolsResult))

    async def call(self, params, progress=None):
        """Call a tool, once. A step that got lost is never sent again by itself: the duck may have done it."""
        params = params.model_copy(update={"meta": None})
        request = types.CallToolRequest(params=params)
        return await self._ask(
            lambda session: session.send_request(request, CALLED, progress_callback=progress), acting=True
        )

    async def _ask(self, question, *, acting=False):
        # Every request has a client of its own, so ending it (the person pressed cancel) ends just that request.
        transport = streamable_http_client(
            f"{self.url}/mcp",
            http_client=self.http,
            max_sse_event_size=LARGEST,
            keep_open_on_network_error=True,
        )
        async with Client(transport, mode=PROTOCOL, client_info=IDENTITY) as client:
            try:
                return await question(client.session)
            except MCPError as error:
                failure = self._explain(error, acting) or error
            except ValidationError:
                failure = Trouble(
                    f"{self.url} said something this program does not understand. "
                    "Update your dashboard and this program (uvx quack-the-microduck@latest)."
                )
        raise failure

    def _explain(self, error, acting):
        """The reason a request failed on its way, or None when the dashboard itself said no."""
        cause = error.__cause__
        if isinstance(cause, Trouble):
            return cause
        if isinstance(cause, (httpx2.ConnectError, httpx2.ConnectTimeout, httpx2.ProxyError)):
            return self._unreachable(cause)
        if isinstance(error, (ConnectionClosedError, RequestTimeoutError)):
            look = LOOK if acting else ""
            return Trouble(f"The connection to {self.url} broke before the answer came.{look}", down=True)
        if error.code == types.UNSUPPORTED_PROTOCOL_VERSION:
            return Trouble(
                "Your dashboard speaks a newer version of MCP than this program. "
                "Update it: uvx quack-the-microduck@latest."
            )
        return None

    def _unreachable(self, error):
        reasons = list(causes(error))
        if any(isinstance(reason, ssl.SSLError) for reason in reasons):
            return Trouble(
                f"{self.url} has no valid https, so your key was not sent. Check the address in QUACK_URL."
            )
        if loopback(urlsplit(self.url).hostname):
            hint = "Start one with “make start”" if self.url == HERE else "Start it"
            return Trouble(
                f"No dashboard answers at {self.url}. {hint}, or put the address of yours in QUACK_URL.",
                down=True,
            )
        if any(isinstance(reason, socket.gaierror) for reason in reasons):
            return Trouble(
                f"This computer cannot find {self.url}. Check your internet connection and the address in QUACK_URL.",
                down=True,
            )
        return Trouble(
            f"{self.url} does not answer. Check your internet connection, and that the dashboard is running.",
            down=True,
        )

    async def _inspect(self, response):
        """Say what an answer means before the SDK turns it into “Server returned an error response”."""
        status = response.status_code
        if response.has_redirect_location:
            target = response.url.join(response.headers["location"])
            raise Trouble(
                f"{self.url} leads on to {target.host}. Your key was not sent there. "
                "Put the address where your dashboard itself answers in QUACK_URL."
            )
        kind = response.headers.get("content-type", "").partition(";")[0].strip().lower()
        if status == 202 or status < 300 and kind in ("application/json", "text/event-stream"):
            return
        if status == 401:
            if not self._key:
                raise Trouble(f"{self.url} needs a key. Make one {WHERE}, and put it in QUACK_API_KEY.")
            raise Trouble(
                f"{self.url} does not accept this key. It is mistyped, or somebody removed it. Make a new one {WHERE}."
            )
        look = LOOK if response.request.headers.get("mcp-method") == "tools/call" else ""
        if status in GATEWAY:
            raise Trouble(
                f"{self.url} is there, but the dashboard behind it does not answer. Check that it is running.{look}",
                down=True,
            )
        if status == 413:
            raise Trouble(f"This was too long for {self.url}. Send less at once.")
        if status == 429:
            raise Trouble(f"{self.url} got too many requests. Wait a minute, then try again.")
        if status == 403:
            raise Trouble(
                f"{self.url} turned this program away. Put exactly the address you open your dashboard at in QUACK_URL."
            )
        if status >= 400 and spoken(await response.aread()):
            return  # The dashboard's own answer, which the SDK passes on.
        if status in (404, 405) or status < 400:
            raise Trouble(
                f"{self.url} answers, but AI apps cannot connect there. "
                "Check the address in QUACK_URL. If it is right, update your dashboard."
            )
        raise Trouble(f"{self.url} had a problem of its own (error {status}). Its log says more.{look}")


IDENTITY = types.Implementation(name="quack-the-microduck", version=__version__)


def spoken(body):
    """Whether an answer is a message of MCP, and not just an error page."""
    try:
        return "jsonrpc" in json.loads(body)
    except (ValueError, TypeError):
        return False


def causes(error):
    while error is not None:
        yield error
        error = error.__cause__ or error.__context__
