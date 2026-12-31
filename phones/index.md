# Pair a phone

Scan a code, and your phone gets a key of its own that you can take back at any time.

It works with the [iPhone app](https://cagataycali.github.io/quack-the-microduck/ios-app/), the [Android app](https://cagataycali.github.io/quack-the-microduck/android-app/) or an app of your own, and with a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/). Your owner token never leaves the host.

## Pair

1. On the dashboard, open **Settings → Phones**, type a name for the phone and choose **Pair a phone**.
2. Scan the QR code with the app within five minutes. The code works once. **Copy link** gives the same link as text. If the app says no, see the help for [iPhone](https://cagataycali.github.io/quack-the-microduck/ios-support/#pairing) or [Android](https://cagataycali.github.io/quack-the-microduck/android-support/#pairing).
3. The phone appears in the list, with when it was last used. **Remove** asks first, then stops its key at once and closes its open connections.

A paired phone can do everything you can, except pair or remove phones and add or remove passkeys. The log records each pairing and removal. A dashboard started with `make start` has no **Phones**, because it only answers the computer it runs on. The apps have a demo flock of their own for that.

## For app developers

The QR code holds a link with the dashboard's public address and a one-time code:

```text
quack://pair?url=https%3A%2F%2Fduck.example.com&code=<code>
```

Trade the code for a key at that address:

```http
POST /api/phones/claim
Content-Type: application/json

{"code": "<code>"}
```

The answer names the key and the dashboard:

```json
{"token": "<key>", "id": "<id>", "name": "Kitchen phone", "dashboard": "Duck", "url": "https://duck.example.com"}
```

- Keep the key in the platform's secure storage, such as the iOS Keychain or the Android Keystore. Send it with every request as `Authorization: Bearer <key>`, including the WebSocket upgrade on `/ws`. Never put it in a URL.
- Requests with a key need no Origin header. Browsers send one, apps usually do not.
- The server keeps only a SHA-256 hash of the key. A phone that loses its key has to be paired again.
- A wrong, used or expired code gets 404. Claims share the sign-in limit of 60 attempts a minute, after which they get 429.
- After **Remove**, every request with the key gets 401 and open sockets close with code 4401. `GET /api/auth/status` tells an app whether its key still works.
- Routes under `/api/phones`, `/api/auth/credentials` and passkey enrollment answer 403 to a phone.

[How it works](https://cagataycali.github.io/quack-the-microduck/architecture/#api-reference) explains the main routes. The docs site's HTTP API page lists every one, with who may call it.
