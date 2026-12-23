"""The suggestion chips above the chat's text field, set by the agents while they work.

They lie in the store per duck, or for the whole flock, so every agent reads and changes the same ones and every open
screen shows them. A tap sends a chip's words to the chat as if the person had typed them. A chip never runs a command
by itself, so every rule about real ducks stays where it is.
"""

import time
import unicodedata

from .sightings import ago

# The screens show one row. A label too long for it is cut where people see it. Words that are longer than anyone
# would read before a tap make no chip, because a person should know what they send.
MOST = 8
LABEL = 60
WORDS = 500

ITEM = {
    "type": "object",
    "properties": {
        "label": {"type": "string", "description": "What the chip says, in two to five words."},
        "say": {
            "type": "string",
            "description": "The full words that a tap sends. Leave it empty when they are the same as the label.",
        },
    },
    "required": ["label"],
}
# For a model that gives its whole answer as JSON, so that chips need no call of their own. See astra.request.
ANSWER = {
    "type": ["array", "null"],
    "description": (
        "The suggestion chips above the chat's text field, or null to leave them as they are, which is right for "
        "most moments. Change them only when the situation has changed. A tap sends a chip's words to the chat as if "
        "the person had typed them. Offer two to five that fit now: what just happened, what you see and where you "
        "are, what you can do and what the person seems to want next, as they would say it, in their language. "
        "Offer nothing that you cannot do. An empty list takes the chips away."
    ),
    "items": {**ITEM, "required": ["label", "say"], "additionalProperties": False},
}


def hidden(char):
    """Whether nobody can see this character. Joiners stay, because emoji and some scripts are made with them."""
    code = ord(char)
    return (
        unicodedata.category(char) in ("Cc", "Cf", "Cs", "Co") and code not in (0x200C, 0x200D)
    ) or 0xE0000 <= code <= 0xE0FFF


def plain(text):
    """One line without what nobody sees: a tap must not send words that the person could not read."""
    return " ".join("".join(c for c in str(text or "") if c.isspace() or not hidden(c)).split())


def read(offered):
    """The chips an agent offers, ready for the screens."""
    chips = {}
    for chip in offered:
        chip = chip if isinstance(chip, dict) else {"label": chip}
        label, say = plain(chip.get("label")), plain(chip.get("say"))
        label, say = label or say, say or label
        if len(label) > LABEL:
            label = label[: LABEL - 1].rstrip() + "…"
        if label and len(say) <= WORDS:
            chips.setdefault(label, {"label": label, "say": say})
    return list(chips.values())[:MOST]


def whose(fleet, name="", peer=None, speaker=""):
    """The ducks that chips are for, by id. "" is the screen that shows the whole flock."""
    named = (name or speaker).strip()
    chosen = (
        fleet.pick(named, peer)
        if named
        else [c for c in fleet.controls if peer and c.cfg.slug in peer.selected]
    )
    chosen = chosen or fleet.controls
    if len(chosen) == 1 or named and len(chosen) < len(fleet.controls):
        return [c.cfg.slug for c in chosen]
    return [""]


def offer(store, ducks, offered, channel, actor="agent", duck=""):
    """Put chips on the screens of these ducks and say what stands there now."""
    chips = read(offered)
    for key in ducks:
        store.put_chips(key, chips)
    said = " · ".join(chip["label"] for chip in chips)
    # A kind of its own keeps this out of the log that agents share. Their prompts hold the chips themselves.
    store.add(actor, "chips", f"Suggests {said}" if said else "Took the suggestions away", channel, duck)
    return f"On the screens now: {said}" if said else "The screens show no chips from you now."


def now(fleet):
    """What stands on the screens, for an agent's prompt."""
    rows = fleet.store.chips()
    whom = {c.cfg.slug: c.cfg.name for c in fleet.controls}
    if len(whom) > 1:
        whom[""] = "the whole flock"
    lines = [
        f"for {whom[key]}, {ago(time.time() - row['ts'])}: "
        + " · ".join(chip["label"] for chip in row["items"])
        for key, row in rows.items()
        if key in whom
    ]
    return (
        "Suggestion chips on the screens now: "
        + ("; ".join(lines) or "none")
        + ". Change them when they no longer fit, not on every turn."
    )


def packet(store):
    """The chips as every screen of the owner gets them. A guest gets none."""
    rows = {key: row["items"] for key, row in store.chips().items()}
    return {"type": "chips", "all": rows.pop("", []), "ducks": rows}
