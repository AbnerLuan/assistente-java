# S — Suporte: lista de clientes, ficha e "ver como" com faixa

> **Rascunho (2026-11-25), escrito pela sessão para o dono revisar.** As decisões marcadas "(decisão da sessão, confirmar com o dono)"
> estão reunidas em "Perguntas ao dono", no fim. Nada aqui foi implementado.

## Objetivo

Dar à equipe Deu Retorno (Ju e Abner) uma tela para acompanhar todas as clínicas sem abrir o banco: a **lista de clientes** com os sinais de
saúde de cada uma, a **ficha** de um cliente com o que a equipe precisa para atender um chamado, e o **"ver como o cliente"** da F4 com a faixa
fixa e a confirmação de editar. O suporte em si continua no WhatsApp da Ju; o sistema não vira central de chamados.

Pronto quando:
1. A equipe abre "Clientes" e vê, de cada cliente, situação, assinatura, número, última mensagem recebida, falhas, custo de IA do mês e dia do
   teste, sem que isso conte como acesso ao cliente.
2. A ficha mostra conta, plano, cobranças, números, limites e o histórico de acessos e de atendimentos do suporte, e leva às ações que já existem.
3. "Ver como" abre numa aba separada com a faixa "Você está vendo como <Clínica>", e passar a editar pede confirmação e motivo.
4. Nenhum dado de um cliente chega a outro, e o cliente nunca vê a camada da equipe.

Base: F4 (camada `equipe`, `equipe.acesso`, `SessaoDaEquipe`, `entrarNoCliente`), F3b (`ConsumoDoCliente`, `aviso_de_limite`), e, quando
mergeadas, C (conta) e A (assinatura); a P dá o painel do cliente onde o "ver como" cai. **Migrações reservadas: V30 a V32.**

## Fontes do cofre

- `Checklist de lançamento.md`, Fase 4 (depois de 29/11): "A — Suporte: lista de clientes e ficha" (sem ⛔ nem prazo) e "F4: equipe e acesso
  entre clientes ('ver como o cliente', auditoria do acesso): antes da 6ª clínica". Fase 3: "Medir custo de IA e tempo de suporte por clínica".
- `00-Direcao/decisoes.md` (24/11): o enxuto desce relatórios, F4 e afins para depois, "com prazos contados da ativação do 1º teste".
- `40-Produto/deu-retorno-ferramenta.md` §3 (decisões 2 e 8) e §4.5: "Lista de clientes: estado da assinatura, estado do número, última
  mensagem recebida, falhas, custo de IA do mês, dia do teste"; "Ficha do cliente: dados, plano, histórico de pagamento, ações (cortesia, baixa
  manual, suspender, reativar)"; "'Ver como o cliente' [...] Só leitura por padrão, faixa fixa 'você está vendo como Clínica X', editar pede
  confirmação e tudo vai para a auditoria do cliente. Prever esse acesso no acordo de tratamento de dados (há dado de saúde nas conversas de estética)".
- `00-Direcao/deu-retorno-plano.md`: "Sócia | Vendas, suporte e operação, dedicação integral. Ju". `30-Clientes/Clientes.md`: responsável Ju;
  "uma nota por cliente (plano, início do teste, dia 3/10/20/45, pagamentos, chamados)".
- `10-Marketing/marca/kit/web/referencia-lp-estetica-v3.html`: "Você fala com a Ju. [...] responde no WhatsApp quando você precisar."
- `20-Vendas/playbook/playbook-comercial.md` §3: "suporte abaixo de 30 minutos por cliente por mês"; indicadores mensais com "minutos de
  suporte por cliente".
- Não há no cofre SLA, horário de suporte, chamados por sistema, chat nem e-mail de suporte.

## Como é hoje (origin/main `ef51e57`, mais as specs em rascunho)

- A F4 entrega `GET /api/equipe/clientes` (`[{id, nome, situacao}]`), a abertura e o encerramento do acesso (`POST /api/equipe/clientes/{id}/acesso`,
  `DELETE /api/equipe/acessos/{id}`), o token do acesso (60 min, `ver`/`editar`) e a auditoria do acesso na `painel_auditoria` do cliente. Ela
  deixa para "o bloco de suporte": lista com assinatura, número, última mensagem, falhas e custo; ficha; ações; faixa; aba separada; confirmação
  de editar; CRUD de membros; papéis distintos; avisos à equipe; auditar cada leitura; exportação e exclusão LGPD.
