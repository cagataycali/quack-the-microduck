"""quack-the-microduck: start the link, or check it."""

import argparse
import logging
import os
import signal
import sys

import anyio
from mcp import MCPError, types

from . import __version__
from .dashboard import DEMO, BadSettings, Dashboard, Trouble
from .relay import Relay

ABOUT = """\
Connects an AI app to the dashboard of your MicroDuck. Your app starts this program by itself.
It is only the connection: you also need a Quack dashboard, on this computer or at home."""
SETTINGS = f"""\
environment:
  QUACK_URL       the address of your dashboard (default: {DEMO}, the demo)
  QUACK_API_KEY   a key from the dashboard: Settings, “Connect an AI app”. The demo needs none.

guide: https://cagataycali.github.io/quack-the-microduck/mcp/"""


async def check(dashboard):
    """A few sentences about the link and the ducks, and whether it works."""
    async with dashboard.connected():
        try:
            about = (await dashboard.greet()).instructions or ""
            page = await dashboard.tools()
            count = len(page.tools)
            while page.next_cursor:
                page = await dashboard.tools(page.next_cursor)
                count += len(page.tools)
            ducks = await dashboard.call(types.CallToolRequestParams(name="duck_status", arguments={}))
        except (Trouble, MCPError) as error:
            return False, str(error)
    said = " ".join(part.text for part in ducks.content if part.type == "text")
    # The dashboard introduces each duck in a line such as “- Sky: Simulation. Battery 86%.”
    names = [line[2:].split(":")[0] for line in about.splitlines() if line.startswith("- ") and ":" in line]
    sees = f" It sees {' and '.join(filter(None, (', '.join(names[:-1]), names[-1])))}." if names else ""
    return True, f"{dashboard.url} answers and offers {count} tools.{sees} {said}"


def main():
    parser = argparse.ArgumentParser(
        prog="quack-the-microduck",
        description=ABOUT,
        epilog=SETTINGS,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    parser.add_argument(
        "command", nargs="?", choices=["check"], help="say whether the link works, then stop"
    )
    parser.add_argument("--url", help="the address of your dashboard, instead of QUACK_URL")
    parser.add_argument("--version", action="version", version=f"%(prog)s {__version__}")
    args = parser.parse_args()
    logging.basicConfig(level=logging.CRITICAL, stream=sys.stderr)
    try:
        dashboard = Dashboard(args.url or os.getenv("QUACK_URL", ""), os.getenv("QUACK_API_KEY", ""))
    except BadSettings as error:
        sys.exit(f"quack-the-microduck: {error}")
    # Some apps stop a program with this signal and leave stdin open, which Python would wait for. Ending at once closes
    # the connection, and that is how the dashboard learns to end a walk.
    signal.signal(signal.SIGINT, signal.SIG_DFL)
    if args.command == "check":
        good, said = anyio.run(check, dashboard)
        print(said)
        sys.exit(not good)
    anyio.run(Relay(dashboard).run)
