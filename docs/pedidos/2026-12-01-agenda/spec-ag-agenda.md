# AG — Agenda do Deu Retorno (a agenda que se opera conversando)

> **Pedido do Abner em 2026-12-01 (13h19):** "gere uma spec para o Claude Code implementar uma agenda para nosso caso, que
> nos torne mais competitivos; não pense em algo meia boca, já faça algo próximo do definitivo."
>
> **Substitui** o rascunho `docs/pedidos/2026-11-28-ajustes/spec-ag-agenda-simples.md` (agenda por número, sem
> profissionais). Base de mercado: dossiê `dossie-agenda-pesquisa-de-mercado-2026-11-30.md` (cofre, `40-Produto/dossies/`).
>
> **Para o Claude Code:** este arquivo é o pedido. Gere as specs formais com `/abner:spec`, uma por entrega (AG1 a AG8), em
> `docs/specs/ag1-...md` a `ag8-...md`, uma branch e um PR cada, **nesta ordem**. Partir da `main` atualizada. Estado lido
> para escrever este pedido: `origin/main` em `8b46ed17` (PR #109, 30/11 19h57), migrações até a V41 na main e V42/V43 em
> branches abertas: **reserve a próxima migração livre no momento de cada entrega**. Onde este pedido citar classe, tabela
> ou rota existente e o código tiver mudado, vale o código: ajuste e registre na spec formal. Onde o pedido deixar uma
> escolha de implementação em aberto, escolha o que respeita as ADRs e as 10 garantias do `CLAUDE.md` e registre a decisão.
>
> **Chave geral:** tudo nasce atrás de `assistente.agenda.ativo` (desligada em produção até o Abner ligar) e da função extra
> `agenda` por cliente (desligada por padrão). Com qualquer uma desligada, o atendimento é **byte a byte** o de hoje.

## Objetivo

Hoje a IA faz pré-agendamento e a equipe confirma depois: quem escreve à noite ou no fim de semana espera até o dia
seguinte, e é aí que a clínica pequena perde o horário. Resultado esperado: o cliente que ligar a agenda tem a IA
**oferecendo horários livres de verdade e marcando, remarcando, cancelando e confirmando presença na conversa**, sem horário
duplo; a equipe vê e opera a mesma agenda no painel e **pelo grupo da equipe no WhatsApp**; horário cancelado é reocupado
pela lista de espera; faltas caem com confirmação que pede resposta. Quem não ligar continua exatamente como está.

O alvo é a clínica pequena **sem sistema de gestão** (papel, WhatsApp, Google Agenda). Não é um sistema de gestão: sem
financeiro, comissão, estoque, prontuário, pacote, marketplace nem app do cliente final.

## Princípios (valem para todas as entregas)

1. **Opcional de verdade.** Chave geral, função por cliente e liga/desliga da agenda. Desligado = golden de hoje.
2. **Uma fonte da verdade.** IA, painel e grupo usam o mesmo serviço de domínio (`agenda`), que é o único que grava.
3. **Horário duplo é impossível no banco**, não "evitado no código" (restrição de exclusão).
4. **A IA nunca inventa horário.** Só oferece o que a ferramenta devolveu e só diz "marcado" depois de a ferramenta gravar.
5. **Simples por padrão, completo quando precisa.** Quem atende sozinha configura em 3 minutos (um recurso criado
   sozinho, serviços com nome e duração). Profissionais, salas, aparelhos e pausa são opcionais e aparecem em "avançado".
6. **Dado mínimo.** O compromisso guarda nome, telefone, serviço, horário e uma observação interna. Nada de saúde: nem
   em observação, nem em aviso ao grupo, nem em mensagem ativa.
7. **Mensagem ativa com freio.** Confirmação, lembrete e oferta da lista de espera têm teto por número/dia, espaçamento
   aleatório, janela de horário e respeitam bloqueio, ignorados da IA e "sem interesse".

## Decisões

Marcadas **(Abner)** as que vieram dele; **(recomendação)** as que eu tomei para fechar o desenho e ele pode rever.

- **D1 (Abner, 29/11 e 01/12):** agenda própria, opcional por cliente, usada pela IA e à mão; IA marca de vez ou só sugere
  (opção, padrão marcar), e o mesmo vale para remarcar e cancelar; serviço com duração; por profissional e sala; calendário
  com filtro e marcação manual; lançar pela tela ou por WhatsApp; aviso no WhatsApp do dono; desenho próximo do definitivo.
- **D2 (recomendação): a agenda é do cliente, não do número.** Tabela `agenda` (nome, fuso, expediente, regras); cada
  número aponta para uma agenda. Cliente novo com a função ligada ganha uma agenda "Agenda" e todos os números apontam
  para ela (dois WhatsApp da mesma clínica marcam na mesma agenda). Mais de uma agenda (unidades) é suportado no banco e
  na API; a tela de criar a segunda agenda fica para quando houver cliente com duas unidades.
- **D3 (recomendação): tudo o que pode ser ocupado é um "recurso"** de tipo `profissional`, `sala` ou `equipamento`. Um
  serviço lista os recursos que servem para ele; para marcar, é preciso **um recurso livre de cada tipo listado**
  (ex.: "Carla ou Bia" + "Sala 1 ou Sala 2" + "Laser"). Serviço sem recurso listado usa o recurso padrão da agenda.
  A agenda nasce com um recurso `profissional` chamado como o negócio: quem atende sozinha nunca vê a palavra "recurso".
- **D4 (recomendação): tempo do serviço em três partes:** duração total; **pausa** opcional (início e tamanho dentro da
  duração: cliente ocupado, profissional livre, ex.: anestésico ou máscara agindo); **intervalo depois** (limpeza). Na
  pausa, o profissional fica livre para outro atendimento; sala e equipamento ficam ocupados o tempo todo. O intervalo é
  regra de oferta (a IA e as sugestões o respeitam), não trava de banco: a equipe pode marcar dentro dele.
- **D5 (recomendação): expediente da agenda é separado do horário de atendimento do número.** A IA responde 24 h, mas só
  marca dentro do expediente da agenda. Mesmo formato do `horario_json` (dias, faixas, feriados), validado pelo
  `HorarioComercial`. Nasce copiado do horário do número. Cada recurso pode ter expediente próprio (profissional que só
  vem terça e quinta); nulo = o da agenda.
- **D6 (recomendação): sem horário duplo por restrição de exclusão** em `agenda_ocupacao` (`btree_gist`, `tstzrange`), uma
  linha por recurso ocupado, todas na mesma transação do compromisso. **Encaixe** existe e é só da equipe: compromisso com
  `encaixe = true` fica fora da restrição, pede confirmação na tela e nunca é criado pela IA.
- **D7 (recomendação): a IA usa a agenda por ferramentas, no laço já desenhado na spec V (D16):** com a agenda ligada para
  o número, `IaNaNuvem` troca o `tool_choice` forçado por `{"type": "any"}`, com no máximo **4 voltas de ferramenta** por
  pedido, e a última chamada precisa ser `decidir`. Sem agenda, o pedido é o de hoje (golden). Só ferramentas habilitadas
  executam (garantia 5), reconferidas no ponto que executa.
- **D8 (recomendação): modos da IA por agenda:** `marca` (padrão), `sugere` e `desligada`. Em `sugere`, a IA cria o
  compromisso como **pendente** (segura o horário por um prazo), a equipe aprova com um toque (painel ou grupo) e a IA
  avisa o contato. Remarcar e cancelar seguem o mesmo modo. Contato com N faltas registradas (padrão 2) cai em `sugere`
  mesmo com a agenda em `marca`.
- **D9 (recomendação): regras da agenda são uma camada publicada**, no mesmo mecanismo de versões da spec I (visível e
  editável em Administração › IA, como o Abner pediu para todas as camadas). O bloco `<regras_da_agenda>` entra no `system`
  logo depois das regras fixas, **só** com a agenda ligada, sem `cache_control` próprio (nicho, instruções e base já usam
  3 das 4 marcas de cache que a API aceita; o bloco fica dentro do prefixo cacheado pela marca seguinte).
- **D10 (recomendação): a equipe opera pelo grupo interno do número**, não por um número central do Deu Retorno. O grupo
  já existe (`grupo_interno_jid`), já recebe os avisos e quem está nele já é da equipe: não precisa de cadastro de
  telefones autorizados, de número extra nem de roteamento entre clientes. Mensagem do grupo que **começa com a palavra
  "agenda"** é comando; o resto do grupo continua ignorado. *Alternativa descartada por ora:* número central (mais uma
  conexão para manter e risco de bloqueio concentrado). Se o Abner preferir o central, só a AG7 muda.
- **D11 (recomendação): confirmação que pede resposta ligada por padrão; lembrete no dia desligado por padrão.** Teto de
  40 mensagens ativas da agenda por número/dia (`assistente.agenda.envios.teto-por-numero-dia`), espaçamento aleatório de
  45 a 180 s (o da retomada), só entre 08:00 e 20:00 no fuso da agenda. Na Evolution isso é mensagem ativa: o risco de
  bloqueio fica registrado no termo; quando a API oficial entrar, vira modelo de utilidade.
- **D12 (recomendação): calendário em grade própria no Angular**, sem biblioteca paga (a visão por coluna de recurso é
  paga no FullCalendar e no Schedule-X). Sem arrastar nesta versão: mover é por diálogo.
- **D13 (recomendação): o `proximo_passo` continua vivo.** Marcação pela IA grava `proximo_passo` com `situacao =
  'marcado'` e `inicio` (estado previsto desde a V16), cancelamento atualiza para `cancelado`; indicadores e relatórios
  que leem o próximo passo continuam certos. Em `sugere`, grava `pre_agendado` como hoje.
- **D14 (recomendação): retenção.** Compromisso some 365 dias depois do horário (`assistente.agenda.retencao-dias`), na
  rotina de `Retencao`. Na exclusão do titular (conversa apagada), os compromissos dele ficam sem nome e sem telefone
  ("(apagado)"), mantendo só o horário ocupado e o serviço para os indicadores.
- **D15 (recomendação): Google Agenda fica fora desta spec** (espelho e bloqueio, spec própria depois; exige a
  verificação de escopo sensível do Google). O desenho não fecha a porta: `agenda_bloqueio` aceita origem externa.

## Modelo de dados

Uma migração por entrega que precisar, com `tenant_id`, política `isolamento_por_cliente` e chaves compostas como nas
tabelas recentes (V16, V37). Tipos e limites abaixo são o contrato; nomes de índice ficam a critério.

```
agenda            id, nome (1–60), fuso, expediente_json, ativa bool (false),
                  modo_ia ('marca'|'sugere'|'desligada', padrão 'marca'),
                  antecedencia_min (padrão 120, 0–10080), horizonte_dias (padrão 30, 1–90),
                  passo_min (padrão 30; 5,10,15,20,30,60), ofertas (padrão 3, 1–4),
                  max_futuros_por_contato (padrão 3, 1–10),
                  ia_altera_ate_horas (padrão 2: a IA remarca/cancela até 2 h antes; depois transfere),
                  distribuicao ('equilibrio'|'prioridade', padrão 'equilibrio'),
                  sugerir_apos_faltas (padrão 2, nulo = nunca), pendente_validade_min (padrão 720),
                  confirmacao_ativa bool (true), confirmacao_hora (padrão '17:00', véspera),
                  lembrete_min_antes (nulo = desligado; 30–1440), lista_de_espera bool (true),
                  texto_confirmacao, texto_lembrete (nulos = padrão do código), criado_em, atualizado_em
agenda_numero     numero_id (PK com tenant), agenda_id            -- ON DELETE CASCADE dos dois lados
agenda_recurso    id, agenda_id, tipo ('profissional'|'sala'|'equipamento'), nome (1–60),
                  expediente_json (nulo = da agenda), ordem int, ativo bool
agenda_servico    id, agenda_id, nome (1–80), duracao_min (5–480), pausa_inicio_min, pausa_min
                  (os dois ou nenhum; pausa inteira dentro da duração, com pelo menos 5 min antes e depois),
                  intervalo_depois_min (0–120), ia_pode_marcar bool (true), nota_para_ia (0–200), ativo bool
agenda_servico_recurso   servico_id, recurso_id (PK)
agenda_compromisso id, agenda_id, servico_id (nulo = compromisso livre), titulo (0–80, obrigatório sem serviço),
                  conversa_id (nulo; ON DELETE SET NULL (conversa_id)), contato_nome (1–120), contato_telefone (nulo),
                  inicio, fim timestamptz, situacao ('pendente'|'marcado'|'confirmado'|'atendido'|'faltou'|'cancelado'),
                  origem ('ia'|'painel'|'grupo'), encaixe bool, observacao (0–300), pendente_ate,
                  wa_msg_id (nulo), criado_por, criado_em, atualizado_em
                  índice único parcial (tenant_id, conversa_id, wa_msg_id) WHERE wa_msg_id IS NOT NULL  -- idempotência da IA
agenda_ocupacao   id, compromisso_id (CASCADE), recurso_id, periodo tstzrange '[)', encaixe bool
                  EXCLUDE USING gist (tenant_id WITH =, recurso_id WITH =, periodo WITH &&) WHERE (NOT encaixe)
agenda_bloqueio   id, agenda_id, recurso_id (nulo = agenda inteira), periodo tstzrange, motivo (0–80),
                  origem ('painel'|'grupo'|'externa'), criado_por, criado_em
agenda_evento     só inclusão: id, compromisso_id, tipo ('criado'|'aprovado'|'remarcado'|'cancelado'|'confirmado'|
                  'atendido'|'faltou'|'expirado'|'confirmacao_pedida'|'lembrete_enviado'|'oferta_da_espera'),
                  origem ('ia'|'painel'|'grupo'|'sistema'), de_inicio, para_inicio, por, em
agenda_espera     id, agenda_id, conversa_id (CASCADE), servico_id, recurso_id (nulo),
                  preferencia_json ({"dias":["seg",..],"periodos":["manha","tarde","noite"]}), valido_ate date,
                  situacao ('ativa'|'ofertada'|'atendida'|'expirada'|'saiu'), ofertado_inicio, ofertado_ate, criado_em
agenda_envio      id, numero_id, compromisso_id (nulo), espera_id (nulo), tipo ('confirmacao'|'lembrete'|
                  'oferta_da_espera'|'aprovado'|'aviso_da_equipe'), referencia_inicio, reservada_em, enviada_em,
                  wa_msg_id; UNIQUE (tenant_id, compromisso_id, tipo, referencia_inicio)
```

Regras do modelo:
- **Ocupações existem só para `pendente`, `marcado`, `confirmado`, `atendido` e `faltou`.** Cancelar ou expirar apaga as
  ocupações na mesma transação e mantém o compromisso (histórico). Remarcar troca as ocupações na mesma transação.
- **Pausa:** o recurso `profissional` ganha duas ocupações (antes e depois da pausa); `sala` e `equipamento`, uma só.
- **`btree_gist`:** a primeira migração faz `CREATE EXTENSION IF NOT EXISTS btree_gist`. No PostgreSQL 16 a extensão é
  confiável: o **dono do banco** cria sem ser superusuário (conferido em 01/12 num PostgreSQL 16 local, junto com a
  restrição, o encaixe, o `ON DELETE SET NULL (conversa_id)` e 50 inserções simultâneas com 1 vencedora). Se o papel
  dono do schema não for dono do banco em produção, a AG1 documenta em `deploy/vps/README.md` o comando para rodar uma
  vez como superusuário nos dois bancos antes do deploy. Sem a extensão, a migração falha com mensagem clara.
- **Fuso:** tudo em `timestamptz`; conversão para o fuso da agenda só na borda (cálculo de dias, textos, telas).
- **Pendente vencido** (`pendente_ate` no passado) é expirado por tarefa periódica (60 s): apaga ocupações, grava
  `expirado`, avisa a equipe e o contato recebe a transferência padrão de pré-agendamento.

## O motor de horários (vale para IA, painel e grupo)

`horariosLivres(agenda, servico, de, ate, recursoPreferido?, periodo?, quantidade)`:

1. Candidatos: inícios na grade de `passo_min`, dentro do expediente da agenda no fuso dela, fora de feriados, a partir
   de `agora + antecedencia_min` e até `hoje + horizonte_dias`. O atendimento inteiro (duração total) cabe no expediente.
2. Para cada candidato e cada **tipo** de recurso exigido pelo serviço, existe pelo menos um recurso ativo daquele tipo
   que: está no próprio expediente; não tem bloqueio no período; não tem ocupação que se sobreponha às partes que o
   ocupam (D4); e tem o `intervalo_depois_min` livre depois do fim (do próprio serviço e do compromisso anterior).
3. **Escolha do recurso** quando o contato não pede um: `equilibrio` = o profissional com menos minutos marcados naquele
   dia; `prioridade` = menor `ordem`. Sala e equipamento: menor `ordem` livre.
4. **Oferta inteligente** (ordem das opções devolvidas): primeiro os inícios que **encostam** em outro compromisso do
   recurso ou no começo/fim de uma faixa do expediente (não abrem buraco menor que a menor duração de serviço ativo);
   depois os demais; em cada grupo, o mais cedo primeiro. Respeita `periodo` (manhã até 12:00, tarde 12:00–18:00, noite
   depois das 18:00) e `recursoPreferido`. No máximo 2 opções no mesmo dia, salvo quando o pedido é de um dia só.
5. Devolve até `quantidade` opções, cada uma com início, fim, recursos escolhidos e o texto pronto em português
   ("quinta, 12/12, às 15:00, com a Carla"). **O dia da semana sempre vem do servidor.**

`marcar`, `remarcar`, `cancelar`, `aprovar`, `confirmar`, `marcarFalta`, `marcarAtendido`, `bloquear`: uma transação cada,
gravando compromisso, ocupações e `agenda_evento`. Violação da restrição de exclusão vira o erro de domínio
`horario_ocupado` com novas opções. Limites: `max_futuros_por_contato`; nunca no passado; serviço e recurso da mesma agenda.

---

## Entregas

### AG1 — Banco e motor
- Módulo novo `agenda` (estrutura da ADR-001); `atendimento` depende dele por interface, nunca o contrário.
- Migração com todas as tabelas acima (as de espera e envio já entram aqui para não espalhar o schema em 4 migrações).
- Motor de horários e operações; função extra `agenda` em `FuncoesExtras` (liga, padrão desligada, rótulo "Agenda");
  funções de painel novas no `CatalogoDePermissoes`: `agenda` (ver/editar) e reuso de `cliente_config` para configurar;
  perfis: Recepção e Gestão ganham `agenda` editar.
- Ao ligar a função para um cliente: cria a agenda padrão, o recurso padrão e aponta os números (idempotente).
- Tarefa periódica do pendente vencido. Retenção e anonimização (D14) em `Retencao` e na exclusão do titular.
- **Critérios:**
  - **CAG1.1** 50 tentativas simultâneas de marcar o mesmo recurso no mesmo horário: exatamente uma grava; as outras
    recebem `horario_ocupado`.
  - **CAG1.2** Serviço com pausa: durante a pausa o mesmo profissional aceita outro compromisso; a sala não.
  - **CAG1.3** Serviço que exige profissional e sala só é oferecido quando há um de cada livre; a oferta nunca inclui
    horário fora do expediente da agenda ou do recurso, em feriado, em bloqueio, antes da antecedência ou além do horizonte.
  - **CAG1.4** Oferta inteligente: com 09:00–10:00 ocupado e serviço de 60 min, a primeira opção do dia é 10:00, não 11:30.
  - **CAG1.5** Encaixe da equipe grava em cima de outro compromisso; sem `encaixe`, o banco recusa.
  - **CAG1.6** Cancelar libera o horário na mesma transação; remarcar nunca deixa os dois horários ocupados nem nenhum.
  - **CAG1.7** Um cliente não lê nem grava agenda de outro (RLS em todas as tabelas novas; teste por tabela).
  - **CAG1.8** Virada de dia e fuso: agenda em `America/Manaus` com servidor em `America/Sao_Paulo` calcula os dias certos.
  - **CAG1.9** Pendente vencido expira, libera o horário e registra `expirado`.
  - **CAG1.10** Com a função desligada, nenhuma tabela da agenda é lida no caminho do atendimento.
- **Testes:** integração com PostgreSQL (motor, concorrência, RLS, fuso, expiração); unidade para a oferta inteligente
  com tabela de casos; ArchUnit sem violação nova.

### AG2 — Configurar a agenda no painel do cliente
- Rota `cliente/agenda/configurar` (menu Agenda só aparece com a função ligada). Primeira vez: assistente em 4 passos,
  no padrão do "Configurar a IA por etapas" (G2):
  1. **Quem atende:** "Só eu" (mantém o recurso padrão) ou "Mais de um profissional" (lista de nomes); opcional
     "Temos salas ou aparelhos que limitam os horários" (lista com tipo).
  2. **Serviços:** nome e duração; em "avançado": pausa, intervalo depois, quem faz, sala/aparelho, "a IA pode marcar
     este serviço" e nota para a IA. Botão **"Sugerir a partir da base da IA"**: uma chamada ao modelo lê a seção
     "Serviços e preços" (`SecoesDaBase`) e propõe nomes; a pessoa confirma e informa as durações (nunca grava sozinho).
  3. **Horários:** expediente da agenda (começa igual ao horário do número) e, se houver mais de um profissional,
     expediente por profissional. Mesmo componente de horário já usado no número.
  4. **Como a IA age:** marca sozinha / só sugere / não usa a agenda; antecedência mínima; até quantos dias à frente;
     quantas opções oferecer; confirmação na véspera (sim/não e hora); lembrete no dia (desligado, 1 h, 2 h, 3 h);
     lista de espera (sim/não). Fecha com **"Ligar a agenda"**, que só habilita com 1 serviço ativo e expediente não vazio.
- Depois da primeira vez: a mesma tela em abas (Serviços, Quem atende, Horários, IA e avisos), com liga/desliga no topo e
  o aviso: "Com a agenda ligada, marque aqui também o que combinar por telefone, para a IA não oferecer horário ocupado."
- Desativar serviço ou recurso com compromissos futuros: avisa quantos são e mantém os compromissos.
- API REST sob `/api/agenda/...` (contrato em `docs/contrato/openapi-atendimento.json`, golden por rota).
- **Critérios:** **CAG2.1** quem atende sozinha liga a agenda informando só serviços e durações (3 telas, nenhuma menção a
  "recurso"). **CAG2.2** validações do modelo aparecem em português junto do campo (pausa fora da duração, faixa
  invertida). **CAG2.3** Recepção opera a agenda mas não vê "Configurar"; Gestão e responsável veem. **CAG2.4** sem a
  função, a rota responde 404 e o menu não aparece. **CAG2.5** 360 px sem rolagem horizontal. **CAG2.6** a sugestão a
  partir da base nunca grava sem confirmação e registra o custo em `uso`.
- **Testes:** specs do Angular por passo; contrato e golden das rotas; integração da barreira de permissão.

### AG3 — Calendário no painel do cliente
- Rota `cliente/agenda` com três visões: **Dia** (padrão; uma coluna por profissional, alternável para salas/aparelhos),
  **Semana** (um recurso por vez) e **Lista** (ordem de horário; é a visão padrão em telas menores que 640 px e a
  alternativa acessível das grades). Filtro por recurso; "hoje", setas e seletor de data; linha do "agora".
- Cartão do compromisso: hora, nome, serviço, profissional; marca visual de origem (IA, painel, grupo) e de situação
  (pendente, confirmado, faltou), nunca só por cor. Atualiza ao voltar o foco e a cada 60 s.
- **Marcar à mão:** toque num horário vazio ou botão "Marcar". Contato (busca nas conversas por nome ou telefone, ou
  nome e telefone novos), serviço (ou compromisso livre com título e duração), quem atende (ou "qualquer"), horário
  (sugestões do motor + horário livre digitado), observação com o aviso "não escreva assunto de saúde". Conflito mostra
  o que conflita e oferece **"Encaixar mesmo assim"** com confirmação.
- **Ações no compromisso:** aprovar pendente, confirmar presença, marcar atendido, marcar falta, mover (novo horário pelo
  motor), cancelar (com opção "avisar o contato", que manda uma mensagem padrão pela conversa), abrir a conversa.
- **Bloquear:** dia inteiro, intervalo, para a agenda ou para um recurso; avisa se há compromissos no período.
- **Na conversa** (`cliente/conversas/:id`): cartão "Horários" com os próximos compromissos do contato e o botão "Marcar".
- **Início:** com a agenda ligada, "Hoje na agenda" (total, confirmados, sem confirmação), "Pendentes de aprovação" e
  "Marcados pela IA nos últimos 7 dias".
- **Critérios:** **CAG3.1** marcar, mover, cancelar e bloquear pelo painel refletem no motor na hora (a IA deixa de
  oferecer o horário). **CAG3.2** mover para horário ocupado é recusado com a mensagem do conflito; encaixe exige a
  confirmação. **CAG3.3** em 360 px a visão Lista faz tudo o que a grade faz. **CAG3.4** teclado e leitor de tela chegam
  a todo compromisso e a toda ação (Lista). **CAG3.5** o cartão da conversa mostra só os compromissos daquela conversa.
  **CAG3.6** dia com 60 compromissos em 6 colunas abre em menos de 1 s com dados locais do teste.
- **Testes:** specs do Angular (grade, lista, diálogos, 360 px, acessibilidade); integração das rotas.

### AG4 — A IA marcando
- **Ferramentas** (só no provedor `nuvem`, só quando valem: chave geral, função do cliente, agenda ativa, número
  apontando para ela, `modo_ia` diferente de `desligada`, perfil ATENDIMENTO; reconferidas na execução):
  - `agenda_horarios {servico_id, recurso_id?, a_partir_de?, periodo?}` → até `ofertas` opções com texto pronto;
  - `agenda_marcar {servico_id, inicio, recurso_id?, nome}`;
  - `agenda_remarcar {compromisso_id, novo_inicio, recurso_id?}`;
  - `agenda_cancelar {compromisso_id}`;
  - `agenda_confirmar {compromisso_id}` (presença; usada na AG5, já entra aqui).
  Cada uma devolve `{ok, ...}` ou `{erro, alternativas?}`; `marcar`/`remarcar` só aceitam início que o motor considera
  livre **agora** (não confiam na oferta anterior) e devolvem o texto de confirmação pronto. A IA só mexe em compromisso
  **da própria conversa**; fora do prazo `ia_altera_ate_horas`, a ferramenta devolve `fora_do_prazo` e a IA transfere.
- **Laço** (D7): `tool_choice any`, 4 voltas de ferramenta no máximo, a última é `decidir`; quinta volta, texto solto ou
  ferramenta desconhecida = fora do contrato (o `erro_ia` de hoje). Cada chamada grava `uso`; o prazo total do pedido
  vale para o laço inteiro. Conferir na documentação atual da API da Anthropic o formato de `tool_result` e do
  `tool_choice` antes de implementar.
- **Contexto:** bloco `<agenda>` no conteúdo do usuário (depois de `<contexto>`, escapado como o resto): calendário dos
  próximos 14 dias com data e dia da semana; serviços ativos que a IA pode marcar (id, nome, duração, quem faz, nota);
  compromissos futuros **deste contato** (id, serviço, quando, com quem, situação); modo (`marca`/`sugere`) e o prazo de
  alteração. Nada de outros contatos. Bloco `<regras_da_agenda>` no `system` (D9), semente da versão 1:
  só oferecer horário devolvido por `agenda_horarios`; oferecer as opções e deixar a pessoa escolher; pedir o nome se não
  souber; só dizer que marcou depois de `agenda_marcar` devolver `ok`, usando o texto devolvido; se a pessoa pedir dia e
  hora exatos e estiverem livres, marcar direto; sem horário que sirva, oferecer a lista de espera (AG6) ou transferir
  como pré-agendamento; serviço que a IA não pode marcar segue o pré-agendamento de hoje; nunca falar de saúde para
  escolher serviço; em `sugere`, dizer que o horário ficou reservado e que a equipe confirma.
- **Modo `sugere` e faltosos (D8):** `agenda_marcar` grava `pendente` com `pendente_ate` e devolve
  `{ok, aguardando_equipe: true}`. Aprovação pela equipe manda ao contato a mensagem padrão "Confirmado: ..." (tipo
  `aprovado` em `agenda_envio`, dentro do teto).
- **Sombra:** as ferramentas de leitura funcionam; as de escrita devolvem `{ok, simulado: true}` e nada gravam.
- **Idempotência e queda:** `wa_msg_id` da última mensagem do contato no pedido vai no compromisso; pedido reprocessado
  devolve o compromisso já criado em vez de marcar outro. Se o processo cair depois de gravar e antes de enviar a
  resposta, a recuperação na subida manda a confirmação padrão do compromisso (mesmo caminho da recuperação do
  `proximo_passo_json`).
- **Avisos ao grupo interno, sem transferir:** "📅 Marcado pela IA: <serviço> · <dia e hora> · <quem atende> · <nome>",
  e os equivalentes de remarcado, cancelado e "⏳ Aguardando aprovação". Nunca a fala do contato.
- **Próximo passo** (D13) e evento na linha do tempo da conversa no painel.
- **Critérios:**
  - **CAG4.1** Agenda desligada (qualquer um dos níveis): `system`, mensagens, `tools` e `tool_choice` idênticos aos de
    hoje (golden) e nenhuma leitura das tabelas da agenda.
  - **CAG4.2** Contato pede horário às 23h de sábado: a IA consulta, oferece até `ofertas` opções reais, a pessoa
    escolhe, a IA marca e confirma com dia da semana, data, hora e profissional corretos.
  - **CAG4.3** "Quero amanhã às 15h" com 15h livre: marca na mesma resposta; ocupado: oferece alternativas.
  - **CAG4.4** Dois contatos escolhem o mesmo horário ao mesmo tempo: um marca, o outro recebe novas opções; nenhum
    recebe confirmação falsa.
  - **CAG4.5** A IA não remarca nem cancela compromisso de outra conversa, mesmo recebendo o id.
  - **CAG4.6** Modo `sugere`: compromisso pendente, horário seguro, equipe avisada, contato informado de que a equipe
    confirma; aprovado, o contato recebe a confirmação; vencido, o horário volta.
  - **CAG4.7** Contato com 2 faltas cai em `sugere` com a agenda em `marca`.
  - **CAG4.8** Sombra nunca cria, altera nem cancela compromisso.
  - **CAG4.9** O mesmo pedido processado duas vezes gera um compromisso e um aviso.
  - **CAG4.10** Queda entre gravar e responder: na subida o contato recebe a confirmação uma única vez.
  - **CAG4.11** Quinta volta de ferramenta ou ferramenta fora da lista: fora do contrato, nada gravado além do que já
    tinha sido confirmado por ferramenta.
  - **CAG4.12** Nenhum aviso ao grupo e nenhum log leva texto do contato nem observação.
- **Testes:** atendimento com a IA simulada (roteiros de ferramentas), golden do caminho desligado, concorrência,
  recuperação na subida, contrato das ferramentas.

### AG5 — Confirmação, lembrete e faltas
- **Confirmação na véspera** (`confirmacao_hora`, no fuso da agenda; compromisso marcado com menos de 24 h de
  antecedência não recebe): "Oi, {nome}! Confirmando seu horário de {servico} {dia}, às {hora}{, com profissional}. Pode
  confirmar respondendo *sim*? Se precisar mudar, é só falar aqui." A resposta cai no fluxo normal: a IA vê no `<agenda>`
  que a confirmação foi pedida e chama `agenda_confirmar`, `agenda_remarcar` ou `agenda_cancelar`.
- **Lembrete no dia** (opcional): "Lembrete: seu horário de {servico} é hoje às {hora}. Até já!"
- Textos editáveis pelo cliente em "IA e avisos", com as variáveis obrigatórias `{dia}` e `{hora}` e limite de 300
  caracteres; variáveis só de nome, serviço, dia, hora, profissional e nome do negócio.
- **Freios** (D11): teto por número/dia, espaçamento, janela 08:00–20:00, reserva em `agenda_envio` antes do envio
  (idempotência), envio sob o lock da conversa com `mensagem_enviada` gravada (garantia 8). Não envia para contato
  bloqueado, ignorado da IA, marcado "sem interesse" ou sem telefone; compromisso sem conversa cria a conversa no envio.
  Teto atingido: o que ficou sem enviar vai para o aviso da equipe.
- **Sem confirmação:** às 08:30 do dia, aviso no grupo interno com a lista de quem não confirmou (nome, hora, serviço).
  Nunca cancela sozinho.
- **Faltas:** marcar falta no painel ou no grupo; contador por conversa (dos últimos 12 meses) aparece no cartão do
  compromisso e alimenta o D8. Relatório simples em Agenda › Faltas (período, total, taxa, por serviço).
- **Critérios:** **CAG5.1** cada compromisso recebe no máximo uma confirmação e um lembrete, mesmo com reinício no meio.
  **CAG5.2** "sim" confirma; "não posso, tem sexta?" remarca na conversa. **CAG5.3** teto e janela respeitados sob carga
  (100 compromissos no dia seguinte, teto 40: 40 saem, 60 vão para o aviso). **CAG5.4** nenhum envio a bloqueado,
  ignorado ou "sem interesse". **CAG5.5** compromisso cancelado ou remarcado depois da reserva não recebe mensagem do
  horário antigo. **CAG5.6** aviso de "sem confirmação" sai uma vez por dia por número.
- **Testes:** integração com relógio injetado (`Clock`), concorrência do envio, IA simulada para as respostas.

### AG6 — Lista de espera que reocupa o horário
- Ferramenta `agenda_lista_de_espera {servico_id, recurso_id?, dias?, periodos?}` (entra na lista quando
  `lista_de_espera` está ligada); a equipe também inclui pelo painel (Agenda › Lista de espera) e pelo grupo.
- Quando um horário é liberado (cancelamento, remarcação, expiração, bloqueio removido) dentro de `agora + 2 h` até o
  horizonte: procura entradas `ativa` cujo serviço cabe no vão e cuja preferência combina, na ordem de chegada, e
  **oferece a uma pessoa por vez**: segura o horário como `pendente` por 30 min (`assistente.agenda.espera.prazo-min`) e
  manda "Abriu um horário de {servico} {dia}, às {hora}. Quer que eu marque para você?". "Sim" → `agenda_marcar` troca o
  pendente por marcado; "não" ou silêncio → libera e oferece à próxima. Dentro dos freios da AG5.
- Entrada vence em `valido_ate` (padrão 30 dias) ou quando a pessoa marca o serviço por outro caminho.
- **Critérios:** **CAG6.1** horário liberado é oferecido só a quem a preferência atende. **CAG6.2** nunca duas ofertas
  simultâneas do mesmo horário. **CAG6.3** sem resposta no prazo, passa à próxima e o horário não fica preso.
  **CAG6.4** quem aceitou depois que outro já marcou recebe alternativas, não confirmação falsa. **CAG6.5** indicador
  "horários recuperados pela lista de espera" conta só os que viraram marcado.
- **Testes:** integração com relógio injetado; IA simulada.

### AG7 — A equipe pelo WhatsApp: comandos no grupo, resumo e avisos
- **Comandos no grupo interno** (D10): mensagem de texto no `grupo_interno_jid` do número, de qualquer participante que
  não seja o próprio número, que comece com "agenda" (sem diferença de maiúsculas e acentos). Ex.: "agenda marca a Ana
  amanhã 15h limpeza de pele com a Carla", "agenda como está quinta?", "agenda cancela a Bia das 10h", "agenda bloqueia
  sexta à tarde, Carla de folga", "agenda aprova a Júlia", "agenda a Marina faltou".
  - Um laço próprio (`AgendaPeloGrupo`), mesmo modelo, ferramentas da equipe: `agenda_do_dia`, `agenda_horarios`,
    `agenda_marcar` (com nome e telefone opcionais, qualquer contato), `agenda_remarcar`, `agenda_cancelar`,
    `agenda_aprovar`, `agenda_bloquear`, `agenda_situacao` (atendido/falta), `agenda_lista_de_espera`. Máximo 5 voltas.
  - Resposta curta no grupo, citando a mensagem, com o que foi feito ("✅ Marcado: Ana · qui 12/12 15:00 · limpeza de
    pele · Carla"). Pedido ambíguo (duas Anas, sem serviço) → pergunta; a resposta da pessoa precisa citar a pergunta ou
    começar com "agenda".
  - O grupo continua sem linha em `conversa`; o comando fica numa tabela própria (`agenda_comando`: grupo, `wa_msg_id`
    único, desfecho, sem o texto), no desenho de `atendimento_comando`. Limite de 60 comandos por hora por grupo. `uso`
    com tipo `agenda_comando`. Cliente suspenso: não responde. Áudio, imagem e encaminhadas: fora desta entrega.
  - O resto das mensagens do grupo segue ignorado, sem leitura do texto além do prefixo.
- **Resumo da manhã** no grupo (hora configurável, padrão 07:30, só em dia com expediente): agenda do dia por
  profissional, quem ainda não confirmou, pendentes de aprovação, horários livres relevantes.
- **Avisos na hora** (cada um com liga/desliga em "IA e avisos"): marcado, remarcado e cancelado pela IA; pendente
  aguardando aprovação; lista de espera reocupou um horário.
- **Aviso no WhatsApp do dono** (pedido do Abner): até 3 telefones que recebem, no privado, o resumo da manhã e os
  avisos escolhidos. Esses telefones entram automaticamente nos **ignorados da IA** do número (para o dono não ser
  atendido pela IA ao responder) e isso é dito na tela.
- **Grupo pelo painel do cliente:** em "IA e avisos", o responsável escolhe o grupo da equipe entre os grupos de que o
  número participa (hoje só a equipe do Deu Retorno define o grupo interno), com o passo a passo "crie um grupo com o
  número da clínica e quem cuida da agenda".
- **Critérios:** **CAG7.1** mensagem do grupo sem o prefixo não gera chamada ao modelo, resposta nem registro do texto.
  **CAG7.2** os exemplos acima funcionam e respondem com o resultado real. **CAG7.3** o mesmo `wa_msg_id` nunca executa
  duas vezes. **CAG7.4** mensagem do próprio número no grupo é ignorada (sem laço de eco). **CAG7.5** grupo de um
  cliente só opera a agenda daquele cliente e daquele número. **CAG7.6** telefone avisado no privado não recebe resposta
  da IA. **CAG7.7** resumo sai uma vez por dia, só com expediente, e não leva observação.
- **Testes:** webhook de grupo (prefixo, eco, idempotência), laço com IA simulada, isolamento, relógio injetado.

### AG8 — Equipe do Deu Retorno e indicadores
- **Acessos do cliente:** função `agenda` no catálogo (liga com motivo, como o envio em massa).
- **Ficha do cliente:** situação da agenda (ligada, modo, serviços, recursos), indicadores do período e atalho para o
  "ver como" na agenda (edição com a confirmação que o "ver como" já exige).
- **Indicadores** (painel do cliente em Indicadores e ficha na equipe): marcados (IA, painel, grupo); **marcados pela IA
  fora do horário de atendimento** (noite, fim de semana, feriado) em número e percentual: é o argumento de venda;
  remarcados e cancelados; taxa de confirmação; faltas e taxa; horários recuperados pela lista de espera; ocupação
  (minutos marcados / minutos de expediente, por profissional). Entram no relatório mensal do cliente (spec R).
- **Técnico:** logs da agenda na ficha (O6) e as métricas de uso do laço (voltas por pedido, custo por marcação).
- **Critérios:** **CAG8.1** desligar a função com a agenda em uso: a IA volta ao pré-agendamento na hora, os dados ficam
  e os envios ativos param. **CAG8.2** indicadores batem com `agenda_evento` num cenário fixo. **CAG8.3** a equipe só
  vê a agenda de um cliente pelo acesso explícito, registrado na auditoria dele (garantia 10).
- **Testes:** integração dos indicadores com cenário sintético; golden das rotas; barreira da camada da equipe.

---

## Fora do escopo (desta spec inteira)

- Google Agenda (espelho e bloqueio), Trinks, Clinicorp ou qualquer integração externa.
- Sinal, Pix, cartão, política de cancelamento com cobrança.
- Pacote de sessões, recorrência de compromisso, retorno por ciclo do serviço (V2, item 3).
- Página pública de agendamento, link de reserva, app do cliente final.
- Preço e duração diferentes por profissional; agendamento em grupo; formulário, anamnese ou termo antes do atendimento.
- Arrastar no calendário; impressão da agenda; exportação.
- Tela para criar a segunda agenda (unidades) e mover números entre agendas.
- Áudio e imagem nos comandos do grupo.
- Financeiro, comissão, estoque, prontuário.

## Riscos (o que pode dar errado)

1. **Tamanho.** São 8 PRs e é a maior frente desde a fundação multi-cliente. Concorre com as pendências do lançamento
   (teste ponta a ponta, backup, política de privacidade). Recomendação: não segurar o lançamento por causa da agenda;
   as entregas AG1 a AG4 já formam um produto vendável ("a IA marca sozinha"), AG5 a AG8 entram em seguida.
2. **Custo e tempo de resposta da IA:** uma marcação usa 2 a 4 chamadas no lugar de 1. O `system` é cacheado, mas a
   AG8 mede o custo por marcação para conferir a margem no plano de R$ 297.
3. **Mensagem ativa na Evolution** (confirmação, lembrete, lista de espera): risco de bloqueio do número. Freios da AG5
   e teto conservador; o termo de risco precisa citar esses envios.
4. **IA marcando errado** (serviço trocado, dia errado): mitigado por dia da semana vindo do servidor, confirmação com
   o texto devolvido pela ferramenta, aviso ao grupo a cada marcação e modo `sugere` para quem preferir começar assim.
5. **Extensão `btree_gist`:** se o papel das migrações não for dono do banco em produção, a migração da AG1 falha na
   subida. Conferir antes do merge; se for o caso, passo manual do dono antes do deploy.
6. **Dado sensível por tabela:** nome de serviço de estética pode sugerir condição de saúde. A política de privacidade
   precisa listar os compromissos; a observação tem aviso e não vai a aviso, log nem prompt.
7. **Agenda desatualizada:** se a equipe marcar por fora e não lançar, a IA oferece horário ocupado. Mitigação: aviso
   fixo na tela, lançamento pelo grupo em uma frase, resumo da manhã para conferência e modo `sugere`.

## Pendências fora do código (dono)

- **Preço:** a agenda entra no plano de R$ 297 ou é adicional (a Trinks cobra R$ 199+ só pela IA que agenda)? A função
  por cliente permite as duas coisas; decidir antes de a Ju oferecer.
- **Política de privacidade e termo de risco:** incluir compromissos, mensagens de confirmação/lembrete e o grupo.
- **Banco de produção:** `CREATE EXTENSION btree_gist` nos dois bancos, se a AG1 indicar que o papel dono não consegue.
- **Roteiro da Ju:** perguntar onde fica a agenda da clínica; oferecer a agenda a quem usa papel, WhatsApp ou Google
  Agenda; criar o grupo da equipe na implantação.
- **Página de venda de estética:** só prometer "a IA marca sozinha" depois da AG4 em produção com um cliente real.
- **Confirmar ou rever:** D10 (grupo, não número central), D11 (confirmação ligada por padrão), D14 (365 dias).

## Verificação ponta a ponta (depois de cada entrega, na conta de demonstração)

- **AG1–AG3:** ligar a função, passar o assistente como "só eu" com 2 serviços, marcar, mover, encaixar, bloquear e
  cancelar pelo painel no celular (360 px) e no computador.
- **AG4:** pelo celular, à noite: pedir horário, escolher, receber a confirmação; pedir para remarcar; cancelar; repetir
  em `sugere`; conferir o painel, o aviso no grupo e o próximo passo; desligar a agenda e ver o pré-agendamento voltar.
- **AG5–AG6:** adiantar o relógio no ambiente de teste; na demonstração, um compromisso para o dia seguinte e conferir a
  confirmação às 17:00; cancelar e ver a lista de espera oferecer o horário.
- **AG7:** no grupo, os seis comandos de exemplo; conferir o resumo da manhã.
- **AG8:** indicadores do período batendo com o que foi feito nos passos acima.

## Prompt para colar no Claude Code

```
Leia docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md inteiro. É o pedido da agenda do Deu Retorno, em 8 entregas
(AG1 a AG8). Gere a spec formal da AG1 com /abner:spec, seguindo docs/specs/README.md, reservando a próxima migração
livre, e pare para eu revisar antes de implementar. Depois de cada entrega mergeada, gere a spec da seguinte, na ordem.
Tudo atrás de assistente.agenda.ativo (desligada) e da função extra "agenda" por cliente. Com a agenda desligada, o
atendimento tem de ficar byte a byte igual (golden). Onde o pedido citar algo que mudou no código, vale o código:
ajuste e registre a decisão na spec formal.
```
