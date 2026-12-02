# AG4 — Agenda: a IA marcando

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (Princípios, D1 a D15, Motor e a seção
"AG4 — A IA marcando"). Quarta das oito entregas da agenda; depende da AG1 (banco, motor, `PortaoDaAgenda`, `OperacoesDaAgenda`) e usa a
configuração da AG2 e o calendário da AG3 (aprovar pendente pelo painel). Branch `spec-ag4-agenda-ia-marcando`, a partir da `main` com a
AG3 mergeada. Migração: **V47** (reservada; a V45 é da AG2 e a V46 da AG3).

## Objetivo
Com a agenda ligada para o número, a IA deixa de só pré-agendar: consulta horários livres de verdade, oferece, marca, remarca e cancela na
conversa, e só diz "marcado" depois de a ferramenta gravar. Avisa a equipe no grupo sem transferir. Com a agenda desligada em qualquer nível,
o pedido ao modelo e o atendimento ficam **byte a byte** os de hoje (golden).

## Decisões

Valem D1 a D15, os Princípios e as decisões da AG1 (DA1 a DA22). **[código]** = o código manda; **[recomendação]** = escolha desta spec.

- **DG4.1 [código] — Onde mora a cola.** `agenda` não depende de `atendimento` (CAG1.20). Tudo o que liga a agenda ao atendimento (ferramentas,
  bloco `<agenda>`, avisos, mensagens ao contato, recuperação) fica no subpacote novo `atendimento/agenda/`, que depende só da **raiz** do módulo
  `agenda`. `arquitetura/AgendaForaDoCaminhoDoAtendimentoTest` passa a aceitar, além de `Retencao` e `DadosIniciaisParaAAgenda`, o pacote
  `atendimento.agenda..` e os pontos de entrada listados em "Arquivos" (`IaNaNuvem`, `RecuperacaoNaSubida`), e nada mais.
- **DG4.2 [recomendação] — Portão por número.** `PortaoDaAgenda#valeParaNumero(long numeroId)` devolve `Optional<AgendaDoNumero(agendaId, fuso,
  modoIa, iaAlteraAteHoras, ofertas, sugerirAposFaltas, pendenteValidadeMin, listaDeEspera)>`. Ordem: (1) `valeParaCliente()` falso → vazio **sem ler
  tabela da agenda** (CAG4.1); (2) uma leitura de `agenda_numero JOIN agenda` → vazio se não aponta, `ativa = false` ou `modo_ia = 'desligada'`.
  As ferramentas valem só com: provedor `nuvem`, perfil ATENDIMENTO, `valeParaNumero` presente. Reconferido **na execução** de cada ferramenta
  (garantia 5), não só ao montar a lista.
- **DG4.3 [código, conferido na doc da API em 01/12] — Formato do laço.** Com a agenda valendo, `tools` = `[decidir, agenda_horarios, agenda_marcar,
  agenda_remarcar, agenda_cancelar, agenda_confirmar]` (nessa ordem, fixa: muda o prefixo do cache só com a agenda ligada) e `tool_choice =
  {"type":"any","disable_parallel_tool_use":true}`; `thinking` segue `disabled` (como hoje). Cada volta: a resposta do modelo (o `content` inteiro)
  entra como mensagem `assistant`; o resultado vai numa mensagem `user` com **um** bloco `{"type":"tool_result","tool_use_id":...,"content":"<json>"}`
  (`is_error: true` só para `ferramenta_indisponivel` e `argumentos_invalidos`; desfechos de domínio, como `horario_ocupado`, são conteúdo normal).
  `decidir` encerra o laço e é interpretado por `IaNaNuvem.interpretar` como hoje. **Risco registrado (conferido na documentação em 01/12):**
  Claude Sonnet 5.5, Opus 5.5, Fable 5.1/5.2 e Mythos 5.1/5.2 devolvem 400 para `tool_choice` `any`/`tool`, qualquer que seja o
  `thinking` (a restrição é do modelo; o thinking adaptive em si não impede o forçado); os 5.5 também devolvem 400 para
  `thinking: {"type":"disabled"}`. Por isso o caminho de hoje (`decidir` forçado com thinking disabled) já quebra nesses modelos,
  inclusive `claude-opus-5-5` e `claude-fable-5-1`, que o painel oferece (tratado à parte, ver `docs/pendencias.md`). A AG4 não muda isso.
  O modelo padrão (`claude-sonnet-5`), Opus 5, Fable 5 e Haiku 5.5 aceitam o forçado; com o forçado a resposta começa no `tool_use`, sem
  thinking. Suportar os 5.5 exige spec própria: `tool_choice auto` com `disable_parallel_tool_use`, `strict: true` nas ferramentas,
  "termine sempre com decidir" e resposta sem `tool_use` tratada como fora do contrato. Antes de implementar, conferir de novo na documentação atual da API o formato de `tool_result` e de `tool_choice`.
