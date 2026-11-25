# F3 — Tarefas de fundo e limites por cliente; webhook "pelo menos uma vez"

## Objetivo
Fazer as tarefas de fundo atenderem **todos** os clientes, cada unidade de trabalho no contexto (`tenant_id`) do seu cliente,
sem que a falha de um pare os outros; pôr limites por cliente (mensagens por hora, custo de IA por mês com aviso a 80%,
envio em massa por dia); e passar o webhook a "pelo menos uma vez" (decisão 5 do `docs/fundacao/README.md`). Pronto
quando houver um teste por tarefa com dois clientes, um teste por tarefa provando que a falha de um cliente não para o
outro, e o contrato da API seguir idêntico.

Base: a `main` em 94118c1 (F2a + F2b em produção; schema `V1`–`V6`; `ContextoDoCliente`, `ClienteNaConexao`,
`ResolvedorDoCliente` e o papel `assistente_resolvedor`). Hoje toda tarefa de fundo roda em
`ContextoDoCliente.executar(clienteDaInstalacao, ...)` com a marca `// F3: percorrer os clientes` (F2, D14), e o
`TarefasEntreClientesTest` da F2b prova que o trabalho do cliente B **não** é tratado (CAF2.17). Esta spec inverte isso.

## Mapa das tarefas de fundo (levantado no código da 94118c1)

Todo laço, `Thread`, `SmartLifecycle` e executor de `src/main`, com o que a F3 faz com cada um.

| # | Tarefa | Onde (arquivo:linha) | Hoje | F3 |
|---|---|---|---|---|
| T1 | Agendador do atendimento: batimento e ciclo (respostas vencidas) a cada 2 s | `atendimento/Agendador.java:206` (laço), `:213-231` (`rodar`), `:155-182` (`ciclo`), `:101` (`noClienteDaInstalacao`) | cliente da instalação | percorre os **ativos**; batimento global (D7); vagas repartidas entre clientes (D6) |
| T2 | Realertas (a cada 60 s) | `atendimento/Agendador.java:217`, `:235-246`; `atendimento/Realertas.java` | cliente da instalação | percorre os ativos |
| T3 | Retomadas na subida: pedidos interrompidos, transferências em envio, avisos das recuperadas, `retomarDepoisDaQueda` | `atendimento/Agendador.java:194`, `:211`; `atendimento/RecuperacaoNaSubida.java` (`:217` chama `Realertas.retomarDepoisDaQueda`) | cliente da instalação | percorre os ativos; o "vivo em" lido uma vez (global, D7) |
| T4 | Recuperação dos comandos do colaborador na subida | `atendimento/Agendador.java:201`; `atendimento/ComandosDoColaborador.java` (`RecuperacaoDosComandos`) | cliente da instalação | percorre os ativos |
| T5 | Configuração dos números na subida (`ModuloAtendimento.aoSubir`) | `atendimento/TarefasDoAtendimento.java:57-63` | cliente da instalação | percorre os ativos |
| T6 | Retenção do atendimento (04:00) | `atendimento/TarefasDoAtendimento.java:65`, `:70-90` | cliente da instalação | percorre **todos** (D3) |
| T7 | Trabalhador do envio em massa (a cada 5 s): vencidos, desconectados, lotes devidos, um item por lote em paralelo | `atendimento/envios/TrabalhadorDoEnvioEmMassa.java:458-484` (`ciclo`), `:486-497` (`rodar`), `:549` | cliente da instalação | percorre os ativos; os lotes de todos os clientes saem na mesma volta (D6) |
| T8 | Lembretes (PESSOAL, a cada 30 s; uma thread por lembrete) | `agentes/DisparoDeLembretes.java:94` (`verificarUmaVez`), `:179`, `:240-260` | cliente da instalação | percorre os ativos |
| T9 | Rotina da Central (PESSOAL): lembretes e revisões | `central/RotinaDaCentral.java:125-150` | cliente da instalação | **fica no cliente da instalação** (D4) |
| T10 | Verificação dos números (laço) e sincronização do webhook na subida | `numeros/conexao/TarefasDeFundo.java:58-75`, `:87-101`; `numeros/conexao/VerificacaoDosNumeros.java:94-104` (`laco`), `:111` (`verificarNumeros`, com o ping do healthchecks) | cliente da instalação, **um contexto para o laço inteiro** | o laço sai do contexto; cada volta percorre os ativos; um ping só por volta (D8) |
| T11 | Expurgo diário: partes `ExpurgoDoWebhook` (10), Central (lembretes, revisões), `ExpurgoDosLogs` (40), `ExpurgoDaAssistente` | `nucleo/ExpurgoDiario.java:45-71`; `base/expurgo/ParteDoExpurgo` | cliente da instalação | partes de negócio percorrem **todos**; `ExpurgoDosLogs` roda uma vez, global (D3, D9) |
| T12 | Recarga dos tokens do webhook que o gravador de logs mascara | `logs/RegistroDoServidor.java:44-48`; `logs/MascaraDoRegistro` | pool fixo no cliente da instalação (pendência F2a "PENDENTE F3") | lê as instâncias de **todos** os clientes por função `SECURITY DEFINER` (D5) |
| T13 | Webhook: executor, fila por conversa e drenagem no desligamento | `webhook/ExecutorDoWebhook.java:25-57`, `webhook/FilaDaConversa.java:59`, `webhook/DrenagemDoWebhook.java` | o cliente vem da instância (F2b) e é propagado | sem mudança de cliente; ganha o reprocesso "pelo menos uma vez" (F3c) |
| T14 | Threads por unidade que já propagam o cliente de quem entrega: agendador por conversa, lembrete, comando, depois da mensagem, digitando, prazo total | `Agendador.java:163`, `DisparoDeLembretes.java:179`, `ComandosDoColaborador.java:443`, `agentes/TarefasDepoisDaMensagem.java:34`, `canal/DigitandoEmLaco.java:44`, `base/tempo/PrazoTotal.java:26` | `ContextoDoCliente.propagar` | sem mudança |
| T15 | Gravador de logs (`log_servidor`, global) e DNS da rede segura | `logs/GravadorDeLogs.java:221`, `base/rede/RedeSegura.java:26` | sem contexto (global) | sem mudança |

"Indicadores", citados no README da fundação, **não têm tarefa de fundo**: `atendimento/indicadores` e `atendimento/sugestoes`
só respondem a rotas HTTP (nenhum `Thread`, laço ou `SmartLifecycle`), já cobertas por cliente na F2b
(`RotasEntreClientes*Test`). "Retomadas" no código de hoje são as recuperações da subida (T3); a "retomada automática
configurável" do produto é dos blocos depois da F4.

## Decisões
- **D1 (decisão da sessão): fatiamento em três entregas mergeáveis**, cada uma com branch, PR e migração próprios, e esta
  spec como fonte das três:
  - **F3a** — percurso dos clientes nas tarefas de fundo (T1–T12), `V7`. Produção idêntica (um cliente só).
  - **F3b** — limites por cliente, `V8`. Produção idêntica (o cliente 1 nasce sem limite, D12).
  - **F3c** — webhook "pelo menos uma vez", `V9`. **Muda comportamento em produção** (seção "Produção" da F3c).
  A F3a vai primeiro (a F3b e a F3c usam o percurso); a F3b e a F3c não dependem uma da outra. Migrações reservadas:
  `V7` (F3a), `V8` (F3b), `V9` (F3c); `V10` em diante ficam para a F4. Justificativa: a F2 mostrou que uma entrega por
  assunto cabe numa revisão; o webhook é o único pedaço que muda o que a produção faz e merece um merge sozinho.
