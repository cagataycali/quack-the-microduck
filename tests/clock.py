"""A clock for tests that does not care how slow the computer is.

It stands still while code runs and jumps ahead when everything waits, so work takes no time and waiting costs none.
On the real clock, a slow computer lets a pretend duck fall silent or a walk miss its deadline in the middle of a test
that is about something else. What the app does when it is really late has tests of its own: they call `stand_still`.
"""

import asyncio
import math
import selectors
import time

OUTSIDE = "This test talks to a socket or a process, which has its own time. Run it with @run_async_live."


# The clock moves in steps of about a microsecond that a float holds exactly. Otherwise the rounding of the computer's
# uptime decides which of two timers for the same moment comes first, and a test passes on one computer only.
STEPS = 2**20


def exactly(moment):
    """Never earlier than asked: who waits for what is left of a second would wait for nothing, again and again."""
    return math.ceil(moment * STEPS) / STEPS


class Clock:
    def __init__(self):
        self.began = self.now = exactly(time.monotonic())
        self.day = time.time()

    def monotonic(self):
        return self.now

    def time(self):
        return self.day + self.now - self.began

    def install(self, monkeypatch):
        monkeypatch.setattr(time, "monotonic", self.monotonic)
        monkeypatch.setattr(time, "time", self.time)

    def stand_still(self, seconds):
        """The whole app is held up for this long: no timer, no telemetry and no command gets its turn meanwhile."""
        self.now = exactly(self.now + seconds)


class Waits(selectors.DefaultSelector):
    """Where the event loop waits for its next timer, or for news from a socket, a process or a thread."""

    def __init__(self, clock):
        super().__init__()
        self.clock, self.threads, self.refused = clock, 0, False

    def select(self, timeout=None):
        if timeout is None or timeout <= 0:
            return super().select(timeout)
        if self.threads:
            return super().select(None)
        # The loop's own wake-up pipe is always there.
        outside = len(self.get_map()) > 1
        if outside and not self.refused:
            self.refused = True
            raise AssertionError(OUTSIDE)
        # After that, the test still has to put away what it opened, in real time.
        if not (news := super().select(timeout if outside else 0)):
            self.clock.now += timeout
        return news


class Loop(asyncio.SelectorEventLoop):
    def __init__(self, clock):
        self.clock, self.waits = clock, Waits(clock)
        super().__init__(self.waits)

    def time(self):
        return self.clock.now

    def call_at(self, when, callback, *args, context=None):
        return super().call_at(exactly(when), callback, *args, context=context)

    def run_in_executor(self, executor, func, *args):
        """A thread's work takes no time either."""
        job = super().run_in_executor(executor, func, *args)
        self.waits.threads += 1
        job.add_done_callback(self.returned)
        return job

    def returned(self, _):
        self.waits.threads -= 1

    async def shutdown_default_executor(self, timeout=None):
        self.waits.threads += 1
        try:
            await super().shutdown_default_executor(timeout)
        finally:
            self.waits.threads -= 1
