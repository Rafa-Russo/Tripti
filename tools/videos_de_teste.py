"""Gera os vídeos de teste, com resposta conhecida: número do quadro em blocos, cores, detalhe fino e um bipe por segundo.

retrato.mp4  gravado deitado com aviso de giro, como faz o celular em pé
som_*        o mesmo tipo de vídeo com MP3, Opus, PCM de 96 kHz, AAC 5.1, FLAC e Vorbis
curto_*      o som acaba aos 0,6 s e a imagem segue até os 5 s
vario_*      quatro vídeos para o mesmo slide, com cor, duração e ritmo próprios; um deles não tem som
hdr.mp4      em HLG, com cores que precisam voltar iguais em SDR (em 8 bits, H.264)
hdr10_*.mp4  o mesmo em 10 bits, como o celular grava. AV1 em HLG e em PQ, a curva do HDR10 e do HDR10+, e VP9 em PQ,
             em que o decodificador do emulador não entrega os pixels. O celular usa HEVC, que o emulador não abre em 10 bits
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


def hdr(dez_bits=False):
    W, H, N = 1280, 720, 150
    M = np.array([[.6274, .3293, .0433], [.0691, .9195, .0114], [.0164, .0880, .8956]])

    def luz(rgb):
        c = np.asarray(rgb) / 255.0
        return np.where(c <= .04045, c / 12.92, ((c + .055) / 1.055) ** 2.4) @ M.T * 203 / 1000  # luz da tela, 1 = 1000 nits

    def pq(rgb):
        p = np.maximum(luz(rgb) / 10, 0) ** .1593017578125
        return ((.8359375 + 18.8515625 * p) / (1 + 18.6875 * p)) ** 78.84375

    def hlg(rgb):
        l = luz(rgb)
        y = l @ np.array([.2627, .678, .0593])
        e = l * np.maximum(y, 1e-9)[..., None] ** (1 / 1.2 - 1)
        return np.where(e <= 1 / 12, np.sqrt(3 * e), .17883277 * np.log(np.maximum(12 * e - .28466892, 1e-9)) + .55991073)
    base = np.zeros((H, W, 3), np.uint8)
    for i, c in enumerate(CORES):
        base[120 + i * 120:240 + i * 120] = c

    def quadros(curva):
        for n in range(N):
            f = base.copy(); numero(f, n)
            f[600:, 40 + n * 6:200 + n * 6] = 200
            yield (np.clip(curva(f), 0, 1) * 65535).round().astype("<u2")
    if dez_bits:
        av1 = ["-c:v", "libaom-av1", "-cpu-used", "6", "-crf", "14", "-b:v", "0"]
        for nome, curva, marca, como in (("hdr10_hlg", hlg, "arib-std-b67", av1), ("hdr10_pq", pq, "smpte2084", av1), ("hdr10_vp9", pq, "smpte2084", ["-c:v", "libvpx-vp9", "-profile:v", "2", "-crf", "14", "-b:v", "0", "-cpu-used", "3"])):
            rodar(["-f", "rawvideo", "-pix_fmt", "rgb48le", "-s", f"{W}x{H}", "-r", "30", "-i", "-", "-vf", "scale=out_color_matrix=bt2020:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p10le",
                   *como, "-g", "30", "-color_range", "tv", "-color_primaries", "bt2020", "-color_trc", marca, "-colorspace", "bt2020nc", str(S / f"{nome}.mp4")], quadros(curva))
        return
    rodar(["-f", "rawvideo", "-pix_fmt", "rgb48le", "-s", f"{W}x{H}", "-r", "30", "-i", "-",
           "-vf", "scale=out_color_matrix=bt2020:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p", "-c:v", "libx264", "-preset", "slow", "-crf", "12", "-color_range", "tv", "-color_primaries", "bt2020", "-color_trc", "arib-std-b67", "-colorspace", "bt2020nc", str(S / "hdr.mp4")], quadros(hlg))


def sons():
    """Vídeos curtos, cada um com o som em um formato e um tom próprio: esquerda no tom, direita uma quinta acima, um bipe por segundo."""
    def tom(f): return f"0.5*sin(2*PI*{f}*t)*lt(mod(t,1),0.25)"
    casos = [
        ("som_mp3.mp4", 400, "stereo", 44100, ["-c:v", "libx264", "-c:a", "libmp3lame", "-b:a", "128k"]),
        ("som_opus.webm", 500, "stereo", 48000, ["-c:v", "libvpx", "-b:v", "200k", "-c:a", "libopus", "-b:a", "96k"]),
        ("som_pcm_96k.mov", 600, "stereo", 96000, ["-c:v", "libx264", "-c:a", "pcm_s24le"]),
        ("som_51.mp4", 700, "5.1", 48000, ["-c:v", "libx264", "-c:a", "aac", "-b:a", "256k"]),
        ("som_flac.mkv", 800, "stereo", 48000, ["-c:v", "libx264", "-c:a", "flac"]),
        ("som_camera.mov", 1000, "stereo", 48000, ["-c:v", "libx264", "-c:a", "pcm_s16be"]),
        ("som_vorbis_22k.webm", 900, "mono", 22050, ["-c:v", "libvpx", "-b:v", "200k", "-c:a", "libvorbis"]),
    ]
    for i, (nome, f, canais, taxa, saida) in enumerate(casos):
        # no 5.1 só o canal do centro fala: se ele se perder, o vídeo fica mudo
        e = {"mono": tom(f), "stereo": f"{tom(f)}|{tom(f * 1.5)}", "5.1": f"0|0|{tom(f)}|0|0|0"}[canais]
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", f"color=c=0x{40 + i * 30:02x}6080:s=640x480:r=10:d=3.2", "-f", "lavfi", "-i", f"aevalsrc=exprs='{e}':c={canais}:s={taxa}:d=3.2",
                        "-pix_fmt", "yuv420p", *saida, str(S / nome)], check=True)


def curtos():
    for nome, som in (("curto_aac.mp4", "aac"), ("curto_mp3.mp4", "libmp3lame")):
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "testsrc=s=640x480:r=10:d=5", "-f", "lavfi", "-i", "sine=f=440:r=44100:d=0.6",
                        "-pix_fmt", "yuv420p", "-c:v", "libx264", "-c:a", som, str(S / nome)], check=True)


# nome: largura, altura, quadros por segundo, segundos, cor, tom do bipe
VARIOS = {"vario_a": (720, 960, 30, 7, (190, 48, 40), 500), "vario_b": (960, 720, 30, 3.5, (28, 44, 110), 800),
          "vario_c": (720, 960, 24, 4, (224, 172, 138), None), "vario_d": (720, 720, 30, 3, (40, 160, 60), 1100)}


def varios():
    for nome, (w, h, fps, s, cor, tom) in VARIOS.items():
        def quadros():
            for n in range(round(fps * s)):
                f = np.full((h, w, 3), cor, np.uint8)
                for b in range(8):
                    f[40:120, 40 + b * 80:120 + b * 80] = 230 if n >> b & 1 else 20
                f[h - 100:h - 40, 40 + n % 60 * 10:80 + n % 60 * 10] = 240
                yield f
        som = [] if tom is None else ["-f", "lavfi", "-i", f"aevalsrc='0.5*sin(2*PI*{tom}*t)*lt(mod(t,1),0.25)':s=48000:d={s}"]
        rodar(["-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{w}x{h}", "-r", str(fps), "-i", "-", *som,
               "-vf", "scale=out_color_matrix=bt709:out_range=tv:flags=accurate_rnd+full_chroma_int,format=yuv420p", "-c:v", "libx264", "-crf", "16", "-g", "48", "-bf", "2",
               "-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709", "-color_range", "tv", *(["-c:a", "aac", "-b:a", "96k"] if som else []), str(S / f"{nome}.mp4")], quadros())


S.mkdir(parents=True, exist_ok=True)
if len(sys.argv) < 2 or sys.argv[1] == 'retrato':
    retrato()
if len(sys.argv) < 2 or sys.argv[1] == 'hdr':
    hdr()
if len(sys.argv) < 2 or sys.argv[1] == 'hdr10':
    hdr(dez_bits=True)
if len(sys.argv) < 2 or sys.argv[1] == 'sons':
    sons()
if len(sys.argv) < 2 or sys.argv[1] == 'curtos':
    curtos()
if len(sys.argv) < 2 or sys.argv[1] == 'varios':
    varios()