- **D2 (decisão da sessão): um percurso só, em `base/cliente/PercursoDosClientes`.** Toda tarefa de fundo pede a lista
  de clientes a ele e roda cada unidade de trabalho em `ContextoDoCliente.executar(cliente, ...)`, com `try/catch` por
  cliente: a exceção de um cliente vira um `ERROR` com o nome da tarefa e o id do cliente (nunca o nome nem dado dele) e o
  percurso segue para o próximo. `CancellationException` e interrupção não são engolidas (o desligamento continua parando
  o laço). A lista vem de uma função `SECURITY DEFINER` mínima, `clientes_do_percurso()`, do papel
  `assistente_resolvedor` (como as da V6): a aplicação só enxerga a própria linha de `cliente` (política por `id`), então
  não tem outro jeito de listar clientes sem atravessar o RLS. A função devolve só `(id, situacao)`, ordenada por `id`,
  e é lida **a cada volta** (cliente novo entra sem reiniciar; nada de lista em memória, decisão 2). Justificativa: um
  ponto único torna "falha de um não para os outros" uma regra testada uma vez, e o grep do fonte acusa laço que escape
  dele (CAF3.12).
- **D3 (decisão da sessão, confirmar com o dono): alcance por tarefa.** Tarefas que enviam mensagem, chamam IA ou falam
  com a Evolution (T1–T5, T7, T8, T10) percorrem só os clientes `ativo`. Tarefas de retenção e expurgo (T6, T11)
  percorrem **todos** (`ativo`, `suspenso`, `encerrado`): o prazo de guarda vale para quem saiu também. O que um cliente
  suspenso pode receber (webhook, login) continua sendo da F4 (pendência F2b). Hoje só existe o cliente 1, `ativo`.
- **D4 (decisão da sessão): a rotina da Central (T9) fica no cliente da instalação.** A Central é uma por instalação
  (`ClienteDaCentral`, token no `.env`; F2b D10 resolve `daCentral()` para o cliente da instalação) e só existe no
  PESSOAL, que tem um cliente só (D1 da F2). A marca `// F3` sai e dá lugar ao motivo no código; o teste prova que o
  trabalho de outro cliente segue intocado (o que o CAF2.17 provava).
- **D5 (decisão da sessão): máscara dos tokens de todos os clientes** (pendência F2a). A recarga dos tokens do
  `RegistroDoServidor` deixa de ler `numero` (que o RLS restringe ao cliente da instalação) e passa a chamar
  `instancias_do_webhook()`, `SECURITY DEFINER` do resolvedor, que devolve só os nomes das instâncias de todos os
  clientes (o papel já tem `SELECT (instancia)` em `numero` desde a V6). O token sai do HMAC da instância, como hoje.
  Justificativa: garantia 4; um token de webhook de outro cliente num log seria um segredo exposto.
- **D6 (decisão da sessão): justiça entre clientes nos laços que disparam threads.** No agendador (T1), a volta lê as
  conversas vencidas de cada cliente ativo (cada leitura no contexto dele, até as vagas livres) e as intercala
  (A1, B1, A2, B2, ...) até preencher as vagas; cada thread de conversa roda no cliente dela. No envio em massa (T7), a
  volta reúne os lotes devidos de todos os clientes e dispara as threads de todos **antes** de esperar qualquer uma:
  um envio lento de A (até `PRAZO_DE_UM_ENVIO`, 300 s) não atrasa B. A concorrência total (`provedor.concorrencia()`)
  não muda. Sem estado novo em memória: a intercalação é refeita a cada volta. Nos laços sequenciais (T2–T6, T8, T10,
  T11) um cliente lento atrasa os seguintes na mesma volta; os prazos de HTTP de hoje limitam isso (risco registrado).
- **D7 (decisão da sessão): o batimento do agendador continua do processo.** `meta.atendimento_vivo_em` é global
  (F2 D5): mede quanto tempo o processo ficou fora, não um cliente. É gravado uma vez por volta, em
  `ContextoDoCliente.global(...)`, e a recuperação da subida lê o "vivo em" uma vez e o usa em cada cliente. Supõe
  instância única (registrado na ADR-009, item da lista do achado 19).
- **D8 (decisão da sessão): verificação dos números (T10).** O laço de `VerificacaoDosNumeros.laco` deixa de rodar
  inteiro dentro de um contexto: a espera fica fora, e cada volta percorre os ativos chamando `verificarNumeros()` no
  cliente. O ping do healthchecks (`assistente.numeros...url-do-healthchecks`) é da operação e sai **uma vez por volta**,
  com o resultado somado de todos os clientes (sucesso só se todos os números de todos os clientes estão conectados;
  `/fail` se algum estiver fora há mais de 5 min; um cliente cuja verificação falhou conta como falha). O texto do alerta
  continua só com apelido e horário (nunca telefone), sem nome de cliente.
- **D9 (decisão da sessão): expurgo por parte.** `ParteDoExpurgo` ganha `default boolean global() { return false; }`;
  `ExpurgoDosLogs` (só `log_servidor`, global) devolve `true` e roda uma vez em `global(...)`; as outras rodam em cada
  cliente (alcance "todos", D3), cada uma no seu `try`, como hoje. A linha de log de cada parte por cliente ganha o
  sufixo ` (cliente N)` (texto de log não é borda, ADR-013); com um cliente só, sai a mesma linha de hoje mais o sufixo.
- **D10 (decisão da sessão): o que fica de `ClienteDaInstalacao` no código.** Depois da F3a só o injetam: a rotina da
  Central (D4), `Permissoes` e `FerramentasDaAssistente` (logs, F2b D11), `ResolvedorDoCliente`/`FiltroDoCliente`
  (master, gateway, Central), `ConferenciaDoClienteDaInstalacao` e `RegistroDoServidor` (o pool fixo segue no cliente
  da instalação; a leitura dos tokens deixa de depender dele, D5). Uma lista fechada no teste de arquitetura reprova
  qualquer outro uso.
- **D11 (decisão da sessão): limites guardados por cliente, lidos do banco, nunca contados em memória.** Tabela
  `limite_do_cliente` (uma linha por cliente, RLS): `mensagens_por_hora`, `custo_ia_mes_usd`, `envio_em_massa_por_dia`;
  `NULL` = sem limite. Cliente sem linha usa os padrões da configuração (`assistente.limites.padrao.*`, D13): um
  cliente novo nasce limitado mesmo que o provisionamento esqueça a linha (falha fechada). A aplicação só **lê**
  `limite_do_cliente` (sem `INSERT`/`UPDATE`/`DELETE`): o cliente não consegue subir o próprio limite; quem grava é o
  dono por SQL até a F4 criar o caminho da equipe. O consumo é contado das tabelas que já existem, sempre sob o RLS do
  cliente (o código não escreve `tenant_id`, F2 D16): custo = `sum(uso.custo_usd)` desde o primeiro dia do mês no fuso da
  instalação; mensagens = `count(*)` de `mensagem_enviada` na última hora (janela móvel); envio em massa = itens
  `enviando`/`enviado`/`incerto` reservados hoje (a regra do `EnvioEmMassa.enviadosHoje`, somando os números do cliente).
  Justificativa: decisão 2 (nenhum contador em memória impede duas instâncias); o limite é "macio": dois envios
  simultâneos podem passar juntos do teto por uma unidade cada (aceito, sem trava).
