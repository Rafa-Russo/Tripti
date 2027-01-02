# Estilos

Um estilo é dividido em três partes, todas em `core/`:

1. **Nome e tipo**, em `Estilo` (`Modelo.kt`). `temFicha` liga o botão de dados da câmera.
2. **Área da foto**, em `Layout.area`. As medidas são em pixels finais, com 1080 por slide.
3. **Desenho**, em `Cartoes`: `fundo` vem antes da foto e `frente` vem depois.

O mesmo código desenha a prévia, o arquivo final e as imagens dos testes.

Os estilos **Tira 35 mm** (`Estilo.TIRA`, película escura) e **Negativo 35 mm** (`Estilo.NEGATIVO`, película marrom translúcida) cobrem o slide inteiro com 8 perfurações brancas limpas por slide (passo exato de 135 px, sem textura/material nos furos) e numeração sequencial neutra (`01A`, `02A`, ...), sem nomes ou marcas de filme ou câmera. O desenho de fundo **Filme 35 mm** (`Desenho.FILME`) aplica três tiras horizontais na **Folha de contato**, e o modelo **Tira 35 mm** monta três slides numerados em sequência. O teste "tira 35 mm e negativo encaixam nas emendas em 3:4 e 4:5" confere o alinhamento nos dois formatos.

## Fotos por cima

No código elas se chamam `Solta`. Cada uma fica por cima do carrossel, com a foto inteira. O centro é contado a partir de um bloco, a âncora, para ela acompanhar esse bloco quando a ordem muda.
`Projeto.comBlocos` é o único jeito certo de trocar os blocos: ele reposiciona as soltas junto.
Na exportação, cada slide recebe só o pedaço que cai nele, calculado com a posição exata dentro da foto inteira. Por isso a emenda também não aparece.

`giro` é a inclinação em graus, em volta do centro, e `Layout.quadro` continua sendo o quadro antes de girar. Quem precisa da área ocupada na tela usa `Layout.caixa`, e quem desenha usa `inclinacao`, que é zero em vídeo e texto. Acabamento novo deve ser desenhado reto, dentro de `Pincel.girado`, que gira tudo junto.

## Sombra e fita

Ficam em `Acabamento.kt` e são desenhadas em código, sem imagem pronta. As duas passam da área da foto, então `Montador` desenha também no slide vizinho quando elas chegam lá (`sobra`), sem contar isso como foto ou vídeo daquele slide.
A inclinação da fita sai do número da foto: é sempre a mesma na prévia e no arquivo.

## Papel rasgado

Fica em `Rasgo.kt` e entra no lugar da borda, só em foto. É um contorno desenhado em código, com o número da foto como semente: nunca muda entre a prévia e o arquivo, e cresce junto com ela. O papel vai atrás, e a foto entra inteira por cima, sem nenhum pixel alterado. A sombra repete o contorno, com polígonos fracos que se somam, no lugar de um degradê.

## Texto por cima

É uma `Solta` com `texto` no lugar da foto, então mover, mudar o tamanho, a ordem, o desfazer e o projeto salvo funcionam do mesmo jeito.
As medidas e o desenho ficam em `Letreiro.kt`. A largura e a altura guardadas são as do texto em letra 200, e o desenho sai como letra no tamanho final, sem virar imagem antes.
Como o vídeo, ele nunca passa de um slide para o outro (`emUmSlide`).

## Regras

- Texto pequeno é sempre neutro (branco, preto ou cinza). No texto por cima a cor é da pessoa, e o app avisa quando a letra colorida está pequena demais (`Letreiro.borra`).
- O texto fica inteiro em um slide só, para não ser cortado ao passar.
- Em 9:16, o Instagram cobre uns 250 px em cima e embaixo. `Layout.recuo` afasta as fichas dessas faixas, e um estilo novo com texto precisa usá-lo. O teste "projeto em 9:16" confere.
- Texto comprido diminui até caber. O teste "ficha comprida cabe no slide" confere todos os estilos, lados e formatos, e que nada cai em cima da foto.
- A foto nunca é girada em ângulo livre, porque isso obrigaria a recalcular todos os pixels.

## Ver o resultado sem celular

```
./gradlew :core:vitrine --args="/tmp/saida foto1.jpg foto2.jpg foto3.jpg"
```

## Modelos prontos

Ficam em `Modelos.kt`. Um modelo é uma lista de bases (slides vazios ou fotos em um estilo) e de vagas para fotos por cima, com posição, largura e forma do quadro.
As medidas são em slides, então a mesma descrição serve para 3:4 e 4:5. Depois de aplicado, o resultado é um projeto comum.

O teste "modelos cabem no carrossel" confere, nos dois formatos, que nenhum quadro sai do carrossel, cobre outro ou estica a foto.

