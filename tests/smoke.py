"""Joue une journee dans la page, comme dans l'APK, avant toute mise en ligne."""
import base64, io, json, sys
from openpyxl import load_workbook
from playwright.sync_api import sync_playwright

PAGE = open(sys.argv[1], encoding="utf-8").read()
SEED = {"cfg": {"mode": "fixe", "week": 35}, "2027-01": {"pay": 151.67, "days": {
    f"{d:02d}": {"s": [{"d": "08:00", "f": "12:00"}, {"d": "13:00", "f": "18:30" if d == 12 else "16:00"}], "a": 0, "n": ""}
    for d in range(1, 32) if (d + 3) % 7 < 5}}}
MOCK = """const K='t';window.oks=0;window.files=[];window.texts=[];window.Android={ok(){oks++},load(){return sessionStorage[K]||''},
save(j){sessionStorage[K]=j;return true},file(n,m,b){files.push([n,m,b]);return'telechargements'},text(t){texts.push(t)},
info(){return'{"page":7}'},apkReady(){return true},update(){}}"""
with sync_playwright() as p:
    b = p.chromium.launch()
    c = b.new_context(viewport={"width": 390, "height": 800}, locale="fr-FR", timezone_id="Europe/Paris")
    g = c.new_page()
    errors = []
    g.on("pageerror", lambda e: errors.append(str(e)))
    c.route("**/*", lambda r: r.fulfill(body=PAGE, content_type="text/html") if "appassets" in r.request.url else r.abort())
    g.add_init_script(MOCK)
    url = "https://appassets.androidplatform.net/index.html"
    g.goto(url)
    assert g.evaluate("oks") == 1 and g.is_visible("#maj")
    g.click("#in"); assert "Au travail" in g.inner_text("#state")
    g.reload(); assert "Au travail" in g.inner_text("#state")
    g.click("#go"); assert g.is_enabled("#in")
    g.evaluate("j=>sessionStorage.t=j", json.dumps(SEED)); g.reload()
    g.click("[data-v=mois]")
    for _ in range(600):
        m = g.inner_text("#mname")
        if m == "Janvier 2027": break
        g.click("#prev" if int(m[-4:]) >= 2027 else "#next")
    assert g.inner_text("#big").startswith("149 h 30"), g.inner_text("#big")
    assert g.inner_text("#res") == "Il manque 2 h 30"
    g.click("#xls"); g.wait_for_function("files.length")
    ws = load_workbook(io.BytesIO(base64.b64decode(g.evaluate("files[0][2]")))).active
    assert ws["A1"].value == "Heures de travail, Janvier 2027"
    g.click("[data-v=reg]"); g.click("#bug")
    assert "08:00" not in g.evaluate("texts[0]")
    assert g.evaluate("retour()") and not g.evaluate("retour()")
    g.evaluate("sessionStorage.t='{casse'"); g.reload()
    assert g.is_disabled("#in") and g.evaluate("oks") == 1 and g.evaluate("sessionStorage.t") == "{casse"
    assert not errors, errors
    print("Tout est bon.")