- **D12 (decisão da sessão, confirmar com o dono): o cliente 1 nasce sem limite.** A `V8` insere, nos dois bancos, a
  linha do cliente 1 com os três limites `NULL`: PESSOAL e a operação do Deu Retorno seguem como hoje (o PESSOAL tem só o
  limite diário por conversa, que continua). Clientes reais (id 2 em diante) caem nos padrões até a conta/F4 gravar os
  deles.
- **D13 (decisão da sessão, confirmar com o dono): padrões** (configuráveis, sem build):
  `assistente.limites.padrao.custo-ia-mes-usd=20`, `assistente.limites.padrao.mensagens-por-hora=200`,
  `assistente.limites.padrao.envio-em-massa-por-dia=50`, `assistente.limites.aviso-percentual=80`. Motivo: ainda não há
  cliente pagante nem preço fechado; 20 dólares por mês é um teto de segurança para o teste de um cliente no transporte
  nuvem (a conferir com o custo real por resposta do primeiro cliente); 200 mensagens por hora fica longe do volume de resposta de
  um atendimento e perto do que se considera seguro contra banimento na Evolution; o envio em massa fica pequeno porque
  a decisão de 22/11 é "sem envio em massa pela Evolution; reativação só em lotes bem pequenos" (cofre,
  `plataforma-whatsapp.md` §3).
- **D14 (decisão da sessão, confirmar com o dono): o que acontece ao estourar.**
  - **Custo de IA do mês a 100%:** no ATENDIMENTO, o pedido real vira a transferência automática de hoje com o mesmo
    motivo `limite_custo` (a conversa vai para o atendente com a mensagem de transferência; sem chamar a IA) e o pedido
    sombra é pulado, exatamente como o limite diário por conversa (`PreparacaoDoPedido.java:95`, `:142`); a assistente
    técnica responde o `429` com `TEXTO_LIMITE` que já existe (`AssistenteTecnica.java:136`). No PESSOAL **só registra**
    (não bloqueia): tem um cliente só, sem limite (D12), e bloquear exigiria texto novo ao dono. Transporte "empresa" não
    registra custo e não é afetado.
  - **Mensagens por hora a 100%:** bloqueia só o envio **proativo** — o próximo item do envio em massa (o lote é adiado
    para quando a janela de uma hora abrir, como o teto diário por número faz hoje) e o lembrete (fica pendente para a
    volta seguinte; nunca é cancelado por isso). Resposta a mensagem recebida (agendador, turno do agente, comandos,
    realertas à equipe) **sai sempre** e só registra: perder a resposta a um cliente é pior que passar do teto (o mesmo
    critério da decisão 5), e o volume de resposta é limitado pelo volume que chega.
  - **Envio em massa do dia a 100%:** o lote é adiado para a próxima abertura da janela (o caminho do
    `MAX_POR_NUMERO_POR_DIA`). Criar lote pelo painel continua aceito (contrato estável).
  - Nenhum limite muda status ou corpo de rota: o contrato da API não muda.
- **D15 (decisão da sessão, confirmar com o dono): o aviso.** Ao cruzar 80% e 100% do custo do mês, e 100% dos outros
  dois, grava uma linha em `aviso_de_limite` (`tenant_id`, tipo, período, limiar, valor, limite, `criado_em`) com chave
  `(tenant_id, tipo, periodo, limiar)` e `ON CONFLICT DO NOTHING`: só quem inseriu loga o `WARN` (uma vez por período,
  em qualquer número de instâncias). Período: `AAAA-MM` (custo), `AAAA-MM-DDTHH` (mensagens), `AAAA-MM-DD` (envio em
  massa). Não sai WhatsApp nem e-mail: a "equipe Deu Retorno" só existe na F4, que lê essa tabela na lista de clientes
  ("custo de IA do mês", cofre §4.5). Sem rota nova.
- **D16 (decisão da sessão): webhook "pelo menos uma vez" com caixa de entrada no banco.** O receptor responde `200`
  **antes** de tratar (garantia 3) e a Evolution só reentrega quando não recebe `200`; então a reentrega da Evolution
  não cobre a queda do processo nem a falha do tratamento, que é o caso da decisão 5. A F3c grava o evento de mensagem
  em `webhook_evento` **antes** do `200` (estado `recebido`, com o corpo) e marca `tratado` só depois de tratado; uma
  tarefa de reprocesso (por cliente, D2) retoma o que ficou `recebido`. Detalhes:
  - Só `messages.upsert` com `key.id` entra na caixa (é o que tem `wa_msg_id`). `connection.update`, `qrcode.updated`,
    evento sem `key.id` e evento do outro perfil seguem "no máximo uma vez", como hoje (a conexão é reconferida pela
    verificação dos números, T10).
  - Colunas novas em `webhook_evento`: `estado` (`recebido`/`tratado`/`falhou`, `DEFAULT 'tratado'`), `corpo jsonb`
    (o evento, `NULL` depois de tratado), `tentativas`, `tentativa_em`. Linhas de hoje ficam `tratado`. O `DEFAULT
    'tratado'` faz a imagem anterior (que insere só as três colunas de hoje) continuar certa se a F3c voltar.
  - Chegada: `INSERT ... ON CONFLICT DO NOTHING` com `estado='recebido'`, `tentativas=1`, `tentativa_em=agora`. Inseriu:
    trata. Já existia: `tratado`/`falhou` → ignora (o "repetido" de hoje); `recebido` com `tentativa_em` mais velha que o
    prazo (`assistente.webhook.reprocesso.prazo`, 10 min) → toma por compare-and-set (`UPDATE ... WHERE tentativa_em =
    <lido> RETURNING`) e trata; `recebido` recente → ignora (outro tratamento em curso).
  - Fim: `tratado` (com `corpo = NULL`) quando o tratamento terminou, inclusive quando decidiu ignorar (eco, outro
    número, conversa não cadastrada, repetido); falha (exceção) deixa `recebido` para o reprocesso. O processador deixa
    de "engolir" tudo calado: devolve o desfecho a quem marca. Com `tentativas` no máximo
    (`assistente.webhook.reprocesso.tentativas`, 3) vira `falhou` com `ERROR` (mensagem venenosa não roda para sempre).
  - Reprocesso: a cada `assistente.webhook.reprocesso.intervalo` (60 s) e logo na subida, por cliente ativo, toma por
    compare-and-set os `recebido` vencidos e os põe na mesma fila da conversa (`FilaDaConversa`), pelo mesmo caminho do
    receptor. Funciona com duas instâncias (só o banco decide quem toma).
  - Falha ao gravar na chegada (banco fora): `ERROR`, `200` e tratamento em memória como hoje (melhor tentar que perder).
  - Corpo maior que `assistente.webhook.corpo-maximo` (256 KiB) não é guardado: `WARN` e "no máximo uma vez".
  - O corpo tem conteúdo de conversa: nunca vai para log; some ao tratar; o expurgo de 7 dias de `webhook_evento`
    (T11) apaga o resto. Mesmo prazo de hoje.