- **DG4.4 [recomendação] — Limites do laço.** No máximo **4 chamadas de ferramenta da agenda** por pedido; a 5ª chamada que não seja `decidir`,
  texto solto, `max_tokens`, duas chamadas na mesma resposta ou nome fora da lista oferecida = `fora_do_contrato` (o `erro_ia` de hoje, mesma
  transferência automática). O `PrazoTotal` (`assistente.atendimento.prazo-total`) vale para o laço inteiro. Cada chamada ao modelo grava uma linha
  em `uso` (tipo de hoje: `atendimento_resposta`/`atendimento_sombra`), porque o custo aconteceu.
- **DG4.5 [recomendação] — Escritas sob o lock da conversa, curtas.** A chamada ao modelo continua fora do lock (como hoje). Cada ferramenta de
  **escrita** executa dentro de `LocksDeConversa.comLock(numeroId, jid, ...)`, só pelo tempo da transação da agenda; nunca dois locks de conversa
  ao mesmo tempo. Fecha o risco 3 da AG1 (limite de futuros na corrida de dois pedidos do mesmo contato).
- **DG4.6 [recomendação] — Idempotência.** A chave é o `wa_msg_id` da última mensagem do contato no pedido (a mesma regra de
  `ProximosPassos.chave`: sem `wa_msg_id`, `mensagem:<id>`; sem mensagem, `pedido:<id>`). `agenda_marcar` passa essa chave em
  `PedidoDeMarcacao.waMsgId`; o índice único da AG1 devolve o compromisso existente (CAG1.14). Consequência: **uma marcação por mensagem do
  contato**; um segundo `agenda_marcar` no mesmo pedido, para outro serviço/horário, devolve `{erro: "uma_marcacao_por_vez"}` e a regra da agenda
  manda a IA marcar o segundo depois. `agenda_remarcar` para o horário em que o compromisso já está e `agenda_cancelar` de compromisso já
  cancelado devolvem `ok` sem gravar evento (repetição inofensiva).
- **DG4.7 [recomendação] — Efeitos fora da IA por eventos + reserva (caixa de saída).** A AG1 só publica `CompromissoExpirado`. A AG4 acrescenta à
  raiz da agenda o evento `CompromissoMudou(compromissoId, eventoId, tipo, origem)`, publicado **depois do commit** por toda operação que grava
  `agenda_evento`. Os efeitos (aviso ao grupo, mensagem ao contato, `proximo_passo`, linha do tempo) ficam em `atendimento/agenda/EfeitosDaAgenda`,
  disparados pelo ouvinte e também por um **varredor de 60 s** que pega eventos das últimas 24 h sem efeito registrado (queda entre o commit e o
  ouvinte). Cada efeito que envia algo é reservado em `agenda_envio` pela chave nova `(tenant_id, evento_id, tipo)` antes de enviar: sai no máximo
  uma vez (garantia 6). Estado só no banco (DA22).
- **DG4.8 [recomendação] — Migração da AG4.** (a) `agenda_envio.evento_id bigint NULL` (FK composta para `agenda_evento`, CASCADE), índice único
  parcial `(tenant_id, evento_id, tipo) WHERE evento_id IS NOT NULL`, e o único da AG1 `(tenant_id, compromisso_id, tipo, referencia_inicio)` passa
  a valer só `WHERE compromisso_id IS NOT NULL AND evento_id IS NULL` (aviso de "marcado" e de "cancelado" do mesmo horário não colidem);
  (b) `agenda_envio.tipo` ganha `resposta_da_agenda` (recuperação, DG4.12), `expirado` (mensagem ao contato no pendente vencido) e `efeitos_aplicados` (a marca de que os efeitos de um evento já foram aplicados: é por ela que o varredor acha o evento sem efeito);
  (c) `agenda_envio.estado text NOT NULL DEFAULT 'enviada'` ∈ `reservada|enviada|falhou|incerta|pulada` (o modelo da `retomada_envio`, V13);
  (d) `atendimento_pedido.agenda_json text NULL` (efeitos e métricas do laço, DG4.11); (e) camada `equipe.ia_regras_da_agenda_versao` (DG4.9).
  Só acrescenta: elo `N) echo N-1` em `atualizar-java.sh`, label do `Dockerfile`, `MigracaoDaVNTest` e `VoltaDaVNParaVN-1Test`.
