# Vídeo

## As regras

- **Um vídeo fica inteiro em um slide.** No carrossel, cada slide é um arquivo e começa a tocar sozinho. Um vídeo dividido em dois tocaria fora de sincronia.
- **Cada slide aceita até quatro vídeos.** Fotos podem ficar atrás, na frente e em volta.
- **O slide dura o tempo do vídeo mais longo.** Os outros recomeçam.
- **No máximo um vídeo com som por slide**, ou nenhum. Ligar o som de um desliga o do outro, e um vídeo que chega a um slide que já tem som fica mudo.
- **De 3 a 60 segundos.** Em um vídeo mais longo, você escolhe o trecho.
- **O projeto guarda só o endereço do vídeo**, como faz com as fotos. Se o original for apagado, ele some do projeto.

## O caminho do vídeo

1. O decodificador do celular abre o original, só no trecho escolhido.
2. Cada quadro é girado, recortado e reduzido de uma vez para o lugar dele, com Lanczos 3 em luz linear, na placa de vídeo.
3. O que está atrás e na frente é desenhado uma vez só, como nos slides de foto, e juntado a cada quadro.
4. O slide é gravado em H.264, com 1080 px de largura e de 12 a 25 Mbps, conforme os quadros por segundo.
5. O som em AAC de um vídeo inteiro passa sem ser recomprimido. Qualquer outro vira AAC em 192 kbps, já descontada a folga que o gravador põe no começo. Se o som do arquivo acaba antes do trecho, o vídeo sai sem som.

Com mais de um vídeo no slide:

- quem marca o passo é o vídeo com mais quadros por segundo, então nenhum perde quadro;
- o som que precisa recomeçar é sempre convertido, com 5 ms de descida e subida em cada emenda, para não estalar;
- o app tenta abrir todos no chip de vídeo. O que não couber abre no processador, que é mais lento e dá a mesma imagem. Se nem assim abrir, a exportação para com um aviso e nada é salvo.

Na prévia, os vídeos largam juntos e o mais longo leva os outros de volta ao começo. Em um celular lento eles podem se desencontrar um pouco na tela, mas o arquivo sai certo.

Os quadros por segundo do original são mantidos, até 60. Câmera lenta gravada a 120 ou 240 entra com 60.

## Cor

- **HDR vira SDR**, para combinar com as fotos e não sair lavado. A conversão é sempre do app, igual na imagem parada, na prévia e no arquivo. O branco comum do HDR vira o branco da tela, e só o que passa dele é comprimido.
- **O app converte as cores ele mesmo.** Alguns celulares leem vídeo HD com a tabela de cor dos vídeos antigos, e o vermelho e a pele mudam de tom. Por isso o app pega os números direto do decodificador e usa a tabela que o arquivo declara. Isso vale também para o HDR de 10 bits, a partir do Android 13. Antes dele, ou se o decodificador não entregar os números, a tabela é a do aparelho, e a conversão de HDR continua sendo a do app.
- **Cartela de cor:** na primeira vez, o app grava um vídeo curto com cores fortes, lê de volta e compara. Se o celular errar ao gravar ou ao mostrar, a correção entra em tudo. O resultado fica guardado até o Android mudar.

## Som

Entra qualquer formato que o celular abra, como AAC, MP3, Opus, Vorbis e FLAC, em mono, estéreo ou 5.1.
O som sem compressão das câmeras, que o Android nem sempre reconhece no MP4 e no MOV, é lido pelo próprio app.
Tudo sai em AAC, com até dois canais e 48 kHz. Se nem o celular nem o app abrirem o som, o vídeo entra mudo e o app avisa.

**Pontas suaves:** quando o vídeo é cortado, o som espera 0,05 s e sobe em 0,1 s no começo e desce em 0,2 s no fim, só do lado que foi cortado. Para isso ele é aberto e gravado de novo, em 192 kbps. O som de um vídeo inteiro passa intocado. A suavização vale para o arquivo; no editor e na Prévia o corte ainda toca seco.

## O que o Instagram faz

Testado com um carrossel de foto e vídeo postado de verdade, em 25/12/2026, em 3:4 e em 4:5:

- os dois formatos passam sem corte, e foto e vídeo entram juntos pelo botão Compartilhar;
- a cor não muda na emenda entre a foto e o vídeo;
- **até o vídeo carregar, o Instagram mostra o quadrado do meio dele, esticado na altura.** Uma foto que entra nesse slide vinda do anterior dá um pulo. O app avisa quando isso vai acontecer.

## O que foi medido

`tools/conferir_video.py` compara os MP4 exportados no Android 15 emulado com uma conta feita à parte:

| Item | Resultado |
| --- | --- |
| Quadros | todos, em ordem, sem falta nem repetição |
| Imagem | 37 a 40 dB contra a redução ideal, já com a compressão do vídeo |
| Cores do vídeo | diferença de até 3 em 255 |
| Emenda entre a foto em JPEG e a mesma foto no MP4 | diferença típica de 2 em 255 |
| HDR de 8 bits convertido pelo app | diferença de até 2 em 255 |
| HDR de 10 bits, em HLG e em PQ | diferença de até 2 em 255 no arquivo e de até 3 na imagem parada |
| HDR de 10 bits quando o decodificador não entrega os números | diferença de até 7 em 255 |
| Quatro vídeos juntos, de 24 e 30 quadros por segundo | cada quadro no instante certo, inclusive depois de recomeçar |
| Som convertido, em 7 formatos | tom e canais certos; sincronia exata em PCM, FLAC e AAC 5.1, e até 12 ms de diferença em MP3, Opus e Vorbis |

O teste automático reprova se algum desses números piorar além do limite.

## Limites

- Vídeo em um slide sempre é comprimido de novo. A promessa de não perder nada vale para as fotos.
- Uma foto dentro de um slide com vídeo também vira vídeo.
- O HDR de 10 bits foi conferido em AV1 e VP9, que o Android emulado abre. O celular grava em HEVC, e isso só dá para conferir nele. As instruções de brilho por cena do HDR10+ não são usadas. Veja a [issue 1](https://github.com/Rafa-Russo/Tripti/issues/1).
