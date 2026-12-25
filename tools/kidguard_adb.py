#!/usr/bin/env python3
"""Install and configure KidGuard (com.kidguard.tv) over adb.

Works with a phone or a TV box. Everything printed is ASCII on purpose: on Windows the .bat
wrappers run under the cp936 console code page, where UTF-8 output turns into mojibake.

Examples:
  python tools/kidguard_adb.py install --pin 4826 --limit com.example.video=30
  python tools/kidguard_adb.py configure --limit com.example.video=45
  python tools/kidguard_adb.py status
  python tools/kidguard_adb.py autostart      # only needed on TV boxes that ignore BOOT_COMPLETED
  python tools/kidguard_adb.py revive         # bring the guard back after the firmware force-stopped it

Device selection: with --host the script runs `adb connect <host>` (wireless debugging on
IP:5555); without it, the first device already listed by `adb devices` is used.
"""

import argparse
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)

PKG = "com.kidguard.tv"
CONFIG_ACTION = "com.kidguard.tv.CONFIGURE"

# The two system-role services used for optional reboot-proof autostart on stubborn TV firmwares.
A11Y_COMPONENT = PKG + "/" + PKG + ".KidGuardA11yService"
NLS_COMPONENT = PKG + "/" + PKG + ".KidGuardListenerService"

APK_CANDIDATES = [
    os.path.join(ROOT, "kidguard.apk"),
    os.path.join(ROOT, "app", "build", "outputs", "apk", "sideload", "release", "app-sideload-release.apk"),
    os.path.join(ROOT, "app", "build", "outputs", "apk", "play", "release", "app-play-release.apk"),
    os.path.join(ROOT, "app", "build", "outputs", "apk", "release", "app-release.apk"),
    os.path.join(ROOT, "app", "build", "outputs", "apk", "debug", "app-debug.apk"),
]


def out(msg=""):
    print(msg, flush=True)


def rule(title):
    out("")
    out("=== " + title + " ===")


def find_adb():
    found = shutil.which("adb")
    if found:
        return found
    candidates = []
    for env in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        base = os.environ.get(env)
        if base:
            candidates.append(os.path.join(base, "platform-tools", "adb.exe"))
            candidates.append(os.path.join(base, "platform-tools", "adb"))
    home = os.path.expanduser("~")
    candidates += [
        os.path.join(os.environ.get("LOCALAPPDATA", os.path.join(home, "AppData", "Local")),
                     "Android", "Sdk", "platform-tools", "adb.exe"),
        os.path.join(home, "Android", "Sdk", "platform-tools", "adb"),
        "/usr/local/bin/adb",
        "/usr/bin/adb",
    ]
    for path in candidates:
        if os.path.isfile(path):
            return path
    return None


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def ascii_temp_dir():
    """Old adb/aapt builds choke on non-ASCII paths, so stage the APK in an ASCII temp dir."""
    base = tempfile.gettempdir()
    if not base.isascii():
        base = r"C:\Windows\Temp" if sys.platform == "win32" else "/tmp"
    return tempfile.mkdtemp(prefix="kidguard_install_", dir=base)


