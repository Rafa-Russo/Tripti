# Estilos

Um estilo é dividido em três partes, todas em `core/`:

1. **Nome e tipo**, em `Estilo` (`Modelo.kt`). `temFicha` liga o botão de dados da câmera.
2. **Área da foto**, em `Layout.area`. As medidas são em pixels finais, com 1080 por slide.
3. **Desenho**, em `Cartoes`: `fundo` vem antes da foto e `frente` vem depois.

O mesmo código desenha a prévia, o arquivo final e as imagens dos testes.

## Regras

- Texto pequeno é sempre neutro (branco, preto ou cinza).
- O texto fica inteiro no primeiro slide do bloco, para não ser cortado ao passar.
- Texto comprido diminui até caber. O teste "ficha comprida cabe no slide" confere todos os estilos.
- A foto nunca é girada em ângulo livre, porque isso obrigaria a recalcular todos os pixels.

## Ver o resultado sem celular

```
./gradlew :core:vitrine --args="/tmp/saida foto1.jpg foto2.jpg foto3.jpg"
```

## Templates do Canva

Vão entrar na próxima etapa: o desenho nasce no Canva e o app recebe as camadas e um arquivo com a posição das fotos e dos textos.
Use só elementos próprios. Os elementos Pro do Canva não podem ser distribuídos fora dele como template.
