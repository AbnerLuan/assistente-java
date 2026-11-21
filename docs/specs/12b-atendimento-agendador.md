# 12b — ATENDIMENTO: o pedido ao provedor, a IA na nuvem e o agendador que responde ao cliente

## Objetivo

Portar para Java o que o ATENDIMENTO faz depois que a 12a grava o `responder_em`:

- o agendador vê as conversas vencidas e monta o pedido do contrato;
- pede a decisão ao provedor da instalação, que é a IA na nuvem pela Anthropic ou o encaixe da empresa (spec 13);
- confere a resposta pelo contrato;
- no `sombra`, só grava a sugestão;
- nos modos reais, responde ao cliente, transfere para o atendente ou não faz nada, com as conferências de corrida
  sob o lock da conversa;
- aplica as transferências automáticas;
- na subida, recupera o que uma queda interrompeu.

Nenhum teste fala com a Evolution real, a Anthropic real ou o endpoint de uma empresa. A Anthropic é a `AnthropicFalsa`
da 10, a empresa é um provedor de teste em memória e o WhatsApp é a `EvolutionFalsa`.

## Decisões

- **D1. Fronteira com a 12a.** A divisão, o motivo e a mudança do agendador da 16 para cá estão na D1 e na D2 da 12a.
  A 12b depende da 12a: estado, modos, horário, transferências, avisos e escolha do provedor.
- **D2. Recorte**, conferido função por função (~1.035 linhas de Python, sem docstring):
  - `C:\Git\Assistente\modulos\atendimento\pedido.py` (110), menos `de_teste`, `CONVERSA_DE_TESTE` e `TEXTO_DE_TESTE`
    (`:485-505`). Esses três vão para a 13, porque o único chamador é o "Testar integração";
  - `provedor.py`, o resto (~35): `concorrencia`, `transporte`, `limite_atingido` e `chamar`;
  - `nuvem.py` inteiro (170);
  - `endpoint.py`, a parte que não fala com a empresa (~95):
    - `ErroConfiguracao`;
    - as constantes de concorrência e `ler_concorrencia` (`:41-45`, `:94-105`), com `CONCORRENCIA` lida de
      `ATENDIMENTO_LLM_CONCORRENCIA`, e o modo `gateway` só como faixa;
    - `PRAZO_TOTAL_S`, `ACOES`, `MAX_MENSAGENS`, `LIMITE_TEXTO`, `LIMITE_MOTIVO`, `SEM_MOTIVO` e `_QUEBRAS`
      (`:118-130`);
    - `Resultado` (`:238-256`), `_texto_gravavel`, `_motivo` e `validar` (`:277-339`).
  - `agendador.py` inteiro (625).
- **D3. O encaixe da 13 cresce** a partir da `EmpresaDoAtendimento` da 12a:
  - `chamar(pedido, conversaId) -> Resultado`. O padrão nunca é chamado, porque `configurado()` é `false`. Se for,
    devolve `Resultado(erro="interno")` com o ERROR `Atendimento: falha inesperada no provedor empresa, pedido <id>
    (EmpresaNaoConfigurada)`, o mesmo efeito do `except` de `provedor.py:350-353`;
  - `transporte()`: padrão `sincrono`;
  - `silenciosa` e os campos do gateway em `Resultado`, que a 13 preenche;
  - `atendimento/RecuperacaoDosComandos.recuperar()` (o `tarefas.recuperar` da spec 27), com o padrão que não faz nada.

  Nos testes, um `@Primary` `EmpresaDeTeste` faz o papel da fixture `empresa` do Python:
  - guarda os pedidos recebidos;
  - devolve, por roteiro, um **corpo** (bytes) que passa pelo `ContratoDaResposta.validar`, como faria o endpoint, ou
    um erro de transporte (`timeout`, `conexao`, `http_5xx`);
  - pode ficar pendurado até ser liberado.

  O cliente HTTP da empresa só existe na 13.
