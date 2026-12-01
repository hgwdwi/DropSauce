#!/usr/bin/env python3
"""Local opt-in Android cold-start/PSS baseline. No install, reset, root or data deletion."""
import argparse
import json
import math
import re
import statistics
import subprocess
import time
from pathlib import Path

PACKAGE = "io.github.hgwdwi.tsubakireader.preview"

def canonical_activity(value):
    package, sep, name = value.partition("/")
    if not sep or not package or not name:
        raise ValueError("Invalid activity")
    return package + "/" + (package + name if name.startswith(".") else name)

def parse_start(output):
    fields = dict(re.findall(r"(?m)^\s*(Status|LaunchState|Activity|TotalTime|WaitTime):\s*(.*?)\s*$", output))
    if fields.get("Status") != "ok" or not fields.get("Activity"):
        raise ValueError("Activity launch not confirmed")
    if fields.get("LaunchState", "COLD") != "COLD":
        raise ValueError("Unexpected non-cold launch")
    if not fields.get("TotalTime", "").isdigit() or not fields.get("WaitTime", "").isdigit():
        raise ValueError("Missing startup timing")
    if int(fields["TotalTime"]) <= 0 or int(fields["WaitTime"]) <= 0:
        raise ValueError("Invalid startup timing")
    return fields["Activity"], int(fields["TotalTime"]), int(fields["WaitTime"]), fields.get("LaunchState")

def parse_pss(output):
    match = re.search(r"\bTOTAL PSS:\s*(\d+)\b", output)
    if not match:
        match = re.search(r"(?m)^\s*TOTAL\s+(\d+)\s+", output)
    if not match or int(match[1]) <= 0:
        raise ValueError("Missing total PSS")
    return int(match[1])

def summarize(values):
    ordered = sorted(values)
    return {"min": ordered[0], "median": statistics.median(ordered),
            "p90_nearest_rank": ordered[math.ceil(len(ordered) * 0.9) - 1],
            "max": ordered[-1], "n": len(ordered)}

def self_test():
    assert parse_start("Status: ok\nLaunchState: COLD\nActivity: a/.Main\nTotalTime: 350\nWaitTime: 365\n") == ("a/.Main", 350, 365, "COLD")
    assert canonical_activity("a/.Main") == canonical_activity("a/a.Main")
    assert parse_pss("TOTAL PSS: 12345 TOTAL RSS: 20000") == 12345
    assert parse_pss("  TOTAL    54321  100  200\n") == 54321
    assert summarize([5, 1, 3, 2, 4]) == {"min": 1, "median": 3, "p90_nearest_rank": 5, "max": 5, "n": 5}
    for output in ("Status: timeout", "Status: ok\nLaunchState: HOT\nActivity: a/.Main\nTotalTime: 1\nWaitTime: 2"):
        try:
            parse_start(output)
        except ValueError:
            pass
        else:
            raise AssertionError("Invalid start accepted")
    print("PASS: parser and summary fixtures (no device measurement)")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--serial")
    parser.add_argument("--package", default=PACKAGE)
    parser.add_argument("--commit", help="Installed candidate SHA, supplied by operator")
    parser.add_argument("--trials", type=int, default=10)
    parser.add_argument("--settle", type=float, default=3.0)
    parser.add_argument("--out", type=Path, default=Path("build/rc18-device-baseline.json"))
    parser.add_argument("--allow-force-stop", action="store_true", help="Explicit consent to stop the selected app repeatedly")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if not args.allow_force_stop:
        parser.error("Finish current reading and sync first; --allow-force-stop is required.")
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+", args.package):
        parser.error("Invalid application ID")
    if not args.commit or not re.fullmatch(r"[0-9a-fA-F]{40}", args.commit):
        parser.error("--commit must be the installed build's full SHA (operator supplied)")
    if not (3 <= args.trials <= 30 and 1 <= args.settle <= 30):
        parser.error("Use 3–30 trials and 1–30 seconds settling")
    base = [args.adb] + (["-s", args.serial] if args.serial else [])
    def adb(*command, check=True):
        result = subprocess.run(base + list(command), capture_output=True, text=True, timeout=90)
        if check and result.returncode:
            raise RuntimeError("ADB command failed: " + command[0])
        return result.stdout.strip(), result.returncode

    state, _ = adb("get-state")
    if state != "device":
        raise RuntimeError("Exactly one authorized device must be selected")
    sdk, _ = adb("shell", "getprop", "ro.build.version.sdk")
    resolved, _ = adb("shell", "cmd", "package", "resolve-activity", "--brief",
                      "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", args.package)
    component = resolved.splitlines()[-1] if resolved else ""
    if not re.fullmatch(re.escape(args.package) + r"/[A-Za-z0-9_.$]+", component):
        raise RuntimeError("Selected app launcher not found")
    report = {"schema": 1, "commit_operator_supplied": args.commit.lower(), "package": args.package,
              "android_sdk": sdk, "settle_seconds": args.settle,
              "method": "force-stop + am start -W; PSS of main process after settle",
              "trials": [], "errors": []}
    try:
        for trial in range(1, args.trials + 1):
            adb("shell", "am", "force-stop", args.package)
            time.sleep(0.5)
            pid, _ = adb("shell", "pidof", args.package, check=False)
            if pid:
                raise RuntimeError("App process remains after force-stop")
            output, _ = adb("shell", "am", "start", "-W", "-n", component)
            activity, total, wait, launch_state = parse_start(output)
            if canonical_activity(activity) != canonical_activity(component):
                raise RuntimeError("Unexpected launched activity")
            time.sleep(args.settle)
            running_pid, _ = adb("shell", "pidof", args.package)
            if not re.fullmatch(r"\d+", running_pid):
                raise RuntimeError("Expected a single main process after launch")
            memory, _ = adb("shell", "dumpsys", "meminfo", running_pid)
            pss = parse_pss(memory)
            current_pid, _ = adb("shell", "pidof", args.package)
            if current_pid != running_pid:
                raise RuntimeError("Process changed during memory sampling")
            report["trials"].append({"trial": trial, "total_ms": total, "wait_ms": wait,
                                     "pss_kib": pss, "launch_state": launch_state})
            print(f"Trial {trial}/{args.trials}: {total} ms, {pss} KiB PSS")
    except (ValueError, RuntimeError, subprocess.TimeoutExpired) as error:
        report["errors"].append(str(error))
    report["complete"] = len(report["trials"]) == args.trials and not report["errors"]
    if report["complete"]:
        report["summary"] = {key: summarize([r[key] for r in report["trials"]])
                             for key in ("total_ms", "wait_ms", "pss_kib")}
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(args.out)
    raise SystemExit(0 if report["complete"] else 1)

if __name__ == "__main__":
    main()
