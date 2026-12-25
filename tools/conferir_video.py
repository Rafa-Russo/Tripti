"""Confere os MP4 que o app exportou no emulador contra uma conta independente, feita direto do vídeo de teste.

Uso: python3 tools/conferir_video.py pasta-das-capturas     (precisa de ffmpeg, numpy e opencv)
"""
import json, subprocess, sys
from pathlib import Path
import cv2
import numpy as np

R = Path(__file__).parent.parent / "core/src/test/resources/videos"
CAP = Path(sys.argv[1])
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


def conferir(p, lugar, recorte, origem, tam, nome, numerado=True, tampa=0):
    """[lugar] é onde o vídeo aparece no slide; [recorte], a parte do original."""
    v, a = ler(p); W, H = v["width"], v["height"]
    x, y, w, h = lugar; rx, ry, rw, rh = recorte; e = w / rw
    exige((W, H) == (1080, 1440) and v["codec_name"] == "h264", f"{nome}: {v['codec_name']} {v.get('profile')} {W} x {H}, {int(v['bit_rate']) / 1e6:.1f} Mbps, som {a and a['codec_name']}")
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


p = next((CAP / "video-por-cima").rglob("*02.mp4"))
fs, ns = conferir(p, (260, 222, 560, 996), (0, 0, 1080, 1920), R / "retrato.mp4", (1080, 1920), "por-cima")
exige((fs[5][100, 100] > 250).all() and (fs[5][10, 1070] > 250).all(), "por-cima: fundo branco continua branco")
bipe(p, ns[0])
p = next((CAP / "video-e-foto").rglob("*04.mp4"))
fs, _ = conferir(p, (0, 0, 1080, 1440), (0, 240, 1080, 1440), R / "retrato.mp4", (1080, 1920), "slide-inteiro", numerado=False, tampa=300)
j = cv2.imread(str(next((CAP / "video-e-foto").rglob("*03.jpg"))))[:, :, ::-1].astype(float)
d = [abs(j[a - 4:a + 4, 1072:1079].mean((0, 1)) - fs[60][a - 4:a + 4, 1:8].mean((0, 1))).max() for a in range(390, 1040, 25)]
exige(np.median(d) <= 3, f"emenda da foto entre JPEG e MP4: diferença típica de {np.median(d):.1f}, maior de {max(d):.1f} em 255")

# HDR na Polaroid: 1280 x 720 enche 840 x 990 pela altura
p = next((CAP / "video-hdr").rglob("*01.mp4")); v, _ = ler(p); f = list(quadros(p, 1080, 1440))[60]
e = 990 / 720; dif = np.array([f[int(120 + (180 + k * 120) * e) - 5:int(120 + (180 + k * 120) * e) + 5, 300:700].mean((0, 1)) - c for k, c in enumerate(CORES[:4])])
exige(v.get("color_transfer") in (None, "bt709", "smpte170m") and abs(dif).max() <= 8, f"hdr: virou SDR com diferença máxima de {abs(dif).max():.1f} em 255 {dif.round(1).tolist()}")
sys.exit(f"{len(falhas)} falha(s)" if falhas else 0)