- **D4. Cliente da nuvem.** É o `ClienteAnthropic` da 10 (HTTP cru, D2 da 10), numa segunda instância com a
  configuração de `nuvem.py:577`:
  - timeout de 300 s por etapa, 10 s de conexão;
  - **1** retentativa, com a mesma política da 10;
  - prazo total de 300 s pela `nucleo/PrazoTotal` (`asyncio.timeout(endpoint.PRAZO_TOTAL_S)`, `:743`);
  - a chave é a `ANTHROPIC_API_KEY` do processo do ATENDIMENTO, só no `x-api-key`.

  O corpo sai byte a byte no que a paridade compara:
  - `model` = `ia_modelo` ou `claude-sonnet-5` (`:569`), `max_tokens` 2048;
  - `system` com três blocos: `REGRAS` literal (`:613-633`) e os blocos das instruções e da base, os dois com
    `cache_control: {"type": "ephemeral"}`;
  - `messages` com um único `user`;
  - `tools` = `[FERRAMENTA]` (`:579-610`);
  - `tool_choice` `{"type": "tool", "name": "decidir", "disable_parallel_tool_use": true}`;
  - `thinking` `{"type": "disabled"}`.

  O `html.escape(quote=False)` é reproduzido: só `&`, `<` e `>`, nessa ordem.
- **D5. Agendador em threads virtuais.**
  - O laço (a cada 2 s) roda numa thread virtual própria. Cada conversa vencida ganha uma thread virtual com o
    `processar`.
  - O estado em memória do Python fica num componente com monitor: `_em_processo`, `_tarefas`, `_enviando`,
    `_reservadas` (`_Reserva`), `_avisos_da_subida` e `_ultimo_batimento`.
  - A concorrência é `ATENDIMENTO_LLM_CONCORRENCIA` (1 a 50, padrão 10; com `ATENDIMENTO_LLM_MODO=gateway`, 1 a 500,
    padrão 100), contada como no Python: `livres = concorrencia - len(_em_processo)`. O valor inválido derruba a subida
    com `endpoint.py:102-104`.
  - O lock da conversa só é segurado para preparar (passo 1) e para conferir e enviar. Nunca é segurado durante a
    chamada ao provedor nem durante o "digitando", e nenhuma conexão do banco fica presa durante HTTP.
  - Cada trecho síncrono do Python é uma transação (D6 da 12a).
- **D6. Cancelamento.**
  - O `CancelledError` do Python vira a interrupção da thread virtual mais o `abort()` do pedido HTTP em curso: o Apache
    HttpClient bloqueante não para com `interrupt`. O `ClienteAnthropic` expõe um `Cancelavel` por chamada.
  - Os efeitos são os do Python:
    - pedido aberto cancelado vira `interrompido` e a conversa volta a ser agendada (`:86-99`, `:784-791`);
    - a automática cancelada no meio do envio mantém a marca `enviando:` (`:717-720`).
  - O desligamento é o `stop()` de um `SmartLifecycle`, que reproduz `encerrar` (`:867-886`):
    - cancela as tarefas que não estão enviando;
    - espera as que estão enviando por até 15 s (`canal.TIMEOUT_ENVIO`, configurável no teste), depois cancela;
    - grava o batimento.
- **D7. Esperas injetáveis.**
  - O "digitando" (`_dormir`) passa pela interface `atendimento/EsperaDoDigitando`. Os testes registram a duração e
    se algum lock de conversa estava ocupado naquele momento, sem dormir, como a fixture `atend`.
  - O laço e os realertas usam o `Monotonico` e o `Clock`.
  - Os testes chamam `Agendador.ciclo()` e esperam as tarefas criadas, no papel de `rodar_agendador`.
- **D8. Datas e JSON.**
  - `com_offset` (`pedido.py:389-390`) põe a hora local do `Clock` no fuso do `Clock`, que é o do processo, como o
    `astimezone()` sem argumento.
  - `mensagens_json` (`:460`) segue o `json.dumps(..., ensure_ascii=False)`, e os `dados_json` dos eventos seguem a D7
    da 12a.
  - `pedido_id` é `UUID.randomUUID().toString()`, o `str(uuid4())`.
  - `duracao_ms` é `round((monotonico - inicio) * 1000)` no `Monotonico`.
  - `round` é o do Python (meio para o par), sobre milissegundos fracionários.
- **D9. Subida.**
  - Na ordem de `rodar` (`:834-864`), depois da subida do contexto:
    1. `recuperar_interrompidos`;
    2. `RecuperacaoDosComandos.recuperar`;
    3. `avisar_recuperadas`;
    4. o laço de realertas, que a 12a subia sozinho e agora sobe aqui (D11 da 12a);
    5. o laço do agendador.
  - Cada passo com falha só vai para o log, como no Python.
  - Tudo ligado por `assistente.atendimento.tarefas-de-fundo`, só no ATENDIMENTO (`@NoPerfilAtendimento`).
