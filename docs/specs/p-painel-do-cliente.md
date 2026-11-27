# P — Painel do cliente do Deu Retorno (Início, conversas, configurar a IA, WhatsApp, plano, equipe da clínica)

> **Rascunho (2026-11-25), escrito pela sessão para o dono revisar.** As decisões marcadas "(decisão da sessão, confirmar
> com o dono)" estão reunidas em "Perguntas ao dono", no fim. Nada aqui foi implementado.

## Objetivo
Dar à dona da clínica um painel que fala a língua dela e mostra o resultado que ela comprou: tela inicial com os números
da promessa, menu curto, celular primeiro, logo e nome da clínica no topo, e só o que é dela (conversas, quem está
esperando, configurar a IA, o WhatsApp, plano e pagamento, a equipe da clínica). As telas técnicas continuam só da
equipe. É o bloco "Painel do cliente, primeira versão" do checklist de lançamento.

Pronto quando: (1) uma usuária de um cliente que não é o da instalação entra em `app.deuretorno.com.br/admin` pelo
celular e cai no Início do painel do cliente, com o menu curto e os números da promessa do cliente dela; (2) ela assume
e devolve uma conversa, muda as instruções e o horário da IA e conecta o número pelo QR, sem ver nenhuma tela, campo ou
rota técnica; (3) nenhum dado de outro cliente nem da camada da equipe aparece, por nenhuma rota; (4) com a chave
desligada (padrão), a produção segue idêntica; (5) nenhum teste fala com Evolution, Asaas, e-mail ou WhatsApp de verdade.

Base: a `main` depois da F4b, da C1 e da A1. Esta spec usa: RLS e `ContextoDoCliente` (F2), os limites e o consumo por
cliente (F3b, `limite_do_cliente`, `ConsumoDoCliente`, `aviso_de_limite`), a sessão da equipe, o acesso "ver como" e a
situação do cliente (F4, `C:\Temp\wtf4\docs\specs\f4-equipe-e-acesso.md`), o cliente criado pela equipe, a função
`conta`, o responsável da conta, o termo de risco antes de conectar e o prefixo `atend-c<id>-` (C1,
`C:\Temp\wtconta\docs\specs\c-conta-e-cadastro.md`), e a faixa de cobrança e a "Minha assinatura" (A1,
`C:\Temp\wtasaas\docs\specs\a-cobranca-asaas.md`). **Migrações reservadas: `V21` (P2), `V22` (P3), `V23` (P4),
`V24` (P5, só se o dono quiser mensagens prontas agora).** A `V17`–`V20` são do Asaas.

Fontes do cofre (só leitura, `C:\Users\Abner\Documents\obsidian-deuretorno\DeuRetorno`):
- `40-Produto/deu-retorno-ferramenta.md` §4.4 "Painel do cliente (prioridade)": "Tela inicial com os números da
  promessa: atendidos fora do horário, tempo da 1ª resposta, próximos passos marcados, clientes retomados e quem está
  esperando por ele agora"; "Linguagem do dono: nada de "técnico", "integração", "sombra" ou "sistema da empresa". As
  telas técnicas ficam só para a equipe"; "Menu curto: Início, Conversas, Esperando você, Retomadas, Agenda, Configurar a
  IA, Ajuda, Plano e pagamento"; "**Celular primeiro:** o dono vai abrir no celular"; "o atendente responde no próprio
  WhatsApp e o painel acompanha. Para clínica pequena, isso basta no lançamento"; "logo e nome da empresa no topo do
  painel e no relatório; "Deu Retorno" discreto no rodapé. Não é white-label"; primeiros passos: "checklist no painel
  (conectar o número, revisar as instruções, fazer uma conversa de teste, ligar a agenda)"; ajuda com "vídeos curtos
  (YouTube não listado no @deuretorno) e textos".
