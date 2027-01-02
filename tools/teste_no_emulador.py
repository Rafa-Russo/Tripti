"""Abre o APK em um Android emulado, monta um carrossel tocando na tela e guarda capturas e slides exportados.

Uso:
  python3 tools/teste_no_emulador.py editor|videos|sons|varios app.apk pasta-de-saida
  python3 tools/teste_no_emulador.py --atualizar velho-outra-chave.apk publicada-antiga.apk ultima-recompilada.apk atual.apk pasta-de-saida
"""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path

SAIDA = Path(sys.argv[-1])
SAIDA.mkdir(parents=True, exist_ok=True)
FOTOS = Path("core/src/test/resources/fotos")
VIDEOS = Path("core/src/test/resources/videos")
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
    for n in tela():
        d = (n.get("content-desc") or "").removeprefix("Apagar ")
        if n.get("selected") == "true" and d.startswith("Foto "):
            return d.split(",")[0]
    return ""


def digitar(texto):
    """Letra por letra: o emulador troca a ordem quando recebe tudo de uma vez."""
    for c in texto:
        adb("shell", "input", "text", "%s" if c == " " else c)
        time.sleep(0.25)


def aquecer_seletor():
    """A primeira abertura do seletor de fotos é bem lenta no emulador; esta não vale."""
    tocar("^Escolher fotos$"); time.sleep(20)
    adb("shell", "input", "keyevent", "KEYCODE_BACK"); esperar("^Escolher fotos$")


def escolher_um(qual):
    """Escolhe uma foto no seletor de uma só, que às vezes fecha no primeiro toque e às vezes pede confirmação."""
    time.sleep(8)
    l = [x for x in tela() if re.search(r"(?i)^photo taken", x.get("content-desc") or "")]
    if len(l) <= qual:
        captura("erro"); raise SystemExit("o seletor não mostrou as fotos")
    adb("shell", "input", "tap", *map(str, centro(l[qual])))
    if achar(r"(?i)^(add|done)") is not None:
        tocar(r"(?i)^(add|done)")
    esperar("^Prévia$"); time.sleep(3)


def escolher_no_seletor(quantas):
    time.sleep(8)
    nos = [n for n in tela() if re.search(r"(?i)^(photo|foto|image).*(taken|tirada|on )", n.get("content-desc") or "")]
    if len(nos) < quantas:
        captura("erro")
        raise SystemExit(f"o seletor não mostrou as fotos: {[(n.get('text'), n.get('content-desc')) for n in tela()]}")
    # O seletor demora a responder no emulador, e um segundo toque desmarcaria: a contagem do botão decide o que fazer.
    def marcadas():
        n = achar(r"^[^\d]+\(\d+\)$")
        return int(re.search(r"\((\d+)\)", n.get("text") or n.get("content-desc"))[1]) if n is not None else 0
    for k, n in enumerate(nos[:quantas] if quantas > 1 else nos[1:2], 1):
        for _ in range(3):
            antes = marcadas()
            agora = next((x for x in tela() if x.get("content-desc") == n.get("content-desc")), n)
            adb("shell", "input", "tap", *map(str, centro(agora)))
            fim = time.time() + 30
            while time.time() < fim and marcadas() == antes:
                time.sleep(1)
            if marcadas() == k:
                break
        else:
            captura("erro"); raise SystemExit(f"o seletor não marcou a foto {k}")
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


def quantas_fotos():
    return len([x for x in tela() if re.match("^(Foto|Apagar Foto) \\d", x.get("content-desc") or "")])


def fila():
    """Arrastar muda a ordem; o primeiro toque mostra a lixeira e o segundo pergunta."""
    a, b = centro(esperar("^(Apagar )?Foto 1")), centro(esperar("^(Apagar )?Foto 3"))
    adb("shell", "input", "draganddrop", *map(str, (*a, b[0] + 30, b[1], 1800))); time.sleep(2)
    captura("f1-ordem")
    assert achar("^Foto 3, 3 slides$") is not None, "arrastar não levou a primeira foto para o fim"
    tocar("^Desfazer$"); esperar("^Foto 1, 3 slides$"); captura("f1b-desfez")
    tocar("^Refazer$"); esperar("^Foto 3, 3 slides$"); tocar("^Desfazer$"); esperar("^Foto 1, 3 slides$")
    tocar("^Foto 2,"); esperar("^Apagar Foto 2$"); captura("f2-lixeira")
    tocar("^Apagar Foto 2$"); esperar("^Apagar esta foto\\?$"); captura("f3-pergunta"); tocar("(?i)^cancelar$")
    assert quantas_fotos() == 3, "cancelar apagou"
    tocar("^Apagar Foto 2$"); tocar("^Não perguntar de novo$"); tocar("(?i)^apagar$")
    assert quantas_fotos() == 2, "não apagou"
    tocar("^Desfazer$"); assert quantas_fotos() == 3, "desfazer não trouxe de volta"
    tocar("^Foto 2,"); tocar("^Apagar Foto 2$")
    assert quantas_fotos() == 2 and achar("^Apagar esta foto") is None, "perguntou de novo"
    tocar("^Desfazer$"); print("fila: ok")


def escolher_estilo(nome):
    """Rola a faixa de estilos até encontrar [nome] visível na tela e toca nele."""
    alvo = f"^Estilo {nome}$"
    n = achar(alvo)
    if n is not None and 40 < centro(n)[0] < 1040:
        tocar(alvo); return
    y = centro(esperar("^Estilo "))[1]
    for x1, x2 in ((900, 200), (900, 200), (200, 900), (200, 900), (200, 900)):
        arrastar(x1, y, x2, y, 500)
        n = achar(alvo)
        if n is not None and 40 < centro(n)[0] < 1040:
            tocar(alvo); return
    tocar(alvo)


def fichas():
    tocar("^Foto 2,"); tocar("^Aba Estilo$"); escolher_estilo("Mínima"); tocar("^Aba Dados$")
    for l in ("Topo", "Direita", "Esquerda"):
        tocar(f"^{l}$"); captura(f"f4-{l.lower()}")
    tocar("^Aba Estilo$"); escolher_estilo("Polaroid"); tocar("^Aba Texto$"); captura("f5-texto")
    tocar("^Editar linha de cima"); time.sleep(4); tocar("^Local$"); time.sleep(1); digitar("Paraty, RJ"); time.sleep(1); captura("f6-escrever")
    tocar("(?i)^salvar$"); esperar("^Editar linha de cima: Paraty, RJ$")
    tocar("^Editar linha de baixo"); time.sleep(4); tocar("^Configs$"); tocar("(?i)^salvar$"); captura("f7-polaroid")
    assert achar("^Editar linha de baixo: 30mm, f/1.8, 1/250s, ISO 400$") is not None, "Configs não preencheu"
    print("fichas: ok")


