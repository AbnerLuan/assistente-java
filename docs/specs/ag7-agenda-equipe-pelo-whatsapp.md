# AG7 — Agenda: a equipe pelo WhatsApp (comandos no grupo, resumo e avisos)

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (D10, D1 "aviso no WhatsApp do dono" e a seção "AG7 —
A equipe pelo WhatsApp"). Sétima das oito entregas; depende da AG1 (operações e motor), AG2 (aba "IA e avisos"), AG4 (`CompromissoMudou`,
`EfeitosDaAgenda`, avisos ao grupo), AG5 (`agenda_aviso_do_dia`, `FreiosDaAgenda`) e AG6 (lista de espera). Branch
`spec-ag7-agenda-equipe-pelo-whatsapp`. Migração: **a próxima livre no momento da entrega**.

## Objetivo
A recepção opera a agenda sem abrir o painel: no grupo da equipe, uma frase que começa com "agenda" marca, consulta, cancela, bloqueia, aprova e
registra falta, com a resposta do que foi feito de verdade. Todo dia cedo o grupo recebe o resumo do dia; o dono pode receber o resumo e os avisos
no privado. O resto do grupo continua ignorado, sem leitura.

## Decisões

Valem D1 a D15, os Princípios e AG1 a AG6. **[código]** = o código manda; **[recomendação]** = escolha desta spec.

- **DG7.1 [código] — Onde o grupo entra.** Hoje `atendimento/ProcessadorDoModulo#processar` descarta todo `@g.us` antes do lock ("o módulo ignora
  grupos"). A AG7 troca esse `return` por uma única conferência, **sem ler o texto além do prefixo**: o `jid` é o `grupo_interno_jid` do número, o
  portão vale para o número (`valeParaNumero` presente, AG4; `modo_ia` não importa: a agenda da equipe funciona com a IA da agenda desligada), a
  mensagem não é `fromMe` nem eco nem de outro número do bot (`OrigemDaMensagem`), é do tipo texto, e o texto aparado e normalizado (minúsculas, sem
  acento, `Normalizer` NFD) começa com a palavra `agenda` seguida de espaço, pontuação ou fim. Fora disso, `return` como hoje (CAG7.1): nenhum
  registro, nenhuma chamada, nenhum log com texto. Exceção da resposta a uma pergunta (DG7.5).
- **DG7.2 [recomendação] — Um número por grupo.** Se dois números do cliente têm o mesmo grupo interno (os dois recebem a mensagem), só o de **menor id**
  ativo com aquele grupo trata o comando; os outros descartam (sem eco duplo). O comando opera a agenda apontada por esse número (CAG7.5).
- **DG7.3 [recomendação] — Registro sem texto.** Tabela `agenda_comando (tenant_id, id, numero_id, grupo_jid, wa_msg_id, pergunta_wa_msg_id NULL,
  desfecho ∈ 'executado'|'pergunta'|'recusado'|'limite'|'erro'|'fora_do_contrato', resposta ∈ NULL|'enviando'|'enviada', voltas smallint, custo_usd,
  criado_em, concluido_em)`, `UNIQUE (tenant_id, numero_id, wa_msg_id)`, RLS e política padrão; nunca o texto nem o participante (Princípio 6). Desenho
  de `atendimento_comando` (spec 27): `INSERT ... ON CONFLICT DO NOTHING`, só quem inseriu segue (CAG7.3); resposta reservada (`'enviando'`) antes do
  envio. Reprocesso do webhook com a resposta já enviada não repete nada.
- **DG7.4 [recomendação] — O laço `AgendaPeloGrupo`.** Mesmo cliente HTTP da nuvem (`clienteDaNuvem`), modelo do número (`ia_modelo` ou o padrão),
  `tool_choice = {"type":"any","disable_parallel_tool_use":true}`, `thinking` desligado (o formato da AG4, DG4.3). `system` = texto fixo no código
  (`RegrasDoGrupo`, versionado no código; publicar como camada fica fora) com: "você opera a agenda a pedido da equipe; use só as ferramentas;
  confirme o que foi feito com o texto devolvido; pedido ambíguo (duas pessoas com o mesmo nome, sem serviço, sem horário) → pergunte, curto;
  nunca escreva assunto de saúde". Conteúdo do usuário: `<contexto>` (agora no fuso da agenda, calendário de 14 dias, serviços ativos com id e duração,
  profissionais, salas e aparelhos ativos com id) e `<comando>` (o texto, escapado) — mais `<pergunta_anterior>` na resposta a uma pergunta (DG7.5).
  Ferramentas (máximo **5 voltas**; a última é `responder`):
  `agenda_do_dia {data, recurso_id?}` (compromissos não cancelados: id, hora, nome, serviço, quem atende, situação, "confirmação pedida");
  `agenda_contatos {busca}` (até 5 conversas do número cujo nome ou telefone contém a busca: `conversa_id`, nome, telefone mascarado com os 4 finais);
  `agenda_horarios` (o da AG4, sem as regras só da IA quando `para_equipe = true`: a sugestão é a do motor, a marcação não exige estar na oferta);
  `agenda_marcar {servico_id? | titulo + duracao_min, inicio, recurso_id?, nome, telefone?, conversa_id?}` (`Autor.grupo()`, sem `encaixe`: conflito
  devolve `horario_ocupado` com o compromisso que conflita e a resposta diz "para encaixar, use o painel");
  `agenda_remarcar`, `agenda_cancelar`, `agenda_aprovar {compromisso_id}`, `agenda_bloquear {inicio, fim, recurso_id?, motivo}` (avisa quantos
  compromissos há no período), `agenda_situacao {compromisso_id, situacao: atendido|faltou}`, `agenda_lista_de_espera {conversa_id, servico_id, ...}`
  (AG6); e `responder {texto (1–600), pergunta: bool}`. Qualquer id de outra agenda/cliente → `nao_encontrado`. Regras de origem da DA10 (equipe marca
  fora do expediente e em bloqueio). Prazo total `assistente.atendimento.prazo-total` para o laço. Falha do modelo ou fora do contrato → resposta fixa
  "Não consegui fazer isso agora. Tente de novo ou use o painel." e desfecho `fora_do_contrato`/`erro`.