- Mesma nota, §2 (o painel de hoje "é um bom painel de **operação** [...], mas fala a língua do contrato corporativo"; "A
  dona de uma clínica precisa ver o resultado que comprou"), §3 decisão 6 ("Prioridade, feita com capricho. É o chamariz
  do produto"), §4.2 ("Os usuários da equipe do cliente continuam sendo convidados por ele, com as permissões que já
  existem"), §4.5 ("ver como o cliente": "Prever esse acesso no acordo de tratamento de dados (há dado de saúde nas
  conversas de estética)").
- `Checklist de lançamento.md`, Fase 1: "A — **Painel do cliente, primeira versão:** tela inicial com os números da
  promessa, menu curto, linguagem do dono, logo e nome, telas técnicas só para a equipe. Se não couber: o cliente usa o
  painel atual e a Ju mostra os números". A versão completa arquivada
  (`90-Arquivo/checklist-lancamento-completo-2026-11-24.md`, Fase 3, item 5) acrescenta "pensado para celular; [...]
  primeiros passos; tela de ajuda com vídeos e instruções".
- `10-Marketing/marca/manual-da-marca.md` §8: "Um botão coral por tela. No painel do cliente, o logo da clínica vem
  primeiro; a Deu Retorno aparece pequena"; alvo de toque mínimo de 44 px; §4.2: números com `tabular-nums`.
- `20-Vendas/playbook/playbook-comercial.md` §1 (Essencial: "1 número, [...] franquia de 3.000 respostas da IA por
  mês"), §5 ("Estética: cláusula de que a IA não orienta sobre saúde nem registra histórico clínico"; "o cliente decide
  sobre os dados dos clientes dele; vocês tratam em nome dele"), §7.5 (dia 3: "Já foram N conversas atendidas, M fora do
  horário").
- `00-Direcao/deu-retorno-plano.md` §4 (Essencial: "dono ou 1–2 pessoas") e §6 risco 7 ("Dado de saúde em estética").
- **O cofre não diz nada** sobre o momento "aha", mensagens prontas, alerta de número desconectado ao cliente, papéis
  dentro da clínica nem troca de senha: essas decisões são da sessão.

## Como é hoje (levantado na `ef51e57`)
- **Um painel só**, Angular em `frontend/`, servido em `/admin/` pelos dois perfis. O shell (`layout/shell.ts`) monta o
  menu do ATENDIMENTO: Visão geral, Números, Atendimento, Aguardando (com contador), Sugestões da IA, Envio em massa,
  Conversas (técnico), Documentação e o grupo Administração (Logs; Usuários e Auditoria só do `master`). Cada item é
  filtrado por `EuService.pode(funcao)`; as rotas pelo `permissaoGuard` (`data.funcoes`).
- **Telas e o que mostram** (todas em `frontend/src/app/`):

  | Tela | Rota do front | Função | Mostra / muda | API |
  |---|---|---|---|---|
  | Visão geral | `atendimento/indicadores` | `atendimento_indicadores` | KPIs, série por dia, mapa de calor, motivos, "sem resposta agora", saúde do sistema, sombra, CSV | `GET /api/atendimento/indicadores`, `.../sem-resposta`, `indicadores.csv` |
  | Atendimento (lista e conversa) | `atendimento`, `atendimento/:id` | `atendimento_conversas` (+ `atendimento_envio`, `_bloqueios`, `_exclusao`) | conversas por estado; mensagens, imagens, eventos de transferência; **Assumir conversa** (`humano`), **Devolver à IA** (`ia`), **Silenciar**; enviar texto; bloquear; excluir dados (LGPD) | `GET /api/atendimento/conversas[/{id}[/mensagens]]`, `POST .../{id}/estado`, `POST .../{id}/mensagens`, bloqueios, `DELETE /api/atendimento/contatos/...` |
  | Aguardando colaborador | `atendimento/aguardando` | `atendimento_fila` | quem a IA passou e ninguém respondeu, com tempo de espera | `GET /api/atendimento/aguardando` |
  | Sugestões da IA | `atendimento/sombra` | `atendimento_sombra` | modo sombra, avaliações | `/api/atendimento/sugestoes*` |
  | Envio em massa | `atendimento/envios*` | `atendimento_envio_massa` | lotes por CSV | `/api/atendimento/envios*` |
  | Números (lista) | `numeros` | `numeros` | estado, conectar novo (QR), ativar/desativar | `/api/numeros*`, `/api/atendimento/numeros/resumo` |
  | Página do número | `numeros/:id` (abas resumo, conexão, quem responde, limites, horário, equipe, contatos, comandos) | `numeros`, `atendimento_config`, `atendimento_bloqueios` | QR, reconectar, desconectar, excluir; modo (inclusive sombra), papel, provedor, `ia_instrucoes`, `ia_base`, `ia_modelo`, agrupamento, carência, máximos, `mensagem_transferencia`, horário e fuso, grupo interno, comandos | `GET/PUT /api/atendimento/numeros/{n}/config` e as de número |
  | Conversas (técnico), Logs, Documentação (guia, integração, assistente técnica) | `conversas*`, `logs`, `docs` | `conversas`, `logs`, `atendimento_integracao`, `atendimento_assistente` | telas técnicas | — |
  | Usuários, Auditoria | `usuarios`, `auditoria` | só `master` | criar usuários com a grade de funções; ler a auditoria | `/api/usuarios*`, `/api/auditoria` |
  | Login, passe, senha, sem acesso | `login`, `entrar`, `senha`, `sem-acesso` | — | entrar, trocar a própria senha | `/api/auth/*`, `/api/eu` |

- **Não existe:** mensagens prontas (o único texto fixo é a `mensagem_transferencia`), máscara de dado de saúde (mensagens
  e telefones chegam crus à tela; só segredos de integração são mascarados), tela inicial no formato da promessa, logo do
  cliente, primeiros passos, gestão de usuários pelo cliente, leitura de uso e limites (a F3b não tem rota).
- **Celular:** responsivo básico (menu vira trilho abaixo de 1024 px, administração vai para o menu "Conta" abaixo de
  768 px, mestre-detalhe com botão voltar). Sem gaveta, sem barra inferior.
- **UI e testes:** spartan-ng, Tailwind 4, design system próprio `otz`; testes em Vitest com jsdom (`ng test`), job
  `painel` na esteira; sem Playwright (o smoke pós-deploy é curl de login e `/api/eu`).
- **Permissões do primeiro usuário (C D13):** `numeros`, `atendimento_indicadores`, `atendimento_conversas`,
  `atendimento_envio`, `atendimento_fila`, `atendimento_sombra`, `atendimento_config`, `atendimento_bloqueios`,
  `atendimento_exclusao`. Com elas, a usuária do cliente hoje alcançaria pela API o `PUT .../config` inteiro (modelo da
  IA, provedor, comandos, `limite_diario_usd`) e o modo sombra.

## Decisões

- **D1 (decisão da sessão, confirmada pelo dono em 2026-11-26): cinco fatias, cada uma mergeável sozinha e entrando desligada pela chave da D3**, com branch e
  PR próprios e esta spec como fonte:
  - **P1 — o painel do cliente existe** (sem migração): chave, rota `GET /api/cliente/painel`, shell do cliente
    (celular primeiro), Início com os números da promessa, Conversas e Esperando você reaproveitando as telas de hoje
    com a linguagem do dono, troca de senha, faixa de cobrança, e a **barreira das funções técnicas** (D5).
  - **P2 — Configurar a IA e Meu WhatsApp** (`V21`): rotas `/api/cliente/atendimento/...`, tela de configuração com os
    campos do cliente, tela do número com o QR, primeiros passos.
  - **P3 — Plano e uso, logo e nome, Ajuda** (`V22`): uso da IA do mês, "Plano e pagamento" com a tela da A1, logo e
    nome da clínica no topo, ajuda com vídeos e textos.
  - **P4 — Equipe da clínica** (`V23`): o responsável convida, edita e desativa usuários da própria clínica, com dois
    perfis prontos.
  - **P5 — Mensagens prontas** (`V24`), **só se o dono quiser agora** (D12; recomendação: depois do lançamento).
  Ordem: P1 → P2 → P3 → P4 (→ P5). As migrações entram na `main` em ordem crescente (`outOfOrder=false`, F4 D1): quem
  mergeia primeiro pega o menor número livre e a outra renumera (commit só de renomear). Justificativa: o checklist diz
  "se não couber: o cliente usa o painel atual e a Ju mostra os números"; a P1 sozinha já entrega o essencial do bloco
  (Início, menu curto, linguagem do dono, telas técnicas fora) e a P2 fecha o fluxo de ativação (termo, QR, instruções).
- **D2 (confirmada pelo dono em 2026-11-26): o painel do cliente é o mesmo app Angular, com outro shell**, e não
  um segundo app. Em `frontend/src/app/cliente/` nasce o `ShellDoCliente` e as rotas `/cliente/...` (D10); as telas de
  conversa reaproveitam os componentes de hoje (`atendimento-conversa.page`, `bolha-mensagem`, `aguardando.page`) com
  um modo "cliente" que troca rótulos e esconde ações técnicas. Justificativa: um build, um deploy, um `baseHref`
  (`/admin/`), o mesmo login, o mesmo interceptor e o mesmo `localStorage`; o domínio `app.deuretorno.com.br` (C D18,
  confirmado pelo dono) já serve o mesmo `/admin/`. Alternativa descartada: um segundo app (dois builds e dois jobs na
  esteira, código de sessão duplicado, para ganhar só um bundle menor).
- **D3 (decisão da sessão, confirmada pelo dono em 2026-11-26): quem vê o painel do cliente e a chave.** `assistente.painel-cliente.ativo` (padrão `false`).
  `GET /api/cliente/painel` decide o modo no servidor e o front obedece:
  - `modo: "cliente"` quando a chave está ligada **e** a sessão é de usuário de um cliente que **não** é o da
    instalação, ou é uma sessão de acesso da equipe ("ver como", F4 D9) a um cliente que não é o da instalação;
  - `modo: "operacao"` em todo o resto: chave desligada, cliente da instalação (a operação de hoje, inclusive os
    usuários do ATENDIMENTO atual), membro da equipe sem acesso;
  - no PESSOAL a rota é `@SoNoAtendimento` (`404`), e o front trata `404` como `operacao`.
  Com a chave desligada, as outras rotas `/api/cliente/*` respondem `404` e o front nunca chega a elas: a produção
  segue idêntica. Justificativa: o modo vem de fonte confiável (o token já conferido e o cliente resolvido, F2 D10), e
  o cliente da instalação (a operação que já existe) nunca muda de tela por engano.
- **D4 (decisão da sessão): o que o cliente vê e o que pode mudar.** Linguagem do dono em toda tela (nada de "técnico",
  "integração", "sombra", "sistema da empresa", "jid", "instância", "webhook"); um botão coral por tela (manual da
  marca §8).

  | Item | Vê | Muda | Fatia | Rota |
  |---|---|---|---|---|
  | **Início** | os números da promessa (D7), quem espera agora, primeiros passos (P2), faixa de cobrança e aviso de uso (P3) | período (7 ou 30 dias) | P1 | `GET /api/cliente/inicio` (nova) |
  | **Conversas** | as do próprio cliente, por estado ("IA respondendo", "Com a equipe", "Sem resposta automática", "Esperando você"), mensagens, imagens, transferências como "A IA passou para a equipe: <motivo em linguagem do dono>" | **Eu respondo** (assumir, `humano`), **Devolver à IA** (`ia`), **Pausar a IA nesta conversa** (`silenciada`), responder pelo painel, bloquear contato, apagar os dados do contato (só o responsável) | P1 | as de `/api/atendimento/conversas*`, `aguardando`, bloqueios e exclusão, **reaproveitadas sem mudança** |
  | **Esperando você** | a fila de quem a IA passou e ninguém respondeu, com o tempo de espera; contador no menu | abrir a conversa | P1 | `GET /api/atendimento/aguardando` |
  | **Configurar a IA** | instruções, informações da clínica (serviços, preços, perguntas frequentes), como a IA responde, horário, mensagem ao passar para a equipe, aviso de espera | os mesmos campos (D6) | P2 | `GET/PUT /api/cliente/atendimento/{numero_id}` (nova) |
  | **Meu WhatsApp** | o número, conectado ou não, desde quando, a última mensagem recebida | conectar (QR), reconectar | P2 | `GET /api/numeros`, `conectar-novo`, `{id}/qr`, `{id}/status`, `{id}/reconectar` (reaproveitadas; D8) |
  | **Plano e pagamento** | a faixa da A1, "Minha assinatura" (plano, valor, próximo vencimento, histórico, link da fatura: só o responsável), o uso da IA no mês (D9) | pagar pelo link do Asaas; cancelar e trocar cartão: "fale com a gente" (D11) | P3 | `GET /api/conta/cobranca` (A1) e `GET /api/cliente/uso` (nova) |
  | **Ajuda** | vídeos curtos e textos | — | P3 | nenhuma (conteúdo no front, D13) |
  | **Equipe da clínica** | os usuários da clínica, perfil, ativo, último acesso | convidar, mudar o perfil, desativar, gerar senha nova (só o responsável) | P4 | `/api/cliente/usuarios*` (novas) |
  | **Minha conta** | nome, login, termos aceitos (C1) | trocar a própria senha | P1 | `POST /api/auth/senha`, `GET /api/conta/aceites` (reaproveitadas) |
  | **Logo e nome** | no topo de toda tela; "Deu Retorno" discreto no rodapé | o responsável troca o logo e o nome de exibição | P3 | `GET/PUT /api/cliente/identidade`, `GET /api/cliente/identidade/logo` (novas) |

  **Nunca aparece para o cliente:** Sugestões da IA (sombra), envio em massa, conversas (técnico), logs, documentação
  técnica, integração, assistente técnica, auditoria, comandos, papel do número, provedor e modelo da IA, custo em
  dólar, limites técnicos (agrupamento, carência, máximos), grupo interno, ativar/desativar, desconectar e excluir
  número, e qualquer dado da camada da equipe (membros, acessos, motivos internos de cortesia, baixa ou suspensão). O
  menu do cofre traz **Retomadas** e **Agenda**: entram no menu só quando o bloco "atendimento que vende" as criar (o
  menu é montado pelo que o `GET /api/cliente/painel` diz que existe; nesta spec, não aparecem).
- **D5 (confirmada pelo dono em 2026-11-26): barreira das funções técnicas, no servidor e sem chave.** Para
  usuários de cliente que **não** é o da instalação, as funções técnicas nunca valem, mesmo gravadas: `conversas`,
  `atendimento_config`, `atendimento_sombra`, `atendimento_envio_massa`, `atendimento_integracao`,
  `atendimento_assistente`, `logs`. `Permissoes.conferir` responde o `403 {"detail": "<função>"}` de hoje, e
  `POST/PUT /api/usuarios` (equipe) e as rotas da P4 recusam gravá-las para esses usuários com `422`. Funções do
  cliente: `numeros` (com as operações da D8), `atendimento_indicadores`, `atendimento_conversas`, `atendimento_envio`,
  `atendimento_fila`, `atendimento_bloqueios`, `atendimento_exclusao`, `conta` (C1) e as novas `cliente_config` (P2) e
  `cliente_equipe` (P4). **Isso muda a lista da C D13**: sai `atendimento_sombra` e `atendimento_config`, entra
  `cliente_config` (registrado nas pendências; a C1 ainda não foi implementada). A barreira fica **ligada sempre**
  (não depende da chave da D3): hoje não existe cliente além da instalação, então nada muda em produção, e um cliente
  criado pela C1 nunca alcança o `PUT .../config` inteiro (modelo de IA caro, comandos, `limite_diario_usd`). A equipe
  ("ver como") continua alcançando tudo, como `master` (F4 D7). Justificativa: "as telas técnicas ficam só para a equipe"
  precisa valer na API, não só no menu; o painel esconder um botão não é trava.
- **D6 (confirmada pelo dono em 2026-11-26): Configurar a IA é uma rota estreita, não o `PUT .../config` de hoje.**
  `GET/PUT /api/cliente/atendimento/{numero_id}` (função `cliente_config`), com só estes campos, gravados pelo mesmo
  caso de uso de hoje (`GravacaoDaConfig`), que mantém o resto da config como está:
  - `como_responde`: `ia_primeiro` ("a IA responde primeiro"), `humano_primeiro` ("a equipe responde primeiro; a IA
    cobre a demora"), `so_fora_do_horario` ("a IA só fora do horário"), `desligado` ("IA pausada neste número"). A
    `sombra` não é oferecida: se o número estiver em `sombra` (configurada pela equipe), o campo vem como `"acompanhado"`
    e só a equipe muda;
  - `instrucoes` (`ia_instrucoes`, até o teto de hoje) e `informacoes` (`ia_base`: serviços, preços, perguntas
    frequentes);
  - `horario` (`horario_json`) e `fuso` (lista fechada de fusos do Brasil);
  - `mensagem_ao_passar` (`mensagem_transferencia`) e `avisar_sem_resposta_min` (`alerta_sem_resposta_min`).
  As validações são as de hoje (mesmos `422`); o `PUT` com `como_responde` diferente de `desligado` sem provedor
  configurado dá o `422` de hoje ("fale com a gente" na tela). Cada gravação vai para a auditoria do cliente pelo
  mecanismo de hoje. Justificativa: o cliente edita o que é dele (o que a IA sabe e quando responde) e a equipe guarda o
  que custa dinheiro ou quebra o atendimento.
- **D7 (confirmada pelo dono em 2026-11-26): os números da promessa no Início.** `GET /api/cliente/inicio?dias=7|30`
  (função `atendimento_indicadores`), calculado pelo `CalculoDosIndicadores` da spec 15 sob o RLS, sem SQL novo de
  agregação. Corpo:
  `{periodo: {desde, ate}, atendidas, fora_do_horario, primeira_resposta_mediana_s, esperando_agora, sem_resposta_agora,
  passadas_para_a_equipe, anterior: {atendidas, fora_do_horario, primeira_resposta_mediana_s}, retomadas: null,
  proximos_passos: null}`. `retomadas` e `proximos_passos` (agendamentos) ficam `null` até o bloco "atendimento que
  vende" e a tela mostra "em breve" sem número inventado. Sem telefone, sem nome de contato, sem `jid`. O "aha"
  (o cofre não define) é a decisão da sessão: o card **"atendidas fora do horário"** em destaque, com a frase "N
  clientes foram atendidos enquanto a clínica estava fechada" (é o número que o playbook usa no dia 3 e na conta em
  reais). Sem CSV nem mapa de calor nem saúde do sistema para o cliente (são da Visão geral da equipe). Atualiza a cada
  60 s, como a spec 15.
- **D8 (decisão da sessão, confirmada pelo dono em 2026-11-26): Meu WhatsApp reaproveita as rotas de número, com operações limitadas.** Para cliente que não
  é o da instalação, além do portão da C D14 (prefixo, 1 número, termo de risco): `DELETE /api/numeros/{id}`,
  `PATCH /api/numeros/{id}` (ativar/desativar, apelido), `POST .../desconectar` e `POST .../sincronizar-webhook`
  respondem `403 {"detail": "master"}` para usuário do cliente (só a equipe). `conectar-novo`, `qr`, `status` e
  `reconectar` seguem como hoje. A tela preenche o nome da instância sozinha (C D14) e nunca mostra a palavra
  "instância". **Número desconectado** (o cofre não fala nisso): faixa vermelha no shell "Seu WhatsApp está
  desconectado: a IA não está respondendo. Reconectar", lida do `GET /api/numeros` que o shell já consulta a cada 15 s;
  sem e-mail nem WhatsApp de aviso nesta entrega (pendência para o bloco de suporte). Justificativa: o cliente precisa
  conectar e reconectar sozinho com o celular na mão; apagar ou desligar o número é decisão com a equipe.
- **D9 (confirmada pelo dono em 2026-11-26): uso e limites (F3b) sem dólar.** `GET /api/cliente/uso` (função
  `conta`): `{mes: "AAAA-MM", respostas_da_ia, franquia, situacao: "normal"|"alto"|"no_limite"}`.
  - `respostas_da_ia`: contagem das `mensagem_enviada` da IA no mês do fuso, sob o RLS;
  - `franquia`: `assistente.painel-cliente.franquia-respostas` (padrão `3000`, o Essencial do playbook) ou `null`;
    **só informa**, não bloqueia (quem bloqueia é o custo da F3b);
  - `situacao`: `alto` quando existe `aviso_de_limite` de `custo_ia_mes` a 80% no mês; `no_limite` a 100% (a IA está
    passando as conversas para a equipe da clínica, F3 D14). Na tela: "Seu uso está alto este mês" / "A IA atingiu o
    limite do plano neste mês e está passando as conversas para a sua equipe. Fale com a gente".
  O cliente **nunca** vê o custo em dólar, o valor do limite, mensagens por hora nem envio em massa. Justificativa: o
  cliente compra respostas, não tokens; mostrar o custo expõe a margem e confunde.
- **D10 (decisão da sessão): celular primeiro.** O `ShellDoCliente` é desenhado para 360 px e cresce para o computador:
  - no celular, **barra inferior** com quatro itens (Início, Conversas, Esperando você com contador, Mais) e o resto em
    "Mais" (Configurar a IA, Meu WhatsApp, Plano e pagamento, Equipe da clínica, Ajuda, Minha conta, Sair); a partir de
    1024 px, menu lateral com os mesmos itens;
  - topo com o logo e o nome da clínica (P3; antes disso, o nome do cliente), as faixas (cobrança, WhatsApp desconectado,
    uso) empilhadas, uma por vez em ordem de gravidade;
  - alvos de toque de 44 px, números com `tabular-nums`, nenhuma rolagem horizontal, conversa em tela cheia no celular
    com "voltar";
  - rotas do front: `/cliente` (Início), `/cliente/conversas`, `/cliente/conversas/:id`, `/cliente/esperando`,
    `/cliente/configurar` (P2), `/cliente/whatsapp` (P2), `/cliente/plano` (P3), `/cliente/ajuda` (P3),
    `/cliente/equipe` (P4), `/cliente/conta`. Em `modo: "cliente"`, toda rota fora de `/cliente/...`, `/senha`,
    `/login` e `conta/*` (C) redireciona para `/cliente`; em `modo: "operacao"`, `/cliente/...` redireciona para a
    tela inicial de hoje.
  Sem PWA nem notificação no celular nesta entrega.
- **D11 (confirmada pelo dono em 2026-11-26): plano e pagamento.** A tela é a "Minha assinatura" da A1 (`conta/assinatura`),
  movida para `/cliente/plano` dentro do shell do cliente, com o uso da D9 em cima. Cancelar, trocar cartão e mudar a
  forma de pagamento **não** entram na primeira versão: a tela mostra "Para cancelar ou mudar a forma de pagamento,
  fale com a gente" com o contato do suporte (configurável) e, quando há fatura em aberto, o botão "Pagar" com o link
  do Asaas (A2). A faixa do shell é a da A1 D3, lida de `GET /api/conta/cobranca` (`404` ou `{"estado": null}` = sem
  faixa). Cliente `suspenso` entra, vê a faixa "IA pausada; as mensagens continuam guardadas", lê as conversas e pode
  configurar (a IA não responde até pagar, F4 D14). Justificativa: o cancelamento a pedido na A é feito pela equipe no
  fim do período (A D6, recomendada); um botão de cancelar sozinho no lançamento é risco de perder cliente sem conversa.
- **D12 (confirmada pelo dono em 2026-11-26): mensagens prontas ficam para depois do lançamento (P5 opcional).** O
  cofre diz que, no lançamento, "o atendente responde no próprio WhatsApp e o painel acompanha"; mensagens prontas só
  servem a quem responde pelo painel. Se o dono quiser já: tabela de negócio `mensagem_pronta` (`tenant_id`, `id`,
  `titulo` até 60, `texto` até 1000, `ordem`, `criado_em`, `atualizado_em`; RLS e política padrão; no máximo 30 por
  cliente), rotas `GET/POST /api/cliente/mensagens-prontas`, `PUT/DELETE /api/cliente/mensagens-prontas/{id}` (função
  `cliente_config`), e um botão "Mensagens prontas" na caixa de resposta da conversa, que só preenche o texto (o envio
  continua o `POST .../mensagens` de hoje).
- **D13 (decisão da sessão): Ajuda sem backend.** A tela lê um `ajuda.json` empacotado no front
  (`frontend/public/ajuda/cliente.json`: título, texto curto e link do vídeo não listado de cada tópico: conectar o
  número, configurar a IA, assumir uma conversa, ler o Início), com o contato do suporte. Vídeo abre em nova aba
  (nenhum `iframe` de terceiro no painel). Os textos e vídeos são da Ju; a spec entrega a tela com conteúdo de exemplo.
- **D14 (confirmada pelo dono em 2026-11-26): primeiros passos (P2).** Calculados no `GET /api/cliente/painel`, sem
  marcar à mão o que dá para conferir:
  1. aceitar o termo de risco da conexão (C1; aceito = feito);
  2. conectar o WhatsApp (algum número do cliente `open`);
  3. revisar as instruções da IA (`painel_do_cliente.instrucoes_revisadas_em`, gravado na primeira vez que a pessoa
     salva Configurar a IA ou toca "revisei");
  4. fazer uma conversa de teste (existe ao menos uma `mensagem_enviada` da IA no cliente).
  "Ligar a agenda" entra quando o bloco da agenda existir. Some do Início quando os quatro estão feitos ou quando o
  responsável toca "dispensar" (`primeiros_passos_dispensados_em`). Tabela de negócio `painel_do_cliente` (`tenant_id`
  PK, `instrucoes_revisadas_em`, `primeiros_passos_dispensados_em`, `atualizado_em`; RLS e política padrão; a aplicação
  com `SELECT, INSERT, UPDATE`) na `V21`.
- **D15 (confirmada pelo dono em 2026-11-26): logo e nome (P3).** `V22` acrescenta a `painel_do_cliente`:
  `nome_exibicao` (até 60), `logo` (`bytea`, até 256 KiB), `logo_tipo` (`image/png`, `image/jpeg`, `image/webp`; **sem
  SVG**, que carrega script), `logo_sha256`. `PUT /api/cliente/identidade` (JSON com o logo em base64, só o responsável)
  confere tipo pelos bytes (não pelo nome), tamanho e dimensões (até 1024×1024); `GET /api/cliente/identidade/logo`
  devolve a imagem com `Content-Type` gravado, `X-Content-Type-Options: nosniff`, `Content-Disposition: inline` e
  `ETag` pelo hash. Sem logo, o topo mostra o nome. Justificativa: guardar no banco do cliente mantém o RLS e o backup
  sem disco novo na VPS.
- **D16 (confirmada pelo dono em 2026-11-26): equipe da clínica (P4).** Só o **responsável da conta** (C1; função
  `cliente_equipe` editar, que só ele recebe) gerencia. Rotas `GET/POST /api/cliente/usuarios`,
  `PUT /api/cliente/usuarios/{id}`, `POST /api/cliente/usuarios/{id}/senha` (sem `DELETE`: desativa por `ativo =
  false`, o histórico de auditoria fica). Em vez da grade de funções, **dois perfis prontos**:
  - **Recepção**: `atendimento_conversas` editar, `atendimento_envio` editar, `atendimento_fila` ver,
    `atendimento_bloqueios` ver, `atendimento_indicadores` ver;
  - **Gestão**: tudo da recepção, mais `cliente_config` editar, `numeros` editar, `atendimento_bloqueios` editar,
    `conta` ver.
  O responsável fica com tudo (inclusive `atendimento_exclusao` e `cliente_equipe`) e não pode se desativar nem tirar a
  própria gestão. Novo usuário: login = e-mail (regra da C D3), senha temporária mostrada uma vez com troca
  obrigatória (o fluxo de hoje de `/api/usuarios/{id}/senha`); quando o e-mail da C2 estiver ligado, convite por e-mail.
  Limite por plano: coluna `usuarios` em `limite_do_cliente` (`V23`; `NULL` = sem limite), padrão
  `assistente.limites.padrao.usuarios=3` (Essencial: "dono ou 1–2 pessoas"); acima, `409 {"detail":
  "limite_de_usuarios"}`. O cliente da instalação não tem a tela (fica `/usuarios` do `master`). Justificativa: o cofre
  §4.2 diz que a equipe do cliente "continua sendo convidada por ele"; perfis prontos evitam que a dona da clínica
  precise entender 10 funções.
- **D17 (confirmada pelo dono em 2026-11-26): dado de saúde nas conversas de estética.** O cliente é o controlador
  dos dados dos pacientes dele (playbook §5) e vê as próprias conversas inteiras. O que esta spec acrescenta:
  1. **Quem vê conversa**: só quem tem `atendimento_conversas` (os perfis da D16); um usuário sem ela não vê nem a
     prévia da última mensagem na lista nem no Início (o Início só tem números).
  2. **Nada em cache**: as respostas de conversas, mensagens e imagens das rotas reaproveitadas passam a sair com
     `Cache-Control: no-store` (hoje não têm; é cabeçalho, não muda corpo nem status); a imagem fica só em `blob:` na
     memória da aba e é revogada ao sair da conversa.
  3. **Sessão no celular**: o token do cliente vale o mesmo de hoje (12 h, renovável); "Sair" no menu "Mais" apaga o
     `localStorage`; nenhuma mensagem de conversa vai para `localStorage`, `sessionStorage` ou título da aba.
  4. **"Ver como" com dado de saúde**: abrir o **detalhe** de uma conversa (`GET /api/atendimento/conversas/{id}`)
     durante um acesso da equipe grava uma linha na auditoria do cliente (`metodo 'GET'`, `alvo {"conversa_id": N}`,
     `login 'equipe:<login>'`). É uma exceção à F4 D10 ("leituras não viram linha"), só para essa rota e só em sessão de
     acesso: a lista e as consultas periódicas continuam sem linha. **Confirmar com o dono** (a D10 da F4 foi confirmada
     por ele).
  5. **Excluir dados do contato** (LGPD) fica só com o responsável, com confirmação que digita o final do telefone.
  6. **Nada novo vai ao modelo**: a regra "a IA não orienta sobre saúde nem registra histórico clínico" é do modelo do
     nicho (bloco "atendimento que vende"); esta spec não mexe em prompt.
  Sem máscara de conteúdo para o próprio cliente: mascarar o que a clínica precisa ler para atender quebraria o
  atendimento e não é exigência do acordo de dados.
- **D18 (decisão da sessão, confirmada pelo dono em 2026-11-26): "ver como" mostra o painel do cliente.** Numa sessão de acesso da equipe a um cliente que
  não é o da instalação, o `GET /api/cliente/painel` devolve `modo: "cliente"` e `ver_como: {modo: "ver"|"editar"}`; o
  front mostra o shell do cliente (o que a clínica vê) e um link "Telas da equipe" para o shell de operação no mesmo
  cliente. A faixa fixa "você está vendo como", a aba separada e a confirmação de editar continuam do bloco de suporte
  (F4, fora do escopo); aqui só uma etiqueta discreta "Equipe Deu Retorno" no topo para não confundir quem opera.
- **D19 (decisão da sessão): contrato.** Só rotas novas, todas `@SoNoAtendimento`, no `openapi-atendimento.json`; o
  `openapi-pessoal.json` não muda. Rotas existentes mudam só para usuários de cliente que não é o da instalação (o
  `403` da D5 e da D8, o `422` ao gravar função técnica para eles) e no cabeçalho `Cache-Control: no-store` da D17.2.
  `/api/eu` e o login não mudam. O painel ganha as telas na mesma fatia que as rotas (garantia 1). Novas funções no
  catálogo: `cliente_config` (P2) e `cliente_equipe` (P4), com rótulos na linguagem do dono.
- **D20 (decisão da sessão): onde mora o código.** Módulo novo `cliente/` (controladores `PainelDoClienteController`,
  `InicioController`, `AtendimentoDoClienteController`, `UsoController`, `IdentidadeController`,
  `EquipeDaClinicaController`), que **chama** os casos de uso de hoje (`CalculoDosIndicadores`, `GravacaoDaConfig`,
  `ConsumoDoCliente`, o de usuários) e não copia SQL. A barreira da D5 em `base/seguranca/` (`FuncoesDoCliente`), a da
  D8 no portão de números da C1. Nenhum SQL do schema `equipe` (F4 D3): o responsável e o cliente da instalação vêm de
  funções que já existem ou da C1.

## Escopo

### P1 — o painel do cliente existe (sem migração)
1. `assistente.painel-cliente.ativo` (D3) e `GET /api/cliente/painel` → `{modo, cliente: {nome}, responsavel, ver_como,
   menu: [...], primeiros_passos: null}`.
2. `base/seguranca/FuncoesDoCliente` e a barreira da D5 em `Permissoes` e na gravação de usuários (equipe e
   `/api/usuarios`).
3. `GET /api/cliente/inicio` (D7).
4. `Cache-Control: no-store` nas rotas de conversa, mensagens e imagem (D17.2); a linha de auditoria do detalhe em
   sessão de acesso (D17.4, se o dono confirmar).
5. Front: `cliente/` com `ShellDoCliente` (D10), Início, Conversas e Esperando você com os componentes de hoje em modo
   cliente (rótulos da D4, ações técnicas escondidas), Minha conta com a troca de senha (`/senha` de hoje dentro do
   shell), faixa de cobrança da A1 e o redirecionamento por modo; `EuService` ganha o modo lido do `/api/cliente/painel`.
6. Docs: `openapi-atendimento.json`, `rotas-entre-clientes.json` (as rotas novas como "do cliente"), pendências.

### P2 — Configurar a IA e Meu WhatsApp (`V21`)
1. `V21__painel_do_cliente.sql`: tabela de negócio `painel_do_cliente` (D14) com RLS e a política padrão.
2. Função `cliente_config`; `GET/PUT /api/cliente/atendimento/{numero_id}` (D6); `POST /api/cliente/primeiros-passos`
   `{acao: "revisei"|"dispensar"}`.
3. Restrições de número da D8 no portão da C1.
4. Primeiros passos no `GET /api/cliente/painel` (D14).
5. Front: Configurar a IA (formulário em passos curtos no celular, com prévia do horário), Meu WhatsApp (QR em tela
   cheia, estado, reconectar; termo de risco antes de conectar, da C1), faixa "WhatsApp desconectado", cartão de
   primeiros passos no Início.
6. A C D13 passa a usar `cliente_config` no lugar de `atendimento_config` e `atendimento_sombra` (se a C1 já estiver na
   `main`, uma migração de dados na `V21` troca as permissões gravadas dos responsáveis de clientes que não são o da
   instalação).

### P3 — Plano e uso, logo e nome, Ajuda (`V22`)
1. `V22__identidade_do_cliente.sql`: colunas da D15 em `painel_do_cliente`.
2. `GET /api/cliente/uso` (D9); `GET/PUT /api/cliente/identidade`, `GET /api/cliente/identidade/logo` (D15).
3. Front: `/cliente/plano` (a "Minha assinatura" da A1 dentro do shell, mais o uso), logo e nome no topo, rodapé "Deu
   Retorno", `/cliente/ajuda` (D13) com `frontend/public/ajuda/cliente.json` de exemplo.

### P4 — Equipe da clínica (`V23`)
1. `V23__usuarios_por_cliente.sql`: coluna `usuarios` em `limite_do_cliente` (D16).
2. Função `cliente_equipe`; rotas `/api/cliente/usuarios*` (D16) com os perfis prontos; o responsável recebe
   `cliente_equipe` editar (na `V23`, para os responsáveis que já existem; na C1, para os novos).
3. Front: `/cliente/equipe` (lista, convidar, perfil, desativar, senha temporária mostrada uma vez com "copiar").

### P5 — Mensagens prontas (`V24`, só se o dono quiser agora)
1. Tabela, rotas e botão da D12.

## Fora do escopo
- Retomadas, agenda (Google Agenda), próximos passos marcados, modelo do nicho, modo acompanhado ("a IA sugere, a
  clínica aprova") e a regra de saúde no prompt: bloco "atendimento que vende". O Início deixa os campos `null`.
- Relatório do teste (dias 3, 10 e 20) e relatório mensal com logo: bloco de relatórios.
- Faixa fixa "você está vendo como", aba separada e confirmação de editar no "ver como"; lista de clientes e ficha:
  bloco de suporte.
- Cancelar, trocar cartão ou mudar forma de pagamento pelo painel (D11); troca de plano e cupom (fase 5).
- Aviso por e-mail ou WhatsApp de número desconectado ou uso alto (D8, D9).
- PWA, notificação no celular, app nativo, modo escuro próprio do painel do cliente.
- Uma pessoa em vários clientes (C D3); papéis além dos dois perfis prontos.
- Mudar as telas da operação de hoje (o shell de operação fica como está) e o PESSOAL.
- Exportação e exclusão de todos os dados do cliente a pedido (LGPD por cliente).
- Vitrine, adicionais e o PESSOAL do dono da clínica (ideia futura da fundação).

## Arquivos e interfaces
- Migrações (reservadas): `V21__painel_do_cliente.sql` (P2), `V22__identidade_do_cliente.sql` (P3),
  `V23__usuarios_por_cliente.sql` (P4), `V24__mensagens_prontas.sql` (P5, opcional). Cada uma só acrescenta (a imagem
  anterior roda sobre ela; `versao_compativel_com` e o rótulo `br.com.confirmia.flyway` acompanham). Tabelas novas são
  de negócio (`tenant_id` + RLS + política padrão; o `CatalogoDoIsolamentoTest` as alcança sozinho).
- Pacotes: `cliente/` (controladores da D20), `base/seguranca/FuncoesDoCliente`; alterados
  `base/seguranca/{Permissoes,CatalogoDePermissoes}`, `sessao/UsuariosController` (barreira), o portão de números da C1,
  `atendimento/painel/ConversasDoAtendimentoController` (cabeçalho e auditoria do detalhe em acesso).
- Rotas novas (todas `@SoNoAtendimento`; erros `{"detail": ...}` como hoje; `404` com a chave desligada, menos
  `GET /api/cliente/painel`):

  | Fatia | Rota | Quem | Resposta |
  |---|---|---|---|
  | P1 | `GET /api/cliente/painel` | qualquer sessão (`LIVRE`) | `200 {modo: "cliente"\|"operacao", cliente: {nome, nome_exibicao, tem_logo}, responsavel: bool, ver_como: null\|{modo}, menu: [str], primeiros_passos: null\|[{passo, feito}]}` |
  | P1 | `GET /api/cliente/inicio?dias=7\|30` | `atendimento_indicadores` ver | `200` (D7); `422` `dias` fora da lista |
  | P2 | `GET /api/cliente/atendimento/{numero_id}` | `cliente_config` ver | `200 {como_responde, instrucoes, informacoes, horario, fuso, mensagem_ao_passar, avisar_sem_resposta_min}`; `404` número de outro cliente ou inexistente |
  | P2 | `PUT /api/cliente/atendimento/{numero_id}` | `cliente_config` editar | `200` (o mesmo corpo); `422` (validações de hoje; `acompanhado` não é gravável) |
  | P2 | `POST /api/cliente/primeiros-passos` `{acao}` | `cliente_config` editar (revisei) ou responsável (dispensar) | `204`; `422` |
  | P3 | `GET /api/cliente/uso` | `conta` | `200 {mes, respostas_da_ia, franquia, situacao}` |
  | P3 | `GET /api/cliente/identidade`; `PUT` `{nome_exibicao, logo_base64\|null}` | qualquer usuário do cliente / responsável | `200`; `413` logo grande; `415` tipo; `422` |
  | P3 | `GET /api/cliente/identidade/logo` | qualquer usuário do cliente | `200 image/*`; `404` sem logo |
  | P4 | `GET /api/cliente/usuarios`; `POST` `{nome, email, perfil}` | `cliente_equipe` ver / editar | `200 [{id, nome, login, perfil, ativo, ultimo_login_em}]`; `201 {id, login, senha_temporaria}`; `409` login repetido ou `limite_de_usuarios`; `422` |
  | P4 | `PUT /api/cliente/usuarios/{id}` `{nome, perfil, ativo}`; `POST .../{id}/senha` | `cliente_equipe` editar | `200`; `404` usuário de outro cliente; `409` mexer no próprio responsável |
  | P5 | `GET/POST /api/cliente/mensagens-prontas`; `PUT/DELETE .../{id}` | `cliente_config` | `200`/`201`/`204`; `409` acima de 30 |

  Rotas reaproveitadas sem mudança de corpo: `/api/atendimento/conversas*`, `/api/atendimento/aguardando`,
  bloqueios, `DELETE /api/atendimento/contatos/...`, `/api/numeros` (lista, `conectar-novo`, `qr`, `status`,
  `reconectar`), `POST /api/auth/senha`, `/api/conta/cobranca` (A1), `/api/conta/aceites` e `/api/conta/termos` (C1).
- Configuração (ADR-010): `assistente.painel-cliente.ativo` (`false`), `assistente.painel-cliente.franquia-respostas`
  (`3000`), `assistente.painel-cliente.contato-suporte` (texto e link), `assistente.limites.padrao.usuarios` (`3`).
  Nenhum segredo novo.
- Front (`frontend/src/app/cliente/`): `shell-do-cliente.ts`, `inicio.page.ts`, `configurar.page.ts`,
  `whatsapp.page.ts`, `plano.page.ts`, `ajuda.page.ts`, `equipe.page.ts`, `conta.page.ts`, `painel-do-cliente.service.ts`,
  `rotulos-do-cliente.ts` (estados, motivos de transferência e modos na linguagem do dono); `app.routes.ts` com as rotas
  `/cliente/...` e o guarda de modo; `frontend/public/ajuda/cliente.json`.

## Critérios de aceite

P1
- **CAP.1** Dada a chave desligada, quando qualquer sessão chama `GET /api/cliente/painel`, então `modo: "operacao"`; as
  outras rotas `/api/cliente/*` dão `404`; o painel abre as telas de hoje, idênticas (golden e testes do front de hoje
  passam sem mudança).
- **CAP.2** Dada a chave ligada e um usuário do cliente da instalação (ou um membro da equipe sem acesso), quando entra,
  então `modo: "operacao"` e as telas de hoje; dado um usuário de um cliente B que não é o da instalação, então
  `modo: "cliente"`, o front abre `/cliente` e qualquer rota de operação digitada redireciona para `/cliente`.
- **CAP.3** Dado um usuário de B com **todas** as funções gravadas (inclusive as técnicas, por SQL), quando chama cada
  rota das funções técnicas da D5, então `403 {"detail": "<função>"}`; quando a equipe ou o `master` tenta gravar uma
  função técnica para ele por `/api/usuarios`, então `422`; o usuário do cliente da instalação com as mesmas funções
  continua passando (a suíte de hoje não muda).
- **CAP.4** Dado o cliente B com conversas dentro e fora do horário, transferências e uma conversa esperando, quando o
  usuário de B chama `GET /api/cliente/inicio?dias=7`, então os números batem com os da `GET /api/atendimento/indicadores`
  do mesmo período (mesma fonte), `retomadas` e `proximos_passos` são `null`, e o corpo não tem telefone, nome nem `jid`;
  os números de A nunca entram.
- **CAP.5** Dada a tela Conversas no modo cliente, quando a usuária abre uma conversa, então vê as mensagens e os eventos
  de transferência com os rótulos da D4 (nenhuma das palavras proibidas da D4 no DOM), e "Eu respondo", "Devolver à IA"
  e "Pausar a IA nesta conversa" chamam o `POST .../estado` de hoje com `humano`, `ia` e `silenciada`; sem
  `atendimento_conversas` editar, os botões não aparecem e a rota dá o `403` de hoje.
- **CAP.6** Dadas as rotas de conversa, mensagens e imagem, então respondem com `Cache-Control: no-store` e o corpo de
  hoje; nenhuma mensagem é gravada em `localStorage`/`sessionStorage`; "Sair" apaga o token.
- **CAP.7** Dada uma sessão de acesso da equipe (`ver`) a B, quando abre o detalhe de uma conversa, então a auditoria de B
  tem uma linha `GET` com `alvo {"conversa_id": N}` e `login 'equipe:<login>'`, e a lista de conversas não gera linha;
  `GET /api/cliente/painel` devolve `modo: "cliente"` e `ver_como: {modo: "ver"}` (só se o dono confirmar a D17.4;
  senão, o CA fica só com o `ver_como`).
- **CAP.8** Dada a A1 na `main` e B com assinatura `atrasada`, quando a usuária entra, então a faixa da A1 aparece no
  shell do cliente; sem a A1 (rota `404`) ou com `{"estado": null}`, nenhuma faixa e nenhum erro na tela.
- **CAP.9** Dado o shell do cliente a 360 px de largura, então a barra inferior tem Início, Conversas, Esperando você
  (com contador) e Mais; nenhum alvo de toque tem menos de 44 px; nenhuma rolagem horizontal; a 1024 px, menu lateral.
- **CAP.10** Dado um usuário de B com `trocar_senha = true`, quando entra, então só a troca de senha abre (regra de hoje),
  dentro do shell do cliente; depois da troca, cai no Início.

P2
- **CAP.11** Dado `PUT /api/cliente/atendimento/{n}` com os campos da D6, então só esses campos mudam na config do número
  (os outros, conferidos coluna a coluna, ficam iguais), a auditoria de B tem a linha, e as validações e os `422` são os
  de hoje; `como_responde: "sombra"` ou `"acompanhado"` dá `422`; número em `sombra` volta como `"acompanhado"` no `GET`.
- **CAP.12** Dado um número de A, quando um usuário de B chama `GET` ou `PUT /api/cliente/atendimento/{id de A}`, então
  `404` e nada muda em A.
- **CAP.13** Dado um usuário de B com `numeros` editar, quando chama `DELETE`, `PATCH`, `desconectar` ou
  `sincronizar-webhook` de um número dele, então `403 {"detail": "master"}` sem chamar a Evolution falsa; `conectar-novo`,
  `qr`, `status` e `reconectar` funcionam (com o portão da C1); para o cliente da instalação, nada muda.
- **CAP.14** Dados os primeiros passos, quando o termo é aceito, o número fica `open` na Evolution falsa, a configuração é
  salva e a IA envia a primeira mensagem, então cada passo vira `feito` no `GET /api/cliente/painel`; "dispensar" esconde o
  cartão; um passo de B nunca aparece feito por causa de A.
- **CAP.15** Dado o número de B `close` na Evolution falsa, quando o shell consulta `GET /api/numeros`, então aparece a faixa
  "Seu WhatsApp está desconectado" com o botão de reconectar; ao voltar a `open`, a faixa some.
- **CAP.16** Dada a C1 na `main` com responsáveis já gravados com `atendimento_config`/`atendimento_sombra`, quando a `V21`
  roda, então eles passam a ter `cliente_config` editar e não têm mais as duas; os usuários do cliente da instalação não
  mudam.

P3
- **CAP.17** Dado B com 120 respostas da IA no mês e sem aviso, então `GET /api/cliente/uso` dá `{respostas_da_ia: 120,
  franquia: 3000, situacao: "normal"}`; com `aviso_de_limite` a 80%, `alto`; a 100%, `no_limite`; o corpo nunca tem valor
  em dólar nem o valor do limite; o mês segue o fuso do `Clock`.
- **CAP.18** Dado `PUT /api/cliente/identidade` com PNG, JPEG ou WebP válidos até 256 KiB, então o logo é gravado e
  `GET .../logo` devolve os mesmos bytes com `nosniff` e `ETag`; SVG, HTML disfarçado de `.png`, arquivo maior ou imagem
  maior que 1024×1024 são recusados (`415`/`413`/`422`); um usuário que não é o responsável recebe `403`.
- **CAP.19** Dada a tela Plano e pagamento, então o responsável vê a "Minha assinatura" da A1 e o uso; outro usuário vê só a
  faixa e o uso; não há botão de cancelar nem de trocar cartão, só o contato do suporte.
- **CAP.20** Dada a Ajuda, então cada tópico do `cliente.json` aparece com o link do vídeo abrindo em nova aba
  (`rel="noopener"`), sem `iframe`.

P4
- **CAP.21** Dado o responsável de B, quando convida um usuário com o perfil Recepção, então nasce um `painel_usuario` em
  B com exatamente as funções do perfil, `trocar_senha = true`, a senha temporária na resposta uma vez (`no-store`, fora de
  log e auditoria); acima do limite de usuários, `409 limite_de_usuarios`; login repetido em qualquer cliente ou na equipe,
  o `409` de hoje.
- **CAP.22** Dado um usuário de B que não é o responsável, quando chama as rotas da P4, então `403`; o responsável não
  consegue se desativar nem tirar a própria gestão (`409`); `PUT` em usuário de A dá `404`; desativar derruba a sessão
  aberta dele (`versao_sessao`).

P5 (se entrar)
- **CAP.23** Dadas até 30 mensagens prontas de B, então a caixa de resposta lista as de B e só preenche o texto; a 31ª dá
  `409`; A nunca lê as de B.

Todas
- **CAP.24** Dada a suíte inteira, quando roda, então passa; os `openapi-*.json` mudam só pelas rotas novas da fatia (e o
  cabeçalho da D17.2); `ContratoDasRotas*Test` verde; o `CatalogoDoIsolamentoTest` aceita as tabelas novas com RLS; a
  linha de base do ArchUnit e dos avisos não cresce.
- **CAP.25** Dado um usuário de B com todas as funções do cliente, quando percorre **cada** rota dos dois contratos, então
  nenhuma resposta tem dado de A nem de tabela do schema `equipe` (sentinelas como na F4 CAF4.17).

## Testes exigidos
Nenhum teste fala com rede: Evolution, Asaas, Resend e Anthropic falsos no processo; Postgres de Testcontainers; `Clock`
fixo.
- CAP.1/CAP.2 → `cliente/PainelDoClienteControllerTest` (chave ligada e desligada; usuário de A da instalação, de B,
  membro sem acesso, sessão de acesso) e, no front, `cliente/spec-modo.spec.ts` (guarda de modo e redirecionamentos com
  `HttpTestingController`; `404` no PESSOAL vira `operacao`).
- CAP.3 → `base/seguranca/FuncoesDoClienteTest` parametrizado pelo catálogo (cada função técnica × cada rota dela, lido
  do `CatalogoDePermissoes`, não de lista à mão) e `sessao/UsuariosComFuncaoTecnicaTest`.
- CAP.4 → `cliente/InicioControllerTest` com A e B semeados e comparação com a `IndicadoresController` do mesmo período;
  varredura do corpo por telefone e `jid`.
- CAP.5 → `cliente/spec-conversa-cliente.spec.ts` (rótulos, palavras proibidas no DOM, ações chamando o `estado` certo,
  botões escondidos sem permissão).
- CAP.6 → `atendimento/painel/ConversasSemCacheTest` (cabeçalho, corpo igual ao golden) e teste do front que espiona
  `Storage.prototype.setItem`.
- CAP.7 → `cliente/VerComoNoPainelDoClienteTest` (sessão de acesso pela rota da F4; auditoria de B como superusuário).
- CAP.8 → teste do front com a `/api/conta/cobranca` respondendo `404`, `{"estado": null}` e `atrasada`.
- CAP.9 → `cliente/spec-shell-celular.spec.ts` (jsdom com `matchMedia` a 360 e 1024; altura mínima dos alvos pelas classes
  do `otz`) e o smoke de tela da verificação ponta a ponta (screenshot a 360 px).
- CAP.10 → teste do front com `trocar_senha` e `sessao/TrocaDaPropriaSenhaTest` de hoje sem mudança.
- CAP.11/CAP.12 → `cliente/AtendimentoDoClienteControllerTest` (config antes e depois, coluna a coluna; `422`s; número de
  outro cliente).
- CAP.13 → `numeros/OperacoesDoNumeroDoClienteTest` com a Evolution falsa contando pedidos.
- CAP.14/CAP.15 → `cliente/PrimeirosPassosTest` e teste do front da faixa com o `GET /api/numeros` falso.
- CAP.16 → `base/cliente/MigracaoDaV21Test` (permissões antes e depois).
- CAP.17 → `cliente/UsoControllerTest` (`Clock` na virada do mês, avisos a 80% e 100%, varredura por `usd`/`custo`).
- CAP.18 → `cliente/IdentidadeControllerTest` com arquivos de exemplo gerados no teste (PNG, JPEG, WebP, SVG, HTML com
  extensão `.png`, imagem 2048×2048, 300 KiB).
- CAP.19/CAP.20 → testes do front de `plano.page` e `ajuda.page`.
- CAP.21/CAP.22 → `cliente/EquipeDaClinicaControllerTest` (perfis, limite, login repetido com a equipe e com outro cliente,
  sessão derrubada, varredura do log pela senha temporária).
- CAP.23 → `cliente/MensagensProntasTest` (se a P5 entrar).
- CAP.24 → esteira (`pronto`), `ContratoDasRotas*Test`, `CatalogoDoIsolamentoTest`, `scripts/ci_avisos.py`.
- CAP.25 → `isolamento/PainelDoClienteEntreClientesTest`, percorrendo o `rotas-entre-clientes.json` com sentinelas de A e
  da camada da equipe.
- Casos de quebra: chave ligada no meio da sessão (o front relê o modo no próximo `GET /api/cliente/painel`); cliente
  `suspenso` (entra, vê a faixa, configura); `encerrado` (o `401` de hoje); `PUT` de config com texto unicode e emoji;
  horário com faixa que cruza a meia-noite (regra de hoje); token de acesso `ver` tentando o `PUT` da P2 (`403
  somente_leitura` da F4).

## Verificação ponta a ponta
- Cada fatia: `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira (inclusive o job `painel`), matriz
  CA → teste no PR, revisor conferindo a D5 (nenhuma rota técnica alcançável por usuário de cliente) e a D17.
- Homologação local antes de cada merge (Docker local, dados e `.env` sintéticos, **nenhum WhatsApp real**; Evolution
  local sem ler QR com aparelho): criar um cliente de teste pela C1, ligar a chave, entrar como a responsável no Chrome em
  modo celular (360 × 800) e no computador; **screenshot** do Início, de uma conversa e (P2) de Configurar a IA e Meu
  WhatsApp a 360 px, anexados ao PR; conferir que `/admin/atendimento/envios` digitado redireciona para `/cliente`;
  entrar como o dono (operação) e ver as telas de hoje.

### Produção: o que muda, o que observar, como voltar
Hoje produção tem um cliente só (o da instalação); o painel de hoje é o da operação.
- **P1.** Muda: rotas novas (`404` com a chave desligada); a barreira da D5 (sem efeito: não há cliente além da
  instalação, ou só o de teste da C1); o `no-store` nas conversas. Observar: login do dono e de um usuário da operação,
  telas iguais; `GET /api/cliente/painel` com `modo: "operacao"`; 0 `ERROR` novo. Ligar a chave só com o cliente de teste
  da C1: entrar pelo celular em `app.deuretorno.com.br/admin` e ver o Início; a operação continua no shell de hoje.
  Voltar: desligar a chave (sem deploy) ou a imagem anterior (sem migração).
- **P2.** Observar: `flyway_schema_history` na 21; no cliente de teste, salvar Configurar a IA e conferir só os campos da
  D6 mudando (SQL como superusuário); conectar pela Evolution (número de teste da equipe, nunca de cliente); a faixa ao
  desconectar. Voltar: imagem anterior (a `V21` só acrescenta; a tabela fica sem uso; se a C1 estava na `main`, os
  responsáveis ficam com `cliente_config`, que a imagem anterior não conhece: eles perdem Configurar a IA até o
  reenvio, aceito por ser cliente de teste; registrado no runbook).
- **P3.** Observar: `flyway` na 22; subir um logo PNG no cliente de teste e vê-lo no topo; `GET /api/cliente/uso` com o
  número de respostas do mês. Voltar: imagem anterior (as colunas ficam).
- **P4.** Observar: `flyway` na 23; convidar um usuário de recepção no cliente de teste, entrar com a senha temporária,
  trocar e ver só Conversas e Esperando você. Voltar: imagem anterior (os usuários criados ficam e funcionam; a tela some).
- **P5.** Observar: `flyway` na 24; criar e usar uma mensagem pronta numa conversa de teste. Voltar: imagem anterior.

## Perguntas ao dono
Cada uma com as opções; a recomendada vem primeiro e marcada.

1. ~~Fatias (D1)~~ **confirmada pelo dono em 2026-11-26: (a) P1 painel e Início → P2 configurar a IA e WhatsApp → P3
   plano, uso, logo e ajuda → P4 equipe da clínica; mensagens prontas depois.**
2. ~~Mesmo app ou app separado (D2)~~ **confirmada pelo dono em 2026-11-26: (a) mesmo app Angular com um shell do
   cliente.**
3. ~~Quem vê o painel do cliente (D3)~~ **confirmada pelo dono em 2026-11-26: (a) clientes que não são o da
   instalação, com a chave ligada; a operação de hoje fica no painel atual.**
4. ~~Barreira técnica (D5)~~ **confirmada pelo dono em 2026-11-26: (a) sempre ligada, no servidor, tirando
   `atendimento_config` e `atendimento_sombra` da lista da C D13.**
5. ~~Configurar a IA (D6)~~ **confirmada pelo dono em 2026-11-26: (a) o cliente muda instruções, informações, como
   responde (sem sombra), horário, mensagem ao passar e aviso de espera; modelo, provedor, comandos e limites ficam
   com a equipe.**
6. ~~O "aha" do Início (D7)~~ **confirmada pelo dono em 2026-11-26: (a) "N clientes atendidos enquanto a clínica
   estava fechada" em destaque.**
7. ~~Número (D8)~~ **confirmada pelo dono em 2026-11-26: (a) o cliente conecta e reconecta; desconectar, desativar e
   excluir só a equipe.**
8. ~~Uso (D9)~~ **confirmada pelo dono em 2026-11-26: (a) respostas da IA no mês contra a franquia de 3.000, só
   informando; "uso alto" e "no limite" pelos avisos da F3b; nunca dólar.**
9. ~~Cancelar pelo painel (D11)~~ **confirmada pelo dono em 2026-11-26: (a) não na primeira versão: "fale com a
   gente".**
10. ~~Mensagens prontas (D12)~~ **confirmada pelo dono em 2026-11-26: (a) depois do lançamento (a clínica responde no
    WhatsApp).**
11. ~~Primeiros passos (D14)~~ **confirmada pelo dono em 2026-11-26: (a) termo, conectar, revisar instruções, conversa
    de teste; agenda quando existir.**
12. ~~Logo (D15)~~ **confirmada pelo dono em 2026-11-26: (a) PNG, JPEG ou WebP até 256 KiB, no banco do cliente; sem
    SVG.**
13. ~~Equipe da clínica (D16)~~ **confirmada pelo dono em 2026-11-26: (a) só o responsável gerencia, com dois perfis
    prontos (Recepção e Gestão) e até 3 usuários no Essencial.**
14. ~~Dado de saúde (D17)~~ **confirmada pelo dono em 2026-11-26: (a) o cliente vê as próprias conversas inteiras;
    `no-store`, nada no armazenamento do navegador, exclusão só pelo responsável, e abrir uma conversa no "ver como"
    grava linha na auditoria do cliente (exceção à F4 D10).**
15. ~~"Ver como" (D18)~~ **confirmada pelo dono em 2026-11-26: (a) mostra o painel do cliente com uma etiqueta "Equipe
    Deu Retorno" e um link para as telas da equipe; a faixa fixa fica no bloco de suporte.**