def soltas():
    """Fundo liso com duas fotos soltas sobre os cortes: exporta, arrasta uma, desfaz e confere que o projeto guarda tudo."""
    adb("shell", "content", "delete", "--uri", "content://media/external/images/media", "--where", "\"_display_name LIKE 'tripti-%'\"", ok=True)
    adb("shell", "rm -rf /sdcard/Pictures/Tripti", ok=True)
    tocar("^Novo$"); tocar("^Slide vazio"); esperar("^Slide vazio 1, 3 slides$")
    tocar("^Adicionar$"); time.sleep(1); captura("s0-menu"); tocar("^Foto ou vídeo por cima"); escolher_no_seletor(2)
    esperar("^Aba Acabamento$"); captura("s1-soltas")
    tocar("^Aba Acabamento$"); tocar("^Branca$"); captura("s2-borda")
    antes = mesa(); tocar("^Sombra$"); time.sleep(1); captura("s2c-sombra"); assert mesa() != antes, "a sombra não apareceu"
    antes = mesa(); tocar("^Fita$"); time.sleep(1); captura("s2d-fita"); assert mesa() != antes, "a fita não apareceu"
    # o papel rasgado entra no lugar da borda, e a borda volta quando ele sai
    antes = mesa(); tocar("^Rasgado$"); time.sleep(1); captura("s2h-rasgado"); assert mesa() != antes, "o papel rasgado não apareceu"
    tocar("^Rasgado$"); time.sleep(1); assert mesa() == antes, "tirar o papel rasgado não devolveu a borda"
    tocar("^Rasgado$")
    # a régua inclina a foto, o arrasto inteiro é um passo só no Desfazer, e o slide exportado sai inclinado também
    tocar("^Aba Girar$"); reta = mesa(); r = esperar("^Giro da foto: Reta$"); x, y = centro(r); arrastar(x, y, x + 260, y, 900)
    esperar("° para a direita$"); time.sleep(1); captura("s2e-giro"); assert mesa() != reta, "a foto não girou"
    tocar("^Endireitar$"); esperar("^Reta$"); time.sleep(1); assert mesa() == reta, "endireitar não devolveu a foto ao que era"
    tocar("^Desfazer$"); esperar("° para a direita$"); tocar("^Desfazer$"); esperar("^Reta$"); tocar("^Refazer$"); esperar("° para a direita$")
    tocar("^Prévia$"); time.sleep(2); captura("s2f-giro-previa"); tocar("^Só este slide$"); esperar("^1 slide na galeria$"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "giro")); limpar_exportados(); tocar("^Voltar a editar$")
    # a volta da prévia mostra o carrossel inteiro; escolher a foto de novo chega perto dela
    tocar("^Slide vazio 1"); adb("shell", "input", "tap", "702", "883"); esperar("^Aba Girar$"); tocar("^Aba Girar$"); tocar("^Endireitar$"); esperar("^Reta$"); tocar("^Aba Acabamento$"); tocar("^Rasgado$")
    tocar("^Exportar$"); esperar("^3 slides na galeria$"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "soltas"))
    l = sorted((SAIDA / "soltas").rglob("*.jpg"))
    for p in l[:-3]:
        p.unlink()
    antes = mesa()
    # com o dedo ainda na tela, o ímã mostra a linha-guia e o nome dela
    for acao, x in (("DOWN", 540), ("MOVE", 700), ("MOVE", 544)):
        adb("shell", "input", "motionevent", acao, str(x), "700"); time.sleep(0.5)
    captura("s2b-guia"); assert cor(492, 537) == (255, 197, 51), f"a linha-guia não apareceu: {cor(492, 537)}"
    adb("shell", "input", "motionevent", "UP", "544", "700"); time.sleep(1.5); tocar("^Desfazer$"); time.sleep(1)
    # segurar perto da borda leva a foto para o slide vizinho
    arrastar(540, 700, 40, 760, 3500); captura("s3-borda-da-tela")
    assert mesa() != antes, "a foto não andou"
    tocar("^Desfazer$")
    # escolher a foto a traz para o meio da tela, com a lixeira no canto
    tocar("^Slide vazio 1"); adb("shell", "input", "tap", "702", "883"); esperar("^Aba Acabamento$"); time.sleep(1); captura("s3b-escolhida")
    assert cor(480, 800) != (255, 255, 255), "a foto por cima não está no meio da tela"
    adb("shell", "input", "tap", "743", "515"); time.sleep(1.5); captura("s4-apagada")
    assert cor(480, 800) == (255, 255, 255) and achar("^Aba Acabamento$") is None, "a lixeira da foto por cima não apagou"
    tocar("^Desfazer$"); time.sleep(1)
    assert cor(480, 800) != (255, 255, 255), "desfazer não trouxe a foto por cima de volta"
    antes = mesa(); arrastar(150, 340, 400, 340, 700)
    assert mesa() != antes, "arrastar o fundo com uma foto solta escolhida não rolou"
    tocar("^Desfazer$")
    time.sleep(1)
    # encosta uma na outra e troca quem está na frente
    tocar("^Slide vazio 1"); adb("shell", "input", "tap", "702", "883"); esperar("^Aba Foto$"); tocar("^Aba Foto$"); time.sleep(1)
    arrastar(540, 900, 170, 900, 900); captura("s4b-encostadas")
    def camadas():
        return [n.get("content-desc") for n in tela() if n.get("content-desc") in ("Para frente", "Para trás") and n.get("enabled") == "true"]
    um = camadas(); assert len(um) == 1, f"deveria dar para ir só para um lado: {um}"
    antes = mesa(); tocar(f"^{um[0]}$"); time.sleep(1); captura("s4c-trocou-de-camada")
    assert mesa() != antes and len(camadas()) == 1 and camadas() != um, "a camada não mudou"
    tocar("^Desfazer$"); tocar("^Desfazer$"); time.sleep(1)
    tocar("^Prévia$"); captura("s5-previa"); tocar("^Ver na grade do perfil$"); time.sleep(3); captura("s5b-grade"); tocar("^Ver os slides$"); tocar("^Voltar a editar$")
    tocar("^Voltar aos projetos$"); time.sleep(2); captura("s6-lista")
    # o mesmo visual vira modelo; só olhar não cria projeto
    def menu():
        n = [x for x in tela() if (x.get("content-desc") or "").startswith("Opções de ")][0]; adb("shell", "input", "tap", *map(str, centro(n))); time.sleep(1)
    antes = len([x for x in tela() if (x.get("content-desc") or "").startswith("Abrir ")])
    menu(); captura("s7-menu"); tocar("^Usar como modelo$"); esperar("^Faltam 2 espaços"); captura("s8-modelo"); tocar("^Voltar aos projetos$"); esperar("^Projetos$"); time.sleep(1)
    assert len([x for x in tela() if (x.get("content-desc") or "").startswith("Abrir ")]) == antes, "só olhar o modelo criou um projeto"
    limpar_exportados()  # senão o seletor mostraria primeiro os slides que acabaram de sair
    menu(); tocar("^Usar como modelo$"); tocar("^Escolher várias$"); escolher_no_seletor(2); captura("s9-preenchido")
    assert achar("^Faltam? \\d espaço") is None, "sobrou espaço"; tocar("^Voltar aos projetos$"); esperar("^Projetos$")
    print("fotos soltas: ok")


