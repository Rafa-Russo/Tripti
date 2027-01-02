"""Confere os MP4 que o app exportou no emulador contra uma conta independente, feita direto do vídeo de teste.

Uso: python3 tools/conferir_video.py videos|sons|varios pasta-das-capturas     (precisa de ffmpeg, numpy e opencv)
"""
import json, subprocess, sys
from pathlib import Path
import cv2
import numpy as np

R = Path(__file__).parent.parent / "core/src/test/resources/videos"
ETAPA, CAP = sys.argv[1], Path(sys.argv[2])
assert ETAPA in ("videos", "sons", "varios")
CORES = np.array([(128, 128, 128), (224, 172, 138), (28, 44, 110), (32, 32, 36), (190, 48, 40)], float)
falhas = []


def exige(ok, texto):
    print(("ok    " if ok else "FALHA ") + texto)
    if not ok:
        falhas.append(texto)


def ler(p):
    s = json.loads(subprocess.run(["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", str(p)], capture_output=True, check=True).stdout)
    v = next(x for x in s["streams"] if x["codec_type"] == "video"); a = next((x for x in s["streams"] if x["codec_type"] == "audio"), None)
    return v, a


def tempos(p):
    r = subprocess.run(["ffprobe", "-v", "error", "-select_streams", "v", "-show_entries", "frame=pts_time", "-of", "csv=p=0", str(p)], capture_output=True, check=True).stdout.decode()
    return np.array([float(x.strip(",")) for x in r.split() if x.strip(",")])


def quadros(p, w, h):
    m = "bt709"
    d = subprocess.Popen(["ffmpeg", "-v", "error", "-i", str(p), "-vf", f"scale=in_color_matrix={m}:in_range=tv:flags=accurate_rnd+full_chroma_int+full_chroma_inp,format=rgb24", "-fps_mode", "passthrough", "-f", "rawvideo", "-"], stdout=subprocess.PIPE)
    while True:
        b = d.stdout.read(w * h * 3)
        if len(b) < w * h * 3:
            break
        yield np.frombuffer(b, np.uint8).reshape(h, w, 3)


def linear(c):
    c = c / 255.0
    return np.where(c <= .04045, c / 12.92, ((c + .055) / 1.055) ** 2.4)


def srgb(l):
    l = np.clip(l, 0, 1)
    return np.where(l <= .0031308, l * 12.92, 1.055 * l ** (1 / 2.4) - .055) * 255


def pesos(ini, tam, saida, limite):
    s = tam / saida; f = max(1, s); m = np.zeros((saida, limite), np.float32)
    for i in range(saida):
        c = ini + (i + .5) * s - .5
        j = np.arange(max(0, int(np.ceil(c - 3 * f))), min(limite - 1, int(np.floor(c + 3 * f))) + 1)
        x = (j - c) / f; w = np.sinc(x) * np.sinc(x / 3); m[i, j] = w / w.sum()
    return m


def reduzir(f, r, w, h):
    x, y, rw, rh = r
    a = pesos(x, rw, w, f.shape[1]); b = pesos(y, rh, h, f.shape[0])
    l = linear(f.astype(np.float32)).astype(np.float32)
    return srgb(np.stack([b @ l[..., k] @ a.T for k in range(3)], -1))


def numero(f, x, y, e):
    """Lê o número do quadro nos blocos do topo do vídeo de teste."""
    n = 0
    for b in range(8):
        cx = int(x + (90 + b * 100) * e); cy = int(y + 50 * e)
        n |= int(f[cy - 3:cy + 4, cx - 3:cx + 4].mean() > 125) << b
    return n