- **DG4.9 [recomendação, D9] — Regras da agenda como camada publicada.** Tabela `equipe.ia_regras_da_agenda_versao` (mesmo desenho de
  `equipe.ia_regras_fixas_versao`, V34: só inclusão, `versao`, `texto`, `publicado_em`, `publicado_por`, `motivo`), função `SECURITY DEFINER`
  `equipe.ia_regras_da_agenda_publicada()` para a sessão do cliente ler, semente v1 com o texto da seção "Regras da agenda (v1)" abaixo.
  Em Administração › IA, aba nova **"Regras da agenda"** com rascunho, prévia, publicar com motivo, histórico e voltar, pelas rotas
  `/api/equipe/ia/regras-da-agenda` (+ `/rascunho`, `/previa`, `/publicar`, `/versoes`, `/versoes/{versao}`, `/versoes/{versao}/voltar`), no molde
  de `/api/equipe/ia/regras-fixas` (mesma barreira: só o administrador publica). O bloco `<regras_da_agenda>` entra no `system` logo depois das
  regras fixas, **sem** `cache_control` (nicho, instruções e base já usam 3 marcas; a memória do contato, quando há, já vem depois sem cache).
  A coluna `uso.ia_regras_versao` continua sendo só das regras fixas; a versão das regras da agenda vai em `agenda_json` (DG4.11).
- **DG4.10 [recomendação] — Bloco `<agenda>` no conteúdo do usuário**, depois de `</contexto>` e antes de `<conversa>`, escapado como o resto (só `&`,
  `<`, `>`). Conteúdo, nesta ordem: modo (`marca`/`sugere`, já com a regra dos faltosos aplicada) e prazo de alteração ("a IA pode remarcar ou
  cancelar até N h antes"); calendário dos próximos 14 dias no fuso da agenda (`<dia data="2026-12-03">quarta, 03/12</dia>`, marcando
  "hoje"/"amanhã" e os dias sem expediente); serviços ativos com `ia_pode_marcar` (id, nome, duração em min, quem faz quando há mais de um
  profissional, `nota_para_ia`); serviços ativos que a IA **não** pode marcar (só id e nome, para ela reconhecer e seguir o pré-agendamento);
  compromissos futuros não cancelados **desta conversa** (id, serviço, texto da opção, situação). Nada de outros contatos, nada de `observacao`.
  Sem serviço marcável, o bloco diz isso e a regra manda pré-agendar.
- **DG4.11 [recomendação] — `agenda_json` do pedido.** Gravado ao fim do laço (e atualizado logo depois de cada escrita, numa transação própria,
  para a recuperação): `{"voltas": n, "regras_da_agenda_versao": v, "custo_usd": soma das chamadas, "efeitos": [{"acao": "marcar|remarcar|cancelar|confirmar",
  "compromisso_id": id, "evento_id": id, "simulado": bool}]}`. Sem a agenda, a coluna fica nula (nenhuma escrita a mais no caminho de hoje). É o que a
  AG8 lê para "voltas por pedido" e "custo por marcação".
- **DG4.12 [recomendação] — Queda entre gravar e responder (CAG4.10).** Na `RecuperacaoNaSubida`, para o pedido em aberto ou respondido sem envio
  (os dois casos que hoje podem ser refeitos) que tem efeito de escrita não simulado — achado por `agenda_json.efeitos` **ou**, para a marcação, pelo
  compromisso com `conversa_id` e `wa_msg_id` iguais aos do pedido (cobre a queda entre o commit e a gravação do `agenda_json`) —, **não** se refaz o
  pedido à IA: sai a mensagem padrão do efeito ("Marcado: {texto}." / "Remarcado para {texto}." / "Cancelado o horário de {texto}." / em `sugere`,
  "Reservei {texto}; a equipe confirma e te aviso.") pela reserva `agenda_envio (evento_id, 'resposta_da_agenda')` e pelo `EnvioNaConversa` (lock da
  conversa, `mensagem_enviada` antes de soltar, garantia 8). O pedido marcado "enviando" (queda no meio do envio) continua nunca refeito (regra de hoje):
  a resposta da IA já começou a sair.
