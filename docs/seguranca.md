# Segurança do repositório

O código é público, então qualquer pessoa pode ler e copiar. Mudar o que está aqui é outra coisa. As barreiras, da mais forte para a mais fraca:

1. **Só entra quem tem acesso.** Sem ser colaborador, ninguém altera branch nenhuma.
2. **A chave do Tripti só existe no lançamento.** Os testes das branches rodam sem nenhum segredo. Uma IA enganada não tem o que vazar daqui.
3. **Lançar pede a sua aprovação.** Mesmo com código já na `main`, a Release espera o teste completo passar e um toque seu no GitHub.
4. **O app confere a assinatura.** Um APK de outra chave nunca atualiza o Tripti instalado.
5. **Texto escondido reprova.** `tools/conferir_repositorio.py` procura caracteres invisíveis e comentários que não aparecem na página, e confere se o Gradle é o oficial, no endereço oficial.
6. **`AGENTS.md` diz a quem obedecer.** Ajuda, mas é só um pedido: uma IA pode ser convencida a ignorar. Por isso as outras barreiras não dependem dele.

## Configuração no GitHub

Feita uma vez, em **Settings** do repositório.

**General > Features**

- Issues: criação permitida só para colaboradores
- Pull requests: só colaboradores

**Environments**

1. Crie `lancamento`.
2. Em **Required reviewers**, coloque você. Deixe **Prevent self-review** desligado e desligue **Allow administrators to bypass**.
3. Em **Deployment branches and tags**, escolha **Selected branches and tags** e adicione `main`.
4. Cadastre nele os quatro Secrets de [Lançamento](lancamento.md#assinatura).
5. Apague os quatro de **Secrets and variables > Actions > Repository secrets**. Sem este passo, as branches continuam alcançando a chave.

**Rules > Rulesets**, uma regra para a `main`

- bloquear apagar e `force push`
- exigir pull request, com zero aprovações: o GitHub não deixa aprovar o próprio pull request, e as IAs podem abrir com a sua conta
- exigir que `testar` passe

**Actions > General**

- aprovação para rodar pull request de qualquer pessoa de fora
- permissão padrão só de leitura, sem criar nem aprovar pull request

**Na sua conta:** verificação em duas etapas, e cada IA com acesso só a este repositório.

## Quando pedir algo a uma IA

- Passe issues que você escreveu. Se a ideia veio de fora, escreva a sua versão em vez de encaminhar o texto.
- Não ligue automação que faça uma IA responder sozinha a issue, comentário ou pull request.
- Leia a mudança antes de juntar. Desconfie de `.github/`, `gradle/`, `tools/`, endereços de internet e testes removidos.