class Device:
    def __init__(self, adb, host):
        self.adb = adb
        self.host = host
        self.serial = None

    def raw(self, args, timeout=90):
        try:
            p = subprocess.run(
                [self.adb] + args,
                capture_output=True,
                text=True,
                errors="replace",
                timeout=timeout,
            )
            return p.returncode, (p.stdout or "") + (p.stderr or "")
        except subprocess.TimeoutExpired:
            return 124, "TIMEOUT: " + " ".join(args)
        except OSError as e:
            return 1, str(e)

    def connect(self):
        if self.serial:
            return True
        if self.host:
            rc, text = self.raw(["connect", self.host], timeout=15)
            if not ("connected" in text.lower() or "already connected" in text.lower()):
                out("[!] adb connect failed: " + text.strip().replace("\n", " | "))
                return False
            serial = self.host
        else:
            rc, text = self.raw(["devices"], timeout=15)
            serials = []
            for line in (text or "").splitlines()[1:]:
                parts = line.split()
                if len(parts) >= 2 and parts[1] == "device":
                    serials.append(parts[0])
            if not serials:
                out("[!] no adb device found. Enable USB debugging / wireless debugging,")
                out("    or pass --host IP:5555 for a TV on the same network.")
                out("    adb said: " + text.strip().replace("\n", " | "))
                return False
            serial = serials[0]
        rc, text = self.raw(["-s", serial, "get-state"], timeout=15)
        if rc != 0 or "device" not in text.strip().lower():
            out("[!] device not ready: " + text.strip().replace("\n", " | "))
            return False
        self.serial = serial
        out("[ok] connected to " + serial)
        return True

    def shell(self, cmd, quiet=False):
        if not self.connect():
            return 1, ""
        rc, text = self.raw(["-s", self.serial, "shell", cmd])
        if not quiet:
            out("    $ " + cmd)
            if text.strip():
                out("      " + text.strip().replace("\n", "\n      ")[:1200])
        return rc, text

    def install(self, path):
        if not self.connect():
            return 1, ""
        rc, text = self.raw(["-s", self.serial, "install", "-r", path], timeout=180)
        out("    $ adb install -r " + os.path.basename(path))
        out("      " + text.strip().replace("\n", " | ")[:800])
        return rc, text

    def running(self):
        rc, text = self.shell("pidof " + PKG, quiet=True)
        if text.strip().isdigit():
            return True
        rc, text = self.shell("ps -A 2>/dev/null | grep " + PKG, quiet=True)
        if not text.strip():
            rc, text = self.shell("ps | grep " + PKG, quiet=True)
        return PKG in text


def find_apk(explicit):
    if explicit:
        if os.path.isfile(explicit):
            return os.path.abspath(explicit)
        out("[FAIL] APK not found: " + explicit)
        return None
    # Release APKs dropped next to this tools/ folder come first (newest 1.x, never the -play build:
    # the adb script's autostart role needs the sideload flavor).
    try:
        for name in sorted(os.listdir(ROOT), reverse=True):
            if name.startswith("kidguard-") and name.endswith(".apk") and "play" not in name:
                return os.path.join(ROOT, name)
    except OSError:
        pass
    for path in APK_CANDIDATES:
        if os.path.isfile(path):
            return path
    out("[FAIL] no APK found. Build one first:  ./gradlew :app:assembleSideloadRelease")
    out("       (or put kidguard.apk next to this tools/ folder)")
    return None


def apply_config(args):
    """Optional config.ini in the repo root, so a double-click on a .bat can carry PIN and limits."""
    path = os.path.join(ROOT, "config.ini")
    if not os.path.isfile(path):
        return
    pin, limits = None, []
    try:
        with open(path, "r", encoding="utf-8-sig") as f:
            for line in f:
                line = line.split("#", 1)[0].strip()
                if "=" not in line:
                    continue
                key, value = line.split("=", 1)
                key, value = key.strip().lower(), value.strip()
                if key == "pin":
                    pin = value
                elif key == "limit" and value:
                    limits.append(value)
    except OSError as e:
        out("[WARN] could not read config.ini: " + str(e))
        return
    if args.pin is None and pin:
        args.pin = pin
    if not args.limit and limits:
        args.limit = limits
    out("  config.ini loaded (pin=" + ("set" if args.pin else "not set") +
        ", limits=" + str(len(args.limit)) + ")")


def configure(dev, args):
    rule("Configure KidGuard")

    def broadcast(extra, label):
        cmd = ("am broadcast -a " + CONFIG_ACTION + " -n " + PKG + "/.ConfigReceiver " + extra)
        rc, text = dev.shell(cmd)
        if "Broadcast completed" not in text and rc != 0:
            out("  [!] " + label + " may not have been delivered")
        return rc, text

    if args.pin:
        if len(args.pin) != 4 or not args.pin.isdigit():
            out("[!] --pin must be exactly 4 digits, skipping")
        else:
            broadcast("--es op SET_PIN --es pin " + args.pin, "SET_PIN")
    else:
        out("[!] no --pin given: PIN stays at the factory default 1234. Change it before handing")
        out("    the device over:  --pin 4826, or on the device in the parent settings screen.")

    for item in args.limit or []:
        if "=" not in item:
            out("[!] bad --limit '" + item + "', expected pkg=minutes")
            continue
        pkg, minutes = item.rsplit("=", 1)
        if not minutes.isdigit():
            out("[!] bad minutes in '" + item + "', skipping")
            continue
        broadcast("--es op SET_LIMIT --es pkg " + pkg + " --ei minutes " + minutes,
                  "SET_LIMIT " + pkg)

    if not args.limit:
        out("  no --limit given: no app is restricted yet (limits are opt-in).")
        out("  add one with: --limit com.example.video=30")

    broadcast("--es op ENABLE", "ENABLE")
    broadcast("--es op START", "START")


