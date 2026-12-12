# Vistoria Lote 3 (X10 a X13) — Estado da IA e números do cliente

Origem: pedido `docs/pedidos/2026-12-07-vistoria/spec-x-correcoes-vistoria.md`, Lote 3, com as decisões do dono de 08/12 ("siga suas recomendações").
Branch `spec-x-lote3-cliente`. **Migração V52** (só uma coluna nova em `atendimento_config`, tabela que já tem RLS). **Contrato:** campos novos em
`GET /api/cliente/atendimento/{numero_id}`, `GET /api/cliente/inicio`, `GET /api/cliente/indicadores`, `GET /api/atendimento/modos` e
`GET /api/atendimento/indicadores`, e frases novas em `ia_por_numero` (`docs/contrato/openapi-atendimento.json` atualizado junto, D5).

## Objetivo
O cliente vê o estado da IA com a mesma frase em todas as telas, inclusive o modo acompanhado como estado próprio e com data de término; vê a retomada
(só leitura); a contagem de "passadas para a equipe" passa a contar só o que a IA ou o sistema passou; o Início, os Indicadores, Meu WhatsApp, a Agenda e
Configurar a IA ganham os acertos do X13.

## O que se mediu (causas)
- **X10 — duas frases para o mesmo estado.** A frase do Início (passo "a IA responde") e de Meu WhatsApp ("A IA responde neste número? …", `aba-conexao.ts`)
  vem do servidor: `ia_por_numero[].frase` de `GET /api/cliente/painel`, montada por `RespostaDaIa.fraseDoCliente`, que para o motivo `desligado` devolve
  `RespostaDaIa.frase` = **"Não: modo Desligado"** (`atendimento/RespostaDaIa.java:100`). Configurar a IA não usa essa função: mostra o rótulo fixo do front
  `ROTULO_DO_COMO_RESPONDE.desligado` = "IA pausada neste número" (`cliente/rotulos-do-cliente.ts:154`). O fallback do front (`numeros/numero/motivo-ia.ts`)
  já diz "Não: a IA está pausada", então servidor e front também divergem entre si. O modo acompanhado não tem estado próprio: a frase é "Não: modo
  acompanhado, a IA só sugere" (com "modo"), e o selo da conversa (`seloDaConversa`) cai em "IA pausada neste número" para qualquer número que não
  responde, inclusive o acompanhado. A etapa 5 da ativação (Lote 2, `cliente/etapas-da-ativacao.ts:31`) promete "A IA sugere e você aprova", e não existe
  aprovação (D1). `humano_primeiro` ainda diz "Sim, se o colaborador não responder…" no servidor ("a equipe" no fallback do front).
- **X11 — acompanhado e retomada invisíveis.** O modo acompanhado é `atendimento_config.modo = 'sombra'` por número; o cliente o recebe como
  `como_responde = "acompanhado"` e Configurar troca as quatro opções pela frase "A equipe do Deu Retorno acompanha este número…", **sem data de término**:
  não existe no banco nenhuma data de início ou fim do acompanhamento (só `atualizado_em`, que muda com qualquer campo da config). A conta vistoriada estava
  com o número em `desligado` (o Início dizia "Não: modo Desligado"), por isso Configurar mostrou as quatro opções e nenhuma era o acompanhado. A retomada
  não tem nada no painel do cliente: a configuração (`retomada_config`, V13) só é lida e gravada por `RetomadaController`
  (`/api/atendimento/numeros/{numero_id}/retomada`, permissão `atendimento_config`, da equipe); o cliente só vê o cartão "Clientes retomados" do Início.
  Aprovação de sugestões: não existe em lugar nenhum (D1).
- **X12 — passagens que não foram passagens.** O Início soma `transferencias.total` de `CalculoDosIndicadores` (`NumerosDaPromessa.transferencias`), que
  conta **todo** evento `estado_alterado` para `humano`, de qualquer origem. Quando a equipe escreve pelo WhatsApp a conversa vai para `humano` com origem
  `atendente_mensagem` (`EstadoDaConversa`), grupo `atendente` em `ContagemDeTransferencias.grupoDaTransferencia`; quando assume pelo painel, grupo `painel`.
  Com a IA pausada, toda conversa respondida pela equipe vira "passagem": daí "83 passagens em 19 conversas" com "Esperando você: 0" (a espera só conta
  origem `ia`/`sistema`, `ESPERAM_ATENDENTE`). Na Visão geral da equipe a mesma soma aparece em `por_motivo` ("o colaborador assumiu escrevendo: 48"),
  enquanto a coluna "Transferências recebidas" por número (`CalculoDosIndicadores.porNumero`) já exclui `atendente` e `painel` (por isso 0). O mesmo
  total entra nos Indicadores do cliente, no relatório do mês (`CalculoDoRelatorio`) e no CSV. Não há nenhuma marca de "IA pausada no período".
