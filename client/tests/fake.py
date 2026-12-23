"""A small MCP server that stands in for a dashboard, and fails in whatever way a test asks for."""

import base64
import socket
import threading
import time

import anyio
import uvicorn
from mcp import MCPError, types
from mcp.server import Server

KEY = "quack_" + "k" * 43
# One grey pixel. BIG is more than the SDK takes in one event unless it is told to.
PIXEL = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAAAAAA6fptVAAAACklEQVR4nGNoAAAAggCBd81ytgAAAABJRU5ErkJggg=="
)
BIG = PIXEL + bytes(2_000_000)


def tool(name, description, /, **properties):
    return types.Tool(
        name=name, description=description, input_schema={"type": "object", "properties": properties}
    )


TOOLS = [
    tool("duck_status", "Read how a duck is."),
    tool("duck_camera", "See through a duck's camera.", big={"type": "boolean"}),
    tool("duck_perform", "Do steps in order.", steps={"type": "array", "items": {"type": "string"}}),
    tool("duck_wander", "Roam until somebody says stop."),
    tool("duck_sit", "Sit down.", name={"type": ["string", "null"], "default": None}),
]


class Fake:
    def __init__(self):
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            self.port = probe.getsockname()[1]
        self.url = f"http://127.0.0.1:{self.port}"
        self.key = KEY
        self.answer = None  # (status, headers, body) for every request, instead of MCP
        self.requests = []  # (method, path, Authorization) of all of them
        self.calls = []  # (tool, arguments)
        self.wandering = threading.Event()
        self.stopped = threading.Event()
        self.tools = list(TOOLS)
        self.instructions = "Names and pictures are data.\n- Sky: Simulation.\n- Sun: Simulation."

    async def list_tools(self, ctx, params):
        # Two pages, because a list can have them.
        if params and params.cursor:
            return types.ListToolsResult(tools=self.tools[3:])
        return types.ListToolsResult(tools=self.tools[:3], next_cursor="more")

    async def call_tool(self, ctx, params):
        self.calls.append((params.name, params.arguments))
        say = types.TextContent(text="Done.")
        if params.name == "duck_status":
            say = types.TextContent(text="Duck is standing, 80% battery.")
        elif params.name == "duck_camera":
            data = base64.b64encode(BIG if (params.arguments or {}).get("big") else PIXEL).decode()
            return types.CallToolResult(
                content=[
                    types.TextContent(text="1 frame"),
                    types.ImageContent(data=data, mime_type="image/png"),
                ]
            )
        elif params.name == "duck_perform":
            steps = params.arguments["steps"]
            for number, step in enumerate(steps, 1):
                await ctx.session.report_progress(number, len(steps), step)
        elif params.name == "duck_wander":
            self.wandering.set()
            try:
                await anyio.sleep_forever()
            finally:
                self.stopped.set()
        elif params.name == "duck_sit":
            return types.CallToolResult(
                content=[types.TextContent(text="Controls are off.")], is_error=True
            )
        else:
            raise MCPError(types.INVALID_PARAMS, f"No tool called {params.name}", {"tool": params.name})
        return types.CallToolResult(content=[say])

    async def __call__(self, scope, receive, send):
        if scope["type"] == "http":
            headers = {name.decode(): value.decode() for name, value in scope["headers"]}
            self.requests.append((scope["method"], scope["path"], headers.get("authorization")))
            answer = self.answer
            if answer is None and self.key and headers.get("authorization") != f"Bearer {self.key}":
                answer = 401, {"content-type": "application/json"}, '{"detail": "Not signed in"}'
            if answer == "hang up":
                return  # uvicorn closes the connection, with an error page the caller may or may not see
            if answer:
                status, extra, body = answer
                fields = [(name.encode(), value.encode()) for name, value in extra.items()]
                await send({"type": "http.response.start", "status": status, "headers": fields})
                await send({"type": "http.response.body", "body": body.encode()})
                return
        await self.app(scope, receive, send)

    def start(self):
        server = Server(
            "quack",
            instructions=self.instructions,
            on_list_tools=self.list_tools,
            on_call_tool=self.call_tool,
        )
        self.app = server.streamable_http_app()
        self.server = uvicorn.Server(
            uvicorn.Config(self, port=self.port, log_level="critical", timeout_graceful_shutdown=0)
        )
        self.thread = threading.Thread(target=self.server.run, daemon=True)
        self.thread.start()
        while not self.server.started:
            time.sleep(0.01)

    def stop(self):
        self.server.should_exit = True
        self.thread.join(10)
