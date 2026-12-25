# Vídeo

## As regras

- **Um vídeo fica inteiro em um slide.** No carrossel, cada slide é um arquivo e começa a tocar sozinho. Um vídeo dividido em dois tocaria fora de sincronia.
- **Cada slide aceita um vídeo.** Fotos podem ficar atrás, na frente e em volta.
- **De 3 a 60 segundos.** Em um vídeo mais longo, você escolhe o trecho.
- **O projeto guarda só o endereço do vídeo**, como faz com as fotos. Se o original for apagado, ele some do projeto.

## O caminho do vídeo

1. O decodificador do celular abre o original, só no trecho escolhido.
2. Cada quadro é girado, recortado e reduzido de uma vez para o lugar dele, com Lanczos 3 em luz linear, na placa de vídeo.
3. O que está atrás e na frente é desenhado uma vez só, como nos slides de foto, e juntado a cada quadro.
4. O slide é gravado em H.264, com 1080 px de largura e de 12 a 25 Mbps, conforme os quadros por segundo.
5. O som passa sem ser recomprimido.

Os quadros por segundo do original são mantidos, até 60. Câmera lenta gravada a 120 ou 240 entra com 60.

## Cor

- **HDR vira SDR**, para combinar com as fotos e não sair lavado. Quando o decodificador do celular sabe converter, ele faz isso. Se não, a conversão é do app.
- **Tabela de cor errada:** alguns decodificadores leem vídeo HD com a tabela de cor dos vídeos antigos, e o vermelho e a pele mudam de tom. O app abre um quadro por dois caminhos, compara e, quando a diferença é clara, desfaz o engano no vídeo inteiro. No emulador, que tem esse defeito, a correção age no HDR, mas ainda não no vídeo comum de teste: o vermelho sai com diferença de 15 em 255.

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
| Imagem | 35 a 36 dB contra a redução ideal, já com a compressão do vídeo |
| Som | diferença de até 0,03 s |
| Emenda entre a foto em JPEG e a mesma foto no MP4 | diferença típica de 2 em 255 |
| HDR convertido pelo app | diferença de até 2,3 em 255 |

## Limites

- Vídeo em um slide sempre é comprimido de novo. A promessa de não perder nada vale para as fotos.
- Uma foto dentro de um slide com vídeo também vira vídeo.
- O som só é aproveitado em AAC, com até dois canais e 48 kHz, que é o que os celulares gravam. Em outro formato, o vídeo entra mudo.