- **D17 (decisão da sessão): idempotência do reprocesso pelo `wa_msg_id` (garantia 6).** Reprocessar um evento que caiu
  no meio não pode duplicar efeito:
  - ATENDIMENTO: a mensagem recebida é o ponto de idempotência. Índice único parcial novo `ux_mensagem_wa_msg_id` em
    `mensagem (tenant_id, conversa_id, papel, wa_msg_id) WHERE wa_msg_id IS NOT NULL AND papel IN ('user','atendente')`;
    a gravação usa `ON CONFLICT ... DO NOTHING` e, se a mensagem já existia, o resto do tratamento daquela entrada não
    roda (o agendador já vê a mensagem pelo banco: `responder_em`, pedidos). Comandos do colaborador já são idempotentes
    (`UNIQUE (numero_id, wa_msg_id)` de `atendimento_comando`); comando "consigo mesmo" só troca estado e é refeito sem
    efeito novo (teste exigido).
  - PESSOAL: a mensagem do usuário só é gravada depois da resposta e sem `wa_msg_id`. Num reprocesso
    (`tentativas > 1`), se a conversa tem `mensagem_enviada` com `enviada_em >= recebido_em` do evento, o evento vira
    `tratado` sem rodar o turno, com `WARN` (a garantia 8 grava `mensagem_enviada` antes de soltar o lock, então
    qualquer resposta que saiu está lá). Pode pular um evento cuja conversa recebeu outra resposta depois dele (aceito:
    nunca duplica resposta nem custo).
  - A `V9` confere duplicatas antes de criar o índice e **falha alto** se houver (nenhum dado é apagado pela migração);
    a homologação com cópia dos dois bancos roda a consulta antes do merge.
- **D18 (decisão da sessão): volta de cada fatia sem script.** `V7`, `V8` e `V9` só acrescentam (funções, tabelas com
  RLS, colunas com `DEFAULT`, índices): a imagem da fatia anterior roda sobre o schema novo (o Flyway dela ignora as
  migrações futuras; a `ConferenciaDoIsolamento` dela aceita tabela nova com `tenant_id` e política). O
  `atualizar-java.sh` troca o caso especial "6 conta como 5" por uma tabela de compatibilidade (`9→8→7→6→5`) e o
  `test_flyway_no_rollback.py` passa a conferi-la contra `db/migration`; o `Dockerfile` leva o label de cada fatia
  (`7`, `8`, `9`).
- **D19 (decisão da sessão): estado em memória** (decisão 2, ADR-009). A F3 não cria estado em memória novo: a lista de
  clientes, a intercalação, os limites, os avisos e a caixa do webhook moram no banco. Continuam supondo instância única
  (já na lista do achado 19): `EstadoDoAgendador` (vagas e tarefas da instância), o batimento em `meta` (D7), a fila por
  conversa e as travas. A F3c **tira** um item da lista: o dedupe e a marcação de evento tratado deixam de depender do
  processo que recebeu.
- **D20 (decisão da sessão): testes da F2b que mudam.** O CAF2.17 ("só o de A é tratado, o de B fica para a F3") é
  substituído pelos CAF3.x: `TarefasEntreClientesTest`, `TarefasDoEnvioEntreClientesTest` e
  `TarefasDeLembretesEntreClientesTest` passam a provar que o de B é tratado **no cliente B** e nada de A muda por isso.
  Só a rotina da Central mantém "B intacto" (D4). É mudança de regra prevista nesta spec, não teste enfraquecido.

## Escopo

### F3a — percurso dos clientes (`V7`)
1. `V7__percurso_dos_clientes.sql` (D2, D5), no molde da V6: confere o papel `${usuario_resolvedor}`; cria
   `clientes_do_percurso() RETURNS TABLE (id bigint, situacao text)` e `instancias_do_webhook() RETURNS SETOF text`,
   `LANGUAGE sql STABLE SECURITY DEFINER`, `SET search_path = pg_catalog, pg_temp`, tabelas qualificadas, dono
   `${usuario_resolvedor}`, `REVOKE ALL ... FROM PUBLIC`, `GRANT EXECUTE` só para `${usuario_app}`;
   `GRANT SELECT (id, situacao) ON cliente TO ${usuario_resolvedor}`.
2. `base/cliente/PercursoDosClientes` (D2, D3): `clientes(Alcance)` (lido em `global(...)`) e
   `paraCada(Alcance, String tarefa, Consumer<IdDoCliente>)`, que devolve quantos clientes foram tratados e quantos
   falharam; `enum Alcance { ATIVOS, TODOS }`.
3. Tarefas T1–T8, T10, T11 trocam `executar(instalacao.id(), ...)` pelo percurso, com o alcance da D3; T1 e T7 com a
   intercalação da D6; T1 com o batimento global (D7); T10 com o laço fora do contexto e o ping agregado (D8); T11 com
   `ParteDoExpurgo.global()` (D9). T9 fica no cliente da instalação com o motivo escrito (D4). Somem todas as marcas
   `// F3` de `src/main`.
4. T12: `MascaraDoRegistro.recarregarTokens` pela `instancias_do_webhook()` (D5); o comentário "F3" do
   `RegistroDoServidor` sai.
5. `ConferenciaDoIsolamento`, `ResolvedorDoClienteTest` e `IsolamentoQuebraQaTest`: as funções `SECURITY DEFINER`
   permitidas passam de três para cinco, cada uma do resolvedor, com `search_path` fixo e `EXECUTE` só da aplicação.
6. Deploy (D18): `Dockerfile` com `br.com.confirmia.flyway="7"`; `atualizar-java.sh` (`volta_do_schema`) com a tabela de
   compatibilidade; `deploy/tests/test_flyway_no_rollback.py` estendido.
7. Testes de dois clientes por tarefa (D20) e de falha isolada (ver "Testes exigidos").
8. Docs: ADR-014 (consequências: percurso, cinco funções do resolvedor), ADR-009 (D7, D19), `docs/fundacao/progresso.md`,
   `docs/pendencias.md` (fecha "PENDENTE F3" dos tokens).

### F3b — limites por cliente (`V8`)
1. `V8__limites_do_cliente.sql` (D11, D12, D15): `limite_do_cliente (tenant_id bigint PRIMARY KEY DEFAULT
   app_cliente_atual() REFERENCES cliente(id), mensagens_por_hora integer CHECK (>= 0), custo_ia_mes_usd numeric(12,4)
   CHECK (>= 0), envio_em_massa_por_dia integer CHECK (>= 0), atualizado_em timestamptz NOT NULL DEFAULT now())`;
   `aviso_de_limite (tenant_id ... DEFAULT app_cliente_atual() REFERENCES cliente(id), tipo text CHECK IN
   ('custo_ia_mes','mensagens_por_hora','envio_em_massa_dia'), periodo text, limiar integer CHECK IN (80, 100), valor
   numeric(12,4), limite numeric(12,4), criado_em timestamptz NOT NULL, PRIMARY KEY (tenant_id, tipo, periodo,
   limiar))`; RLS `ENABLE` + `FORCE` + `isolamento_por_cliente` nas duas; aplicação com só `SELECT` em
   `limite_do_cliente` e `SELECT, INSERT` em `aviso_de_limite`; `SET LOCAL app.tenant_id = '1'` e a linha do cliente 1
   com os limites `NULL`; índices `ix_uso_cliente_criado (tenant_id, criado_em)` e
   `ix_mensagem_enviada_cliente_enviada (tenant_id, enviada_em)`.
