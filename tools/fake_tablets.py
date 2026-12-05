#!/usr/bin/env python3
"""Fake partEB devices for testing the LAN group from a laptop on the same Wi-Fi.

    python3 tools/fake_tablets.py                   # 3 devices: answer hellos, keep alive, acknowledge
    python3 tools/fake_tablets.py -n 20             # 20 devices
    python3 tools/fake_tablets.py --chef --send ymca --after 5   # one of them is chef and sends a song
    python3 tools/fake_tablets.py --listen          # only print what goes by

Protocol (see android/.../model/Group.kt): JSON over UDP broadcast, port 47319.
"""
import argparse
import json
import random
import socket
import time
import uuid

PORT = 47319
INSTRUMENTS = ["Trompette", "Trombone", "Souba", "Clarinette", "Saxophone alto", "Caisse claire"]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("-n", type=int, default=3, help="number of fake devices")
    ap.add_argument("--chef", action="store_true", help="the first fake device is a chef")
    ap.add_argument("--send", help="song id the chef sends")
    ap.add_argument("--after", type=float, default=5, help="seconds before sending")
    ap.add_argument("--listen", action="store_true", help="no fake device, print messages only")
    ap.add_argument("--broadcast", default="255.255.255.255")
    ap.add_argument("--relay", help="announce this local library address (as a device updating from a phone)")
    a = ap.parse_args()

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    sock.bind(("", PORT))
    sock.settimeout(0.2)

    devs = [] if a.listen else [{
        "id": str(uuid.uuid4()), "name": f"Faux {i + 1}", "instrument": INSTRUMENTS[i % len(INSTRUMENTS)],
        "chef": a.chef and i == 0,
    } for i in range(a.n)]
    mine = {d["id"] for d in devs}

    def status(d, t="status", **extra):
        m = {"v": 1, "t": t, "from": d["id"], "name": d["name"], "instrument": d["instrument"], "chef": d["chef"]}
        if a.relay:
            m["relay"] = a.relay
        m.update(extra)
        return m

    known = {}  # device id -> ip

    def send(m, to=None):
        # To all: broadcast, and directly to each known device (Wi-Fi broadcasts get lost), like the app.
        for ip in [to] if to else [a.broadcast, *set(known.values())]:
            sock.sendto(json.dumps(m).encode(), (ip, PORT))

    for d in devs:
        send(status(d, "hello"))
    start = time.time()
    next_keepalive = start + 30
    pending = None  # [mid, message, acked set, tries, next send time]
    while True:
        now = time.time()
        if devs and now >= next_keepalive:
            for d in devs:
                send(status(d))
            next_keepalive = now + 30
        if a.send and devs and devs[0]["chef"] and pending is None and now - start >= a.after:
            mid = str(uuid.uuid4())
            msg = {"v": 1, "t": "song", "from": devs[0]["id"], "name": devs[0]["name"], "song": a.send, "mid": mid}
            pending = [mid, msg, set(), 0, now]
            print(f"--> chef sends song {a.send}")
        if pending and pending[3] < 8 and now >= pending[4]:
            if pending[3] > 0 and pending[2]:
                pending[3] = 8   # acknowledged: stop repeating
            else:
                send(pending[1])
                pending[3] += 1
                pending[4] = now + 0.7
            if pending[3] == 8:
                print(f"    acknowledged by {len(pending[2])} device(s)")
        try:
            data, (ip, _) = sock.recvfrom(4096)
        except socket.timeout:
            continue
        try:
            m = json.loads(data)
        except ValueError:
            continue
        if m.get("from") in mine:
            continue
        t = m.get("t")
        new = m.get("from") not in known
        known[m.get("from")] = ip
        brief = {k: v for k, v in m.items() if k not in ("v", "from") and v not in (None, "", False, 0)}
        print(f"{time.strftime('%H:%M:%S')} {ip:15} {t:7} {brief}")
        if t == "hello" or (t == "status" and new):
            for d in devs:
                time.sleep(random.uniform(0, 0.02))
                send(status(d), ip)
        elif t in ("song", "setlist"):
            for d in devs:
                send({"v": 1, "t": "ack", "from": d["id"], "mid": m.get("mid")}, ip)
        elif t == "ack" and pending and m.get("mid") == pending[0]:
            pending[2].add(m["from"])


if __name__ == "__main__":
    main()