- **DG7.5 [recomendação] — Pergunta e resposta.** Com `responder.pergunta = true`, o `wa_msg_id` da nossa resposta fica em `pergunta_wa_msg_id`. Uma
  mensagem do grupo que **cita** (`contextInfo.stanzaId`) uma pergunta nossa registrada nos últimos 30 min é tratada como continuação mesmo sem o
  prefixo: o laço recebe o texto citado (a nossa pergunta, que vem no próprio payload; nada é guardado) como `<pergunta_anterior>` e o texto novo como
  `<comando>`. Começar com "agenda" sempre é um comando novo. Citação de qualquer outra mensagem = ignorada como o resto.
- **DG7.6 [recomendação] — Resposta no grupo.** Sai citando a mensagem do comando (`quoted` do `sendText` da Evolution; o canal ganha o parâmetro
  opcional), sob o lock `(numero_id, grupo)` e a trava de envio, com `mensagem_enviada` de `conversa_id` nulo (como o aviso de transferência). Formato
  curto, com o texto da opção do servidor: "✅ Marcado: Ana · qui 12/12 15:00 · limpeza de pele · Carla", "❌ Cancelado: ...", "🔒 Bloqueado: sex 13/12
  13:00–18:00 · Carla (2 compromissos no período: veja no painel)", "📋 Quinta 12/12: ..." (no máximo 25 linhas + "e mais N").
- **DG7.7 [recomendação] — Limites e custo.** 60 comandos por hora por grupo (contados em `agenda_comando`); o 61º recebe uma vez por hora "Muitos
  pedidos seguidos; tente daqui a pouco." e os seguintes da mesma hora são ignorados (desfecho `limite`). Cada chamada ao modelo grava `uso` com tipo
  **`agenda_comando`** (o CHECK de `uso.tipo` ganha o valor, como a AG2 fez com `agenda_sugestao`; `conversa_id` nulo; `jid` = o do grupo). Cliente suspenso (`ContextoDoCliente.suspenso()`):
  não responde nem chama o modelo. Áudio, imagem, figurinha e mensagem encaminhada: ignorados (fora do escopo).