- **DG4.13 [recomendação, D8] — `sugere` e faltosos.** Modo efetivo = `sugere` quando a agenda está em `sugere` **ou** a conversa tem
  `sugerir_apos_faltas` ou mais compromissos `faltou` com `inicio` nos últimos 12 meses (contagem por `conversa_id`). Em `sugere`, `agenda_marcar`
  grava `pendente` com `pendente_ate = agora + pendente_validade_min` e devolve `{ok, aguardando_equipe: true, texto}`. A máquina da AG1 não tem
  marcado → pendente, então em `sugere` remarcar e cancelar compromisso já marcado pela IA devolvem `{erro: "so_a_equipe"}` e a regra manda transferir com o pedido ("quer remarcar/cancelar"), como o pré-agendamento de hoje.
- **DG4.14 [recomendação] — Aprovação e expiração.** Evento `aprovado` (painel ou grupo) de compromisso com conversa → mensagem ao contato
  "Confirmado: {servico}, {texto}. Até lá!" (tipo `aprovado`). Evento `expirado` de compromisso de origem `ia` com conversa e sem entrada da lista
  de espera (a AG6 trata a dela) → a conversa é transferida com motivo `pre_agendamento` (o `proximo_passo` volta a `pre_agendado`), o contato
  recebe a `mensagem_transferencia` do número (tipo `expirado`) e o grupo recebe "⌛ Venceu sem aprovação: ...". Mensagens ao contato respeitam a
  janela 08:00–20:00 no fuso da agenda (fora dela, saem às 08:00) e o teto por número/dia (D11); acima do teto, vão para o aviso da equipe. O
  espaçamento aleatório é da AG5 (não se aplica a resposta a quem pediu).
- **DG4.15 [recomendação] — Sombra.** Pedido em modo `sombra`: `agenda_horarios` funciona; `marcar`, `remarcar`, `cancelar`, `confirmar` devolvem
  `{ok: true, simulado: true, texto}` (o texto que a marcação teria) sem abrir transação, sem evento, sem aviso.
- **DG4.16 [recomendação] — Avisos ao grupo** (no grupo interno do número da conversa, pelo caminho do `Transferencias.avisar`: lock
  `(numero_id, grupo)`, trava de envio, `mensagem_enviada` com `conversa_id` nulo): "📅 Marcado pela IA: {servico} · {texto} · {nome}",
  "🔁 Remarcado pela IA: {servico} · de {antes} para {depois} · {nome}", "❌ Cancelado pela IA: ...", "⏳ Aguardando aprovação: ... (aprove no painel)".
  `{nome}` = `contato_nome`; nunca fala do contato, nunca `observacao`. A conversa **não** é transferida. Liga/desliga por tipo é da AG7; aqui saem sempre
  que há grupo.
- **DG4.17 [recomendação, D13] — `proximo_passo`.** Marcação pela IA: linha com `situacao = 'marcado'` (em `sugere`: `pre_agendado`), `inicio`,
  `evento_id = 'agenda:<compromisso_id>'`, `nome = contato_nome`, `procedimento = nome do serviço`, `preferencia_horario = texto da opção`, chave
  `(conversa_id, wa_msg_id)` de DG4.6. Aprovado → `marcado`; remarcado → novo `inicio` e texto; cancelado → `cancelado`; expirado → `pre_agendado` (a conversa é transferida com `pre_agendamento`, DG4.14). Linha do tempo:
  `atendimento_evento` tipo `agenda` (`origem` = a do evento da agenda, `dados_json` = `{acao, compromisso_id, inicio}`), mostrado no detalhe da conversa.
- **DG4.18 [recomendação] — Nome do contato.** `agenda_marcar` exige `nome` (1–120). A regra manda pedir o nome se a IA não souber; o nome do
  WhatsApp só serve de sugestão ("o nome no WhatsApp não confirma quem é", regra fixa). Telefone do compromisso = o do `jid` da conversa (só dígitos;
  LID sem telefone = nulo).