- A A entrega as ações de cobrança (`/api/equipe/clientes/{id}/cobranca`, cortesia, baixa manual, suspender, reativar, cancelar) e deixa para o
  suporte a coluna "assinatura" da lista, a ficha completa, o `encerrado` e o expurgo LGPD.
- A C entrega `equipe.conta` (responsável, nicho, origem, aprovação) e a fila de cadastros; a P tem a tela "Ajuda" sem backend
  (`frontend/public/ajuda/cliente.json`, com o contato do suporte) e deixou para o suporte o aviso de número desconectado e de uso alto (P D8).
- A F3b grava `aviso_de_limite` e diz que "a equipe [...] lê essa tabela na lista de clientes".

## Decisões

- **D1 (confirmada pelo dono em 2026-11-26): o suporte é a Ju no WhatsApp dela; o sistema só dá a visão.** Nada de chamado, chat, SLA
  ou formulário de suporte no painel. A tela "Ajuda" da P já mostra o contato. Justificativa: é o que a página promete ("Você fala com a Ju") e
  o mínimo que serve com até 5 ativações por semana; um sistema de chamados é trabalho sem demanda.
- **D2 (decisão da sessão, confirmada pelo dono em 2026-11-26): a lista lê uma fotografia, não os bancos dos clientes na hora.** Uma tarefa (`FotografiaDosClientes`, a cada 5 min)
  percorre os clientes por `PercursoDosClientes.paraCada(TODOS, ...)`, calcula no contexto de cada um os números da lista (só contagens e datas)
  e grava, fora do contexto, uma linha por cliente em `equipe.resumo_do_cliente` (camada da equipe). Justificativa: a rota da lista não
  atravessa o RLS nem entra em N clientes por pedido; a leitura da lista não é "acesso ao cliente" (não vai à auditoria dele, como a F4 D10 quer
  para leituras); a fotografia não guarda conteúdo de conversa. Custo: os números têm até 5 min de atraso, e a tela mostra "atualizado há N min".
- **D3 (decisão da sessão): o que entra na fotografia** (cofre §4.5): `situacao` do cliente; estado da assinatura (A) ou `sem_assinatura`;
  números (total, conectados, o pior `status` e desde quando); última mensagem recebida (data); falhas das últimas 24 h (o `saude.falhas.total`
  do `CalculoDosIndicadores`, mais os números desconectados há mais de 30 min); custo de IA do mês em US$ (`ConsumoDoCliente.custoDoMes()`), o
  limite e o percentual (F3b); dia do teste (D4); conversas "esperando agora" (o `SemRespostaAgora` da spec 15, só o total). Cada campo vem de
  código que já existe: nenhuma agregação nova sobre mensagens.
- **D4 (decisão da sessão): "dia do teste"** = dias corridos desde o início do teste da assinatura (A1); sem assinatura, desde
  `equipe.conta.aprovado_em` (C1); sem os dois, nulo. Calculado no fuso da instalação, pelo `Clock`.
- **D5 (decisão da sessão): a ficha não duplica ações.** Cortesia, baixa manual, suspender, reativar e cancelar são as rotas da A; a ficha
  chama as mesmas rotas. Sem a A mergeada, a ficha mostra "cobrança ainda não integrada" e nenhuma ação. Justificativa: um só caminho para
  cada efeito, com a auditoria e os eventos da A.
- **D6 (confirmada pelo dono em 2026-11-26): registro de atendimento do suporte.** Tabela `equipe.atendimento_de_suporte` (cliente, membro,
  data, canal `whatsapp|ligacao|reuniao|outro`, minutos de 1 a 480, resumo de até 500 caracteres). Serve à meta "suporte abaixo de 30 minutos
  por cliente por mês" e aos "chamados" da nota do cliente no cofre. A ficha mostra os últimos 20 e o total de minutos do mês; a lista mostra os
  minutos do mês. Justificativa: é o único número de suporte que o cofre pede medir e não existe em lugar nenhum.
