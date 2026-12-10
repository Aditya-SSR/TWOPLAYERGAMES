"""Generate the original, deterministic match sounds using the Python standard library."""
import math
from pathlib import Path
import random
import struct
import wave

RATE = 24_000
TARGET = Path(__file__).resolve().parents[1] / "app/src/main/assets/audio"
TAU = 2 * math.pi


def damped(t, frequency, decay):
    return math.sin(TAU * frequency * t) * math.exp(-t * decay)


def make(name, duration):
    rng = random.Random(name)
    result = []
    previous = 0.0
    for i in range(int(duration * RATE)):
        t = i / RATE
        white = rng.uniform(-1, 1)
        previous = 0.84 * previous + 0.16 * white
        attack = min(t / 0.001, 1)
        tail = min((duration - t) / 0.016, 1)
        if name == "kick":
            # An initial leather slap over the lower sound of a ball deforming.
            sweep = math.sin(TAU * (144 * t - 220 * t * t)) * math.exp(-t * 29)
            sample = 0.40 * sweep + 0.33 * white * math.exp(-t * 145)
            sample += 0.56 * previous * math.exp(-t * 45) + 0.16 * damped(t, 92, 20)
        elif name == "wall":
            sample = 0.28 * damped(t, 236, 51) + 0.26 * damped(t, 471, 95)
            sample += 0.12 * white * math.exp(-t * 110)
        elif name == "save":
            sample = 0.36 * damped(t, 166, 42) + 0.40 * previous * math.exp(-t * 32)
            sample += 0.17 * white * math.exp(-t * 88)
        elif name == "goal":
            sample = 0.36 * damped(t, 110, 13) + previous * 0.26 * math.exp(-t * 6)
            for start, note in [(0.02, 392), (0.09, 523.25), (0.16, 659.25), (0.22, 783.99)]:
                elapsed = t - start
                if elapsed >= 0:
                    sample += 0.16 * damped(elapsed, note, 7) * min(elapsed / 0.012, 1)
        else:
            pulse = min(t / 0.020, 1) * min((duration - t) / 0.095, 1)
            sample = pulse * (0.19 * math.sin(TAU * (1580 * t + 125 * t * t))
                              + 0.095 * math.sin(TAU * 2030 * t)
                              + 0.025 * white)
        limited = max(-0.95, min(0.95, sample * attack * tail))
        result.append(round(32767 * limited))
    with wave.open(str(TARGET / f"{name}.wav"), "wb") as audio:
        audio.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        audio.writeframes(struct.pack(f"<{len(result)}h", *result))


if __name__ == "__main__":
    TARGET.mkdir(parents=True, exist_ok=True)
    for sound, length in {"kick": 0.21, "wall": 0.105, "save": 0.18, "goal": 0.60, "whistle": 0.23}.items():
        make(sound, length)
