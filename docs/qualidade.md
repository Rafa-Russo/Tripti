# Qualidade

## O caminho da foto

1. O app abre o arquivo original e lê só a área que vai aparecer, em faixas de até 25 milhões de pixels.
2. A cor é convertida para sRGB, o padrão que o Instagram e a maioria das telas esperam.
3. A redução acontece em uma única conta, com Lanczos 3 em luz linear. O filtro alarga conforme a redução.
4. A rotação do EXIF só troca pixels de lugar. Já a foto por cima que a pessoa inclina é reduzida e girada na mesma conta, direto do original. Sem inclinação, nada disso entra.
5. Os pixels prontos entram no slide sem passar pelo filtro do Canvas. Textos e marcas são desenhados por cima.
6. O slide é gravado em JPEG 98, cor completa (4:4:4), com perfil sRGB.

Cada slide é calculado sozinho, mas com a posição exata dentro da foto inteira. Por isso a emenda não aparece.

## O que os testes exigem

| Teste | Exigência | Medido |
| --- | --- | --- |
| Foto já no tamanho certo | nenhum pixel muda | idêntica |
| Detalhe mais fino que o slide consegue mostrar | ruído abaixo de 1,5 (de 255) | 0,68 |
| Emenda entre slides, comparada à imagem inteira | diferença de até 1 (de 255) | 0 |
| Foto por cima inclinada, comparada a uma conta de referência | PSNR acima de 45 dB | 47,6 dB |
| Detalhe mais fino que o slide consegue mostrar, inclinado 15° | ruído abaixo de 1,5 (de 255) | 0,56 |
| Emenda de uma foto inclinada entre dois slides | nenhum pixel diferente | idêntica |
| JPEG de uma foto real | PSNR acima de 46 dB | 49,2 dB |
| Listras coloridas de 1 px | PSNR acima de 40 dB | 54,2 dB |

O arquivo exportado no Android 15 emulado foi comparado com o do teste no computador, com fotos de 1800 e 6000 px de largura. Não houve nenhum pixel diferente.

## Limites

- **O Instagram comprime de novo** depois do envio, e o valor que ele usa não é público. O app só controla o arquivo que entrega.
- **Letra pequena colorida borra** nessa segunda compressão. Por isso todo texto pequeno das fichas é branco, preto ou cinza.
- **Foto pequena não ganha detalhe.** Quando falta pixel, o app avisa em vez de ampliar em silêncio.
- **HDR vira SDR.** A parte extra de brilho de fotos Ultra HDR não é exportada.
- **HEIC, PNG e WebP** são abertos inteiros na memória; só JPEG é lido em faixas. RAW precisa ser exportado em JPEG antes.
- **A lente** só é lida automaticamente em JPEG.
- **O EXIF não vai no arquivo final**, o que também tira a localização.
