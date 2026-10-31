#!/usr/bin/env python3
"""Summarize a full test run from Minecraft's log.

Usage: python tools/test-summary.py [path/to/latest.log]
Default: .minecraft/logs/latest.log next to this repo's MultiMC instance, or ./logs/latest.log.
Reads every part of the pack's full quick test: the path tracer (PACKTEST), Pack Music (Music test:),
the Tekkit Bots test (BOTTEST) and the Beta Survival self test (Self test:),
prints every failure and a total, and exits 1 if anything failed or a test didn't finish.
"""
import os, re, sys

def find_log():
    for p in sys.argv[1:2] + [
        os.path.expanduser(r"~/AppData/Roaming/MultiMC/instances/TekkitSMP/.minecraft/logs/latest.log"),
        os.path.expanduser(r"~/Desktop/MultiMC/instances/TekkitSMP/.minecraft/logs/latest.log"),
        r"C:\MultiMC\instances\TekkitSMP\.minecraft\logs\latest.log",
        "logs/latest.log", ".minecraft/logs/latest.log"]:
        if p and os.path.isfile(p):
            return p
    sys.exit("No log found: pass the path to latest.log")

log = find_log()
PARTS = [("Path tracer", r"PACKTEST (PASS|FAIL) (.*)", "PACKTEST Done"),
         ("Pack Music", r"Music test: (PASS|FAIL) (.*)", "Music test finished"),
         ("Bots", r"BOTTEST (PASS|FAIL) (.*)", "BOTTEST Done"),
         ("Beta Survival", r"Self test: (PASS|FAIL) (.*)", "Self test finished")]
groups = {g: [0, 0, []] for g, _, _ in PARTS}
done = {g: False for g, _, _ in PARTS}
skips = []
with open(log, encoding="utf-8", errors="replace") as f:
    for line in f:
        for g, pat, fin in PARTS:
            m = re.search(pat, line)
            if m:
                r = groups[g]
                if m.group(1) == "PASS": r[0] += 1
                else: r[1] += 1; r[2].append(m.group(2).strip())
            if fin in line: done[g] = True
        m = re.search(r"(BOTTEST|PACKTEST) (SKIP|WARN) (.*)", line)
        if m: skips.append(m.group(2) + " " + m.group(3).strip())

print("Log:", log)
bad = False
for g, (p, n, fails) in groups.items():
    if p + n == 0:
        print(f"{g}: not run")
        continue
    print(f"{g}: {p} passed, {n} failed" + ("" if done[g] else " (didn't finish)"))
    for x in fails: print("   FAIL", x)
    bad |= n > 0 or not done[g]
for x in skips[:12]: print("  ", x)
if len(skips) > 12: print(f"   ... and {len(skips) - 12} more skips and warnings")
sys.exit(1 if bad else 0)
