"""Abre o APK em um Android emulado, monta um carrossel tocando na tela e guarda capturas e slides exportados.

Uso:
  python3 tools/teste_no_emulador.py app.apk pasta-de-saida
  python3 tools/teste_no_emulador.py --atualizar antigo-outra-chave.apk antigo-chave-certa.apk atual-chave-certa.apk pasta-de-saida
"""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path

SAIDA = Path(sys.argv[-1])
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


def selecionada():
    return next((n.get("content-desc") for n in tela() if n.get("selected") == "true" and (n.get("content-desc") or "").startswith("Foto ")), None)


def escolher_no_seletor(quantas):
    time.sleep(8)
    nos = [n for n in tela() if re.search(r"(?i)^(photo|foto|image).*(taken|tirada|on )", n.get("content-desc") or "")]
    if len(nos) < quantas:
        captura("erro")
        raise SystemExit(f"o seletor não mostrou as fotos: {[(n.get('text'), n.get('content-desc')) for n in tela()]}")
    for n in nos[:quantas] if quantas > 1 else nos[1:2]:
        adb("shell", "input", "tap", *map(str, centro(n)))
        time.sleep(1)
    if quantas > 1 and achar(rf"\({quantas}\)") is None:
        # um toque se perdeu enquanto o seletor abria: marca o que falta, pelo estado de cada foto
        for n in [x for x in tela() if x.get("content-desc") in [y.get("content-desc") for y in nos[:quantas]] and x.get("selected") != "true" and x.get("checked") != "true"][:quantas]:
            if achar(rf"\({quantas}\)") is None:
                adb("shell", "input", "tap", *map(str, centro(n))); time.sleep(1)
        captura("seletor-repetido")
        assert achar(rf"\({quantas}\)") is not None, "o seletor não marcou todas as fotos"
    tocar(r"(?i)^(add|adicionar|done|concluído)( \(\d+\))?$")
    esperar("^Prévia$")
    time.sleep(3)


def arrastar(x1, y1, x2, y2, ms):
    adb("shell", "input", "swipe", *map(str, (x1, y1, x2, y2, ms)))
    time.sleep(1.5)


def rolagem():
    """Arrastar o fundo passa pelas fotos e fica onde parou; tocar no fundo não puxa a tela de volta."""
    tocar("^Foto 1,")
    assert selecionada().startswith("Foto 1"), selecionada()
    arrastar(900, 420, 250, 420, 700)
    a = selecionada(); captura("4b-rolou")
    assert not a.startswith("Foto 1"), "rolar não trocou a foto escolhida"
    adb("shell", "input", "tap", "540", "420"); time.sleep(1)
    assert selecionada() == a, f"o toque no fundo voltou de {a} para {selecionada()}"
    antes = adb("exec-out", "screencap", bruto=True); adb("shell", "input", "tap", "300", "420"); time.sleep(1)
    depois = adb("exec-out", "screencap", bruto=True)
    corpo = slice(16 + 1080 * 4 * 300, 16 + 1080 * 4 * 1600)  # só a mesa, sem o relógio
    assert antes[corpo] == depois[corpo], "a mesa se mexeu com um toque no fundo"
    arrastar(250, 420, 1000, 420, 200); arrastar(250, 420, 1000, 420, 200)
    assert selecionada().startswith("Foto 1"), f"não deu para voltar ao começo: {selecionada()}"
    print("rolagem: ok")


def soltas():
    """Fundo liso com duas fotos soltas sobre os cortes: exporta, arrasta uma, desfaz e confere que o projeto guarda tudo."""
    adb("shell", "content", "delete", "--uri", "content://media/external/images/media", "--where", "\"_display_name LIKE 'tripti-%'\"", ok=True)
    adb("shell", "rm -rf /sdcard/Pictures/Tripti", ok=True)
    tocar("^Voltar aos projetos$"); tocar("^Novo$"); tocar("^Slide vazio"); esperar("^Slide vazio 1, 3 slides$")
    tocar("^Adicionar$"); time.sleep(1); captura("s0-menu"); tocar("^Foto por cima"); escolher_no_seletor(2)
    esperar("^Arraste para mover"); captura("s1-soltas")
    tocar("^Branca$"); captura("s2-borda")
    tocar("^Exportar$"); esperar("^3 slides na galeria$"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "soltas"))
    l = sorted((SAIDA / "soltas").rglob("*.jpg"))
    for p in l[:-3]:
        p.unlink()
    antes = mesa()
    tocar("^Aba Posição$"); tocar("^Corte antes$"); captura("s3-corte-anterior")
    assert mesa() != antes, "a foto não foi para o corte anterior"
    # a foto fica no meio da tela, na parte de cima da mesa
    antes = mesa(); arrastar(540, 700, 700, 1150, 700); captura("s4-arrastou")
    assert mesa() != antes and achar("^Aba Borda$") is not None, "a foto solta não se moveu"
    antes = mesa(); arrastar(150, 340, 400, 340, 700)
    assert mesa() != antes, "arrastar o fundo com uma foto solta escolhida não rolou"
    for _ in range(2):
        tocar("^Desfazer$")
    time.sleep(1)
    tocar("^Prévia$"); captura("s5-previa"); tocar("^Voltar a editar$")
    tocar("^Voltar aos projetos$"); time.sleep(2); captura("s6-lista")
    print("fotos soltas: ok")


