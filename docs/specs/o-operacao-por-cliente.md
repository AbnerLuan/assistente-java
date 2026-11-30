# O — Operação por cliente: as telas da equipe dentro da ficha de cada cliente

Origem: pedido do dono, 29/11/2026 (`docs/pedidos/2026-11-28-ajustes/spec-o-operacao-por-cliente.md`). Sete entregas, uma branch e um PR cada, na ordem
**O1 → O7** (`spec-o1-nomes-e-menu`, `spec-o2-...` etc.). Esta spec fecha o que vale para todas e detalha a **O1** (implementada); as demais ficam em escopo e CAs, e quem
as implementar completa os arquivos e as decisões de detalhe em `docs/pendencias.md` ("Spec O").

## Objetivo
O menu da equipe mistura a administração dos clientes (Clientes, Cadastros, Planos) com a operação dos números da própria instalação (Visão geral, Números, Atendimento,
Esperando a equipe, Sugestões da IA, Envio em massa, Conversas), que só enxerga o "Cliente da instalação" e parece servir para todos. Resultado: tudo o que é operação de um
cliente vive na ficha dele, para qualquer cliente (a demonstração vira um cliente como os outros); o menu geral fica só com o que é da empresa inteira.

## Decisões
- **D1 (dono, 29/11):** as funções de operação vão para a ficha do cliente, nesta ordem: Sugestões da IA; Números; Conversas e Esperando a equipe; Indicadores; Envio em massa;
  Conversas (técnico).
- **D2 (dono, 29/11):** a demonstração é uma conta do Deu Retorno. O "Cliente da instalação" passa a se chamar "Deu Retorno (demonstração)" e é operado pelas mesmas abas. Não se
  movem números entre clientes.
- **D3 (dono, 29/11):** "Meu WhatsApp" e "Números" viram uma página só (O3): o cliente vê a parte dele, a equipe a completa na ficha.
- **D4 (dono, 29/11):** o cliente ganha mais indicadores no painel dele (O4).
- **D5 (dono, 29/11):** funções extras liberadas por cliente. Envio em massa (e as próximas funções fora do plano básico) só depois que a equipe liberar, em "Acessos do cliente",
  com conceder/revogar, motivo obrigatório e tudo desligado por padrão (O5).
- **D6 (dono, 29/11):** logs na ficha do cliente, filtrados por aquele cliente. Logs, Usuários e Auditoria gerais continuam em Administração (O6).
- **D7 (recomendação, aceita):** o isolamento continua no banco (RLS; as telas leem só o cliente da sessão). Muda a permissão: a barreira da spec P (funções técnicas só na
  instalação) passa a ser "permitido quando é a equipe operando o cliente, ou quando a função foi liberada para aquele cliente". Abrir a operação de um cliente pela equipe usa
  a sessão de acesso da F4 (auditada); editar continua pedindo confirmação.
- **D8 (recomendação, aceita):** um item só sai do menu geral quando a aba equivalente existir na ficha. Exceção pedida pelo dono para a O1: Envio em massa sai do menu já,
  porque a função passa a ser liberada por cliente (O5); a rota continua funcionando.
- **D9 (decisão da sessão, O1):** o nome do cliente da instalação muda **na exibição, sem migração**. O dado (`cliente.nome` = "Cliente da instalação", V4) não é tocado: uma migração
  nova moveria a versão do schema e quebraria dezenas de testes de contagem, para trocar um texto. O painel da equipe passa o nome pela função `nomeDoCliente`
  (`core/nome-do-cliente.ts`), que devolve "Deu Retorno (demonstração)" para esse nome e o próprio nome para os outros. O contrato da API e os golden não mudam. Se a troca no banco
  for desejada (relatórios, e-mails), entra como migração própria, numa entrega que já tenha motivo para migrar.