- **D10. Uso e custo.**
  - Cada resposta da nuvem grava uma linha em `uso` pelo `RegistroDeUso` da 10, com tipo `atendimento_sombra` ou
    `atendimento_resposta`, `agente_id` nulo e o `jid` relido **depois** da chamada. Se a conversa foi apagada no meio,
    o `jid` fica `(apagado)` (`nuvem.py:745-751`).
  - A resposta fora do contrato também grava `uso`. Exceção e timeout não gravam.
  - `limite_atingido` só vale no `nuvem` e usa `gasto_desde(conversa, hoje do Clock)` da 06.
- **D11. Garantia 6.** O ATENDIMENTO não tem executor de ferramenta. A nuvem oferece só `decidir`, forçada, e
  `interpretar` (`:702-716`) recusa outra ferramenta, duas chamadas, `input` que não é objeto e `max_tokens`. Nada do
  que vier da IA executa código, consulta tabela ou envia algo fora do fluxo de `responder`/`transferir`.
- **D12. Segredos e logs.**
  - `ATENDIMENTO_LLM_AUTH_VALOR` continua sem ser lida pela 12b (é da 13).
  - A `ANTHROPIC_API_KEY` só aparece no cabeçalho.
  - Nenhum log leva o prompt, a resposta, o texto das mensagens ou o corpo de erro da Anthropic: só tipo e status, como
    a D14 da 10.
  - O INFO por pedido segue `nuvem.py:767-772`.
- **D13. Testes portados com troca de preparo** (D15 da 12a): a config é semeada pelo `ConfigDoAtendimento`, e a fixture
  `empresa` vira a `EmpresaDeTeste` (D3). O teste cuja asserção é o cliente HTTP da empresa fica com a 13.
- **D14. Trava absoluta**, como a D16 da 12a.
  - A `AnthropicFalsa` responde por roteiro determinístico: `tool_use` `decidir` com o `input` pedido, texto, duas
    ferramentas, `max_tokens`, status de erro, silêncio e `usage` configurável.
  - O profile `test` recusa `assistente.anthropic.url` fora do loopback.
  - A paridade recusa rodar fora das portas dela.

## Escopo

- `atendimento/MontagemDoPedido` (`pedido.py`):
  - `telefone_para_empresa` e `com_offset`;
  - `ultima_do_cliente` e `tipo_e_texto`, com a `ExibicaoDeMensagem` da 06;
  - `montar`, com a janela de 30 mensagens e 24 h, `novas_a_partir_de`, atendente, cliente e contexto, sempre lendo
    pelo `conversa_id`.
- `atendimento/ContratoDaResposta`: `Resultado`, `validar`, `_motivo`, `_texto_gravavel` e as constantes.
- `atendimento/ProvedorDoAtendimento`: `concorrencia`, `transporte`, `limiteAtingido` e `chamar`, que nunca lança.
- `atendimento/IaNaNuvem`: `montarSystem`, `montarMensagens`, `parametros`, `interpretar`, `erroHttp` e `chamar`.
- `atendimento/Agendador`:
  - `bater` e `baterSePreciso`;
  - a recuperação: `_recuperar_nao_enviados`, `_recuperar_transferencias`, `_descartar_agendados_antigos`,
    `recuperar_interrompidos` e `avisar_recuperadas`;
  - o passo 1: `_preparar`, `_preparar_sombra`, `_preparar_real` e `Automatica`;
  - `_gravar`;
  - o envio: `_motivo_do_estado`, `_motivo_do_descarte`, `_enviar_uma`, `_ja_descartada`, `_entregar`,
    `_transferir_silenciosa`, `_enviar_respostas`, `_mensagem_e_transferencia` e `_enviar_transferencia`;
  - as automáticas: `_transferir_automatica`, `_aplicar_automatica` e `_depois_da_falha`;
  - `processar`, `ciclo`, `rodar` e `encerrar`.
- Os encaixes da D3, a `EsperaDoDigitando` e a segunda instância do `ClienteAnthropic`.
- Testes portados, a parte `b` da paridade e a seção da fatia 12b no `docs/poc-medicao.md`.

## Fora do escopo