- **DG7.8 [recomendação] — Avisos com liga/desliga.** Coluna `agenda.avisos_json` (padrão: todos ligados) com `marcado_ia`, `remarcado_ia`,
  `cancelado_ia`, `pendente`, `espera`, `resumo` e `sem_confirmacao`; os avisos da AG4/AG5/AG6 passam a respeitá-la (desligado = reserva `pulada`, nada
  enviado). Hora do resumo `agenda.resumo_hora` (`HH:MM`, padrão `07:30`). Comandos e respostas do grupo não têm liga/desliga (são pedidos da equipe).
- **DG7.9 [recomendação] — Resumo da manhã.** Na `resumo_hora` do dia (fuso da agenda), só em dia com alguma faixa no expediente da agenda: no grupo de
  cada número da agenda e nos telefones do dono (DG7.10), uma mensagem com: total do dia; por profissional, uma linha por compromisso (`HH:MM nome ·
  serviço · ✓ confirmado | ? sem confirmação | ⏳ pendente`); pendentes de aprovação (de qualquer dia); até 3 vãos livres do dia de pelo menos a
  menor duração de serviço ativo ("Livre: 14:00–16:00 com Carla"). Sem `observacao` (CAG7.7). Reserva em `agenda_aviso_do_dia` (tipo
  `resumo_da_manha`, uma vez por dia por destino). O "sem confirmação" das 08:30 (AG5) continua separado.
- **DG7.10 [Abner, D1; recomendação no desenho] — Aviso no WhatsApp do dono.** Tabela `agenda_aviso_telefone (tenant_id, id, agenda_id, telefone
  8–20 dígitos, criado_em, criado_por)`, no máximo 3 por agenda. Recebem no privado o resumo e os avisos ligados, pelo número de menor id da agenda,
  conectado, sob o lock `(numero_id, jid do telefone)`, sem criar conversa (`mensagem_enviada` com `conversa_id` nulo, como o grupo). Ao cadastrar, o
  telefone entra em `contato_ignorado` de **cada** número da agenda com `apelido = 'Avisos da agenda'` e `criado_por = 'agenda'` (o dono que responde
  não é atendido pela IA, CAG7.6); ao remover, sai só a linha com `criado_por = 'agenda'` (se a equipe tinha ignorado antes, fica). Lista de ignorados
  cheia (200) → 422 com a mensagem de `ContatosIgnorados.ListaCheia`. A tela diz: "Estes números não recebem respostas da IA." Os avisos ao dono não
  contam no teto de mensagens ativas (DG5.3), mas respeitam a janela 08:00–20:00 (o resumo é de manhã).
  `agenda_aviso_do_dia` ganha a coluna `destino` (`'grupo'` ou o id do telefone) na chave.
- **DG7.11 [código] — Grupo pelo painel do cliente.** Hoje só a equipe do Deu Retorno grava `grupo_interno_jid` (`GravacaoDaConfig`, que confere se o
  grupo está entre os da instância por `evolution.listarGrupos`). Em "IA e avisos", o responsável (função de painel `cliente_config` editar, AG2) vê os
  grupos de que cada número participa (`GET /api/cliente/agenda/numeros/{numero_id}/grupos`, mesma leitura de `ConfigDoNumeroController#grupos`, só números do
  cliente) e escolhe (`PUT /api/cliente/agenda/numeros/{numero_id}/grupo {grupo_jid | null}`, mesma validação e gravação de `GravacaoDaConfig`, auditada), com o
  passo a passo "crie um grupo com o número do negócio e quem cuida da agenda, depois escolha aqui". É o mesmo campo que a transferência usa: a tela
  avisa que os avisos de transferência também vão para esse grupo.

