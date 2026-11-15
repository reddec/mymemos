#!/usr/bin/env bash
# Boots a throwaway Memos with a handful of realistic memos, for screenshots and manual testing.
# The emulator reaches it as http://10.0.2.2:$PORT.
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$PWD
ENV=$ROOT/.build-env
VERSION=${MEMOS_DEMO_VERSION:-26.11.0}
PORT=${MEMOS_DEMO_PORT:-15232}
USER=${MEMOS_DEMO_USER:-demo}
PASSWORD=${MEMOS_DEMO_PASSWORD:-demo-password}
DATA="$ENV/demo-data"
API="http://127.0.0.1:$PORT"

mkdir -p "$ENV"
if [ ! -x "$ENV/memos" ]; then
  echo "== fetching memos $VERSION"
  curl -sSL -o "$ENV/memos.tgz" \
    "https://github.com/usememos/memos/releases/download/$VERSION/memos_${VERSION}_linux_amd64.tar.gz"
  tar -xzf "$ENV/memos.tgz" -C "$ENV" memos
  rm -f "$ENV/memos.tgz"
fi

if curl -sf "$API/healthz" >/dev/null 2>&1; then
  echo "== memos already running on $PORT"
else
  rm -rf "$DATA" && mkdir -p "$DATA"
  "$ENV/memos" --data "$DATA" --port "$PORT" --log-level warn >"$ENV/demo-server.log" 2>&1 &
  echo $! > "$ENV/demo-server.pid"
  for _ in $(seq 1 80); do
    curl -sf "$API/healthz" >/dev/null 2>&1 && break
    sleep 0.25
  done
  curl -sf "$API/healthz" >/dev/null || { echo "memos did not start" >&2; exit 1; }
  curl -sf -X POST "$API/api/users" -H 'Content-Type: application/json' \
    -d "{\"username\":\"$USER\",\"password\":\"$PASSWORD\",\"role\":\"ADMIN\"}" >/dev/null
fi

TOKEN=$(curl -s -X POST "$API/api/auth/signin" -H 'Content-Type: application/json' \
  -d "{\"passwordCredentials\":{\"username\":\"$USER\",\"password\":\"$PASSWORD\"}}" \
  | python3 -c 'import json,sys;print(json.load(sys.stdin)["accessToken"])')

python3 - "$API" "$TOKEN" "$ENV" <<'PY'
import base64, json, struct, sys, urllib.request, zlib
from datetime import datetime, timedelta, timezone

api, token, env = sys.argv[1], sys.argv[2], sys.argv[3]


def call(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(api + path, data=data, method=method)
    request.add_header("Authorization", "Bearer " + token)
    if data:
        request.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(request) as response:
        text = response.read().decode()
        return json.loads(text) if text.strip() else None


def png(width, height, pixel):
    raw = b"".join(b"\x00" + b"".join(pixel(x, y) for x in range(width)) for y in range(height))

    def chunk(tag, payload):
        return struct.pack(">I", len(payload)) + tag + payload + struct.pack(">I", zlib.crc32(tag + payload) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")


def upload(name, blob):
    return call("POST", "/api/attachments", {
        "filename": name,
        "type": "image/png",
        "content": base64.b64encode(blob).decode(),
    })


def days_ago(n, hour=9, minute=0):
    moment = datetime.now(timezone.utc) - timedelta(days=n)
    return moment.replace(hour=hour, minute=minute, second=0, microsecond=0).isoformat().replace("+00:00", "Z")


def memo(content, days=0, visibility="PRIVATE", pinned=False, hour=9, attachments=None):
    created = days_ago(days, hour=hour)
    body = {"content": content, "visibility": visibility, "createTime": created}
    if attachments:
        body["attachments"] = [{"name": a["name"]} for a in attachments]
    created_memo = call("POST", "/api/memos", body)
    if pinned:
        call("PATCH", "/api/memos/" + created_memo["name"].split("/")[1] + "?updateMask=pinned", {"pinned": True})
    return created_memo


# Two images that look nothing like test patterns.
def sky(x, y):
    return bytes((60 + x * 120 // 320, 110 + y * 90 // 240, 190 - y * 60 // 240))


def dusk(x, y):
    return bytes((200 - y * 120 // 240, 120 + x * 60 // 320, 90 + y * 40 // 240))


shot_sky = upload("evening-walk.png", png(320, 240, sky))
shot_dusk = upload("balcony.png", png(320, 240, dusk))

memo(
    "## Reading list\n\n"
    "- [x] *The Art of Noticing* — Rob Walker\n"
    "- [ ] *How Buildings Learn* — Stewart Brand\n"
    "- [ ] *The Timeless Way of Building*\n\n"
    "Notes so far: noticing is a practice, not a talent. #reading #books",
    days=1, pinned=True, hour=11,
)

memo(
    "![balcony](%s)\n\nThe light at seven was absurd. #log #home" % (
        "/file/" + shot_dusk["name"] + "/" + shot_dusk["filename"]),
    days=0, hour=10, attachments=[shot_dusk],
)

memo(
    "- [ ] oat milk\n- [ ] lemons\n- [x] coffee beans\n- [ ] bread\n- [ ] olive oil\n\n#errands",
    days=0, hour=8,
)

memo(
    "Note to self: the sync cursor is the newest `update_time` we have seen, and the filter is "
    "`updated_ts >= timestamp(...)`. Deletions are invisible to it — that is what the nightly sweep is for.",
    days=2, hour=9,
)

memo(
    "Watched the bridge repair from the top floor. Whole span lifted out in one piece, put back "
    "before lunch. #log #city\n\n![evening](%s)" % ("/file/" + shot_sky["name"] + "/" + shot_sky["filename"]),
    days=3, hour=7, attachments=[shot_sky],
)

memo(
    "> A note is a message to your future self.\n>\n> Keep it short enough to read.\n\n#writing",
    days=4, hour=11,
)

memo(
    "Podcast idea: interview three people who keep paper notebooks in 2026 and ask what they do "
    "when they lose one. #ideas #podcast",
    days=5, hour=5,
)

memo(
    "Config that finally worked:\n\n```\n[upstream]\n  url = https://memos.example.com\n  token = memos_pat_…\n```\n\n#homelab",
    days=6, hour=9,
)

memo(
    "The bike shop on the corner closes at six now. Ask about the rear rack next week. #errands",
    days=7, hour=8,
)

memo(
    "Three things worth remembering from the talk:\n\n"
    "1. Latency is a design material\n"
    "2. Every cache is a promise\n"
    "3. Write the boring version first\n\n#notes",
    days=9, hour=7,
)

parent = memo("Fridge list is getting long. #errands", days=2, hour=7)
call("POST", "/api/memos/%s/comments" % parent["name"].split("/")[1], {
    "content": "Add dish soap if you are going anyway.",
    "visibility": "PRIVATE",
})

print("seeded memos")
PY

echo "== Memos 26.11.0 on $API"
echo "   emulator address: http://10.0.2.2:$PORT"
echo "   user: $USER  password: $PASSWORD"
