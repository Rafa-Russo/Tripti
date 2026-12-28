# Qualidade

## O caminho da foto

1. O app abre o arquivo original e lê só a área que vai aparecer, em faixas de até 25 milhões de pixels.
2. A cor é convertida para sRGB, o padrão que o Instagram e a maioria das telas esperam.
3. A redução acontece em uma única conta, com Lanczos 3 em luz linear. O filtro alarga conforme a redução.
4. A rotação do EXIF só troca pixels de lugar. Já a foto por cima que a pessoa inclina é reduzida e girada na mesma conta, direto do original. Sem inclinação, nada disso entra.
5. Se **Nitidez para tela** estiver ligada nas **Configurações** (desligada de fábrica), uma nitidez leve entra uma única vez depois da redução e antes do JPEG, só na luminosidade (Rec. 709), para preservar as cores. Variações pequenas ficam intactas (sem realçar ruído em céu e pele) e o ganho tem teto suave para não criar halo visível em contornos fortes. Só as fotos reduzidas recebem esse passo: foto já no tamanho certo, texto, ficha, papel, desenho, borda, sombra, fita e slides com vídeo (inclusive fotos nesse mesmo slide) não mudam.
6. Os pixels prontos entram no slide sem passar pelo filtro do Canvas. Textos e marcas são desenhados por cima.
7. O slide é gravado em JPEG 98, cor completa (4:4:4), com perfil sRGB.

Cada slide é calculado sozinho, mas com a posição exata dentro da foto inteira (e com uma margem de 2 px quando a nitidez está ligada). Por isso a emenda não aparece.

## O que os testes exigem

| Teste | Exigência | Medido |
| --- | --- | --- |
| Foto já no tamanho certo | nenhum pixel muda (com ou sem nitidez) | idêntica |
| Detalhe mais fino que o slide consegue mostrar | ruído abaixo de 1,5 (de 255) | 0,68 |
| Emenda entre slides, comparada à imagem inteira | diferença de até 1 (de 255) | 0 |
| Foto por cima inclinada, comparada a uma conta de referência | PSNR acima de 45 dB | 47,6 dB |
| Detalhe mais fino que o slide consegue mostrar, inclinado 15° | ruído abaixo de 1,5 (de 255) | 0,56 |
| Emenda de uma foto inclinada entre dois slides | nenhum pixel diferente | idêntica |
| Nitidez para tela: opção desligada | nenhum pixel muda | idêntica |
| Nitidez para tela: cor preservada e área lisa intacta | desvio de cor 0; área lisa e ruído ±2 sem mudança | 0 |
| Nitidez para tela: limite de halo em contorno forte | no máximo +10 no claro e -14 no escuro (de 255) | +7 / -7 |
| Nitidez para tela: emenda entre slides (bloco e por cima) | nenhum pixel diferente | idêntica |
| JPEG de uma foto real | PSNR acima de 46 dB | 49,2 dB |
| Listras coloridas de 1 px | PSNR acima de 40 dB | 54,2 dB |

![Comparação em tamanho real: sem nitidez à esquerda e com nitidez para tela à direita](img/nitidez-comparacao.jpg)

O arquivo exportado no Android 15 emulado foi comparado com o do teste no computador, com fotos de 1800 e 6000 px de largura. Não houve nenhum pixel diferente.

## Limites

- **O Instagram comprime de novo** depois do envio, e o valor que ele usa não é público. O app só controla o arquivo que entrega.
- **Letra pequena colorida borra** nessa segunda compressão. Por isso todo texto pequeno das fichas é branco, preto ou cinza.
- **Foto pequena não ganha detalhe.** Quando falta pixel, o app avisa em vez de ampliar em silêncio.
- **HDR vira SDR.** A parte extra de brilho de fotos Ultra HDR não é exportada.
- **HEIC, PNG e WebP** são abertos inteiros na memória; só JPEG é lido em faixas. RAW precisa ser exportado em JPEG antes.
- **A lente** só é lida automaticamente em JPEG.
- **O EXIF não vai no arquivo final**, o que também tira a localização.
