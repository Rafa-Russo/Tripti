# Lançamento

## Gerar uma versão

1. Aumente `versao` em `gradle.properties`.
2. Faça commit e push na `main`.

O workflow roda os testes de qualidade, compila o APK e guarda em Actions > Artifacts.
Com a chave configurada, também cria a Release `v<versão>`. O `versionCode` é o número da execução.

## Teste no emulador

O workflow "Testar no emulador" instala o APK em um Android 15, escolhe fotos, troca de estilo, exporta, fecha e reabre o app.
As capturas de tela e os slides ficam na branch `capturas`, que é substituída a cada execução.

## Atualização pelo app

O app consulta `releases/latest` do GitHub 4 segundos depois de abrir, no máximo uma vez a cada 20 horas, ou quando a pessoa toca em "Procurar", nas Configurações. Havendo versão nova, aparece um ponto no botão de Configurações.
As regras são as mesmas do Paciência. A versão só é oferecida se a tag, o nome do arquivo, o link e o tamanho estiverem no formato esperado e houver um SHA-256: o que o GitHub calcula, o que o workflow escreve nas notas, ou os dois iguais.

Depois de baixar, e antes de abrir o instalador, o app confere:

1. tamanho e SHA-256 do arquivo;
2. se o pacote é o próprio Tripti;
3. se a versão é maior que a instalada e é a anunciada;
4. se a assinatura é a mesma do app instalado.

Se algo não bate, o arquivo é apagado e o app diz o motivo. O Android ainda pede a confirmação da pessoa.
O hash protege contra arquivo corrompido ou trocado no caminho. A assinatura protege até se a conta do GitHub for invadida, desde que a chave não vaze.

O teste no emulador repete isso com a Release publicada: recusa um APK de outra chave, instala o certo e confere que os projetos continuam lá.

## Assinatura

O workflow lê os mesmos Secrets do repositório do Paciência:

| Secret | Conteúdo |
| --- | --- |
| `KEYSTORE_BASE64` | arquivo `.jks` codificado em base64 |
| `KEYSTORE_PASSWORD` | senha do keystore |
| `KEY_PASSWORD` | senha da chave |
| `KEY_ALIAS` | apelido da chave |

Sem eles, o APK sai com uma chave de teste que muda a cada execução. Serve para experimentar, mas cada versão nova obriga a desinstalar a anterior, e os projetos se perdem.

Antes de publicar, o workflow confere se o APK saiu com o certificado do Tripti. Se a chave for trocada, atualize `CERTIFICADO` em `build-apk.yml`.

Para gerar uma chave nova:

```
keytool -genkeypair -v -keystore tripti-release.jks -alias tripti -keyalg EC -groupname secp256r1 -validity 10000
base64 -w0 tripti-release.jks
```

O repositório é público: o `.jks`, as senhas e fotos pessoais nunca entram em um commit. O `.gitignore` já barra arquivos de chave.