- **D10 (decisão da sessão, O1):** "Conversas (todas)" vira "Conversas (técnico)" também no catálogo de permissões (rótulo da função `conversas` no ATENDIMENTO), porque o menu usa
  o mesmo texto da grade de permissões. Muda só o rótulo; a chave `conversas` e o contrato das rotas não mudam (`/api/eu` devolve o rótulo novo; `catalogo-python.json` e o golden
  de `/api/eu` foram atualizados).
- **D11 (decisão da sessão, O1):** o grupo "Deu Retorno (demonstração)" abriga Visão geral, Números, Atendimento, Esperando a equipe, Sugestões da IA e Conversas (técnico); Documentação
  fica solta, como antes. O grupo fica logo abaixo do grupo "Deu Retorno" (a equipe) e aparece também para o usuário da equipe sem ser o dono, com os itens que a permissão deixa ver.
- Texto novo nunca usa "clínica" (a marca é de qualquer negócio).

## Escopo

### O1 — Nomes e menu (esta entrega)
1. Cliente da instalação exibido como "Deu Retorno (demonstração)" na lista de Clientes, na ficha, na cobrança do cliente e no aceite manual (D9).
2. Menu da equipe: grupo "Deu Retorno (demonstração)" com os itens da D11.
3. "Conversas (todas)" passa a "Conversas (técnico)" no menu, no catálogo, nos testes e no guia.
4. Envio em massa fora do menu até a O5; a rota `/atendimento/envios` e as permissões continuam.

### O2 — Qualidade da IA (Sugestões) na ficha
Ficha › aba **Qualidade da IA**: as Sugestões da IA daquele cliente (o que a IA faria, o que a pessoa respondeu, avaliação Boa/Aceitável/Ruim e nota), com filtro por número e
período. A equipe liga e desliga o modo acompanhado e o modo sombra de cada número. Resumo no topo: avaliações da semana (boas, aceitáveis, ruins).

**Emenda (U5 lote 3, U7):** o acesso `ver` é por visita à ficha, não por aba: o pai das rotas da ficha (`FichaDoClienteRaiz`) provê o `AcessoNaFicha`, as abas o reaproveitam, "Passar a editar" vale só na aba em que foi pedido (ao trocar de aba volta a leitura) e sair da ficha o encerra (`docs/specs/u5-lote3-ver-como.md`).

**Implementação (O2):** sem rota nem migração nova. A ficha ganha abas (`equipe/abas-da-ficha.ts`); a aba `equipe/clientes/:id/qualidade-da-ia` (`equipe/qualidade-da-ia/`) abre o acesso `ver` da F4 e compõe a `SombraPage` com um contexto (`atendimento/contexto-da-sombra.ts`); o token do acesso vai no contexto HTTP (`core/token-do-contexto.ts`, `auth.interceptor.ts`). Avaliar e mudar o modo pedem o acesso de editar (rota `acesso-atual/editar`, com motivo). Testes: `QualidadeDaIaEntreClientesTest` (CAO2.1, CAO2.2, CAO.T) e `spec-o2-qualidade-da-ia.spec.ts`. Decisões em `docs/pendencias.md` ("Spec O2").

### O3 — WhatsApp e IA: uma página do número para os dois lados
Uma página do número só, montada pelas abas que o perfil pode ver. Cliente: Conexão (estado, QR, reconectar, termo). Equipe, na ficha › WhatsApp e IA: todas as abas, inclusive
desconectar, excluir, modo (com sombra), limites, comandos e contatos. A aba Conexão é o mesmo componente nos dois lados (fim da duplicação entre `whatsapp.page.ts` e
`aba-conexao.ts`). Uma lista só de "IA não responde": antes de codar, comparar `contato_ignorado` (V35, G3) com `bloqueio_contato` (V1, `BloqueiosController`) no atendimento e
registrar a diferença; o resultado esperado é uma fonte só (a que o cliente usa), com os registros da outra migrados, e a exclusão por titular só da equipe; se os efeitos forem
diferentes de propósito, manter as duas com nomes que digam a diferença. Ações destrutivas (desconectar, excluir) só da equipe, com confirmação e auditoria.