def textos():
    """Texto por cima de um slide vazio: escreve, muda letra, etiqueta e cor, escreve de novo com um toque, exporta e reabre."""
    limpar_exportados()
    tocar("^Novo$"); tocar("^Slide vazio"); esperar("^Slide vazio 1, 3 slides$")
    tocar("^Adicionar$"); time.sleep(1); captura("t0-menu"); tocar("^Texto\\. "); time.sleep(4); digitar("Paraty"); time.sleep(1); captura("t1-escrever"); tocar("(?i)^salvar$")
    esperar("^Escrever$"); time.sleep(1); captura("t2-texto")
    tocar("^Aba Letra$"); captura("t3-letras"); tocar("^Letra À mão$"); time.sleep(1); captura("t4-a-mao")
    tocar("^Aba Texto$"); tocar("^Etiqueta$"); tocar("^Aba Cor$"); time.sleep(1)
    for _ in range(5):
        n = achar("^Vermelho$")
        if n is not None and centro(n)[0] < 950:
            break
        y = centro(esperar("^Preto$|^Cinza$|^Vermelho$|^Laranja$"))[1]; arrastar(900, y, 500, y, 600)
    tocar("^Vermelho$"); time.sleep(1); captura("t5-etiqueta-vermelha"); assert cor(540, 942) == (194, 59, 48), f"a etiqueta não ficou vermelha: {cor(540, 942)}"
    # com o texto já escolhido, um toque nele abre a escrita
    adb("shell", "input", "tap", "540", "970"); esperar("^Texto por cima$"); time.sleep(3); digitar(" 26"); tocar("(?i)^salvar$"); time.sleep(1); captura("t6-escreveu-de-novo")
    antes = mesa(); arrastar(540, 970, 600, 700, 900); assert mesa() != antes, "o texto não andou"; tocar("^Desfazer$")
    assert exportar_slides(3, "texto", limpar=False) == ["01.jpg", "02.jpg", "03.jpg"]
    l = [p.stat().st_size for p in sorted((SAIDA / "texto").rglob("*.jpg"))]; assert l[1] > l[0] and l[0] == l[2], f"o texto não saiu só no slide do meio: {l}"
    limpar_exportados(); tocar("^Voltar aos projetos$"); tocar("^Abrir Post de"); time.sleep(2); adb("shell", "input", "tap", "540", "970"); esperar("^Aba Letra$"); captura("t7-reaberto")
    tocar("^Voltar aos projetos$"); print("texto por cima: ok")


def tamanho(p):
    """Largura e altura de um JPEG."""
    b = p.read_bytes(); i = b.index(b"\xff\xc0")
    return int.from_bytes(b[i + 7:i + 9], "big"), int.from_bytes(b[i + 5:i + 7], "big")


def stories():
    """Projeto em 9:16: foto, texto na faixa coberta, prévia, exportação e troca de formato."""
    limpar_exportados()
    tocar("^Novo$"); time.sleep(1); captura("y0-novo"); tocar(r"^Story\. "); esperar("^Slide vazio 1, 1 slide$"); time.sleep(1); captura("y1-vazio")
    tocar("^Adicionar$"); tocar("^Slide com foto ou vídeo"); escolher_no_seletor(1); esperar("^Foto 2, 1 slide$")
    tocar("^Aba Estilo$"); time.sleep(1); captura("y2-estilos"); escolher_estilo("Visor"); captura("y3-visor"); escolher_estilo("Polaroid"); captura("y4-polaroid")
    tocar("^Slide vazio 1"); tocar("^Adicionar$"); tocar("^Foto ou vídeo por cima"); escolher_no_seletor(1); time.sleep(1); captura("y5-por-cima")
    tocar("^Prévia$"); time.sleep(2); captura("y6-previa")
    assert achar("^Ver na grade do perfil$") is None and achar("^Salvar este slide como story$") is None, "story não vai para a grade nem vira story de novo"
    tocar("^Voltar a editar$"); tocar("^Exportar$"); time.sleep(1)
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$")
    esperar("^2 stories na galeria$"); captura("y7-exportou"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "stories")); limpar_exportados()
    l = sorted((SAIDA / "stories").rglob("tripti-story-*.jpg")); assert [tamanho(p) for p in l] == [(1080, 1920)] * 2, f"stories: {[(p.name, tamanho(p)) for p in l]}"
    # o projeto volta em 9:16, e dá para mudar o formato
    tocar("^Voltar aos projetos$"); time.sleep(1); captura("y8-lista"); tocar("^Abrir Post de"); esperar("^Formato do projeto, 9:16$")
    tocar("^Formato do projeto, 9:16$"); time.sleep(1); captura("y9-formatos"); tocar("^Post 4:5"); esperar("^Formato do projeto, 4:5$"); captura("y10-post")
    tocar("^Desfazer$"); esperar("^Formato do projeto, 9:16$"); tocar("^Voltar aos projetos$"); print("stories: ok")


def grade():
    """Grade em um story: preenche um espaço e depois vários, muda a divisão e o espaço, enquadra, exporta e reabre."""
    limpar_exportados()
    tocar("^Novo$"); tocar(r"^Story\. "); esperar("^Slide vazio 1, 1 slide$"); tocar("^Adicionar$"); time.sleep(1); captura("g0-menu"); tocar(r"^Grade\. "); esperar("^Grade de 4$"); time.sleep(1); captura("g1-quatro")
    assert achar("^Slide vazio 2") is None, "a grade não usou o slide que estava vazio"
    tocar("^Aba Espaços$"); esperar("^Faltam 4 espaços"); adb("shell", "input", "tap", "400", "500"); escolher_um(0); esperar("^Trocar foto$"); time.sleep(2); captura("g2-uma")
    antes = mesa(); arrastar(400, 450, 480, 560, 700); time.sleep(1); captura("g3-enquadrou"); assert mesa() != antes, "arrastar não mexeu na foto da grade"
    tocar("^Slide vazio 1"); tocar("^Aba Espaços$"); tocar("^Escolher várias$"); escolher_no_seletor(2); time.sleep(2); esperar("^Falta 1 espaço")
    tocar("^Aba Grade$"); tocar("^Grade de 3 em pilha$"); time.sleep(1); captura("g4-tres"); assert achar("^Aba Espaços$") is None, "as três fotos deveriam encher a divisão em três"
    antes = mesa(); tocar("^Espaço Largo$"); time.sleep(1); captura("g5-largo"); assert mesa() != antes, "o espaço não mudou"
    assert exportar_slides(1, "grade") == ["01.jpg"]; p = next((SAIDA / "grade").rglob("*.jpg")); assert tamanho(p) == (1080, 1920), f"grade: {tamanho(p)}"
    tocar("^Formato do projeto, 9:16$"); tocar("^Post 3:4"); time.sleep(1); captura("g6-post"); tocar("^Aba Grade$"); tocar("^Grade de 9$"); time.sleep(1); captura("g7-nove")
    tocar("^Voltar aos projetos$"); tocar("^Abrir Post de"); time.sleep(2); tocar("^Aba Grade$"); assert esperar("^Grade de 9$").get("selected") == "true", "a grade não voltou com o projeto"
    # com um slide ocupado, a próxima grade abre outro
    tocar("^Adicionar$"); tocar(r"^Grade\. "); esperar("^Slide vazio 2, 1 slide$"); captura("g8-outra"); tocar("^Voltar aos projetos$"); print("grade: ok")


