# How focus detection works

## The problem with pure threshold rules

The original PRD tracked focus with thresholds ("no face 5 s", "looking away
5 s", ...). That treats **normal studying as distraction**: when you read a
book you look down, when you think you look away, and you glance around
constantly. Those are all *focused* behaviour.

So the rules now produce **signals**, and a small local LLM decides whether
those signals mean *studying*, *thinking*, or *distracted*.

## Pipeline

```
phone frames ──► MediaPipe (face, head, eyes, mouth, face count)
                     │
                     ▼
             per-frame signals (cheap, ~5 fps)
                     │
        every 10 s    ▼
             ┌───────────────────────┐
             │ Local LLM (Ollama)    │  verdict: studying | thinking | distracted
             │ llama3.2:3b / gemma2  │  + confidence + short reason
             └───────────────────────┘
                     │
                     ▼
             IntentCombiner (hysteresis)
                     │
                     ▼
              orb state (focused / drifting / distracted / break)
```

Run it with:

```bash
cd laptop && ./scripts/start.sh        # LLM on by default
FOCUSPROOF_LLM=0 ./scripts/start.sh    # rules-only fallback (no LLM)
```

| Env var | Default | Meaning |
| --- | --- | --- |
| `FOCUSPROOF_LLM` | `1` | `0` disables the LLM |
| `FOCUSPROOF_LLM_MODEL` | `llama3.2:3b` | any Ollama model |
| `FOCUSPROOF_LLM_INTERVAL` | `6` | seconds between judgements (~8 s cycle on CPU) |

## What counts as what

| Behaviour | Rule hint | Verdict | Orb |
| --- | --- | --- | --- |
| TALKING TO MYSELF while solving | thinking | thinking | 🔵 blue |
| Talking WITH someone (second face) | distracted | distracted | 🔴 red |
| Gesturing out toward a person | distracted | distracted | 🔴 red |
| Hand to chin, eyes up | thinking | thinking | 🔵 blue |
| Reading a book / screen, looking down | studying | studying | 🔵 blue |
| Glancing around while studying | studying | studying | 🔵 blue |
| Looking away to think | thinking | thinking | 🔵 blue |
| **Blink** (eyes closed < 0.5 s) | studying | never flagged | 🔵 blue |
| Eyes closed briefly (a few s) | thinking | thinking | 🔵 blue |
| Eyes closed a long time (**30 s+**) | distracted | distracted | 🔴 red + gentle beep |
| Staring blankly, eyes off work ≥ 12 s | distracted | distracted | 🔴 red + gentle beep |
| Phone picked up | distracted | distracted | 🔴 red |
| Dancing, swaying, shaking, singing with movement | distracted | distracted | 🔴 red |

## Self-talk vs talking to someone

Distinguishing them needs more than mouth movement, so the laptop also runs
**MediaPipe Hands** every other frame and measures:

- hand near the chin/cheek (thinking)
- hand on the page/desk (engaged)
- hand extended out to the side (possibly gesturing to someone)
- palm movement

A second face, or talking while gesturing outward, means distraction. Talking
while looking at your work, with your hand on the page or chin, is self-talk and
stays **blue**.

## Gentle sound nudge

When you are genuinely off-task — long eyes-closed (drowsy) or long blank
staring — the **phone** plays a soft three-note beep. It never fires while the
judge says studying/thinking, so thinking and looking away are quiet. The beep
can be turned off in the app (`Sound nudge`).

## Calming music

A **Calming music** button on the phone starts a quiet ambient loop whenever you
want. The automatic prompt (after repeated distraction) starts the same player.

## Fast path (no LLM)

Two facts do not need judgement, so they bypass the model and show in about a
second instead of 8:

| Fact | Detection | Shows in |
| --- | --- | --- |
| A second person is in frame | MediaPipe face count >= 2 for 1 s | ~1 s |
| Phone shaken (sustained ≥ 4 s) | accelerometer spikes; brief knocks ignored | ~4 s |
| Head shaking / hand waving / dancing | head **or hand** motion held 4 s | ~4 s ("High motion") |

When the evidence stops they release immediately (second person is held 3 s so
it does not flicker). Everything else still goes through the LLM.

## Two layers of safety

1. **Deterministic hint.** Before asking the model, the code computes a
   first-pass verdict (`Window.hint()`) from unambiguous evidence. This is the
   source of truth for clear cases.
2. **Guard.** If the hint is `distracted` (a second person, talking, pickup,
   blank staring) the model is not allowed to override it to `studying`. It can
   only agree or add nuance. This stops a weak model from calling talking
   "studying".

## Hysteresis (why a glance doesn't go red)

`IntentCombiner` requires **two consecutive distracted verdicts** (~20 s) before
the orb turns red, so it stays **amber** on the first. A strong cue (second
face, phone pickup) counts double and goes red at once. Coming back needs two
calm verdicts. `studying` and `thinking` both keep the orb blue.

## Honest limitations

- The LLM sees **numeric signals**, not pixels. That is fast and private, but it
  can't tell "someone walked past" from "someone is talking to you" beyond the
  face count and jaw movement.
- The default is **llama3.2 3B**: ~2 s inference on CPU, and with the 6 s window
  a state update lands about every **8 s**. Frames keep flowing at 5 fps because
  the judge runs on a worker thread. The model is pinned with `keep_alive=30m`
  so it is never evicted between calls.
- If the model times out or returns garbled text, the system **never turns red
  or beeps** on the rules alone — it holds the last calm state until the judge
  speaks again.
- If Ollama is down or returns prose instead of JSON, the system **falls back to
  the rule hint and never blocks**.
- This is a prototype aid, not a medical or productivity diagnosis.


## Fixes to signal accuracy

- **Eyes**: the eye aspect ratio now uses MediaPipe's standard 6-point formula.
  The previous 2-point version read too low, so open eyes looked closed.
- **Gaze**: iris landmarks (468-477) do not exist unless the model is built with
  them; relying on them made every frame look like "looking away". Eye position
  is now computed from eye corners/lids, which always exist.
- **Hand near face**: the window was a full face-height below the chin, so hands
  on a book counted as "hand to chin". It now only covers the chin/cheek.
- **Quiet mode**: uses the ringer silent setting, not Do Not Disturb, so the
  calming music and the beep nudge still play.

- **High motion**: head movement and hand movement are combined, so shaking your
  head *or* waving your hands for 4 s reads as "High motion" and turns the orb
  red. A short wave does not. Reading and posture shifts stay calm.
