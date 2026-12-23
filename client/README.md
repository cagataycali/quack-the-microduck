<div align="center">

<img src="https://raw.githubusercontent.com/cagataycali/quack-the-microduck/main/docs/media/story/flock.webp" width="640" alt="Three MicroDucks side by side: sky blue, cream and lavender">

# Connect your AI app to your MicroDuck

</div>

Ask Claude, Codex or another AI app to walk your duck, look through its camera or teach it a move. This small program connects the app to your [Quack](https://github.com/cagataycali/quack-the-microduck) dashboard over [MCP](https://modelcontextprotocol.io).

> **This is the connection, not the dashboard.** You need a Quack dashboard too. You can start one with a simulated duck in three commands, no robot needed:
>
> ```sh
> git clone https://github.com/cagataycali/quack-the-microduck.git
> cd quack-the-microduck
> make demo
> ```
>
> For real ducks, [give your duck a home](https://cagataycali.github.io/quack-the-microduck/deployment/).

## Set it up

1. **Get a key.** In your dashboard, open **Settings → Connect an AI app** and choose whether it may only look, or look and act. The demo needs no key.
2. **Tell your app.** It starts the program with [uv](https://docs.astral.sh/uv/), so there is nothing to install first. In most apps, such as Claude Desktop, this goes into a settings file:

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

   In Claude Code it is one command:

   ```sh
   claude mcp add --scope user --env QUACK_URL=https://duck.example.com --env QUACK_API_KEY=quack_your_key --transport stdio quack -- uvx quack-the-microduck
   ```

3. **Say something.** “How is my duck?” or “Look left, then chirp.”

[The guide](https://cagataycali.github.io/quack-the-microduck/mcp/) has the set-up for each app, and what a real duck needs before it moves. An app that connects to a web address by itself does not need this program: give it `https://duck.example.com/mcp` and the key.

## Does it work?

```sh
QUACK_URL=https://duck.example.com QUACK_API_KEY=quack_your_key uvx quack-the-microduck check
```

It says whether the dashboard answers, whether your key works and how your ducks are, or what to do about it.

## Settings

| Variable | What it is |
| --- | --- |
| `QUACK_URL` | The address of your dashboard. Without it, the demo on this computer: `http://127.0.0.1:8098`. |
| `QUACK_API_KEY` | A key from the dashboard. The demo needs none. |

`--url` does the same as `QUACK_URL`. There is no option for the key, because other programs on your computer can read a command line.

## Good to know

- **Its tools come from your dashboard**, so they are always the ones your dashboard has.
- **It moves nothing by itself.** Your dashboard decides what a key may do, and a real duck moves only while somebody has enabled its controls. **Stop** always works.
- **Your key goes only to your dashboard**, over https. Plain http works only for a dashboard on this computer, and redirects are not followed.
- **What the app reads goes to the company that runs its model**, such as camera pictures and saved notes.
- **It waits.** If the dashboard is not running yet, the program tells the app, and the tools appear when it answers.

Quack is [free and open source](https://github.com/cagataycali/quack-the-microduck/blob/main/LICENSE) (MIT). It is an independent project, not made, endorsed or supported by Pollen Robotics, who make the MicroDuck. Something wrong? [Open an issue](https://github.com/cagataycali/quack-the-microduck/issues).