O modelo abre vazio (`Modelo.vazio`), e as regras dos espaços ficam em `Espacos.kt`:

- tocar em um espaço põe a foto ou o vídeo ali (`por`). Os outros espaços não mudam;
- lugares com o mesmo número mostram a mesma foto, como os detalhes em Foto e ficha. A primeira escolha preenche todos, e depois cada um pode ser trocado;
- várias de uma vez (`preencher`): vídeos nos espaços de vídeo e fotos nos de foto, na ordem da escolha. O que sobra vai para onde couber, e nada se repete;
- tirar a foto (`esvaziar`) devolve o espaço no mesmo lugar e tamanho;
- um espaço que passa de um slide para o outro só recebe foto;
- na prévia e no post, o espaço vazio some (`semVagos`), e um slide que só tem espaços vazios fica de fora (`slidesDoPost`).

Um modelo pode reservar espaços para vídeo (`videos`). Neles nenhuma foto entra pela esquerda no slide do vídeo, por causa do [pulo no Instagram](video.md#o-que-o-instagram-faz).
O teste "modelo abre vazio e é preenchido um a um" confere tudo isso em todos os modelos.

Um projeto da pessoa também vira modelo (`Projeto.comoModelo`), pelo menu dele na tela inicial. Cada foto deixa um espaço no lugar, e o resto do visual fica.

## Cores da foto

`Cores.daFoto` agrupa os pixels de uma miniatura em OKLab, um espaço de cor em que distância acompanha o que o olho vê, e devolve até seis fundos.
O texto sobre a cor escolhida fica claro ou escuro conforme o contraste.

## Material e cor

O fundo tem um material e uma cor, escolhidos em separado. Em `Papel` (`Modelo.kt`), Branco, Preto e Cinza são lisos, e os outros são materiais com textura: Cartolina, Algodão, Linho, Pontos, Grade e Kraft.
`Bloco.comMaterial` e `Bloco.comCor` trocam um sem mexer no outro. O kraft não aceita cor (`tinge = false`), porque tingido deixa de parecer kraft; a cor escolhida fica guardada e volta com outro material.

As texturas ficam em `Papeis.kt`, sintetizadas em código puro em ladrilhos periódicos de 540 × 540 px, gerados uma vez e repetidos via `Pincel.estampa`. Como 540 divide 1080 e 45 divide 540, 1080, 1440 e 1350, os padrões encaixam sem emenda nos cortes.
Para tingir, o app soma o relevo do material à cor pedida, sem gerar tudo de novo. Os pontos e as linhas ficam claros ou escuros conforme o contraste. Até oito ladrilhos tingidos ficam guardados.
As cores prontas ficam em `Cartela`, em `Cores.kt`.

O teste "papéis de colagem atravessam os cortes sem emenda" confere todos os seis papéis nos dois formatos.

## Desenhos de fundo

Slides vazios aceitam desenhos feitos à mão em código, escolhidos na aba **Desenho** (`Desenho` em `Modelo.kt`): Passeio, Mapa, Fotografia, Cinema, Caderno, Simples e Filme 35 mm. Os modelos já começam com o desenho que combina com cada um (`Passeio`, `Horizonte` com Mapa, `Revista` com Simples, `Foto e ficha` e `Bastidores` com Fotografia, `Cinema` e `Quatro cenas` com Cinema, e `Folha de contato` com Filme 35 mm), mas todos podem ser trocados ou desligados na aba **Desenho**.

O desenho fica em `Doodles.kt` e `PapelDeParede.kt`, sempre em coordenadas do bloco inteiro via `Pincel.traco`, com tons derivados de `b.fundo`, `b.tinta` e `b.intensidade` (`Intensidade`: `Sutil`, `Normal` e `Forte`, sendo `Normal` idêntico aos tons originais) para funcionar tanto em fundos claros quanto escuros. Os traços são calculados uma vez por desenho, altura e número de slides no `core/` e reaproveitados mesmo ao trocar papel, cor ou intensidade. No editor (`PintorDePrevia`), o fundo pronto é guardado como imagem por slide em cache limitado por memória, em degraus de largura (270, 720 e 1080 px) para manter nitidez na Prévia sem refazer durante o zoom; a exportação continua desenhando direto na resolução final.

Os testes "doodles do Passeio atravessam os cortes sem emenda" e "traços do fundo são calculados uma vez por desenho, formato e slides" conferem a continuidade nos cortes e o reaproveitamento dos traços.

## Templates do Canva

Ideia para as texturas e os desenhos de fundo: o desenho nasce no Canva e o app recebe as camadas e um arquivo com a posição das fotos e dos textos.
Use só elementos próprios. Os elementos Pro do Canva não podem ser distribuídos fora dele como template.
