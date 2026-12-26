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
# les services Google redemarrent parfois : l'appli doit rester ouverte
print(sh("root")); time.sleep(5); sh("wait-for-device")
sh("shell", "am", "force-stop", P); time.sleep(4); sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"); time.sleep(12)
before = sh("shell", "pidof", P).strip(); gms = sh("shell", "pidof", "com.google.android.gms.persistent").strip()
sh("logcat", "-b", "events", "-c"); print("arret des services Google", gms, sh("shell", "kill", "-9", *gms.split())); time.sleep(6)
after = sh("shell", "pidof", P).strip(); print("appli avant / apres :", before, after)
print("\n".join(l for l in sh("logcat", "-d", "-b", "events").splitlines() if re.search("am_(kill|proc_died)", l))[-2500:])
assert gms and before and before == after, "appli fermee avec les services Google"
crash = sh("logcat", "-d", "-b", "crash"); print("journal des plantages :", crash[-1500:])
assert not bad and P not in crash
print("Aucun plantage de l'appli.")
