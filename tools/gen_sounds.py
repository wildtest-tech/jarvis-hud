#!/usr/bin/env python3
"""Generates the JARVIS HUD sound effects as small WAV files.

Everything is synthesized from sine waves, no samples are copied from
anywhere. Run from the project root:

    python3 tools/gen_sounds.py

Outputs res/raw/{boot,send,reply,error,mic}.wav (22050 Hz, 16-bit mono).
"""
import math
import os
import struct
import wave

RATE = 22050
OUT = os.path.join(os.path.dirname(__file__), "..", "res", "raw")


def tone(freq_start, freq_end, seconds, volume=0.35, shimmer=False):
    """A short sweep with a soft attack and fade-out."""
    frames = []
    n = int(RATE * seconds)
    phase = 0.0
    for i in range(n):
        t = i / n
        freq = freq_start + (freq_end - freq_start) * t
        phase += 2 * math.pi * freq / RATE
        env_in = min(1.0, i / (RATE * 0.015))
        env_out = min(1.0, (n - i) / (RATE * 0.12))
        sample = math.sin(phase)
        if shimmer:
            sample = 0.7 * sample + 0.3 * math.sin(phase * 2.01)
        frames.append(int(32767 * volume * env_in * env_out * sample))
    return frames


def silence(seconds):
    return [0] * int(RATE * seconds)


def write(name, frames):
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, name + ".wav")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", max(-32768, min(32767, f)))
                               for f in frames))
    print(f"{path}  {os.path.getsize(path)} bytes")


def main():
    # Boot: rising sweep then a bright ping.
    boot = tone(180, 720, 0.55, 0.30, shimmer=True)
    boot += silence(0.04)
    boot += tone(880, 880, 0.28, 0.22)
    write("boot", boot)

    # Message sent: short high blip.
    write("send", tone(1300, 900, 0.07, 0.25))

    # Reply tick: two soft tones.
    reply = tone(700, 740, 0.06, 0.20)
    reply += silence(0.02)
    reply += tone(1050, 1050, 0.08, 0.18)
    write("reply", reply)

    # Error: low descending buzz.
    err = tone(220, 140, 0.22, 0.30, shimmer=True)
    err += silence(0.02)
    err += tone(220, 140, 0.18, 0.30, shimmer=True)
    write("error", err)

    # Mic: single clean beep.
    write("mic", tone(1500, 1500, 0.08, 0.22))


if __name__ == "__main__":
    main()