2. `base/limites/` (módulo novo na base, sem depender de `atendimento/` nem `agentes/`, regra 4 do ArchUnit):
   `LimitesDoCliente` (lê a linha do cliente do contexto ou os padrões), `ConsumoDoCliente` (as três contagens da D11),
   `AvisosDeLimite` (D15) e `PropriedadesDosLimites` (`assistente.limites.*`, ADR-010). Fuso e dia pelo `Clock`.
3. Pontos de uso (D14): `ProvedorDoAtendimento.limiteAtingido` (custo do mês, junto com o diário da conversa);
   `AssistenteTecnica.conferirLimites` (custo do mês → `429 TEXTO_LIMITE`); `TrabalhadorDoEnvioEmMassa.devidos`
   (mensagens por hora e envio em massa do dia → adiar); `DisparoDeLembretes` (mensagens por hora → pendente);
   `RespostaDoAgente`/`LimiteDiario` no PESSOAL (só registro do custo). Os avisos de 80% e 100% saem de onde o custo é
   conferido.
4. Testes (ver "Testes exigidos"); `CatalogoDoIsolamentoTest` passa sem mudar (as tabelas novas têm `tenant_id` e
   política); golden e contrato sem regravar.
5. Deploy: label `8`, compatibilidade `8→7`. Docs: ADR-014 (limites lidos sob RLS, escrita só pelo dono), progresso,
   pendências.

### F3c — webhook "pelo menos uma vez" (`V9`)
1. `V9__webhook_pelo_menos_uma_vez.sql` (D16, D17): colunas de `webhook_evento` (`estado text NOT NULL DEFAULT 'tratado'
   CHECK IN ('recebido','tratado','falhou')`, `corpo jsonb`, `tentativas integer NOT NULL DEFAULT 0`, `tentativa_em
   timestamptz`); índice parcial `ix_webhook_evento_recebido (tenant_id, tentativa_em) WHERE estado = 'recebido'`;
   conferência de duplicatas em `mensagem` (`RAISE EXCEPTION` com a contagem, sem conteúdo) e o índice único parcial
   `ux_mensagem_wa_msg_id`.
2. `webhook/infra/BancoDoWebhook`: `receberEvento(numeroId, waMsgId, corpo)` (chegada com os quatro desfechos da D16),
   `tomarVencido`, `marcarTratado`, `marcarFalha`, `vencidos(prazo, limite)`.
3. `ReceptorDoWebhook`: grava na caixa antes do `200` (`messages.upsert` com `key.id`); `ProcessadorDoWebhook` deixa de
   chamar `registrarEvento` e devolve o desfecho (`TRATADO`, `FALHOU`) da fase 1 e da fase 2; quem marca é quem executa a
   última fase do evento.
4. `webhook/ReprocessoDoWebhook` (`SmartLifecycle`, fase comum dos laços, `assistente.webhook.reprocesso.*`, ligado por
   `assistente.webhook.reprocesso.tarefas-de-fundo`, padrão `true`, `false` nos testes que chamam o ciclo direto): percorre
   os ativos (F3a), toma os vencidos e os enfileira pela `FilaDaConversa`.
5. Idempotência (D17): gravação da mensagem recebida no ATENDIMENTO (`ProcessadorDoModulo.gravarMensagem` e
   `EstadoDaConversa`) com `ON CONFLICT (tenant_id, conversa_id, papel, wa_msg_id) WHERE ... DO NOTHING` e o desfecho
   "já existia"; conferência de resposta já enviada no PESSOAL num reprocesso.
6. `CLAUDE.md`: garantia 6 ganha "o evento de mensagem do webhook é gravado antes do `200` e marcado tratado só depois
   de tratado (pelo menos uma vez)". ADR-009 (achado 19: sai o dedupe em memória) e a auditoria `webhook #27` dada como
   resolvida no progresso.
7. Deploy: label `9`, compatibilidade `9→8`; runbook (`deploy/vps/README.md`) com a conferência de `recebido` antes de
   uma volta.

## Fora do escopo
- Rotas, telas ou campos para ver e editar limites e avisos; qualquer mudança de contrato da API ou do painel (F4 e
  painel do cliente).
- Notificar a equipe por WhatsApp ou e-mail ao cruzar limite (F4); custo da assistente técnica em `uso` (ela não
  registra uso hoje: o custo dela não entra na soma do mês, só é bloqueada por ela; registrado nas pendências).
- O que cliente `suspenso` ou `encerrado` pode receber (webhook, login, IA): F4/cobrança. A F3 só escolhe o alcance de
  cada tarefa (D3).
- Trava distribuída, pool maior que 1, executor por cliente, prazo por unidade de trabalho nos laços sequenciais.
- Limites por número diferentes dos de hoje (`MAX_POR_NUMERO_POR_DIA`, limite diário por conversa): continuam.
- Retomada automática configurável, Central por cliente, `tenant_id` em `log_servidor`, MDC de cliente nos logs.
- Reentrega de `connection.update`/`qrcode.updated` e de evento sem `key.id`.

## Arquivos e interfaces
- Migrações (números reservados): `V7__percurso_dos_clientes.sql` (F3a), `V8__limites_do_cliente.sql` (F3b),
  `V9__webhook_pelo_menos_uma_vez.sql` (F3c). Nenhum placeholder novo.
- Funções novas (F3a): `clientes_do_percurso() RETURNS TABLE (id bigint, situacao text)`,
  `instancias_do_webhook() RETURNS SETOF text`.
- Tabelas novas (F3b): `limite_do_cliente`, `aviso_de_limite` (de negócio: `tenant_id` + RLS). Colunas novas (F3c):
  `webhook_evento.{estado, corpo, tentativas, tentativa_em}`. Índices novos: `ix_uso_cliente_criado`,
  `ix_mensagem_enviada_cliente_enviada` (F3b), `ix_webhook_evento_recebido`, `ux_mensagem_wa_msg_id` (F3c).
- Código novo:
  - `base/cliente/PercursoDosClientes` — `List<IdDoCliente> clientes(Alcance)`,
    `Resultado paraCada(Alcance, String tarefa, Consumer<IdDoCliente>)`; `record Resultado(int tratados, int falhas)`.
  - `base/limites/LimitesDoCliente` — `Limites doCliente()` (`record Limites(@Nullable Integer mensagensPorHora,
    @Nullable BigDecimal custoIaMesUsd, @Nullable Integer envioEmMassaPorDia)`), sempre o cliente do contexto.
  - `base/limites/ConsumoDoCliente` — `BigDecimal custoDoMes()`, `int mensagensNaUltimaHora()`, `int envioEmMassaHoje()`.
  - `base/limites/AvisosDeLimite` — `boolean registrar(Tipo, String periodo, int limiar, BigDecimal valor, BigDecimal
    limite)` (true = este processo inseriu e logou).
  - `base/limites/PortaoDosLimites` — `boolean custoEstourado()`, `boolean proativoBloqueado()`,
    `boolean envioEmMassaBloqueado()`, cada um registrando o aviso devido (D15).
  - `webhook/ReprocessoDoWebhook`; `webhook/Desfecho` (`TRATADO`, `FALHOU`).