def conferir(p, lugar, recorte, origem, tam, nome, numerado=True, tampa=0, altura=1440):
    """[lugar] é onde o vídeo aparece no slide; [recorte], a parte do original."""
    v, a = ler(p); W, H = v["width"], v["height"]
    x, y, w, h = lugar; rx, ry, rw, rh = recorte; e = w / rw
    exige((W, H) == (1080, altura) and v["codec_name"] == "h264", f"{nome}: {v['codec_name']} {v.get('profile')} {W} x {H}, {int(v['bit_rate']) / 1e6:.1f} Mbps, som {a and a['codec_name']}")
    exige(v.get("color_space") == "bt709" and v.get("color_range", "tv") == "tv", f"{nome}: cor marcada como {v.get('color_space')} {v.get('color_range')}")
    t = tempos(p); d = np.diff(t)
    exige(t[0] < .04 and abs(d - 1 / 30).max() < .004, f"{nome}: {len(t)} quadros, passo de {d.min() * 1000:.1f} a {d.max() * 1000:.1f} ms, começa em {t[0]:.3f} s")
    # sem o número à vista, vale a posição; a comparação com o original pega qualquer troca
    fs = list(quadros(p, W, H)); ns = [numero(f, x - rx * e, y - ry * e, e) if numerado else i for i, f in enumerate(fs)]
    exige(all(b - c == 1 for c, b in zip(ns, ns[1:])), f"{nome}: quadros {ns[0]} a {ns[-1]}, em ordem e sem falta")
    orig = {}
    for n, f in enumerate(quadros(origem, *tam)):
        if n in (ns[0], ns[len(ns) // 2]):
            orig[n] = f
    psnr = []; cor = []
    for i in (0, len(ns) // 2):
        certo = reduzir(orig[ns[i]], recorte, w, h); veio = fs[i][y:y + h, x:x + w].astype(float)
        certo, veio = certo[:, tampa:], veio[:, tampa:]  # o que uma foto cobre fica de fora
        psnr.append(10 * np.log10(65025 / ((certo - veio) ** 2).mean()))
        for k, c in enumerate(CORES):
            cy = int(y + (175 + k * 70 - ry) * e)
            if y + 4 < cy < y + h - 4:
                cor.append(veio[cy - y - 3:cy - y + 4, w // 4:w // 2].mean((0, 1)) - certo[cy - y - 3:cy - y + 4, w // 4:w // 2].mean((0, 1)))
        cv2.imwrite(str(CAP / f"conf-{nome}-{i}.png"), np.hstack([certo, veio])[:, :, ::-1])
    cor = np.array(cor)
    exige(min(psnr) > 30, f"{nome}: igual à conta independente em {min(psnr):.1f} dB")
    exige(len(cor) and abs(cor).max() <= 4, f"{nome}: cores com diferença máxima de {abs(cor).max():.1f} em 255 {cor.round(1).tolist()[:5]}")
    if a:
        exige(abs(float(a["duration"]) - float(v["duration"])) < .12, f"{nome}: imagem {float(v['duration']):.2f} s, som {float(a['duration']):.2f} s")
    return fs, ns


def bipe(p, primeiro):
    """O bipe toca a cada segundo cheio do original; o primeiro tem que cair onde o número do quadro manda."""
    r = np.frombuffer(subprocess.run(["ffmpeg", "-v", "error", "-i", str(p), "-ac", "1", "-ar", "8000", "-f", "f32le", "-"], capture_output=True).stdout, np.float32)
    e = np.abs(r); picos = [i / 8000 for i in range(400, len(e) - 80) if e[i:i + 80].max() > .2 and e[i - 400:i].max() < .06]
    certo = (-primeiro / 30) % 1
    exige(bool(picos) and abs(picos[0] - certo) < .06, f"som: bipe em {picos[0] if picos else None}, esperado em {certo:.3f} s")


def videos():
    p = next((CAP / "video-por-cima").rglob("*02.mp4"))
    fs, ns = conferir(p, (260, 222, 560, 996), (0, 0, 1080, 1920), R / "retrato.mp4", (1080, 1920), "por-cima")
    exige((fs[5][100, 100] > 250).all() and (fs[5][10, 1070] > 250).all(), "por-cima: fundo branco continua branco")
    bipe(p, ns[0])
    # o mesmo slide salvo como story: 240 px mais para baixo, com o fundo enchendo as sobras
    p = next((CAP / "video-story").rglob("tripti-story-*.mp4"))
    fs, ns = conferir(p, (260, 462, 560, 996), (0, 0, 1080, 1920), R / "retrato.mp4", (1080, 1920), "story", altura=1920)
    exige((fs[5][[20, 1900]][:, [100, 900]] > 250).all(), "story: as sobras têm o fundo do slide"); bipe(p, ns[0])
    p = next((CAP / "video-story-cheio").rglob("*02.mp4"))
    conferir(p, (0, 0, 1080, 1920), (0, 0, 1080, 1920), R / "retrato.mp4", (1080, 1920), "story cheio", altura=1920)
    p = next((CAP / "video-e-foto").rglob("*04.mp4"))
    fs, _ = conferir(p, (0, 0, 1080, 1440), (0, 240, 1080, 1440), R / "retrato.mp4", (1080, 1920), "slide-inteiro", numerado=False, tampa=300)
    j = cv2.imread(str(next((CAP / "video-e-foto").rglob("*03.jpg"))))[:, :, ::-1].astype(float)
    d = [abs(j[a - 4:a + 4, 1072:1079].mean((0, 1)) - fs[60][a - 4:a + 4, 1:8].mean((0, 1))).max() for a in range(390, 1040, 25)]
    exige(np.median(d) <= 3, f"emenda da foto entre JPEG e MP4: diferença típica de {np.median(d):.1f}, maior de {max(d):.1f} em 255")

    # HDR na Polaroid: 1280 x 720 enche 840 x 990 pela altura. Uma barra anda sobre o vermelho, então vale o lado em que ela não está
    def na_polaroid(f, x0=0, y0=0, k=1.0):
        e = 990 / 720; l = []
        for i in range(5):
            y = 120 + (180 + i * 120 if i < 4 else 660) * e
            lados = [(300, 700)] if i < 4 else [(135, 255), (720, 900)]
            l.append(min((f[int(y0 + (y - 5) * k):int(y0 + (y + 5) * k), int(x0 + a * k):int(x0 + b * k)].reshape(-1, 3).astype(float).mean(0) - CORES[i] for a, b in lados), key=lambda d: abs(d).max()))
        return np.array(l)

    for nome, pasta, telas in (("hdr de 8 bits", "video-hdr", ["v9-hdr", "v9-hdr-tocando"]), ("hlg de 10 bits", "video-hdr10-hlg", ["v11-hlg-parado"]), ("pq de 10 bits", "video-hdr10-pq", ["v11-pq-parado"]), ("pq de 10 bits sem os pixels", "video-hdr10-vp9", ["v11-vp9-parado", "v11-vp9-tocando"])):
        p = next((CAP / pasta).rglob("*01.mp4")); v, _ = ler(p); dif = na_polaroid(list(quadros(p, 1080, 1440))[20])
        exige(v.get("color_transfer") in (None, "bt709", "smpte170m") and abs(dif).max() <= 8, f"{nome}: virou SDR com diferença máxima de {abs(dif).max():.1f} em 255 {dif.round(1).tolist()}")
        for t in telas:
            # o slide aparece sozinho na mesa, com 72% da largura da tela, no meio
            g = cv2.imread(str(CAP / f"{t}.png"))[:, :, ::-1]; L = g.shape[1]; k = .72 * L / 1080
            meio = np.where((g[:, 40] == 0x70).all(1))[0]; y = (meio.min() + meio.max()) / 2
            dif = na_polaroid(g, L / 2 - 540 * k, y - 720 * k, k); exige(abs(dif).max() <= 10, f"{nome}: {t} com diferença máxima de {abs(dif).max():.1f} em 255 {dif.round(1).tolist()}")
    # a prévia tocando tem que ter o mesmo vermelho da imagem parada
    u, w = (cv2.imread(str(CAP / f"{n}.png"))[790:802, 480:600, ::-1].astype(float).mean((0, 1)) for n in ("v1-por-cima", "v3-tocando"))
    exige(abs(u - w).max() <= 5 and abs(u - CORES[4]).max() <= 5, f"prévia: vermelho parado {u.round().tolist()}, tocando {w.round().tolist()}")


def sons():
    # cada som de teste tem um tom: 400, 500... na esquerda e uma quinta acima na direita
    vistos = {}
    for p in sorted((CAP / "video-sons").rglob("*.mp4")):
        _, a = ler(p)
        if a is None:
            exige(False, f"som: {p.name} saiu mudo"); continue
        c = int(a["channels"]); t = int(a["sample_rate"])
        x = np.frombuffer(subprocess.run(["ffmpeg", "-v", "error", "-i", str(p), "-f", "f32le", "-"], capture_output=True).stdout, np.float32).reshape(-1, c)
        trecho = x[int(t * 1.06):int(t * 1.2)]; fr = np.fft.rfftfreq(len(trecho) * 8, 1 / t)
        tons = [float(fr[np.abs(np.fft.rfft(trecho[:, k] * np.hanning(len(trecho)), len(trecho) * 8)).argmax()]) for k in range(c)]
        f = round(tons[0] / 100) * 100; vistos[f] = p.name
        certo = [f] * c if f in (700, 900) else [f, f * 1.5]
        # onde o bipe do segundo 1 encaixa melhor. MP3, Opus e Vorbis têm folga própria, que o Android desconta com erro de até 12 ms;
        # nos outros o encaixe tem que ser exato. Fora de sincronia começa a ser notado perto de 45 ms
        ini = int(.85 * t); y = x[ini:ini + int(.6 * t), 0] * np.exp(-2j * np.pi * f * np.arange(int(.6 * t)) / t)
        atraso = (np.abs(np.convolve(y, np.ones(int(.25 * t)), "valid")).argmax() + ini) / t - 1; volume = float(np.abs(x).max())
        exige(a["codec_name"] == "aac" and c <= 2 and t <= 48000 and max(abs(u - v) for u, v in zip(tons, certo)) < 6 and abs(atraso) < (.015 if f in (400, 500, 900) else .003) and volume > .12,
              f"som {f} Hz: {a['codec_name']} {a.get('profile')} {t} Hz {c} canal(is), tons {[round(u) for u in tons]}, atraso de {atraso * 1000:.1f} ms, volume {volume:.2f}, {float(a['duration']):.2f} s")
    exige(sorted(vistos) == [400, 500, 600, 700, 800, 900, 1000], f"som: formatos que saíram: {sorted(vistos)}")

    # o som destes acaba antes do trecho escolhido
    l = sorted((CAP / "video-som-curto").rglob("*.mp4")); exige(len(l) == 2, f"som curto: {len(l)} vídeos")
    for p in l:
        v, a = ler(p); n = len(list(quadros(p, v["width"], v["height"])))
        exige(a is None and 2.5 < float(v["duration"]) < 4.3 and abs(n / 10 - float(v["duration"])) < .15, f"som curto: {p.name} com {n} quadros em {float(v['duration']):.2f} s, sem trilha de som")


def varios():
    """Quatro vídeos no mesmo slide. O slide dura o mais longo, os outros recomeçam, e só o vídeo B fala."""
    p = next((CAP / "varios-juntos").rglob("*02.mp4")); v, a = ler(p); W, H = v["width"], v["height"]
    t = tempos(p); d = np.diff(t); fs = list(quadros(p, W, H))
    exige((W, H) == (1080, 1440) and len(fs) == 210 and abs(d - 1 / 30).max() < .004 and abs(float(v["duration"]) - 7) < .02, f"vários: {len(fs)} quadros em {float(v['duration']):.2f} s, passo de {d.min() * 1000:.1f} a {d.max() * 1000:.1f} ms")
    casos = {"A": ((720, 960), 30, 7, (190, 48, 40)), "B": ((960, 720), 30, 3.5, (28, 44, 110)), "C": ((720, 960), 24, 4, (224, 172, 138)), "D": ((720, 720), 30, 3, (40, 160, 60))}
    for i, (nome, ((w, h), fps, s, cor)) in enumerate(casos.items()):
        # duas colunas de 480 por 660, com margem de 48 e vão de 24
        lw = min(480, 660 * w / h); e = lw / w; x = 48 + i % 2 * 504 + 240 - lw / 2; y = 48 + i // 2 * 684 + (660 - h * e) / 2
        def lido(f):
            return sum(int(f[int(y + 80 * e) - 3:int(y + 80 * e) + 4, int(x + (80 + b * 80) * e) - 3:int(x + (80 + b * 80) * e) + 4].mean() > 125) << b for b in range(8))
        veio = np.array([lido(f) for f in fs]); certo = np.array([int((k / 30 % s) * fps + 1e-3) for k in range(len(fs))])
        exige((veio == certo).all(), f"vários: {nome} com o quadro certo em {(veio == certo).sum()} de {len(fs)}, {'recomeça ' + str(int(np.ceil(7 / s)) - 1) + ' vez(es)' if s < 7 else 'sem recomeçar'}")
        c = np.array([f[int(y + h * e * .5) - 20:int(y + h * e * .5) + 20, int(x + lw / 2) - 60:int(x + lw / 2) + 60].mean((0, 1)) for f in fs[::15]])
        exige(abs(c - cor).max() <= 4, f"vários: cor de {nome} com diferença máxima de {abs(c - cor).max():.1f} em 255")
        fora = fs[100][max(0, int(y) - 12):int(y) - 4, int(x) + 5:int(x + lw) - 5]
        exige(fora.min() > 245, f"vários: {nome} não passa do lugar dele")
    exige(a is not None, "vários: tem som")
    if a:
        s = np.frombuffer(subprocess.run(["ffmpeg", "-v", "error", "-i", str(p), "-ac", "1", "-ar", "48000", "-f", "f32le", "-"], capture_output=True).stdout, np.float32); n = 480
        def nivel(f):  # quanto há de cada tom, a cada 10 ms
            k = len(s) // n; z = s[:k * n].reshape(k, n) * np.exp(-2j * np.pi * f * np.arange(k * n).reshape(k, n) / 48000); return 2 * abs(z.mean(1))
        b = nivel(800); toca = b > .2; m = (np.arange(len(b)) + .5) / 100; certo = (m % 3.5) % 1 < .25
        borda = np.minimum((m % 3.5) % 1, abs((m % 3.5) % 1 - .25)) < .03
        exige((toca == certo)[~borda].all() and abs(len(s) / 48000 - 7) < .06, f"vários: a fala de B no tempo certo em {(toca == certo)[~borda].mean() * 100:.1f}% dos pontos, {len(s) / 48000:.2f} s")
        exige(max(nivel(500)[toca & ~borda].max(), nivel(1100)[toca & ~borda].max(), nivel(500)[~toca & ~borda].max(), nivel(1100)[~toca & ~borda].max()) < .02, "vários: os outros vídeos ficaram mudos")
        silencio = ~certo & ~borda; exige(np.abs(s[:len(b) * n]).reshape(-1, n).max(1)[silencio].max() < .02, "vários: sem estalo quando o som recomeça")


{"videos": videos, "sons": sons, "varios": varios}[ETAPA]()
sys.exit(f"{len(falhas)} falha(s)" if falhas else 0)