- **D7 (decisão da sessão): dado de saúde no registro de suporte.** O resumo é texto livre e pode receber dado de saúde por descuido. Mitigação:
  aviso fixo no campo ("não escreva nome de paciente, telefone nem assunto de saúde"), teto de 500 caracteres, nunca em log, e-mail, prompt nem
  resposta a usuário do cliente, e expurgo com o cliente (D12). Não há filtro automático de conteúdo (falso positivo e falsa segurança).
- **D8 (decisão da sessão): "ver como" em aba separada com faixa fixa.** O botão "Ver como" da lista e da ficha abre o acesso da F4 em modo
  `ver` e leva o token para uma aba nova (`window.open` com o token no fragmento `#`, lido e apagado do endereço na chegada, nunca em query nem
  em `localStorage`). O painel do cliente (P), quando `GET /api/cliente/painel` diz `ver_como`, mostra a faixa fixa "Você está vendo como
  <nome_exibicao ou nome> · só leitura · encerra às HH:MM" com o botão "Encerrar". Justificativa: a aba da equipe não perde a lista, e a faixa
  não some ao rolar nem ao navegar.
- **D9 (decisão da sessão): editar pede confirmação e motivo.** Na faixa, "Passar a editar" abre um diálogo com o motivo (3 a 500 caracteres,
  a regra da F4) e encerra o acesso `ver` e abre um `editar` novo (a F4 não troca o modo de um acesso aberto). A faixa fica laranja no modo
  editar. Justificativa: a troca fica em duas linhas na auditoria do cliente, com o motivo.
- **D10 (decisão da sessão, confirmada pelo dono em 2026-11-26): papéis.** `dono` e `equipe` (F4) veem e fazem o mesmo nesta spec. CRUD de membros continua pela CLI da F4.
  Justificativa: são duas pessoas; diferença de papel sem caso de uso é complexidade.
- **D11 (confirmada pelo dono em 2026-11-26): alertas à equipe por e-mail, em fatia própria e desligada** (S4). Número desconectado há mais
  de 30 min, aviso de limite a 80% e 100% (F3b) e falha da fotografia de um cliente viram um e-mail para `assistente.conta.email-da-equipe`
  pelo `CarteiroDeEmail` da C, no máximo um por (cliente, tipo, dia). Nunca WhatsApp (a regra da C D20 e da A D16). O e-mail leva só o nome
  do cliente, o tipo e o link da ficha. Justificativa: fecha a pendência P D8 sem a equipe precisar olhar a lista o tempo todo; é a fatia que
  pode ficar para depois sem prejuízo.
- **D12 (decisão da sessão): fora da RLS do cliente, mas no expurgo dele.** `resumo_do_cliente`, `atendimento_de_suporte` e `alerta_da_equipe`
  ficam no schema `equipe` (política `camada_da_equipe`, coluna `cliente_id` com chave estrangeira para `cliente`), como manda a F4. Quando o
  cliente for expurgado (fora do escopo, D13), as três caem com ele (`ON DELETE CASCADE`).
- **D13 (confirmada pelo dono em 2026-11-26): `encerrado` e expurgo LGPD ficam fora.** A A e a F4 deixaram isso ao suporte, mas não há
  cliente para encerrar antes do dia 31 do primeiro teste, e o expurgo apaga dado de saúde de forma irreversível: merece spec própria, com o
  acordo de dados revisado pelo advogado (Fase 4 do checklist). Até lá, encerrar e exportar são pelo runbook, à mão.
- **D14 (decisão da sessão): só no ATENDIMENTO.** Toda rota é `@SoNoAtendimento` e entra só no `openapi-atendimento.json`; a tarefa da
  fotografia é `@NoPerfilAtendimento`. O PESSOAL tem um cliente e nenhuma equipe a acompanhar.

## Escopo

As fatias são mergeáveis sozinhas e entram desligadas: com a chave em `false` nenhum bean da fatia sobe, nenhuma tarefa roda e as rotas dão 404.
As migrações só acrescentam. Ordem recomendada: S1, S2, S3, S4.

### S1 — Lista de clientes (V30, chave `assistente.suporte.ativo`)