def install(dev, args):
    rule("Install KidGuard")
    if not dev.connect():
        return 2
    apk = find_apk(args.apk)
    if not apk:
        return 1
    out("  APK    : " + apk + " (" + str(os.path.getsize(apk)) + " bytes)")
    out("  sha256 : " + sha256(apk))

    tmp = ascii_temp_dir()
    staged = os.path.join(tmp, "kidguard.apk")
    try:
        shutil.copy2(apk, staged)
        rc, text = dev.install(staged)
        if rc != 0 or "Success" not in text:
            out("[FAIL] install failed")
            return 1
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
        out("  temp staging dir removed")

    rule("Grant permissions")
    rc, text = dev.shell("appops set " + PKG + " GET_USAGE_STATS allow")
    if "Unknown operation" in text or "Error" in text or "no such" in text.lower():
        out("  old op name rejected, trying android:get_usage_stats")
        dev.shell("appops set " + PKG + " android:get_usage_stats allow")
    dev.shell("pm grant " + PKG + " android.permission.PACKAGE_USAGE_STATS", quiet=True)
    # Overlay permission (Android 10+): without it the block screen may be suppressed when a
    # full-screen app is in front. appops works on many ROMs; the in-app row remains the fallback.
    dev.shell("appops set " + PKG + " SYSTEM_ALERT_WINDOW allow", quiet=True)
    dev.shell("pm grant " + PKG + " android.permission.POST_NOTIFICATIONS", quiet=True)
    dev.shell("dumpsys deviceidle whitelist +" + PKG, quiet=True)
    dev.shell("appops get " + PKG)

    configure(dev, args)

    rule("Verify")
    dev.shell("dumpsys activity services | grep -i kidguard")
    out("")
    out("NEXT STEPS ON THE DEVICE")
    out("  1. Open the KidGuard app (PIN gate) and check the status rows at the top:")
    out("     usage access = on, and on Android 10+ overlay permission = on.")
    out("  2. Pick an app, choose a daily limit, change the PIN from 1234.")
    out("  3. Phones: allow autostart / unrestricted battery in the app details screen")
    out("     (row 'system autostart / battery' in the app) so the guard survives reboots.")
    out("  4. TV boxes that ignore BOOT_COMPLETED: run  kidguard_adb.py autostart  once.")
    return 0


def status(dev, args):
    rule("Device status: " + (dev.host or "first adb device"))
    if not dev.connect():
        return 2
    rc, text = dev.shell("getprop ro.build.version.release; getprop ro.product.model",
                         quiet=True)
    out("  firmware: " + text.strip().replace("\n", " | "))
    rc, t = dev.shell("pm path " + PKG, quiet=True)
    if t.strip().startswith("package:"):
        rc, vv = dev.shell("dumpsys package " + PKG + " | grep -m1 versionName", quiet=True)
        out("  " + PKG + ": installed " + vv.strip())
    else:
        out("  " + PKG + ": NOT installed")
    dev.shell("appops get " + PKG)
    dev.shell("settings get secure enabled_accessibility_services")
    dev.shell("dumpsys activity services | grep -i kidguard")
    dev.shell("dumpsys activity activities | grep -i mResumedActivity")
    out("  running: " + ("yes" if dev.running() else "NO"))
    return 0


