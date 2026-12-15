"""Integration test: WebSocket protocol with real JPEG frames (PRD section 2)."""

from __future__ import annotations

import numpy as np
import pytest
from fastapi.testclient import TestClient

from focusproof import server


@pytest.fixture()
def client():
    server._state["analyzer"] = None
    server._state["session"] = server.start_session()
    with TestClient(server.app) as c:
        yield c


def jpeg_frame() -> bytes:
    import cv2

    img = np.zeros((360, 480, 3), np.uint8)
    ok, buf = cv2.imencode(".jpg", img)
    assert ok
    return buf.tobytes()


def test_meta_and_state(client):
    meta = client.get("/api/meta").json()
    assert meta["ws_url"].endswith("/ws")
    assert client.get("/api/state").json()["state"] == "focused"


def test_stream_frames_and_events(client):
    with client.websocket_connect("/ws") as ws:
        hello = ws.receive_json()
        assert hello["type"] == "hello"
        ws.send_json({"type": "config", "mode": "book", "duration_s": 120, "goals": ["g1", "g2"]})
        for _ in range(3):
            ws.send_bytes(jpeg_frame())
        ws.send_json({"event": "thought", "text": "buy batteries"})
        ws.send_json({"event": "goal_done", "goal": 0})

    st = client.get("/api/state").json()
    assert st["frame_id"] >= 1
    assert st["frame_size"] == [480, 360]
    assert st["mode"] == "book"
    assert any(t["text"] == "buy batteries" for t in st["thoughts"])
    assert st["goals"][0][1] is True

    rep = client.get("/api/report").json()
    assert "focus_percent" in rep
    assert len(rep["timeline"]) >= 1


def test_frame_time_gives_real_delay(client):
    import time

    with client.websocket_connect("/ws") as ws:
        ws.receive_json()
        ws.send_json({"event": "frame_time", "ms": int(time.time() * 1000) - 150})
        ws.send_bytes(jpeg_frame())
    st = client.get("/api/state").json()
    assert st["latency_ms"] >= 100  # ~150 ms capture-to-dashboard delay