## Escopo
1. Migração: `agenda_comando`; `agenda_aviso_telefone`; `agenda.avisos_json`, `agenda.resumo_hora`; `agenda_aviso_do_dia.destino` (chave);
   `uso.tipo` com `agenda_comando`. Testes de subida e volta.
2. Entrada do grupo no `ProcessadorDoModulo` (DG7.1, DG7.2, DG7.5), `AgendaPeloGrupo` (DG7.4), resposta citando (DG7.6), limites e uso (DG7.7).
3. Liga/desliga dos avisos (DG7.8), resumo da manhã (DG7.9), avisos ao dono (DG7.10), no laço de avisos da AG5.
4. Grupo pelo painel do cliente (DG7.11) e os campos novos de "IA e avisos" (avisos, hora do resumo, telefones do dono).
5. Recuperação na subida: comando com `resposta = 'enviando'` não é refeito; comando sem desfecho criado há menos de 60 min recebe a resposta fixa de
   falha (como `ComandosDoColaborador`, `RECUPERAR_ATE_MIN`).
6. `docs/contrato/openapi-atendimento.json` (rotas novas) e golden; `rotas-entre-clientes.json`.

## Fora do escopo
- Número central do Deu Retorno para comandos (D10, alternativa descartada; se o dono preferir, só esta entrega muda).
- Áudio, imagem e encaminhadas nos comandos. Encaixe pelo grupo (só no painel). Comandos por mensagem privada ao número.
- Publicar as regras do grupo como camada editável.

## Arquivos e interfaces
- Migração `V<N>__agenda_grupo.sql`; `Dockerfile`, `atualizar-java.sh`, `test_flyway_no_rollback.py`.
- `agenda` (raiz): `ConsultasDaAgenda` ganha `doDia(agendaId, LocalDate, recursoId?)`, `vaosLivres(agendaId, LocalDate)`; `ConfiguracaoDaAgenda` ganha
  avisos, hora do resumo e telefones (`salvarAvisos`, `adicionarTelefone`, `removerTelefone`).
- `atendimento/agenda/`: `EntradaDoGrupo` (conferência do prefixo, usada pelo `ProcessadorDoModulo`), `AgendaPeloGrupo`, `FerramentasDoGrupo`,
  `RegrasDoGrupo`, `RepositorioDeComandos` (`agenda_comando`), `ResumoDaManha`, `AvisosAoDono`, `GrupoDaAgendaController`.
- Alterados: `atendimento/ProcessadorDoModulo.java` (DG7.1), `canal/` (`enviarTexto` com citação opcional), `custos/RegistroDeUso`
  (usa o `registrarSemConversa` criado na AG2, com `jid` = o do grupo), `atendimento/agenda/EfeitosDaAgenda` (liga/desliga e destinos), `atendimento/ContatosIgnorados` (inclusão/remoção pela
  agenda), front `cliente/agenda/configurar` (aba "IA e avisos").

## Critérios de aceite
- **CAG7.1** Mensagem do grupo sem o prefixo (ou em grupo que não é o interno, ou com a agenda desligada): nenhuma chamada ao modelo, nenhuma resposta,
  nenhuma linha em `agenda_comando`, nenhum log com o texto.
