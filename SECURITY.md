# Security

Quack the MicroDuck controls physical robots and holds their setup codes, model provider keys and chat history. Please report security problems privately.

## Report a vulnerability

Use **Report a vulnerability** on this repository's **Security** tab. Do not open a public issue. Include the version or commit, the steps to reproduce, and what an attacker could do.

The maintainers reply there. Once a fix is released, the report can be published, with credit to you if you want.

## In scope

- Signing in, passkeys, guest invitations and the owner token
- Anything that lets a viewer or a guest move a duck, or lets an agent act without a person enabling the controls
- Leaks of setup codes, pairing keys, provider keys, camera frames, audio or chat history
- The duck audio bridge (`app/duck_audio.py`) and the Cloudflare deployment scripts

The robot's own firmware belongs to [Pollen Robotics](https://github.com/pollen-robotics/microduck). Report problems in it to them.

## Running your own dashboard safely

- Never expose the local preview (`make demo`) through a tunnel. It has no login.
- Keep `make token` output and `instances/` private. Enrol a passkey and use it instead of the token.
- Add only people and model providers you trust. Every agent channel shares the same memory and recent activity.