- V30: `equipe.resumo_do_cliente` (camada da equipe, RLS forçada, política `camada_da_equipe`):
  `cliente_id bigint PK REFERENCES cliente(id) ON DELETE CASCADE`, `situacao text`, `assinatura text`, `numeros_total int`,
  `numeros_conectados int`, `numero_pior_status text`, `numero_pior_status_em timestamptz`, `ultima_recebida_em timestamptz`,
  `falhas_24h int`, `esperando_agora int`, `custo_ia_mes_usd numeric(12,4)`, `limite_custo_ia_usd numeric(12,4)`, `custo_ia_percentual int`,
  `inicio_do_teste date`, `minutos_de_suporte_mes int` (preenchido a partir da S2; 0 antes), `calculado_em timestamptz NOT NULL`,
  `erro_em timestamptz` (última falha da fotografia desse cliente; sem mensagem).
- `FotografiaDosClientes` (`SmartLifecycle`, intervalo `assistente.suporte.fotografia.intervalo`, padrão 5 min): para cada cliente
  (`TODOS`), lê no contexto dele os campos da D3 e devolve um `ResumoDoCliente`; depois grava os resumos em `naCamadaDaEquipe` (upsert).
  A falha de um cliente grava só `erro_em` nele e segue (a regra do percurso, F3a); o log leva a tarefa e o id, sem mensagem.
  A situação, a assinatura e o início do teste são lidos na camada (fonte: `cliente`, `equipe.assinatura`, `equipe.conta`).
- `GET /api/equipe/suporte/clientes` (sessão da equipe sem acesso aberto): lista em ordem de atenção (D3: primeiro quem tem número
  desconectado, falha ou custo ≥ 80%, depois por nome), cada item com os campos da V30 e `atualizado_ha_s`. Filtro opcional `situacao`.
- Tela `/equipe/clientes` no painel (substitui a lista simples da F4): cartões no celular, tabela no computador, selos de atenção, botões
  "Ficha" (S2, se ligada) e "Ver como" (abre a S3, ou o fluxo da F4 se a S3 estiver desligada).

### S2 — Ficha do cliente e registro de atendimento (V31, mesma chave)

- V31: `equipe.atendimento_de_suporte` (camada da equipe): `id bigint identity PK`, `cliente_id bigint NOT NULL REFERENCES cliente(id)
  ON DELETE CASCADE`, `membro_id bigint NOT NULL REFERENCES equipe.membro(id)`, `em timestamptz NOT NULL`, `canal text CHECK (...)`,
  `minutos int CHECK (minutos BETWEEN 1 AND 480)`, `resumo text CHECK (char_length(resumo) <= 500)`, `criado_em timestamptz NOT NULL`.
  Só `SELECT, INSERT` para a aplicação (o registro não se edita; um erro se corrige com outro registro).
- `GET /api/equipe/suporte/clientes/{id}`: `{cliente {id, nome, situacao, criado_em}, conta {...da C, ou null}, assinatura {...da A, ou null},
  resumo {...a linha da V30, com o limite de custo}, avisos {por tipo: total do mês e último, lidos de aviso_de_limite na fotografia}, acessos [ultimos 20 de
  equipe.acesso: membro, modo, motivo, aberto_em, encerrado_em], suporte {minutos_mes, ultimos [20]}}`. Tudo vem da camada da equipe (a
  fotografia, a conta, a assinatura, os acessos): a ficha nunca entra no contexto do cliente, então abrir a ficha não é acesso ao cliente.
  Para isso a V31 acrescenta a `equipe.resumo_do_cliente` as colunas `avisos_mes jsonb` (`{tipo: {total, ultimo_em}}`, só números e datas).
- `POST /api/equipe/suporte/clientes/{id}/atendimentos` `{em?, canal, minutos, resumo}` → `201`; `em` padrão agora, nunca no futuro nem antes
  de 31 dias.
- Tela `/equipe/clientes/{id}`: blocos Conta, Cobrança (com os botões da A, D5), Números, Limites e avisos, Acessos, Suporte (formulário com o
  aviso da D7).

### S3 — "Ver como" em aba separada, com faixa e confirmação (sem migração; V32 não é usada aqui)

- Só front e uma rota de leitura do próprio acesso: `GET /api/equipe/acesso-atual` (sessão de acesso) → `{acesso_id, cliente_id,
  cliente_nome, modo, expira_em}`, para a faixa saber o que mostrar sem confiar no que a aba de origem mandou.
