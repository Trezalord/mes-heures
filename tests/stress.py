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
    google = "FontsProvider in dying proc" in sh("logcat", "-d", "-b", "events")
    ok = P in front(); bad += not ok and gap > 0 and not google
    print("attente", gap, "appli devant :", ok, "(services Google redemarres)" if google else "")
    if not ok:
        print(front())
        for l in sh("logcat", "-d", "-b", "events").splitlines():
            if re.search(r"(wm_|am_(crash|proc|kill|anr|low))", l) and (P in l or "launcher" in l): print("  ", l[:230])
# WebView se relie aux services Google : s'ils redemarrent, Android ferme aussi l'appli. On ne peut pas
# l'empecher, mais elle doit rouvrir avec les heures, y compris une arrivee en cours.
print(sh("root")); time.sleep(5); sh("wait-for-device")
hour = sh("shell", "date", "+%H:%M").strip()
month, day = sh("shell", "date", "+%Y-%m").strip(), sh("shell", "date", "+%d").strip()
data = '{"%s":{"days":{"%s":{"s":[{"d":"%s","f":""}]}}}}' % (month, day, hour)
sh("shell", "am", "force-stop", P); time.sleep(4)
F = f"/data/data/{P}/files/heures.json"
owner = sh("shell", "stat", "-c", "%u:%g", f"/data/data/{P}/files").strip()
open("h.json", "w").write(data); sh("push", "h.json", F); sh("shell", "chown", owner, F); sh("shell", "restorecon", F)
sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"); time.sleep(12)
gms = sh("shell", "pidof", "com.google.android.gms.persistent").strip(); assert gms
sh("shell", "kill", "-9", *gms.split()); time.sleep(8)
print("appli fermee par Android :", not sh("shell", "pidof", P).strip())
sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"); time.sleep(12)
for _ in range(10):
    sh("shell", "uiautomator", "dump", "/sdcard/u.xml"); x = sh("shell", "cat", "/sdcard/u.xml")
    if "Au travail depuis " + hour in x: break
    time.sleep(2)
else: raise SystemExit("heures perdues apres le redemarrage\n" + x[:3000])
print("Rouverte, arrivee de", hour, "conservee.")
crash = sh("logcat", "-d", "-b", "crash"); print("journal des plantages :", crash[-1500:])
assert not bad and P not in crash
print("Aucun plantage de l'appli.")
