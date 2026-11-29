#!/usr/bin/env python3
"""Turns a trained adapter (train.py) into an Ollama model laid out like the library's qwen3.5:4b: Q4_K_M language
model plus the f16 vision projector (so the bot-eye pictures still work), Qwen 3.5 renderer and parser, same sampling.

Ollama no longer loads LoRA adapters, and only quantizes safetensors imports to formats a GTX 1060 can't run, so:
merge the adapter into the full weights, convert with llama.cpp (model and vision projector as two GGUFs), quantize
the model to Q4_K_M with llama-quantize, then ollama create from both files.

  venv\\Scripts\\python export.py --run runs\\planner-v2 --name minecraft-qwen:4b

Needs training\\llama.cpp (converter) and training\\llama-bin\\llama-quantize.exe (llama.cpp's Windows CPU build).
For another PC (the GTX 1060 server): copy runs\\<name>\\model-q4_k_m.gguf, mmproj-f16.gguf and Modelfile.gguf over
and run ollama create <name> -f Modelfile.gguf there.
"""
import argparse, os, shutil, subprocess, sys

TRAINING = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", "..", "training"))

MODELFILE = """FROM ./model-q4_k_m.gguf
FROM ./mmproj-f16.gguf
RENDERER qwen3.5
PARSER qwen3.5
PARAMETER presence_penalty 1.5
PARAMETER temperature 1
PARAMETER top_k 20
PARAMETER top_p 0.95
"""  # qwen3.5:4b's own settings (ollama show qwen3.5:4b --modelfile)


def merge(base, adapter, out):
    import torch
    from transformers import AutoModelForImageTextToText, AutoProcessor
    from peft import PeftModel
    model = AutoModelForImageTextToText.from_pretrained(base, dtype=torch.bfloat16, device_map="cpu")
    model = PeftModel.from_pretrained(model, adapter).merge_and_unload()
    model.save_pretrained(out, safe_serialization=True)
    AutoProcessor.from_pretrained(base).save_pretrained(out)
    for f in os.listdir(base):  # anything the processor didn't write (chat template, preprocessor configs)
        src = os.path.join(base, f)
        if os.path.isfile(src) and not os.path.exists(os.path.join(out, f)) and not f.endswith((".safetensors", ".index.json")):
            shutil.copy(src, out)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--run", required=True)
    ap.add_argument("--name", default="minecraft-qwen:4b")
    ap.add_argument("--base", default=os.path.join(TRAINING, "base", "Qwen3.5-4B"))
    ap.add_argument("--keep", action="store_true", help="keep the merged weights and the f16 model (8 GB each)")
    a = ap.parse_args()
    run = os.path.abspath(a.run)
    lcpp = os.path.join(TRAINING, "llama.cpp")
    env = dict(os.environ, PYTHONPATH=os.path.join(lcpp, "gguf-py"), PYTHONIOENCODING="utf-8")
    merged = os.path.join(run, "merged")
    f16, q4, mm = (os.path.join(run, n) for n in ("model-f16.gguf", "model-q4_k_m.gguf", "mmproj-f16.gguf"))
    if not os.path.isfile(q4):
        if not os.path.isfile(os.path.join(merged, "config.json")): merge(a.base, os.path.join(run, "adapter"), merged)
        conv = os.path.join(lcpp, "convert_hf_to_gguf.py")
        subprocess.run([sys.executable, conv, merged, "--outtype", "f16", "--outfile", f16], check=True, env=env)
        subprocess.run([sys.executable, conv, merged, "--mmproj", "--outtype", "f16", "--outfile", mm], check=True, env=env)
        subprocess.run([os.path.join(TRAINING, "llama-bin", "llama-quantize.exe"), f16, q4, "Q4_K_M"], check=True)
        if not a.keep:
            os.remove(f16); shutil.rmtree(merged, ignore_errors=True)
    mf = os.path.join(run, "Modelfile.gguf")
    open(mf, "w", encoding="utf-8").write(MODELFILE)
    subprocess.run(["ollama", "create", a.name, "-f", mf], check=True, cwd=run)
    print("made", a.name, f"({(os.path.getsize(q4) + os.path.getsize(mm)) / 1e9:.1f} GB)")


if __name__ == "__main__":
    main()