def modelos():
    """Monta um carrossel a partir de um modelo, muda a cor, enquadra, muda o formato, troca uma foto e exporta."""
    adb("shell", "rm -rf /sdcard/Pictures/Tripti", ok=True)
    adb("shell", "content", "delete", "--uri", "content://media/external/images/media", "--where", "\"_display_name LIKE 'tripti-%'\"", ok=True)
    tocar("^Novo$"); time.sleep(1); captura("m0-novo"); tocar("^Modelo pronto"); esperar("^Modelos$"); time.sleep(1); captura("m1-galeria")
    arrastar(540, 2000, 540, 500, 600); captura("m1b-galeria"); arrastar(540, 500, 540, 2100, 600)
    # olhar um modelo e voltar não cria projeto
    tocar("^Usar modelo Passeio"); esperar("^Escolher várias$"); captura("m2-vazio"); tocar("^Voltar aos projetos$"); esperar("^Modelos$"); time.sleep(1)
    tocar("^Usar modelo Passeio"); esperar("^Escolher várias$"); time.sleep(1)
    def espaco(u, v):
        """Toca em um ponto do modelo de três slides visto inteiro: [u] em slides, [v] de 0 a 1."""
        adb("shell", "input", "tap", str(round(46 + u * 329.3)), str(round(751 + v * 437)))
    def inteiro():
        tocar("^Slide vazio 1, 3 slides$"); time.sleep(1)
    # um a um: dentro de um slide e em cima de um corte
    espaco(0.36, 0.60); escolher_um(0); esperar("^Trocar foto$"); captura("m2b-um")
    inteiro(); espaco(1.02, 0.30); escolher_um(1); esperar("^Trocar foto$"); captura("m2c-dois")
    inteiro(); tocar("^Aba Espaços$"); tocar("^Escolher várias$"); escolher_no_seletor(3); inteiro(); captura("m2d-falta-um")
    assert achar("^Falta 1 espaço") is not None, "deveria faltar um espaço"
    tocar("^Aba Fundo$"); esperar("^Escuro$", 20); captura("m3-cores"); tocar("^Escuro$"); captura("m4-escuro")
    # material e cor combinam, e a lista de cores fica onde estava
    antes = mesa(); tocar("^Material Cartolina$"); time.sleep(2); captura("m4b-cartolina-escura"); assert mesa() != antes, "a cartolina não apareceu"
    y = centro(achar("^Escuro$"))[1]
    for _ in range(9):  # as cores de cada foto vêm antes das de papelaria
        n = achar("^Vinho$")
        if n is not None and centro(n)[0] < 950:
            break
        arrastar(900, y, 250, y, 600); time.sleep(1)
    x = centro(esperar("^Vinho$"))[0]; antes = mesa(); tocar("^Vinho$"); time.sleep(1); captura("m4c-cartolina-vinho")
    assert mesa() != antes, "a cor não mudou"; assert achar("^Vinho$") is not None and abs(centro(achar("^Vinho$"))[0] - x) < 6, "a lista de cores saiu do lugar"
    tocar("^Material Linho$"); time.sleep(1); assert abs(centro(achar("^Vinho$"))[0] - x) < 6, "trocar de material moveu a lista de cores"; captura("m4d-linho-vinho")
    tocar("^Material Kraft$"); time.sleep(1); captura("m4e-kraft"); assert achar("^O Kraft tem a cor dele") is not None and achar("^Vinho$") is None, "o kraft aceitou cor"
    tocar("^Aba Desenho$"); time.sleep(1); captura("m4f-desenho")
    antes = mesa(); tocar("^Intensidade Sutil$"); time.sleep(1); captura("m4g-sutil"); assert mesa() != antes, "Sutil não mudou o desenho"
    antes = mesa(); tocar("^Intensidade Forte$"); time.sleep(1); captura("m4h-forte"); assert mesa() != antes, "Forte não mudou o desenho"
    adb("shell", "input", "tap", "679", "978"); esperar("^Aba Foto$"); tocar("^Aba Foto$"); captura("m5-foto")
    antes = mesa(); tocar("^Enquadrar$"); captura("m6-enquadrar"); arrastar(540, 850, 640, 1000, 700); captura("m6b-enquadrou")
    assert mesa() != antes, "enquadrar não mexeu na foto"
    tocar("^Enquadrar$"); tocar("^Aba Formato$"); tocar("^Formato 1:1$"); captura("m7-quadrada")
    tocar("^Aba Foto$"); antes = mesa(); tocar("^Trocar foto$"); escolher_um(2); captura("m8-trocada")
    assert mesa() != antes, "a foto não foi trocada"
    tocar("^Prévia$"); time.sleep(1)
    for _ in range(3):
        adb("shell", "input", "swipe", "900", "1000", "150", "1000", "120"); time.sleep(1)
    captura("m8b-previa-sem-espaco")
    tocar("^Salvar este slide como story$"); time.sleep(1)
    if achar("^Faltam? \\d+ espaços?$") is not None:
        tocar("(?i)^exportar assim$"); time.sleep(1)
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$"); time.sleep(1)
    esperar("^Story na galeria$"); captura("m8b-story"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "story"))
    st = list((SAIDA / "story").rglob("tripti-story-*.jpg"))
    assert len(st) == 1, f"story: {[p.name for p in st]}"
    sb = st[0].read_bytes(); si = sb.index(b"\xff\xc0")
    sh, sw = int.from_bytes(sb[si + 5:si + 7], "big"), int.from_bytes(sb[si + 7:si + 9], "big")
    assert (sw, sh) == (1080, 1920), f"{st[0].name}: {sw} x {sh}"
    limpar_exportados()
    tocar("^Voltar a editar$")
    tocar("^Exportar$"); esperar("^Falta 1 espaço$"); captura("m8c-falta"); tocar("(?i)^exportar assim$"); time.sleep(1)
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$")
    esperar("^3 slides na galeria$"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "modelo"))
    assert len(list((SAIDA / "modelo").rglob("*.jpg"))) == 3
    tocar("^Voltar aos projetos$"); time.sleep(2); captura("m9-lista")
    # espaço que é um slide inteiro: preenche, tira, preenche de novo e exporta só o que tem foto
    limpar_exportados()  # senão o seletor mostraria primeiro os slides que acabaram de sair
    tocar("^Novo$"); time.sleep(1); tocar("^Modelo pronto"); esperar("^Modelos$"); time.sleep(1)
    for _ in range(6):
        if achar("^Usar modelo Postais") is not None:
            break
        arrastar(540, 2000, 540, 900, 900); time.sleep(1)
    tocar("^Usar modelo Postais"); tocar("^Escolher$"); escolher_um(0); esperar("^Foto 1, 1 slide$"); captura("m10-postal")
    tocar("^Foto 1, 1 slide$"); tocar("^Apagar Foto 1$"); time.sleep(1)
    if achar("(?i)^tirar$") is not None:
        captura("m10b-tirar"); tocar("(?i)^tirar$")
    esperar("^Espaço 1, 1 slide$"); captura("m11-tirou"); tocar("^Desfazer$"); esperar("^Foto 1, 1 slide$")
    # o fundo de um slide vai para os outros de uma vez
    tocar("^Foto 1, 1 slide$"); tocar("^Aba Fundo$"); tocar("^Material Cartolina$"); time.sleep(1); captura("m11b-fundo-em-um")
    tocar("^Usar este fundo em todos os slides$"); time.sleep(1); captura("m11c-fundo-em-todos")
    assert achar("^Usar este fundo em todos") is None, "os slides continuam com fundos diferentes"
    tocar("^Desfazer$"); esperar("^Usar este fundo em todos"); tocar("^Desfazer$"); time.sleep(1)
    tocar("^Exportar$"); esperar("^Faltam 2 espaços$"); captura("m12-faltam-dois"); tocar("(?i)^exportar assim$"); time.sleep(1)
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$")
    esperar("^1 slide na galeria$"); tocar("(?i)^fechar$"); tocar("^Voltar aos projetos$")
    print("modelos: ok")


def por_na_galeria(arquivo, destino):
    os.utime(arquivo); adb("push", str(arquivo), destino)
    adb("shell", "content", "call", "--method", "scan_file", "--uri", "content://media", "--arg", destino, ok=True); time.sleep(2)


