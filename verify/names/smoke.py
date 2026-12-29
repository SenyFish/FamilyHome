"""Exercise the shipped model with fictional fixtures, without a device or network."""
import argparse
from pathlib import Path
import wave

import numpy as np
import sherpa_onnx

ROOT = Path(__file__).resolve().parents[2] / "app/src/main/assets/names"
FIXTURES = ("林青禾", "江小兰", "大女儿", "小孙子", "二零六", "lily", "tom chen", "阿云八号",
            "周", "白小雨", "爸爸", "小阿姨", "苏婉秋", "小女儿", "儿子", "孙女",
            "女儿", "妈妈", "大儿子", "姐姐", "弟弟", "哥哥", "外孙", "爷爷",
            "孙", "小", "叔", "爸", "妈", "姐", "李", "儿", "姨", "哥", "爷", "奶",
            "小焕", "志焕", "春燕", "小欢", "建安", "小峰")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="New folder for 44.1 kHz source WAVs")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=False)
    vits = sherpa_onnx.OfflineTtsVitsModelConfig(
        model=str(ROOT / "melo-q8.onnx"), tokens=str(ROOT / "tokens.txt"),
        lexicon=str(ROOT / "lexicon.txt"), noise_scale=0.52, noise_scale_w=0.36)
    config = sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(
        vits=vits, num_threads=1, provider="cpu", debug=False), max_num_sentences=3)
    if not config.validate():
        raise ValueError("Model configuration rejected")
    engine = sherpa_onnx.OfflineTts(config)
    if engine.num_speakers != 1 or engine.sample_rate != 44100:
        raise ValueError("Wrong model")
    for i, text in enumerate(FIXTURES):
        single = len(text) == 1
        prompt = f"……………{text}。" if single else f"…，{text}，……。"
        speed = 0.70 if single else (0.72 if len(text) == 2 else 0.78)
        audio = engine.generate(prompt, sid=0, speed=speed)
        samples = np.asarray(audio.samples)
        if (audio.sample_rate != 44100 or not 14700 <= len(samples) <= 44100 * 59
                or not np.isfinite(samples).all() or np.max(np.abs(samples)) < 0.001):
            raise ValueError(f"Bad signal in fixture {i}")
        with wave.open(str(args.output / f"{i:02}.wav"), "wb") as output:
            output.setparams((1, 2, 44100, 0, "NONE", "not compressed"))
            output.writeframes((samples.clip(-1, 1) * 32767).round().astype("<i2").tobytes())
        print(f"fixture {i:02}: {text}, {len(samples) / 44100:.2f} s")


if __name__ == "__main__":
    main()
