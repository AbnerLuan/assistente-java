# AG6 — Agenda: lista de espera que reocupa o horário

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (Princípio 7, D11 e a seção "AG6 — Lista de espera
que reocupa o horário"). Sexta das oito entregas; depende da AG1 (`agenda_espera`, motor, operações, `CompromissoExpirado`), da AG3 (calendário),
da AG4 (ferramentas, laço, `CompromissoMudou`, `EfeitosDaAgenda`) e da AG5 (`FreiosDaAgenda` com teto, janela e espaçamento; `agenda_envio.estado`).
Branch `spec-ag6-agenda-lista-de-espera`. Migração: **a próxima livre no momento da entrega**.

## Objetivo
Horário cancelado vira horário vendido: quem não achou horário entra na lista de espera (pela IA, pelo painel ou pelo grupo) e, quando um horário que
lhe serve abre, recebe a oferta, uma pessoa por vez, com o horário segurado enquanto ela decide. O cliente vê quantos horários a lista recuperou.

## Decisões

Valem D1 a D15, os Princípios, AG1, AG4 e AG5. **[código]** = o código manda; **[recomendação]** = escolha desta spec.

- **DG6.1 [recomendação] — A oferta é um pendente.** Ofertar = `OperacoesDaAgenda.marcar` com `pendente = true`, `origem = 'ia'`, a conversa da
  entrada, o serviço e (se houver) o recurso dela, `pendente_ate = agora + assistente.agenda.espera.prazo-min` (padrão 30, aceita 5–240) e
  `waMsgId = 'espera:<espera_id>:<inicio>'` (idempotente pela chave da AG1). O horário fica **ocupado no banco** enquanto a oferta vale: duas ofertas
  simultâneas do mesmo horário são impossíveis pela restrição de exclusão (CAG6.2), sem trava nova. A entrada passa a `ofertada` com
  `ofertado_inicio`, `ofertado_ate` e `compromisso_id` (coluna nova).
- **DG6.2 [recomendação] — Gatilho por fila no banco, não por memória.** As operações da AG1 que liberam horário (`cancelar`, `remarcar` (o horário
  antigo), `expirarVencidos`, `removerBloqueio`) gravam, **na mesma transação**, uma linha em `agenda_vaga (tenant_id, id, agenda_id, recurso_ids
  bigint[], periodo tstzrange, motivo ∈ cancelado|remarcado|expirado|bloqueio_removido, criada_em, processada_em NULL)` — só quando a agenda tem
  `lista_de_espera = true` e existe entrada `ativa`. O `LacoDaListaDeEspera` (60 s; também acordado pelo `CompromissoMudou` depois do commit)
  processa as vagas não processadas. Queda no meio: a vaga continua não processada e é retomada (garantia de "o horário não fica preso", CAG6.3).
- **DG6.3 [recomendação] — Quem recebe.** Para cada vaga com `upper(periodo) > agora + 2 h` (`assistente.agenda.espera.antecedencia-min`, padrão 120)
  e `lower(periodo) < hoje + horizonte_dias`: entradas `ativa` da agenda, `valido_ate ≥ hoje`, **na ordem de chegada** (`criado_em`, depois `id`); para
  cada uma, o motor (`horariosLivres` com o serviço e o recurso da entrada, `de`/`ate` = a vaga, `quantidade = 1`, regras de oferta da IA: expediente,
  bloqueio, intervalo, antecedência) acha um início dentro da vaga que combine com `preferencia_json` (dias da semana e períodos manhã/tarde/noite do
  motor; preferência vazia = qualquer); a primeira entrada que tiver início recebe a oferta. Pula entradas: com oferta em aberto; já ofertadas para o
  mesmo `inicio` (reserva única `agenda_envio (espera_id, 'oferta_da_espera', referencia_inicio)`); da conversa que já tem compromisso futuro do mesmo
  serviço (essa entrada vira `atendida`, DG6.6); de contato bloqueado, ignorado, "sem interesse" ou sem telefone (DG5.6). Uma vaga pode render mais de
  uma oferta (vaga de 2 h, serviços de 1 h), uma de cada vez por recurso.
- **DG6.4 [recomendação] — Mensagem.** "Abriu um horário de {servico} {dia}, às {hora}{, com profissional}. Quer que eu marque para você?" (texto do
  código; o texto da opção da DA14). Sai pelo `LacoDaConfirmacao`/`FreiosDaAgenda` da AG5 (teto, janela 08:00–20:00, espaçamento, lock da conversa,
  `mensagem_enviada`, reserva antes). Sem vaga de envio agora (janela ou espaçamento), a oferta espera na fila; se o horário ofertável sair do alcance
  (menos de 2 h), a vaga é descartada. Oferta só é criada quando o envio pode sair na mesma volta: nunca se segura horário com mensagem parada.
  O evento `oferta_da_espera` é gravado em `agenda_evento`.
- **DG6.5 [recomendação] — A resposta.** A conversa recebe no `<agenda>` o compromisso pendente com a marca "oferta da lista de espera, vale até HH:MM".
  Regras da agenda v3 (publicadas pela migração): "sim" → `agenda_marcar` com o mesmo serviço e início; a ferramenta reconhece o pendente da espera da
  própria conversa naquele horário e o **aprova** (`OperacoesDaAgenda.aprovar`, `Autor.ia()`, evento `aprovado` origem `ia`), devolvendo `{ok, texto}`;
  em modo efetivo `sugere` (agenda em `sugere` ou faltoso), o pendente fica, `pendente_ate` passa a `agora + pendente_validade_min` e a equipe é avisada
  como na AG4 ("⏳ Aguardando aprovação"). "Não" → `agenda_cancelar` do pendente (a vaga volta e vai à próxima pessoa); a entrada volta a `ativa`.
  "Não quero mais esperar" → `agenda_lista_de_espera {sair: true}` → entrada `saiu`. Silêncio → o pendente expira (AG1), a entrada volta a `ativa`, a
  vaga reaparece pela DG6.2 e vai à próxima (quem não respondeu não recebe de novo o mesmo início).
- **DG6.6 [recomendação] — Fim da entrada.** `atendida` quando a oferta vira marcado (DG6.5) ou quando a conversa marca o mesmo serviço por outro
  caminho (IA, painel, grupo: conferido no `CompromissoMudou` `criado`/`aprovado`); `expirada` em `valido_ate` (padrão 30 dias depois da entrada,
  1–90; passada pelo laço diário); `saiu` a pedido. Uma conversa tem no máximo uma entrada `ativa`/`ofertada` por serviço (índice único parcial).
- **DG6.7 [recomendação] — A ferramenta da IA.** `agenda_lista_de_espera {servico_id, recurso_id?, dias? (lista de seg..dom), periodos? (manha|tarde|noite),
  sair?}` entra na lista da AG4 só quando `lista_de_espera = true` (reconferido na execução) e o serviço tem `ia_pode_marcar`. Devolve `{ok, texto}`
  ("Coloquei você na lista de espera de {servico}; se abrir um horário {preferência}, te aviso aqui.") ou erro. Conta nas 4 voltas. Sombra: `simulado`.
  Regras v3 acrescentam: "sem horário que sirva, ofereça a lista de espera; com aceite, use agenda_lista_de_espera com as preferências que a pessoa
  disser; nunca prometa que vai abrir".
- **DG6.8 [recomendação] — Equipe.** Painel **Agenda › Lista de espera** (`cliente/agenda/espera`): entradas ativas e ofertadas por serviço (nome,
  serviço, preferência, desde quando, situação, "ofertado HH:MM, vale até HH:MM"), incluir (contato da conversa por busca, como a marcação à mão da AG3,
  ou nome+telefone, que cria a conversa no primeiro envio, DG5.7), tirar da lista. Rotas `GET/POST /api/cliente/agenda/espera`, `DELETE /api/cliente/agenda/espera/{id}`
  (função de painel `agenda`: ver/editar). Pelo grupo: ferramenta da AG7.
- **DG6.9 [recomendação] — Aviso ao grupo.** "✅ Lista de espera reocupou: {servico} · {texto} · {nome}" quando a oferta vira marcado (tipo
  `aviso_da_equipe`, chave do evento, AG4). Liga/desliga é da AG7.
- **DG6.10 [recomendação] — Indicador.** "Horários recuperados pela lista de espera" = compromissos com evento `oferta_da_espera` e depois `aprovado`
  (situação atual `marcado`, `confirmado`, `atendido` ou `faltou`); os que expiraram ou foram cancelados antes de marcar não contam (CAG6.5). A AG8
  mostra; aqui entra a consulta (`ConsultasDaAgenda.recuperadosPelaEspera(de, ate)`) e o número na tela da lista.
- **DG6.11 [recomendação] — Migração.** `agenda_vaga` (DG6.2, RLS e política); `agenda_espera.compromisso_id` (FK composta, `ON DELETE SET NULL
  (compromisso_id)`); índice único parcial `(tenant_id, conversa_id, servico_id) WHERE situacao IN ('ativa','ofertada')`; `agenda_espera.origem` ∈
  `ia|painel|grupo`. A entrada continua com `conversa_id NOT NULL` (AG1): entrada sem conversa cria a conversa na inclusão (DG6.8), sem colunas de
  nome e telefone na espera. Retenção da AG1 passa a apagar `agenda_vaga` processada há mais de 30 dias.

## Escopo
1. Migração (DG6.11) com testes de subida e volta; regras da agenda v3.
2. Gatilho das vagas nas operações da AG1 (DG6.2) e `atendimento/agenda/LacoDaListaDeEspera` (DG6.3, DG6.4, DG6.6), `SmartLifecycle`, 60 s.
3. Ferramenta `agenda_lista_de_espera` (DG6.7) e o reconhecimento da oferta em `agenda_marcar` (DG6.5).
4. Tela e rotas da lista (DG6.8), aviso ao grupo (DG6.9), consulta do indicador (DG6.10).
5. `docs/contrato/openapi-atendimento.json` (rotas da espera) e golden.

## Fora do escopo
- Oferecer a várias pessoas ao mesmo tempo ("quem responder primeiro"): uma por vez (pedido).
- Prioridade manual na fila, lista de espera por profissional fora do serviço, espera sem serviço.
- Indicadores no painel de Indicadores e na ficha (AG8); liga/desliga dos avisos (AG7).

## Arquivos e interfaces
- Migração `V<N>__agenda_espera.sql`; `Dockerfile`, `atualizar-java.sh`, `test_flyway_no_rollback.py`.
- `agenda` (raiz): `ListaDeEspera` (interface: `Entrada entrar(PedidoDeEspera)`, `sair(esperaId, Autor)`, `List<Entrada> ativas(agendaId)`,
  `Optional<Oferta> ofertar(vagaId, Instant agora)`, `int vencerEntradas(LocalDate hoje)`), records `PedidoDeEspera`, `Entrada`, `Oferta`;
  `application/ListaDeEsperaPadrao`; `domain/PreferenciaDaEspera` (combina dia/período, unidade); `OperacoesDaAgendaPadrao` (grava `agenda_vaga`).
- `atendimento/agenda/`: `LacoDaListaDeEspera`, `FerramentasDaAgenda` (ferramenta nova e aprovação da oferta), `ListaDeEsperaController`.
- Front: `cliente/agenda/espera` e o item no menu da Agenda.

## Critérios de aceite
- **CAG6.1** Dado um horário de quinta 15:00 liberado e duas entradas (A: só terças; B: quintas à tarde, chegou depois), a oferta vai só a B.
- **CAG6.2** Nunca duas ofertas do mesmo horário em aberto: com 3 entradas compatíveis e dois laços simultâneos, exatamente uma oferta (um pendente,
  uma mensagem).
- **CAG6.3** Sem resposta até `ofertado_ate`: o pendente expira, a entrada volta a `ativa`, a vaga reaparece e a próxima entrada recebe a oferta na
  volta seguinte; a primeira não recebe de novo o mesmo início; com o processo derrubado entre a vaga e a oferta, a vaga é retomada na subida.
- **CAG6.4** Quem responde "sim" depois que a oferta expirou e outro já marcou recebe `horario_ocupado` com alternativas, nunca "marcado".
- **CAG6.5** O indicador conta só ofertas que viraram marcado; oferta recusada, expirada ou cancelada depois não conta.
- **CAG6.6** "Sim" dentro do prazo: o mesmo compromisso passa de `pendente` a `marcado` (sem novo compromisso), entrada `atendida`, aviso "Lista de
  espera reocupou" uma vez; em `sugere`, fica pendente e a equipe é avisada.
- **CAG6.7** Freios: ofertas contam no teto do número, só saem entre 08:00 e 20:00, com o espaçamento compartilhado; horário a menos de 2 h não é
  ofertado; contato bloqueado, ignorado ou "sem interesse" é pulado.
- **CAG6.8** A entrada vence em `valido_ate` e quando a conversa marca o serviço por outro caminho; a ferramenta e as rotas recusam segunda entrada
  ativa do mesmo serviço na mesma conversa; com `lista_de_espera = false`, a ferramenta não é oferecida e nenhuma vaga é gravada.
- **CAG6.9** Isolamento: vagas, entradas e ofertas de um cliente nunca alcançam conversa de outro (RLS e teste entre clientes).

## Testes exigidos
Integração com PostgreSQL de teste, `RelogioDeTeste`, Evolution simulada, IA simulada.
- CAG6.1 → `agenda/domain/PreferenciaDaEsperaTest` (unidade) e `atendimento/agenda/OfertaDaEsperaTest`.
- CAG6.2 → `atendimento/agenda/OfertaUnicaTest` (dois laços em threads). CAG6.3 → `atendimento/agenda/EsperaSemRespostaTest`.
- CAG6.4, CAG6.6 → `atendimento/agenda/RespostaDaOfertaTest` (roteiros da IA simulada). CAG6.5 → `atendimento/agenda/RecuperadosPelaEsperaTest`.
- CAG6.7 → `atendimento/agenda/FreiosDaEsperaTest`. CAG6.8 → `atendimento/agenda/FimDaEntradaTest` e contrato das rotas.
- CAG6.9 → `isolamento/AgendaEntreClientesTest` (tabela nova) e `rotas-entre-clientes.json`. Migração → `MigracaoDaV<N>Test`, `VoltaDaV<N>ParaV<N-1>Test`.
- Spec do Angular da tela da lista.

## Verificação ponta a ponta
- `python scripts/suite.py backend`; módulo `atendimento.agenda`; `npm test`.
- Demonstração: um contato entra na lista pela conversa; cancelar no painel um horário compatível; conferir a oferta no celular, responder "sim",
  ver o compromisso marcado, a entrada atendida, o aviso no grupo e o número de recuperados.

## Perguntas para o dono
- Nenhuma que bloqueie. O prazo da oferta (30 min) e a antecedência mínima (2 h) ficam configuráveis por propriedade; ajustar se o dono preferir outro padrão.