def escolher_video(qual=0):
    """Vídeos aparecem no seletor com outra descrição. [qual] conta do mais novo para o mais antigo."""
    fim = time.time() + 60
    while time.time() < fim:
        time.sleep(4)
        l = [n for n in tela() if re.search(r"(?i)^video.*(taken|tirad|on )", n.get("content-desc") or "")]
        if len(l) > qual:
            break
    else:
        captura("erro"); raise SystemExit(f"o seletor não mostrou vídeos: {[n.get('content-desc') for n in tela() if n.get('content-desc')]}")
    adb("shell", "input", "tap", *map(str, centro(l[qual])))
    # para trocar, o seletor pode fechar no primeiro toque, sem pedir confirmação
    fim = time.time() + 60
    while time.time() < fim and achar("^Prévia$") is None:
        tocar(r"(?i)^(add|adicionar|done|concluído)( \(\d+\))?$", prazo=3, opcional=True)
    esperar("^Prévia$"); time.sleep(4)


def escolher_videos(quantos, fotos=0):
    """Marca os vídeos mais novos e, se pedido, também as [fotos] mais novas."""
    time.sleep(8); quantos_videos, quantos = quantos, quantos + fotos
    for k in range(1, quantos + 1):
        for _ in range(4):
            nos = tela()
            l = [n for n in nos if re.search(r"(?i)^video.*(taken|tirad|on )", n.get("content-desc") or "")][:quantos_videos]
            l += [n for n in nos if re.search(r"(?i)^(photo|foto|image).*(taken|tirada|on )", n.get("content-desc") or "")][:fotos]
            if len(l) < quantos:
                captura("erro"); raise SystemExit(f"o seletor mostrou {len(l)} de {quantos} arquivos")
            adb("shell", "input", "tap", *map(str, centro(l[k - 1]))); fim = time.time() + 20
            while time.time() < fim and achar(rf"\({k}\)$") is None:
                time.sleep(1)
            if achar(rf"\({k}\)$") is not None:
                break
        else:
            captura("erro"); raise SystemExit(f"o seletor não marcou o vídeo {k}")
    tocar(r"(?i)^(add|adicionar|done|concluído)( \(\d+\))?$"); esperar("^Prévia$"); time.sleep(5)


def limpar_exportados():
    adb("shell", "content", "delete", "--uri", "content://media/external/file", "--where", "\"_display_name LIKE 'tripti-%'\"", ok=True)
    adb("shell", "rm -rf /sdcard/Pictures/Tripti", ok=True)


def exportar_slides(quantos, pasta, limpar=True):
    limpar_exportados()
    t = time.time(); tocar("^Exportar$")
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$")
    fim = time.time() + 300
    while achar("(slides?|[Ss]tory|stories) na galeria$") is None:
        e = achar("^Nada foi salvo")
        if e is not None:
            captura("erro-exportar"); raise SystemExit(f"exportação falhou: {e.get('text')}")
        if time.time() > fim:
            captura("erro-exportar"); adb("root", ok=True); time.sleep(4)
            pid = adb("shell", "pidof", APP, ok=True).strip()
            (SAIDA / "travou.txt").write_text(adb("shell", "debuggerd", "-j", pid, ok=True) + adb("shell", "debuggerd", "-b", pid, ok=True))
            raise SystemExit("a exportação não terminou")
        time.sleep(1)
    print(f"{pasta}: exportou em até {time.time() - t:.0f} s"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / pasta))
    l = sorted(p.name[-6:] for p in (SAIDA / pasta).rglob("tripti-*"))
    assert len(l) == quantos, f"{pasta}: {l}"
    if limpar:
        limpar_exportados()  # senão eles aparecem antes das fotos de teste no seletor
    return l


def tocar_no_triangulo(x, y, nome):
    """O botão desenhado em cima do vídeo toca e pausa, e um toque no meio do vídeo passando também pausa. Posições vistas nas capturas."""
    for px, py in ((x, y), (540, 1000)):
        adb("shell", "input", "tap", str(x), str(y)); time.sleep(4); captura(nome)
        antes = mesa(); time.sleep(1); assert mesa() != antes, f"{nome}: o botão não tocou o vídeo"
        adb("shell", "input", "tap", str(px), str(py)); time.sleep(2)
        antes = mesa(); time.sleep(1); assert mesa() == antes, f"{nome}: tocar em {px}, {py} não pausou"
    # o vídeo de teste tem 5 s: pausa em volta do fim, quando ele está para recomeçar
    for espera in (0, .2, .4, .6, .8):
        adb("shell", f"input tap {x} {y}; sleep {4.6 + espera}; input tap {x} {y}"); time.sleep(3)
        antes = mesa(); time.sleep(1); assert mesa() == antes, f"{nome}: pausado perto do fim, voltou a tocar"