- Faixa fixa (D8) no layout do painel do cliente quando `ver_como`; "Encerrar" chama `DELETE /api/equipe/acessos/{id}` e fecha a aba;
  "Passar a editar" abre o diálogo (D9). Expirado o token, a faixa vira "Acesso encerrado" e o painel para de pedir dados.
- O painel da equipe não guarda o token do acesso; a aba nova o tira do fragmento e o mantém em memória. **Emenda (U5 lote 3, U6):** a aba também o guarda na própria `sessionStorage`
  (`assistente.acesso`), nunca na `localStorage`, para o F5 continuar no acesso; ver `docs/specs/u5-lote3-ver-como.md`.

### S4 — Alertas à equipe por e-mail (V32, chave `assistente.suporte.alertas.ativo`, depende da C2 para o `CarteiroDeEmail`)

- V32: `equipe.alerta_da_equipe` (`cliente_id`, `tipo numero_desconectado|limite_80|limite_100|fotografia_falhou`, `dia date`, `enviado_em`,
  PK `(cliente_id, tipo, dia)`): a idempotência do aviso.
- Ao fim de cada fotografia, para cada condição nova, grava a linha (se já existe, nada) e manda um e-mail por `CarteiroDeEmail` com
  `chaveDeIdempotencia = "alerta:<cliente>:<tipo>:<dia>"`. Assunto e corpo: nome do cliente, tipo em português e o link da ficha. Sem número
  de telefone, sem conteúdo de conversa, sem valor em dólar.

## Fora do escopo

- Sistema de chamados, chat no painel, SLA, horário de atendimento, base de ajuda com backend (a "Ajuda" da P é estática) (D1).
- Passar cliente para `encerrado`, exportação e exclusão LGPD por cliente (D13).
- CRUD de membros da equipe e papéis distintos (D10); notificar o cliente de qualquer coisa; WhatsApp em qualquer caminho.
- Auditar cada leitura do "ver como" (F4 D10; a exceção da P D17 para abrir uma conversa continua sendo da P).
- Relatórios do teste e mensal (spec R); métricas internas de funil da Ju (fora do sistema).
- Editar dados da conta pela ficha (é a C; aqui só leitura).

## Arquivos e interfaces

- `src/main/resources/db/migration/V30__resumo_do_cliente.sql`, `V31__atendimento_de_suporte.sql`, `V32__alerta_da_equipe.sql`
  (números reservados; quem mergear outra spec antes renumera em ordem crescente, `outOfOrder=false`).
- `suporte/` (módulo novo, `@NoPerfilAtendimento`, `@ConditionalOnProperty(assistente.suporte.ativo)`):
  - `FotografiaDosClientes` (tarefa), `ResumoDoCliente` (record, só números e datas), `LeituraDoResumo` (lê no contexto do cliente usando
    `CalculoDosIndicadores`, `SemRespostaAgora`, `ConsumoDoCliente` e o repositório de números);
  - `SuporteController` (`/api/equipe/suporte/**`), `FichaDoCliente`, `AtendimentoDeSuporte` (record + validação ADR-005);
  - `infra/RepositorioDoResumo`, `infra/RepositorioDoAtendimentoDeSuporte` (camada da equipe, `JdbcClient`);
  - `alertas/AlertasDaEquipe` (S4, `@ConditionalOnProperty(assistente.suporte.alertas.ativo)`).
- `base/equipe/`: `AcessoAtualController` (`GET /api/equipe/acesso-atual`), se a F4 não o tiver.
- `docs/contrato/openapi-atendimento.json`: as rotas novas; `openapi-pessoal.json` não muda.
- `frontend/src/app/equipe/clientes/` (lista e ficha), `frontend/src/app/cliente/faixa-ver-como/`; `rotas-entre-clientes.json` ganha as rotas.
- `application.yml`: `assistente.suporte.ativo=false`, `assistente.suporte.fotografia.intervalo=5m`, `assistente.suporte.alertas.ativo=false`
  (ADR-010). `docs/adr/014-isolamento-por-cliente.md`: a tarefa da fotografia na lista de tarefas que leem por cliente e gravam na camada.

## Critérios de aceite

S1
- **CAS.1** Dado `assistente.suporte.ativo=false`, quando sobe o ATENDIMENTO, então `FotografiaDosClientes` não existe e
  `GET /api/equipe/suporte/clientes` dá 404.
