# AG5 — Agenda: confirmação, lembrete e faltas

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (Princípio 7, D11, D8 e a seção "AG5 —
Confirmação, lembrete e faltas"). Quinta das oito entregas; depende da AG1 (schema de `agenda_envio`, `confirmar`, `marcarFalta`), da AG2
(aba "IA e avisos", onde entram os campos desta entrega), da AG3 (cartão do compromisso) e da AG4 (`agenda_confirmar`, bloco `<agenda>`,
`EfeitosDaAgenda`, `FreiosDaAgenda`, `agenda_envio.estado`/`evento_id`). Branch `spec-ag5-agenda-confirmacao-e-lembrete`. Migração: **a próxima
livre no momento da entrega** (reservar ao abrir a branch).

## Objetivo
Reduzir faltas sem trabalho da recepção: na véspera, quem tem horário recebe uma confirmação que pede resposta; a resposta cai na conversa e a IA
confirma, remarca ou cancela. Opcionalmente, um lembrete no dia. Quem não confirmou aparece de manhã no grupo; faltas são registradas, contadas e
alimentam o modo `sugere` (D8). Tudo com freio contra bloqueio do número.

## Decisões

Valem D1 a D15, os Princípios, AG1 e AG4. **[código]** = o código manda; **[recomendação]** = escolha desta spec.

- **DG5.1 [código] — Modelo do envio: o da retomada.** O laço segue `atendimento/retomada/LacoDaRetomada` (VR): a cada 60 s, por cliente ativo
  com o portão aberto, por número apontado para uma agenda ativa, **no máximo um envio por volta por número**; espaçamento aleatório de 45 a 180 s
  guardado no banco (`proximo_envio_em`); reserva em `agenda_envio` (`INSERT ... ON CONFLICT DO NOTHING`, chave da AG1 `(compromisso_id, tipo,
  referencia_inicio)`) **antes** do envio; envio pelo `EnvioNaConversa` (lock da conversa, elegibilidade relida sob o lock, `mensagem_enviada` gravada
  antes de soltar, garantia 8); estados `reservada → enviada | falhou | pulada`, e `incerta` para reserva velha (queda entre o POST e a marca), que
  **nunca** é reenviada. Só texto, nunca IA nem mídia.
- **DG5.2 [recomendação] — Migração.** `agenda_envio_numero (tenant_id, numero_id PK composta, proximo_envio_em timestamptz NULL, falhas_seguidas int
  DEFAULT 0, pausado_ate timestamptz NULL)` e `agenda_aviso_do_dia (tenant_id, numero_id, dia date, tipo ∈ 'sem_confirmacao'|'teto'|'resumo_da_manha',
  enviado_em, PK (tenant_id, numero_id, dia, tipo))`, as duas com RLS e a política padrão; `agenda.aviso_sem_confirmacao_hora` (`HH:MM`, padrão
  `'08:30'`). `resumo_da_manha` já entra no CHECK para a AG7 não migrar a tabela de novo.
- **DG5.3 [recomendação] — Teto, janela e espaçamento (D11).** Teto `assistente.agenda.envios.teto-por-numero-dia` (padrão 40, aceita 1–500) conta
  as linhas de `agenda_envio` `enviada` do número no dia do fuso da agenda com tipo de **mensagem ativa ao contato** (`confirmacao`, `lembrete`,
  `oferta_da_espera`, `aprovado`, `expirado`); avisos ao grupo e ao dono não contam. Janela: só entre 08:00 e 20:00 no fuso da agenda
  (`assistente.agenda.envios.janela-inicio/fim`). Espaçamento: 45–180 s por número (`SorteioSeguro`), **compartilhado com a retomada**: o laço da
  agenda não envia se o número tem `retomada_envio` ou `agenda_envio` enviada nos últimos 45 s (os dois são mensagem ativa do mesmo WhatsApp). O
  `FreiosDaAgenda` da AG4 ganha o espaçamento e passa a ser a única régua dos dois laços da agenda (esta e a AG6).
- **DG5.4 [recomendação] — Quando sai a confirmação.** Para cada compromisso `marcado` (não `pendente`, não `confirmado`) com `inicio` no dia
  seguinte (fuso da agenda) e `confirmacao_ativa`: a partir de `confirmacao_hora` da véspera até 20:00; **não** sai se o compromisso foi criado (ou
  remarcado pela última vez) a menos de 24 h do `inicio`. `referencia_inicio` = o `inicio` atual: remarcado depois da reserva, a chave muda e a
  reserva velha é descartada na hora de enviar (CAG5.5). Ordem dentro do número: `inicio` mais cedo primeiro. O que não coube até 20:00 (teto ou
  janela) fica `pulada` com motivo `teto` e entra no aviso da equipe (DG5.8).
- **DG5.5 [recomendação] — Lembrete no dia.** Com `lembrete_min_antes` não nulo: compromisso `marcado` ou `confirmado` sai em `inicio −
  lembrete_min_antes` (tolerância: até 30 min depois; mais atrasado que isso, `pulada`), dentro da janela; lembrete que cairia antes das 08:00 sai às
  08:00 se ainda faltar mais de 30 min. Valores da tela: desligado, 60, 120, 180 (o banco aceita 30–1440).
- **DG5.6 [recomendação] — Para quem não sai.** Relido sob o lock da conversa, antes do POST: contato bloqueado (`bloqueio_contato`), ignorado da IA
  (`ContatosIgnorados`), "sem interesse" (`contato_sem_retomada`, VR D4), sem telefone, compromisso não mais na situação/horário da reserva, agenda
  desativada ou portão fechado (CAG8.1), número desconectado ou desativado. Cada caso vira `pulada` com o motivo em código (nunca o telefone no log).
- **DG5.7 [recomendação] — Compromisso sem conversa** (marcado pelo painel ou grupo com telefone): o envio usa o número **da conversa** quando há;
  sem conversa, o número de menor id apontado para a agenda, ativo e conectado. A conversa é criada no envio (`(numero_id, jid do telefone)`, como o
  envio em massa cria: `TelefonesDoEnvio`/`EnvioEmMassa`) e o `conversa_id` é gravado no compromisso, para que a resposta caia na conversa certa.
- **DG5.8 [recomendação] — Avisos à equipe.** (a) "Sem confirmação": em `aviso_sem_confirmacao_hora` do dia (padrão 08:30), no grupo interno de cada
  número da agenda que tenha grupo, uma mensagem com "Ainda sem confirmação hoje:" e uma linha por compromisso `marcado` do dia que recebeu
  confirmação e não confirmou (`HH:MM · nome · serviço`), no máximo 30 linhas (+ "e mais N, veja no painel"); reservada em `agenda_aviso_do_dia`
  (uma vez por dia por número, CAG5.6). Nunca cancela nada. (b) "Teto": quando a primeira confirmação do dia fica `pulada` por teto, um aviso
  "Não enviei N confirmações de amanhã (limite diário do WhatsApp): ..." com a mesma forma, uma vez por dia por número.
- **DG5.9 [recomendação] — A resposta do contato.** A mensagem enviada é registrada como mensagem da clínica (autor `ia`, como a retomada) e a conversa
  não muda de estado. Se a conversa está em `ia`, a resposta segue o fluxo normal (AG4): o bloco `<agenda>` mostra, por compromisso, "confirmação
  pedida em <data>" (evento `confirmacao_pedida`, gravado junto com a marca `enviada`) e a regra da agenda v2 (publicada por esta entrega) diz: "se a
  pessoa responder a uma confirmação pedida com sim, chame agenda_confirmar; se pedir outro horário, consulte e remarque; se não puder ir, cancele".
  Se a conversa está com a equipe (`humano`), a equipe confirma no painel ou no grupo. `agenda_confirmar` de compromisso sem confirmação pedida
  também vale (a pessoa confirma por conta própria).
- **DG5.10 [recomendação] — Remarcar perto do horário.** A confirmação pede resposta na véspera; o prazo `ia_altera_ate_horas` (padrão 2 h) continua
  valendo para a IA. Remarcar pela resposta da confirmação usa as mesmas ferramentas e regras da AG4.
- **DG5.11 [recomendação] — Textos.** Padrões no código (`TextosDaAgenda`): confirmação "Oi, {nome}! Confirmando seu horário de {servico} {dia}, às
  {hora}{, com profissional}. Pode confirmar respondendo *sim*? Se precisar mudar, é só falar aqui." e lembrete "Lembrete: seu horário de {servico} é
  hoje às {hora}. Até já!". Editáveis em "IA e avisos" (`texto_confirmacao`, `texto_lembrete`, nulos = padrão): 1–300 caracteres depois de aparar,
  obrigatórias `{dia}` e `{hora}`, permitidas só `{nome}`, `{servico}`, `{dia}`, `{hora}`, `{profissional}`, `{negocio}`; chave desconhecida ou chave
  aberta = erro de validação em português no campo. `{, com profissional}` no padrão é a regra da DA14 (só com mais de um profissional ativo); no
  texto editado, `{profissional}` vazio com um só profissional. `{nome}` = primeiro nome do `contato_nome`. `{dia}` = "amanhã, quinta, 12/12" na
  confirmação e "hoje" no lembrete.
- **DG5.12 [recomendação] — Faltas.** Marcar falta: painel (AG3, ação que já existe) e grupo (AG7). Contador = compromissos `faltou` da conversa com
  `inicio` nos últimos 12 meses (a mesma conta da DG4.13), mostrado no cartão do compromisso ("2 faltas nos últimos 12 meses") e no cartão da
  conversa. Relatório **Agenda › Faltas** (`cliente/agenda/faltas`): período (7, 30, 90 dias, personalizado), total de compromissos com `inicio` no
  período e já passados, faltas, taxa, e por serviço (nome, total, faltas, taxa). Compromisso passado que ninguém marcou como atendido nem falta
  conta como "sem registro" (aparece à parte, não entra na taxa).

## Escopo
1. Migração (DG5.2) com testes de subida e volta.
2. `atendimento/agenda/LacoDaConfirmacao` (confirmação e lembrete, DG5.1 a DG5.7), `SmartLifecycle`, 60 s, só com `tarefas-de-fundo` e a chave
   geral; `FreiosDaAgenda` com o espaçamento (DG5.3); recuperação da subida: reservas `reservada` velhas viram `incerta`.
3. `atendimento/agenda/AvisosDoDia` (DG5.8), no mesmo laço.
4. Bloco `<agenda>` com "confirmação pedida" e regras da agenda v2 (publicada pela migração, motivo "AG5: confirmação").
5. Textos editáveis (DG5.11): validação no servidor (`ValidacaoDaAgenda` ganha as regras de modelo de texto) e os campos em "IA e avisos" (AG2) com
   prévia do texto montado para um compromisso de exemplo.
6. Faltas (DG5.12): contador no cartão (AG3) e na conversa; rota `GET /api/cliente/agenda/faltas?de=&ate=` e a tela.
7. `docs/contrato/openapi-atendimento.json` (rota de faltas, campos novos da configuração) e golden.

## Fora do escopo
- Cancelar sozinho quem não confirmou (nunca). Confirmação por botão/lista do WhatsApp ou modelo da API oficial (só texto na Evolution).
- Resumo da manhã e avisos ao dono no privado (AG7). Lista de espera (AG6). Indicadores (AG8).
- Mais de um lembrete por compromisso; lembrete por SMS ou e-mail.

## Arquivos e interfaces
- Migração `V<N>__agenda_confirmacao.sql`; `Dockerfile`, `atualizar-java.sh`, `test_flyway_no_rollback.py`.
- `agenda` (raiz): `ConsultasDaAgenda` ganha `List<Compromisso> paraConfirmar(agendaId, LocalDate dia)`, `paraLembrar(agendaId, Instant ate)`,
  `semConfirmacao(agendaId, LocalDate dia)`, `RelatorioDeFaltas faltas(agendaId, LocalDate de, LocalDate ate)`; `OperacoesDaAgenda` ganha
  `registrarEnvio(compromissoId, tipoDoEvento)` (grava `confirmacao_pedida`/`lembrete_enviado` em `agenda_evento`, origem `sistema`).
- `atendimento/agenda/`: `LacoDaConfirmacao`, `AvisosDoDia`, `FreiosDaAgenda` (espaçamento), `TextosDaAgenda` (modelos e montagem),
  `ConversaParaOEnvio` (DG5.7), `FaltasController` (`GET /api/cliente/agenda/faltas`, função de painel `agenda` ver).
- Front: `cliente/agenda/configurar` (aba "IA e avisos": textos, hora do aviso), `cliente/agenda/faltas`, cartão do compromisso e da conversa.
- `PropriedadesDaAgenda`: `envios.teto-por-numero-dia`, `envios.janela-inicio`, `envios.janela-fim` (validados na subida).

## Critérios de aceite
- **CAG5.1** Cada compromisso recebe no máximo uma confirmação e um lembrete por `inicio`, mesmo com o processo derrubado entre a reserva e o envio
  (vira `incerta`, não reenvia) e com dois laços simultâneos (duas instâncias do laço no teste).
- **CAG5.2** Com a confirmação enviada e a conversa em `ia`: "sim" → a IA (simulada) chama `agenda_confirmar` e o compromisso fica `confirmado` com
  evento `confirmado` origem `ia`; "não posso, tem sexta?" → consulta e remarca, e a confirmação do novo horário não é enviada de novo se o novo
  `inicio` já está a menos de 24 h.
- **CAG5.3** 100 compromissos para amanhã no mesmo número, teto 40: saem 40, espaçados entre 45 e 180 s pelo relógio injetado, todos entre
  `confirmacao_hora` e 20:00; 60 ficam `pulada` (teto) e o aviso de teto sai uma vez no grupo, sem nome a mais que os 30 + "e mais".
- **CAG5.4** Nenhum envio a contato bloqueado, ignorado da IA, "sem interesse" ou sem telefone, nem com o portão fechado ou a agenda desativada
  (marcados `pulada` com o motivo).
- **CAG5.5** Compromisso cancelado ou remarcado depois da reserva não recebe a mensagem do horário antigo (conferido sob o lock antes do POST).
- **CAG5.6** O aviso "sem confirmação" sai uma vez por dia por número, na hora configurada, só com quem recebeu confirmação e não confirmou, sem
  `observacao`; dia sem ninguém pendente não gera aviso.
- **CAG5.7** Lembrete sai em `inicio − lembrete_min_antes` dentro da janela; desligado, nunca; atrasado mais de 30 min, `pulada`.
- **CAG5.8** Compromisso sem conversa: a mensagem sai pelo número certo, a conversa é criada uma vez e o compromisso passa a apontar para ela.
- **CAG5.9** Textos: falta de `{dia}` ou `{hora}`, chave desconhecida, mais de 300 caracteres → 422 com a mensagem no campo; texto válido aparece na
  prévia e é o enviado.
- **CAG5.10** Faltas: o contador do cartão conta só os últimos 12 meses daquela conversa; o relatório bate com os compromissos do cenário (total,
  faltas, taxa, por serviço, "sem registro" à parte).
- **CAG5.11** Espaçamento compartilhado: com uma retomada enviada há 20 s pelo mesmo número, a confirmação espera.

## Testes exigidos
Integração com PostgreSQL de teste, `RelogioDeTeste` (avança o relógio; nenhum `sleep` real), Evolution simulada, IA simulada para as respostas.
- CAG5.1 → `atendimento/agenda/ConfirmacaoUmaVezTest` (queda simulada entre reserva e POST; dois laços em threads).
- CAG5.2 → `atendimento/agenda/RespostaDaConfirmacaoTest` (roteiros: `agenda_confirmar`; `agenda_horarios` + `agenda_remarcar`).
- CAG5.3, CAG5.11 → `atendimento/agenda/FreiosDaAgendaTest` (100 compromissos, teto 40, janela, espaçamento, retomada recente).
- CAG5.4, CAG5.5 → `atendimento/agenda/ElegibilidadeDoEnvioTest`. CAG5.6 → `atendimento/agenda/AvisoSemConfirmacaoTest`.
- CAG5.7 → `atendimento/agenda/LembreteTest`. CAG5.8 → `atendimento/agenda/EnvioSemConversaTest`.
- CAG5.9 → `agenda/domain/ModeloDeTextoTest` (unidade) e contrato da configuração. CAG5.10 → `atendimento/agenda/FaltasTest` e spec do Angular.
- Migração → `MigracaoDaV<N>Test`, `VoltaDaV<N>ParaV<N-1>Test`.

## Verificação ponta a ponta
- `python scripts/suite.py backend`; módulo `atendimento.agenda`; `npm test` do front.
- Ambiente de teste: adiantar o relógio até a véspera às 17:00 e conferir a confirmação na Evolution simulada; responder "sim" e ver `confirmado`.
- Demonstração (chave ligada pelo dono): um compromisso para amanhã, conferir a confirmação às 17:00, responder pelo celular, conferir o aviso das
  08:30 e o relatório de faltas depois de marcar uma falta.

## Riscos
0. A v2 das regras da agenda é publicada pela migração por cima da versão vigente. Com `AGENDA_ATIVO` desligada em produção, ninguém editou a v1;
   se o dono tiver publicado uma versão própria antes deste merge, a migração publica a v2 mesmo assim (o histórico guarda a dele para "voltar"), e o
   PR avisa. O mesmo vale para a v3 da AG6.
1. Mensagem ativa na Evolution (risco 3 do pedido): teto conservador, janela, espaçamento compartilhado, nunca para contato frio (só quem tem
   compromisso). O termo de risco precisa citar esses envios (pendência do dono).
2. Conversa com a equipe (`humano`) não confirma pela IA: a equipe vê "sem confirmação" no aviso das 08:30.

## Perguntas para o dono
- D11: confirmação ligada por padrão, lembrete desligado, teto de 40 por número/dia e janela 08:00–20:00. Confirma ou ajusta? (A spec segue com esses valores.)
- Termo de risco e política de privacidade precisam citar a confirmação e o lembrete como mensagens ativas da Evolution (texto jurídico, fora do código).
