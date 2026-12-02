# AG5b — Agenda: ajustes finais da confirmação e do lembrete

Origem: acompanhamento da revisão final da AG5 (severidade baixa, agenda ainda desligada em produção), registrado em `docs/pendencias.md` ("AG5 · Acompanhamento")
com a ordem "corrigir numa entrega curta antes de ligar a agenda". Branch `spec-ag5b-agenda-ajustes-finais`. **Sem migração, sem mudança de contrato.**

## Objetivo
Fechar os cinco achados baixos da revisão final da AG5 no laço da confirmação e cobrir com teste os quatro caminhos que a revisão achou sem teste, para ligar a
agenda a um cliente real sem esses riscos.

## Decisões
- **DAG5b.1 [código] — Os cinco achados foram conferidos no código atual** (`LacoDaConfirmacao`, `AvisosDoDia`, `ConversaParaOEnvio`, `EnvioDoCompromisso`) e **todos se
  confirmam**; nenhum foi descartado:
  1. `LacoDaConfirmacao.voltar` chama `avisos.puladosDoDia` em toda volta com o portão aberto, sem olhar a hora: depois das 20:00 e até a abertura o aviso falho é
     tentado de novo e pode chegar ao grupo de madrugada.
  2. `fecharODia` roda antes do `try` do laço por número e chama `ConversaParaOEnvio.numeroDe`, que termina em `numerosDaAgenda.getFirst()`: agenda ativa sem número
     apontado lança `NoSuchElementException` a cada volta, das 20:00 à meia-noite, e a volta inteira aborta.
  3. `fecharODia` pula o que ficou com o motivo do número (`teto`, `numero_parado` ou `janela`) mesmo quando o compromisso não tem alvo (`telefone_invalido`,
     `sem_telefone`, `conversa_indisponivel`, `lid`), cujo motivo real é outro e não entra no aviso de limite.
  4. `fecharODia` só roda com `passouDaJanela` (do fim da janela até a meia-noite): se o laço ficou parado nesse intervalo (deploy, queda), os compromissos do dia
     seguinte ficam sem `pulada` e sem aviso.
  5. `avisos.puladosDoDia` fica no mesmo `try` da volta do número: uma exceção dele pula `voltaDoNumero` e tira a vez do número naquela volta.
- **DAG5b.2 [recomendação] — Aviso de madrugada (achado 1).** O aviso de não enviadas só é tentado quando o relógio local não está antes da abertura da janela
  (`freios.abre()`): vale da abertura até a meia-noite. O fechamento às 20:00 continua podendo avisar na hora; o que falhou na noite e na madrugada é retentado a
  partir da abertura, antes do primeiro compromisso do dia (a regra "encerrado ao começar o primeiro compromisso" não muda).
- **DAG5b.3 [recomendação] — Agenda sem número (achado 2).** Sem número apontado, a volta devolve 0 logo depois de ler os ids (nada a enviar nem a pular).
  Além disso `fecharODia` roda num `try` próprio: uma falha nele vai ao log só com a classe da exceção e não impede a volta dos números nem o aviso.
- **DAG5b.4 [recomendação] — Motivo real no fechamento (achado 3).** Para cada compromisso, o fechamento resolve o alvo (`ConversaParaOEnvio.resolver`): se o motivo
  do resultado é de compromisso sem alvo (`telefone_invalido`, `sem_telefone`, `conversa_indisponivel`, `lid`), grava `pulada` com esse motivo (que não entra no aviso
  de limite, porque o aviso só lista `teto`, `janela` e `numero_parado`); `sem_numero` e os demais seguem a regra do número (`numero_parado`, `teto`, `janela`).