- Alterados (F3a): `atendimento/{Agendador, RecuperacaoNaSubida, Realertas, TarefasDoAtendimento}`,
  `atendimento/envios/TrabalhadorDoEnvioEmMassa`, `agentes/DisparoDeLembretes`, `central/RotinaDaCentral` (só o motivo),
  `numeros/conexao/{TarefasDeFundo, VerificacaoDosNumeros}`, `nucleo/ExpurgoDiario`, `base/expurgo/ParteDoExpurgo`,
  `logs/{ExpurgoDosLogs, RegistroDoServidor, MascaraDoRegistro}`, `base/cliente/ConferenciaDoIsolamento`. Onde a
  assinatura do construtor está no store congelado do ArchUnit, a dependência nova entra por método `@Autowired` (como
  na F2), sem crescer a linha de base.
- Alterados (F3b): `atendimento/{ProvedorDoAtendimento, PreparacaoDoPedido}`, `atendimento/assistente/AssistenteTecnica`,
  `atendimento/envios/{TrabalhadorDoEnvioEmMassa, EnvioEmMassa}`, `agentes/{DisparoDeLembretes, RespostaDoAgente}`,
  `application.properties` (padrões).
- Alterados (F3c): `webhook/{ReceptorDoWebhook, ProcessadorDoWebhook, FilaDaConversa}`, `webhook/infra/BancoDoWebhook`,
  `atendimento/{ProcessadorDoModulo, EstadoDaConversa}`, `webhook/TratadorDoPessoal`, `CLAUDE.md`.
- Testes novos: `base/cliente/PercursoDosClientesTest`, `arquitetura/TarefasDeFundoNoFonteTest`,
  `nucleo/ExpurgoEntreClientesTest`, `numeros/conexao/TarefasDeFundoEntreClientesTest`,
  `logs/MascaraEntreClientesTest`, `central/RotinaDaCentralEntreClientesTest` (F3a); `base/limites/*Test`,
  `atendimento/LimitesDoAtendimentoTest`, `atendimento/envios/LimitesDoEnvioTest`, `canal/LimitesDosLembretesTest`
  (F3b); `webhook/WebhookPeloMenosUmaVez{Pessoal,Atendimento}Test`, `webhook/ReprocessoDoWebhookTest`,
  `base/banco/MigracaoDaV9Test` (F3c). Alterados: os três `*EntreClientesTest` da F2b (D20). Cada teste fica no pacote da
  base de teste que usa (regra 7 do ArchUnit, como na F2b).
- Deploy: `Dockerfile` (label), `deploy/vps/atualizar-java.sh`, `deploy/tests/test_flyway_no_rollback.py`,
  `deploy/vps/README.md` (F3c).
- Nenhum endpoint, DTO, parâmetro ou campo novo na API.

## Critérios de aceite

F3a
- **CAF3.1** Dados os clientes 1 (ativo), 2 (ativo), 3 (suspenso) e 4 (encerrado), quando a aplicação chama
  `clientes_do_percurso()`, então recebe só `(id, situacao)` dos quatro, em ordem de `id`; `PercursoDosClientes`
  devolve `[1, 2]` para `ATIVOS` e os quatro para `TODOS`; a aplicação não consegue `SET ROLE` no resolvedor nem ler
  outra coluna de `cliente` pela função; um cliente criado depois entra na volta seguinte sem reiniciar.
- **CAF3.2** Dados A e B com uma resposta vencida cada, quando o agendador dá uma volta, então as duas conversas são
  processadas, cada pedido gravado com o `tenant_id` do seu cliente (lido como superusuário), e nenhuma linha de um
  cliente muda por causa do outro; com as vagas menores que o trabalho, as vagas se dividem intercaladas entre A e B.
- **CAF3.3** Dados A e B com uma transferência que passou do prazo de realerta, quando o laço de realertas dá uma
  volta, então cada uma recebe o seu realerta pelo grupo do próprio cliente, com o evento `aviso_equipe` no cliente
  certo.
- **CAF3.4** Dados A e B com pedido em aberto, pedido respondido e não enviado, transferência em envio e comando do
  colaborador em aberto, quando a aplicação sobe, então a recuperação trata os de A e os de B (cada um no seu cliente) e
  lê o "vivo em" de `meta` uma vez; o batimento é gravado uma vez por volta, não uma por cliente.
- **CAF3.5** Dados A e B com números sem linha de configuração, quando a aplicação sobe, então os dois ganham a
  configuração; dados A, B e um cliente suspenso com mensagens além da retenção, quando a retenção roda, então as dos
  três são apagadas.
- **CAF3.6** Dados lotes em andamento de A e de B, quando o trabalhador do envio em massa dá uma volta, então sai um item
  de cada lote, as threads dos dois saem antes de qualquer espera (um envio de A preso no servidor falso da Evolution não
  impede o item de B na mesma volta) e itens vencidos e números desconectados de B também são tratados.
- **CAF3.7** Dados lembretes vencidos de A e de B (PESSOAL), quando o laço de lembretes dá uma volta, então os dois
  disparam, cada um pelo número do seu cliente, e ficam marcados.
- **CAF3.8** Dados lembretes e revisões da Central vencidos em A (cliente da instalação) e em B, quando a rotina da
  Central dá uma volta, então só o de A é tratado e nada de B é lido nem alterado (D4).
- **CAF3.9** Dados números de A e de B, quando a verificação dá uma volta, então o estado dos números dos dois é
  atualizado e o healthchecks recebe **um** ping: sucesso só com todos conectados; `/fail` se um número de B está fora
  há mais de 5 min, com o apelido e sem telefone nem nome de cliente; a sincronização da subida sincroniza os números
  dos dois.
- **CAF3.10** Dados dados antigos de A e de B em `webhook_evento`, `mensagem_enviada`, histórico da assistente
  (ATENDIMENTO) e lembretes/revisões da Central (PESSOAL), quando o expurgo diário roda, então apaga os dos dois (e de um
  cliente encerrado), e `log_servidor` é expurgado uma vez só.
- **CAF3.11** Dado um número de B com token de webhook, quando um log contém esse token, então `log_servidor` guarda o
  texto mascarado (garantia 4), como já acontece com os de A.
- **CAF3.12** Dado `src/main`, quando procurado, então não há marca `// F3`; nenhuma classe fora da lista da D10 recebe
  `ClienteDaInstalacao`; nenhum laço de fundo chama `ContextoDoCliente.executar` com um cliente fixo fora da rotina da
  Central; linha de base do ArchUnit e dos avisos não cresce.
- **CAF3.13** Para **cada** tarefa dos CAF3.2–3.10, dada uma falha forçada só no cliente A (gatilho no banco que lança
  para o `tenant_id` de A na tabela que a tarefa lê ou grava, ou dublê do colaborador), quando a tarefa dá uma volta,
  então B é tratado nessa mesma volta, o `ERROR` cita a tarefa e o id de A (sem dado de A), o laço continua vivo e, sem a
  falha, A é tratado na volta seguinte.