- **X13 — Início e Indicadores.** (a) O destaque do Início (`inicio.page.ts`, `data-destaque`) mostra o número de `fora_do_horario` em `cliente-destaque__numero`
  sem rótulo: o título está só dentro da frase de baixo. (b) "Voltaram depois da retomada" e "Avaliações marcadas" existem no relatório do mês
  (`/cliente/relatorios`, blocos `retomadas` e `proximos_passos`) e no Início, mas `GET /api/cliente/indicadores` (`IndicadoresDoCliente`) não os traz; e o
  cartão "Próximos passos marcados" do Início conta desde sempre (`ProximosPassos.contar()` sem período), enquanto o relatório conta no período. O Início
  não leva ao relatório. (c) O link "Abrir todas as abas deste número" é o texto de `numeros/numero/aba-conexao.ts:288` (só no "Ver como"). (d) Agenda: a
  grade usa o expediente **da agenda** (`agenda.expediente_json`), copiado do horário de atendimento só quando a agenda é criada
  (`ConfiguracaoDaAgendaPadrao.padraoValido`, que grava `{}` se não havia horário então); depois disso mudar o horário em Configurar a IA não muda a agenda.
  Em `posicao-na-grade.ts`, `faixaVisivel` devolve `FAIXA_PADRAO` 07:00–20:00 para todo dia **sem** faixa, e a visão Semana (`grade-da-semana.ts`) junta
  as faixas dos sete dias: um domingo fechado (ou uma agenda com `{}`) puxa a grade para 07–20 (rótulos 07…19), que é o que a vistoria viu. Nenhum dia sem
  expediente recebe a marca "Fechado". (e) O "Salvar" de Configurar a IA só fica desabilitado durante a gravação (`[disabled]="salvando()"`), sem olhar
  `sujaAgora()` nem o "Ver como" em modo `ver` (`painel().ver_como.modo`); no "Ver como" só leitura o clique chega ao servidor e volta 403.
- O implementador confirma no PR, por leitura no banco de produção (sem escrever), o expediente da agenda e o horário do número da conta vistoriada, e
  registra se a causa (d) é a agenda com `{}` ou um expediente diferente do horário.

## Decisões
- **DXL3.1 [dono, 08/12, D1] — Aprovação de sugestões fora desta entrega.** Hoje não existe aprovação: no modo acompanhado (sombra) a IA só sugere e a equipe
  dá nota (boa, aceitável, ruim) em `/atendimento/sombra` e na aba Qualidade da IA (`SugestoesController`, função `atendimento_sombra`; o responsável do
  cliente perdeu essa função na V20). Uma spec própria trata disso depois. Por isso **nenhuma tela promete aprovação**: o estado acompanhado é **"A IA
  sugere, a equipe acompanha"** (ajuste da frase do pedido "A IA sugere e você aprova", porque o cliente não aprova), e a linha de "Como responde" é
  "Primeira semana: a IA sugere as respostas e a equipe do Deu Retorno acompanha. Termina em dd/mm ou quando você pedir."
- **DXL3.2 [dono, 08/12, D2] — Término previsto do acompanhado.** Coluna nova `atendimento_config.acompanhado_ate` (timestamptz, nula). Ao passar um número
  para `sombra` vindo de outro modo, grava agora (o `Clock` injetável) + 7 dias; ao sair de `sombra`, limpa; `sombra` para `sombra` não mexe. **O modo não
  muda sozinho na data**: a IA nunca passa a enviar sem alguém decidir. Passada a data, a equipe vê "venceu em dd/mm" na aba Qualidade da IA e o cliente
  continua vendo o estado acompanhado (sem a data vencida: "Termina quando a equipe concluir o acompanhamento.").