**O3 — o que foi feito (29/11, branch `spec-o3-pagina-do-numero`):**
- **Lista "IA não responde" (comparação feita):** as duas tabelas ficam, sem migrar registro, porque os efeitos são diferentes de propósito. `contato_ignorado` (V35) é **"Não é cliente"**: a IA não responde, a conversa fica livre para a equipe e o contato fica fora das métricas, da retomada e do envio em massa. `bloqueio_contato` (V1) é **"Pediu para não ser atendido"**: silencia a conversa e é a lista de supressão que a exclusão por titular mantém. Uma tela só (`NumerosIgnorados`) mostra os dois tipos, igual na etapa "Números ignorados" do cliente e na aba Contatos da equipe; o cliente mexe só em "Não é cliente" e vê o outro em leitura; bloquear e desbloquear são da equipe.
- **Servidor:** (a) a exclusão por titular apaga a linha de `contato_ignorado`; (b) `ia_responde` na configuração da conversa exige `atendimento_bloqueios` editar; (c) a recuperação na subida não recria "esperando a equipe" nem pedido para contato ignorado; (d) o bloqueio casa com e sem o nono dígito (`ContatosIgnorados.chaveSql`). Sem rota nova, sem migração.
- **Página:** `AbaConexao` é um componente só (cliente: estado, QR, reconectar, termo, próximo passo; equipe: soma glossário, ativar/desativar, desconectar, excluir). A equipe abre "WhatsApp e IA" pela ficha (o "ver como" da F4) e vê todas as abas em `/cliente/whatsapp/numero/:numeroId`.

### O4 — Conversas, Esperando e Indicadores
Ficha › **Conversas** (Atendimento no contexto do cliente, com o filtro "Esperando a equipe"). Menu geral › **Esperando a equipe (todos os clientes)**: uma fila só, com o nome do
cliente em cada linha, só contagens e nomes de contato, abrindo a conversa na ficha. Ficha › **Indicadores** (a Visão geral no contexto do cliente; "Saúde do sistema" só na
equipe). No painel do cliente entram: mapa por dia da semana e hora; conversas por dia; % resolvida pela IA sozinha; motivos de transferência; espera da equipe depois da
transferência (mediana); por atendente (só o responsável da conta); período (hoje, 7, 30 dias, personalizado) e CSV. Ficam só na equipe: saúde do sistema, p90 técnico, sem resposta
por falha e custo de IA em dólar.

**Implementação (O4):** sem migração. Back: `GET /api/equipe/esperando` (`suporte/EsperandoDeTodosOsClientes`, lendo cada cliente por `base/equipe/suporte/LeituraEmCadaCliente`), `GET /api/cliente/indicadores`, `.csv` e `/por-atendente` (`atendimento/indicadores/IndicadoresDoCliente*`). Front: abas Conversas e Indicadores da ficha (`equipe/operacao-na-ficha/`, contexto em `atendimento/contexto-da-ficha.ts`), fila geral (`equipe/esperando-geral.*`, menu Deu Retorno) e `cliente/indicadores/` (link no Início). Testes: `EsperandoEntreClientesTest` (CAO4.1, CAO.T), `IndicadoresDoClienteTest` (CAO4.2, CAO.T), `rotas-entre-clientes.json`, golden das rotas do cliente, `spec-o4-ficha.spec.ts`, `spec-o4-esperando-geral.spec.ts` e `spec-o4-indicadores-do-cliente.spec.ts`. Decisões em `docs/pendencias.md` ("Spec O4").

### O5 — Acessos do cliente (funções liberadas)
Administração › **Acessos do cliente**: por cliente, as funções extras com chave liga/desliga, motivo obrigatório, quem e quando, todas desligadas por padrão; primeira função:
Envio em massa (lista feita para crescer). Ligada, o item aparece no painel do cliente e as rotas aceitam o usuário dele; desligada, some e as rotas recusam (403), mesmo com a URL
digitada. Envio em massa no painel do cliente com as travas de hoje e o limite do cliente (F3b). A equipe opera o envio em massa na ficha mesmo com a função desligada. Tabela
nova (próxima migração livre, sem `tenant_id`, schema `equipe`, só inclusão).

