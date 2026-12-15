"""Integration test: end/cancel pushes a report back to the phone."""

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

    ok, buf = cv2.imencode(".jpg", np.zeros((360, 480, 3), np.uint8))
    assert ok
    return buf.tobytes()


@pytest.mark.parametrize("event", ["end", "cancel"])
def test_end_sends_report(client, event):
    with client.websocket_connect("/ws") as ws:
        ws.receive_json()  # hello
        ws.send_bytes(jpeg_frame())
        ws.send_json({"event": event})
        # Drain until the report arrives (state pushes interleave).
        for _ in range(20):
            msg = ws.receive_json()
            if msg.get("type") == "report":
                break
        else:
            pytest.fail("no report message")
        assert "focus_percent" in msg
        assert "timeline" in msg
    assert client.get("/api/report").json()["type"] == "report"
