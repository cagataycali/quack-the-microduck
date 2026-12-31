# Connect an AI app

Let Claude, Codex or another AI app use your ducks: look around, take a walk, learn a move, or find the cat.

**Ask your app, and your duck does it.** The app gets the same tools as the [agent in your dashboard](https://cagataycali.github.io/quack-the-microduck/agents/) and brings its own model, so you need no model provider in the dashboard. The two talk over [MCP](https://modelcontextprotocol.io), an open standard that most AI apps know.

## Three steps

1. **Get a key.** In your dashboard, open **Settings → Connect an AI app**. Name the key after the app, choose [what it may do](https://cagataycali.github.io/quack-the-microduck/mcp/#what-a-key-can-do) and press **Make a key**. For walks and moves it has to be **Look and act**.
2. **Paste the set-up.** The dashboard shows it for each app, with your key in it. Copy it now, because the key is not shown again. [Set up your app](https://cagataycali.github.io/quack-the-microduck/mcp/#set-up-your-app) says where it goes.
3. **Say something.** Start with “How is my duck?”

Then try more:

- “Look left, then turn right 45 degrees and chirp”
- “Find a dance on Hugging Face and teach it to Sky”
- “Where did you last see the cat? Go there”
- “Call this spot the kitchen door”
- “What did the ducks do today?”

## Try it with a simulated duck

[Start a dashboard](https://cagataycali.github.io/quack-the-microduck/quickstart/) on your computer with `make start`, make a key in it and add it to an app on the same computer, for example Claude Code:

```sh
claude mcp add --transport http --scope user quack http://127.0.0.1:8098/mcp --header "Authorization: Bearer quack_your_key"
```

That dashboard answers only the computer it runs on.

## Set up your app

There are two ways in, with the same tools.

| | For | What you give the app |
| --- | --- | --- |
| **By address** | apps that connect to a web address | `https://duck.example.com/mcp` and the header `Authorization: Bearer quack_your_key` |
| **With a small program** | apps that start programs on your computer, such as Claude Desktop | the command `uvx quack-the-microduck`, which needs [uv](https://docs.astral.sh/uv/) |

The program is [quack-the-microduck](https://pypi.org/project/quack-the-microduck/). It passes everything on to your dashboard and has no tools of its own.

In the examples, replace `https://duck.example.com` with the address of your dashboard and `quack_your_key` with your key. The key stays in the app's settings file, so keep that file to yourself.

### Claude Code

By address:

```sh
claude mcp add --transport http --scope user quack https://duck.example.com/mcp --header "Authorization: Bearer quack_your_key"
```

With the program:

```sh
claude mcp add --scope user --env QUACK_URL=https://duck.example.com --env QUACK_API_KEY=quack_your_key --transport stdio quack -- uvx quack-the-microduck
```

`claude mcp list` shows whether it is connected.

### Claude Desktop

Open **Settings → Developer → Edit Config**, add this and restart Claude:

```json
{
  "mcpServers": {
    "quack": {
      "command": "uvx",
      "args": ["quack-the-microduck"],
      "env": {
        "QUACK_URL": "https://duck.example.com",
        "QUACK_API_KEY": "quack_your_key"
      }
    }
  }
}
```

### Claude on the web and on your phone

On Claude's **Connectors** page, choose **Add custom connector** and enter `https://duck.example.com/mcp`. Under **Sign-in method** choose **API key**, paste your key and send it as **Authorization: Bearer**.

Claude then calls your dashboard from Anthropic's computers, so this needs the public address of a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/).

### Codex and the ChatGPT desktop app

They share the file `~/.codex/config.toml`. By address:

```toml
[mcp_servers.quack]
url = "https://duck.example.com/mcp"
http_headers = { Authorization = "Bearer quack_your_key" }
tool_timeout_sec = 600
```

With the program:

```toml
[mcp_servers.quack]
command = "uvx"
args = ["quack-the-microduck"]
env = { QUACK_URL = "https://duck.example.com", QUACK_API_KEY = "quack_your_key" }
startup_timeout_sec = 60
tool_timeout_sec = 600
```

Without `tool_timeout_sec`, a walk ends after 60 seconds.

ChatGPT on the web cannot connect yet, because it takes no key.

### Grok Build, until recently Cursor

Add this to `~/.cursor/mcp.json`:

```json
{
  "mcpServers": {
    "quack": {
      "url": "https://duck.example.com/mcp",
      "headers": { "Authorization": "Bearer quack_your_key" }
    }
  }
}
```

LM Studio reads the same lines, under **Program → Install → Edit mcp.json**. Both also take the program, with the lines for [Claude Desktop](https://cagataycali.github.io/quack-the-microduck/mcp/#claude-desktop).

### VS Code

For Copilot in every folder, add this to `~/.copilot/mcp-config.json`:

```json
{
  "mcpServers": {
    "quack": {
      "type": "http",
      "url": "https://duck.example.com/mcp",
      "headers": { "Authorization": "Bearer quack_your_key" },
      "tools": ["*"]
    }
  }
}
```

### Gemini CLI

```sh
gemini mcp add --scope user --transport http --header "Authorization: Bearer quack_your_key" quack https://duck.example.com/mcp
```

It also takes the program, with the lines for [Claude Desktop](https://cagataycali.github.io/quack-the-microduck/mcp/#claude-desktop) in `~/.gemini/settings.json`.

### Any other app

If it asks for an address, choose “Streamable HTTP” and give it the address and the header from the table above. If it asks for a command, use `uvx quack-the-microduck` with the variables `QUACK_URL` and `QUACK_API_KEY`.

## Before a real duck moves

An app can look at a real duck at any time. For it to move one:

- **Somebody has enabled the controls** in the dashboard or the phone app. An AI app cannot do that itself. If you chose to keep them on, the app can move the duck when nobody is watching.
- **The agents are allowed to.** Under **Settings → What agents may do** one switch covers gestures and sounds, another walking and moves, and both start on.
- **A new move has passed its rehearsal** in the simulator. Only a person can run one that has not.

To let an app see through the camera, allow it for the agents in the same place. That switch starts off.

> [!WARNING]
> Put the duck on the floor and keep **Stop** close. [Stay safe](https://cagataycali.github.io/quack-the-microduck/quickstart/#stay-safe) has the whole list.

**Stop** ends what an app started, wherever you press it. For 20 seconds after that, the duck refuses the app and tells it to ask you first. An app can press Stop too, with every key.

**A walk lasts as long as the app waits.** If you cancel, quit the app or lose the connection, the duck stops walking. Some apps give up after a minute, so raise their limit or ask for a long trip in parts.

## What a key can do

| | It may |
| --- | --- |
| **Look** | See how your ducks are, look through their cameras and at the map, and read what they remember and what was said. It can always press Stop. |
| **Look and act** | Also walk, play, learn moves and change notes, like the agent in the dashboard. |

A key opens only this connection. It cannot sign in, change settings, switch motion on or make other keys. If you lose one, make another: the dashboard keeps no copy.

Give each app a key of its own. The list in **Settings → Connect an AI app** shows when each was last used, and **Remove** cuts the app off at once and ends a walk it began.

**The app sends what it reads to the company that runs its model.** That can be camera pictures, saved notes, and what was said at home. Private talks on Telegram stay out. Connect only apps you trust with that.

**A few tools spend your money**, such as speaking through a duck or having a video watched. They use the model keys saved in your dashboard, and their descriptions tell the app so.

## When something does not work

With the program, ask it first. It says in plain words what is wrong:

```sh
QUACK_URL=https://duck.example.com QUACK_API_KEY=quack_your_key uvx quack-the-microduck check
```

| What you see | What to do |
| --- | --- |
| The app cannot find `uvx` | Install [uv](https://docs.astral.sh/uv/). If it is installed, write its full path into the settings instead. `which uvx` shows it. |
| “No dashboard answers” | Start it, or correct the address. The tools appear once it answers. In some apps you have to connect again. |
| “does not accept this key”, or error 401 | The key is mistyped, or somebody removed it. Make a new one. |
| “turned this program away”, or error 403 | Use exactly the address you open the dashboard at. For one on this computer that is `http://127.0.0.1:8098`. |
| “AI apps cannot connect there”, or error 404 | Check the address. If it is right, [update your dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/). |
| “QUACK_URL starts with http://” | Use the `https://` address. Without it, others on the network could read your key. Only a dashboard on the same computer can do without. |
| “This key may only look” | Make a key that may **Look and act**. |
| “Motion is switched off” | The owner presses **Switch motion on** under **Drive** in the dashboard. |
| No camera tool | Switch on **Use the camera** in **Settings → What agents may do**. It needs a real duck. |
| Walks end after a minute | The app stops waiting. Raise its time limit for tools. |

Still stuck? [Troubleshooting](https://cagataycali.github.io/quack-the-microduck/troubleshooting/) covers the ducks and the dashboard.