- **13:**
  - o cliente HTTP do endpoint da empresa (`_post`, `_chamar`, `chamar`, `ler_url`, `_segredos`, `sem_segredo`,
    `url_publica`, `explicar`, `_autenticacao`);
  - `gateway.py`, `retorno.py` e `tarefas.py`;
  - `pedido.de_teste` e a integração técnica;
  - a validação de `ATENDIMENTO_LLM_MODO`;
  - a transferência silenciosa de verdade (só o desvio por `resultado.silenciosa` entra, testado com a
    `EmpresaDeTeste`).
- **14:** as rotas, inclusive as sugestões, os pedidos, a avaliação e os campos `ia_*` da config. **15:** os
  indicadores, que leem `atendimento_pedido`.
- **16:** envio em massa e envio pelo painel. **17:** assistente técnica.
- Streaming, prompt caching além dos dois `cache_control` e o SDK Java da Anthropic.
- Mudança de schema e rota HTTP nova.

## Arquivos e interfaces

- **`atendimento/`:**
  - `MontagemDoPedido`, `ContratoDaResposta` (com `Resultado`), `ProvedorDoAtendimento`, `IaNaNuvem`;
  - `Agendador`, com `ReservasDaHora`, `Automatica` e `EstadoDoAgendador` (o estado em memória);
  - `EsperaDoDigitando`, `RecuperacaoDosComandos` e `RecuperacaoPadrao`.
  - `EmpresaDoAtendimento` (12a) ganha `chamar` e `transporte`.
- **`agentes/ClienteAnthropic`** (10) aceita a configuração por instância (timeout por etapa, de conexão e
  retentativas) e devolve um `Cancelavel`. A política do PESSOAL não muda.
- **Configuração:** `assistente.atendimento.concorrencia` (`${ATENDIMENTO_LLM_CONCORRENCIA:}`) e
  `assistente.atendimento.modo-llm` (`${ATENDIMENTO_LLM_MODO:}`). Esta última é lida aqui só para a faixa da
  concorrência; quem a valida é a 13.
- **Tabelas** (sem DDL): `atendimento_pedido`, `atendimento_conversa`, `atendimento_evento`, `mensagem` (com
  `pedido_id`), `mensagem_enviada`, `meta` (`atendimento_vivo_em`) e `uso`.
- **Testes:** `EmpresaDeTeste` (D3), `EsperaDeTeste`, roteiros da `AnthropicFalsa` para `decidir` e a `BaseDoAtendimento`
  da 12a.

## Critérios de aceite

