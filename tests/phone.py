"""Essaie l'APK dans un telephone Android virtuel : pointage, redemarrage sans reseau, export Excel."""
import re, subprocess, time, json, os
P = "fr.trezium.mesheures"
def sh(*a, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    return r.stdout if raw else (r.stdout + r.stderr).decode(errors="replace")
os.makedirs("shots", exist_ok=True)
def shot(n): open(f"shots/{n}.png", "wb").write(sh("exec-out", "screencap", "-p", raw=True))
def ui():
    sh("shell", "uiautomator", "dump", "/sdcard/u.xml"); return sh("shell", "cat", "/sdcard/u.xml")
def tap(text, wait=60):
    end = time.time() + wait
    while time.time() < end:
        for n in re.findall(r"<node [^>]*>", ui()):
            if re.search(r'(text|content-desc)="%s"' % re.escape(text), n) and 'enabled="true"' in n:
                a, b, c, d = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
                if c > a and d > b:
                    sh("shell", "input", "tap", str((a + c) // 2), str((b + d) // 2)); time.sleep(2); return
        time.sleep(2)
    shot("echec"); raise SystemExit("introuvable : " + text + "\n" + ui()[:4000])
def start():
    sh("logcat", "-c"); print(sh("shell", "am", "start", "-W", "-n", P + "/.MainActivity"))
    for _ in range(60):
        if "ok page" in sh("logcat", "-d", "-s", "MesHeures"): time.sleep(2); return
        time.sleep(1)
    shot("echec"); print(sh("logcat", "-d", "-t", "300")); raise SystemExit("la page n'a pas demarre")
def data(): return json.loads(sh("shell", "run-as", P, "cat", "files/heures.json"))
def slots(): return [s for k, m in data().items() if k != "cfg" for d in m["days"].values() for s in d["s"]]

print(sh("install", "-r", os.environ["APK"]))
sh("shell", "svc", "wifi", "disable"); sh("shell", "svc", "data", "disable")
start(); shot("1-accueil")
tap("J'arrive"); shot("2-arrivee"); assert len(slots()) == 1 and not slots()[0]["f"], data()
sh("shell", "am", "force-stop", P); start(); shot("3-redemarrage")
tap("Je pars"); assert slots()[0]["f"], data()
tap("Mois"); shot("4-mois")
tap("Sortir le mois en Excel"); time.sleep(4); shot("5-partage")
names = sh("shell", "ls", "/sdcard/Download"); print(names); assert ".xlsx" in names, names
sh("shell", "input", "keyevent", "BACK"); time.sleep(2)
tap("Réglages"); shot("6-reglages")
sh("logcat", "-c"); sh("shell", "svc", "wifi", "enable"); sh("shell", "svc", "data", "enable")
for _ in range(90):
    if "verification faite" in sh("logcat", "-d", "-s", "MesHeures"): break
    time.sleep(1)
else: raise SystemExit("mise a jour non cherchee au retour du reseau\n" + sh("logcat", "-d", "-s", "MesHeures"))
crash = sh("logcat", "-d", "-b", "crash"); assert P not in crash, crash
print("Tout est bon.")