- **DXL3.3 [recomendação, 08/12] — Números já em sombra.** Não existe data de início do acompanhamento no banco: a auditoria (`AuditoriaDeEscritas`) guarda a
  rota, nunca o corpo, e `atendimento_pedido` com `modo = 'sombra'` pode ser de um acompanhamento anterior. A V52 usa `atendimento_config.atualizado_em + 7
  dias` (o mesmo critério da V45 para `agenda.ligada_em`): `atualizado_em` é sempre igual ou posterior ao momento em que o número entrou em `sombra`, então
  a data só pode sair mais tarde que a real, nunca antes. `atualizado_em` é `NOT NULL`, então não há caso sem data (o "agora + 7" do pedido não é preciso).
- **DXL3.4 [dono, 08/12, D3] — Retomada só leitura no Configurar a IA.** Aba "Retomada" (como "Números ignorados": só fora do modo guiado, sem Salvar).
  Estado: `ligada` (chave `assistente.retomada.ativo` ligada, linha em `retomada_config` com `ligada = true` e `pausada_por` nulo), `pausada`
  (`pausada_por = 'falhas'`, o freio automático: "Pausada por segurança; a equipe já está vendo") ou `desligada` (sem linha ou `ligada = false`). Com a
  chave global desligada a aba não aparece (`retomada: null`). Ligada: as tentativas configuradas (`apos_dias` de `tentativas_json`, em ordem: "1, 3 e 7
  dias depois da última mensagem") e "Nos últimos 30 dias: N clientes receberam, M responderam" (`NumerosDasRetomadas.contar`, que conta o cliente
  inteiro; o texto diz "em todos os seus números"). Sempre: "Para mudar, fale com a gente." A edição segue só da equipe (`RetomadaController`).
- **DXL3.5 [dono, 08/12, D4] — Passagem é só o que a IA ou o sistema passou.** Na fonte única (`CalculoDosIndicadores.transferenciasDaConversa`), os grupos
  `atendente` (a equipe escreveu) e `painel` (a equipe assumiu pelo painel) deixam de entrar em `transferencias` e em `conversasTransferidas` e vão para um
  contador à parte, `assumidas_pela_equipe` (total e conversas). Com isso o Início, os Indicadores do cliente, a Visão geral da equipe, o relatório do mês
  e o CSV passam a contar o mesmo, e "Transferências recebidas" por número já batia. `por_motivo` deixa de listar esses dois grupos; a Visão geral mostra
  "A equipe assumiu sem a IA passar: N" fora da lista de motivos. Relatórios já emitidos guardam o conteúdo da época e não mudam. A frase entra em "Como
  os números são contados" (`indicadores.comoFunciona`, catálogo `shared/ajuda/textos.ts`, que não é a tela Ajuda do cliente). `ContagemDeTransferencias.contar`
  (resumo do modo sombra) não muda.
- **DXL3.6 [recomendação] — "A IA esteve pausada neste período".** `GET /api/cliente/inicio` ganha `ia_pausada_no_periodo`: verdadeiro quando todos os
  números ativos de atendimento do filtro (um número, ou todos) estão em `desligado` **e** com `atualizado_em` anterior ao início do período (qualquer troca
  de modo atualiza essa coluna, então "sem mudança desde antes do período" prova o período inteiro pausado). Na dúvida (config mudou no período) o cartão
  mostra os números normais: nunca afirma pausa sem prova. Com o campo verdadeiro, o cartão "Passadas para a equipe" mostra 0 e a referência "A IA esteve
  pausada neste período".
- **DXL3.7 [recomendação] — Uma frase por estado (X10).** `RespostaDaIa.frase` passa a: `desligado` → "Não: a IA está pausada"; `sombra` → "Não: a IA sugere,
  a equipe acompanha"; `humano_primeiro` → "Sim, se a equipe não responder em N" (mesmo texto do fallback do front, que é atualizado junto). A mudança vale
  para a equipe também (mesma função); trocar a frase da Visão geral da equipe é o X14 (Lote 4). No front: a opção do Configurar vira "IA pausada" (título;
  é uma escolha, não um estado), Configurar mostra no topo de "Como responde" a mesma frase do servidor ("A IA responde neste número? …"), o selo da
  conversa de um número acompanhado passa a "A IA sugere, a equipe acompanha" (e não "IA pausada neste número"), e o apoio da etapa 5 da ativação passa a
  "A IA sugere, a equipe acompanha".
