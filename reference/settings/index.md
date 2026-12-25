# Settings

Every environment variable that `app/`, `deploy/` and `scripts/` read, found in the code at each docs build, with the default the code falls back to. **Profile** marks the fields of an instance's private `instances/<id>/.env`. `python3 scripts/duck.py init` writes that file, and Compose hands exactly these fields to the dashboard container. The [deployment guide](https://cagataycali.github.io/quack-the-microduck/deployment/#prepare-the-host) says what each profile field means. The AWS fields are read by the AWS SDK inside Strands, not by our code.

Keep real values out of chat, issues, logs and Git.

| Variable | Default | Profile | Read by |
| --- | --- | --- | --- |
| `AWS_ACCESS_KEY_ID` | — | yes | — |
| `AWS_BEARER_TOKEN_BEDROCK` | — | yes | — |
| `AWS_REGION` | `us-east-1` | yes | app/config.py:121 |
| `AWS_SECRET_ACCESS_KEY` | — | yes | — |
| `AWS_SESSION_TOKEN` | — | yes | — |
| `CF_ACCOUNT_ID` | empty |  | scripts/duck.py:161 |
| `CF_API_TOKEN` | empty |  | scripts/duck.py:159, scripts/duck.py:257 |
| `CF_ZONE_ID` | empty |  | scripts/duck.py:161 |
| `DUCK_ALLOW_MOTION` | off; `1` turns it on | yes | app/config.py:122 |
| `DUCK_BLUETOOTH` | off; `1` turns it on | yes | app/config.py:124 |
| `DUCK_COLOR` | `cream` | yes | app/config.py:114 |
| `DUCK_DATA` | `str(ROOT / '.data')` |  | app/__main__.py:39, app/config.py:113 |
| `DUCK_DETECTOR` | `Path(__file__).parent.parent / 'models' / 'yolox_s.onnx'` |  | app/detector.py:17 |
| `DUCK_FRAME_RECEIVER` | empty | yes | app/config.py:123 |
| `DUCK_HOST` | empty | yes | app/config.py:116 |
| `DUCK_ID` | `duck` | yes | app/config.py:108 |
| `DUCK_MODE` | `sim` | yes | app/config.py:115 |
| `DUCK_NAME` | `Duck` | yes | app/config.py:111 |
| `DUCK_ORIGIN` | `http://127.0.0.1:8098` | yes | app/__main__.py:81, app/__main__.py:85, app/config.py:112, app/health.py:8 |
| `DUCK_OWNER_TOKEN` | empty | yes | app/__main__.py:85, app/config.py:119 |
| `DUCK_PORT` | `8098` | yes | app/__main__.py:70, app/health.py:9 |
| `DUCK_ROBOT_ID` | empty | yes | app/config.py:117 |
| `DUCK_SETUP_CODE` | empty | yes | app/config.py:118 |
| `DUCK_VISION` | `yolox` | yes | app/config.py:125 |
| `STRANDS_MODEL_ID` | empty | yes | app/config.py:120 |
| `TZ` | — | yes | — |