## Escopo
1. Migração (DG4.8, DG4.9) com testes de subida e volta.
2. `PortaoDaAgenda#valeParaNumero` (DG4.2) e o evento `CompromissoMudou` publicado pelas operações da AG1 (DG4.7).
3. Ferramentas da IA (`atendimento/agenda/FerramentasDaAgenda`), com esquema (`input_schema` com `additionalProperties: false`) e execução:
   - `agenda_horarios {servico_id, recurso_id?, a_partir_de? (data AAAA-MM-DD), periodo? (manha|tarde|noite)}` → `{ok, opcoes: [{inicio, recurso_id?, texto}]}`
     até `ofertas`, pelo `MotorDeHorarios`; `a_partir_de` é o começo da busca (padrão: agora) e a regra de "no máximo 2 por dia" do motor vale;
   - `agenda_marcar {servico_id, inicio (ISO com fuso), recurso_id?, nome}` → `{ok, compromisso_id, texto, aguardando_equipe?}` ou `{erro, alternativas?}`;
   - `agenda_remarcar {compromisso_id, novo_inicio, recurso_id?}`; `agenda_cancelar {compromisso_id}`; `agenda_confirmar {compromisso_id}` (presença);
   - erros devolvidos ao modelo: `horario_ocupado` e `fora_da_oferta` (com `alternativas`), `no_passado`, `limite_de_futuros`, `servico_nao_marcavel_pela_ia`,
     `recurso_invalido`, `nao_encontrado` (inclusive compromisso de outra conversa: **CAG4.5**), `fora_do_prazo` (início a menos de `ia_altera_ate_horas`),
     `transicao_invalida`, `so_a_equipe`, `uma_marcacao_por_vez`, `ferramenta_indisponivel`, `argumentos_invalidos`. Nunca o texto do erro interno.
   - `marcar`/`remarcar` passam pelo motor **agora**, dentro da transação (DA10: `fora_da_oferta`); não confiam na oferta anterior.
4. O laço no `IaNaNuvem` (DG4.3, DG4.4), o bloco `<agenda>` (DG4.10) e `<regras_da_agenda>` (DG4.9); sem a agenda, o código de hoje sem desvio.
5. `sugere` e faltosos (DG4.13); sombra (DG4.15); idempotência (DG4.6); escritas sob o lock (DG4.5).
6. `EfeitosDaAgenda` (DG4.7): avisos ao grupo (DG4.16), mensagem de aprovado e de expirado (DG4.14), `proximo_passo` e linha do tempo (DG4.17),
   varredor de 60 s (`LacoDosEfeitosDaAgenda`, `SmartLifecycle`, só com `tarefas-de-fundo` e a chave geral, `PercursoDosClientes.paraCada(ATIVOS)`).
7. Recuperação na subida (DG4.12).
8. Aba "Regras da agenda" em Administração › IA (front) e as rotas da DG4.9 em `docs/contrato/openapi-atendimento.json` (golden).
9. Detalhe da conversa: o evento `agenda` na linha do tempo (contrato e front: "📅 Marcado pela IA: ...").