def videos():
    """Vídeo por cima e vídeo em um slide: corta, toca, mistura com foto que atravessa e exporta. O conteúdo é conferido por conferir_video.py."""
    por_na_galeria(VIDEOS / "hdr.mp4", "/sdcard/Movies/hdr.mp4"); por_na_galeria(VIDEOS / "retrato.mp4", "/sdcard/Movies/retrato.mp4")
    tocar("^Novo$"); tocar("^Slide vazio"); esperar("^Slide vazio 1, 3 slides$")
    tocar("^Adicionar$"); tocar("^Foto ou vídeo por cima"); escolher_video(0)
    esperar("^Aba Vídeo$"); time.sleep(4); captura("v1-por-cima")
    tocar_no_triangulo(408, 1248, "v1b-triangulo")
    # corta um pedaço do começo e confere que o resto não mudou
    a = list(map(int, re.findall(r"\d+", esperar("^Corte do vídeo, de 0:00,0 a 0:05,0$").get("bounds")))); y = (a[1] + a[3]) // 2
    arrastar(a[0] + 72, y, a[0] + 72 + 300, y, 1200); time.sleep(2); captura("v2-cortou")
    m = re.search(r"de 0:(\d+),(\d) a 0:05,0", esperar("^Corte do vídeo").get("content-desc")); assert m and 0.5 < int(m[1]) + int(m[2]) / 10 < 2.5, "o corte não mudou o começo"
    antes = mesa(); tocar("^Tocar$"); captura("v3-tocando"); assert mesa() != antes, "o vídeo não tocou"
    tocar("^Pausar$"); time.sleep(1); antes = mesa(); time.sleep(1); assert mesa() == antes, "o vídeo não pausou"
    tocar("^Aba Acabamento$"); tocar("^Branca$")
    assert exportar_slides(3, "video-por-cima") == ["01.jpg", "02.mp4", "03.jpg"]
    # o mesmo slide como story, com o fundo continuando em cima e embaixo
    tocar("^Prévia$"); esperar("^Prévia, slide 2 de 3$"); tocar("^Salvar este slide como story$"); esperar("^Story na galeria$", 300); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "video-story")); limpar_exportados(); tocar("^Voltar a editar$")
    # slide de vídeo com uma foto entrando pelo corte
    tocar("^Slide vazio 1"); tocar("^Adicionar$"); tocar("^Slide com foto ou vídeo"); escolher_video(0)
    esperar("^Vídeo 2, 1 slide$"); tocar("^Aba Estilo$"); time.sleep(2); captura("v4-estilos"); escolher_estilo("Cheia"); time.sleep(4)
    tocar_no_triangulo(202, 1437, "v4b-triangulo")
    tocar("^Adicionar$"); tocar("^Foto ou vídeo por cima"); escolher_no_seletor(1); captura("v5-emenda")
    tocar("^Prévia$"); time.sleep(3); captura("v6-previa"); antes = mesa(); time.sleep(1); assert mesa() != antes, "a prévia não tocou"
    tocar("^Voltar a editar$")
    assert exportar_slides(4, "video-e-foto") == ["01.jpg", "02.mp4", "03.jpg", "04.mp4"]
    tocar("^Voltar aos projetos$"); time.sleep(2); captura("v7-lista"); tocar("^Abrir Post de"); time.sleep(3); captura("v8-reaberto")
    assert achar("^Vídeo 2, 1 slide$") is not None, "o vídeo sumiu do projeto"
    tocar("^Voltar aos projetos$")
    # projeto em 9:16 com um vídeo em pé, que enche a tela
    tocar("^Novo$"); tocar(r"^Story\. "); esperar("^Slide vazio 1, 1 slide$"); tocar("^Adicionar$"); tocar("^Slide com foto ou vídeo"); escolher_video(0); esperar("^Vídeo 2, 1 slide$")
    tocar("^Aba Estilo$"); escolher_estilo("Cheia"); time.sleep(3); captura("v8b-story")
    assert exportar_slides(2, "video-story-cheio") == ["01.jpg", "02.mp4"]
    tocar("^Voltar aos projetos$")
    # HDR em Polaroid: precisa sair em SDR com as mesmas cores
    tocar("^Novo$"); tocar("^Slide com foto ou vídeo"); escolher_video(1); esperar("^Vídeo 1, 1 slide$"); tocar("^Aba Estilo$"); escolher_estilo("Polaroid"); time.sleep(2); captura("v9-hdr")
    tocar("^Aba Vídeo$"); tocar("^Tocar$"); esperar("^Pausar$"); time.sleep(3); captura("v9-hdr-tocando"); tocar("^Pausar$", opcional=True)
    assert exportar_slides(1, "video-hdr", limpar=False) == ["01.mp4"]
    # cancelar não deixa nada para trás
    tocar("^Voltar aos projetos$"); limpar_exportados()
    segundo = [n for n in tela() if (n.get("content-desc") or "").startswith("Abrir ")][1]; adb("shell", "input", "tap", *map(str, centro(segundo))); time.sleep(2); esperar("^Vídeo 2, 1 slide$"); tocar("^Exportar$")
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$")
    c = centro(esperar("(?i)^cancelar$")); adb("shell", "input", "tap", *map(str, c)); time.sleep(8); captura("v10-cancelou")
    n = adb("shell", "ls /sdcard/Pictures/Tripti 2>/dev/null | wc -l").strip(); assert n == "0" and achar("^Exportando$") is None, f"sobraram {n} arquivos de uma exportação cancelada"
    tocar("^Voltar aos projetos$")
    # HDR em 10 bits: a imagem parada, a prévia tocando e o arquivo precisam ter as mesmas cores
    for nome in ("hlg", "pq", "vp9"):
        por_na_galeria(VIDEOS / f"hdr10_{nome}.mp4", f"/sdcard/Movies/hdr10_{nome}.mp4")
        tocar("^Novo$"); tocar("^Slide com foto ou vídeo"); escolher_video(0); esperar("^Vídeo 1, 1 slide$"); tocar("^Aba Estilo$"); escolher_estilo("Polaroid"); tocar("^Aba Vídeo$"); time.sleep(6); captura(f"v11-{nome}-parado")
        if nome == "vp9":  # a placa de vídeo do emulador embaralha os 10 bits do AV1 ao tocar
            tocar("^Tocar$"); esperar("^Pausar$"); time.sleep(3); captura(f"v11-{nome}-tocando"); tocar("^Pausar$", opcional=True)
        assert exportar_slides(1, f"video-hdr10-{nome}") == ["01.mp4"]; tocar("^Voltar aos projetos$")
    print("vídeos: ok")


def sons():
    """Sons em outros formatos e sons que acabam antes do trecho. O conteúdo é conferido por conferir_video.py."""
    # sons que o Instagram não aceita: um slide para cada, todos precisam sair em AAC
    formatos = sorted((VIDEOS).glob("som_*"))
    for v in formatos:
        por_na_galeria(v, f"/sdcard/Movies/{v.name}")
    tocar("^Novo$"); tocar("^Slide com foto ou vídeo"); escolher_videos(len(formatos)); esperar(f"^Vídeo {len(formatos)}, 1 slide$")
    for i in range(len(formatos)):
        tocar(f"^Vídeo {i + 1}, 1 slide$"); assert achar("^Vídeo sem som$") is None, f"o vídeo {i + 1} entrou sem som"
        tocar("^Aba Vídeo$", prazo=4, opcional=True); assert achar("^Som ligado$") is not None, f"o som do vídeo {i + 1} não está disponível"
    captura("v11-sons")
    exportar_slides(len(formatos), "video-sons"); tocar("^Voltar aos projetos$")
    # o som acaba antes do trecho escolhido: exporta mesmo assim, sem som
    curtos = sorted((VIDEOS).glob("curto_*"))
    for v in curtos:
        por_na_galeria(v, f"/sdcard/Movies/{v.name}")
    tocar("^Novo$"); tocar("^Slide com foto ou vídeo"); escolher_videos(len(curtos)); esperar(f"^Vídeo {len(curtos)}, 1 slide$")
    for i in range(len(curtos)):
        tocar(f"^Vídeo {i + 1}, 1 slide$"); tocar("^Aba Vídeo$", prazo=4, opcional=True); assert achar("^Som ligado$") is not None, "o vídeo de som curto entrou sem som"
        a = list(map(int, re.findall(r"\d+", esperar("^Corte do vídeo, de 0:00,0 a 0:05,0$").get("bounds")))); y = (a[1] + a[3]) // 2
        arrastar(a[0] + 72, y, a[0] + 72 + 300, y, 1200); time.sleep(2)
        m = re.search(r"de 0:(\d+),(\d) a", esperar("^Corte do vídeo").get("content-desc")); assert m and int(m[1]) + int(m[2]) / 10 > .8, "o corte não passou do fim do som"
    captura("v12-som-curto")
    assert exportar_slides(len(curtos), "video-som-curto") == ["01.mp4", "02.mp4"]; tocar("^Voltar aos projetos$")
    print("sons: ok")


def cor(x, y):
    b = adb("exec-out", "screencap", bruto=True); i = 16 + (y * 1080 + x) * 4
    return tuple(b[i:i + 3])