- **DXL3.8 [recomendação] — Indicadores com retomada e avaliações (X13).** `GET /api/cliente/indicadores` ganha `retomadas` (`enviadas`, `responderam`) e
  `avaliacoes` (`marcados`, `pre_agendados`) **do período**, pelas mesmas consultas do relatório do mês (`NumerosDasRetomadas.contar(inicio, fim)` e
  `ProximosPassos.contar(inicio, fim)`), cada bloco `null` com a chave da sua função desligada ou com `numero_id` (contam o cliente, como no Início). O
  cartão "Próximos passos marcados" do Início passa a contar no período (hoje conta desde sempre), para os dois lugares mostrarem o mesmo número. O Início
  ganha o link "Ver o relatório do mês" (para `/cliente/relatorios`, só com `relatorios` no menu).
- **DXL3.9 [recomendação] — Agenda.** A grade segue o expediente da agenda (é o que vale para marcar): a faixa da semana e do dia é a união só dos dias **com**
  expediente (mais o que estiver ocupado); dia sem faixa mostra a coluna com a marca "Fechado" e não alarga a grade; `FAIXA_PADRAO` só vale quando nenhum
  dia do intervalo visível tem expediente. Sincronizar o expediente da agenda com o horário da IA não entra (são configurações diferentes, ambas visíveis
  em Configurar).
- **DXL3.10 [recomendação] — Salvar do Configurar.** Desabilitado sem alteração na etapa (`!sujaAgora()`) e no "Ver como" em modo `ver`, com a dica "Só leitura:
  passe a editar para salvar." O mesmo vale para "Copiar de outro número".

## Escopo
- V52 (coluna `acompanhado_ate` e preenchimento dos números já em sombra); gravação e limpeza em `ConfigDoAtendimento.atualizarConfig`.
- X10: frases de `RespostaDaIa` e do fallback do front; opção e linha de estado do Configurar; selo da conversa; etapa 5 da ativação.
- X11: linha de estado do acompanhado em "Como responde" (com `acompanhado_ate`); aba "Retomada" só leitura; "venceu em dd/mm" / "termina em dd/mm" na aba
  Qualidade da IA da equipe.
- X12: regra da passagem na fonte única; `assumidas_pela_equipe`; `ia_pausada_no_periodo`; frase em "Como os números são contados".
- X13: título "Atendidas fora do horário" no destaque; cartões "Voltaram depois da retomada" e "Avaliações marcadas" nos Indicadores; link para o relatório
  no Início; "Ver detalhes do número"; Agenda com "Fechado" e faixa pelo expediente; Salvar do Configurar.
- Contrato `openapi-atendimento.json` e testes de contrato; fixtures do e2e (`frontend/e2e/dados/`).
- Entrada em Atualizações (`src/main/resources/novidades.md`), "Para: clientes e equipe", sem termos internos (sem "sombra", "Ver como", "ficha do cliente",
  nome de tabela ou de função).

## Fora do escopo
- Aprovação de sugestões pelo cliente (DXL3.1, spec futura) e devolver a função `atendimento_sombra` ao responsável.
- Edição da retomada pelo cliente; trocar o modo sozinho na data do término.
- Lote 4 (X14 a X16), inclusive a frase "Quem responde agora" e o vocabulário da Visão geral da equipe (fora a linha nova de DXL3.5).
- Tela Ajuda do cliente; textos de cartão, cobrança e plano anual; Lotes 5 e 6.
- Sincronizar o expediente da agenda com o horário de atendimento.

## Arquivos e interfaces
- `src/main/resources/db/migration/V52__acompanhado_ate.sql`:
  `ALTER TABLE atendimento_config ADD COLUMN acompanhado_ate timestamptz;` e, entre `NO FORCE` e `FORCE ROW LEVEL SECURITY` na mesma transação (padrão da
  V36 e da V45), `UPDATE atendimento_config SET acompanhado_ate = atualizado_em + interval '7 days' WHERE modo = 'sombra';`. Só aditiva. `Dockerfile`
  (rótulo `52`), `deploy/vps/atualizar-java.sh` (`52) echo 51` e o comentário da cadeia).
- Backend: `atendimento/RespostaDaIa.java`; `atendimento/ConfigDoAtendimento.java` (grava e limpa `acompanhado_ate` com o `Clock`);
  `atendimento/painel/AtendimentoDoClienteController.java` (`acompanhado_ate` e `retomada` só no GET); `atendimento/painel/ResumoDosNumeros.modos`
  (`acompanhado_ate`); leitor novo da retomada para o cliente no pacote `atendimento/retomada` (usa `RepositorioDaRetomada` e `NumerosDasRetomadas`);
  `atendimento/indicadores/CalculoDosIndicadores.java` e `IndicadoresDoCliente.java` (DXL3.5, DXL3.8); `atendimento/NumerosDaPromessa.java`
  (`ia_pausada_no_periodo`, próximos passos no período); `atendimento/ContagemDeTransferencias.java` (só constantes, se preciso).
