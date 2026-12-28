"""Verify the checked-in contact voice, optionally including the assembled APK. Python 3.10+."""
import argparse
import hashlib
import io
import struct
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "app/src/main/assets/names"
AAR = ROOT / "app/libs/sherpa-onnx-2.0.4.aar"
AAR_SHA = "0a8a733aeec4da28f0a22375606ee1c7d8b9c7125babd707a9a0d4e3a3975087"
FILES = {
    "melo-q8.onnx": "4bb64f490f82c4af744e913810d8c7c7f7a3209cc11bd649874ccbd23b6bebd0",
    "lexicon.txt": "7236884b02435ac5d10cf69b4be40a61b45aa676b5300f0e412f185748fee528",
    "tokens.txt": "d18664a7e12bd7ea1022ddaf951e534e136815016c5a809d6b64156bffb4369d",
    "LICENSE-MeloTTS.txt": "88a50e5a02bbc2a5c2f084dc19da751aa97b1690f5fda76cd8005c8634d1ca70",
    "THIRD-PARTY-NOTICES.txt": "9cf52682277dd4aad476b529255494ed63f5f4f9a3e92f745930ad7802ecce2a",
}
ARCH = {"arm64-v8a": 183, "x86_64": 62}
BINDINGS = ("newFromAsset", "generateImpl", "delete", "getSampleRate", "getNumSpeakers")


def check(ok, message):
    if not ok:
        raise ValueError(message)


def check_hash(data, expected, filename):
    digest = hashlib.sha256(data).hexdigest()
    check(digest == expected, f"Bad SHA-256 for {filename}: {digest}")


def check_lexicon():
    symbols = {line.split()[0] for line in (ASSETS / "tokens.txt").read_text().splitlines()}
    chars = set()
    with (ASSETS / "lexicon.txt").open(encoding="utf-8") as lexicon:
        for line in lexicon:
            word, *seq = line.split()
            n = len(seq) // 2
            check(n and len(seq) == 2 * n and all(x in symbols for x in seq[:n])
                  and all(0 <= int(x) <= 50 for x in seq[n:]), "Invalid lexicon entry")
            if len(word) == 1:
                chars.add(word)
    expected = set(map(chr, range(0x4e00, 0x9fa6))) - set("兙兡呣嗧嗯噷桛烪瓧瓰瓱瓼甅覅")
    check(expected == {c for c in chars if ord(c) > 127}, "Review NameSynth.sentence coverage")
    check(set("零一二三四五六七八九abcdefghijklmnopqrstuvwxyz") <= chars, "Missing required phones")
    print(f"Checked {len(expected)} single Han characters, digits, Latin letters and all lexicon tokens")


def check_elf(data, abi):
    check(data[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", data, 18)[0] == ARCH[abi],
          f"Wrong ELF ABI for {abi}")
    offset, = struct.unpack_from("<Q", data, 32)
    size, count = struct.unpack_from("<HH", data, 54)
    loads = 0
    for n in range(count):
        typ, _, pos, virtual, _, _, _, alignment = struct.unpack_from("<IIQQQQQQ", data, offset + size * n)
        if typ == 1:
            loads += 1
            check(alignment >= 16384 and (virtual - pos) % 16384 == 0, f"Unaligned PT_LOAD in {abi}")
    check(loads > 0, "Missing ELF PT_LOAD")
    for key in BINDINGS:
        check(b"Java_com_k2fsa_sherpa_onnx_OfflineTts_" + key.encode() + b"\0" in data,
              f"Missing OfflineTts.{key} in {abi}")
    print(f"{abi}: ELF64 / {loads} load segments / 16 KiB / 5 JNI functions")


def native(archive, prefix):
    for abi in ARCH:
        path = f"{prefix}/{abi}/libsherpa-onnx-jni.so"
        info = archive.getinfo(path)
        if prefix == "lib" and info.compress_type == zipfile.ZIP_STORED:
            archive.fp.seek(info.header_offset + 26)
            filelen, extra = struct.unpack("<HH", archive.fp.read(4))
            check((info.header_offset + 30 + filelen + extra) % 16384 == 0, f"APK alignment: {abi}")
        check_elf(archive.read(info), abi)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path)
    args = parser.parse_args()
    check_hash(AAR.read_bytes(), AAR_SHA, AAR)
    for name, expected in FILES.items():
        check_hash((ASSETS / name).read_bytes(), expected, name)
    check_lexicon()
    with zipfile.ZipFile(AAR) as aar:
        with zipfile.ZipFile(io.BytesIO(aar.read("classes.jar"))) as jar:
            cls = jar.read("com/k2fsa/sherpa/onnx/OfflineTts.class")
            check(all(key.encode() in cls for key in BINDINGS), "Missing AAR binding")
        native(aar, "jni")
    if args.apk:
        with zipfile.ZipFile(args.apk) as apk:
            for name, expected in FILES.items():
                check_hash(apk.read(f"assets/names/{name}"), expected, name)
            native(apk, "lib")
            dex = [apk.read(path) for path in apk.namelist() if path.startswith("classes") and path.endswith(".dex")]
            for part in ("Lcom/k2fsa/sherpa/onnx/OfflineTts;", "Lcn/home/family/NameSynth;", *BINDINGS):
                check(any(part.encode() in data for data in dex), f"Missing APK binding {part}")
            print(f"APK verified: {args.apk.name}, {args.apk.stat().st_size} bytes")
    print("Name voice assets, notices and runtime verified")


if __name__ == "__main__":
    main()
