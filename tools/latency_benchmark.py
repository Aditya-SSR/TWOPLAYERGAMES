#!/usr/bin/env python3
"""Run the same Street Football touch workload on ADB test devices."""
import argparse
import csv
import io
import os
import re
import subprocess
import time
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

APP = "studio.touchline.football"
ADB = os.environ.get("ADB", "adb")


def adb(device, *args):
    for attempt in range(9):
        try:
            return subprocess.check_output([ADB, "-s", device, *args], stderr=subprocess.PIPE, timeout=30)
        except subprocess.CalledProcessError as exc:
            if attempt == 8 or not any(error in exc.stderr for error in (b"not found", b"device offline")):
                raise
            time.sleep(1)


def parallel(action, items):
    with ThreadPoolExecutor(max_workers=len(items)) as executor:
        return list(executor.map(action, items))


def ui(device):
    path = "/data/local/tmp/street-football-benchmark.xml"
    for _ in range(3):
        adb(device, "shell", "uiautomator", "dump", "--compressed", path)
        xml = adb(device, "exec-out", "cat", path)
        if xml.startswith(b"<?xml"):
            return list(ET.fromstring(xml).iter("node"))
        time.sleep(.3)
    raise RuntimeError(f"No UI hierarchy from {device}. Unlock the screen before benchmarking.")


def find(nodes, label):
    return next((node for node in nodes if node.get("text") == label), None)


def tap(device, node):
    x0, y0, x1, y1 = map(int, re.findall(r"\d+", node.get("bounds")))
    adb(device, "shell", "input", "tap", str((x0 + x1)//2), str((y0 + y1)//2))


def wait_node(device, label):
    for _ in range(5):
        node = find(ui(device), label)
        if node is not None:
            return node
    raise RuntimeError(f"Could not find {label} on device {device}")


def setup(device, label, apk):
    if apk:
        adb(device, "install", "-r", apk)
    adb(device, "shell", "input", "keyevent", "224")
    adb(device, "shell", "am", "start", "-S", "-W", "-f", "0x10008000", "-n", APP + "/.MainActivity",
        "--es", "latency_trace", label)
    adb(device, "shell", "run-as", APP, "rm", "-f", "cache/latency.csv")


def pair(host, guest):
    tap(host, wait_node(host, "90 s"))
    tap(host, wait_node(host, "Host nearby"))
    nodes = ui(host)
    pitch = next((n.get("text") for n in nodes if n.get("text", "").startswith("Pitch ")), None)
    if pitch is None:
        raise RuntimeError("The host lobby did not start. Check radio state and app permissions.")
    tap(guest, wait_node(guest, "Join nearby"))
    tap(guest, wait_node(guest, pitch))
    for _ in range(4):
        dialogs = parallel(ui, [host, guest])
        buttons = [find(nodes, "Code matches") for nodes in dialogs]
        if all(button is not None for button in buttons):
            break
    else:
        raise RuntimeError("Both pairing dialogs must be visible.")
    codes = [next((n.get("text").split("\n\n")[-1] for n in nodes
                   if n.get("text", "").startswith("Both phones")), None) for nodes in dialogs]
    if not codes[0] or codes[0] != codes[1]:
        raise RuntimeError("Pairing codes differ.")
    parallel(lambda entry: tap(*entry), list(zip([host, guest], buttons)))


def dimensions(device):
    width, height = re.findall(rb"(\d+)x(\d+)", adb(device, "shell", "wm", "size"))[-1]
    width, height = int(width), int(height)
    scale = min(width / 360, height / 720)

    def point(x, y):
        return (str(round((width - scale * 360) / 2 + x * scale)),
                str(round((height + scale * 720) / 2 - y * scale)))
    return point


def exercise(device, seconds, host_side):
    point = dimensions(device)
    def hold(x, y, duration):
        px, py = point(x, y)
        adb(device, "shell", "input", "swipe", px, py, px, py, str(duration))

    # One player approaches the ball while the other leaves the goal line.
    if host_side:
        hold(112, 60, 480)
    else:
        hold(78, 91, 392)
        hold(282, 60, 100)
    moves = ((110, 60), (78, 91), (48, 60), (78, 30))
    end = time.monotonic() + seconds
    step = 0
    while time.monotonic() < end:
        hold(*moves[step % len(moves)], 285)
        if step % 3 == 1:
            hold(282, 60, 190)
        step += 1


def export(device, output):
    adb(device, "shell", "input", "keyevent", "3")
    for _ in range(20):
        try:
            size = adb(device, "shell", "run-as", APP, "wc", "-c", "cache/latency.csv").split()
            payload = adb(device, "exec-out", "run-as", APP, "cat", "cache/latency.csv")
            if size and size[0].isdigit() and len(payload) == int(size[0]) and payload.endswith(b"\n"):
                traces = list(csv.DictReader(io.StringIO(payload.decode())))
                if len(traces) > 10:
                    output.write_bytes(payload)
                    return
        except subprocess.CalledProcessError:
            pass
        time.sleep(.25)
    raise RuntimeError("Could not export a complete latency.csv. Check the USB connection and that tracing was enabled.")


def run():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", required=True)
    parser.add_argument("--guest")
    parser.add_argument("--label", required=True)
    parser.add_argument("--apk", help="Optional path to the opt-in debug APK")
    parser.add_argument("--seconds", type=int, default=24)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    devices = [args.host] + ([args.guest] if args.guest else [])
    args.out.mkdir(parents=True, exist_ok=True)
    parallel(lambda device: setup(device, args.label, args.apk), devices)
    if args.guest:
        pair(args.host, args.guest)
    else:
        tap(args.host, wait_node(args.host, "90 s"))
        tap(args.host, wait_node(args.host, "Play on this phone"))
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline:
        if all(re.search(rb"topResumedActivity=.*MatchActivity",
                         adb(d, "shell", "dumpsys", "activity", "activities")) for d in devices):
            break
        time.sleep(.5)
    else:
        raise RuntimeError("The match did not open on every selected device.")
    time.sleep(3.6)
    parallel(lambda d: exercise(d, args.seconds, args.guest is not None and d == args.host), devices)
    for device, role in zip(devices, ["host" if args.guest else "local", "guest"]):
        path = args.out / f"{args.label}-{role}.csv"
        export(device, path)
        print(path, flush=True)


if __name__ == "__main__":
    try:
        run()
    except subprocess.CalledProcessError as exc:
        raise SystemExit(exc.stderr.decode(errors="replace").strip() or str(exc)) from exc