def mesa():
    return adb("exec-out", "screencap", bruto=True)[16 + 1080 * 4 * 300:16 + 1080 * 4 * 1600]


def atualizar():
    """Usa a Release publicada no GitHub: recusa com a chave errada e instala com a certa."""
    outra, certa = sys.argv[2], sys.argv[3]
    def versao():
        return re.search(r"versionName=(\S+)", adb("shell", "dumpsys", "package", APP))[1]
    adb("uninstall", APP, ok=True)
    adb("install", outra)
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    esperar(r"^Versão [\d.]+ disponível$"); captura("u1-aviso")  # busca sozinha depois de 4 s
    tocar("^Atualizar$"); esperar("não foi assinada pela mesma chave", 90); captura("u2-recusada")
    assert versao() == "0.0.9"
    adb("uninstall", APP); adb("install", certa)
    adb("shell", "appops", "set", APP, "REQUEST_INSTALL_PACKAGES", "allow")
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    tocar("^Buscar atualização$"); esperar("(?i)update this app|atualizar este app", 90); captura("u3-instalador")
    tocar("(?i)^(update|atualizar)$")
    fim = time.time() + 60
    while versao() == "0.0.9" and time.time() < fim:
        time.sleep(2)
    print("versão depois de atualizar:", versao())
    assert versao() != "0.0.9", "a atualização não foi instalada"
    print("atualização: ok")
    # trabalho em andamento na versão publicada precisa sobreviver à versão nova
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity"); time.sleep(2)
    tocar("^Escolher fotos$"); escolher_no_seletor(3)
    adb("shell", "input", "keyevent", "KEYCODE_HOME"); time.sleep(2)
    adb("install", "-r", sys.argv[4])
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    esperar("^Projetos$"); time.sleep(2); captura("u4-trabalho-mantido")
    assert achar("^3 slides,") is not None, "o trabalho em andamento se perdeu na atualização"
    tocar("^Abrir Post de"); esperar("^Prévia$")
    print("trabalho mantido: ok")


def main():
    adb("install", "-r", sys.argv[1])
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
    escolher_no_seletor(3)
    captura("3-editor")
    tocar("^Aba Slides$"); tocar("Ocupar um slide a mais"); tocar("Ocupar um slide a mais")
    captura("4-tres-slides")
    rolagem()
    tocar("^Foto 2,"); tocar("^Aba Estilo$")
    for i, e in enumerate(("Moldura", "Mínima", "Polaroid", "Visor")):
        tocar(f"^Estilo {e}$")
        captura(f"5-{i + 1}-{e.lower().replace('í', 'i')}")
    tocar("^Aba Fundo$"); captura("6a-fundo"); tocar("^Aba Posição$"); captura("6b-posicao"); tocar("^Aba Dados$"); captura("6c-dados"); tocar("^Editar dados da câmera$")
    captura("6-dados")
    tocar("^(Cancelar|CANCELAR)$")
    tocar("^Foto 3,"); tocar("^Aba Estilo$"); tocar("^Estilo Moldura$")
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
    esperar("^Projetos$"); time.sleep(2)
    captura("11-projetos")
    tocar("^Novo$"); captura("11b-novo"); tocar("^Slide com foto"); escolher_no_seletor(1)
    tocar("^Estilo Polaroid$"); tocar("^Voltar aos projetos$")
    tocar("^Opções de Post de .* \\(2\\)$"); captura("12-opcoes"); tocar("^Renomear$")
    for _ in range(25):
        adb("shell", "input", "keyevent", "KEYCODE_DEL")
    adb("shell", "input", "text", "Praia"); tocar("(?i)^salvar$")
    tocar("^Opções de Praia$"); tocar("^Duplicar$"); esperar("^Praia, cópia$")
    tocar("^Opções de Praia, cópia$"); tocar("^Apagar$"); captura("13-apagar"); tocar("(?i)^apagar$")
    time.sleep(2); captura("14-dois-projetos")
    assert achar("^Praia, cópia$") is None, "o projeto não foi apagado"
    tocar("^Abrir Post de"); time.sleep(3); captura("15-reaberto")
    n = len([x for x in tela() if (x.get("content-desc") or "").startswith("Foto ")])
    assert n == 3, f"o primeiro projeto voltou com {n} fotos"
    print("projetos: ok")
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
    soltas()
    print("tudo certo")


if __name__ == "__main__":
    try:
        atualizar() if sys.argv[1] == "--atualizar" else main()
    finally:
        (SAIDA / f"logcat{'-atualizar' if sys.argv[1] == '--atualizar' else ''}.txt").write_text(adb("logcat", "-d", ok=True))
