"""MediaPipe Face Landmarker wrapper: JPEG frame -> Observation + marker data.

Kept deliberately thin so `focus_rules` stays pure and portable. The model is
downloaded once into `laptop/models/` by `scripts/fetch_model.py`.
"""

from __future__ import annotations

import os
from dataclasses import dataclass, field
from pathlib import Path

import numpy as np

from .focus_rules import Observation, eye_aspect_ratio, eye_center, head_angles, mouth_openness

MODEL_URL = (
    "https://storage.googleapis.com/mediapipe-models/face_landmarker/"
    "face_landmarker/float16/1/face_landmarker.task"
)
HAND_MODEL_URL = (
    "https://storage.googleapis.com/mediapipe-models/hand_landmarker/"
    "hand_landmarker/float16/1/hand_landmarker.task"
)
MODEL_PATH = Path(os.environ.get("FOCUSPROOF_MODEL", Path(__file__).resolve().parent.parent / "models" / "face_landmarker.task"))
HAND_MODEL_PATH = MODEL_PATH.with_name("hand_landmarker.task")

# Subset of mesh points sent to the dashboard for drawing.
EYE_IDX = (33, 133, 159, 145, 362, 263, 386, 374)
# Coarse face-silhouette for the dashboard overlay.
FACE_OVAL = (10, 338, 297, 332, 284, 251, 389, 356, 454, 323, 361, 288, 397, 365, 379, 378,
             400, 377, 152, 148, 176, 149, 150, 136, 172, 58, 132, 93, 234, 127, 162, 21, 54, 103)


@dataclass
class HandSignal:
    """Coarse, cheap summary of where the hands are and how they move.

    Only what the LLM judge needs to tell self-directed gestures (chin, page)
    from gestures aimed elsewhere (extended out, waving at someone).
    """

    present: bool = False
    near_face: bool = False  # hand by chin/cheek/forehead: classic thinking
    near_work: bool = False  # hand low/centre, over the desk or page
    extended_away: bool = False  # hand out to the side, away from your body
    movement: float = 0.0  # 0..1, change in wrist position since last frame