- Interfaces (só campos novos; nada some, salvo os dois grupos de `por_motivo`):
  - `GET /api/cliente/atendimento/{numero_id}`: `acompanhado_ate` (ISO ou `null`; só com `como_responde = "acompanhado"`), `retomada`
    (`{estado: "ligada"|"pausada"|"desligada", tentativas_dias: int[], enviadas_30_dias, responderam_30_dias}` ou `null` com a chave desligada).
  - `GET /api/cliente/inicio`: `ia_pausada_no_periodo` (boolean).
  - `GET /api/cliente/indicadores`: `retomadas` e `avaliacoes` (ou `null`); `transferencias.assumidas_pela_equipe` (`total`, `conversas`).
  - `GET /api/atendimento/indicadores`: `transferencias.assumidas_pela_equipe`; `por_motivo` sem `atendente` e `painel`.
  - `GET /api/atendimento/modos`: `acompanhado_ate` por número.
- Front: `cliente/rotulos-do-cliente.ts`, `numeros/numero/motivo-ia.ts`, `cliente/configurar.page.ts` (+ `configurar.service.ts`), `cliente/etapas-da-ativacao.ts`,
  `cliente/inicio.page.ts` (+ `inicio.service.ts`), `cliente/indicadores/indicadores-do-cliente.page.ts` (+ service), `numeros/numero/aba-conexao.ts`,
  `cliente/agenda/posicao-na-grade.ts`, `grade-da-semana.ts`, `grade-do-dia.ts`, `colunas-da-grade.ts`, `atendimento/indicadores/indicadores.page.ts`
  (linha "A equipe assumiu sem a IA passar"), `equipe/qualidade-da-ia/qualidade-da-ia-do-cliente.ts` (+ service), `shared/ajuda/textos.ts`
  (`indicadores.comoFunciona`), `core/api.ts`.
- `docs/contrato/openapi-atendimento.json`; `src/main/resources/novidades.md`.

## Critérios de aceite
- **CAX10.1** Dado um número conectado em `desligado`, quando o cliente abre o Início, Meu WhatsApp e Configurar a IA, então as três telas mostram "Não: a IA
  está pausada" (Configurar no topo de "Como responde") e a opção se chama "IA pausada"; nenhuma diz "Desligado".
- **CAX10.2** Dado um número em `sombra`, quando o cliente abre Início, Meu WhatsApp, Configurar e a lista de Conversas, então a frase é "Não: a IA sugere, a
  equipe acompanha" e o selo das conversas desse número é "A IA sugere, a equipe acompanha" (nunca "IA pausada neste número").
- **CAX10.3** Dado cada motivo de `RespostaDaIa`, quando a função monta a frase, então o texto é o da tabela da DXL3.7 e o fallback do front
  (`textoDoMotivo` sem frase do servidor) devolve o mesmo texto para os mesmos motivos.
- **CAX10.4** Dado o código do front, quando se renderizam as telas do cliente (Início, Meu WhatsApp, Configurar, Conversas, conversa, ativação no Início)
  com cada motivo, então nenhum texto visível contém "Desligado" nem a palavra "modo"; e a etapa 5 da ativação diz "A IA sugere, a equipe acompanha".
- **CAX11.1** Dado um número fora de `sombra`, quando a equipe liga o modo acompanhado na aba Qualidade da IA em 08/12 10:00 (relógio fixo), então
  `acompanhado_ate` = 15/12 10:00; quando desliga, fica nulo; e um PUT que mantém `sombra` não muda a data.
- **CAX11.2** Dado um número em `sombra` com `acompanhado_ate` no futuro, quando o cliente abre "Como responde", então vê "Primeira semana: a IA sugere as
  respostas e a equipe do Deu Retorno acompanha. Termina em dd/mm ou quando você pedir." (data no fuso do número) e nenhuma promessa de aprovação.
- **CAX11.3** Dado `acompanhado_ate` no passado e o número ainda em `sombra`, quando o relógio passa da data, então o modo continua `sombra` (nenhuma tarefa o
  muda), a equipe vê "venceu em dd/mm" no número na aba Qualidade da IA e o cliente vê "Termina quando a equipe concluir o acompanhamento."
