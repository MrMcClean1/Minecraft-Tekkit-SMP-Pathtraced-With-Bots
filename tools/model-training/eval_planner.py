#!/usr/bin/env python3
"""Scores Ollama models on the planner test set (planner_gen.py --test), asking the way the game does
(LocalModel.chat: format json, think off, temperature 0.8, 90 tokens).

  python eval_planner.py --models qwen3.5:4b,minecraft-qwen:4b --data ../../../training/data/planner-test.jsonl

A pick counts when it is one of the example's right answers ("ok"); the table also shows answers that weren't
valid JSON or a valid option number, by kind of situation, and the median time an answer took.
"""
import argparse, json, statistics, time, urllib.request


def ask(url, model, system, user, seed):
    body = {"model": model, "stream": False, "think": False, "format": "json", "keep_alive": "30m",
            "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
            "options": {"num_predict": 90, "temperature": 0.8, "seed": seed}}
    req = urllib.request.Request(url + "/api/chat", json.dumps(body).encode(), {"Content-Type": "application/json"})
    t = time.time()
    with urllib.request.urlopen(req, timeout=180) as r:
        out = json.loads(r.read())
    return out["message"]["content"], (time.time() - t) * 1000


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--url", default="http://localhost:11434")
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--out", default="")
    a = ap.parse_args()
    rows = [json.loads(l) for l in open(a.data, encoding="utf-8")]
    if a.limit: rows = rows[:a.limit]
    report = [f"# Planner test, {len(rows)} situations, {time.strftime('%Y-%m-%d %H:%M')}\n",
              "| Model | Right | Bad answers | Median ms | By kind (right/total) |", "|---|---|---|---|---|"]
    misses = {}
    for m in a.models.split(","):
        m = m.strip()
        ask(a.url, m, "Say ok.", "ok", 1)  # load it first
        right = bad = 0; times = []; kinds = {}; miss = []
        for i, e in enumerate(rows):
            sysm, user = e["messages"][0]["content"], e["messages"][1]["content"]
            try:
                text, ms = ask(a.url, m, sysm, user, 7 + i)
                times.append(ms)
                pick = int(json.loads(text[text.index("{"):text.rindex("}") + 1])["pick"])
            except Exception:
                pick = None
            k = kinds.setdefault(e["kind"], [0, 0]); k[1] += 1
            if pick is None: bad += 1
            elif pick in e["ok"]: right += 1; k[0] += 1
            else: miss.append((e["kind"], pick, e["ok"], user.split("\nOptions:")[0].replace("\n", " ")[:220]))
            if (i + 1) % 50 == 0: print(f"  {m}: {i + 1}/{len(rows)}, {right} right", flush=True)
        by = ", ".join(f"{k} {v[0]}/{v[1]}" for k, v in sorted(kinds.items(), key=lambda kv: -kv[1][1]))
        line = f"| {m} | {right}/{len(rows)} ({100 * right / len(rows):.1f}%) | {bad} | {statistics.median(times) if times else 0:.0f} | {by} |"
        print(line, flush=True)
        report.append(line)
        misses[m] = miss
    for m, miss in misses.items():
        report.append(f"\n## {m}: first misses\n")
        for k, p, ok, s in miss[:15]: report.append(f"- {k}: picked {p}, right {ok}: {s}")
    text = "\n".join(report) + "\n"
    if a.out: open(a.out, "w", encoding="utf-8").write(text)
    print(text)


if __name__ == "__main__":
    main()