Textos em `C:\Git\Assistente\modulos\atendimento\`. A numeração continua a da 12a.

- **CA12.22 Montagem do pedido** (`pedido.py:376-482`).
  - Para uma conversa com 40 mensagens, a janela tem as 30 últimas até a mensagem pedida, inclusive se o atendente já
    respondeu depois dela.
  - `novas_a_partir_de` é a primeira do cliente depois da última que não é dele.
  - As anteriores com mais de 24 h saem; as novas ficam sempre.
  - Os autores são `cliente`, `atendente` e `ia`. O `tipo` vem do marcador, e o áudio `(não transcrito)` vai com o
    texto vazio.
  - `enviada_em` e `enviado_em` saem com offset.
  - O atendente leva `n-<id>`, o apelido e o telefone; o cliente leva o telefone e o `nome_whatsapp` (último
    `autor_nome` não vazio, senão o apelido).
  - O contexto leva `dentro_do_horario` (pelo `Clock`, 12a) e o fuso.
  - `telefone_para_empresa`: `554299998888` dá `5542999998888`; o fixo `554232221111`, o número com 13 dígitos, o
    estrangeiro e o DDD com `0` ficam como estão.
  - A conversa sem telefone no jid dá `ValueError` (vira `sem_telefone` no passo 1).
  - Nenhuma linha de outra conversa entra (garantia 3).
- **CA12.23 Contrato da resposta** (`endpoint.py:293-339`). Cada recusa dá o `erro` e o `detalhe` literais de
  `:302-328`:
  - JSON inválido;
  - não é objeto;
  - `pedido_id` diferente ou ausente;
  - `acao` fora de `ACOES`;
  - `mensagens` que não é lista, com 0 ou 4 itens, com item vazio, item não texto, item de 10.001 caracteres ou
    surrogate solto.

  Também:
  - `responder` válido apara as mensagens;
  - o `motivo` troca as quebras de `_QUEBRAS` por espaço, apara, corta em 200 e vira `(sem motivo)` se ausente,
    inválido ou vazio;
  - a `mensagem_cliente` acima de 10.000 caracteres é ignorada, com o WARNING de `:335-336`.
- **CA12.24 Pedido à nuvem** (`nuvem.py:643-699`, D4). O corpo recebido pela `AnthropicFalsa` é igual ao do Python para:
  - o caso base;
  - base vazia, que usa `SEM_BASE`, e instruções vazias, que usam `SEM_INSTRUCOES`;
  - mensagem com `<`, `>` e `&`, e nome do WhatsApp com tag;
  - mídia sem legenda (`SEM_TEXTO`) e tipo desconhecido (vira `midia`).

  As mensagens novas do cliente levam `nova="sim"`, e as do atendente e da IA vão com o autor. Nenhum telefone do
  cliente nem do número aparece no prompt. O `model` é o do número, senão `claude-sonnet-5`. A troca da config vale no
  pedido seguinte.
- **CA12.25 Resposta da nuvem e erros** (`nuvem.py:702-773`).
  - O `decidir` válido dá o mesmo `Resultado` do `validar`, com `http_status=200`. O `pedido_id` vindo da IA é
    ignorado.
  - Viram `fora_do_contrato`: o texto em vez da ferramenta, duas ferramentas, outro nome, o `input` que não é objeto e
    `stop_reason=max_tokens`.
  - O timeout (inclusive o prazo total de 300 s, com o relógio de teste) vira `timeout`; a conexão recusada, `conexao`;
    401, `http_4xx`; 529, `http_5xx`; 302, `http_inesperado`; e a exceção qualquer, `interno`, com o ERROR `IA na
    nuvem: falha inesperada no pedido <id> (<Tipo>)`.
  - Há uma retentativa só, em 529 e na conexão.
  - O `uso` é gravado com as contagens (zeros quando `usage` falta) mesmo fora do contrato. A falha ao gravar o custo
    não perde a decisão.
- **CA12.26 Provedor** (`provedor.py:286-353`).
  - No `empresa`, a nuvem nunca é chamada, mesmo com a chave presente, e nenhuma linha vai para `uso`.
  - `chamar` nunca lança: a exceção do provedor vira `interno` com o ERROR de `:351-352`.
  - `limite_atingido` só no `nuvem`: o gasto de ontem não conta, o de outra conversa não conta, `NULL` é ilimitado e
    `>=` atinge.
  - `ATENDIMENTO_LLM_CONCORRENCIA` com `0` ou `51` (`501` no gateway) derruba a subida com `endpoint.py:102-104`.
- **CA12.27 Ciclo** (`agendador.py:802-831`).
  - Só pegam as conversas com `responder_em <= agora`, em ordem de `responder_em` e `conversa_id`, sem pedido em aberto
    e sem tarefa no processo.
  - Com concorrência 2 e 5 vencidas, saem 2 tarefas, e as outras saem nos ciclos seguintes, conforme as vagas.
  - Uma conversa nunca tem dois pedidos em aberto (`ux_pedido_em_aberto`), nem com 20 ciclos em paralelo.
  - O batimento grava `meta.atendimento_vivo_em` no primeiro ciclo e depois no máximo a cada 30 s.
- **CA12.28 Passo 1** (`agendador.py:309-455`).
  - Em todos os casos, `responder_em` é zerado sob o lock.
  - Sem pedido: modo `desligado` (INFO `:448`) e sem provedor (o aviso da 12a).
  - No sombra, sem pedido se:
    - a conversa está `silenciada`;
    - não há mensagem do cliente;
    - já houve pedido para a mesma mensagem (o `interrompido` não conta);
    - não há telefone;
    - o limite de custo foi atingido, com o INFO de `:352`.
  - No real, sem pedido se o estado não é `ia`, o número está inativo ou desconectado (`:397-398`), está dentro do
    horário em `so_fora_do_horario` ou a última mensagem não é do cliente.
  - No real, transfere em vez de pedir:
    - limite por hora: `limite_hora`, sem mensagem;
    - turnos da IA `>= max_turnos_ia`: `muitos_turnos`;
    - sem telefone: `sem_telefone`, uma vez só por conversa;
    - limite de custo: `limite_custo`.
  - O pedido grava `provedor`, `transporte`, `ultima_msg_cliente_id`, `novas_a_partir_de_id` e `geracao_iniciada_em`.
- **CA12.29 Sombra.** O resultado é gravado no pedido (ação, mensagens, motivo, erro, `http_status` e `duracao_ms`), e
  nada é enviado: nem `sendText` nem `sendPresence`. A mensagem do atendente em até 30 min vira `resposta_atendente`
  (12a). O pedido descartado porque a conversa foi apagada grava o WARNING de `:470-471`.
- **CA12.30 Real `responder`** (`agendador.py:523-651`).
  - O "digitando" dura `min(2 + len(primeira)/40, 8)` s, fora do lock: o lock está livre durante a espera, e a
    presença é desligada antes de tomar o lock. Não há "digitando" se a resposta já está descartada.
  - Sob o lock da conversa e a trava de envio, cada mensagem sai exatamente como veio. É gravada como `assistant`, com
    `wa_msg_id`, `pedido_id` e `ultima_ia_em`, e `mensagem_enviada` é gravada antes de soltar (garantia 9).
  - Antes do primeiro POST, `descartada_motivo='enviando'`; no fim, `enviadas=N` e o motivo `NULL`.
  - A conferência da primeira mensagem é completa:
    - `humano_assumiu` (atendente depois da mensagem pedida, conferido pelo id da mensagem, mesmo no mesmo segundo);
    - `cliente_mandou_mais`;
    - `estado_mudou`, `modo_mudou` e `numero_inativo`;
    - `limite_hora`, com as mensagens do pedido.
  - As seguintes conferem só estado, modo e número. A falha de envio para em `erro_envio`, com `enviadas` parcial, e
    nunca tenta de novo.
- **CA12.31 Transferência pedida** (`:654-684`).
  - Sai a `mensagem_cliente`, senão a `mensagem_transferencia` do número. O `motivo` nunca vai ao cliente.
  - O estado vai para `humano` com origem `ia`, mesmo se o envio falha.
  - Se o estado mudou durante o envio, nada é gravado por cima (`estado_mudou`).
  - A equipe é avisada **depois** de soltar o lock da conversa: em nenhum momento a mesma thread segura dois locks de
    conversa.
- **CA12.32 Automáticas** (`:687-753`; `transferencia.py:65-93`).
  - Duas falhas seguidas de pedidos reais depois da última volta à IA transferem como `erro_ia`, com a mensagem de
    transferência. O `interrompido` não conta, e falha mais sucesso não transfere.
  - `muitos_turnos` conta as `assistant` depois da última `atendente` e da última volta à IA.
  - Durante o POST, `motivo_transferencia='enviando:<motivo>'`. Na falha, volta o motivo anterior.
  - O evento leva origem `sistema` e `{"motivo": ...}`, e o aviso usa o texto de `AUTOMATICAS`.
- **CA12.33 Limite por hora com envios em paralelo.** Com `max_respostas_hora=3` e 4 conversas do mesmo número
  respondendo 1 mensagem cada, ao mesmo tempo, saem 3. A quarta é transferida por `limite_hora`. A reserva é solta no
  fim, também em descarte, erro e cancelamento (`_Reserva`, `:362-384`).
- **CA12.34 Concorrência na mesma conversa.**
  - O atendente escreve durante a chamada pendurada: `humano_assumiu`, nada sai.
  - O cliente escreve durante a chamada: `cliente_mandou_mais`, e um pedido novo sai no ciclo seguinte.
  - O atendente escreve durante o "digitando": descarta.
  - O eco `fromMe` do envio chega antes do `sendText` voltar: nunca vira atendente, porque o lock está segurado
    (`test_ca06_9_envio_acontece_sob_o_lock`).
  - 10 mensagens simultâneas do mesmo cliente dão um pedido.
  - O bloqueio pelo painel durante o envio de 3 mensagens para depois da que está saindo (`estado_mudou`).
  - Com a nuvem quebrada, o webhook continua `200 {"ok": true}` (garantia 4).
- **CA12.35 Recuperação na subida** (`:134-291`). Com `meta.atendimento_vivo_em` recente:
  - o pedido real aberto há até 15 min vira `interrompido` e é reagendado; o mais antigo não é reagendado;
  - o sombra aberto é sempre reagendado;
  - `enviando` vira `interrompido_no_envio` e nunca é refeito;
  - a resposta sem envio, concluída há até 10 min, com o estado `ia` e a última mensagem do cliente, vira
    `interrompido` e é reagendada;
  - a transferência sem envio é aplicada sem mensagem, se nada mudou, e avisada uma vez;
  - a marca `enviando:` é aplicada como transferência do `sistema` sem reenviar, ou desmarcada se não dá;
  - o `responder_em` real vencido há mais de 10 min cai, e o sombra fica.

  Com o batimento antigo ou ausente (queda longa), nada real é refeito, os agendados reais caem e a retomada dos
  realertas é aplicada. Os logs são os de `:283-290`.
- **CA12.36 Desligamento** (D6). A tarefa na chamada à nuvem é cancelada: o HTTP é abortado (a falsa vê a conexão
  fechada), o pedido fica `interrompido` e o `responder_em` é reagendado. A tarefa enviando termina dentro do prazo. A
  que passa do prazo é cancelada e não é refeita. O batimento é gravado no fim.
- **CA12.37 Idempotência (garantia 7).**
  - O mesmo `key.id` entregue 5 vezes dá um pedido e um envio.
  - O pedido nunca é enviado duas vezes, nem com dois ciclos e a recuperação juntos.
  - Cada pedido tem um `pedido_id` (UUID) próprio, gravado antes da chamada e entregue ao provedor. A 13 usa esse
    valor como `Idempotency-Key`.
- **CA12.38 Só `decidir` (garantia 6).** Com a `AnthropicFalsa` mandando um `tool_use` de `web_search`, `central_*` ou
  outro nome, o pedido fica `fora_do_contrato` e nenhuma tabela além de `atendimento_pedido` e `uso` muda. O `tools`
  enviado tem exatamente um item.
- **CA12.39 Separação dos perfis (garantia 8).**
  - No PESSOAL não existem `Agendador`, `IaNaNuvem` nem a segunda instância do `ClienteAnthropic`, e a tabela `meta`
    não ganha `atendimento_vivo_em`.
  - No ATENDIMENTO, a `AnthropicFalsa` só recebe pedidos com a ferramenta `decidir`, nunca os do cérebro do PESSOAL.
  - Os tipos de `uso` gravados são só `atendimento_*`.
- **CA12.40 Segredos e logs.**
  - Com a sentinela em `ATENDIMENTO_LLM_AUTH_VALOR` e em `ANTHROPIC_API_KEY`, nenhuma das duas aparece em log, banco,
    prompt ou `atendimento_pedido`. A chave só aparece no `x-api-key` recebido pela falsa.
  - Nenhum texto de mensagem, prompt ou corpo de erro da Anthropic vai para o log.
- **CA12.41 Paridade da parte `b`** com `TOTAL DIFERENÇAS: 0` (Verificação).

## Testes exigidos

- **Unitários:**
  - `MontagemDoPedido.telefoneParaEmpresa` e `comOffset`;
  - `ContratoDaResposta.validar`, uma linha por recusa;
  - `IaNaNuvem.montarMensagens`, `parametros` e `interpretar`;
  - `ReservasDaHora` e `lerConcorrencia`.
- **Integração** (`BaseDoAtendimento`):
  - `EmpresaDeTeste` e `AnthropicFalsa` com roteiro;
  - `EvolutionFalsa` com atraso e falha por envio;
  - `EsperaDeTeste`, `RelogioDeTeste` e `MonotonicoDeTeste`;
  - concorrência com threads reais;
  - desligamento pelo `stop()` com prazo curto.
- **Portados de `C:\Git\Assistente\tests\atendimento\`**, por função `test_`, sem expandir o `parametrize`, com
  `// port:`:
  - `test_spec05_endpoint_sombra.py`: **50** de 74 (10 do cliente HTTP, 13; 6 da 14; 8 das sugestões, 15);
  - `test_qa_spec05_sombra.py`: **18** de 28 (2 na 14, 8 na 15);
  - `test_qa_spec05_endpoint.py`: **8** de 21 (só o `validar`; o resto é do cliente HTTP, 13);
  - `test_qa_spec05_volta1.py`: **4** de 15 (o cancelamento no agendador; 10 do prazo do cliente HTTP, 13);
  - `test_spec06_ia_respondendo.py`: **83** de 110 (20 na 12a);
  - `test_qa_spec06_envio.py`: **34** de 39;
  - `test_qa_spec06_volta1.py`: **25** de 26;
  - `test_qa_spec06_volta2.py`: **17** de 18;
  - `test_qa_spec06_volta3.py`: **13** de 13;
  - `test_spec07_transferencia_alertas.py`: **25** de 60;
  - `test_qa_spec07_alertas.py`: **15** de 34;
  - `test_qa_spec07_volta1.py`: **10** de 13;
  - `test_qa_revisao_final.py`: **15** de 21;
  - `test_revisao_final_05_07.py`: **13** de 26;
  - `test_spec08_retencao_titular.py`: **5** de 48 (a exclusão do titular com o pedido em curso);
  - `test_spec12_nuvem.py`: **51** de 79 (8 na 12a; 19 de rota e campos `ia_*`, na 14; 1 de sugestões, na 15);
  - `test_nono_digito_empresa.py`: **6** de 23 (`telefone_para_empresa` no pedido; o resto é do gateway, 13);
  - `test_spec41_servidor.py`: **7** de 24 (`mensagem.pedido_id`);
  - `test_spec43_passagem.py`: **1** e `test_qa_spec43_ataques.py`: **3** (a passagem pela nuvem).

  Somam **~403 portados**. A separação fina é conferida na fase vermelha, e cada teste que mudar de spec vai para as
  pendências.
