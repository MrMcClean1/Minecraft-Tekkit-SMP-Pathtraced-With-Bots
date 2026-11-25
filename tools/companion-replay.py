"""Score recorded bot-eye raster frames against the seeded companion lane."""
import argparse
import base64
import json
from pathlib import Path
from statistics import median
import time
import urllib.request

SCENES = {"clear": False, "visible": True, "wall": False, "dark": True, "behind": False, "lost": False}
PROMPT = ("Inspect this first person Minecraft view. Return JSON only. player and creeper each "
          "must be visible, absent, or unknown. direction is the creeper's left, center, right, "
          "or unknown. Use unknown when unsure.")


def main():
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("report", type=Path)
    args.add_argument("--model", default="qwen3.5:4b")
    opts = args.parse_args()
    times = []
    misses = alarms = players = directions = 0
    for scene, expected in SCENES.items():
        frame = opts.report / f"bot-eye-raster-{scene}.png"
        image = base64.b64encode(frame.read_bytes()).decode("ascii")
        body = {"model": opts.model, "format": "json", "think": False, "stream": False,
                "messages": [{"role": "user", "content": PROMPT, "images": [image]}],
                "options": {"temperature": 0, "num_predict": 90}}
        query = urllib.request.Request("http://127.0.0.1:11434/api/chat",
                                       json.dumps(body).encode(), {"Content-Type": "application/json"})
        start = time.perf_counter()
        try:
            with urllib.request.urlopen(query, timeout=8) as response:
                answer = json.loads(json.load(response)["message"]["content"])
            if (any(answer[k] not in ("visible", "absent", "unknown") for k in ("player", "creeper"))
                    or answer["direction"] not in ("left", "center", "right", "unknown")):
                raise ValueError("invalid observation")
        except (OSError, ValueError, KeyError, TypeError) as error:
            print(f"{scene}: {error}")
            answer = dict(player="unknown", creeper="unknown", direction="unknown")
        ms = (time.perf_counter()-start)*1000
        times.append(ms)
        seen = answer["creeper"] == "visible"
        misses += expected and not seen
        alarms += not expected and seen
        players += answer["player"] == ("absent" if scene == "lost" else "visible")
        directions += expected and seen and answer["direction"] == "right"
        print(f"{frame.name} {ms:.0f} ms {answer}", flush=True)
    print(f"{opts.model}: misses {misses}/2, false alarms {alarms}/4, player {players}/6, "
          f"creeper direction {directions}/2, median {median(times):.0f} ms")


if __name__ == "__main__":
    main()
