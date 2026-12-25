"""Abre o APK em um Android emulado, monta um carrossel tocando na tela e guarda capturas e slides exportados.

Uso: python3 tools/teste_no_emulador.py app.apk pasta-de-saida
"""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path

APK, SAIDA = sys.argv[1], Path(sys.argv[2])
SAIDA.mkdir(parents=True, exist_ok=True)
FOTOS = Path("core/src/test/resources/fotos")
APP = "com.russo.tripti"


def adb(*a, bruto=False, ok=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=180)
    if r.returncode and not ok:
        raise RuntimeError(f"adb {a}: {r.stderr.decode()} {r.stdout.decode()}")
    return r.stdout if bruto else r.stdout.decode()


def captura(nome):
    (SAIDA / f"{nome}.png").write_bytes(adb("exec-out", "screencap", "-p", bruto=True))


def tela():
    for _ in range(6):
        x = adb("exec-out", "uiautomator", "dump", "/dev/tty", ok=True)
        m = re.search(r"<\?xml.*</hierarchy>", x, re.S)
        if m:
            return list(ET.fromstring(m[0]).iter("node"))
        time.sleep(1)
    return []


def achar(padrao, nos=None):
    for n in nos if nos is not None else tela():
        if re.search(padrao, n.get("text") or "") or re.search(padrao, n.get("content-desc") or ""):
            return n
    return None


def centro(n):
    a = list(map(int, re.findall(r"\d+", n.get("bounds"))))
    return (a[0] + a[2]) // 2, (a[1] + a[3]) // 2


def tocar(padrao, prazo=25, opcional=False):
    fim = time.time() + prazo
    while time.time() < fim:
        n = achar(padrao)
        if n is not None:
            adb("shell", "input", "tap", *map(str, centro(n)))
            time.sleep(1.2)
            return True
        time.sleep(1)
    if opcional:
        return False
    captura("erro")
    raise SystemExit(f"não achei '{padrao}'. Na tela: {[n.get('text') or n.get('content-desc') for n in tela() if n.get('text') or n.get('content-desc')]}")


def esperar(padrao, prazo=60):
    fim = time.time() + prazo
    while time.time() < fim:
        n = achar(padrao)
        if n is not None:
            return n
        time.sleep(1)
    captura("erro")
    raise SystemExit(f"não apareceu '{padrao}'")


def main():
    adb("install", "-r", APK)
    # a última enviada aparece primeiro no seletor
    for i, f in enumerate(("paisagem_6", "ilustracao_retrato", "ilustracao_panorama")):
        t = time.time() - 300 + 60 * i
        os.utime(FOTOS / f"{f}.jpg", (t, t))
        adb("push", str(FOTOS / f"{f}.jpg"), f"/sdcard/Pictures/{f}.jpg")
        adb("shell", "content", "call", "--method", "scan_file", "--uri", "content://media", "--arg", f"/sdcard/Pictures/{f}.jpg", ok=True)
        time.sleep(2)
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    time.sleep(2)
    captura("1-inicio")
    tocar("^Escolher fotos$")
    time.sleep(5)
    captura("2-seletor")
    nos = [n for n in tela() if re.search(r"(?i)^(photo|foto|image).*(taken|tirada|on )", n.get("content-desc") or "")]
    print("fotos no seletor:", [n.get("content-desc") for n in nos])
    if len(nos) < 3:
        raise SystemExit(f"o seletor não mostrou as fotos: {[(n.get('text'), n.get('content-desc')) for n in tela()]}")
    for n in nos[:3]:
        adb("shell", "input", "tap", *map(str, centro(n)))
        time.sleep(1)
    tocar(r"(?i)^(add|adicionar|done|concluído)( \(\d+\))?$")
    esperar("^Prévia$")
    time.sleep(3)
    captura("3-editor")
    tocar("Ocupar um slide a mais")
    tocar("Ocupar um slide a mais")
    captura("4-tres-slides")
    tocar("^Foto 2,")
    for i, e in enumerate(("Moldura", "Mínima", "Polaroid", "Visor")):
        tocar(f"^{e}$")
        captura(f"5-{i + 1}-{e.lower().replace('í', 'i')}")
    tocar("^Dados da câmera$")
    captura("6-dados")
    tocar("^(Cancelar|CANCELAR)$")
    tocar("^Foto 3,"); tocar("^Moldura$")
    tocar("^Foto 1,"); tocar("^Prévia$")
    captura("7-previa")
    for _ in range(3):
        adb("shell", "input", "swipe", "900", "1000", "150", "1000", "120")
        time.sleep(1)
    captura("8-previa-passou")
    tocar("^Voltar a editar$")
    t = time.time()
    tocar("^Exportar$")
    if achar("^Vai perder nitidez$") is not None:
        captura("9-aviso")
        tocar("(?i)^exportar assim$")
    esperar("slides na galeria")
    print(f"exportação terminou em até {time.time() - t:.0f} s")
    captura("10-pronto")
    tocar("(?i)^fechar$")
    # fecha de verdade e reabre: o rascunho e o acesso às fotos precisam sobreviver
    adb("shell", "input", "keyevent", "KEYCODE_HOME"); time.sleep(1)
    adb("shell", "am", "kill", APP); time.sleep(1)
    adb("shell", "am", "force-stop", APP)
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    esperar("^Prévia$"); time.sleep(3)
    captura("11-reaberto")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "slides"))
    log = adb("logcat", "-d")
    (SAIDA / "logcat.txt").write_text(log)
    if re.search(rf"FATAL EXCEPTION[\s\S]{{0,400}}{APP}", log):
        raise SystemExit("o app fechou sozinho; veja logcat.txt")
    l = sorted((SAIDA / "slides").rglob("*.jpg"))
    print("slides:", [p.name for p in l])
    assert len(l) == 5, "eram esperados 5 slides"
    for p in l:
        b = p.read_bytes(); i = b.index(b"\xff\xc0")
        h, w = int.from_bytes(b[i + 5:i + 7], "big"), int.from_bytes(b[i + 7:i + 9], "big")
        assert (w, h) == (1080, 1440), f"{p.name}: {w} x {h}"
    print("tudo certo")


if __name__ == "__main__":
    try:
        main()
    finally:
        (SAIDA / "logcat.txt").write_text(adb("logcat", "-d", ok=True))