def varios():
    """Quatro vídeos no mesmo slide: entram arrumados, tocam juntos, um só com som, e saem em um arquivo. O conteúdo é conferido por conferir_video.py."""
    for v in ("vario_d", "vario_c", "vario_b", "vario_a"):  # o último enviado aparece primeiro
        por_na_galeria(VIDEOS / f"{v}.mp4", f"/sdcard/Movies/{v}.mp4")
    tocar("^Novo$"); tocar("^Slide vazio"); esperar("^Slide vazio 1, 3 slides$")
    tocar("^Adicionar$"); tocar("^Foto ou vídeo por cima"); escolher_videos(4); esperar("^Aba Vídeo$"); time.sleep(4); captura("w1-quatro")
    # centro de cada um na tela, com a mesa parada no último vídeo; posições vistas nas capturas
    lugares = {"A": (207, 744), "B": (540, 744), "C": (207, 1196), "D": (540, 1196)}
    def ir(n):
        adb("shell", "input", "tap", *map(str, lugares[n])); time.sleep(3)
    assert achar("^Som desligado$") is not None, "o último vídeo entrou com som junto do primeiro"
    ir("B"); tocar("^Som desligado$"); esperar("^Som ligado$"); captura("w2-som-no-b")
    ir("A"); assert achar("^Som desligado$") is not None, "dois vídeos ficaram com som"
    adb("shell", "input", "tap", "873", "744"); time.sleep(3)  # escolher o A rolou a mesa; voltar ao B desfaz
    assert achar("^Som ligado$") is not None, "o B perdeu o som"
    def mexe():
        """Quais vídeos mudaram de quadro em um segundo."""
        a = mesa(); time.sleep(1); b = mesa()
        def pedaco(m, x, y):
            # quase até as bordas: o número do quadro fica em cima e a barra que anda, embaixo
            return b"".join(m[((y - 300 + k) * 1080 + x - 150) * 4:((y - 300 + k) * 1080 + x + 150) * 4] for k in range(-204, 204, 4))
        return "".join(n for n, (x, y) in lugares.items() if pedaco(a, x, y) != pedaco(b, x, y))
    tocar("^Tocar$")
    for k in range(4):
        time.sleep(1); captura(f"w3-tocando-{k}")
    m = mexe(); assert m == "ABCD", f"só tocaram {m or 'nenhum'}"
    time.sleep(6); captura("w3-tocando-depois"); m = mexe(); assert m == "ABCD", f"depois de recomeçar, só tocam {m or 'nenhum'}"
    tocar("^Pausar$"); time.sleep(2); m = mexe(); assert m == "", f"não pausou {m}"
    # trocar um vídeo e desfazer com ele tocando: o que tocava não vale mais para o que voltou
    tocar("^Trocar vídeo$"); escolher_video(3); tocar("^Tocar$"); esperar("^Pausar$"); time.sleep(2); captura("w3-trocado")
    tocar("^Desfazer$"); time.sleep(3); captura("w3-desfeito"); assert achar("^Tocar$") is not None, "o vídeo trocado continuou tocando depois de desfazer"
    tocar("^Prévia$"); time.sleep(4); captura("w4-previa"); antes = mesa(); time.sleep(1); assert mesa() != antes, "a prévia não tocou"
    tocar("^Voltar a editar$"); time.sleep(2)
    assert exportar_slides(3, "varios-juntos") == ["01.jpg", "02.mp4", "03.jpg"]
    tocar("^Voltar aos projetos$"); tocar("^Abrir Post de"); time.sleep(4); captura("w5-reaberto"); tocar("^Voltar aos projetos$")
    print("vários vídeos: ok")
    # modelo que já nasce com lugar para vídeo, com quatro vídeos e três fotos escolhidos juntos
    tocar("^Novo$"); time.sleep(1); tocar("^Modelo pronto"); esperar("^Modelos$"); time.sleep(1)
    for _ in range(6):
        if achar("^Usar modelo Quatro cenas, 4 vídeos e 3 fotos") is not None:
            break
        arrastar(540, 2000, 540, 700, 900); time.sleep(1)
    arrastar(540, 2000, 540, 700, 900); time.sleep(1); captura("w6-galeria"); tocar("^Usar modelo Quatro cenas"); esperar("^Escolher várias$"); captura("w7a-vazio"); tocar("^Escolher várias$"); escolher_videos(4, fotos=3); captura("w7-modelo")
    adb("shell", "input", "tap", "175", "795"); esperar("^Aba Vídeo$"); time.sleep(3); captura("w8-video-do-modelo")
    tocar("^Tocar$", opcional=True); esperar("^Pausar$"); time.sleep(3); antes = mesa(); time.sleep(1); assert mesa() != antes, "os vídeos do modelo não tocaram"
    captura("w9-tocando"); tocar("^Pausar$")
    assert exportar_slides(3, "modelo-com-video") == ["01.mp4", "02.jpg", "03.jpg"]
    tocar("^Voltar aos projetos$"); print("modelo com vídeo: ok")


def mesa():
    return adb("exec-out", "screencap", bruto=True)[16 + 1080 * 4 * 300:16 + 1080 * 4 * 1600]


def fotos_na_galeria():
    # a última enviada aparece primeiro no seletor
    for i, f in enumerate(("paisagem_6", "ilustracao_retrato", "ilustracao_panorama")):
        t = time.time() - 300 + 60 * i
        os.utime(FOTOS / f"{f}.jpg", (t, t))
        adb("push", str(FOTOS / f"{f}.jpg"), f"/sdcard/Pictures/{f}.jpg")
        adb("shell", "content", "call", "--method", "scan_file", "--uri", "content://media", "--arg", f"/sdcard/Pictures/{f}.jpg", ok=True)
        time.sleep(2)


def esperar_versao_nova():
    """Se a busca sozinha falhar (limite de consultas do GitHub), insiste pelo botão, como uma pessoa faria."""
    fim = time.time() + 25
    while time.time() < fim:
        if achar("^Configurações, há uma versão nova$") is not None:
            captura("u0-ponto"); tocar("^Configurações"); return
        time.sleep(1)
    print("a busca sozinha não respondeu; tentando pelo botão")
    tocar("^Configurações"); captura("u0-sem-ponto")
    for _ in range(12):
        tocar("^Procurar$", prazo=10, opcional=True); time.sleep(5)
        if achar("^Atualizar$") is not None:
            return
        captura("u0-procurou")
        # o app só diz que não conseguiu; isto mostra o que o GitHub respondeu para o mesmo aparelho
        r = adb("shell", "curl -s -m 20 -o /dev/null -D - -w 'curl %{http_code} %{errormsg}' https://api.github.com/repos/Rafa-Russo/Tripti/releases/latest", ok=True)
        print("resposta no aparelho:", [l.strip() for l in r.splitlines() if re.match(r"(?i)http/|curl|x-ratelimit-(remaining|reset)|retry-after|date", l)]); time.sleep(45)
    raise SystemExit("a busca de versão não respondeu")


def permitir_instalar():
    """Libera "instalar apps desconhecidos". Logo depois de uma instalação, o Android às vezes esquece a permissão, então confere."""
    for _ in range(10):
        adb("shell", "appops", "set", APP, "REQUEST_INSTALL_PACKAGES", "allow"); time.sleep(2)
        r = adb("shell", "appops", "get", APP, "REQUEST_INSTALL_PACKAGES")
        if "allow" in r:
            return
    raise SystemExit(f"o Android não guardou a permissão de instalar: {r}")


