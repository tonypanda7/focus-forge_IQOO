"""MediaPipe Face Landmarker wrapper: JPEG frame -> Observation + marker data.

Kept deliberately thin so `focus_rules` stays pure and portable. The model is
downloaded once into `laptop/models/` by `scripts/fetch_model.py`.
"""

from __future__ import annotations

import io
import os
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np

from .focus_rules import Observation, eye_aspect_ratio, eye_center, head_angles

MODEL_URL = (
    "https://storage.googleapis.com/mediapipe-models/face_landmarker/"
    "face_landmarker/float16/1/face_landmarker.task"
)
MODEL_PATH = Path(os.environ.get("FOCUSPROOF_MODEL", Path(__file__).resolve().parent.parent / "models" / "face_landmarker.task"))

# Subset of mesh points sent to the dashboard for drawing.
EYE_IDX = (33, 133, 159, 145, 362, 263, 386, 374, 468, 473)
# Coarse face-silhouette for the dashboard overlay.
FACE_OVAL = (10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378,
             400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103)


@dataclass
class FrameResult:
    obs: Observation
    eye_points: list[list[float]] = field(default_factory=list)
    face_points: list[list[float]] = field(default_factory=list)
    width: int = 0
    height: int = 0
    eye_offset: float = 0.0


class FaceAnalyzer:
    def __init__(self, model_path: Path = MODEL_PATH) -> None:
        import mediapipe as mp
        from mediapipe.tasks import python as mp_python
        from mediapipe.tasks.python import vision

        if not model_path.exists():
            raise FileNotFoundError(
                f"Face Landmarker model not found at {model_path}. "
                "Run: uv run python scripts/fetch_model.py"
            )
        base = mp_python.BaseOptions(model_asset_path=str(model_path))
        self._opts = vision.FaceLandmarkerOptions(
            base_options=base,
            # IMAGE mode is stateless and robust to frames arriving over a link
            # in bursts; our debounce windows live in focus_rules, not here.
            running_mode=vision.RunningMode.IMAGE,
            num_faces=1,
            output_face_blendshapes=False,
            output_facial_transformation_matrixes=False,
        )
        self._lm = vision.FaceLandmarker.create_from_options(self._opts)
        self._mp = mp
        self.calib_eye: tuple[float, float] | None = None
        self.calib_eye_width = 0.1

    def calibrate_eye(self, eye_x: float, eye_y: float, width: float) -> None:
        self.calib_eye = (eye_x, eye_y)
        self.calib_eye_width = width

    def analyze(self, jpeg: bytes, ts_ms: int) -> FrameResult:
        arr = np.frombuffer(jpeg, dtype=np.uint8)
        import cv2  # mediapipe pulls in opencv-python

        bgr = cv2.imdecode(arr, cv2.IMREAD_COLOR)
        if bgr is None:
            return FrameResult(obs=Observation(face=False))
        rgb = cv2.cvtColor(bgr, cv2.COLOR_BGR2RGB)
        h, w = rgb.shape[:2]
        image = self._mp.Image(image_format=self._mp.ImageFormat.SRGB, data=np.ascontiguousarray(rgb))
        result = self._lm.detect(image)

        if not result.face_landmarks:
            return FrameResult(obs=Observation(face=False), width=w, height=h)

        lms = [(p.x, p.y, p.z) for p in result.face_landmarks[0]]
        yaw, pitch, roll = head_angles(lms)
        ear = eye_aspect_ratio(lms)
        ex, ey = eye_center(lms)
        eye_w = abs(lms[263][0] - lms[33][0]) or 1e-6

        if self.calib_eye is None:
            self.calibrate_eye(ex, ey, eye_w)
        offset_norm = (
            np.hypot((ex - self.calib_eye[0]) / eye_w, (ey - self.calib_eye[1]) / eye_w)
            if self.calib_eye
            else 0.0
        )

        obs = Observation(face=True, yaw=yaw, pitch=pitch, roll=roll, ear=ear, eye_offset=float(offset_norm))
        return FrameResult(
            obs=obs,
            eye_points=[[lms[i][0], lms[i][1]] for i in EYE_IDX],
            face_points=[[lms[i][0], lms[i][1]] for i in FACE_OVAL],
            width=w,
            height=h,
            eye_offset=float(offset_norm),
        )

    def close(self) -> None:
        self._lm.close()


def decode_size(jpeg: bytes) -> tuple[int, int]:
    import cv2

    bgr = cv2.imdecode(np.frombuffer(jpeg, dtype=np.uint8), cv2.IMREAD_COLOR)
    if bgr is None:
        return 0, 0
    return bgr.shape[1], bgr.shape[0]


def encode_png(bgr_bytes: bytes) -> bytes:
    _ = io  # placeholder to keep imports tidy
    return bgr_bytes
