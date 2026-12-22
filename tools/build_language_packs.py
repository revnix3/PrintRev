#!/usr/bin/env python3
"""Builds the PrintRev language packs (zip files) from public models on Hugging Face.

Accurate translation packs (hq-*): quickmt models (CC-BY-4.0), turned into int8 ONNX by quickmt_onnx.py.
Light translation packs: Helsinki-NLP OPUS-MT models (CC-BY-4.0), ONNX exports by Xenova, int8-quantised.
Text readers: PaddleOCR PP-OCRv5 mobile recognisers (Apache-2.0), ONNX exports by PaddlePaddle.

  python3 tools/build_language_packs.py out/            # every pack
  python3 tools/build_language_packs.py out/ en-ar ocr-ar

The GitHub workflow "Language packs" runs this and uploads the zips to the models-1 release.
"""
import json, os, sys, tempfile, urllib.error, urllib.request, zipfile

HF = "https://huggingface.co"
PAIRS = ["en-ar", "ar-en", "en-fr", "fr-en", "en-de", "de-en", "en-es", "es-en",
         "en-it", "it-en", "en-ru", "ru-en", "en-zh", "zh-en", "tr-en"]
ACCURATE = [f"hq-{a}-{b}" for x in ("ar", "fr", "de", "es", "it", "tr", "ru", "zh", "fa", "ur") for a, b in (("en", x), (x, "en"))]
READERS = {"ocr-ar": "arabic", "ocr-latin": "latin"}


def get(url):
    with urllib.request.urlopen(url, timeout=120) as r:
        return r.read()


def mt_pack(pair):
    repo = f"{HF}/Xenova/opus-mt-{pair}/resolve/main/"
    files = {
        "encoder.onnx": "onnx/encoder_model_quantized.onnx",
        "decoder.onnx": "onnx/decoder_model_merged_quantized.onnx",
        "source.spm": "source.spm", "target.spm": "target.spm",
        "vocab.json": "vocab.json", "config.json": "config.json",
    }
    out = {name: get(repo + src) for name, src in files.items()}
    out["LICENSE.txt"] = (f"OPUS-MT model Helsinki-NLP/opus-mt-{pair}, CC-BY-4.0, by the Language Technology "
                          f"Research Group at the University of Helsinki. ONNX export by Xenova.\n").encode()
    return out


def accurate_pack(pid):
    import quickmt_onnx as q  # pip install numpy onnx onnxruntime
    pair = pid[3:]
    repo = f"{HF}/quickmt/quickmt-{pair}/resolve/main/"

    def first(*names):
        for n in names:
            try:
                return get(repo + n)
            except urllib.error.HTTPError as e:
                if e.code != 404:
                    raise
        raise FileNotFoundError(f"{pair}: none of {names}")

    with tempfile.TemporaryDirectory() as d:
        path = os.path.join(d, "model.bin")
        with open(path, "wb") as f:
            f.write(get(repo + "model.bin"))
        encoder, decoder, config = q.build(q.read_ct2(path))
    out = {
        "encoder.onnx": q.quantize(encoder), "decoder.onnx": q.quantize(decoder),
        "source.spm": first("src.spm.model", "joint.spm.model"),
        "source_vocab.json": first("source_vocabulary.json", "shared_vocabulary.json"),
        "target_vocab.json": first("target_vocabulary.json", "shared_vocabulary.json"),
        "config.json": json.dumps(config).encode(),
        "LICENSE.txt": f"quickmt model quickmt/quickmt-{pair}, CC-BY-4.0, from the quickmt project (https://huggingface.co/quickmt). int8 ONNX version made for PrintRev.\n".encode(),
    }
    q.check(out)
    return out


def reader_pack(script):
    repo = f"{HF}/PaddlePaddle/{script}_PP-OCRv5_mobile_rec_onnx/resolve/main/"
    import yaml  # pip install pyyaml
    chars = yaml.safe_load(get(repo + "inference.yml"))["PostProcess"]["character_dict"]
    return {
        "rec.onnx": get(repo + "inference.onnx"),
        "dict.txt": ("\n".join(str(c) for c in chars) + "\n").encode(),
        "LICENSE.txt": f"PaddleOCR {script}_PP-OCRv5_mobile_rec, Apache-2.0, by PaddlePaddle.\n".encode(),
    }


def main():
    out_dir = sys.argv[1]
    wanted = sys.argv[2:] or ACCURATE + PAIRS + list(READERS)
    os.makedirs(out_dir, exist_ok=True)
    sizes, failed = {}, []
    for pid in wanted:
        try:
            files = reader_pack(READERS[pid]) if pid in READERS else accurate_pack(pid) if pid.startswith("hq-") else mt_pack(pid)
        except Exception as e:  # the other packs are still worth having
            print(pid, "FAILED:", e, flush=True)
            failed.append(pid)
            continue
        path = os.path.join(out_dir, pid + ".zip")
        # The models hardly compress: store them, which also makes unpacking on the phone quick.
        with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as z:
            for name, data in files.items():
                z.writestr(name, data)
        sizes[pid] = round(os.path.getsize(path) / 1e6)
        print(pid, sizes[pid], "MB", flush=True)
    with open(os.path.join(out_dir, "packs.json"), "w") as f:
        json.dump(sizes, f, indent=1)
    if failed:
        sys.exit("not built: " + " ".join(failed))


if __name__ == "__main__":
    main()