- **CAS.2** Dados os clientes A (2 números, 1 desconectado há 40 min, 3 mensagens recebidas, custo US$ 17 de limite 20) e B (sem número), quando
  roda uma volta da fotografia com o relógio fixo, então `resumo_do_cliente` tem uma linha de cada com os números esperados (A: `numeros_total=2`,
  `numeros_conectados=1`, `custo_ia_percentual=85`, `ultima_recebida_em` = a da 3ª mensagem; B: zeros e nulos), e o percentual e o custo batem com
  `ConsumoDoCliente` e as falhas com o `saude.falhas.total` de `GET /api/atendimento/indicadores` do mesmo período.
- **CAS.3** Dado que a leitura de A lança exceção, quando roda a volta, então B é atualizado, A fica com o resumo anterior e `erro_em` preenchido,
  e o log tem a tarefa e o id de A sem a mensagem da exceção.
- **CAS.4** Dada uma sessão da equipe sem acesso aberto, quando chama `GET /api/equipe/suporte/clientes`, então recebe A antes de B (atenção) com
  `atualizado_ha_s`, e nenhuma linha nova aparece na `painel_auditoria` de A nem de B.
- **CAS.5** Dado um usuário do painel de A, ou uma sessão de acesso aberta em A, quando chama qualquer rota `/api/equipe/suporte/**`, então recebe
  `403 {"detail": "master"}`.
- **CAS.6** O resumo não tem coluna de texto vindo da conversa: um teste lê o catálogo de `equipe.resumo_do_cliente` e só aceita os tipos e nomes
  da V30; o corpo da rota não contém `jid`, telefone, nome de contato nem prévia de mensagem (sentinela semeada em A não aparece).
- **CAS.7** Dia do teste: com início em 2026-11-29 e relógio em 2026-12-02 10:00 (fuso da instalação), `dia_do_teste = 3`; sem assinatura e sem
  conta aprovada, `null`.

S2
- **CAS.8** Dada a ficha de A, quando a equipe a abre, então vêm conta, assinatura (ou `null` sem a A), resumo, limites, avisos, os acessos de
  `equipe.acesso` de A e nenhum dado de B.
- **CAS.9** `POST .../atendimentos` com `minutos=0`, `481`, resumo de 501 caracteres, `em` no futuro ou há 32 dias dá 422 `{"detail": ...}`; válido
  dá 201, e a próxima fotografia põe a soma do mês em `minutos_de_suporte_mes`.
- **CAS.10** O resumo do atendimento não sai em log (sentinela no texto não aparece no `log_servidor` nem na saída do teste), nem em rota do cliente.
- **CAS.11** O registro não se altera: a aplicação não tem `UPDATE` nem `DELETE` em `equipe.atendimento_de_suporte` (teste no catálogo de grants).

S3
- **CAS.12** Dado um acesso `ver` aberto em A, quando a aba do painel carrega com o token no fragmento, então o endereço fica sem o token, nada é
  gravado em `localStorage`, e a faixa mostra o nome de A, "só leitura" e a hora de expiração vinda de `GET /api/equipe/acesso-atual`.
- **CAS.13** "Passar a editar" sem motivo não envia; com motivo, encerra o acesso `ver` e abre um `editar`, e a auditoria de A tem as duas linhas (o
  encerramento e a abertura com o motivo).
- **CAS.14** Expirado o acesso, o painel mostra "Acesso encerrado" e não faz mais chamadas à API (teste de componente com relógio falso).

S4
- **CAS.15** Dado `alertas.ativo=false`, nenhum e-mail sai e `alerta_da_equipe` fica vazia.
- **CAS.16** Ligado, com A desconectado há 31 min, duas voltas no mesmo dia geram uma linha e um e-mail no carteiro falso, com assunto e corpo sem
  telefone, `jid`, valor em dólar nem conteúdo de conversa; no dia seguinte, ainda desconectado, gera outro.
- **CAS.17** Com o carteiro falhando, a fotografia termina e a linha não é gravada (tenta de novo na volta seguinte); nenhum caminho da S4 chama a
  Evolution (o servidor falso da Evolution registra zero pedidos).

