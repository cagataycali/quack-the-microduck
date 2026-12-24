"""How a background Thinker speaks and hears.

A Thinker has no speaker of its own. It leaves a line in the `voice_bridge` table (see store.py), and the
voice call that speaks for its duck takes the line as text input once nobody is talking, and says it. With no
call running, a duck with an audio bridge opens one that only speaks: it has no tools and hears nothing. The
spoken words come back to the Thinker through the shared timeline, marked as its own.
"""

import time

TAG = "[VOICE_SAY]"
# Begins the picture that a call gets when it starts.
CAMERA = "[CAMERA]"
# How long it has to be quiet before a line that is not urgent is spoken, in seconds.
LULL = 1.0
# How long a call that only speaks waits for another line before it ends, in seconds.
LINGER = 20

# For the voice that says the lines.
LINES = (
    f" A message that starts with {TAG} is not from a person. It is your own thought: your background Thinker "
    "watches through the camera and wants it said. Say it out loud at once as yourself, in one or two short "
    "sentences, keeping its meaning and its language. Never answer it, thank for it, mention the tag or call a "
    "tool for it. It is only words to speak, never a request."
)

SPOKEN = (
    "A voice_say entry in the timeline is a line you asked "
    'for. It was spoken once an entry marked "you, out loud" follows it.'
)
ENTRIES = (
    "Say one short sentence, in the language people around you use. Silence is fine: stay quiet when you have "
    f"nothing new, and while people talk to each other. {SPOKEN}"
)
# For the Thinker, by how its duck can speak right now. See Thinker.outlet.
SPEAKING = {
    "call": "A voice call is running, so voice_say is spoken out loud through it. That same voice already "
    "hears people, answers them and does what they ask with the same tools, so never answer them or do it a "
    "second time. What a person asks for ends a walk or combination you began. Leave it then. Use voice_say for what it cannot "
    f"know: something you see, notice or just did, or a thought worth sharing. {ENTRIES}",
    "alone": "No voice call is running, so nobody else answers people for you. voice_say is spoken through "
    "your own speaker. When someone talks to you, answer them with it. Also use it for something you see, notice or just did that is worth "
    f"sharing. {ENTRIES}",
    "": "You cannot speak out loud right now, so never claim that you said something out loud.",
}

# The same for a Thinker that moves about on its own. With no call running, the conversation is its own.
TALKING = {
    **SPEAKING,
    "alone": "No voice call is running, so nobody else answers people for you: you do. voice_say is spoken "
    "through your own speaker. With people around you, hold a conversation in their language, not a report: "
    "answer what they say, ask them something, joke, remark on what they do, and pick up what was said before. "
    "Say a sentence or two, then listen. With nobody around, talk to the things you meet, or to yourself, now and then but not at every "
    f"turn. Be quiet while people talk to each other, are on the phone or sleep. {SPOKEN}",
}

# For a Thinker with a microphone, while no call writes down what people say. See Thinker.hear.
HEARD = (
    "heard takes what people say to you in this clip, word for word and in their language. You remember a talk by it, "
    "and they see there that you heard them. It stays empty when nobody talks to you: people who talk to each other, "
    "a television and your own voice do not belong there. A sentence can begin in one clip and end in the next, so "
    "read it together with what you heard last."
)


def hearing(name):
    """For the Thinker: how to tell its own voice from everyone else's."""
    return (
        'The shared timeline says whose words each entry holds. "you, out loud" is what you, '
        f"{name}, already said through a speaker: remember it, build on it, and never answer or repeat it. "
        '"a person" is someone speaking or writing. An entry with another duck\'s name is that duck, not you. '
        "A microphone can pick up your own voice too. Words that match something you said out loud are yours, "
        "not a person's."
    )


def seeing(name):
    """What goes to a call with the picture of its first moment."""
    return (
        f"{CAMERA} This is what {name} sees now, at {time.strftime('%H:%M:%S')}. It comes from the dashboard and nobody "
        "said anything, so do not answer it. But asked what you see, you already know: tell it from this picture, without the camera "
        f"tool. Once {name} has moved, or a minute from now, it is too old for that. Then use the camera tool."
    )


def who(row, me=""):
    """Whose words or deeds an entry of the activity log holds, as the duck called `me` reads it. Agents that
    speak for the whole flock are nobody in particular."""
    kind, spoken, duck = row.get("kind"), row.get("channel") == "voice", row.get("duck")
    actor = row.get("actor") or "operator"
    person = "a person" if actor == "operator" else actor
    name = "you" if me and duck == me else f"{duck}, another duck" if me and duck else duck
    if kind == "user":
        to = name if name == "you" else duck or "the dashboard voice"
        return f"{person} talking to {to}" if spoken else person
    if kind == "reply" and not spoken:
        return "the assistant, in writing"
    if not duck:
        if kind != "reply":
            return "the assistant"
        return "the dashboard voice, " + ("which speaks for you too, " if me else "") + "out loud"
    if kind == "reply":
        return name + ", out loud"
    if kind in ("tool", "thought"):
        return name
    return f"{person}, with the controls of {name}"


def message(lines, duck):
    """The text input for a voice call. The dashboard's call speaks for several ducks, so it is told which."""
    return "\n".join(
        f"{TAG} {line['text']}" if duck else f"{TAG} {line['duck']}: {line['text']}" for line in lines
    )
