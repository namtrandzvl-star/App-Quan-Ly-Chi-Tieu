#!/usr/bin/env python3
"""Check that a signed Preview update keeps a sample ledger row and portable backup."""

import argparse
import re
import subprocess
from pathlib import Path

PACKAGE = "vn.namtran.chitieu.preview"
RUNNER = PACKAGE + ".test/vn.namtran.chitieu.RustSmokeInstrumentation"


def run(*args):
    return subprocess.run(
        [str(arg) for arg in args], check=True, capture_output=True,
        encoding="utf-8", errors="replace", timeout=180,
    ).stdout.strip()


def package_info(aapt, apk):
    badging = run(aapt, "dump", "badging", apk)
    version = re.search(r"^package: name='([^']+)' versionCode='(\d*)'", badging, re.M)
    abis = re.search(r"^native-code: (.+)$", badging, re.M)
    if not version:
        raise SystemExit(f"Cannot inspect APK {apk}")
    return version[1], (int(version[2]) if version[2] else None), set(re.findall(r"'([^']+)'", abis[1])) if abis else set()


def check(args):
    old_package, old_code, old_abis = package_info(args.aapt, args.previous)
    new_package, new_code, new_abis = package_info(args.aapt, args.current)
    test_package, _, _ = package_info(args.aapt, args.instrumentation)
    if old_package != PACKAGE or new_package != PACKAGE or test_package != PACKAGE + ".test":
        raise SystemExit("Only the Preview app and its instrumentation APK are accepted")
    if old_code is None or new_code is None or old_code >= new_code or args.abi not in old_abis & new_abis:
        raise SystemExit("Expected increasing version codes and compatible native libraries")

    def adb(*command):
        return run(args.adb, "-s", args.serial, *command)

    actual_abi = adb("shell", "getprop", "ro.product.cpu.abi")
    if actual_abi != args.abi:
        raise SystemExit(f"Expected native ABI {args.abi}, found {actual_abi}")

    def phase(name):
        result = adb("shell", "am", "instrument", "-w", "-e", "upgrade_phase", name, RUNNER)
        print(result)
        if f"Upgrade fixture {name}: PASS" not in result:
            raise RuntimeError(f"Instrumentation did not pass phase {name}")

    adb("install", "-r", args.previous)
    adb("install", "-r", "-t", args.instrumentation)
    try:
        phase("prepare")
        adb("install", "-r", args.current)
        phase("verify")
    except (subprocess.SubprocessError, RuntimeError):
        try:
            phase("cleanup")
        except (subprocess.SubprocessError, RuntimeError) as error:
            print(f"Fixture cleanup failed: {error}")
        raise

    print(f"Preview update {old_code} -> {new_code} passed on {actual_abi}.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True, help="Dedicated Preview test device serial")
    parser.add_argument("--abi", choices=("arm64-v8a", "x86_64"), default="arm64-v8a")
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("previous", type=Path)
    parser.add_argument("current", type=Path)
    parser.add_argument("instrumentation", type=Path)
    check(parser.parse_args())


if __name__ == "__main__":
    main()
