"""Reprova texto que uma pessoa não vê, mas uma IA lê, e arquivos trocados do Gradle.

Uma instrução escondida em caracteres invisíveis ou em um comentário de Markdown passa pela revisão de quem lê na tela.
Uso: python3 tools/conferir_repositorio.py
"""
import hashlib, re, subprocess, sys, unicodedata
from pathlib import Path

GRADLE = "ad16bca46cb71bb5887c546860d93992aeee35c1fdaf4a242b0a612375d937e0"  # publicado em gradle.org/release-checksums
# o arquivo inteiro, porque há mais de um jeito de escrever a mesma chave; o endereço e o hash mudam juntos quando a versão do Gradle muda
WRAPPER = r"""
distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.11.1-bin.zip
distributionSha256Sum=f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6
networkTimeout=10000
validateDistributionUrl=true
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
"""
INVISIVEIS = [(0x00AD, 0x00AD), (0x034F, 0x034F), (0x061C, 0x061C), (0x115F, 0x1160), (0x17B4, 0x17B5), (0x180B, 0x180F), (0x200B, 0x200F), (0x2028, 0x202E), (0x2060, 0x206F),
              (0x3164, 0x3164), (0xFE00, 0xFE0F), (0xFEFF, 0xFEFF), (0xFFA0, 0xFFA0), (0xFFF0, 0xFFFB), (0xE0000, 0xE0FFF)]


def problemas(nome, texto):
    for n, linha in enumerate(texto.split("\n"), 1):
        for c in linha:
            o = ord(c)
            if any(a <= o <= b for a, b in INVISIVEIS) or (unicodedata.category(c) in ("Cc", "Cf") and c not in "\t\r"):
                yield f"{nome}:{n}: caractere invisível U+{o:04X}"
                break
    if nome.lower().endswith((".md", ".markdown")):
        # tudo que o Markdown não mostra na página: comentário, tag escondida e referência sem uso
        for m in re.finditer(r"<!--|<[^>]*\b(hidden|display:\s*none)|^\[(//|comment|_)\]:", texto, re.I | re.M):
            yield f"{nome}:{texto[:m.start()].count(chr(10)) + 1}: texto que não aparece na página"


def main():
    ruins = []
    for f in subprocess.run(["git", "ls-files", "-z"], capture_output=True, check=True).stdout.decode().split("\0"):
        p = Path(f)
        if not f or not p.is_file():
            continue
        ruins += [f"nome de arquivo com caractere invisível: {f!r}"] if any(True for _ in problemas("", f)) else []
        b = p.read_bytes()
        if b"\0" in b[:8192]:
            continue
        try:
            ruins += problemas(f, b.decode("utf-8"))
        except UnicodeDecodeError:
            ruins.append(f"{f}: não é texto UTF-8")
    if hashlib.sha256(Path("gradle/wrapper/gradle-wrapper.jar").read_bytes()).hexdigest() != GRADLE:
        ruins.append("gradle/wrapper/gradle-wrapper.jar não é o oficial")
    if Path("gradle/wrapper/gradle-wrapper.properties").read_text().split() != WRAPPER.split():
        ruins.append("gradle-wrapper.properties é diferente do esperado, que está em tools/conferir_repositorio.py")
    print("\n".join(ruins) or "repositório: ok")
    sys.exit(bool(ruins))


if __name__ == "__main__":
    main()
