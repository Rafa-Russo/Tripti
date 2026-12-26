# Lançamento

## Gerar uma versão

1. Aumente `versao` em `gradle.properties`.
2. Junte na `main`.
3. O teste completo no emulador roda sozinho, em uns 15 minutos.
4. Se tudo passar, o GitHub avisa que há um lançamento esperando. Abra em Actions e aprove.

Se uma etapa falhar, o pedido de aprovação não aparece e nada é lançado. Se foi só uma falha de rede, abra a execução em Actions e use **Re-run failed jobs**: só a etapa que falhou roda de novo.

Só com a sua aprovação o APK é assinado e a Release `v<versão>` aparece. O `versionCode` é o número da execução. Sem versão nova, nada pede aprovação.

## Testar uma branch

Todo envio gera o `Tripti teste` em Actions > Artifacts. Ele instala ao lado do Tripti, com projetos próprios, e não se atualiza sozinho.
A chave dele fica no repositório e é pública de propósito. Ela não serve para atualizar o Tripti.

## Teste no emulador

Demora uns 15 minutos, então não roda a cada envio. Uma versão nova na `main` roda tudo, em cinco partes ao mesmo tempo, dentro do próprio "Gerar APK".

Em uma branch, ponha na mensagem do commit só a parte que a mudança pode quebrar: `[editor]`, `[videos]`, `[sons]`, `[varios]`, `[atualizar]`, ou `[emulador]` para tudo. Também dá para rodar pelo botão **Run workflow**, em Actions.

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

O teste no emulador repete isso com as Releases publicadas: recusa a atualização em um app de outra chave e atualiza a penúltima versão para a última.
Depois recompila a última versão, começa um projeto nela, instala a versão da branch por cima e confere que o projeto continua lá.

## Assinatura

O lançamento lê quatro Secrets, que ficam no ambiente `lancamento` e só a `main` alcança. Veja [Segurança](seguranca.md):

| Secret | Conteúdo |
| --- | --- |
| `KEYSTORE_BASE64` | arquivo `.jks` codificado em base64 |
| `KEYSTORE_PASSWORD` | senha do keystore |
| `KEY_PASSWORD` | senha da chave |
| `KEY_ALIAS` | apelido da chave |

Sem eles, o lançamento para com um erro e nada é publicado. Os testes não precisam deles.

Antes de publicar, o workflow confere se o APK saiu com o certificado do Tripti. Se a chave for trocada, atualize `CERTIFICADO` em `build-apk.yml`.

Para gerar uma chave nova:

```
keytool -genkeypair -v -keystore tripti-release.jks -alias tripti -keyalg EC -groupname secp256r1 -validity 10000
base64 -w0 tripti-release.jks
```

O repositório é público: o `.jks`, as senhas e fotos pessoais nunca entram em um commit. O `.gitignore` já barra arquivos de chave.