- **CAF3.14** Dado o banco na `V7`, quando a imagem da F2b (label 6) sobe sobre ele, então fica saudável e grava; o
  `atualizar-java.sh` decide "nada a desfazer" para a volta de 7 para 6 e a cadeia `7→6→5` leva ao `voltar-f2a.sql`
  quando a anterior é a F1c.

F3b
- **CAF3.15** Dado o schema na `V8`, quando lido o catálogo, então `limite_do_cliente` e `aviso_de_limite` têm `tenant_id`,
  RLS `ENABLE`+`FORCE` e a política padrão; a aplicação só lê `limite_do_cliente` (`INSERT`/`UPDATE`/`DELETE` recusados) e
  só lê e insere `aviso_de_limite`; o cliente 1 tem a linha com os três limites `NULL` nos dois bancos.
- **CAF3.16** Dado um cliente sem linha em `limite_do_cliente`, quando os limites são lidos, então valem os padrões da
  configuração; com a linha, valem os dela, e `NULL` é "sem limite"; o cliente A nunca lê a linha de B.
- **CAF3.17** Dado o cliente B com `custo_ia_mes_usd = 10` e US$ 8 de `uso` no mês (e US$ 50 em A), quando chega uma
  resposta vencida de B no transporte nuvem, então ela é pedida normalmente e grava um aviso de 80% (`WARN` uma vez);
  com US$ 10 ou mais, o pedido real vira transferência automática com motivo `limite_custo`, sem chamar a IA, o sombra
  é pulado e grava o aviso de 100%; o uso de A não entra na conta de B e A segue respondendo; o mês vira no dia 1 no fuso
  da instalação.
- **CAF3.18** Dado B com o custo do mês estourado, quando um usuário de B pergunta à assistente técnica, então recebe o
  `429` com `TEXTO_LIMITE` de hoje, sem chamar a IA.
- **CAF3.19** Dado B com `mensagens_por_hora = 3` e 3 `mensagem_enviada` na última hora, quando o envio em massa e o
  lembrete de B estão devidos, então nenhum sai, o lote é adiado para quando a janela abrir e o lembrete continua
  pendente (sem cancelar), com um aviso de 100% na hora; quando uma resposta do agendador de B fica pronta, então ela
  sai; A não é afetado.
- **CAF3.20** Dado B com `envio_em_massa_por_dia = 2` e dois itens já reservados hoje em números diferentes, quando o
  trabalhador escolhe os lotes, então o lote de B é adiado para a próxima abertura da janela e grava o aviso do dia.
- **CAF3.21** Dados dois processos (ou duas threads) cruzando o mesmo limiar no mesmo período, quando registram o aviso,
  então existe uma linha em `aviso_de_limite` e um `WARN` só.
- **CAF3.22** Dado o cliente 1 (limites `NULL`) com qualquer consumo, quando as tarefas e as respostas rodam, então nada
  é bloqueado e nenhum aviso é gravado: a suíte inteira passa sem mudar golden nem contrato (produção idêntica).
- **CAF3.23** Dado o PESSOAL com um cliente de limite estourado (só em teste), quando chega uma mensagem, então o turno
  responde e o aviso é registrado (D14: só registra no PESSOAL).
- **CAF3.24** Dado `src/main`, quando procurado, então nenhum contador de limite vive em memória (campo estático ou de
  componente com consumo), e `base/limites` não depende de `atendimento/`, `agentes/` nem `webhook/` (ArchUnit).

F3c
- **CAF3.25** Dado um `messages.upsert` com `key.id` autenticado, quando o receptor responde, então a linha de
  `webhook_evento` já existe com `estado = 'recebido'` e o corpo antes de a resposta sair (`200 {"ok": true}`), no
  cliente da instância.
- **CAF3.26** Dado um evento tratado até o fim, inclusive os que o tratamento decide ignorar (eco, outro número do bot,
  conversa não cadastrada), quando termina, então fica `tratado` com `corpo` nulo.
- **CAF3.27** Dado um evento cujo tratamento lança exceção, quando termina, então continua `recebido`; depois do prazo,
  o reprocesso o toma e trata; na terceira falha vira `falhou` com `ERROR` e não é mais tomado.
- **CAF3.28** Dado o processo derrubado com eventos na fila e no meio do tratamento (desligamento com a fila fechada), quando
  a aplicação sobe de novo, então o reprocesso trata os `recebido` vencidos, de A e de B, cada um no seu cliente e na
  fila da sua conversa.
- **CAF3.29** Dado o mesmo `wa_msg_id` chegando de novo, quando o original está `tratado` ou `falhou`, então é ignorado
  como hoje; quando está `recebido` recente, é ignorado; quando está `recebido` vencido, é tomado e tratado uma vez só,
  mesmo com a reentrega e o reprocesso ao mesmo tempo (compare-and-set).
- **CAF3.30** Dado o ATENDIMENTO com a mensagem do cliente já gravada (o processo caiu depois de gravá-la e antes de
  marcar), quando o evento é reprocessado, então nenhuma `mensagem` nova é gravada, o estado da conversa e os pedidos não
  mudam por causa do reprocesso e nada sai pelo WhatsApp a mais; o mesmo para comando do colaborador e comando
  consigo mesmo.
- **CAF3.31** Dado o PESSOAL com a resposta do turno já enviada (`mensagem_enviada` depois do `recebido_em`) e o evento
  ainda `recebido`, quando é reprocessado, então o turno não roda de novo (sem LLM, sem envio), o evento fica `tratado` e
  sai um `WARN`; sem resposta enviada, o turno roda.
- **CAF3.32** Dado o banco fora do ar na chegada, quando o webhook autenticado chega, então responde `200 {"ok": true}`,
  loga `ERROR` e tenta tratar em memória; dado um corpo acima do teto, não é guardado (`WARN`) e é tratado como hoje.
- **CAF3.33** Dados `connection.update`, `qrcode.updated` e mensagem sem `key.id`, quando chegam, então nada é gravado
  em `webhook_evento` e o tratamento é o de hoje.
- **CAF3.34** Dado um banco com duplicata de `(tenant_id, conversa_id, papel, wa_msg_id)` em `mensagem` (`user` ou
  `atendente`), quando a `V9` roda, então falha com a contagem e sem apagar nada; sem duplicata, cria o índice, e as
  linhas antigas de `webhook_evento` ficam `tratado`.
- **CAF3.35** Dado o banco na `V9` com eventos `tratado` e `recebido`, quando a imagem da F3b sobe sobre ele, então fica
  saudável, grava eventos novos como `tratado` (pelo `DEFAULT`) e o `atualizar-java.sh` decide "nada a desfazer" de 9
  para 8.
- **CAF3.36** Dado qualquer log do caminho novo, quando procurado, então nenhum corpo de evento, texto de mensagem ou
  token aparece (garantias 4 e 6); o contrato do webhook (status e corpo, CA03.1) não muda.

## Testes exigidos
- CAF3.1 → `PercursoDosClientesTest` (integração, Testcontainers): semente dos quatro clientes como dono; função como
  app; `SET ROLE` recusado; `has_column_privilege`; cliente inserido entre duas chamadas.