**Implementação (O5):** migração V39 (`equipe.funcao_do_cliente`, só inclusão, e `equipe.funcoes_do_cliente_atual()` para a leitura do cliente); catálogo das funções extras no código (`base/equipe/FuncoesExtras`: Envio em massa e, preparada para a O7, Números de WhatsApp com limite 1); barreira em `Permissoes` (função liberada para o cliente); rotas `GET /api/equipe/clientes/{id}/acessos` e `PUT .../acessos/{funcao}`; tela `/equipe/acessos` (grupo Deu Retorno); item `envio-em-massa` no menu do painel do cliente e rotas `/cliente/envio-em-massa`; aba Envio em massa na ficha. Testes: `AcessosDoClienteTest` (CAO5.1, CAO5.2, CAO.T), `MigracaoDaV39Test`, `VoltaDaV39ParaV37Test` e os specs `spec-o5-*` do Angular. Decisões em `docs/pendencias.md` ("Spec O5").

### O6 — Conversas (técnico) e Logs na ficha
Ficha › **Técnico**: Conversas (técnico) do cliente e Logs filtrados por aquele cliente (por `tenant_id` e pelos números dele), com nível e período; logs sem cliente só em
Administração › Logs. Administração › Logs e Auditoria ganham o filtro "por cliente". Quando cada aba existir (D8), o item sai do grupo "Deu Retorno (demonstração)".

**Implementação (O6):** migração **V40** (`log_servidor.cliente_id`, nulo = do sistema; aditiva, elo 40 -> 39); o `GravadorDeLogs` grava o cliente ligado na thread de quem logou. `GET /api/logs` e `/api/logs/origens`: na sessão de acesso da equipe, ou em qualquer sessão que não seja a da instalação, o cliente é sempre o do contexto (o `cliente_id` da tela é ignorado); só a leitura da instalação vê tudo. O filtro "por cliente" de Administração usa duas rotas novas da equipe, com o cliente no caminho (o contrato nunca tem parâmetro de cliente, CAF2.19): `GET /api/equipe/clientes/{id}/logs` e `GET /api/equipe/clientes/{id}/auditoria` (esta lê pelo caminho explícito da camada da equipe). Front: aba **Técnico** (`equipe/tecnico/`: Conversas (técnico) só de leitura e Logs com nível e período, pelo acesso `ver` da F4), filtro "Cliente" em Logs e Auditoria, e D8: os itens com aba saem do menu do administrador (`naFicha`); Conversas (técnico) fica até a edição técnica entrar na ficha. Testes: `LogsEntreClientesTest` (CAO6.1, CAO.T), `GravadorDeLogsTest`, `VoltaDaV40ParaV39Test`, `ContratoDeLogsTest`, `spec-o6-tecnico-da-ficha.spec.ts`, `spec-o6-filtro-por-cliente.spec.ts` e os specs de menu. Decisões em `docs/pendencias.md` ("Spec O6").

### O7 — Mais de um WhatsApp por cliente (pedido do dono, 29/11, 18h22: entra na V1)
1. Em **Acessos do cliente** (O5), a função "Números de WhatsApp" com um limite (padrão 1). A equipe aumenta o limite por cliente, com motivo; o preço do número adicional é
   combinado à parte por enquanto (sem cobrança automática; deixar o campo de preço por número em Planos e preços para a cobrança usar depois).
2. **Meu WhatsApp** (página do número da O3) vira lista quando o cliente tem mais de um: cada número com estado, apelido ("Recepção", "Dra. Ana") e "Conectar outro número"
   enquanto não atingir o limite; atingido, o botão some com a frase "Fale com a gente para liberar mais números".