def atualizar():
    """Usa a Release publicada no GitHub: recusa com a chave errada e instala com a certa."""
    outra, certa = sys.argv[2], sys.argv[3]
    fotos_na_galeria()
    def versao():
        return re.search(r"versionName=(\S+)", adb("shell", "dumpsys", "package", APP))[1]
    adb("uninstall", APP, ok=True)
    adb("install", outra)
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    esperar_versao_nova(); esperar(r"^Versão [\d.]+ disponível$"); captura("u1-aviso")
    tocar("^Atualizar$"); esperar("não foi assinada pela mesma chave", 90); captura("u2-recusada")
    assert versao() == "0.0.9"
    adb("uninstall", APP); adb("install", certa); antes = versao(); print("versão publicada antes:", antes)
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    esperar_versao_nova(); permitir_instalar(); tocar("^Atualizar$"); esperar("(?i)update this app|atualizar este app", 90); captura("u3-instalador")
    tocar("(?i)^(update|atualizar)$")
    fim = time.time() + 60
    while versao() == antes and time.time() < fim:
        time.sleep(2)
    print("versão depois de atualizar:", versao())
    assert versao() != antes, "a atualização não foi instalada"
    print("atualização: ok")
    # trabalho em andamento na versão publicada precisa sobreviver à versão nova
    adb("uninstall", APP); adb("install", sys.argv[4])
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity"); time.sleep(2)
    aquecer_seletor(); tocar("^Escolher fotos$"); escolher_no_seletor(3)
    adb("shell", "input", "keyevent", "KEYCODE_HOME"); time.sleep(2)
    adb("install", "-r", sys.argv[5])
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    esperar("^Projetos$"); time.sleep(2); captura("u4-trabalho-mantido")
    assert achar("^3 slides,") is not None, "o trabalho em andamento se perdeu na atualização"
    tocar("^Abrir Post de"); esperar("^Prévia$")
    print("trabalho mantido: ok")


def conferir_se_fechou():
    if re.search(rf"FATAL EXCEPTION[\s\S]{{0,400}}{APP}", adb("logcat", "-d")):
        raise SystemExit("o app fechou sozinho; veja o logcat")


def main():
    etapa = sys.argv[1]; assert etapa in ("editor", "videos", "sons", "varios"), f"etapa desconhecida: {etapa}"
    adb("install", "-r", sys.argv[2])
    fotos_na_galeria()
    adb("logcat", "-c")
    adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity")
    time.sleep(2)
    captura("1-inicio")
    aquecer_seletor()
    if etapa != "editor":
        tocar("^Começar com slides vazios$"); tocar("^Voltar aos projetos$")
        try:
            {"videos": videos, "sons": sons, "varios": varios}[etapa]()
        finally:
            conferir_se_fechou()
        print("tudo certo"); return
    tocar("^Escolher fotos$")
    escolher_no_seletor(3)
    captura("3-editor")
    tocar("^Aba Slides$"); tocar("Ocupar um slide a mais"); tocar("Ocupar um slide a mais")
    captura("4-tres-slides")
    rolagem()
    tocar("^Foto 2,"); tocar("^Aba Estilo$")
    for i, e in enumerate(("Moldura", "Mínima", "Polaroid", "Visor")):
        escolher_estilo(e)
        captura(f"5-{i + 1}-{e.lower().replace('í', 'i')}")
    tocar("^Aba Fundo$"); captura("6a-fundo"); tocar("^Aba Dados$"); captura("6c-dados"); tocar("^Editar dados da câmera$")
    captura("6-dados")
    tocar("^(Cancelar|CANCELAR)$")
    fila(); fichas()
    tocar("^Foto 3,"); tocar("^Aba Estilo$"); escolher_estilo("Moldura")
    tocar("^Foto 1,"); tocar("^Prévia$")
    captura("7-previa")
    for _ in range(3):
        adb("shell", "input", "swipe", "900", "1000", "150", "1000", "120")
        time.sleep(1)
    captura("8-previa-passou")
    # a capa na grade do perfil
    tocar("^Ver na grade do perfil$"); time.sleep(2); captura("8a-grade"); assert achar("^Exportar só este slide$") is None, "a grade não tem slide para exportar sozinho"
    adb("shell", "input", "keyevent", "KEYCODE_BACK"); time.sleep(1); esperar("^Ver na grade do perfil$")
    # um slide só, direto da prévia
    qual = int(re.search(r"slide (\d+)", esperar("^Prévia, slide \\d+").get("content-desc")).group(1))
    tocar("^Exportar só este slide$"); time.sleep(1)
    if achar("^Vai perder nitidez$") is not None:
        tocar("(?i)^exportar assim$")
    esperar("^1 slide na galeria$"); captura("8b-um-slide"); tocar("(?i)^fechar$")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "um")); limpar_exportados()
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
    escolher_estilo("Polaroid"); tocar("^Voltar aos projetos$")
    # o mais novo vem primeiro. O nome leva a data, e o teste pode passar da meia-noite no meio
    tocar("^Opções de Post de"); captura("12-opcoes"); tocar("^Renomear$")
    for _ in range(25):
        adb("shell", "input", "keyevent", "KEYCODE_DEL")
    digitar("Praia"); tocar("(?i)^salvar$")
    tocar("^Opções de Praia$"); tocar("^Duplicar$"); esperar("^Praia, cópia$")
    tocar("^Opções de Praia, cópia$"); tocar("^Apagar$"); captura("13-apagar"); tocar("(?i)^apagar$")
    time.sleep(2); captura("14-dois-projetos")
    assert achar("^Praia, cópia$") is None, "o projeto não foi apagado"
    tocar("^Abrir Post de"); time.sleep(3); captura("15-reaberto")
    n = len([x for x in tela() if (x.get("content-desc") or "").startswith("Foto ")])
    assert n == 3, f"o primeiro projeto voltou com {n} fotos"
    tocar("^Voltar aos projetos$"); tocar("^Configurações$"); captura("c1-configuracoes")
    chave = esperar("^Perguntar antes de apagar$"); assert chave.get("checked") == "false", "a escolha de não perguntar não foi guardada"
    tocar("^Voltar aos projetos$"); tocar("^Abrir Post de"); time.sleep(2)
    print("projetos: ok")
    adb("pull", "/sdcard/Pictures/Tripti", str(SAIDA / "slides"))
    conferir_se_fechou()
    l = sorted((SAIDA / "slides").rglob("*.jpg"))
    print("slides:", [p.name for p in l])
    assert len(l) == 5, "eram esperados 5 slides"
    um = list((SAIDA / "um").rglob("*.jpg")); assert len(um) == 1 and um[0].name.endswith(f"-{qual:02d}.jpg"), f"slide {qual}: {[p.name for p in um]}"
    assert um[0].read_bytes() == l[qual - 1].read_bytes(), "o slide sozinho saiu diferente do mesmo slide no carrossel"
    for p in l:
        b = p.read_bytes(); i = b.index(b"\xff\xc0")
        h, w = int.from_bytes(b[i + 5:i + 7], "big"), int.from_bytes(b[i + 7:i + 9], "big")
        assert (w, h) == (1080, 1440), f"{p.name}: {w} x {h}"
    falhas = []
    for etapa in (modelos, soltas, textos, stories, grade):
        # cada etapa começa da lista de projetos, e uma falha não impede a outra de rodar
        adb("shell", "am", "force-stop", APP); adb("shell", "am", "start", "-W", "-n", f"{APP}/.MainActivity"); esperar("^Projetos$")
        try:
            etapa()
        except (Exception, SystemExit) as e:
            captura(f"erro-{etapa.__name__}"); print(f"FALHOU {etapa.__name__}: {type(e).__name__} {e}"); falhas.append(etapa.__name__)
    conferir_se_fechou()
    if falhas:
        raise SystemExit(f"etapas com falha: {falhas}")
    print("tudo certo")


if __name__ == "__main__":
    try:
        atualizar() if sys.argv[1] == "--atualizar" else main()
    finally:
        (SAIDA / f"logcat-{sys.argv[1].strip('-')}.txt").write_text(adb("logcat", "-d", ok=True))