- **DAG5b.5 [recomendação] — Fechamento atrasado (achado 4).** Antes da abertura da janela (da meia-noite até `freios.abre()`), o laço fecha o dia que ficou aberto como se
  fosse o fechamento das 20:00 da véspera que não rodou: os compromissos de **hoje** que ainda não tiveram confirmação reservada e a regra das 24 h teria incluído
  (`paraConfirmar(hoje)`) viram `pulada`, e `pular` é idempotente (o laço que já fechou às 20:00 não repete). Os pulos gravam `reservada_em` = a hora de fechar da janela da
  véspera, no fuso da agenda (`EnviosDaAgenda.registrarPulado(..., quando)`): o aviso agrupa por esse instante e a trava `(número, dia, 'teto')` é a do dia anterior, então o aviso
  do fechamento atrasado (que sai na abertura) não consome o do fechamento das 20:00 de hoje. O teto é avaliado no dia da véspera (o de hoje ainda é zero). Gravar `reservada_em`
  no passado é seguro: o pulo não conta no teto nem no espaçamento (só `reservada`, `enviada`, `incerta`), a marcação de incertas só olha `reservada`, a retenção só apaga linhas
  sem compromisso e os indicadores da AG8 contam o pulo no dia em que ele valeria. Só nessa faixa, e não o dia todo, para não pular o que o dono acabou de configurar durante
  o expediente. Cobre paradas de até cerca de 12 h; parada maior que isso não é tratada (fora do escopo).
- **DAG5b.6 [recomendação] — Aviso não tira a vez (achado 5).** `puladosDoDia` roda num `try` próprio dentro da volta do número: a exceção vai ao log só com a classe e a
  volta do número segue.
- **DAG5b.7 [código] — Testes que faltavam.** Quatro caminhos ganham teste: aviso `incerta` nunca reenviado, texto misto do aviso (teto e número parado),
  `garantirPadrao` com a janela configurada e `depoisDoEnvio` no `finally` de `fechar`. Se algum falhar, a falha vira correção desta spec.
- **DAG5b.8 [código] — Achado novo, do teste de `garantirPadrao` (CAG5b.8).** O teste falhou: `RepositorioDaAgenda.inserirAgendaPadraoSeFaltar` não gravava
  `aviso_sem_confirmacao_hora`, então a agenda padrão nascia sempre com o padrão do banco (08:30), ignorando a janela configurada (A4 da quarta volta da AG5). Corrigido
  no mesmo `INSERT` (uma coluna e um parâmetro); os outros três testes de DAG5b.7 passaram sem mudar código.

## Escopo
- Corrigir os achados 1 a 5 em `LacoDaConfirmacao` (e, só se preciso, `FreiosDaAgenda`), seguindo DAG5b.2 a DAG5b.6.
- Um teste por CA, escrito antes da correção e visto falhar (CAG5b.1 a CAG5b.5 e CAG5b.8); CAG5b.6, 7 e 9 já passam com o código atual.
- Corrigir o `INSERT` da agenda padrão para gravar a hora do aviso (DAG5b.8).

## Fora do escopo
- Mudar o texto dos avisos, o teto, o espaçamento, a janela ou o contrato da API; mudar `EnvioDoCompromisso` além do que o achado 3 exigir (nada se espera dele).
- Fechamento de parada maior que 12 h; reenvio de qualquer mensagem `incerta`.
- Acúmulo de lembretes às 08:00 (C7 da AG5, só registrado) e os textos jurídicos.

## Arquivos e interfaces
- `src/main/java/br/com/confirmia/assistente/atendimento/agenda/LacoDaConfirmacao.java`: `voltar` (ids vazios, `try` do fechamento, aviso só depois da abertura e em `try`
  próprio, fechamento atrasado) e `fecharODia` (alvo resolvido, dia como parâmetro).
- Testes novos em `src/test/java/br/com/confirmia/assistente/atendimento/agenda/AjustesFinaisDaAg5Test.java` (estende `BaseDaConfirmacao`) e
  `src/test/java/br/com/confirmia/assistente/agenda/AgendaPadraoNaJanelaTest.java` (estende `TesteDaEquipe`).