Todas
- **CAS.18** Suíte verde; `ContratoDasRotas*Test` com as rotas novas só no `openapi-atendimento.json`; `CatalogoDoIsolamentoTest` aceita as tabelas
  novas como camada da equipe (sem `tenant_id`, com `camada_da_equipe`); linha de base do ArchUnit e dos avisos não cresce.
- **CAS.19** Teste entre clientes: com A e B semeados com sentinelas, nenhuma rota da S lida como usuário do cliente devolve algo da camada, e
  nenhuma rota da S lida pela equipe mistura A e B (ficha de A sem sentinela de B).
- **CAS.20** No PESSOAL, nenhum bean da S sobe com a chave ligada (`@SoNoAtendimento`/`@NoPerfilAtendimento`).
- **CAS.21** Volta: a imagem anterior sobe sobre um banco na V32 (as três tabelas novas são ignoradas por ela).

## Testes exigidos

Sem rede real: PostgreSQL de teste (`PostgresDeTeste`), `Clock` fixo, `CarteiroDeEmail` falso, Evolution falsa só para provar zero envios.

- CAS.1, CAS.20 → `suporte/SuporteDesligadoTest` (contexto com a chave em `false`; contexto no PESSOAL).
- CAS.2, CAS.3, CAS.7 → `suporte/FotografiaDosClientesTest` (dois clientes semeados, volta chamada direto como na F3a; exceção injetada no leitor).
- CAS.4, CAS.5, CAS.8, CAS.9 → `suporte/SuporteControllerTest` (`TesteDeIntegracao`, sessões da equipe, do painel e de acesso).
- CAS.6, CAS.11 → `suporte/CatalogoDoSuporteTest` (colunas e grants lidos do `information_schema`).
- CAS.10 → `suporte/AtendimentoDeSuporteSemLogTest` (sentinela, `log_servidor` e captura do log).
- CAS.12 a CAS.14 → testes de componente do front (`faixa-ver-como.spec.ts`), sem backend real.
- CAS.15 a CAS.17 → `suporte/alertas/AlertasDaEquipeTest` (carteiro falso que conta e que falha; Evolution falsa com contador).
- CAS.18, CAS.19 → `isolamento/SuporteEntreClientesTest` mais os testes de contrato e catálogo que já existem.
- CAS.21 → `VoltaDaSuporteTest` no padrão das voltas da F3.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde; build do front.
- Homologação local com dois clientes semeados e **nenhum WhatsApp real** (Evolution falsa): ligar `assistente.suporte.ativo`, esperar uma volta,
  abrir `/equipe/clientes` no celular e no computador (screenshot), abrir a ficha de A, registrar um atendimento, clicar "Ver como" e conferir a
  faixa, passar a editar com motivo, encerrar e conferir as linhas na auditoria de A.

### Produção: o que muda, o que observar, como voltar

- Merge com as chaves desligadas não muda nada visível; as migrações criam tabelas vazias.
- Ligar `assistente.suporte.ativo` no `.env` do ATENDIMENTO; observar no log uma linha por volta da fotografia, sem `ERROR`, e o tempo da volta
  (esperado < 2 s com até 10 clientes). Ligar a S4 só depois da C2 com o e-mail configurado.
- Voltar: desligar a chave (as tabelas ficam); a imagem anterior sobe sobre a V32 (CAS.21).

## Perguntas ao dono

Cada uma com as opções; a recomendada vem primeiro e marcada.

1. ~~Canal de suporte (D1)~~ **confirmada pelo dono em 2026-11-26: (a) WhatsApp da Ju, sem chamado no sistema.**
2. ~~Registro de atendimento com minutos (D6)~~ **confirmada pelo dono em 2026-11-26: (a) sim, na ficha (mede os 30
   min/mês do playbook).**
3. ~~Alertas por e-mail à equipe (D11)~~ **confirmada pelo dono em 2026-11-26: (a) fatia S4 separada, ligada depois da
   C2.**
4. ~~Encerrar cliente e expurgo LGPD (D13)~~ **confirmada pelo dono em 2026-11-26: (a) spec própria depois da revisão
   do acordo de dados, à mão até lá.**
5. ~~Diferença entre `dono` e `equipe` (D10)~~ **confirmada pelo dono em 2026-11-26: (a) nenhuma por enquanto.**
6. ~~Atraso da lista (D2)~~ **confirmada pelo dono em 2026-11-26: (a) fotografia a cada 5 min.**
