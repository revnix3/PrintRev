#!/usr/bin/env python3
"""Builds the PrintRev language packs (zip files) from public models on Hugging Face.

Translation packs: Helsinki-NLP OPUS-MT models (CC-BY-4.0), ONNX exports by Xenova, int8-quantised.
Text readers: PaddleOCR PP-OCRv5 mobile recognisers (Apache-2.0), ONNX exports by PaddlePaddle.

  python3 tools/build_language_packs.py out/            # every pack
  python3 tools/build_language_packs.py out/ en-ar ocr-ar

The GitHub workflow "Language packs" runs this and uploads the zips to the models-1 release.
"""
import json, os, sys, urllib.request, zipfile

HF = "https://huggingface.co"
PAIRS = ["en-ar", "ar-en", "en-fr", "fr-en", "en-de", "de-en", "en-es", "es-en",
         "en-it", "it-en", "en-ru", "ru-en", "en-zh", "zh-en", "tr-en"]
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
    wanted = sys.argv[2:] or PAIRS + list(READERS)
    os.makedirs(out_dir, exist_ok=True)
    sizes = {}
    for pid in wanted:
        files = reader_pack(READERS[pid]) if pid in READERS else mt_pack(pid)
        path = os.path.join(out_dir, pid + ".zip")
        # The models hardly compress: store them, which also makes unpacking on the phone quick.
        with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as z:
            for name, data in files.items():
                z.writestr(name, data)
        sizes[pid] = round(os.path.getsize(path) / 1e6)
        print(pid, sizes[pid], "MB", flush=True)
    with open(os.path.join(out_dir, "packs.json"), "w") as f:
        json.dump(sizes, f, indent=1)


if __name__ == "__main__":
    main()
