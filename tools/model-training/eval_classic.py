#!/usr/bin/env python3
"""Evaluates an Ollama or OpenAI-compatible model on the held-out Classic/Alpha/Beta test set (classic-test.jsonl).

Checks:
1. Planner accuracy (exact ACTION match + format validity)
2. Custom ASCII Blueprint validity (matching Blueprint.fromCustomGrid: 3..9 dims, 1..6 layers, 8..240 solid blocks)
3. Median latency in ms

Usage:
  python eval_classic.py --model minecraft-qwen:0.8b --data ../../../training/data/classic-test.jsonl
"""
import argparse, json, re, statistics, time, urllib.request


def ask(url, api, model, msgs, max_tokens):
    if api == "openai":
        body = {"model": model, "messages": msgs, "max_tokens": max_tokens, "temperature": 0.2}
        endpoint = url.rstrip("/") + "/v1/chat/completions"
    else:
        body = {"model": model, "messages": msgs, "stream": False, "think": False, "keep_alive": "15m",
                "options": {"num_predict": max_tokens, "temperature": 0.2}}
        endpoint = url.rstrip("/") + "/api/chat"
    req = urllib.request.Request(endpoint, json.dumps(body).encode(), {"Content-Type": "application/json"})
    t0 = time.time()
    with urllib.request.urlopen(req, timeout=120) as r:
        data = json.loads(r.read())
    ms = (time.time() - t0) * 1000
    txt = data["choices"][0]["message"]["content"] if api == "openai" else data["message"]["content"]
    txt = re.sub(r"(?s)<think>.*?</think>", "", txt).strip()
    return txt, ms


def parse_action(raw):
    line = raw.replace("\r", "\n").split("\n")[0].strip()
    low = line.lower()
    if "action:" in low:
        line = line[low.index("action:") + 7:].strip()
    if "|" in line:
        line = line.split("|", 1)[0].strip()
    parts = re.sub(r"[^a-z0-9 ]", "", line.lower()).split()
    if not parts:
        return ""
    return (parts[0] + " " + parts[1]) if (parts[0] == "build" and len(parts) > 1) else parts[0]


def valid_blueprint(raw):
    layers, cur = [], None
    for line in raw.replace("\r", "\n").split("\n"):
        t = line.strip()
        if not t or t.startswith("```") or t.upper().startswith("NAME:"):
            continue
        if t.upper().startswith("LAYER"):
            if cur:
                layers.append(cur)
            cur = []
            continue
        row = re.sub(r"[^.#=|]", "", t)
        if cur is not None and 3 <= len(row) <= 9:
            cur.append(row)
    if cur:
        layers.append(cur)
    if not (1 <= len(layers) <= 6):
        return False
    d = len(layers[0])
    w = len(layers[0][0]) if d else 0
    if not (3 <= d <= 9 and 3 <= w <= 9):
        return False
    solids = 0
    for layer in layers:
        if len(layer) != d:
            return False
        for row in layer:
            if len(row) < w:
                return False
            solids += sum(1 for ch in row[:w] if ch in "#=|")
    return 8 <= solids <= 240


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--model", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--url", default="http://localhost:11434")
    ap.add_argument("--api", default="ollama", choices=["ollama", "openai"])
    ap.add_argument("--limit", type=int, default=150)
    a = ap.parse_args()

    rows = [json.loads(l) for l in open(a.data, encoding="utf-8")]
    plans = [r for r in rows if r.get("kind") == "classic_plan"][: a.limit]
    bps = [r for r in rows if r.get("kind") == "classic_blueprint"][: 30]

    plan_ok, plan_fmt, plan_ms = 0, 0, []
    for r in plans:
        out, ms = ask(a.url, a.api, a.model, r["messages"][:2], 64)
        plan_ms.append(ms)
        got = parse_action(out)
        if got:
            plan_fmt += 1
        if got == r["expected_action"]:
            plan_ok += 1

    bp_ok, bp_ms = 0, []
    for r in bps:
        out, ms = ask(a.url, a.api, a.model, r["messages"][:2], 240)
        bp_ms.append(ms)
        if valid_blueprint(out):
            bp_ok += 1

    print(f"Model: {a.model}")
    print(f"  Planner exact match : {plan_ok}/{len(plans)} ({100*plan_ok/max(1,len(plans)):.1f}%), valid format {plan_fmt}/{len(plans)}, median {statistics.median(plan_ms):.0f} ms")
    print(f"  Blueprint valid grid: {bp_ok}/{len(bps)} ({100*bp_ok/max(1,len(bps)):.1f}%), median {statistics.median(bp_ms):.0f} ms")


if __name__ == "__main__":
    main()