3. **Seletor de número** onde hoje se assume um só: Configurar a IA (cada número tem a sua configuração; botão "Copiar a configuração de outro número"), Conversas (filtro por
   número, padrão "Todos"), Início e Relatórios (padrão "Todos", com a opção de ver um número) e números ignorados (por número).
4. Termo de conexão: aceito uma vez por cliente vale para os números novos (conferir com o `exige_novo_aceite` do manifesto dos termos); cada número novo passa pelo QR.
5. A equipe vê e opera todos os números do cliente na ficha (O3), como hoje na página do número.

**Implementação (O7):** `PortaoDoNumeroNovo` lê o limite da função "Números de WhatsApp" (403 `limite_de_numeros`, sob o lock por cliente); `numeros_limite` no painel; `POST /api/cliente/atendimento/{numero_id}/copiar-de/{origem_id}`; `numero_id` no Início e na prévia do relatório; migração V41 (`equipe.plano.preco_numero_adicional_centavos`, só cadastro, com o campo em Planos e preços); front: `SeletorDeNumero` (Configurar a IA com "Copiar a configuração de outro número", IA avançado, Números ignorados, Início, Relatórios, Conversas), Meu WhatsApp em lista com "Conectar outro número" e a frase do limite. Testes: `LimiteDeNumerosDoClienteTest` (CAO7.1, CAO7.2, CAO7.4), `NumerosDoClienteSeletorTest` (CAO7.2, CAO7.3, CAO7.4), `PrecosDosPlanosTest`, `rotas-entre-clientes.json`, golden, contrato e os specs `spec-o7-*` do Angular. Decisões em `docs/pendencias.md` ("Spec O7").

## Fora do escopo
- Cobrança automática do número adicional (o preço fica cadastrado; cobrar depois) e provedor de IA por cliente (V2).
- Responder conversa pelo painel da equipe (continua pelo celular do cliente).
- Mudar o isolamento do banco.
- Renomear `cliente.nome` no banco (D9) e qualquer migração na O1.

## Arquivos e interfaces
- **O1:** `frontend/src/app/layout/shell.ts` (grupo `data-grupo="demonstracao"`, item `oculto`, `menuDemonstracao`/`menuSolto`); `frontend/src/app/core/nome-do-cliente.ts` (novo);
  `equipe/clientes.page.ts`, `ficha-cliente.page.ts`, `cobranca-do-cliente.page.ts`, `aceite-manual.page.ts` (exibição); `CatalogoDePermissoes.java` (rótulo);
  `src/test/resources/catalogo-python.json` e `golden/atendimento/get-api-eu.json`; `docs/guias/guia-atendimento.md`; `docs/reestruturacao/inventario-rotas.md`; `novidades.md`.
- **O2 a O7:** front em `frontend/src/app/equipe/` (ficha com abas, Acessos do cliente, fila geral), `atendimento/`, `numeros/numero/*`, `cliente/whatsapp.page.ts`,
  `cliente/inicio.page.ts`, `cliente/relatorios/`; back: a barreira da spec P passa a consultar "equipe em sessão de acesso" e "função liberada para o cliente", tabela de funções
  liberadas (schema `equipe`), fila geral na camada da equipe (só contagens e ids) e filtro de log por cliente. Migrações novas a partir da V37 (a O1 não usa nenhuma).

## Critérios de aceite
- **CAO1.1** O menu da equipe mostra o grupo "Deu Retorno (demonstração)" com Visão geral, Números, Atendimento, Esperando a equipe, Sugestões da IA e Conversas (técnico);
  "Conversas (todas)" não aparece em lugar nenhum; Envio em massa não está no menu (a rota continua registrada); o cliente da instalação é exibido como
  "Deu Retorno (demonstração)" e os demais clientes com o nome que têm.