- **CAG7.2** Os seis exemplos do pedido ("agenda marca a Ana amanhã 15h limpeza de pele com a Carla", "agenda como está quinta?", "agenda cancela a Bia
  das 10h", "agenda bloqueia sexta à tarde, Carla de folga", "agenda aprova a Júlia", "agenda a Marina faltou"), com a IA simulada chamando as
  ferramentas, alteram o banco como pedido e a resposta citada traz o resultado devolvido pela ferramenta; pedido ambíguo (duas Anas) gera pergunta,
  e a resposta que cita a pergunta conclui o comando.
- **CAG7.3** O mesmo `wa_msg_id` entregue duas vezes (reprocesso do webhook, dois números no mesmo grupo) executa e responde uma vez.
- **CAG7.4** Mensagem do próprio número no grupo (inclusive a nossa resposta começando por "agenda") e de outro número do bot é ignorada: sem laço de eco.
- **CAG7.5** O grupo de um cliente só opera a agenda daquele cliente e do número que o trata; ids de outro cliente ou de outra agenda → `nao_encontrado`.
- **CAG7.6** Telefone cadastrado para avisos entra nos ignorados de cada número da agenda; uma mensagem dele ao número não recebe resposta da IA;
  removê-lo tira só a linha criada pela agenda.
- **CAG7.7** O resumo sai uma vez por dia por destino, na hora, só em dia com expediente, com confirmados/sem confirmação/pendentes certos, e sem
  `observacao` nem texto de contato.
- **CAG7.8** Limite: o 61º comando da hora recebe o aviso uma vez; os seguintes são ignorados; cliente suspenso não recebe resposta nem chama o modelo.
- **CAG7.9** Cada chamada ao modelo do grupo grava `uso` tipo `agenda_comando`; a linha de `agenda_comando` tem desfecho, voltas e custo, nunca texto.
- **CAG7.10** Avisos desligados em `avisos_json` não saem (grupo e dono); ligados, saem uma vez.
- **CAG7.11** O responsável escolhe o grupo pelo painel entre os grupos do número; grupo fora da lista → 422; Recepção não vê a opção (403 na rota).
- **CAG7.12** Queda com a resposta `enviando`: não reenvia; sem desfecho e recente: recebe a resposta fixa de falha uma vez.

## Testes exigidos
Webhook com payload de grupo (Evolution simulada), IA simulada com roteiros, PostgreSQL de teste, `RelogioDeTeste`. Nenhum WhatsApp real.
- CAG7.1, CAG7.4 → `atendimento/agenda/EntradaDoGrupoTest` (prefixo com e sem acento/maiúscula, "agendamento" não conta, eco, outro número do bot,
  outro grupo, portão fechado; confere ausência de chamada, de linha e de texto no log capturado).
- CAG7.2 → `atendimento/agenda/ComandosNoGrupoTest` (os seis exemplos + a pergunta/resposta citada).
- CAG7.3 → `atendimento/agenda/IdempotenciaDoComandoTest` (reprocesso e dois números). CAG7.5 → `isolamento/AgendaPeloGrupoEntreClientesTest`.
- CAG7.6 → `atendimento/agenda/AvisosAoDonoTest`. CAG7.7, CAG7.10 → `atendimento/agenda/ResumoDaManhaTest`.
- CAG7.8, CAG7.9 → `atendimento/agenda/LimitesDoGrupoTest`. CAG7.11 → `atendimento/agenda/GrupoPeloPainelTest` e contrato/golden.
- CAG7.12 → `atendimento/agenda/RecuperacaoDosComandosDaAgendaTest`. Migração → `MigracaoDaV<N>Test`, `VoltaDaV<N>ParaV<N-1>Test`.
- Spec do Angular da aba "IA e avisos" (grupo, avisos, telefones, 360 px).

## Verificação ponta a ponta
- `python scripts/suite.py backend`; módulo `atendimento.agenda`; `npm test`.
- Demonstração: escolher o grupo pelo painel; no grupo, os seis comandos do pedido; conferir o painel; no dia seguinte, o resumo das 07:30 no grupo e
  no telefone do dono; mandar uma mensagem do telefone do dono ao número e ver que a IA não responde.

## Riscos
1. Comando mal entendido pela IA: toda resposta mostra o que foi feito com o texto do servidor, e desfazer é outro comando ou o painel.
2. Texto da equipe vai ao modelo (necessário); não é guardado nem logado.
3. Grupo grande com muita conversa: só o prefixo é olhado; o limite de 60/h segura abuso.

## Perguntas para o dono
- D10: comandos pelo grupo da equipe de cada número (recomendado) ou por um número central do Deu Retorno? A spec segue com o grupo; o central mudaria só esta entrega.
- Política de privacidade: o texto dos comandos da equipe vai ao modelo (Anthropic) para ser interpretado, e o resumo/avisos vão ao WhatsApp pessoal do dono. Incluir no texto jurídico.
