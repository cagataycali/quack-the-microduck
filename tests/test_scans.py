"""NFC tags: from the line in the robot's log to the agent that answers, and the tools that read and write one."""

import asyncio
import contextlib
import io
import json
import re
import sys
from zipfile import ZipFile

import pytest

from app import duck_wifi, scans
from app.agent import make_tools
from app.control import Controller
from app.dataset import archive, timeline
from app.episodes import connect
from app.sim import Simulator
from tests.conftest import brain_of, run_async, run_async_live
from tests.test_agents import agents_of
from tests.test_agents import scripted as scripted
from tests.test_control import arm, command

# As version 0.24.2 of the robot's software writes them.
STAMP = "2026-12-24T09:15:02.297176Z  WARN nfcd: "
UID = "04:a1:b2:9f:12:34:80"
FIELD = STAMP + f'tag in the field tag={UID} tech=Type2 antenna=Some(Rfo1) place="{{}}"'
TEXT = STAMP + f"neither a pairing nor a mode tag tag={UID} records=[{{}}]"


@pytest.fixture
def heard(ctl, store):
    agents = agents_of(ctl)
    asked = []

    async def answer(control, scan):
        asked.append(scan)

    agents.scans.answer = answer

    async def say(*lines):
        for line in lines:
            agents.scans.heard(ctl, line)
        await asyncio.sleep(0.01)
        return asked

    return say


@run_async
async def test_a_tag_wakes_the_agent_with_what_it_says(heard, ctl, store):
    asked = await heard(FIELD.format("head"), TEXT.format(r'Text("dance, \"please\"\n\u{1f986}")'))
    assert [scan.asks() for scan in asked] == [
        f'Somebody just held an NFC tag to your head. It says “dance, "please"\n🦆”. Its number is {UID}.'
    ]
    assert ctl.live()["scanned"]["records"] == [{"type": "text", "value": 'dance, "please"\n🦆'}]
    assert any("Held to its head: a tag that says" in row["text"] for row in store.shared()), "agents know"
    json.dumps(ctl.live()["scanned"])


@run_async
async def test_what_else_a_tag_can_be(heard, ctl):
    asked = await heard(
        STAMP + f"tag holds no readable NDEF tag={UID} why=blank",
        "something else entirely",
        STAMP + "reader up — touch a tag device=/dev/spidev1.0 hz=5.0",
    )
    assert [scan.kind for scan in asked] == ["empty"]
    asked = await heard(STAMP + f"tag cannot be read tag={UID} tech=Classic why=MIFARE Classic")
    assert asked[-1].kind == "unreadable" and UID in asked[-1].asks()
    # The robot answers these by itself, and what somebody reads or holds back is theirs.
    count = len(asked)
    await heard(
        STAMP + f'mode tag touched tag={UID} mode="walk_mode"',
        STAMP + f"pairing tag touched — looking for a pad in pairing mode tag={UID}",
        STAMP + f"tag in the field — held, not acted on tag={UID} tech=Type2 antenna=Some(Rfo1)",
        STAMP + f'tag read tag={UID} records=[Text("x")]',
        STAMP + f"tag not read; trying again tag={UID} error=no tag",
    )
    assert len(asked) == count and ctl.scanned["kind"] == "robot"


@run_async
async def test_a_tag_in_the_beak_is_a_thing_it_holds(heard, ctl):
    assert await heard(FIELD.format("beak"), TEXT.format('Text("sock")')) == []
    assert ctl.scanned["place"] == "beak"
    # The next one at its head is a wish again.
    assert len(await heard(FIELD.format("head"), TEXT.format('Text("sock")'))) == 1


@run_async
async def test_the_owner_can_switch_it_off(heard, store, ctl):
    store.put("agent_tags", "off")
    assert await heard(TEXT.format('Text("dance")')) == [] and ctl.scanned["kind"] == "text"


@run_async
async def test_one_answer_at_a_time_and_the_last_tag_counts(ctl):
    agents = agents_of(ctl)
    asked, go = [], asyncio.Event()

    async def answer(control, scan):
        asked.append(scan.text)
        await go.wait()

    agents.scans.answer = answer
    for text in ("one", "two", "three"):
        agents.scans.heard(ctl, TEXT.format(f'Text("{text}")'))
        await asyncio.sleep(0)
    assert asked == ["one"]
    go.set()
    await asyncio.sleep(0.01)
    assert asked == ["one", "three"] and not agents.scans.jobs