- **CAO2.1** Na ficha de um cliente, Qualidade da IA mostra só as sugestões daquele cliente; nenhuma linha de outro aparece (teste com dois clientes).
- **CAO2.2** A equipe liga o modo acompanhado de um número do cliente pela ficha, com registro na auditoria do cliente.
- **CAO3.1** O cliente conecta pelo QR na página do número e vê só a aba Conexão; a equipe, na ficha, vê todas as abas.
- **CAO3.2** Usuário do cliente não consegue desconectar, excluir, mudar limites, comandos ou modo sombra, nem pela rota (403).
- **CAO4.1** A fila geral "Esperando a equipe" lista conversas de vários clientes com o nome de cada um e abre a conversa na ficha certa.
- **CAO4.2** O cliente vê no painel o mapa por dia e hora, conversas por dia, % resolvida pela IA, motivos de transferência e espera depois da transferência, só dos números dele;
  "por atendente" só para o responsável.
- **CAO5.1** Cliente novo nasce com todas as funções extras desligadas.
- **CAO5.2** Ligar Envio em massa para um cliente faz o item aparecer no painel dele e as rotas aceitarem; desligar faz sumir e as rotas recusarem; as duas ações exigem motivo e ficam
  registradas.
- **CAO6.1** Logs na ficha só trazem linhas daquele cliente (teste com linhas de dois clientes).
- **CAO7.1** Com limite 1, "Conectar outro número" não aparece e a rota de criar número recusa (403).
- **CAO7.2** Com limite 2, o cliente conecta o segundo número e configura a IA de cada um separadamente.
- **CAO7.3** Conversas, Início e Relatórios somam todos os números em "Todos" e mostram só um quando filtrado.
- **CAO7.4** O cliente nunca vê nem opera número de outro cliente (teste de isolamento).
- **CAO.T** Para cada aba nova: um usuário de um cliente nunca recebe dados de outro, e um usuário de cliente nunca alcança função técnica não liberada (teste de isolamento e de
  permissão por rota).

## Testes exigidos
- **CAO1.1** → specs do Angular em `layout/spec-o1-nomes-e-menu.spec.ts` (grupo e itens, ausência de "Conversas (todas)" e de Envio em massa, rota mantida, permissão restringe o
  grupo, `nomeDoCliente`) e os specs de menu existentes (`spec10`, `spec18`, `spec38`, K3, `spec29`) atualizados sem perder asserção; no Java, `EuAtendimentoTest`, o golden de
  `/api/eu` e `catalogo-python.json` com o rótulo novo.
- **CAO.T, CAO2.1, CAO3.2, CAO4.1, CAO5.x, CAO6.1** → integração com PostgreSQL (dois clientes, papéis diferentes, sessão de acesso da equipe), mais o inventário de rotas entre
  clientes (`isolamento/rotas-entre-clientes.json`).
- **CAO3.1** → `numeros/numero/spec-o3-pagina-do-numero.spec.ts` (Meu WhatsApp só com a Conexão e sem ações destrutivas, componente único, "ver como" com o atalho e todas as abas, rotas, lista "IA não responde" com os dois tipos), mais os specs de Meu WhatsApp (G1, I4, W4, Q3, Q4) e das abas, que seguem verdes sobre o componente único.
- **CAO3.2, CAO.T (O3)** → `cliente/OperacaoDoNumeroSoDaEquipeTest` (PostgreSQL, dois clientes, 403 por rota, equipe em modo editar e ver, auditoria) e os testes do servidor da O3: `RecuperacaoComContatoIgnoradoTest`, `BloqueioEListaDaIaTest`, `BloqueioNaLinhaDaConversaTest`, `BloqueioNoSemRespostaTest` e `IgnoradosDaIaRotasTest` (`ia_responde` com `atendimento_bloqueios`).
- O resto → specs do Angular por aba.

## Verificação ponta a ponta
- Suíte: `python scripts/suite.py` (backend e front) antes de cada PR; o front por `npx ng test --watch=false` e `npx ng build`.
- Depois de cada entrega: abrir a ficha da demonstração e de um cliente de teste e conferir que cada aba mostra só o cliente certo; ligar e desligar Envio em massa para o
  cliente de teste e conferir o menu dele (O5).
- O1: entrar como equipe e conferir o grupo no menu e o nome na lista de Clientes.
