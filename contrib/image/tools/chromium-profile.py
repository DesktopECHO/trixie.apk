#!/usr/bin/python3
"""chromium-profile.py FOLDER

Makes the Chromium profile a new user starts with, in which uBlock Origin
Lite is installed already: FOLDER is for /etc/skel/.config/chromium.

Run it as a user (not root) in a container that has the image's Chromium, its
policy (/etc/chromium/policies/managed/trixie.json) and a network. Chromium
starts without a window in a new profile, installs the extension from the
Chrome Web Store as the policy says, and is closed once the extension has set
itself up. Of that profile FOLDER gets only what belongs to the extension,
with the settings of /etc/chromium/master_preferences: nothing of the device,
no history, cache or identifiers. The files are the same for arm64 and armhf.
"""
import json, os, shutil, subprocess, sys, tempfile, time

EXT = "ddkjiahejlhfcafbddmgiahcphecmpfh"
MASTER = "/etc/chromium/master_preferences"
# The extension's files, its content scripts, and its own storage.
PARTS = ("Extensions", "DNR Extension Rules", "Extension Scripts",
         "Extension Rules", "Extension State", "Local Extension Settings")
# What ties the extension to the profile it was installed in: its worker is
# registered anew in the user's.
WORKER = ("service_worker_registration_info", "has_started_service_worker",
          "serviceworkerevents")


class Chromium:
    """Chromium without a window, spoken to over --remote-debugging-pipe."""

    def __init__(self, profile, *args):
        to_r, self.to = os.pipe()
        self.back, back_w = os.pipe()

        def fds():
            a, b = os.dup(to_r), os.dup(back_w)
            os.dup2(a, 3)
            os.dup2(b, 4)
        self.proc = subprocess.Popen(
            ["chromium", "--headless=new", "--remote-debugging-pipe",
             "--user-data-dir=" + profile, "--no-first-run", *args],
            stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL, preexec_fn=fds, close_fds=False)
        os.close(to_r)
        os.close(back_w)
        self.buf, self.n = b"", 0

    def call(self, method, session=None, **params):
        self.n += 1
        message = {"id": self.n, "method": method, "params": params}
        if session:
            message["sessionId"] = session
        os.write(self.to, json.dumps(message).encode() + b"\0")
        while True:
            while b"\0" not in self.buf:
                data = os.read(self.back, 65536)
                if not data:
                    raise EOFError("Chromium closed")
                self.buf += data
            one, self.buf = self.buf.split(b"\0", 1)
            one = json.loads(one)
            if one.get("id") == self.n:
                if "error" in one:
                    raise RuntimeError(one["error"])
                return one["result"]

    def worker(self):
        for target in self.call("Target.getTargets")["targetInfos"]:
            if target["type"] == "service_worker" and EXT in target["url"]:
                return self.call("Target.attachToTarget", flatten=True,
                                 targetId=target["targetId"])["sessionId"]

    def eval(self, session, code):
        answer = self.call("Runtime.evaluate", session, expression=code,
                           awaitPromise=True, returnByValue=True)
        return answer["result"].get("value")

    def close(self):
        self.call("Browser.close")
        self.proc.wait(60)


READY = """(async () => JSON.stringify([
    (await chrome.scripting.getRegisteredContentScripts()).map(s => s.id).sort(),
    await chrome.declarativeNetRequest.getEnabledRulesets()]))()"""


def install(profile):
    chromium = Chromium(profile)
    was, end = None, time.time() + 300
    while time.time() < end:
        time.sleep(5)
        session = chromium.worker()
        now = session and chromium.eval(session, READY)
        # Set up: it has rules and scripts, and they are what they were.
        if now and now == was and all(json.loads(now)):
            chromium.close()
            return json.loads(now)
        was = now
    chromium.proc.kill()
    sys.exit("The extension was not installed in 5 minutes.")


def main():
    if len(sys.argv) != 2 or os.getuid() == 0:
        sys.exit(__doc__)
    out = sys.argv[1]
    if os.path.exists(out):
        sys.exit(out + " is there already.")
    os.umask(0o077)
    work = tempfile.mkdtemp(prefix="chromium-profile.")
    try:
        scripts, rules = install(work)
        default = os.path.join(work, "Default")
        os.makedirs(os.path.join(out, "Default"))
        for part in PARTS:
            source = os.path.join(default, part)
            if os.path.isdir(source):
                shutil.copytree(source, os.path.join(out, "Default", part),
                                ignore=shutil.ignore_patterns("LOCK", "LOG", "LOG.old", "Temp"))
        entry = None
        for name in ("Preferences", "Secure Preferences"):
            try:
                with open(os.path.join(default, name)) as f:
                    entry = entry or json.load(f)["extensions"]["settings"].get(EXT)
            except (FileNotFoundError, KeyError):
                pass
        for key in WORKER:
            entry.pop(key, None)
        with open(MASTER) as f:
            prefs = json.load(f)
        prefs.pop("distribution", None)
        prefs.setdefault("extensions", {})["settings"] = {EXT: entry}
        with open(os.path.join(out, "Default", "Preferences"), "w") as f:
            json.dump(prefs, f, separators=(",", ":"))
        # With this file Chromium does not make the profile anew from
        # master_preferences at its first start.
        open(os.path.join(out, "First Run"), "w").close()
        print("uBlock Origin Lite", entry["manifest"]["version"] if "manifest" in entry
              else entry["path"], "rules:", " ".join(rules), "scripts:", " ".join(scripts))
    finally:
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    main()
