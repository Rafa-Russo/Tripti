"""Gera os vídeos de teste, com resposta conhecida: número do quadro em blocos, cores, detalhe fino e um bipe por segundo.

retrato.mp4  gravado deitado com aviso de giro, como faz o celular em pé
hdr.mp4      em HLG, com cores que precisam voltar iguais em SDR (em 8 bits, porque o emulador não abre 10)
"""
import subprocess, sys
from pathlib import Path
import cv2
import numpy as np

R = Path(__file__).parent.parent / "core/src/test/resources"
S = R / "videos"
CORES = [(128, 128, 128), (224, 172, 138), (28, 44, 110), (32, 32, 36), (190, 48, 40)]
SOM = "aevalsrc='0.4*sin(2*PI*660*t)*exp(-14*mod(t,1))':s=48000:d={}"


def numero(f, n):
    for b in range(8):
        f[0:100, 40 + b * 100:140 + b * 100] = 230 if n >> b & 1 else 20


def rodar(args, quadros):
    p = subprocess.Popen(["ffmpeg", "-v", "error", "-y", *args], stdin=subprocess.PIPE)
    for q in quadros:
        p.stdin.write(q.tobytes())
    p.stdin.close(); assert p.wait() == 0


def retrato():
    W, H, N = 1080, 1920, 150
    base = np.full((H, W, 3), 70, np.uint8)
    for i, c in enumerate(CORES):
        base[140 + i * 70:210 + i * 70] = c
    y, x = np.mgrid[0:480, 0:W]
    base[540:1020] = (128 + 70 * np.cos(((x - W / 2) ** 2 + (y - 240) ** 2) / 620.0))[..., None].astype(np.uint8)  # círculos cada vez mais finos
    foto = cv2.cvtColor(cv2.imread(str(R / "fotos/paisagem_1.jpg")), cv2.COLOR_BGR2RGB)
    base[:24, :24] = 255, 0, 0; base[-24:, -24:] = 0, 0, 255

    def quadros():
        for n in range(N):
            f = base.copy(); numero(f, n)
            v = n if n < N // 2 else N - 1 - n
            f[1060:1860, 40:1040] = foto[200 + v:1000 + v, 300 + 2 * v:1300 + 2 * v]
            yield cv2.rotate(f, cv2.ROTATE_90_COUNTERCLOCKWISE)  # como o sensor do celular entrega
    t = "/tmp/deitado.mp4"
    rodar(["-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{H}x{W}", "-r", "30", "-i", "-", "-f", "lavfi", "-i", SOM.format(5),
           "-vf", "scale=out_color_matrix=bt709:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p", "-c:v", "libx264", "-preset", "slow", "-crf", "20", "-g", "60",
           "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv", "-c:a", "aac", "-b:a", "96k", "-shortest", t], quadros())
    subprocess.run(["ffmpeg", "-v", "error", "-y", "-display_rotation", "-90", "-i", t, "-c", "copy", str(S / "retrato.mp4")], check=True)


def hdr():
    W, H, N = 1280, 720, 150
    M = np.array([[.6274, .3293, .0433], [.0691, .9195, .0114], [.0164, .0880, .8956]])

    def hlg(rgb):
        c = np.asarray(rgb) / 255.0
        l = np.where(c <= .04045, c / 12.92, ((c + .055) / 1.055) ** 2.4) @ M.T * 203 / 1000  # luz da tela, 1 = 1000 nits
        y = l @ np.array([.2627, .678, .0593])
        e = l * np.maximum(y, 1e-9)[..., None] ** (1 / 1.2 - 1)
        return np.where(e <= 1 / 12, np.sqrt(3 * e), .17883277 * np.log(np.maximum(12 * e - .28466892, 1e-9)) + .55991073)
    base = np.zeros((H, W, 3), np.uint8)
    for i, c in enumerate(CORES):
        base[120 + i * 120:240 + i * 120] = c

    def quadros():
        for n in range(N):
            f = base.copy(); numero(f, n)
            f[600:, 40 + n * 6:200 + n * 6] = 200
            yield (np.clip(hlg(f), 0, 1) * 65535).round().astype("<u2")
    rodar(["-f", "rawvideo", "-pix_fmt", "rgb48le", "-s", f"{W}x{H}", "-r", "30", "-i", "-",
           "-vf", "scale=out_color_matrix=bt2020:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p", "-c:v", "libx264", "-preset", "slow", "-crf", "12", "-color_range", "tv", "-color_primaries", "bt2020", "-color_trc", "arib-std-b67", "-colorspace", "bt2020nc", str(S / "hdr.mp4")], quadros())


S.mkdir(parents=True, exist_ok=True)
if len(sys.argv) < 2 or sys.argv[1] == 'retrato':
    retrato()
if len(sys.argv) < 2 or sys.argv[1] == 'hdr':
    hdr()
