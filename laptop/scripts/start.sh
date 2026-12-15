#!/usr/bin/env bash
# One-command start (PRD section 3).
set -euo pipefail
cd "$(dirname "$0")/.."

if [ ! -d .venv ]; then
  uv venv -q -p 3.12 .venv
  uv sync -q
fi
if [ ! -f models/face_landmarker.task ]; then
  uv run python -m scripts.fetch_model
fi

IP=$(uv run python - <<'EOF'
import socket
s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
try:
    s.connect(("8.8.8.8", 80)); print(s.getsockname()[0])
except OSError:
    print("127.0.0.1")
finally:
    s.close()
EOF
)
PORT="${PORT:-8000}"
echo
echo "  FocusProof laptop server"
echo "  Dashboard : http://localhost:$PORT/"
echo "  Phone QR  : http://localhost:$PORT/qr.png   ($IP:$PORT)"
echo "  WS URL    : ws://$IP:$PORT/ws"
echo
uv run uvicorn focusproof.server:app --host 0.0.0.0 --port "$PORT"
