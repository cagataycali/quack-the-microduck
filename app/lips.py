"""The beak moves with what a duck says: the louder a moment of its voice, the wider it is open.

Both ways a duck speaks go through here, its own speaker and a call in the browser. The sound comes much faster than it is
spoken, so each moment of it is kept with the time at which it will be heard. The speaker's buffer and the beak's motor
are late by about the same, a tenth of a second, and need no correction."""

import asyncio
import time
from collections import deque

import numpy as np

from .beak import PACE

# Quieter than this is a pause, as the root mean square of 16-bit samples.
SILENT = 200
# How loud a voice is on average follows it within about this many moments.
GETS_USED = 12
# Compared to that average: from here on the beak opens, and here it is as wide as speaking takes it. Syllables are
# only a tenth of a second apart, so the beak has to begin to shut before the voice is gone.
OPENS, WIDEST, SPEAKING = 0.45, 1.6, 0.8


class Lips:
    def __init__(self, ducks):
        # Says whose beak moves, asked for each reply.
        self.ducks, self.speaking = ducks, []
        self.path, self.rest, self.mean, self.last = deque(), b"", 0.0, 0.0
        self.sound = asyncio.Event()

    def begin(self):
        """A new reply. After a Stop, the beak moves again from here on."""
        self.rest = b""
        self.speaking = [(control, control.epoch) for control in self.ducks()]
        for control, _ in self.speaking:
            control.request_link()

    def hear(self, audio, rate, at):
        """A piece of the voice that will be heard from `at` on."""
        if not self.speaking:
            self.begin()
        size = 2 * round(rate * PACE)
        at -= len(self.rest) / (2 * rate)
        audio = self.rest + audio
        whole = len(audio) // size * size
        self.rest = audio[whole:]
        if not whole:
            return
        moments = np.frombuffer(audio[:whole], "<i2").astype(np.float32).reshape(-1, size // 2)
        for i, loud in enumerate(np.sqrt((moments**2).mean(axis=1))):
            wide = 0.0
            if loud > SILENT:
                self.mean = self.mean + (loud - self.mean) / GETS_USED if self.mean else loud
                wide = (loud / self.mean - OPENS) / (WIDEST - OPENS)
            wide = SPEAKING * min(1, max(0, float(wide)))
            # Halfway from the moment before, or it would twitch. In steps, because a tiny change is not worth a message.
            self.path.append((at + i * PACE, round((wide + self.last) * 10) / 20))
            self.last = wide
        self.sound.set()

    def hush(self):
        """Somebody interrupted it."""
        self.path.clear()
        self.rest, self.last = b"", 0.0

    def move(self, wide):
        for control, epoch in self.speaking:
            control.talk(wide if control.epoch == epoch else 0)

    async def run(self):
        try:
            while True:
                if not self.path:
                    self.move(0)
                    self.sound.clear()
                    await self.sound.wait()
                now, wide = time.monotonic(), None
                while self.path and self.path[0][0] <= now:
                    wide = self.path.popleft()[1]
                if wide is not None:
                    self.move(wide)
                await asyncio.sleep(PACE)
        finally:
            self.move(0)