@dataclass
class FrameResult:
    obs: Observation
    eye_points: list[list[float]] = field(default_factory=list)
    face_points: list[list[float]] = field(default_factory=list)
    width: int = 0
    height: int = 0
    eye_offset: float = 0.0
    hand: HandSignal = field(default_factory=HandSignal)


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
            num_faces=3,  # enough to notice a second person (talking / interacting)
            # Iris landmarks (468-477) are needed for eye-gaze; without this
            # option those indices do not exist and gaze reads as "looking away".
            output_face_blendshapes=False,
            output_facial_transformation_matrixes=False,
        )
        self._lm = vision.FaceLandmarker.create_from_options(self._opts)
        self._mp = mp
        self.calib_eye: tuple[float, float] | None = None
        self.calib_eye_width = 0.1
        self._last_face_c: tuple[float, float] | None = None

        # Hands are ~2-3x costlier than the face model; run every other frame.
        self._hand_lm = None
        self._hand_frame = 0
        self._last_wrist: tuple[float, float] | None = None
        self._last_hand = HandSignal()
        if HAND_MODEL_PATH.exists():
            try:
                hand_opts = vision.HandLandmarkerOptions(
                    base_options=mp_python.BaseOptions(model_asset_path=str(HAND_MODEL_PATH)),
                    running_mode=vision.RunningMode.IMAGE,
                    num_hands=2,
                )
                self._hand_lm = vision.HandLandmarker.create_from_options(hand_opts)
            except Exception as exc:  # hands are optional; never block the face path
                print(f"[focusproof] hand model unavailable: {exc}", flush=True)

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
            return FrameResult(obs=Observation(face=False, faces=0), width=w, height=h)

        num_faces = len(result.face_landmarks)
        lms = [(p.x, p.y, p.z) for p in result.face_landmarks[0]]
        yaw, pitch, roll = head_angles(lms)
        ear = eye_aspect_ratio(lms)
        mouth_open = mouth_openness(lms)
        ex, ey = eye_center(lms)
        eye_w = abs(lms[263][0] - lms[33][0]) or 1e-6

        if self.calib_eye is None:
            self.calibrate_eye(ex, ey, eye_w)
        offset_norm = (
            np.hypot((ex - self.calib_eye[0]) / eye_w, (ey - self.calib_eye[1]) / eye_w)
            if self.calib_eye
            else 0.0
        )

        obs = Observation(
            face=True, yaw=yaw, pitch=pitch, roll=roll, ear=ear,
            eye_offset=float(offset_norm), faces=num_faces, mouth_open=mouth_open,
        )
        # Head/body motion: how far the face moved between frames. This is what
        # catches dancing, swaying, nodding hard and shaking the head, which
        # otherwise look "calm" to a face-only model.
        fx = [p[0] for p in lms]
        fy = [p[1] for p in lms]
        bbox = (min(fx), min(fy), max(fx), max(fy))
        cx, cy = (bbox[0] + bbox[2]) / 2, (bbox[1] + bbox[3]) / 2
        if self._last_face_c is not None:
            dx = cx - self._last_face_c[0]
            dy = cy - self._last_face_c[1]
            # Scale so a head moving ~1/8 of the frame width reads ~0.5:
            # small shifts while reading stay near 0, real dancing reaches 1.
            obs.head_motion = float(min(1.0, np.hypot(dx, dy) * 4.0))
        self._last_face_c = (cx, cy)
        obs.head_bbox = bbox
        # Hand/gesture signals (every other frame, to keep the frame loop fast).
        hand = self._analyze_hands(image, w, h, lms)
        obs.hand_near_face = hand.near_face
        obs.hand_near_work = hand.near_work
        obs.hand_extended = hand.extended_away
        obs.hand_movement = hand.movement
        return FrameResult(
            obs=obs,
            eye_points=[[lms[i][0], lms[i][1]] for i in EYE_IDX],
            face_points=[[lms[i][0], lms[i][1]] for i in FACE_OVAL],
            width=w,
            height=h,
            eye_offset=float(offset_norm),
            hand=hand,
        )

    def _analyze_hands(self, image, w: int, h: int, face_lms) -> HandSignal:
        """Classify where the hands are relative to the face and the desk."""
        if self._hand_lm is None:
            return self._last_hand
        self._hand_frame += 1
        if self._hand_frame % 2 != 0:
            return self._last_hand  # reuse the previous sample on skipped frames
        try:
            res = self._hand_lm.detect(image)
        except Exception:
            return self._last_hand
        if not res.hand_landmarks:
            self._last_hand = HandSignal()
            self._last_wrist = None
            return self._last_hand

        # Face frame for reference: bbox centre and height in normalised coords.
        fx = [p[0] for p in face_lms]
        fy = [p[1] for p in face_lms]
        face_cx = (min(fx) + max(fx)) / 2
        face_h = max(1e-6, max(fy) - min(fy))
        chin_y = max(fy)

        near_face = near_work = extended = False
        wrist_sum = [0.0, 0.0]
        count = 0
        for hand in res.hand_landmarks:
            # Landmark 0 is the wrist; 9 is the middle-finger MCP (palm centre).
            wx, wy = hand[0].x, hand[0].y
            palm_x, palm_y = hand[9].x, hand[9].y
            wrist_sum[0] += palm_x
            wrist_sum[1] += palm_y
            count += 1
            # Near the face: palm actually up by the chin/cheek. The old window
            # reached 1.2 face-heights below the chin, which is the desk, so a
            # hand resting on a book counted as "hand to chin".
            if abs(palm_x - face_cx) < 0.45 * face_h and -0.25 * face_h < (palm_y - chin_y) < 0.35 * face_h:
                near_face = True
            # Near the work area: clearly below the face, over the desk/page.
            elif palm_y > chin_y + 0.35 * face_h and abs(palm_x - 0.5) < 0.35:
                near_work = True
            # Extended away: far to one side of the face.
            if abs(palm_x - face_cx) > 1.1 * face_h:
                extended = True

        movement = 0.0
        if count:
            cx, cy = wrist_sum[0] / count, wrist_sum[1] / count
            if self._last_wrist is not None:
                # ~1/8 of the frame per frame reads ~0.5: a real wave, not a
                # small hand adjustment while writing.
                movement = float(min(1.0, np.hypot(cx - self._last_wrist[0], cy - self._last_wrist[1]) * 4.0))
            self._last_wrist = (cx, cy)

        self._last_hand = HandSignal(
            present=True, near_face=near_face, near_work=near_work,
            extended_away=extended, movement=movement,
        )
        return self._last_hand

    def close(self) -> None:
        self._lm.close()
        if self._hand_lm is not None:
            self._hand_lm.close()