- **Novos:**
  - CA12.33 com threads;
  - CA12.36 (abort do HTTP);
  - CA12.38 (ferramenta estranha);
  - CA12.39 (contexto PESSOAL);
  - a sentinela de CA12.40.
- **Dado sintético**, como na 12a. A base de conhecimento e as instruções de teste são textos inventados.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-12a.
- **`scripts/paridade/paridade_atendimento.py --parte b`:**
  - **Portas** e **recusas** iguais às da parte `a`: Evolution falsa 19201, Anthropic falsa 19202, Python 19210 e Java
    19220. Um lado por vez, cada um com uma cópia do mesmo seed.
  - **Ambiente:**
    - `ATENDIMENTO_PROVEDOR=nuvem`, `ANTHROPIC_API_KEY=sk-sintetica` e `ANTHROPIC_BASE_URL=http://127.0.0.1:19202`;
    - `ATENDIMENTO_LLM_URL` ausente: não há empresa na paridade;
    - `assistente.atendimento.tarefas-de-fundo=true` no Java;
    - `agrupamento_s=1` e `carencia_s=3`.
  - **Roteiro da Anthropic falsa** por marcador `#caso-N` no texto do cliente, igual nos dois lados:
    - `responder` com 1 e com 3 mensagens;
    - `transferir`, com e sem `mensagem_cliente`;
    - `nao_responder`;
    - fora do contrato duas vezes, que dá `erro_ia`;
    - 500 com `x-should-retry: false`;
    - `max_tokens`.
  - **Seed:**
    - um número por modo (`sombra`, `ia_primeiro`, `humano_primeiro`, `so_fora_do_horario` fora do horário);
    - um com `max_respostas_hora=1`, um com `limite_diario_usd` já gasto, uma conversa com 12 respostas da IA seguidas
      e uma conversa `@lid` sem telefone;
    - para a recuperação: um pedido real aberto há 5 min, um aberto há 20 min, um `enviando`, uma resposta sem envio
      há 3 min e uma conversa com a marca `enviando:muitos_turnos`, com `meta.atendimento_vivo_em` de 1 min atrás.
  - **Sequência:**
    - a subida, que faz a recuperação e o aviso;
    - os webhooks dos casos, um por conversa;
    - a espera até a falsa ficar 15 s sem pedido;
    - o desligamento limpo.
  - **Compara:**
    - os pedidos à Anthropic falsa (corpo JSON inteiro, com `enviado_em` e `enviada_em` normalizados);
    - a sequência de `sendPresence` e `sendText` por jid;
    - as tabelas `atendimento_pedido` (`pedido_id`, horários e `duracao_ms` normalizados), `mensagem`,
      `atendimento_conversa`, `atendimento_evento`, `mensagem_enviada` e `uso` (o `custo_usd` pelo `repr`, D9 da 10);
    - os WARNINGs dos dois lados, por texto, sem horário.
- **`docs/poc-medicao.md`, seção "Fatia 12b: ATENDIMENTO, pedido, IA na nuvem e agendador":**
  - suíte e paridade;
  - tamanho contra ~1.035 linhas de Python;
  - portados contra novos;
  - divergências aceitas (cancelamento por `abort`, threads virtuais);
  - etapas com relógio e tokens;
  - o fator por linha, comparado com a 12a, a 10 (laço do LLM) e a 11b (rotinas de fundo).
