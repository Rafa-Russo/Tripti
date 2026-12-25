# Lançamento

## Gerar uma versão

1. Aumente `versao` em `gradle.properties`.
2. Faça commit e push na `main`.

O workflow roda os testes de qualidade, compila o APK e guarda em Actions > Artifacts.
Com a chave configurada, também cria a Release `v<versão>`. O `versionCode` é o número da execução.

## Teste no emulador

O workflow "Testar no emulador" instala o APK em um Android 15, escolhe fotos, troca de estilo, exporta, fecha e reabre o app.
As capturas de tela e os slides ficam na branch `capturas`, que é substituída a cada execução.

## Assinatura

O workflow lê os mesmos Secrets do repositório do Paciência:

| Secret | Conteúdo |
| --- | --- |
| `KEYSTORE_BASE64` | arquivo `.jks` codificado em base64 |
| `KEYSTORE_PASSWORD` | senha do keystore |
| `KEY_PASSWORD` | senha da chave |
| `KEY_ALIAS` | apelido da chave |

Sem eles, o APK sai com uma chave de teste que muda a cada execução. Serve para experimentar, mas cada versão nova obriga a desinstalar a anterior, e o rascunho se perde.

Antes de publicar, o workflow confere se o APK saiu com o certificado do Tripti. Se a chave for trocada, atualize `CERTIFICADO` em `build-apk.yml`.

Para gerar uma chave nova:

```
keytool -genkeypair -v -keystore tripti-release.jks -alias tripti -keyalg EC -groupname secp256r1 -validity 10000
base64 -w0 tripti-release.jks
```

O repositório é público: o `.jks`, as senhas e fotos pessoais nunca entram em um commit. O `.gitignore` já barra arquivos de chave.