def _append_setting(dev, key, component):
    """Add one component to a colon-separated Settings.Secure list, keeping what is already there.

    Append, never overwrite: the list may already hold other accessibility services or notification
    listeners, and replacing it would quietly turn them off.
    """
    rc, current = dev.shell("settings get secure " + key, quiet=True)
    current = (current or "").strip()
    if component in current.split(":"):
        return "already listed"
    if not current or current == "null":
        new = component
    else:
        new = current + ":" + component
    dev.shell("settings put secure " + key + " '" + new + "'")
    return "added"


def enable_autostart(dev):
    """Register the two services bound by the system after boot, for firmwares that withhold
    BOOT_COMPLETED from ordinary third-party apps (some TV boxes do; phones normally do not)."""
    a = _append_setting(dev, "enabled_accessibility_services", A11Y_COMPONENT)
    n = _append_setting(dev, "enabled_notification_listeners", NLS_COMPONENT)
    dev.shell("settings put secure accessibility_enabled 1", quiet=True)
    return a, n


def autostart(dev, args):
    rule("Enable extra boot autostart")
    if not dev.connect():
        return 2
    out("  Note: phones usually do not need this - BOOT_COMPLETED already wakes the guard.")
    out("  Enable it when the guard is not running after a reboot (some TV firmwares).")
    a, n = enable_autostart(dev)
    out("  accessibility service : " + a)
    out("  notification listener : " + n)
    time.sleep(6)
    running = dev.running()
    out("  guard process         : " + ("running" if running else "NOT running"))
    if not running:
        out("")
        out("  Binding did not start it yet. Open the app once on the device (or run 'revive').")
    return 0 if running else 1


def revive(dev, args):
    """Bring the guard back after a force-stop.

    A force-stop clears every alarm the app registered and puts it in the stopped state, so a
    broadcast cannot reach it - the way in is an Activity, which starts KidGuardService from
    onCreate. Limits and PIN live in SharedPreferences and are never lost.
    """
    rule("Revive KidGuard")
    if not dev.connect():
        return 2
    rc, text = dev.shell("am start -n " + PKG + "/.KidGuardSettingsActivity")
    time.sleep(3)
    # Leave the PIN gate so the device lands back on its home screen, not on a settings page.
    rc, text = dev.shell("input keyevent 3")
    time.sleep(2)
    running = dev.running()
    out("  after : " + ("running" if running else "STILL DOWN"))
    if running:
        out("")
        out("Guard is back. Limits and PIN were never lost - they live in SharedPreferences.")
    else:
        out("")
        out("[FAIL] still down. Run 'install' once, or open the app on the device.")
    return 0 if running else 1


def disable(dev, args):
    rule("Disable KidGuard")
    if not dev.connect():
        return 2
    dev.shell("am broadcast -a " + CONFIG_ACTION + " -n " + PKG + "/.ConfigReceiver --es op DISABLE")
    out("  Guard disabled; limits and counters are kept.")
    return 0


def main():
    p = argparse.ArgumentParser(description="Install and configure KidGuard over adb")
    p.add_argument("action", nargs="?", default="install",
                   choices=["install", "configure", "status", "autostart", "revive", "disable"],
                   help="install is the default (double-clicking the .bat)")
    p.add_argument("--host", default=None,
                   help="adb host for wireless debugging, e.g. 192.168.1.20:5555")
    p.add_argument("--adb", default=None, help="full path to adb / adb.exe")
    p.add_argument("--apk", default=None, help="path to kidguard.apk")
    p.add_argument("--pin", default=None, help="4-digit parent PIN")
    p.add_argument("--limit", action="append", default=[],
                   metavar="PKG=MINUTES", help="daily limit for one app, repeatable")
    args = p.parse_args()

    if args.action in ("install", "configure"):
        apply_config(args)
        if args.pin is not None and (len(args.pin) != 4 or not args.pin.isdigit()):
            out("[!] --pin must be exactly 4 digits")
            return 1

    adb = args.adb or find_adb()
    if not adb:
        out("[FAIL] adb not found. Install platform-tools or pass --adb /path/to/adb")
        return 1
    dev = Device(adb, args.host)
    return {
        "install": install,
        "configure": configure,
        "status": status,
        "autostart": autostart,
        "revive": revive,
        "disable": disable,
    }[args.action](dev, args)


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        out("interrupted")
        sys.exit(130)