### Regras da agenda (v1, semente)
```
- Só ofereça horários devolvidos por agenda_horarios nesta conversa. Nunca invente nem calcule dia ou hora.
- Ofereça as opções e deixe a pessoa escolher. Se ela pedir dia e hora exatos, consulte; se estiverem livres, marque direto.
- Para marcar, você precisa do nome da pessoa. Se não souber, pergunte. O nome do WhatsApp não basta.
- Só diga que marcou, remarcou ou cancelou depois de a ferramenta devolver ok, e use o texto que ela devolveu.
- Se a ferramenta devolver erro com alternativas, ofereça as alternativas. Se devolver fora_do_prazo ou so_a_equipe, transfira com pre_agendamento.
- Sem horário que sirva, ofereça a lista de espera quando ela estiver disponível; senão, transfira como pré-agendamento.
- Serviço que você não pode marcar segue o pré-agendamento.
- Nunca pergunte nem comente assunto de saúde para escolher o serviço. Na dúvida sobre qual serviço, transfira.
- Em modo sugere, diga que o horário ficou reservado e que a equipe confirma em seguida.
- Marque um compromisso por vez. Você só vê e só mexe nos horários desta pessoa.
- Termine sempre com decidir.
```
(A frase da lista de espera só aparece no bloco quando a ferramenta da AG6 estiver na lista; até lá o texto publicado diz "transfira como
pré-agendamento". A AG5 publica a v2 (confirmação) e a AG6 a v3 (lista de espera).)

## Fora do escopo
- Lista de espera (ferramenta e ofertas: AG6). Confirmação e lembrete ativos (AG5). Comandos no grupo, resumo e liga/desliga dos avisos (AG7).
  Indicadores (AG8).
- Provedor `empresa` (não ganha ferramenta) e o PESSOAL.
- Remarcar/cancelar pela IA em `sugere` (DG4.13). Mais de uma marcação por mensagem (DG4.6).
- Trocar o modelo padrão ou o `tool_choice` para modelos que recusam ferramenta forçada.

## Arquivos e interfaces
Migração: `src/main/resources/db/migration/V<N>__agenda_ia.sql`; `Dockerfile`; `deploy/vps/atualizar-java.sh`; `deploy/tests/test_flyway_no_rollback.py`.

Módulo `agenda` (raiz): `PortaoDaAgenda#valeParaNumero` e record `AgendaDoNumero`; evento `CompromissoMudou`; `ConsultasDaAgenda` (nasce na AG2; aqui só ganha os métodos novos,
leitura para o contexto: `List<ServicoParaIa> servicosDaAgenda(agendaId)`, `List<Compromisso> futurosDaConversa(conversaId)`,
`int faltasDaConversa(conversaId, Instant desde)`, `Compromisso porId`) e `ConsultasDaAgendaPadrao` em `application/`; publicação do evento nas
`OperacoesDaAgendaPadrao` (depois do commit, `TransactionSynchronization`).

`atendimento/agenda/` (novo): `FerramentasDaAgenda` (definições e execução), `LacoDeFerramentas` (as voltas, chamado pelo `IaNaNuvem`),
`BlocoDaAgenda` (`<agenda>`), `RegrasDaAgenda` (lê a camada publicada), `EfeitosDaAgenda`, `LacoDosEfeitosDaAgenda`, `RecuperacaoDaAgenda`,
`TextosDaAgenda` (mensagens padrão), `FreiosDaAgenda` (teto por número/dia e janela; a AG5 acrescenta o espaçamento).

Alterados: `atendimento/IaNaNuvem.java` (um desvio: `valeParaNumero` presente e provedor nuvem → `LacoDeFerramentas`; ausente → o código de hoje);
`atendimento/RecuperacaoNaSubida.java` (chama `RecuperacaoDaAgenda` antes de reagendar); `atendimento/infra/RepositorioDePedidos.java`
(`agenda_json`); `atendimento/camadas/MontagemDoContexto.java` (o bloco das regras da agenda, só quando pedido); `base/equipe/ia/CamadasDaIa.java`
(`regrasDaAgendaPublicadas()`), `PublicacaoDasCamadas`, `EdicaoDasCamadas`, `ConfiguracoesDaIa*` (aba nova); `docs/contrato/openapi-atendimento.json`;
front `equipe/configuracoes-da-ia/` (aba) e o detalhe da conversa (evento `agenda`); `arquitetura/AgendaForaDoCaminhoDoAtendimentoTest`.

## Critérios de aceite
- **CAG4.1** Dado o portão fechado em cada nível (chave geral; função do cliente; agenda inativa; número sem agenda; `modo_ia = desligada`; provedor
  `empresa`), quando uma mensagem é processada, então `system`, `messages`, `tools`, `tool_choice` e `thinking` do pedido são idênticos ao golden de
  hoje, `atendimento_pedido.agenda_json` fica nulo, e nos dois primeiros níveis nenhuma tabela `agenda_*` é lida (`pg_stat_user_tables`, como CAG1.10).
- **CAG4.2** Dado sábado 23:00 no fuso da agenda e um serviço marcável, quando o contato pede horário, a IA chama `agenda_horarios`, oferece no
  máximo `ofertas` opções que são exatamente as devolvidas, a pessoa escolhe, a IA chama `agenda_marcar` e a resposta enviada contém o `texto`
  devolvido (dia da semana, data, hora e profissional do servidor); o compromisso está `marcado`, com `origem = 'ia'` e a ocupação gravada.
- **CAG4.3** "Quero amanhã às 15h": com 15:00 livre, marca na mesma resposta (uma consulta e uma marcação, ou só a marcação); ocupado, a
  ferramenta devolve `horario_ocupado` com alternativas e a resposta oferece só elas.
- **CAG4.4** Dois contatos marcam o mesmo horário ao mesmo tempo: um compromisso; o outro recebe `horario_ocupado` com novas opções e a resposta
  dele não contém confirmação.
- **CAG4.5** Com o id de um compromisso de outra conversa (mesmo cliente), `agenda_remarcar`, `agenda_cancelar` e `agenda_confirmar` devolvem
  `nao_encontrado` e nada muda; o `<agenda>` nunca traz compromisso de outra conversa.
- **CAG4.6** Em `sugere`: o compromisso nasce `pendente` com `pendente_ate`, o horário sai da oferta, o grupo recebe "⏳ Aguardando aprovação", a
  resposta diz que a equipe confirma; aprovado pelo painel, o contato recebe "Confirmado: ..." uma vez; vencido, o horário volta à oferta, a conversa é
  transferida com `pre_agendamento` e o contato recebe a mensagem de transferência uma vez.
- **CAG4.7** Com `sugerir_apos_faltas = 2` e 2 compromissos `faltou` da conversa nos últimos 12 meses, a marcação pela IA nasce `pendente` com a agenda
  em `marca`; com 1 falta, ou com as 2 há mais de 12 meses, nasce `marcado`; com `sugerir_apos_faltas` nulo, nunca.
- **CAG4.8** No modo sombra, nenhuma escrita: contagem de `agenda_compromisso`, `agenda_ocupacao`, `agenda_evento`, `agenda_envio` e `proximo_passo`
  igual antes e depois, com as ferramentas devolvendo `simulado: true`.
- **CAG4.9** O mesmo pedido (mesma última mensagem) processado duas vezes, em sequência ou simultâneo: um compromisso, um evento `criado`, um aviso
  no grupo, uma linha de `proximo_passo`.
- **CAG4.10** Queda depois do commit da marcação e antes do envio (pedido em aberto; e pedido respondido sem envio): na subida, a IA não é chamada de
  novo, o contato recebe a mensagem padrão do efeito uma única vez (subir duas vezes não reenvia) e `mensagem_enviada` é gravada sob o lock.
- **CAG4.11** Quinta chamada de ferramenta da agenda, ferramenta fora da lista, texto solto ou duas chamadas na mesma resposta: o pedido termina
  `fora_do_contrato` com a transferência automática de hoje, e o que ficou gravado é só o que uma ferramenta já tinha devolvido `ok` (com o aviso dele).
- **CAG4.12** Nenhum aviso ao grupo, `agenda_json`, `dados_json` do evento ou linha de log contém texto do contato, `observacao` ou o nome do
  contato em log (log só com ids e códigos).
- **CAG4.13** As ferramentas reconferem o portão na execução: com a função desligada entre a montagem do pedido e a chamada da ferramenta, a escrita
  devolve `ferramenta_indisponivel` e nada grava.
- **CAG4.14** Fora de `ia_altera_ate_horas`, remarcar e cancelar devolvem `fora_do_prazo`; o modelo simulado transfere e nada muda.
- **CAG4.15** `proximo_passo` e linha do tempo seguem DG4.17 em marcar, remarcar, cancelar, aprovar e expirar; a retomada (VR, D2.7) não retoma conversa
  com compromisso marcado depois da última mensagem do contato.
- **CAG4.16** Regras da agenda: a v1 nasce da migração igual à semente; publicar uma versão nova vale no pedido seguinte; só o administrador publica
  (403 para os demais); o bloco entra depois das regras fixas, sem `cache_control`, e só com a agenda valendo.
- **CAG4.17** O ArchUnit aceita a dependência só pelos pontos da DG4.1; `agenda` continua sem depender de `atendimento`.

## Testes exigidos
IA simulada (`BaseDaNuvem` com a Anthropic falsa, com **roteiros de ferramentas**: sequência de respostas `tool_use` por pedido), PostgreSQL de teste,
`RelogioDeTeste`, Evolution simulada (nenhum WhatsApp real; `SemRedeTest` intocado).
- CAG4.1 → `atendimento/agenda/CaminhoSemAgendaTest`: um caso por nível, corpo do pedido = golden atual (arquivo de golden **inalterado**) e contagem de
  leituras por `pg_stat_user_tables`.
- CAG4.2, CAG4.3 → `atendimento/agenda/IaMarcandoTest` (roteiros: consultar/escolher/marcar; pedido exato livre e ocupado); confere o corpo da 2ª
  chamada (o `tool_result` com as opções) e o texto enviado à Evolution simulada.
- CAG4.4 → `atendimento/agenda/MarcacaoConcorrenteDaIaTest` (duas conversas, `CountDownLatch`).
- CAG4.5, CAG4.13, CAG4.14 → `atendimento/agenda/FerramentasDaAgendaTest` (contrato de cada ferramenta: esquema, entradas inválidas, erros, outra conversa,
  portão fechado no meio, prazo).
- CAG4.6, CAG4.7 → `atendimento/agenda/ModoSugereTest` (aprovar por `OperacoesDaAgenda.aprovar` com `Autor.painel`, expirar por `expirarVencidos`).
- CAG4.8 → `atendimento/agenda/SombraNaAgendaTest`. CAG4.9 → `atendimento/agenda/IdempotenciaDaIaNaAgendaTest`.
- CAG4.10 → `atendimento/agenda/RecuperacaoDaAgendaTest` (derruba o processamento entre o commit e o envio; sobe a recuperação duas vezes).
- CAG4.11 → `atendimento/agenda/LimitesDoLacoTest` (5 voltas, nome desconhecido, texto solto, duas chamadas, `max_tokens`, prazo total estourado).
- CAG4.12 → `atendimento/agenda/SemDadoDoContatoNosAvisosTest` (texto-sentinela na mensagem e na observação; procura nos envios, no banco e no log capturado).
- CAG4.15 → `atendimento/agenda/ProximoPassoDaAgendaTest`. CAG4.16 → `atendimento/camadas/RegrasDaAgendaTest` e contrato/golden das rotas novas;
  spec do Angular da aba. CAG4.17 → `arquitetura/`. Migração → `base/cliente/MigracaoDaV<N>Test`, `VoltaDaV<N>ParaV<N-1>Test`.

## Verificação ponta a ponta
- `python scripts/suite.py backend` e o módulo: `./mvnw.cmd -q -B test -Dtest=br.com.confirmia.assistente.atendimento.agenda.**.*Test
  -Dsurefire.failIfNoSpecifiedTests=false`; `npm test` do front (aba nova); `deploy/tests`.
- Na demonstração, com a chave ligada pelo dono: pelo celular, à noite, pedir horário, escolher, receber a confirmação; remarcar; cancelar; repetir em
  `sugere` e aprovar no painel; conferir o calendário, o aviso no grupo, o próximo passo e a linha do tempo; desligar a agenda e ver o pré-agendamento
  voltar. Em produção, `AGENDA_ATIVO` segue desligada: conferir só que o atendimento responde como antes e que `agenda_json` fica nulo.

## Riscos
1. Custo e latência: 2 a 4 chamadas por marcação (risco 2 do pedido); a AG8 mede pelo `agenda_json`.
2. `tool_choice` forçado (e `thinking` disabled) recusado com 400 por Sonnet/Opus 5.5, Fable e Mythos 5.1/5.2 (DG4.3): mesmo risco do caminho de hoje; trocar exige spec própria do contrato da resposta.
3. Mudar o prefixo do cache só com a agenda ligada: o cache das ferramentas/`system` é por número; sem a agenda, nada muda.

## Perguntas para o dono
- Nenhuma que bloqueie. Lembrete do pedido: só prometer "a IA marca sozinha" na página de venda depois desta entrega em produção com um cliente real.

## Notas de alinhamento com a AG2 e a AG3
- Rotas do painel do cliente seguem o prefixo da AG2 (DAG2.1): `/api/cliente/agenda/...`; as da equipe ficam em `/api/equipe/...`. A função de painel
  `agenda` (ver/editar) nasce na AG3 (DAG2.2); configurar é `cliente_config`.
- Controladores que só tocam a agenda moram em `agenda/api/` (como na AG2); os que precisam do atendimento (envio, conversa, horário do número), em
  `atendimento/agenda/`.