- `src/main/java/br/com/confirmia/assistente/agenda/infra/RepositorioDaAgenda.java`: `inserirAgendaPadraoSeFaltar` grava `aviso_sem_confirmacao_hora`.
- `docs/pendencias.md`: o acompanhamento da AG5 fica resolvido pela AG5b.

## Critérios de aceite
- **CAG5b.1** Dado um aviso de não enviadas que falhou às 20:00, quando as voltas rodam às 03:00, então nada é enviado ao grupo nem reservado; às 08:00 (abertura) ele é
  tentado de novo e sai.
- **CAG5b.2** Dada a agenda ativa sem número apontado e um compromisso de amanhã sem confirmação, quando a volta roda às 20:00, então `voltar` não lança, devolve 0 e nada é
  gravado. Uma falha em `fecharODia` não impede a volta dos números (teste com o fechamento falhando).
- **CAG5b.3** Dado um compromisso de amanhã com telefone inválido (ou conversa de grupo) no fechamento, então fica `pulada` com `telefone_invalido` (ou
  `conversa_indisponivel`), e o aviso de limite não o lista; os demais seguem `janela`/`teto`/`numero_parado`.
- **CAG5b.4** Dado o laço parado das 19:30 às 03:00, e um compromisso de hoje às 10:00 criado há 5 dias sem confirmação, quando a primeira volta roda às 03:00, então ele fica
  `pulada` (`janela`); às 08:00 o aviso sai ao grupo; um compromisso de hoje criado há 2 h não é pulado. O pulo grava `reservada_em` às 20:00 da véspera; o aviso das 20:00 de hoje, para os compromissos de amanhã, sai mesmo depois do da abertura, cada um uma vez. O teto batido às 18:00 da véspera dá o motivo `teto`.
- **CAG5b.5** Dado `puladosDoDia` lançando exceção, quando a volta roda dentro da janela com uma confirmação devida, então a confirmação sai (a vez do número não se perde).
- **CAG5b.6** Dado o aviso do fechamento que ficou `incerta` (resposta 500 da Evolution), quando as voltas seguintes rodam, então nada é reenviado ao grupo e a linha de
  `agenda_aviso_do_dia` continua uma só.
- **CAG5b.7** Dadas duas confirmações do mesmo número puladas no fechamento, uma por `teto` e outra por `numero_parado`, então o texto do aviso é o misto ("limite diário, janela de envio
  fechada ou número fora do ar") e traz as duas linhas.
- **CAG5b.8** Dada a janela configurada em 10:00 a 20:00, quando `garantirPadrao` cria a agenda padrão, então `aviso_sem_confirmacao_hora` é `10:30` (gravado, não só calculado).
- **CAG5b.9** Dada a falha do banco ao concluir a reserva do envio, quando a confirmação foi ao POST, então `depoisDoEnvio` é chamado mesmo assim (espaçamento e falha do
  número registrados).

## Testes exigidos
- CAG5b.1, 2, 3, 4, 5 → integração em `AjustesFinaisDaAg5Test` (relógio de teste, Evolution falsa do loopback), cada um visto falhar antes da correção.
- CAG5b.6, 7, 9 → o mesmo arquivo (9 com `EnviosDaAgenda` delegando ao real e lançando em `concluirDoCompromisso`; verifica `FreiosDaAgenda.depoisDoEnvio`).
- CAG5b.8 → `AgendaPadraoNaJanelaTest`.
- Suíte pedida: classes novas e alteradas, `atendimento.agenda.**`, `agenda.**`, `atendimento.camadas.**`, `ConfirmacaoEEsperaJuntasTest`, `Regra*`, contrato e `Golden*`.

## Verificação ponta a ponta
- Um Maven com as classes acima; depois `./mvnw.cmd -q -B spotless:check` e `./mvnw.cmd -B clean compile -Pavisos` com `python scripts/ci_avisos.py`, sem avisos novos.
- Depois do deploy a agenda segue desligada em produção; ao ligar a um cliente, conferir no log que não há `NoSuchElementException` nem aviso de limite entre 00:00 e a abertura.
