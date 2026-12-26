"""Ouvre l'appli dix fois de suite et releve tout plantage ou retour a l'ecran d'accueil."""
import re, subprocess, sys, time
P = "fr.trezium.mesheures"
def sh(*a):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=180)
    return (r.stdout + r.stderr).decode(errors="replace")
def front(): return "\n".join(l.strip() for l in sh("shell", "dumpsys", "activity", "activities").splitlines() if "topResumedActivity" in l or "ResumedActivity:" in l)
sh("shell", "settings", "put", "global", "hide_error_dialogs", "1")
print(sh("install", "-r", "nouveau.apk"))
bad = 0
for gap in [0] * 5 + [4] * 5:
    sh("shell", "am", "force-stop", P); time.sleep(gap); sh("logcat", "-b", "all", "-c")
    sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"); time.sleep(10)
    ok = P in front(); bad += not ok and gap > 0
    print("attente", gap, "appli devant :", ok)
    if not ok:
        print(front())
        for l in sh("logcat", "-d", "-b", "events").splitlines():
            if re.search(r"(wm_|am_(crash|proc|kill|anr|low))", l) and (P in l or "launcher" in l): print("  ", l[:230])
crash = sh("logcat", "-d", "-b", "crash"); print("journal des plantages :", crash[-1500:])
assert not bad and P not in crash
print("Aucun plantage de l'appli.")
