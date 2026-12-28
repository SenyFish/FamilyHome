"""Check every Mandarin voice asset, optionally compare a built APK and make a WAV demo."""
import argparse
from array import array
import datetime
import math
from pathlib import Path
import sys
import wave
from zipfile import ZipFile

RATE = 16_000
WARNINGS = ("battery", "missing", "wechat", "access", "offline", "check", "practice", "unknown", "launch")
DEFAULT_ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/voice"


def time_clips(hour, minute):
    if minute == 0:
        return (f"exact{hour}",)
    if minute == 30:
        return (f"half{hour}",)
    return f"hour{hour}", f"minute{minute}"


def date_clips(value):
    return f"month{value.month}", f"day{value.day}", f"week{value.isoweekday()}"


def inspect(name, data):
    samples = array("h")
    samples.frombytes(data)
    if sys.byteorder != "little":
        samples.byteswap()
    if not RATE // 4 < len(samples) < RATE * 8:
        raise ValueError(f"Unexpected clip duration: {name}")
    peak = max(map(abs, samples))
    rms = math.sqrt(sum(i*i for i in samples) / len(samples)) / 32768
    if not (0 < peak < 32767 and 0.025 < rms < 0.4):
        raise ValueError(f"Silent, distorted or out-of-range clip: {name}")
    if samples[0] or samples[-1]:
        raise ValueError(f"Untrimmed edge: {name}")
    if not name.startswith(("hour", "month", "day")) and any(samples[-RATE // 16:]):
        raise ValueError(f"Missing trailing silence: {name}")
    return 20 * math.log10(rms), 20 * math.log10(peak / 32768)


def make_demo(path, clips):
    with wave.open(str(path), "wb") as out:
        out.setparams((1, 2, RATE, 0, "NONE", "uncompressed"))
        for keys in (time_clips(15, 5), date_clips(datetime.date(2026, 12, 27)), ("battery",)):
            out.writeframes(b"".join(clips[key] for key in keys))
            out.writeframes(bytes(RATE // 2))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--assets", type=Path, default=DEFAULT_ASSETS)
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--demo", type=Path)
    args = parser.parse_args()
    times = {time_clips(h, m) for h in range(24) for m in range(60)}
    dates = {date_clips(datetime.date(2024, 1, 1) + datetime.timedelta(days=d)) for d in range(366)}
    if len(times) != 1440 or len(dates) != 366:
        raise ValueError("Duplicate or missing time/date mapping")
    expected = {key for seq in times | dates for key in seq} | set(WARNINGS)
    clips = {f.stem: f.read_bytes() for f in args.assets.glob("*.pcm")}
    if expected != clips.keys():
        raise ValueError(f"Missing {sorted(expected - clips.keys())}, extra {sorted(clips.keys()-expected)}")
    if len(set(clips.values())) != len(clips):
        raise ValueError("Duplicate audio data")
    levels = [inspect(name, data) for name, data in clips.items()]
    license_text = (args.assets / "LICENSE.txt").read_bytes()
    if b"MyShell.ai" not in license_text:
        raise ValueError("Missing model copyright notice")
    if args.apk:
        with ZipFile(args.apk) as apk:
            files = {f"{name}.pcm": data for name, data in clips.items()}
            files["LICENSE.txt"] = license_text
            for name, data in files.items():
                if apk.read("assets/voice/" + name) != data:
                    raise ValueError(f"APK differs: {name}")
            print(f"Verified {len(files)} APK entries")
    if args.demo:
        make_demo(args.demo, clips)
    total = sum(map(len, clips.values()))
    print(f"{len(clips)} clips, {total} bytes, {total / (RATE*2):.2f}s")
    print(f"{len(times)} times, {len(dates)} dates, {len(WARNINGS)} prompts")
    print(f"RMS range {min(levels)[0]:.1f} to {max(levels)[0]:.1f} dBFS, "
          f"peak {max(p for _, p in levels):.1f} dBFS")


if __name__ == "__main__":
    main()