- **CAX11.4** Dado um banco na V51 com um número em `sombra` (`atualizado_em` = T) e outro em `ia_primeiro`, quando a V52 roda, então o primeiro tem
  `acompanhado_ate` = T + 7 dias e o segundo nulo, em todos os clientes (RLS forçada de volta ao fim: `relforcerowsecurity` verdadeiro).
- **CAX11.5** Dado a chave da retomada ligada e o número com retomada ligada em 1, 3 e 7 dias e 4 conversas retomadas nos últimos 30 dias (2 responderam),
  quando o cliente abre a aba "Retomada", então vê "Ligada", "1, 3 e 7 dias depois da última mensagem", "4 clientes receberam, 2 responderam" e "Para mudar,
  fale com a gente.", sem campo editável nem Salvar.
- **CAX11.6** Dado a retomada sem linha, com `ligada = false` ou com `pausada_por = 'falhas'`, quando o cliente abre a aba, então vê "Desligada" ou "Pausada por
  segurança…"; com a chave global desligada a aba não aparece e o GET traz `retomada: null`; o cliente não tem rota para gravar a retomada (o PUT da equipe
  com a sessão do cliente dá 403).
- **CAX12.1** Dado um número em `desligado` desde antes do período e 20 conversas respondidas pela equipe pelo WhatsApp (origem `atendente_mensagem`) e 3
  assumidas pelo painel, quando o Início, os Indicadores do cliente e a Visão geral da equipe são lidos, então passagens = 0 nos três e
  `assumidas_pela_equipe.total` = 23.
- **CAX12.2** Dado o mesmo cenário, quando o cliente abre o Início, então o cartão "Passadas para a equipe" mostra 0 com "A IA esteve pausada neste período";
  dado um número cuja config mudou dentro do período, então `ia_pausada_no_periodo` é falso e o cartão mostra os números normais.
- **CAX12.3** Dado 2 passagens pela IA (origem `ia`) e 1 pelo sistema (`limite_hora`) no período, quando os mesmos três lugares, o relatório do mês e o CSV
  são lidos, então todos dizem 3 passagens em suas conversas, e a Visão geral mostra "A equipe assumiu sem a IA passar: N" fora da lista de motivos.
- **CAX12.4** "Como os números são contados" tem a frase "Passagem para a equipe é só quando a IA ou o sistema passa a conversa; a equipe assumir ou escrever
  por conta própria não conta."
- **CAX13.1** Dado o Início com horário definido, então o destaque tem o título "Atendidas fora do horário" acima do número.
- **CAX13.2** Dado as funções de retomada e de próximos passos ligadas, quando o cliente abre Indicadores (todos os números) de um período, então aparecem
  "Voltaram depois da retomada" (M de N) e "Avaliações marcadas" (marcados + pré-agendados) com os mesmos números do relatório do mesmo período; com um
  número escolhido ou a função desligada, o cartão não aparece.
- **CAX13.3** Dado uma avaliação marcada fora do período do Início, quando o Início é lido, então ela não entra em "Próximos passos marcados"; e o Início tem
  o link "Ver o relatório do mês" quando `relatorios` está no menu.
- **CAX13.4** No "Ver como", o link do cartão do número em Meu WhatsApp diz "Ver detalhes do número".
- **CAX13.5** Dado o expediente da agenda de segunda a sábado, 06:00–17:00, quando a visão Semana é aberta, então a grade vai de 06 a 17 e o domingo aparece
  "Fechado"; com um compromisso às 18:00 de terça a grade vai até 19:00; agenda sem expediente nenhum usa 07–20 e todos os dias aparecem "Fechado".
- **CAX13.6** Dado Configurar a IA sem alteração, então "Salvar" está desabilitado; ao mudar um campo, habilita; no "Ver como" em modo `ver`, "Salvar" e
  "Copiar de outro número" ficam desabilitados com "Só leitura: passe a editar para salvar.". A dica aparece como texto visível, não só `title`.
  Exceção: no modo guiado (primeira configuração) o "Salvar" do último passo fica habilitado sem alteração, porque o primeiro salvar marca as instruções
  como revisadas (decisão registrada em `docs/pendencias.md`).
