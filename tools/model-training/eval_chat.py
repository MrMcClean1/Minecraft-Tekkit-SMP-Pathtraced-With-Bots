#!/usr/bin/env python3
"""Scores Ollama models on chat test sets (quest_gen.py --test, chat_gen.py --test), asked the way the game asks
(LocalModel.chat: think off, temperature 0.8, 80 tokens). A reply is right when its line names what it must (the
"must" words, any case) and its ACTION line is the expected one; it also has to keep the game's line rules (one line
of at most 20 words before ACTION).

  python eval_chat.py --models qwen3.5:4b,minecraft-qwen:4b --data data\\quest-test.jsonl
"""
import argparse, json, re, statistics, time, urllib.request


def ask(url, model, system, user, seed):
    body = {"model": model, "stream": False, "think": False, "keep_alive": "30m",
            "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}],
            "options": {"num_predict": 80, "temperature": 0.8, "seed": seed}}
    req = urllib.request.Request(url + "/api/chat", json.dumps(body).encode(), {"Content-Type": "application/json"})
    t = time.time()
    with urllib.request.urlopen(req, timeout=180) as r:
        out = json.loads(r.read())
    return re.sub(r"(?s)<think>.*?</think>", "", out["message"]["content"]).strip(), (time.time() - t) * 1000


def split(text):
    i = text.upper().find("ACTION:")
    if i < 0: return text.strip(), ""
    return text[:i].strip(), re.sub(r"[^a-z0-9 ]", "", text[i + 7:].strip().lower().split("\n")[0]).strip()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--models", required=True)
    ap.add_argument("--data", required=True)
    ap.add_argument("--url", default="http://localhost:11434")
    ap.add_argument("--out", default="")
    a = ap.parse_args()
    rows = [json.loads(l) for l in open(a.data, encoding="utf-8")]
    report = [f"# Chat test {a.data.split('/')[-1].split(chr(92))[-1]}, {len(rows)} cases, {time.strftime('%Y-%m-%d %H:%M')}\n",
              "| Model | Right | Facts named | Action right | Line rules kept | Median ms |", "|---|---|---|---|---|---|"]
    misses = {}
    for m in a.models.split(","):
        m = m.strip()
        ask(a.url, m, "Say ok.", "ok", 1)
        right = facts = act = rules = 0; times = []; miss = []
        for i, e in enumerate(rows):
            want_line, want_act = split(e["messages"][2]["content"])
            text, ms = ask(a.url, m, e["messages"][0]["content"], e["messages"][1]["content"], 7 + i)
            times.append(ms)
            line, action = split(text)
            f_ok = all(w.lower() in line.lower() for w in e.get("must", []))
            a_ok = action.split(" ")[:1] == want_act.split(" ")[:1] and (len(want_act.split()) < 3 or action == want_act)
            r_ok = 0 < len(line.split()) <= 20 and "\n" not in line
            facts += f_ok; act += a_ok; rules += r_ok; right += f_ok and a_ok
            if not (f_ok and a_ok): miss.append((e["messages"][1]["content"].split(" says: ")[-1], text.replace("\n", " | "), e.get("must"), want_act))
        line = f"| {m} | {right}/{len(rows)} ({100 * right / len(rows):.1f}%) | {facts} | {act} | {rules} | {statistics.median(times):.0f} |"
        print(line, flush=True)
        report.append(line)
        misses[m] = miss
    for m, miss in misses.items():
        report.append(f"\n## {m}: first misses\n")
        for q, t, must, wa in miss[:12]: report.append(f"- {q} => {t}  (must {must}, action {wa})")
    text = "\n".join(report) + "\n"
    if a.out: open(a.out, "w", encoding="utf-8").write(text)
    print(text)


if __name__ == "__main__":
    main()
