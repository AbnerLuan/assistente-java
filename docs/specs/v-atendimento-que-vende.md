# V — Atendimento que vende (retomada configurável, modelo de estética, próximo passo e Google Agenda)

> **Rascunho (2026-11-25), escrito pela sessão para o dono revisar.** As decisões marcadas "(decisão da sessão, confirmar
> com o dono)" estão reunidas em "Perguntas ao dono", no fim. Nada aqui foi implementado.

## Objetivo
Fazer o ATENDIMENTO vender, e não só responder. Hoje a IA responde e passa para a equipe. Depois desta spec ela também:
retoma quem sumiu (1, 3 e 7 dias, com o texto e o horário que a clínica escolher, parando ao primeiro sinal de resposta
ou de "não quero"); nasce com o modelo de estética pré-preenchido; fecha a conversa com um próximo passo (nome,
procedimento e preferência de horário, passados à equipe com resumo); e, com a agenda ligada, oferece horários livres
do Google Agenda da clínica e marca a avaliação. É o bloco "Atendimento que vende" do checklist de lançamento.

Pronto quando:
1. num cliente de teste com a retomada ligada, um contato que parou de responder recebe a 1ª retomada no dia e no
   horário configurados, e não recebe mais nenhuma depois de responder ou de escrever "não quero";
2. um cliente ativado com o modelo de estética tem instruções, base, perguntas de qualificação, política de preço e
   textos das retomadas preenchidos e editáveis, e as regras de saúde do nicho valem sem que ele possa apagá-las;
3. a IA coleta nome, procedimento e preferência de horário e passa à equipe com o resumo (pré-agendamento);
4. com o Google Agenda conectado (Google falso), a IA oferece só horários livres e cria **um** evento por pedido, mesmo
   com reentrega e reprocesso;
5. o token do Google de um cliente nunca é lido nem usado no contexto de outro;
6. com as chaves desligadas (padrão), a produção segue idêntica;
7. nenhum teste fala com Google, Anthropic, Evolution ou WhatsApp de verdade.

Base: a `main` depois da F4, da C1, da A1 e da P2. Esta spec usa:
- RLS, `ContextoDoCliente` e as funções `SECURITY DEFINER` (F2, ADR-014);
- o percurso dos clientes, os limites por cliente e a regra "mensagens por hora a 100% bloqueia só o proativo" (F3,
  `C:\Temp\wtf3\docs\specs\f3-tarefas-por-cliente.md`, D11 a D14);
- o webhook "pelo menos uma vez" e o índice `ux_mensagem_wa_msg_id` (F3c D16/D17);
- a situação do cliente e as rotas da equipe (F4, `C:\Temp\wtf4\docs\specs\f4-equipe-e-acesso.md`);
- o provisionamento e o termo de risco da conexão (C1, `C:\Temp\wtconta\docs\specs\c-conta-e-cadastro.md`);
- o cliente OAuth do login com Google (C4), só como referência de desenho;
- a tela "Configurar a IA", o Início e o menu montado pelo `GET /api/cliente/painel` (P1/P2,
  `C:\Temp\wtpainel\docs\specs\p-painel-do-cliente.md`, D4, D6, D7 e D14).

A Cobrança (`a-cobranca-asaas.md`) só entra pela situação `suspenso` (F4 D14).

**Migrações reservadas:** `V25` (VR), `V26` (VE), `V27` (VP), `V28` (VG1) e `V29` (VG2). A `V21` a `V24` são do painel
do cliente.

Fontes do cofre (só leitura, `C:\Users\Abner\Documents\obsidian-deuretorno\DeuRetorno`):
- `40-Produto/deu-retorno-ferramenta.md` §4.6, "Atendimento que vende":
  - "**Retomada configurável:** ligar ou desligar; dias e quantidade de tentativas (padrão estética 1, 3 e 7; orçamento
    3, 7 e 15); texto de cada tentativa; horário permitido; para ao primeiro sinal de resposta ou de "não quero".
    Respeita os limites contra banimento."
  - "**Modelo do nicho:** instruções, base de conhecimento, perguntas de qualificação, política de preço e retomadas
    pré-preenchidas, aplicadas na ativação e editáveis pelo cliente."
  - "**Próximo passo e Google Agenda:** a IA coleta nome, procedimento e preferência de horário; com a agenda ligada,
    oferece horários livres e marca; sem ela, faz pré-agendamento e passa à equipe com resumo."
  - §4.5: "há dado de saúde nas conversas de estética".
- `Checklist de lançamento.md` (enxuto, 25/11; meta: primeira clínica no domingo 29/11), Fase 1, itens com ⛔:
  - "Retomada automática configurável (1, 3 e 7 dias; para ao primeiro sinal de resposta ou de "não quero") (sex 27)";
  - "Modelo de estética pré-preenchido: instruções, perguntas de qualificação, política de preço, textos das retomadas
    (J escreve até qui 26; A aplica na sex 27)";
  - "Próximo passo com resumo: [...] (pré-agendamento; Google Agenda fica para depois) (sáb 28)";
  - Fase 4: "A — Google Agenda".
  - A versão arquivada (`90-Arquivo/checklist-lancamento-completo-2026-11-24.md`, item 6) junta tudo no bloco.
- `00-Direcao/decisoes.md` (24/11): Google Agenda depois do lançamento; até lá, pré-agendamento com aviso à equipe.
- `00-Direcao/deu-retorno-plano.md`:
  - "Lead de anúncio respondido em 1 minuto e retomado até marcar a avaliação. Não vender agenda/confirmação.";
  - "Google Agenda primeiro, construída como peça única para receber agenda própria depois";
  - risco de "bloqueio de número" ("banimentos em conexão não oficial em alta").
- `40-Produto/plataforma-whatsapp.md`:
  - "limites contra banimento";
  - "Sem envio em massa pela Evolution. Reativação de base só em lotes bem pequenos ou na API oficial.";
  - §5.1: "pré-agendamento sem integração → Google Agenda → sistemas do nicho com API → agenda própria [...] Nada de
    automação de tela".
- `20-Vendas/playbook/prompt-ia-vendas.md` ("Clínica Demonstração"):
  - serviços: limpeza de pele, toxina botulínica, preenchimento labial, depilação a laser e bioestimulador;
  - "valores a partir de R$ ___; valor final na avaliação gratuita";
  - próximo passo: avaliação gratuita "com dois horários";
  - "Se pedirem para parar de receber mensagens, confirme e encerre".
- `20-Vendas/playbook/playbook-comercial.md`:
  - §1, Essencial: "retomadas automáticas, pré-agendamento (Google Agenda) [...] franquia de 3.000 respostas";
  - §5: "a IA não orienta sobre saúde nem registra histórico clínico"; o cliente é o controlador dos dados;
  - formulário de entrada: "serviços, preços ou política de preço, horários, perguntas frequentes".
- `10-Marketing/marca/kit/web/referencia-lp-estetica-v3.html`:
  - "1, 3 e 7 dias — nova mensagem para quem sumiu";
  - "Avaliação marcada na sua agenda (Google Agenda)";
  - "Não fazemos envio em massa, que é o que mais causa bloqueio".

**O cofre não diz nada** sobre:
- os textos das retomadas (a Ju escreve até 26/11) e as perguntas de qualificação da estética;
- o horário permitido;
- OAuth, fuso, conflitos e criação de evento.

Essas decisões são da sessão.

## Como é hoje (levantado na `ef51e57`)
Caminhos relativos a `src/main/java/br/com/confirmia/assistente/`.

**Retomada ao cliente final não existe.**
- O "realerta" (`atendimento/Realertas.java`, laço de 60 s no `Agendador`, percurso `ATIVOS`) é aviso **à equipe** no
  grupo interno: no máximo 2 depois do aviso inicial, a cada `alerta_sem_resposta_min`.
- `retomarDepoisDaQueda` e `RecuperacaoNaSubida` são recuperações da subida, não follow-up.
- `EstadoDaConversa` devolve `humano` para `ia` depois de `retorno_ia_min` sem enviar nada.
- Mensagem agendada a contato só existe no PESSOAL (`agentes/DisparoDeLembretes`, tabela `lembrete`). No ATENDIMENTO
  ela é bloqueada de propósito ("a IA nunca inicia conversa", `agentes/FerramentasDoPerfil`).

**Opt-out:** não há palavra-chave. Existe o bloqueio pelo painel (`atendimento/BloqueiosDeContato`, `bloqueio_contato
(numero_id, jid, motivo)`). Ele silencia a conversa inteira, e o envio em massa pula contatos bloqueados. O atendente
também tem os comandos `#ia` e `#silenciar`.

**Limites contra excesso de envio:**

| Onde | Limite |
|---|---|
| Por número | `max_respostas_hora`, `max_turnos_ia`, `limite_diario_usd` |
| Envio em massa | intervalo aleatório (30 a 3600 s), janela entre 06:00 e 22:00, até 500 por número por dia, pausa depois de 5 falhas |
| Por cliente (F3b) | `mensagens_por_hora`, que bloqueia só o proativo |

**Configuração por número** (`atendimento_config`, lida em `atendimento/ConfigDoAtendimento`, gravada por
`painel/GravacaoDaConfig` com a whitelist `COLUNAS`):
- `modo`, `ia_instrucoes`, `ia_base`, `ia_modelo`;
- `horario_json` e `fuso` (`HorarioComercial`);
- `mensagem_transferencia`, `alerta_sem_resposta_min`, `grupo_interno_jid`, `retorno_ia_min`;
- os máximos, `papel`, `comandos_autorizados_json`;
- `agente_id`, que é gravado e nunca lido.

Não há configuração de negócio por cliente: `cliente` tem só `id`, `parceiro_id`, `nome`, `situacao` e `criado_em`.

**Prompt e modelo:** no provedor `nuvem` (`atendimento/IaNaNuvem`), o `system` é `REGRAS` (texto de produto) mais
`<instrucoes_da_empresa>` (`ia_instrucoes`) e `<base_de_conhecimento>` (`ia_base`). O modelo é o `ia_modelo` do número
ou `MODELO_PADRAO = "claude-sonnet-5"`. A **única ferramenta é `decidir`, forçada** (`responder | transferir |
nao_responder`), usada como saída estruturada. Nenhuma ferramenta executa. No provedor `empresa`, o pedido vai ao
sistema da empresa. Os motivos automáticos de transferência estão em `Transferencias.AUTOMATICAS`.

