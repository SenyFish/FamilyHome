"""Synthesize shipping Mandarin phrases offline, with no runtime inference or TTS service."""
from pathlib import Path
import argparse
import time

import numpy as np
from scipy.signal import resample_poly
import sherpa_onnx

SAMPLE_RATE = 16000
DIGITS = "零一二三四五六七八九"
WARNINGS = {
    "battery": "手机快没电了，请插上充电器。",
    "missing": "这个应用还没有安装。",
    "wechat": "微信通话没有拨出，请让家人帮忙。",
    "access": "请让家人开启微信通话辅助。",
    "offline": "网络没有连上，请让家人检查无线网。",
    "check": "请让家人检查微信通话。",
    "practice": "演练完成，没有拨出电话。",
    "unknown": "请查看微信，确认是否拨出。",
    "launch": "这个应用打不开，请让家人帮忙。",
}


# A lead-in lets the model pronounce initial consonants of short words clearly.
# These cues were selected by ear for this model, in milliseconds after trimming.
# The prefix is removed before export and never reaches the listener.
LEAD_INS = {
    "day": ("一月", (390, 310, 360, 340, 380, 328, 330, 330, 350)),
    "minute": ("三点", (460, 460, 460, 435, 400, 410, 450, 425, 450)),
    "week": ("今天", (355, 395, 370, 380, 350, 338, 370)),
}


def context_for(key):
    for stem, (prefix, offsets) in LEAD_INS.items():
        if key.startswith(stem) and 1 <= int(key[len(stem):]) <= len(offsets):
            return prefix, offsets[int(key[len(stem):]) - 1]
    return "", 0


def trim_lead(pcm, millis):
    x = np.frombuffer(pcm, dtype="<i2").astype(np.float64)[millis * SAMPLE_RATE // 1000:]
    if x.size < SAMPLE_RATE // 3:
        raise ValueError("Insufficient voice after source cue")
    fade = int(0.008 * SAMPLE_RATE)
    x[:fade] *= np.linspace(0, 1, fade)
    rms = np.sqrt(np.mean(x * x))
    if rms < 100:
        raise ValueError("Missing speech after source cue")
    x *= min(32767 * 0.115 / rms, 32767 * 0.88 / np.abs(x).max())
    x = np.pad(x, (SAMPLE_RATE // 50, 0))
    return np.round(x).astype("<i2").tobytes()


def chinese(n):
    if n < 10:
        return DIGITS[n]
    tens, units = divmod(n, 10)
    return (DIGITS[tens] if tens > 1 else "") + "十" + (DIGITS[units] if units else "")


def hour_label(h):
    if h == 0:
        return "半夜十二点"
    period = ("凌晨" if h < 5 else "早上" if h < 9 else "上午" if h < 12
              else "中午" if h == 12 else "下午" if h < 18 else "晚上")
    hour = h % 12 or 12
    return period + ("两" if hour == 2 else chinese(hour)) + "点"


def phrases():
    for key, text in WARNINGS.items():
        yield key, text
    for hour in range(24):
        stem = "现在是" + hour_label(hour)
        yield f"hour{hour}", stem + "，"
        yield f"exact{hour}", stem + "整。"
        yield f"half{hour}", stem + "半。"
    for minute in range(1, 60):
        if minute != 30:
            yield f"minute{minute}", ("零" if minute < 10 else "") + chinese(minute) + "分。"
    for month in range(1, 13):
        yield f"month{month}", ("今天是，" if month == 5 else "今天是") + chinese(month) + "月，"
    for day in range(1, 32):
        yield f"day{day}", chinese(day) + "号，"
    for week, ch in enumerate("一二三四五六天", 1):
        yield f"week{week}", "星期" + ch + "。"


def encode(samples, rate, key):
    if rate != 44100:
        raise ValueError(f"Unexpected model sample rate: {rate}")
    x = resample_poly(np.asarray(samples, dtype=np.float64), SAMPLE_RATE // 100, rate // 100)
    if len(x) == 0 or not np.isfinite(x).all() or np.abs(x).max() < 0.001:
        raise ValueError(f"Bad synthesis for {key}, N={len(x)}, finite={np.isfinite(x).sum()}, max={np.max(np.abs(x), initial=0)}")
    # Detect voice activity via 10ms RMS; keep soft initial consonants.
    frame = SAMPLE_RATE // 100
    levels = np.sqrt(np.mean(x[:len(x)//frame*frame].reshape(-1, frame) ** 2, axis=1))
    active = np.flatnonzero(levels > levels.max() * 0.01)
    first = max(0, (active[0] - 3) * frame)
    end = min(len(x), (active[-1] + 5) * frame)
    x = x[first:end].copy()
    # Level match voiced frames. Keep 1 dB headroom and ramp edges to avoid clicks.
    rms = np.sqrt(np.mean(levels[levels > levels.max() * 0.10] ** 2))
    x *= min(0.146 / rms, 0.88 / np.abs(x).max())
    fade = np.linspace(0, 1, int(0.005 * SAMPLE_RATE))
    x[:len(fade)] *= fade
    x[-len(fade):] *= fade[::-1]
    # Pause before the weekday and after any completed announcement.
    tail_ms = 95 if key.startswith("day") else 0 if key.startswith(("hour", "month")) else 75
    x = np.pad(x, (0, tail_ms * SAMPLE_RATE // 1000))
    return (np.round(x * 32767).astype("<i2")).tobytes()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("output", type=Path)
    parser.add_argument("--only", nargs="+", help="Regenerate selected keys only.")
    parser.add_argument("--speed", type=float, default=0.88)
    args = parser.parse_args()
    path = args.model
    vits = sherpa_onnx.OfflineTtsVitsModelConfig(
        model=str(path / "model.onnx"), lexicon=str(path / "lexicon.txt"),
        tokens=str(path / "tokens.txt"), noise_scale=0.52, noise_scale_w=0.59)
    cfg = sherpa_onnx.OfflineTtsConfig(
        model=sherpa_onnx.OfflineTtsModelConfig(vits=vits, num_threads=1))
    if not cfg.validate():
        raise ValueError("Invalid model configuration")
    engine = sherpa_onnx.OfflineTts(cfg)
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "LICENSE.txt").write_bytes((path / "LICENSE").read_bytes())
    start = time.monotonic()
    clips = dict(phrases())
    if args.only and set(args.only).difference(clips):
        raise ValueError("Unrecognized clip key")
    for i, (key, text) in enumerate(clips.items(), 1):
        if args.only and key not in args.only:
            continue
        prefix, cue_ms = context_for(key)
        source = prefix + text.rstrip("。，") + "。" if prefix else text
        speed = 0.84 if prefix else args.speed
        if key == "month5":
            speed = 0.82
        audio = engine.generate(source, sid=0, speed=speed)
        pcm = encode(audio.samples, audio.sample_rate, key)
        if prefix:
            pcm = trim_lead(pcm, cue_ms)
        (args.output / f"{key}.pcm").write_bytes(pcm)
        seconds = len(pcm) / (2 * SAMPLE_RATE)
        print(f"{i:3d}/{len(clips)} {key:12} {seconds:.3f}s {text} elapsed={time.monotonic()-start:.1f}s",
              flush=True)
    if not args.only:
        print(f"total: {sum(p.stat().st_size for p in args.output.glob('*.pcm'))} bytes")


if __name__ == "__main__":
    main()
