#!/usr/bin/env python3
"""Pair and connect `adb` to the phone over wireless debugging with a QR code, without mDNS.

Under WSL, `adb mdns services` never sees the phone, so `adb` can't find the pairing port on its own.
Instead: show a QR code (`--qr`), scan it on the phone ("Pair device with QR code"),
then this port-scans the phone while that dialog is open, tries `adb pair` on each open port,
and `adb connect`s to the other open port (the main Wireless debugging port).

Usage:
    scripts/adb-qr-pair.py --qr data/work/adb-pair-qr.png   # writes the QR and a fresh code
    scripts/adb-qr-pair.py --ip 192.168.1.161              # scans, pairs, connects
"""

import argparse
import asyncio
import secrets
import subprocess
import sys
from pathlib import Path

SERVICE_NAME = "ridelogger-pc"
CODE_FILE = Path("data/work/adb-pair-code")
PORTS = range(30000, 65536)


def write_qr(path: Path) -> None:
    code = f"{secrets.randbelow(900000) + 100000}"
    CODE_FILE.parent.mkdir(parents=True, exist_ok=True)
    CODE_FILE.write_text(code + "\n")
    payload = f"WIFI:T:ADB;S:{SERVICE_NAME};P:{code};;"
    subprocess.run(
        ["uvx", "--from", "qrcode[pil]", "qr", "--output", str(path), payload],
        check=True,
    )
    print(f"QR at {path}, code {code}")


async def probe(ip: str, port: int, sem: asyncio.Semaphore, out: list[int]) -> None:
    async with sem:
        try:
            _, writer = await asyncio.wait_for(asyncio.open_connection(ip, port), 1.5)
        except (TimeoutError, OSError):
            return
        out.append(port)
        writer.close()


async def scan(ip: str) -> list[int]:
    sem = asyncio.Semaphore(800)
    out: list[int] = []
    await asyncio.gather(*(probe(ip, p, sem, out) for p in PORTS))
    return sorted(out)


def adb(*args: str) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        ["adb", *args], check=False, capture_output=True, text=True, timeout=30
    )


def pair_and_connect(ip: str) -> int:
    code = CODE_FILE.read_text().strip()
    ports = asyncio.run(scan(ip))
    print(f"open ports on {ip}: {ports}")
    paired = None
    for port in ports:
        r = adb("pair", f"{ip}:{port}", code)
        print(f"pair {port}: {(r.stdout + r.stderr).strip()}")
        if "Successfully paired" in r.stdout:
            paired = port
            break
    if paired is None:
        print("no port paired; is the QR pairing dialog still open on the phone?")
        return 1
    for port in ports:
        if port == paired:
            continue
        r = adb("connect", f"{ip}:{port}")
        print(f"connect {port}: {(r.stdout + r.stderr).strip()}")
        if "connected to" in r.stdout:
            return 0
    # The pairing port closes after pairing; the connect port may need a rescan.
    for port in asyncio.run(scan(ip)):
        r = adb("connect", f"{ip}:{port}")
        print(f"connect {port}: {(r.stdout + r.stderr).strip()}")
        if "connected to" in r.stdout:
            return 0
    return 1


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument(
        "--qr", type=Path, help="write a pairing QR code PNG here, with a fresh code"
    )
    parser.add_argument("--ip", help="the phone's IP, to scan, pair, and connect")
    args = parser.parse_args()
    if args.qr:
        write_qr(args.qr)
    if args.ip:
        return pair_and_connect(args.ip)
    if not args.qr:
        parser.error("give --qr, --ip, or both")
    return 0


if __name__ == "__main__":
    sys.exit(main())