**Modelo de nicho, agenda, Google e calendário:** nada existe. "Modelos*" no código são DTOs.

**Segredos:** vêm crus do ambiente (`base/config/Segredos`). Não há cofre nem cifra em repouso no banco (`CifraDoGateway`
cifra só o transporte do recibo do gateway). `MascaraDeSegredos` mascara os logs.

**Idempotência pelo `wa_msg_id`:** `webhook_evento` e `mensagem_enviada` (PK `numero_id, wa_msg_id`),
`atendimento_comando`, `ux_mensagem_wa_msg_id` (F3c) e a `Idempotency-Key` derivada do `wa_msg_id` na Central
(`central/TurnoDaCentral.baseDaChave`).

**Migrações na `main`:** `V1` a `V7` (a `V8` em diante são da F3b, F3c, F4, C, A e P).

## Decisões

- **D1 (confirmada pelo dono em 2026-11-26: lançar sem o Google Agenda): cinco fatias, cada uma mergeável sozinha e entrando desligada pela sua chave.** Cada fatia
  tem branch e PR próprios, e esta spec é a fonte.

  | Fatia | O que entrega | Migração | Chave (padrão `false`) | Prazo do checklist |
  |---|---|---|---|---|
  | **VR — retomada configurável** | config por número, laço que envia, parada por resposta e por "não quero", tetos contra banimento, tela | `V25` | `assistente.retomada.ativo` | sex 27 (⛔) |
  | **VE — modelo do nicho (estética)** | modelo versionado no código, aplicado ao cliente pela equipe, regras de saúde herdadas no prompt | `V26` | `assistente.modelo-de-nicho.ativo` | sex 27 (⛔) |
  | **VP — próximo passo com resumo** | a IA coleta nome, procedimento e preferência e passa à equipe com resumo (pré-agendamento) | `V27` | `assistente.proximo-passo.ativo` | sáb 28 (⛔) |
  | **VG1 — conectar o Google Agenda** | OAuth por cliente, token cifrado, renovar, revogar, escolher a agenda | `V28` | `assistente.agenda.google.ativo` | Fase 4 |
  | **VG2 — a IA marca na agenda** | horários livres, criar evento, fuso, conflitos, idempotência, Google fora do ar | `V29` | `assistente.agenda.google.marcar` | Fase 4 |

  - **Ordem:** VR → VE → VP → VG1 → VG2. As migrações entram na `main` em ordem crescente (`outOfOrder=false`): quem
    mergeia primeiro pega o menor número livre e a outra renumera, num commit só de renomear.
  - **VR, VE e VP são do lançamento; VG1 e VG2 ficam para depois do lançamento** (Fase 4), como decidido em 24/11 e
    confirmado pelo dono em 2026-11-26. No lugar do Google, a VP faz o pré-agendamento, que é exatamente o que o cofre
    manda fazer até lá.
  - **Nota:** a verificação do Google para os escopos do Calendar leva de dias a semanas. Vale começar o pedido cedo,
    antes de a VG1 estar pronta (ver "Credenciais e dependências externas").
  - **Justificativa:** cada fatia muda o comportamento de produção só quando a chave é ligada e o número é configurado.
    O que vai ao ar no lançamento não depende do Google.

- **D2 (confirmada pelo dono em 2026-11-26): elegibilidade da retomada.** Uma conversa entra na sequência de
  retomada quando todas estas condições valem:
  1. a chave está ligada e a retomada está ligada no número;
  2. o modo do número é `ia_primeiro`, `humano_primeiro` ou `so_fora_do_horario` (`desligado` e `sombra` nunca retomam);
  3. o cliente está `ativo` (o percurso é `ATIVOS`) e o número está conectado;
  4. a conversa está no estado `ia` (nunca `humano` nem `silenciada`: se a equipe assumiu, a retomada é dela);
  5. a **última mensagem da conversa foi da clínica** (IA ou atendente) e veio depois de pelo menos uma mensagem do
     contato: **só retoma quem escreveu primeiro**, e a regra "a IA nunca inicia conversa" continua valendo para
     contato frio;
  6. o contato não está bloqueado nem marcado "sem retomada" (D4);
  7. a conversa não tem próximo passo `pre_agendado` ou `marcado` (VP/VG2) depois da última mensagem do contato: o
     objetivo já foi cumprido;
  8. a última mensagem do contato tem no máximo 30 dias (`assistente.retomada.idade-maxima-dias`).

  **Sequência:** as tentativas contam a partir da última mensagem da clínica, nos dias configurados (padrão estética
  `[1, 3, 7]`). Qualquer mensagem nova do contato encerra a sequência. Se a clínica responder e o contato sumir de novo,
  nasce uma sequência nova. **Teto: 6 retomadas por contato em 30 dias corridos**, contando todas as sequências.
  Justificativa: o cofre diz "para ao primeiro sinal de resposta" e "respeita os limites contra banimento". Retomar só
  quem já falou com a clínica e no máximo 3 vezes por silêncio é o que separa retomada de envio em massa.

- **D3 (confirmada pelo dono em 2026-11-26): o que a clínica configura na retomada.** Tabela `retomada_config`, uma
  linha por número:
  - `ligada`;
  - `tentativas` (lista de 1 a 3 itens `{apos_dias, texto}`):
    - `apos_dias` de 1 a 30, estritamente crescente;
    - `texto` de 1 a 500 caracteres, **sem link**: `422 {"detail": "link_na_retomada"}` para `http`, `https`, `www.` ou
      domínio;
  - `janela_inicio` e `janela_fim` (`HH:MM`; padrão 09:00 a 19:00; aceito só entre 08:00 e 20:00, com no mínimo 2 h);
  - `dias_da_semana` (padrão seg a sáb; domingo opcional).

  **Regras de envio:**
  - a janela usa o `fuso` do número (`HorarioComercial`);
  - uma tentativa que vence fora da janela vai para a próxima abertura, com um sorteio de 0 a 30 min;
  - feriados de `horario_json` contam como dia fechado;
  - o **texto é fixo**, sem IA e sem variáveis, na v1.

  Justificativa: texto fixo é previsível, não custa token, não inventa nada, e o modelo da VE traz os textos da Ju. Link
  e horário de madrugada são os dois sinais mais óbvios de spam.

- **D4 (confirmada pelo dono em 2026-11-26): "não quero" e opt-out.** São duas camadas, e qualquer uma marca o
  contato como "sem retomada" no número.
  - **Palavras:** a mensagem inteira do contato, normalizada (minúsculas, sem acento nem pontuação) e com até 40
    caracteres, bate com uma lista fechada: "parar", "pare", "para de mandar", "sair", "nao quero", "nao tenho
    interesse", "sem interesse", "remover", "me tira da lista", "nao me mande mais", "stop", "chega", "descadastrar".
    A lista fica em `assistente.retomada.palavras-de-saida`, e a regra da frase inteira evita casar com "não quero
    preenchimento, quero botox".
  - **IA (provedor `nuvem`):** `decidir` ganha o campo opcional `sem_interesse: boolean`, descrito como "o cliente disse
    que não quer mais receber mensagens ou não tem mais interesse".
  - **Efeito:**
    - linha em `contato_sem_retomada` (`numero_id`, `jid`, `origem palavra|ia|painel|equipe`, `criado_em`; chave por
      `numero_id` + `jid`, garantia 2);
    - as tentativas pendentes da conversa são canceladas e o evento `retomada_recusada` é gravado;
    - **o contato continua sendo atendido** quando escreve, e só o proativo para;
    - a resposta à mensagem segue o fluxo normal. O modelo da VE instrui a IA a "confirmar e encerrar", como no prompt
      de vendas.
  - **Volta:** a clínica pode tirar a marca pelo painel; o contato também volta escrevendo "quero receber".
  - Justificativa: falso positivo só perde uma retomada (barato), e falso negativo é o que gera denúncia e banimento
    (caro).

- **D5 (confirmada pelo dono em 2026-11-26): tetos contra banimento, acima do que a clínica configura.** Retomada é
  mensagem **proativa**:
  1. entra na conta `mensagens_por_hora` do cliente (F3 D14): a 100%, a tentativa é adiada para a próxima volta e
     **nunca cancelada** por isso;
  2. **teto por número por dia:** `limite_do_cliente.retomadas_por_dia` (`V25`; `NULL` = padrão
     `assistente.limites.padrao.retomadas-por-dia=30`). Passou do teto, a tentativa vai para a próxima janela. Só a
     equipe grava (a aplicação só lê, F3 D11);
  3. **espaçamento:** entre duas retomadas do mesmo número, um intervalo sorteado de 45 a 180 s, guardado no banco
     (`retomada_config.proximo_envio_em`), nunca em memória (decisão 2 da fundação);
  4. **freio automático:** 3 falhas seguidas de envio, ou número `close`/`connecting`, pausam a retomada do número
     (`pausada_por = 'falhas'`, evento e `WARN`). Ela volta sozinha quando o número volta a `open` e passa uma volta
     limpa;
  5. só texto, sem mídia; e nunca para quem não escreveu primeiro (D2.5).

  Justificativa: 30 por dia por número cobre uma clínica pequena (dezenas de leads por dia, metade some, 3 tentativas
  espalhadas em 7 dias) e fica muito abaixo dos 500 por dia do envio em massa, que o cofre já proíbe pela Evolution.

- **D6 (decisão da sessão): como a retomada é enviada.** Um laço novo, `atendimento/retomada/LacoDaRetomada`, a cada
  60 s no `Agendador`, junto com os realertas e com `PercursoDosClientes.paraCada(ATIVOS, ...)`. Em cada cliente e em
  cada número:
  1. lê as conversas elegíveis (D2) cuja próxima tentativa venceu;
  2. **reserva** a tentativa em `retomada_envio` com `estado = 'enviando'` e a chave única
     `(tenant_id, conversa_id, inicio_da_sequencia, tentativa)`, por `INSERT ... ON CONFLICT DO NOTHING`. Só quem
     inseriu envia;
  3. envia **sob o lock da conversa** pelo `EnvioNaConversa` de hoje, relendo a elegibilidade já com o lock (o contato
     pode ter respondido no meio). A `mensagem_enviada` é gravada antes de soltar o lock (garantia 8);
  4. marca `enviada` com o `wa_msg_id` devolvido. Falha da Evolution vira `falhou` e conta para o freio; queda entre o
     envio e a marca vira `incerta` na subida e **nunca é reenviada** (a regra do envio em massa).

  `inicio_da_sequencia` é o instante da última mensagem da clínica, e é por ele que uma sequência nova não colide com a
  anterior. Justificativa: a garantia 6 aqui é "uma tentativa sai no máximo uma vez", com a mesma reserva no banco que o
  envio em massa e os realertas já usam.

