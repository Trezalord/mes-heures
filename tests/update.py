"""Installe la version precedente et verifie qu'elle passe seule a la derniere page, sans perdre les heures."""
import json, re, subprocess, sys, time
P, old, new = "fr.trezium.mesheures", sys.argv[1], sys.argv[2]
def sh(*a):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=180)
    return (r.stdout + r.stderr).decode(errors="replace")
def wait(text, secs):
    for _ in range(secs):
        log = sh("logcat", "-d", "-s", "MesHeures")
        if text in log: print(log); return
        time.sleep(1)
    raise SystemExit("absent : " + text + "\n" + log)
def start():
    sh("logcat", "-c"); print(sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"))
def screen():
    sh("shell", "uiautomator", "dump", "/sdcard/u.xml"); x = sh("shell", "cat", "/sdcard/u.xml")
    if "isn't responding" in x and "Mes heures isn't" not in x:
        # message du telephone virtuel lui-meme : on le ferme en rouvrant l'appli
        sh("shell", "am", "force-stop", "com.google.android.apps.nexuslauncher"); time.sleep(3)
        sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"); time.sleep(3)
    return x
def expect(text, secs=40):
    end = time.time() + secs
    while time.time() < end:
        x = screen()
        if text in x: return True
        time.sleep(1)
    print(x[:2500]); return False
def tap(text):
    for _ in range(30):
        for n in re.findall(r"<node [^>]*>", screen()):
            if re.search(r'(text|content-desc)="%s"' % re.escape(text), n) and 'enabled="true"' in n:
                a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
                sh("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(2); return
        time.sleep(2)
    print(screen()[:3000]); print(sh("shell", "dumpsys", "window", "displays")[-1500:]); print(sh("logcat", "-d", "-b", "crash")[-3000:])
    raise SystemExit("introuvable : " + text)
for _ in range(60):
    if "1 received" in sh("shell", "ping", "-c", "1", "-W", "2", "github.com") or "1 packets transmitted" in sh("shell", "ping", "-c", "1", "github.com"): break
    time.sleep(2)
# le telephone virtuel, lent au demarrage, affiche parfois un message d'erreur de son propre systeme
sh("shell", "settings", "put", "global", "hide_error_dialogs", "1")
print(sh("install", "-r", "ancien.apk"))
start(); wait("ok page " + old, 60)
tap("J'arrive"); assert expect("Au travail depuis")
wait(f"page {new} prete", 90)
sh("shell", "am", "force-stop", P)
start(); wait("ok page " + new, 60); time.sleep(3)
assert expect("Au travail depuis")
# meme cle : le nouvel APK s'installe par-dessus et garde les heures
out = sh("install", "-r", "nouveau.apk"); print(out); assert "Success" in out
start(); wait("ok page " + new, 60); time.sleep(3)
if not expect("Au travail depuis", 15):
    # Android ferme l'appli remplacee, parfois juste apres notre ouverture : a distinguer d'un plantage
    print("\n".join(l for l in sh("logcat", "-d", "-b", "all").splitlines() if P in l and re.search("kill|Kill|died|Force|crash|FATAL|am_|wm_", l))[-6000:])
    print("Appli fermee pendant l'installation, on la rouvre.")
    time.sleep(5); start(); wait("ok page " + new, 60); time.sleep(8)
crash = sh("logcat", "-d", "-b", "crash"); assert P not in crash, crash
assert expect("Au travail depuis")
assert "ANR in " + P not in sh("logcat", "-d")
print("Mise a jour reussie, heures conservees.")