- CAF3.2–3.10 → um teste por tarefa com dois clientes, nos pacotes das bases que usam (`atendimento`,
  `atendimento.envios`, `canal`, `central`, `numeros.conexao`, `nucleo`), com `Clock` fixo, uma volta chamada direto
  (como hoje) e a conferência como superusuário de que cada linha tratada tem o `tenant_id` do seu cliente. Os da F2b
  (D20) são alterados para "B tratado no cliente B". CAF3.2 com `concorrencia = 1` e `2` para a intercalação; CAF3.6 com o
  servidor falso da Evolution segurando o `sendText` de A até o fim do teste; CAF3.9 com o healthchecks falso contando
  pings.
- CAF3.11 → `MascaraEntreClientesTest`: número de B semeado, log com o token, leitura de `log_servidor`.
- CAF3.12 → `TarefasDeFundoNoFonteTest` (busca no fonte e ArchUnit, lista da D10); `scripts/ci_avisos.py`.
- CAF3.13 → parametrizado pelas tarefas: `PostgresDeTeste.gatilho(...)` com a condição `NEW.tenant_id = <A>` (ou
  `OLD`; para tarefa que só lê, dublê do colaborador que lança no cliente A) e captura do log; também um cliente cujo percurso lança
  `RuntimeException` fora do SQL (dublê) e um que lança `CancellationException` (o laço para, CAF3.13 não vale para ele).
- CAF3.14, CAF3.35 → `deploy/tests/test_flyway_no_rollback.py` (tabela de compatibilidade contra `db/migration` e
  label) e teste de banco subindo a configuração da imagem anterior (`VoltaDaV6ParaV5Test` como modelo).
- CAF3.15 → `CatalogoDoIsolamentoTest` (sem mudança) + teste de privilégios (`has_table_privilege`) e da semente do
  cliente 1.
- CAF3.16–3.21 → `base/limites/*Test` (integração com dois clientes, `Clock` fixo na virada do mês e da hora, uso de A
  maior que o de B) e testes de uso nos módulos; CAF3.21 com duas conexões disputando o `INSERT`.
- CAF3.22 → suíte inteira (`pronto`) com diff vazio em `src/test/resources/golden/` e `docs/contrato/`.
- CAF3.23 → teste do turno do PESSOAL com Anthropic falsa.
- CAF3.24 → ArchUnit (dependências de `base/limites`) e busca no fonte.
- CAF3.25–3.33 → `WebhookPeloMenosUmaVez{Pessoal,Atendimento}Test` e `ReprocessoDoWebhookTest` (MockMvc, Evolution e
  Anthropic falsas, sem rede): conferência da linha antes da resposta (gatilho que registra o instante do `INSERT` e o
  teste compara com o fim da resposta), falha forçada por gatilho, queda simulada (`DrenagemDoWebhook.stop` com eventos na
  fila e contexto novo sobre o mesmo banco), duas threads tomando o mesmo evento, prazo curto por configuração
  (ADR-010, sem esperar 10 min).
- CAF3.34 → `MigracaoDaV9Test`: banco na `V8` com duplicata semeada e sem ela.
- CAF3.36 → captura de log nos testes acima com o texto da mensagem e o token como sentinelas.
- Casos de quebra gerais: cliente sem nenhum número; percurso vazio (nenhum cliente ativo); cliente criado no meio da
  volta; `custo_ia_mes_usd = 0` (tudo bloqueado), limite negativo recusado pelo `CHECK`; virada do mês às 23:59:59 no
  fuso; `wa_msg_id` com unicode; mesmo `wa_msg_id` em números de clientes diferentes (os dois tratados).

## Verificação ponta a ponta
- Cada fatia: `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira, matriz CA → teste no PR, revisor
  conferindo a regra da decisão 2 (D19).
- Homologação local antes de cada merge (Docker local, dados e env sintéticos, nenhum WhatsApp): imagem da `main` →
  imagem da fatia (Flyway até a nova versão) → semente de dois clientes por SQL como dono → uma volta de cada tarefa
  (logs) → imagem anterior sobre o schema novo, saudável e gravando (CAF3.14/3.35). Na F3c, também a consulta de
  duplicatas da D17 numa cópia dos dois bancos de produção (fora do repo, apagada depois).

### Produção: o que muda, o que observar, como voltar
Hoje produção tem um cliente só (o 1) nos dois bancos.

**F3a — nada muda de comportamento.** Cada laço passa a chamar `clientes_do_percurso()` a cada volta (uma consulta a
mais a cada 2 s no agendador; desprezível) e trata a mesma lista de hoje (`[1]`).
- Observar: `flyway_schema_history` na 7 nos dois bancos; as duas funções novas com dono `assistente_resolvedor`;
  lembrete do PESSOAL disparando; resposta do ATENDIMENTO (se ligado) e envio em massa (se houver lote); a linha
  `Expurgo: ... (cliente 1)` na subida; o healthchecks recebendo o ping de sempre; 0 `SemClienteNoContexto`, 0 `ERROR`
  novo com "percurso".
- Voltar: `atualizar-java.sh` com a imagem anterior (a F2b roda sobre a V7, D18; nada a desfazer).

**F3b — nada muda de comportamento** (o cliente 1 sem limite, D12). Duas consultas a mais por resposta (custo do mês)
e por item proativo (mensagens da hora).
- Observar: `select * from limite_do_cliente` (uma linha, `tenant_id = 1`, tudo `NULL`) e `aviso_de_limite` vazio nos
  dois bancos; nenhum `WARN` de limite; tempo de resposta do agendador igual.
- Voltar: imagem anterior (a F3a roda sobre a V8; as tabelas novas ficam sem uso).

**F3c — muda o webhook:**
1. Todo `messages.upsert` com `key.id` é gravado em `webhook_evento` **antes** do `200` (hoje: depois, em segundo
   plano), com o corpo até ser tratado. A resposta ao webhook ganha um `INSERT` (alguns milissegundos).
2. Evento interrompido por deploy, reinício ou queda é tratado de novo até 10 min depois da subida (hoje: perdido).
   Os deploys de cada merge passam a não perder mensagem que chegou durante a troca.
3. Falha no tratamento é repetida até 3 vezes (hoje: um `ERROR` e a mensagem perdida); uma falha persistente dá até três
   `ERROR` e um `falhou`.
4. No ATENDIMENTO, a mensagem recebida não pode mais ser gravada duas vezes com o mesmo `wa_msg_id` (índice novo).
- Observar: `select estado, count(*) from webhook_evento group by 1` (`recebido` perto de zero fora do instante da
  chegada; `falhou` zero); `corpo` nulo em todo `tratado`; webhook `200`; mensagem do PESSOAL respondida uma vez só; uma
  mensagem enviada durante o próprio deploy respondida depois da subida; nenhum `WARN` de "resposta já enviada" fora de
  reprocesso.
- Voltar: antes, contar os `recebido` (`select count(*) from webhook_evento where estado = 'recebido'`): são eventos que a
  imagem anterior **não** reprocessa (perdidos como antes da F3c). Depois, `atualizar-java.sh` com a imagem anterior (a
  F3b roda sobre a V9; grava `tratado` pelo `DEFAULT`; nada a desfazer). Registrado no runbook.
