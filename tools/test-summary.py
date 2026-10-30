#!/usr/bin/env python3
"""Summarize a full test run from Minecraft's log.

Usage: python tools/test-summary.py [path/to/latest.log]
Default: .minecraft/logs/latest.log next to this repo's MultiMC instance, or ./logs/latest.log.
Reads the Tekkit Bots test (BOTTEST PASS/FAIL) and the Beta Survival self test (Self test: PASS/FAIL),
prints every failure and a total, and exits 1 if anything failed or a test didn't finish.
"""
import os, re, sys

def find_log():
    for p in sys.argv[1:2] + [
        os.path.expanduser(r"~/AppData/Roaming/MultiMC/instances/TekkitSMP/.minecraft/logs/latest.log"),
        r"C:\MultiMC\instances\TekkitSMP\.minecraft\logs\latest.log",
        "logs/latest.log", ".minecraft/logs/latest.log"]:
        if p and os.path.isfile(p):
            return p
    sys.exit("No log found: pass the path to latest.log")

log = find_log()
groups = {"Bots": [0, 0, []], "Beta Survival": [0, 0, []]}
done = {"Bots": False, "Beta Survival": False}
with open(log, encoding="utf-8", errors="replace") as f:
    for line in f:
        m = re.search(r"BOTTEST (PASS|FAIL) (.*)", line)
        g = "Bots"
        if not m:
            m = re.search(r"Self test: (PASS|FAIL) (.*)", line)
            g = "Beta Survival"
        if m:
            r = groups[g]
            if m.group(1) == "PASS": r[0] += 1
            else: r[1] += 1; r[2].append(m.group(2).strip())
        if "BOTTEST Done" in line: done["Bots"] = True
        if "Self test finished" in line: done["Beta Survival"] = True

print("Log:", log)
bad = False
for g, (p, n, fails) in groups.items():
    if p + n == 0:
        print(f"{g}: not run")
        continue
    print(f"{g}: {p} passed, {n} failed" + ("" if done[g] else " (didn't finish)"))
    for x in fails: print("   FAIL", x)
    bad |= n > 0 or not done[g]
sys.exit(1 if bad else 0)