- **CAX13.7** `ContratoDasRotas*Test` e os testes de contrato verdes com o OpenAPI atualizado; a subida local com a V52 passa na conferência do isolamento; a
  entrada em Atualizações existe e não contém "sombra", "Ver como", "ficha do cliente" nem nome de tabela.

## Testes exigidos
- CAX10.1, CAX10.2 → Vitest de Início, Meu WhatsApp (`aba-conexao`), Configurar e lista de Conversas com `ia_por_numero` simulado (`desligado`, `sombra`).
- CAX10.3 → JUnit de `RespostaDaIa` (todos os motivos, `frase` e `fraseDoCliente`); Vitest de `textoDoMotivo` com a mesma tabela.
- CAX10.4 → Vitest que renderiza as telas do cliente com cada motivo e procura "Desligado" e `/\bmodo\b/i` no texto visível; Vitest da etapa 5.
- CAX11.1 → JUnit de integração (`TesteDeIntegracao`, `Clock` fixo) do PUT `/api/atendimento/numeros/{id}/config`: ligar, manter, desligar; caso de quebra:
  `sombra` pela cópia de configuração do cliente continua recusado.
- CAX11.2, CAX11.3 → JUnit do GET `/api/cliente/atendimento/{id}` (`acompanhado_ate`); Vitest de Configurar (data futura, data vencida) e da aba Qualidade da
  IA ("termina em" / "venceu em"); JUnit provando que nenhum agendador muda o modo.
- CAX11.4 → teste da migração no PostgreSQL de teste (dois clientes, RLS de volta ligada e forçada).
- CAX11.5, CAX11.6 → JUnit do leitor da retomada (sem linha, desligada, pausada, ligada, chave desligada) e do 403 do PUT com sessão do cliente; Vitest da
  aba "Retomada" (estados; sem input nem Salvar).
- CAX12.1 a CAX12.3 → JUnit de `CalculoDosIndicadores` com eventos `ia`, `sistema`, `atendente_mensagem` e painel; JUnit de `NumerosDaPromessa`
  (`ia_pausada_no_periodo`, com e sem mudança no período), de `IndicadoresDoCliente`, do relatório e do CSV; Vitest do cartão do Início e da linha da Visão geral.
- CAX12.4 → Vitest do catálogo `textos.ts`.
- CAX13.1, CAX13.3, CAX13.4 → Vitest do Início e da `aba-conexao`; JUnit de `NumerosDaPromessa` (próximos passos no período).
- CAX13.2 → JUnit de `IndicadoresDoCliente` (blocos com chaves ligadas, desligadas e com `numero_id`; mesmos números de `NumerosDaVendaDoPeriodo`);
  Vitest dos cartões.
- CAX13.5 → Vitest de `faixaVisivel`/`grade-da-semana`/`grade-do-dia` (dia fechado, compromisso fora do expediente, agenda sem expediente).
- CAX13.6 → Vitest de Configurar (limpo, sujo, "Ver como" `ver`).
- CAX13.7 → `ContratoDasRotasAtendimentoTest`, `ContratoDosIndicadoresTest`, `ContratoDoPainelQaTest` e o teste de contrato do atendimento do cliente.
- e2e (Playwright, API simulada): CAX10.1, CAX10.2, CAX11.2, CAX11.5, CAX12.2, CAX13.1, CAX13.2, CAX13.5 e CAX13.6; capturas antes e depois nos temas
  claro e escuro (e Verde na equipe), 1920×889 e 390×844.

## Verificação ponta a ponta
1. `./mvnw.cmd -q -B test` dos módulos tocados, `ng test`, `ng build`, e2e; `python scripts/suite.py tudo` antes do PR; `pronto` verde. Subida local com
   PostgreSQL de teste e a V52 (conferência do isolamento).
2. No PR: a causa de cada item (seção "O que se mediu"), a confirmação da causa (d) do X13 na conta vistoriada, as capturas e a matriz CA → teste.
3. Depois do deploy: numa conta de teste com o número em IA pausada, Início e Meu WhatsApp dizem "Não: a IA está pausada" e "Passadas para a equipe" mostra
   0 com "A IA esteve pausada neste período"; ligar o modo acompanhado na aba Qualidade da IA mostra "Termina em dd/mm" no Configurar do cliente e "termina
   em dd/mm" para a equipe; a aba "Retomada" mostra o estado; `SELECT count(*) FROM atendimento_config WHERE modo = 'sombra' AND acompanhado_ate IS NULL`
   dá 0 (leitura, pela camada da equipe).