- **D7 (decisão da sessão): parada por resposta é imediata e idempotente.** O `ProcessadorDoModulo`, ao gravar
  mensagem `user` do contato, cancela as `retomada_envio` `agendada` da conversa e grava `retomada_respondida` se a
  última saída tinha sido uma retomada. A reentrega pelo webhook "pelo menos uma vez" (F3c) cai no
  `ux_mensagem_wa_msg_id` e não cancela de novo. Não há fila de tentativas futuras gravadas: o laço calcula a próxima a
  partir da última mensagem e da última tentativa enviada, então "cancelar" é a própria resposta mudar a última
  mensagem da conversa. A linha só existe para tentativa reservada ou enviada.

- **D8 (decisão da sessão, confirmar com o dono): o que a clínica vê e onde configura.**
  - **Equipe (operação), antes do painel do cliente:** `GET/PUT /api/atendimento/numeros/{numero_id}/retomada`
    (função `atendimento_config`). É o plano B do checklist: a equipe configura para a clínica.
  - **Cliente (P2, "Configurar a IA"):** uma seção "Retomar quem sumiu", em `GET/PUT
    /api/cliente/atendimento/{numero_id}/retomada` (função `cliente_config`), com os mesmos campos da D3. O
    `retomadas_por_dia` não aparece.
  - **Menu "Retomadas"** (previsto no cofre e na P D4), em `GET /api/cliente/retomadas?dias=7|30`:
    `{enviadas, responderam, sem_interesse, proximas: [{conversa_id, tentativa, previsto_para}]}`, sem telefone nem
    texto do contato.
  - **Início:** o campo `retomadas` do `GET /api/cliente/inicio` (P D7), hoje `null`, passa a ser
    `{enviadas, responderam}`.
  - "Responderam" conta as conversas em que o contato escreveu até 7 dias depois de uma retomada (o "clientes
    retomados" do cofre §4.4).

- **D9 (confirmada pelo dono em 2026-11-26): o modelo do nicho mora no código, versionado, e não no banco.**
  - **Onde:** `src/main/resources/nichos/estetica/` com `modelo.json` (`{nicho: "estetica", versao: 1, nome: "Estética"}`),
    `instrucoes.md`, `base.md`, `retomadas.json`, `mensagem_transferencia.txt` e `regras.md`. Os textos são da Ju; a
    spec entrega o esqueleto com conteúdo de exemplo, marcado `[A JU ESCREVE]`.
  - **Mudar o modelo** é PR, revisado como código. Não há tabela global nova (nada para a lista de `TabelasGlobais`).
  - Justificativa: hoje é um nicho e uma versão; tabela e tela de edição de modelo são para quando houver três nichos.

- **D10 (confirmada pelo dono em 2026-11-26): o que é copiado e o que é herdado.**

  | Parte do modelo | Como vai ao cliente | Quem edita depois | Muda quando o modelo muda? |
  |---|---|---|---|
  | Instruções: tom, papel, **perguntas de qualificação**, **política de preço** ("a partir de; valor final na avaliação gratuita"), próximo passo, "se pedirem para parar, confirme e encerre" | **copiado** para `ia_instrucoes`, em seções com título | a clínica (P2) e a equipe | não |
  | Base: serviços, preços "a partir de" com lacunas, perguntas frequentes, endereço e horário com lacunas | **copiado** para `ia_base` | a clínica e a equipe | não |
  | Textos das retomadas e dias `[1, 3, 7]` | **copiado** para `retomada_config` (ligada = `false`) | a clínica e a equipe | não |
  | Mensagem ao passar para a equipe | **copiado** para `mensagem_transferencia` | a clínica e a equipe | não |
  | **Regras do nicho** (saúde, D12) | **herdado**: lido de `regras.md` pela chave `nicho` em toda montagem do prompt | ninguém pelo painel (só PR) | **sim**, no próximo deploy |
  | Nome e versão aplicados | `atendimento_config.nicho`, `nicho_versao`, `nicho_aplicado_em` (`V26`) | — | — |

  - **Aplicar** é ação da equipe: `POST /api/atendimento/numeros/{numero_id}/modelo` `{nicho: "estetica",
    sobrescrever: false}` (função `atendimento_config`).
  - Com `sobrescrever = false`, só preenche os campos **vazios** e sempre grava `nicho`. Com `true`, troca os quatro
    copiados e grava a auditoria com o "antes".
  - A C1 pode chamar o mesmo caso de uso no provisionamento, quando a equipe escolhe o nicho (registrado como pendência
    para a C).
  - Modelo com versão nova não sobrescreve ninguém: a tela da equipe mostra "modelo v1 aplicado; há v2".
  - Justificativa: o cofre diz "aplicadas na ativação e editáveis pelo cliente". Copiar dá à clínica o texto dela;
    herdar as regras de saúde garante que a clínica nunca apague, por edição, a cláusula do contrato.

- **D11 (decisão da sessão): onde as regras do nicho entram no prompt.** `IaNaNuvem.montarSystem` passa a ser `REGRAS` +
  `<regras_do_nicho>` (quando `nicho` não é nulo e a chave da VE está ligada; com `cache_control`) +
  `<instrucoes_da_empresa>` + `<base_de_conhecimento>`.
  - As regras do nicho vêm **antes** do texto da empresa e dizem que valem acima dele.
  - `REGRAS` não muda (o golden do prompt sem nicho fica igual).
  - No provedor `empresa`, o nicho não se aplica: o prompt é do sistema da empresa (registrado).

- **D12 (confirmada pelo dono em 2026-11-26): dado de saúde nas conversas de estética.** O que esta spec acrescenta
  ao que a P D17 já pôs no painel:
  1. **Regras herdadas da estética** (`regras.md`), resumidas:
     - nunca orienta sobre saúde, contraindicação, efeito colateral, dose, medicamento, gravidez ou doença;
     - nunca pergunta histórico clínico nem pede foto do corpo;
     - se o contato contar algo de saúde, não repete nem resume, e transfere com o motivo `pergunta_de_saude`, novo em
       `AUTOMATICAS`, rotulado "pergunta de saúde (a equipe responde)";
     - nunca promete resultado.
  2. **O resumo do próximo passo** (VP) leva só nome, procedimento de interesse e preferência de horário. Nunca leva o
     que o contato contou de saúde, e a descrição do campo em `decidir` diz isso.
  3. **O evento no Google** (VG2) leva no título "Avaliação · <primeiro nome>" e na descrição o procedimento de
     interesse, o telefone e "marcado pelo atendimento automático". Nada da conversa vai para o Google, que é outro
     operador fora do acordo de dados.
  4. **O texto da retomada** não cita procedimento nem nome. O celular do contato pode estar na mão de outra pessoa; os
     textos de exemplo são genéricos ("Oi! Ficou alguma dúvida sobre a avaliação?").
  5. **Retenção:** `proximo_passo` e `retomada_envio` entram no expurgo por cliente (`nucleo/ExpurgoDiario`), com o
     mesmo prazo das mensagens.

  Justificativa: playbook §5 ("a IA não orienta sobre saúde nem registra histórico clínico") e plano §6, risco 7.

- **D13 (confirmada pelo dono em 2026-11-26): próximo passo com resumo (VP).** `decidir` ganha
  `proximo_passo: {nome, procedimento, preferencia_horario}` (cada campo até 120 caracteres; obrigatórios os três), só
  aceito com `acao = transferir` e `motivo` igual a `pre_agendamento`, novo em `AUTOMATICAS`, rotulado
  "pré-agendamento: a cliente quer marcar".
  - **Ao receber:**
    1. grava `proximo_passo` (`situacao 'pre_agendado'`; chave única `(tenant_id, conversa_id, wa_msg_id)`, sendo o
       `wa_msg_id` o da última mensagem do contato no pedido, garantia 6);
    2. transfere pelo caminho de hoje (`Transferencias`), com a mensagem ao cliente que a IA escreveu;
    3. o aviso ao grupo interno ganha três linhas:
       `📅 Quer marcar: <procedimento>` / `Nome: <nome>` / `Prefere: <preferência>`.
  - **Painel:** o detalhe da conversa mostra o resumo (rota de hoje, campo novo `proximo_passo` no evento de
    transferência) e o Início passa a ter `proximos_passos: {pre_agendados, marcados}` (P D7).
  - A instrução de **quando** coletar fica no `instrucoes.md` da estética (copiada, D10). A forma e a gravação ficam no
    código.
  - Reprocesso do mesmo pedido não duplica: o `ON CONFLICT` devolve a linha que já existe e não reavisa.
  - Justificativa: é o "pré-agendamento [...] passa à equipe com resumo" do cofre, sem Google. A VG2 reaproveita a
    mesma tabela.

- **D14 (decisão da sessão; adiada para a Fase 4, decidir quando a VG1 começar): Google Agenda, OAuth por cliente (VG1).**
  - **Cliente OAuth:**
    - um cliente "Aplicativo da Web" **próprio da agenda** no mesmo projeto do Google Cloud do login (C4), com
      `GOOGLE_AGENDA_CLIENT_ID` e `GOOGLE_AGENDA_CLIENT_SECRET`;
    - redirecionamento `https://app.deuretorno.com.br/api/agenda/google/retorno`;
    - escopos mínimos: `https://www.googleapis.com/auth/calendar.calendarlist.readonly` (escolher a agenda),
      `.../calendar.freebusy` (horários livres) e `.../calendar.events.owned` (criar eventos nas agendas que o usuário
      possui). Se o Google não aceitar o `events.owned` na verificação, o reserva é `.../calendar.events`;
    - `access_type=offline` e `prompt=consent` (para vir o refresh token), com PKCE.
  - **Início:** `POST /api/cliente/agenda/google/conectar` (só o responsável, função `cliente_config` editar). Devolve
    `{url}` em JSON, porque o painel usa `Authorization` e não pode seguir um `302`. O `state` tem 32 bytes aleatórios.
    Em `agenda_oauth_estado` (de negócio, RLS) ficam:
    - o SHA-256 do `state`;
    - o verificador PKCE **cifrado** (D15);
    - `usuario_id`;
    - `expira_em` (10 min).
  - **Retorno:** `GET /api/agenda/google/retorno?code&state` é público, porque quem chega é o navegador vindo do
    Google, sem o nosso token.
    1. O cliente sai do `state`, por uma função `SECURITY DEFINER` nova, `cliente_do_estado_oauth(hash bytea)`, no padrão
       da V6: devolve só o `tenant_id` e só de estado não vencido e não usado. É fonte confiável no sentido da ADR-014,
       porque o `state` só existe se o próprio responsável o gerou.
    2. Daí em diante tudo roda em `ContextoDoCliente.executar`: consome o estado (uso único, `usado_em`), troca o
       `code`, confere que os escopos concedidos incluem os três, lista as agendas e grava a conexão.
    3. Redireciona para `/admin/cliente/agenda#ok` ou `#erro=<codigo>`, sem detalhe.
  - **Conexão:** `agenda_conexao` (de negócio, RLS; **uma por cliente**). Colunas:
    - `provedor 'google'`, `conta_email` e `calendario_id` (padrão: a agenda principal; o responsável pode trocar por
      outra que possua);
    - `refresh_token_cifrado`, `access_token_cifrado`, `access_expira_em`, `chave_versao`;
    - `situacao 'ativa'|'revogada'|'erro'`;
    - `indisponivel_ate`, `falhas_seguidas`;
    - `conectada_por`, `conectada_em`, `atualizado_em`.
  - **Renovar:** antes de cada chamada, se `access_expira_em` estiver a menos de 5 min, renova pelo refresh token e grava
    o novo access cifrado. O cache é o banco, não a memória (decisão 2). Duas renovações simultâneas são aceitas, porque
    os dois access tokens valem.
  - **Revogar:**
    - "Desligar agenda" (responsável) chama o endpoint de revogação do Google, **apaga os tokens** (colunas `NULL`) e
      marca `revogada`. Falha do Google na revogação não impede o apagar local (fica um `WARN` e o texto "revogue também
      em myaccount.google.com");
    - cliente que vira `encerrado`: o expurgo revoga e apaga;
    - `invalid_grant` na renovação (o usuário revogou no Google, trocou a senha, ou o app está em modo de teste) marca
      `revogada`, apaga os tokens, grava o evento `agenda_desconectada`, mostra a faixa "Sua agenda foi desconectada.
      Reconectar" no painel e avisa no grupo interno.
  - **Painel:** menu "Agenda" (P D4), em `GET /api/cliente/agenda`:
    `{situacao, conta_email, calendario: {id, nome}, calendarios: [...]}`, sem token. Mais
    `PUT /api/cliente/agenda` `{calendario_id}` e `POST /api/cliente/agenda/desligar`. O primeiro passo "ligar a agenda"
    (P D14) entra quando a chave está ligada.
  - Justificativa: a agenda é da clínica, não do Deu Retorno; cada clínica autoriza a dela e pode tirar a autorização
    sem falar com ninguém. Um cliente OAuth separado do login deixa a verificação dos escopos sensíveis fora do caminho
    do "entrar com Google".

- **D15 (decisão da sessão): token guardado com segurança e preso ao cliente.**
  - **Cifra:** os tokens e o verificador PKCE são cifrados com AES-256-GCM por `base/cifra/CofreDeSegredos` (novo).
  - **Chave:** vem de `AGENDA_CHAVE_CIFRA` (32 bytes em base64, no `.env`); `chave_versao` permite trocá-la, com
    `AGENDA_CHAVE_CIFRA_ANTERIOR` lida só para decifrar e regravar.
  - **Nonce:** 12 bytes aleatórios por cifra.
  - **AAD:** `deuretorno:agenda:<tenant_id>:<coluna>`. Um token de A copiado para a linha de B (ou lido com o
    contexto de B) **não decifra**: essa segunda trava, além do RLS, é o que torna "o token de A nunca é usado para B"
    verificável.
  - **O que nunca acontece com os tokens:** sair por rota, entrar em log (`MascaraDeSegredos` ganha os padrões `ya29.`,
    `1//`, o client secret e a chave), entrar em prompt, entrar na auditoria ou ficar em memória além da chamada.
    Garantia 4 estendida: `GOOGLE_AGENDA_CLIENT_SECRET`, `AGENDA_CHAVE_CIFRA`, refresh e access tokens.
  - **O cliente HTTP do Google** (ADR-008) usa URLs configuráveis (`assistente.agenda.google.{autorizacao,token,
    revogacao,api}-url`), que apontam para o loopback em `application-test.yml` (`SemRedeTest`).

- **D16 (decisão da sessão; adiada para a Fase 4, decidir quando a VG1 começar): a IA marca com ferramentas, só quando habilitadas (VG2, garantia 5).**
  - **Ferramentas novas, só no provedor `nuvem`:**
    - `ver_horarios {procedimento?, preferencia?}` devolve até 4 inícios livres;
    - `marcar_avaliacao {inicio, nome, procedimento}` cria o evento.
  - **São oferecidas ao modelo só quando valem todas:**
    1. chave `assistente.agenda.google.marcar` ligada;
    2. perfil ATENDIMENTO;
    3. `agenda_config.ligada` no número (`V29`);
    4. `agenda_conexao.situacao = 'ativa'` no cliente do contexto;
    5. `indisponivel_ate` no passado;
    6. pedido real (nunca no sombra: o sombra nunca cria evento).
  - **Na execução**, `FerramentasDaAgenda` reconfere as mesmas condições e recusa nome desconhecido ou desabilitado com
    `{erro: "ferramenta_indisponivel"}`, sem chamar o Google: o modelo pedir não basta.
  - **Laço:** `IaNaNuvem` troca o `tool_choice` forçado por `{"type": "any"}` **só quando as ferramentas da agenda estão
    na lista**, com no máximo 3 voltas de ferramenta por pedido. A última resposta precisa ser `decidir`; uma 4ª volta
    ou um texto solto ficam fora do contrato e viram o `erro_ia` de hoje. Sem agenda, o pedido é byte a byte o de hoje
    (golden).
  - **Depois de `marcar_avaliacao` com sucesso**, a IA responde com a confirmação. A conversa ganha o
    `proximo_passo` `marcado` (`inicio`, `evento_id`), e o grupo interno recebe o aviso
    "📅 Marcado: <procedimento> · <dia e hora> · <nome>" **sem transferir** (a conversa segue com a IA).
  - **Remarcar e cancelar ficam fora:** a IA transfere com `pre_agendamento` ("quer remarcar").
  - Justificativa: a garantia 5 vale no ponto que executa, não só na lista oferecida. Manter o caminho sem agenda
    idêntico protege o golden e os clientes que não ligam a agenda.

- **D17 (decisão da sessão, confirmar com o dono): disponibilidade e fuso.** `agenda_config`, uma linha por número
  (`V29`). Campos:
  - `ligada`;
  - `duracao_min` (padrão 30, de 15 a 180);
  - `janelas_json`: os horários de avaliação, no formato do `horario_json`. Vazio usa o `horario_json` do número;
  - `antecedencia_min_horas` (padrão 2), `horizonte_dias` (padrão 14, no máximo 30), `ofertas` (padrão 2, no máximo 4,
    o "dois horários" do prompt de vendas).

  **Regras dos horários livres:**
  - `ver_horarios` gera inícios alinhados à duração dentro das janelas, no **fuso do número**, e tira os ocupados pelo
    `freeBusy` da agenda escolhida, consultado de agora até o horizonte;
  - devolve os primeiros `ofertas` que casam com a preferência (manhã, tarde, dia da semana), cada um como
    `{inicio: "2026-12-01T10:00:00-03:00", rotulo: "terça, 1/12, 10h"}`;
  - o rótulo é montado pelo código em português, para a IA não errar dia da semana.

  **Regras do evento:**
  - `marcar_avaliacao` só aceita um `inicio` que seja válido pelas mesmas regras (alinhado, dentro das janelas, da
    antecedência e do horizonte). Horário inventado pela IA dá `{erro: "horario_invalido"}`;
  - o evento é criado com `start.dateTime`/`end.dateTime` com deslocamento e `timeZone` = fuso do número, que é sempre o
    da clínica e não o do servidor nem o da agenda;
  - o horário de verão eventual é tratado pelo `ZoneId`, sem regra à mão;
  - o `Clock` injetado governa "agora".

- **D18 (decisão da sessão; adiada para a Fase 4, decidir quando a VG1 começar): conflitos.**
  1. `ver_horarios` só oferece o que o `freeBusy` diz livre.
  2. `marcar_avaliacao` **reconfere** o `freeBusy` daquele intervalo **sob uma trava por agenda**
     (`pg_advisory_xact_lock` de `(tenant_id, calendario_id)` numa transação curta, que vale entre instâncias). Se
     estiver ocupado, devolve `{erro: "horario_ocupado", alternativas: [...]}` com os 2 próximos livres, e a IA oferece
     de novo.
  3. Dois contatos da mesma clínica pedindo o mesmo horário: a trava serializa, o segundo recebe `horario_ocupado`.
  4. Alguém da recepção marcando direto no Google entre a reconferência e a criação (milissegundos): **risco aceito**.
     A recepção vê os dois eventos na agenda.
  5. Eventos "livres" (`transparency: transparent`) não bloqueiam, como no `freeBusy`.

  Justificativa: o `freeBusy` é a verdade da agenda, e a trava curta resolve o caso real (dois leads ao mesmo tempo) sem
  guardar reserva própria.

- **D19 (decisão da sessão): idempotência do evento pelo `wa_msg_id` (garantia 6).** O `id` do evento no Google é
  **escolhido por nós**: `base32hex(SHA-256("deuretorno:" + tenant_id + ":" + numero_id + ":" + wa_msg_id))` em
  minúsculas, cortado em 40 caracteres, porque o Google aceita `id` próprio de 5 a 1024 caracteres em base32hex. O
  `wa_msg_id` é o da última mensagem do contato no pedido.
  - Reprocesso do pedido, reentrega do webhook ou nova tentativa depois de timeout criam o **mesmo** `id`. O Google
    responde `409` e nós lemos o evento existente e devolvemos sucesso.
  - `proximo_passo (tenant_id, conversa_id, wa_msg_id)` guarda o `evento_id`. Uma segunda chamada a `marcar_avaliacao`
    no mesmo pedido devolve o evento que já existe, sem criar outro.
  - Justificativa: a idempotência fica no Google, que é onde o efeito acontece, e não depende de a nossa gravação ter
    terminado antes de uma queda.

- **D20 (decisão da sessão; adiada para a Fase 4, decidir quando a VG1 começar): Google fora do ar.**
  - **Prazos:** conexão 2 s e total 5 s por chamada (`assistente.agenda.google.prazo-*`). Uma nova tentativa só para
    `freeBusy` e para criar o evento (é seguro pelo `id` da D19); renovar o token não tenta de novo.
  - **Falha (timeout, 5xx, 429):**
    - a ferramenta devolve `{erro: "agenda_indisponivel"}`;
    - a instrução da estética manda a IA fazer o **pré-agendamento** (D13): coletar e transferir com o resumo;
    - **o lead nunca fica sem resposta** por causa do Google.
  - **Freio por cliente, no banco:** 3 falhas seguidas gravam `indisponivel_ate = agora + 10 min`, e nesse tempo as
    ferramentas nem são oferecidas. Volta sozinho, e há um `WARN` uma vez por período.
  - **Timeout ao criar** é ambíguo (pode ter criado): a resposta à IA é `agenda_indisponivel`, o `proximo_passo` fica
    `pre_agendado` com `evento_id` previsto, e uma conferência na volta seguinte do laço da agenda (60 s) faz `GET` do
    evento pelo `id`. Se existir, marca `marcado` e avisa a equipe ("a agenda confirmou depois"); senão fica
    pré-agendado. Nunca manda ao contato uma segunda mensagem por conta própria.
  - **401 com token válido**, ou 403 por escopo: marca `erro`, mostra a faixa "Reconecte a agenda" e cai no
    pré-agendamento.
  - Justificativa: o cofre põe o pré-agendamento como o caminho sem agenda; usá-lo também como a degradação faz a falha
    do Google custar só a conveniência.

- **D21 (decisão da sessão): isolamento por cliente (RLS) na agenda.** Todas as tabelas novas são de negócio, com
  `tenant_id`, RLS `ENABLE` e `FORCE` e a política padrão; o `CatalogoDoIsolamentoTest` as alcança sozinho. O token só
  é lido por `ConexaoDaAgenda.doClienteAtual()`, que exige `ContextoDoCliente` ligado (sem contexto lança
  `SemClienteNoContexto`) e decifra com o AAD do cliente do contexto (D15).
  - O laço de conferência da agenda e o da retomada rodam por `PercursoDosClientes` (`ATIVOS`), com o contexto ligado
    por unidade de trabalho.
  - O retorno do OAuth resolve o cliente só pelo `state` (D14).
  - Nenhuma rota aceita `tenant_id`, `conexao_id` ou `calendario_id` de outro cliente: o `PUT /api/cliente/agenda`
    confere que o `calendario_id` está na lista da conexão do próprio cliente.

- **D22 (decisão da sessão): o que o contrato ganha.**
  - Só rotas novas, todas `@SoNoAtendimento`, no `openapi-atendimento.json`. O `openapi-pessoal.json` não muda.
  - Rotas novas respondem `404` com a chave da fatia desligada; a pública do retorno do OAuth também.
  - Rotas de hoje mudam só por campos novos opcionais:
    - `proximo_passo` no evento de transferência do detalhe da conversa;
    - `retomadas` e `proximos_passos` deixam de ser `null` no Início (P D7);
    - os rótulos novos em `AUTOMATICAS` (`pre_agendamento`, `pergunta_de_saude`), que aparecem na contagem de motivos da
      spec 15.
  - O painel ganha as telas na mesma fatia (garantia 1).

- **D23 (decisão da sessão): onde mora o código.**
  - `atendimento/retomada/`: `ConfigDaRetomada`, `LacoDaRetomada`, `ElegibilidadeDaRetomada`, `PalavrasDeSaida`,
    `RetomadaController` (equipe).
  - `atendimento/nicho/`: `ModelosDeNicho` (lê `resources/nichos`), `AplicacaoDoModelo`, `RegrasDoNicho`.
  - `atendimento/proximo/`: `ProximoPasso` e `ProximosPassos` (repositório).
  - `agenda/`, módulo novo que **não depende** de `atendimento/` (regra do ArchUnit; o atendimento depende dele):
    `ClienteDoGoogle`, `ConexaoDaAgenda`, `OauthDaAgenda`, `HorariosLivres`, `MarcacaoNaAgenda`,
    `ConferenciaDaAgenda`, `AgendaController` e `RetornoDoGoogleController`.
  - `atendimento/FerramentasDaAgenda`: a ponte para o `IaNaNuvem` e a garantia 5.
  - `base/cifra/CofreDeSegredos`.
  - As rotas do cliente entram no módulo `cliente/` da P (`AtendimentoDoClienteController` ganha a retomada;
    `AgendaDoClienteController` é novo).

## Escopo

### VR — retomada configurável (`V25`)
1. `V25__retomada.sql`:
   - `retomada_config`: `tenant_id`, `numero_id` PK composta com FK; `ligada`, `tentativas_json`, `janela_inicio`,
     `janela_fim`, `dias_semana_json`, `proximo_envio_em`, `falhas_seguidas`, `pausada_por`, `atualizado_em`;
   - `retomada_envio`: `tenant_id`, `id`, `conversa_id` FK composta, `inicio_da_sequencia`, `tentativa`, `estado`
     `enviando|enviada|falhou|incerta`, `wa_msg_id`, `reservada_em`, `enviada_em`, com
     `UNIQUE (tenant_id, conversa_id, inicio_da_sequencia, tentativa)` e índice `(tenant_id, enviada_em)`;
   - `contato_sem_retomada`: `tenant_id`, `numero_id`, `jid`, `origem`, `criado_em`, PK `(tenant_id, numero_id, jid)`;
   - coluna `retomadas_por_dia` em `limite_do_cliente`;
   - RLS e política padrão nas três tabelas; a aplicação com `SELECT, INSERT, UPDATE, DELETE` em `retomada_config` e
     `contato_sem_retomada` e `SELECT, INSERT, UPDATE` em `retomada_envio`.
2. `atendimento/retomada/` (D2 a D7), o laço no `Agendador` (D6), o cancelamento na gravação da mensagem do contato
   (D7), `PalavrasDeSaida` e `sem_interesse` em `decidir` (D4, opcional no contrato da resposta: `ContratoDaResposta`
   aceita o campo e o ignora com a chave desligada).
3. Eventos `retomada_enviada`, `retomada_respondida`, `retomada_recusada`, `retomada_pausada` em `atendimento_evento`.
4. Rotas da D8 (equipe e cliente), e `retomadas` no Início. Front:
   - seção "Retomar quem sumiu" no Configurar a IA (P2): ligar, até 3 tentativas com dia e texto, janela, dias da
     semana, prévia "a 1ª sai amanhã às 9h–19h";
   - tela "Retomadas" (D8);
   - aba "Retomada" na página do número da operação.
5. Expurgo: `retomada_envio` e `contato_sem_retomada` (a marca de opt-out **não** expira com as mensagens: fica até o
   contato ou a clínica tirar).

### VE — modelo do nicho: estética (`V26`)
1. `V26__nicho.sql`: colunas `nicho text NULL`, `nicho_versao int NULL` e `nicho_aplicado_em timestamptz NULL` em
   `atendimento_config` (whitelist `COLUNAS` atualizada).
2. `src/main/resources/nichos/estetica/` (D9) com o esqueleto. O `instrucoes.md` traz as seções:
   - papel e tom;
   - perguntas de qualificação, de exemplo: "qual procedimento te interessa?", "já fez antes?", "prefere manhã ou
     tarde?", "qual seu nome?";
   - política de preço ("a partir de", "valor final na avaliação gratuita");
   - próximo passo: avaliação gratuita, oferecendo dois horários;
   - "se pedirem para parar, confirme e encerre".

   `retomadas.json` traz `[1, 3, 7]` com três textos genéricos (D12.4), e `regras.md` as regras de saúde (D12.1).
3. `ModelosDeNicho` (lista e lê; falha alto na subida se um modelo estiver malformado), `AplicacaoDoModelo` (D10),
   `RegrasDoNicho` no `montarSystem` (D11), motivo `pergunta_de_saude` em `AUTOMATICAS`.
4. `GET /api/atendimento/nichos` e `POST /api/atendimento/numeros/{numero_id}/modelo` (equipe). Front: botão "Aplicar
   modelo" na página do número da operação, com a prévia do que será preenchido. No P2 do cliente, só a linha
   "Modelo: Estética (v1)".

### VP — próximo passo com resumo (`V27`)
1. `V27__proximo_passo.sql`: `proximo_passo` com as colunas:
   - `tenant_id`, `id`, `conversa_id` (FK composta), `numero_id`, `wa_msg_id`;
   - `nome`, `procedimento`, `preferencia_horario`;
   - `situacao 'pre_agendado'|'marcado'|'cancelado'`, `inicio timestamptz NULL`, `evento_id text NULL`;
   - `criado_em`, `atualizado_em`.

   Leva `UNIQUE (tenant_id, conversa_id, wa_msg_id)`, RLS e a política padrão.
2. `decidir` ganha `proximo_passo` (D13); `ContratoDaResposta` valida (os três campos, só com `transferir` e
   `pre_agendamento`; fora disso, fora do contrato); motivo `pre_agendamento` em `AUTOMATICAS`.
3. O aviso ao grupo interno com as três linhas (D13), o campo `proximo_passo` no evento de transferência do detalhe da
   conversa e `proximos_passos` no Início.
4. Front: o resumo na conversa (cartão "Quer marcar") e o número no Início.

### VG1 — conectar o Google Agenda (`V28`)
1. `V28__agenda_conexao.sql`:
   - `agenda_conexao` (D14);
   - `agenda_oauth_estado` (`tenant_id`, `estado_sha256 bytea` PK, `verificador_cifrado`, `usuario_id`, `expira_em`,
     `usado_em`);
   - função `cliente_do_estado_oauth(bytea)` `SECURITY DEFINER` do `assistente_resolvedor` (padrão da V6, `search_path`
     fixo, `EXECUTE` só para a aplicação);
   - RLS e política padrão.
2. `base/cifra/CofreDeSegredos` (D15); `agenda/` com `ClienteDoGoogle` (token, revogação, calendarList) e
   `OauthDaAgenda`.
3. Rotas: `POST /api/cliente/agenda/google/conectar`, `GET /api/agenda/google/retorno` (pública),
   `GET/PUT /api/cliente/agenda`, `POST /api/cliente/agenda/desligar`; e, para a equipe,
   `GET /api/atendimento/agenda` (situação, conta e agenda, sem token).
4. Renovação, revogação, `invalid_grant` (D14) e o expurgo de `encerrado`. A faixa "Sua agenda foi desconectada" e o
   primeiro passo "ligar a agenda" no `GET /api/cliente/painel`.
5. Segredos novos no `Segredos`, no `.env.example` e no `MascaraDeSegredos` (D15). Runbook do Google Cloud em
   `docs/guias/google-agenda.md`: projeto, tela de consentimento, escopos, verificação e redirecionamentos.

### VG2 — a IA marca na agenda (`V29`)
1. `V29__agenda_config.sql`: `agenda_config` (D17), uma por número, com RLS.
2. `agenda/HorariosLivres` (D17), `agenda/MarcacaoNaAgenda` (D18, D19), `agenda/ConferenciaDaAgenda` (o laço de 60 s
   da D20, por `PercursoDosClientes`); `atendimento/FerramentasDaAgenda` e o laço de ferramentas no `IaNaNuvem` (D16).
3. `GET/PUT /api/cliente/agenda/config` e o mesmo na operação (`/api/atendimento/numeros/{numero_id}/agenda`).
   Front: horários de avaliação, duração e quantas opções oferecer.
4. A instrução da estética ganha o trecho "com a agenda, use ver_horarios e marcar_avaliacao; se a agenda não
   responder, faça o pré-agendamento" (texto do modelo, copiado só para quem aplicar a versão nova, D10).

## Fora do escopo
- Remarcar, cancelar ou lembrar a avaliação (lembrete de véspera, confirmação): o plano diz "não vender
  agenda/confirmação". Remarcar vira transferência.
- Outras agendas: sistema da clínica, Outlook, agenda própria (cofre §5.1); várias agendas por clínica, um profissional
  por agenda.
- Retomada com texto gerado por IA, variáveis no texto, mídia ou link; retomada de contato que nunca escreveu
  (reativação de base: segue proibida pela Evolution).
- Modelo de outros nichos (orçamento 3, 7 e 15 fica só como exemplo de configuração), tela de edição de modelo e
  migração automática de modelo para clientes que já aplicaram.
- Modo acompanhado ("a IA sugere, a clínica aprova") na primeira semana: é o `sombra` de hoje, configurado pela equipe.
- Relatórios do teste e mensal: bloco de relatórios.
- Retomada e agenda no provedor `empresa` e no PESSOAL.
- API oficial da Meta (janela de 24 h e templates aprovados): quando houver, a retomada precisará de template. Fica
  registrado como pendência.

## Arquivos e interfaces
- **Migrações (reservadas):** `V25__retomada.sql` (VR), `V26__nicho.sql` (VE), `V27__proximo_passo.sql` (VP),
  `V28__agenda_conexao.sql` (VG1), `V29__agenda_config.sql` (VG2).
  - Cada uma só acrescenta: a imagem anterior roda sobre ela, e `versao_compativel_com` e o rótulo
    `br.com.confirmia.flyway` acompanham.
  - Tabelas novas são de negócio (`tenant_id` + RLS + política padrão, chaves compostas).
  - A única função nova com `BYPASSRLS` é `cliente_do_estado_oauth`, que entra na lista da `ConferenciaDoIsolamento`.
- **Pacotes (D23):** `atendimento/{retomada,nicho,proximo}/`, `agenda/`, `base/cifra/`,
  `atendimento/FerramentasDaAgenda`.
  - Alterados: `atendimento/{IaNaNuvem, ContratoDaResposta, Transferencias, Agendador, ProcessadorDoModulo,
    ConfigDoAtendimento}`, `painel/GravacaoDaConfig` (whitelist), `nucleo/ExpurgoDiario`, `base/config/Segredos`,
    `atendimento/MascaraDeSegredos`, `base/limites/LimitesDoCliente` (`retomadas_por_dia`) e os controladores do
    `cliente/` da P.
  - Recursos: `src/main/resources/nichos/estetica/*`.
- **Rotas novas** (todas `@SoNoAtendimento`; erros `{"detail": ...}`; `404` com a chave da fatia desligada):

  | Fatia | Rota | Quem | Resposta |
  |---|---|---|---|
  | VR | `GET/PUT /api/atendimento/numeros/{n}/retomada` | `atendimento_config` ver/editar | `200 {ligada, tentativas: [{apos_dias, texto}], janela_inicio, janela_fim, dias_da_semana, pausada_por}`; `422` (`link_na_retomada`, `tentativas_invalidas`, `janela_invalida`) |
  | VR | `GET/PUT /api/cliente/atendimento/{n}/retomada` | `cliente_config` ver/editar | o mesmo; `404` número de outro cliente |
  | VR | `GET /api/cliente/retomadas?dias=7\|30` | `atendimento_indicadores` ver | `200 {enviadas, responderam, sem_interesse, proximas: [...]}` |
  | VR | `DELETE /api/cliente/atendimento/{n}/sem-retomada/{conversa_id}` | `cliente_config` editar | `204` (tira a marca de opt-out) |
  | VE | `GET /api/atendimento/nichos` | `atendimento_config` ver | `200 [{nicho, versao, nome}]` |
  | VE | `POST /api/atendimento/numeros/{n}/modelo` `{nicho, sobrescrever}` | `atendimento_config` editar | `200 {preenchidos: [campo], nicho, versao}`; `404` nicho; `422` |
  | VG1 | `POST /api/cliente/agenda/google/conectar` | responsável com `cliente_config` editar | `200 {url}`; `409 ja_conectada` |
  | VG1 | `GET /api/agenda/google/retorno?code&state` | público | `302` para `/admin/cliente/agenda#ok` ou `#erro=<codigo>` |
  | VG1 | `GET /api/cliente/agenda`; `PUT` `{calendario_id}`; `POST .../desligar` | `cliente_config` ver / responsável | `200`; `422` agenda fora da lista; `204` |
  | VG1 | `GET /api/atendimento/agenda` | `atendimento_config` ver | `200 {situacao, conta_email, calendario}` |
  | VG2 | `GET/PUT /api/cliente/agenda/config` e `GET/PUT /api/atendimento/numeros/{n}/agenda` | `cliente_config` / `atendimento_config` | `200 {ligada, duracao_min, janelas, antecedencia_min_horas, horizonte_dias, ofertas}`; `422`; `409 agenda_nao_conectada` ao ligar sem conexão |

- **Ferramenta `decidir`:** campos opcionais `sem_interesse` (VR) e `proximo_passo` (VP). Ferramentas novas
  `ver_horarios` e `marcar_avaliacao` (VG2), oferecidas só pela D16.
- **Configuração (ADR-010):**
  - `assistente.retomada.{ativo, idade-maxima-dias=30, teto-por-contato-30-dias=6, intervalo-min-s=45,
    intervalo-max-s=180, palavras-de-saida}`;
  - `assistente.limites.padrao.retomadas-por-dia=30`;
  - `assistente.modelo-de-nicho.ativo`, `assistente.proximo-passo.ativo`;
  - `assistente.agenda.google.{ativo, marcar, client-id, redirecionamento, autorizacao-url, token-url,
    revogacao-url, api-url, prazo-conexao-ms=2000, prazo-total-ms=5000}`.
- **Segredos (`.env`):** `GOOGLE_AGENDA_CLIENT_SECRET`, `AGENDA_CHAVE_CIFRA` e, só na troca, `AGENDA_CHAVE_CIFRA_ANTERIOR`.

## Critérios de aceite

VR
- **CAV.1** Dada a chave desligada, ou a retomada desligada no número, quando o laço dá uma volta com conversas paradas
  há 7 dias, então nada é enviado, nenhuma linha nasce em `retomada_envio` e as rotas da VR dão `404` (só com a chave
  desligada).
- **CAV.2** Dada a retomada `[1, 3, 7]` com janela 09:00–19:00 seg–sáb e fuso `America/Sao_Paulo`, e o `Clock` com a
  última mensagem da IA na segunda às 18:30, quando o relógio anda, então:
  - a 1ª tentativa sai na terça entre 18:30 e 19:00, ou na quarta a partir de 09:00 se o sorteio passar da janela;
  - a 2ª sai no 3º dia e a 3ª no 7º;
  - domingo e feriado de `horario_json` nunca;
  - nenhuma sai fora da janela, conferido minuto a minuto nas bordas (09:00 inclusivo, 19:00 exclusivo).
- **CAV.3** Dada uma retomada enviada, quando o contato responde (qualquer texto), então nenhuma tentativa seguinte
  sai, `retomada_respondida` é gravado e a contagem "responderam" sobe; a mesma mensagem reentregue pelo webhook não
  grava de novo.
- **CAV.4** Dado o contato que escreve "Não quero mais", "PARE!" ou "sair", então nasce `contato_sem_retomada` com
  `origem 'palavra'`, as tentativas param e a IA responde normalmente a essa mensagem. Dado "não quero preenchimento,
  quero botox", nada é marcado. Dado `decidir` com `sem_interesse: true` (IA falsa), `origem 'ia'`.
- **CAV.5** Dados a conversa em `humano` ou `silenciada`, o número em `sombra` ou `desligado`, o contato bloqueado, a
  última mensagem sendo do contato, a última mensagem do contato com mais de 30 dias, ou um `proximo_passo`
  pré-agendado depois dela, então nenhuma retomada sai (um caso por condição da D2).
- **CAV.6** Dado o teto de 30 por número por dia, quando 31 conversas vencem no mesmo dia, então saem 30 e a 31ª sai na
  janela seguinte. Entre duas, o intervalo está entre 45 e 180 s. Com `mensagens_por_hora` do cliente a 100%, a
  tentativa é adiada e não cancelada. Um contato nunca passa de 6 retomadas em 30 dias.
- **CAV.7** Dadas 3 falhas seguidas da Evolution falsa, ou o número em `close`, então a retomada do número fica
  `pausada_por = 'falhas'`, com evento e `WARN`; ao voltar a `open`, retoma sem reenviar as falhadas.
- **CAV.8** Dada uma queda entre o envio e a marca (`enviando` na subida), então a linha vira `incerta` e **nunca é
  reenviada**. Duas voltas simultâneas do laço (duas threads) sobre a mesma conversa enviam uma vez só. A
  `mensagem_enviada` existe antes de o lock da conversa ser solto.
- **CAV.9** Dado `PUT .../retomada` com link no texto, 4 tentativas, dias não crescentes, janela 07:00–21:00 ou menor
  que 2 h, então `422` com o código da D3 e nada gravado; um texto unicode com emoji é aceito.
- **CAV.10** Dados A e B com retomada ligada, quando o laço dá uma volta, então cada uma envia só pelas próprias
  conversas e números; um cliente `suspenso` não envia; `GET /api/cliente/retomadas` de B nunca conta A; a falha de A
  não para B.

VE
- **CAV.11** Dado um número sem instruções, quando a equipe aplica `estetica` com `sobrescrever: false`, então
  `ia_instrucoes`, `ia_base`, `mensagem_transferencia` e a retomada (desligada) ficam com o texto do modelo, e `nicho =
  'estetica'`, `nicho_versao = 1`. Dado um número com instruções próprias, só os campos vazios são preenchidos; com
  `sobrescrever: true`, os quatro são trocados e a auditoria guarda o antes.
- **CAV.12** Dado um número com `nicho = 'estetica'` e a chave ligada, quando o pedido é montado, então o `system` tem
  `<regras_do_nicho>` com o texto de `regras.md` antes de `<instrucoes_da_empresa>`. Mesmo com `ia_instrucoes`
  apagado pela clínica, as regras continuam. Sem nicho ou com a chave desligada, o `system` é idêntico ao golden de
  hoje.
- **CAV.13** Dado `decidir` (IA falsa) com `transferir` e motivo `pergunta_de_saude`, então a transferência é automática
  com o rótulo novo, que aparece na contagem de motivos da spec 15.
- **CAV.14** Dado um modelo malformado em `resources/nichos` (JSON inválido, arquivo faltando, versão ausente), então a
  aplicação não sobe (falha alta na subida, no teste de contexto).

VP
- **CAV.15** Dado `decidir` com `transferir`, `pre_agendamento` e `proximo_passo` completo, então nasce `proximo_passo`
  `pre_agendado` com o `wa_msg_id` da última mensagem do contato, o grupo interno recebe as três linhas e o detalhe da
  conversa traz o resumo. O mesmo pedido reprocessado (F3c) não cria segunda linha nem segundo aviso.
- **CAV.16** Dado `proximo_passo` com campo faltando, com mais de 120 caracteres, ou com uma ação que não é
  `transferir`, então a resposta é fora do contrato (o `erro_ia` de hoje) e nada é gravado.
- **CAV.17** Dado B com 3 pré-agendamentos e A com 5, então o Início de B mostra `proximos_passos.pre_agendados = 3`.

VG1
- **CAV.18** Dado o responsável de B, quando chama `conectar` e o navegador volta com `code` e `state` válidos (Google
  falso), então nasce `agenda_conexao` `ativa` em B, com os tokens cifrados (os bytes no banco não contêm o token), e o
  estado consumido. O mesmo `state` de novo, `state` vencido, desconhecido ou de outro cliente dá
  `302 #erro=estado_invalido`, sem gravar nada. Escopo faltando dá `#erro=escopo`.
- **CAV.19** Dado um usuário de B que não é o responsável, ou sem `cliente_config` editar, então `conectar` e
  `desligar` dão `403`. Nenhuma resposta de rota da agenda tem token, código, verificador ou `client_secret`
  (varredura do corpo e do log).
- **CAV.20** Dado o access token a menos de 5 min de vencer, quando uma chamada à agenda acontece, então ele é renovado
  e regravado cifrado. Dado `invalid_grant` na renovação, então a conexão fica `revogada`, os tokens `NULL`, o evento
  `agenda_desconectada` é gravado, o painel mostra a faixa e o grupo interno é avisado.
- **CAV.21** Dado "Desligar agenda", então o Google falso recebe a revogação e os tokens são apagados. Com o Google
  falso respondendo 500 na revogação, os tokens são apagados do mesmo jeito.
- **CAV.22** Dada a conexão de A, quando o código roda no contexto de B, então `ConexaoDaAgenda.doClienteAtual()` não
  acha nada. Copiada por SQL (superusuário) a linha cifrada de A para B, decifrar no contexto de B falha (AAD), e
  nenhuma chamada sai ao Google falso com o token de A. Sem contexto, `SemClienteNoContexto`.

VG2
- **CAV.23** Dada a agenda ligada no número de B, quando o pedido é montado, então `ver_horarios` e `marcar_avaliacao`
  estão nas ferramentas e o `tool_choice` é `any`. Com qualquer condição da D16 faltando (chave, número, conexão
  `revogada`, `indisponivel_ate` no futuro, pedido sombra), as ferramentas não vão e o pedido é idêntico ao golden.
  Uma chamada a `marcar_avaliacao` com a agenda desligada (IA falsa insistindo) devolve `ferramenta_indisponivel` sem
  pedido ao Google falso.
- **CAV.24** Dadas janelas ter 10–12h, duração 30, antecedência 2 h, o `Clock` na segunda 20:00 de Brasília e o
  `freeBusy` falso com ter 10:00–10:30 ocupado, então `ver_horarios` devolve `10:30-03:00` e `11:00-03:00` com rótulos
  "terça, 1/12, 10h30" e "terça, 1/12, 11h". O evento criado tem `timeZone: America/Sao_Paulo` e o deslocamento certo
  mesmo com a JVM em UTC. Um `inicio` fora da janela, desalinhado ou no passado dá `horario_invalido`.
- **CAV.25** Dados dois pedidos simultâneos de conversas diferentes de B para o mesmo horário, então um cria o evento e
  o outro recebe `horario_ocupado` com 2 alternativas. Dado o horário ocupado entre `ver_horarios` e
  `marcar_avaliacao`, então `horario_ocupado`.
- **CAV.26** Dado `marcar_avaliacao` repetido pelo mesmo `wa_msg_id` (reprocesso, reentrega, nova tentativa depois de
  timeout), então o Google falso recebe sempre o mesmo `id` de evento, existe um só evento e um só `proximo_passo`
  `marcado`. Dado o Google falso devolvendo `409` para o `id`, o sistema lê o existente e devolve sucesso.
- **CAV.27** Dado o Google falso fora do ar (timeout, 503, 429), então a ferramenta devolve `agenda_indisponivel`, a IA
  falsa faz o pré-agendamento e o contato recebe resposta no mesmo pedido. Com 3 falhas seguidas, o cliente fica 10 min
  sem as ferramentas e volta sozinho. Um timeout no criar seguido do evento existente na conferência vira `marcado`, com
  um aviso à equipe e nenhuma mensagem extra ao contato.
- **CAV.28** Dado o evento criado, então o título é "Avaliação · <primeiro nome>", a descrição tem só o procedimento, o
  telefone e a marca de origem, e nenhum texto da conversa vai ao Google falso (varredura do corpo pelo texto das
  mensagens semeadas).

Todas
- **CAV.29** Dada a suíte inteira, então passa. Os `openapi-*.json` mudam só pelas rotas e campos da fatia;
  `ContratoDasRotas*Test` e o golden do prompt ficam verdes sem regravar os casos sem nicho e sem agenda; o
  `CatalogoDoIsolamentoTest` aceita as tabelas novas; a linha de base do ArchUnit e dos avisos não cresce; `agenda/`
  não depende de `atendimento/`.
- **CAV.30** Dado um usuário de B com todas as funções do cliente, quando percorre cada rota nova, então nenhuma
  resposta tem dado de A (sentinelas na retomada, no próximo passo, na conexão e na configuração da agenda de A).

## Testes exigidos
Nenhum teste fala com rede: Google, Anthropic e Evolution falsos no processo (o Google falso é um `ServidorFalso` no
loopback com token, revogação, calendarList, freeBusy e events), Postgres de Testcontainers, `Clock` fixo e `Aleatorio`
injetado. Nenhum dado real em fixture: nomes, telefones e textos são inventados.
- CAV.1 a CAV.3 → `atendimento/retomada/LacoDaRetomadaTest`: relógio andando minuto a minuto nas bordas da janela, fuso
  e feriado; reentrega do webhook.
- CAV.4 → `PalavrasDeSaidaTest` parametrizado (lista, acento, caixa, pontuação, frases longas que não casam) e
  `SemInteresseNaIaTest`.
- CAV.5 → `ElegibilidadeDaRetomadaTest`, um caso por condição da D2.
- CAV.6, CAV.7 → `TetosDaRetomadaTest` (31 conversas, `Aleatorio` nos extremos 45 e 180, `limite_do_cliente`, teto por
  contato) e `FreioDaRetomadaTest` com a Evolution falsa contando pedidos.
- CAV.8 → `ReservaDaRetomadaTest` (duas threads e `CountDownLatch`; queda simulada entre o envio e a marca; ordem
  `mensagem_enviada` antes de soltar o lock).
- CAV.9 → `RetomadaControllerTest` e o contrato da rota.
- CAV.10 → `isolamento/RetomadaEntreClientesTest` (A, B, B suspenso, A falhando).
- CAV.11 → `nicho/AplicacaoDoModeloTest`, com a config antes e depois, coluna a coluna.
- CAV.12 → `IaNaNuvemComNichoTest` mais o golden sem nicho, sem regravar.
- CAV.13 → `TransferenciaPorSaudeTest`.
- CAV.14 → `ModelosDeNichoTest` (recursos de teste malformados).
- CAV.15 a CAV.17 → `proximo/ProximoPassoTest` (reprocesso pela caixa da F3c) e `ContratoDaRespostaTest` (casos novos).
- CAV.18 a CAV.21 → `agenda/OauthDaAgendaTest` (estado de uso único, vencido, de outro cliente; escopos;
  `invalid_grant`; revogação com 500) e `CofreDeSegredosTest` (ida e volta, AAD errado, nonce nunca repetido em 10 mil
  cifras, troca de chave).
- CAV.22 → `isolamento/AgendaEntreClientesTest` (contexto de B, linha copiada como superusuário, sem contexto).
- CAV.23 → `FerramentasDaAgendaTest` (matriz das seis condições × oferecer/executar) e o golden sem agenda.
- CAV.24 → `HorariosLivresTest` (JVM em UTC e em `America/Sao_Paulo`; um fuso com horário de verão,
  `America/Asuncion`, para provar que o `ZoneId` cuida; virada de dia; horizonte).
- CAV.25 → `ConflitoNaAgendaTest` (duas threads, trava consultiva).
- CAV.26 → `IdempotenciaDoEventoTest` (o mesmo `id` em toda tentativa; `409` do falso).
- CAV.27 → `GoogleForaDoArTest` (timeout pelo `ServidorFalso` que não responde, 503, 429; freio; conferência depois do
  timeout).
- CAV.28 → `PrivacidadeDoEventoTest` (varredura do corpo enviado ao falso).
- CAV.29 → esteira (`pronto`), `ContratoDasRotas*Test`, `CatalogoDoIsolamentoTest`, `scripts/ci_avisos.py`,
  `SemRedeTest` (as URLs do Google no loopback).
- CAV.30 → `isolamento/VendeEntreClientesTest`, percorrendo o `rotas-entre-clientes.json` com as rotas novas.
- Front (Vitest): seção da retomada (validações, prévia da janela), tela Retomadas, cartão "Quer marcar", tela Agenda
  (conectar abre a `url` devolvida; faixa de desconectada).
- Casos de quebra: a retomada vence no exato instante em que o contato escreve (o lock decide e a relida cancela);
  número trocado de fuso no meio da sequência (vale o fuso atual); retomada ligada com o texto vazio (`422`); o Google
  devolve um `refresh_token` novo na renovação (grava o novo); `freeBusy` com mais de 50 intervalos; emoji no nome do
  evento; cliente vira `suspenso` com o OAuth no meio (o retorno grava; as ferramentas não são oferecidas enquanto
  suspenso).

## Verificação ponta a ponta
- Cada fatia: `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira (inclusive o job `painel`), matriz
  CA → teste no PR, revisor conferindo as garantias 2, 4, 5, 6 e 8 e a D12.
- **Homologação local** antes de cada merge, em Docker local, com dados e `.env` sintéticos e **nenhum WhatsApp real**
  (a Evolution é falsa ou local, sem aparelho):
  - VR: um cliente de teste com a retomada `[1, 3, 7]` e o relógio adiantado no ambiente de teste. Conferir a 1ª
    tentativa na janela, a parada ao responder e o "não quero".
  - VG1: um projeto do Google Cloud de **teste**, com uma conta Google de teste da equipe (nunca de cliente), conectando
    pelo Chrome e criando um evento numa agenda de teste.
  - Screenshots a 360 px da seção da retomada, da tela Retomadas, do cartão "Quer marcar" e da tela Agenda, anexados ao
    PR.

### Produção: o que muda, o que observar, como voltar
Hoje a produção tem um cliente só e nenhuma chave desta spec ligada.
- **VR.**
  - Muda: tabelas novas e o laço, que roda e não acha nada com a chave desligada.
  - Observar:
    - `flyway_schema_history` na 25 e 0 `ERROR` novo;
    - com a chave ligada só no cliente de teste e um número de teste da equipe, `retomada_envio` e os eventos;
    - **o estado do número na Evolution por 7 dias** (sinal de banimento), e a contagem diária contra o teto.
  - Voltar: desligar a chave ou a retomada do número (sem deploy, efeito na próxima volta), ou a imagem anterior (a
    `V25` só acrescenta).
- **VE.**
  - Muda: colunas e o prompt, só para números com `nicho`.
  - Observar: aplicar no número de teste e conferir os campos; um pedido real de teste com `<regras_do_nicho>` (log do
    pedido em DEBUG, sem o texto do contato); uma pergunta de saúde virando `pergunta_de_saude`.
  - Voltar: desligar a chave (o prompt volta a ser o de hoje; os textos copiados ficam, porque são da clínica).
- **VP.**
  - Observar: uma conversa de teste até o "quero marcar", o aviso com as três linhas no grupo e o número no Início.
  - Voltar: desligar a chave. A IA não recebe mais o campo, e os pré-agendamentos gravados ficam.
- **VG1.**
  - Antes: projeto e tela de consentimento no Google Cloud **publicados em produção** (em "Teste", o refresh token
    vence em 7 dias) e, se possível, verificados.
  - Observar: conectar a agenda da conta de teste, `agenda_conexao` com bytes cifrados, desligar e ver a autorização
    sumir em myaccount.google.com.
  - Voltar: desligar a chave e, se preciso, revogar pelo console do Google.
- **VG2.**
  - Observar: uma conversa de teste que marca; um evento único na agenda de teste com o fuso certo; derrubar a rede de
    saída para o Google (regra de firewall no ambiente de teste) e ver o pré-agendamento.
  - Voltar: desligar `assistente.agenda.google.marcar` (o pedido volta a ser idêntico ao de hoje), ou a imagem anterior.

## Credenciais e dependências externas
- **VR, VE, VP:** nenhuma credencial nova. Dependem dos textos da Ju (instruções, perguntas de qualificação, política de
  preço, três textos de retomada e as regras de saúde revisadas), previstos para qui 26/11.
- **VG1/VG2:**
  - um cliente OAuth "Aplicativo da Web" no projeto do Google Cloud do Deu Retorno, com a API Google Calendar ativada
    (`GOOGLE_AGENDA_CLIENT_ID` e `GOOGLE_AGENDA_CLIENT_SECRET`);
  - a tela de consentimento com o domínio `deuretorno.com.br` verificado no Search Console, a política de privacidade e
    os termos publicados, o logo e o e-mail de suporte;
  - a **verificação do Google para os escopos sensíveis** do Calendar. Leva de dias a semanas e pede vídeo de
    demonstração, então **vale começar o pedido cedo**, mesmo com o Google fora do lançamento. Até sair, a tela mostra "app não verificado" e há teto de 100 usuários;
  - `AGENDA_CHAVE_CIFRA`, gerada localmente (`openssl rand -base64 32`) e guardada no `.env` da VPS e no cofre de
    senhas do dono.

## Perguntas ao dono
Cada uma com as opções; a recomendada vem primeiro e marcada.

1. **Fatias (D1) — confirmada pelo dono em 2026-11-26 (opção a: lançar sem o Google Agenda):** (a) **VR, VE e VP para o lançamento; VG1 e VG2 (Google) na Fase 4, como decidido em 24/11 —
   recomendada**; (b) tudo antes do lançamento; (c) só a VR no lançamento.
2. ~~Quem a retomada alcança (D2)~~ **confirmada pelo dono em 2026-11-26: (a) só quem escreveu primeiro, conversa com a
   IA, última mensagem da clínica, até 30 dias; nova sequência a cada silêncio, teto de 6 por contato em 30 dias.**
3. **Texto da retomada (D3) — confirmada pelo dono em 2026-11-26 (opção a):** (a) **fixo, escrito pela clínica (padrão da Ju), sem link e sem IA — recomendada**;
   (b) fixo, com link permitido; (c) gerado pela IA a partir da conversa.
4. **Horário permitido (D3) — confirmada pelo dono em 2026-11-26 (opção a):** (a) **padrão 09:00–19:00, seg a sáb, configurável só entre 08:00 e 20:00 —
   recomendada**; (b) o horário de atendimento do número; (c) livre.
5. **"Não quero" (D4) — confirmada pelo dono em 2026-11-26 (opção a):** (a) **lista de palavras para a frase inteira mais o sinal da IA; o contato continua sendo
   atendido, só o proativo para — recomendada**; (b) só a lista de palavras; (c) bloquear o contato inteiro.
6. **Tetos contra banimento (D5) — confirmada pelo dono em 2026-11-26 (opção a):** (a) **30 retomadas por número por dia, 45 a 180 s entre elas, pausa com 3 falhas,
   dentro do limite por hora da F3 — recomendada**; (b) 50 por dia; (c) sem teto próprio (só o da F3).
7. ~~Modelo do nicho no código (D9)~~ **confirmada pelo dono em 2026-11-26: (a) arquivos versionados no repositório,
   aplicados pela equipe.**
8. ~~Copiado e herdado (D10)~~ **confirmada pelo dono em 2026-11-26: (a) instruções, base, retomadas e mensagem ao passar
   são copiadas e a clínica edita; as regras de saúde são herdadas e ninguém apaga pelo painel.**
9. ~~Dado de saúde (D12)~~ **confirmada pelo dono em 2026-11-26: (a) regras herdadas (não orienta, não pergunta histórico,
   transfere com `pergunta_de_saude`); resumo e evento só com nome, procedimento e horário; retomada sem procedimento.**
10. ~~Próximo passo (D13)~~ **confirmada pelo dono em 2026-11-26: (a) a IA coleta nome, procedimento e preferência e
    transfere com o motivo `pre_agendamento` e o resumo no grupo.**

As perguntas 11 a 16 são do Google Agenda (VG1 e VG2) e ficam **adiadas para a Fase 4 (decidir quando a VG1 começar)**;
a opção recomendada de cada uma segue como proposta.

11. ~~Cliente OAuth da agenda (D14)~~ **adiada para a Fase 4 (decidir quando a VG1 começar).** Opções: (a) **cliente
    próprio da agenda no mesmo projeto do login, escopos mínimos (`calendarlist.readonly`, `freebusy`, `events.owned`) —
    recomendada**; (b) o mesmo cliente do login; (c) um projeto do Google separado.
12. ~~Quem conecta a agenda (D14)~~ **adiada para a Fase 4 (decidir quando a VG1 começar).** Opções: (a) **só o
    responsável da conta, pelo painel — recomendada**; (b) qualquer usuário com Configurar a IA; (c) a equipe Deu
    Retorno, com a senha da clínica (não recomendado).
13. ~~Conflitos (D18)~~ **adiada para a Fase 4 (decidir quando a VG1 começar).** Opções: (a) **`freeBusy` mais
    reconferência sob trava por agenda; o caso da recepção marcando no mesmo milissegundo fica aceito — recomendada**;
    (b) reserva própria no banco antes do Google.
14. ~~Google fora do ar (D20)~~ **adiada para a Fase 4 (decidir quando a VG1 começar).** Opções: (a) **cai no
    pré-agendamento no mesmo pedido, freio de 10 min depois de 3 falhas — recomendada**; (b) a IA diz "tente mais tarde".
15. ~~O que a IA faz na agenda (D16)~~ **adiada para a Fase 4 (decidir quando a VG1 começar).** Opções: (a) **só
    oferecer e marcar; remarcar e cancelar transferem — recomendada**; (b) também remarcar e cancelar.
16. ~~Evento no Google (D12.3)~~ **adiada para a Fase 4 (decidir quando a VG1 começar).** Opções: (a) **"Avaliação ·
    <primeiro nome>", com o procedimento e o telefone na descrição — recomendada**; (b) só "Avaliação" e o telefone.