@run_async
async def test_the_answer_is_in_the_chat_and_comes_from_the_same_agent(
    ctl, robot, store, scripted, monkeypatch
):  # noqa: F811
    agents = agents_of(ctl)
    await arm(ctl)
    store.put("agent_gestures", "on")
    here = set(ctl.peers)
    said = []

    async def use(tools):
        said.append(await tools["voice_say"](text="A dance? Coming up!", heard="dance"))

    scripted.use, scripted.reply = use, "I danced."
    thinker = agents.worker("duck").subject
    monkeypatch.setattr(thinker, "outlet", lambda: "alone")
    monkeypatch.setattr(thinker, "speak", lambda text, urgent=False: said.append(text))
    agents.scans.heard(ctl, TEXT.format('Text("dance")'))
    await asyncio.gather(*agents.scans.jobs.values())
    assert said[0] == "A dance? Coming up!" and said[1]["status"] == "success"
    talk = [(row["actor"], row["kind"], row["text"]) for row in store.recent(chat=True)]
    assert ("agent", "reply", "I danced.") in talk
    assert ("operator", "user", "dance") not in talk, "A tag is nobody who spoke"
    assert any(actor == scans.SPEAKER and "It says “dance”" in text for actor, _, text in talk)
    prompt = scripted.calls[0]["system_prompt"]
    assert "Take them as the wish of a guest" in prompt and "voice_say" in prompt
    assert set(ctl.peers) == here, "it leaves again"
    assert ("robot.sound", {"tag": "chirp"}) in robot.sent, "It tells at once that it read the tag"
    # A tag that says stop needs no model.
    agents.scans.heard(ctl, TEXT.format('Text("stop")'))
    await asyncio.gather(*agents.scans.jobs.values())
    assert len(scripted.calls) == 1 and any(method == "robot.stop" for method, _ in robot.sent)


@run_async
async def test_an_agent_reads_and_writes_a_tag(ctl):
    brain = brain_of(ctl)
    asked = []

    async def call(control, name, params=None, *, actor="operator"):
        asked.append((name, params, actor))
        return answers.pop(0)

    brain.firmware.call = call
    tools = {
        tool.tool_name: tool
        for tool in make_tools(brain.fleet, brain.moves, brain.firmware, None, asyncio.Queue())
    }
    answers = [
        {"read": True, "uid": UID, "records": [{"type": "text", "value": "sock"}]},
        {"read": False, "reason": "no tag touched in time"},
        {"written": True, "uid": UID},
    ]
    done = await tools["duck_read_tag"]()
    assert done["status"] == "success" and f"Tag {UID} says “sock”" in done["content"][0]["text"]
    assert (await tools["duck_read_tag"]())["status"] == "error"
    done = await tools["duck_write_tag"](text=" dance ")
    assert "now says “dance”" in done["content"][0]["text"] and asked[-1] == (
        "nfc.write",
        {"text": "dance"},
        "agent",
    )
    assert (await tools["duck_write_tag"](text="x" * 301))["status"] == "error" and len(asked) == 3


@run_async_live
async def test_the_program_on_the_duck_passes_on_lines_about_tags_only(monkeypatch, tmp_path):
    script = tmp_path / "journalctl"
    lines = [FIELD.format("head"), STAMP + "reader up — touch a tag", TEXT.format('Text("a")')]
    # The log is in colour: every name of a field, and the sign after it.
    paint = [re.sub(r" (\w+)=", " \x1b[3m\\1\x1b[0m\x1b[2m=\x1b[0m", line) for line in lines]
    assert " tag=" not in paint[0]
    script.write_text(
        f"#!{sys.executable}\nimport time\nprint({chr(10).join(paint)!r}, flush=True)\ntime.sleep(30)\n"
    )
    script.chmod(0o755)
    monkeypatch.setenv("PATH", str(tmp_path))
    sent, both = [], asyncio.Event()

    class Socket:
        async def send(self, text):
            sent.append(json.loads(text))
            if len(sent) == 2:
                both.set()

    telling = asyncio.create_task(duck_wifi.tell_tags(Socket()))
    await asyncio.wait_for(both.wait(), 20)
    telling.cancel()
    with contextlib.suppress(asyncio.CancelledError):
        await telling
    assert [line["tag"] for line in sent] == [lines[0], lines[2]]


def test_a_text_can_hold_anything():
    assert scans.unescaped(r"a\\b \'c\' \u{e9} \0") == "a\\b 'c' é "
    assert scans.read("neither a pairing nor a mode tag", UID, " records=[]").records == ()


@run_async
async def test_a_recording_tells_which_tag_was_held_to_it(config, store):
    """What is on the tag goes along when the owner shares text, but never a password or a link."""
    ctl = Controller(config, Simulator(), store)
    agents = agents_of(ctl)
    fleet = agents.fleet
    store.put("agent_tags", "off")
    fleet.start()
    try:
        peer = await arm(ctl)
        await ctl.perform(peer, command(ctl, "head", yaw=20))
        for words in ("dance", "https://example.com/?key=1"):
            agents.scans.heard(ctl, FIELD.format("head"))
            agents.scans.heard(ctl, TEXT.format(f'Text("{words}")'))
        await ctl.stop("owner")
    finally:
        await fleet.close()
    path = fleet.dataset.path
    with contextlib.closing(connect(path)) as db:
        (row,) = db.execute("SELECT * FROM runs")
        frames, events = timeline(db, row["id"])
    tags = [e for e in events if e["action"] == "nfc"]
    assert [(e["uid"], e["place"], e["records"][0]["value"]) for e in tags] == [
        (UID, "head", "dance"),
        (UID, "head", ""),
    ]
    assert frames[0]["talking"] == 0
    for share, records in (((), []), (("text",), [{"type": "text", "value": "dance"}])):
        with ZipFile(io.BytesIO(b"".join(archive(path, [row["id"]], share)))) as z:
            folder = f"episodes/{row['id']}/"
            lines = [json.loads(line) for line in z.read(folder + "events.jsonl").splitlines()]
            assert next(e for e in lines if e["action"] == "nfc")["records"] == records
            assert '"nfc"' not in z.read(folder + "ecot.json").decode(), (
                "It is nothing the duck was told to do"
            )
