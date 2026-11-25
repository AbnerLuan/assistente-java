# F2 — Cliente (`tenant`) e RLS: cada linha de negócio tem dono, e o banco recusa o resto

## Objetivo
Fazer do banco a trava do isolamento entre clientes: tabelas `parceiro` e `cliente`, `tenant_id` em toda tabela de
negócio, chaves estrangeiras compostas `(tenant_id, id)` e RLS ligada e forçada, com o cliente da transação vindo só de
fonte confiável (login, instância da Evolution, chave do gateway). Pronto quando um teste com dois clientes provar que
nenhum vê nem altera o do outro, por nenhuma rota, webhook ou tarefa, e o contrato da API seguir idêntico.

Base: o código da F1c (`spec-f1c-troca-postgres`; schema em `V1`–`V3`, pool de 1 conexão, `AdaptadorDaBorda`, dois
usuários por banco). A entrega da F2a só começa com a F1c mergeada e as duas instalações já no PostgreSQL.

## Decisões
- **D1 (confirmada pelo dono em 2026-11-25: o PESSOAL também com `tenant_id`, pensando em oferecê-lo aos clientes no futuro):** o mesmo
  schema e o mesmo código nos dois bancos (`assistente_pessoal` e `assistente_atendimento`), com RLS ligada nos dois. O
  PESSOAL continua instalação separada, com banco próprio e **um cliente só** (o `cliente` 1, o dono); nunca recebe um
  segundo. Justificativa: a decisão 1 quer o PESSOAL fora do banco multi-cliente e com o mesmo código; schema sem
  `tenant_id` só no PESSOAL exigiria duas trilhas de migração e duas matrizes de teste para cada repositório. Com
  `tenant_id` de valor fixo, nada muda para o dono e o código tem um caminho só. Se o dono mantiver a letra ("sem
  `tenant_id`"), a alternativa registrada é `db/migration/comum` + `db/migration/atendimento` (V4–V6 só no
  ATENDIMENTO) e `ContextoDoCliente` sem efeito no PESSOAL, com a suíte rodando nos dois schemas.
- **D2 (decisão da sessão):** o cliente é aplicado **na retirada da conexão**, não por `SET LOCAL` a cada transação. Um
  adaptador do `DataSource` (`ClienteNaConexao`, por fora do `AdaptadorDaBorda`) roda
  `select set_config('app.tenant_id', ?, false)` com o cliente do contexto **toda vez** que entrega uma conexão
  (inclusive `''` quando a operação é declaradamente global) e zera de novo ao devolvê-la. Justificativa: a maior parte
  das ~355 escritas roda em autocommit; `SET LOCAL` só vale dentro de transação e exigiria envolver cada uma. Dentro de
  `@Transactional` a conexão é retirada uma vez no início e fica presa à transação, então o efeito é o de `SET LOCAL`;
  fora dela, cada comando retira e define. Como a retirada **sempre** sobrescreve, um valor esquecido numa conexão do
  pool nunca chega ao pedido seguinte. Custo: uma ida ao banco a mais por retirada (aceito com o volume de hoje).
- **D3 (decisão da sessão):** o contexto é um `ScopedValue<IdDoCliente>` (final no Java 25), não `ThreadLocal`: não
  vaza entre pedidos de uma thread reaproveitada e não pode ser trocado no meio. Trocar de cliente com uma transação do
  Spring aberta, ou aninhar outro cliente dentro de um contexto já ligado, lança `IllegalStateException` (a F4 cria o
  caminho explícito da equipe). Como `ScopedValue` não passa para `Thread.ofVirtual()` nem para executores, cada ponto
  que entrega trabalho a outra thread usa `ContextoDoCliente.propagar(...)`. Não é estado entre pedidos: a ADR-009
  segue valendo.
- **D4 (decisão da sessão): falha fechada em duas camadas.** No Java, retirar conexão sem cliente no contexto e fora de
  `ContextoDoCliente.global(...)` lança `SemClienteNoContexto` (barulho em vez de lista vazia: um agendador sem cliente
  que lesse zero linhas pararia de responder em silêncio). No banco, `app_cliente_atual()` sem valor dá `NULL`: a
  política não devolve nenhuma linha e o `INSERT` falha no `NOT NULL` de `tenant_id`.
- **D5 (decisão da sessão): tabelas globais**, sem `tenant_id` e fora do RLS, cada uma com motivo:
  `flyway_schema_history` (do dono; a aplicação não acessa, V2); `parceiro` (cadastro da plataforma; a aplicação não tem
  nenhum acesso na F2); `meta` (só o batimento do processo, `RepositorioDePedidos.CHAVE_VIVO`; estado do processo, não
  de cliente); `log_servidor` (log do servidor, gravado pelo `GravadorDeLogs` com conexão própria e sem contexto; é da
  operação, ver D11); `painel_passe_usado` (só `jti` aleatório e instante, anti-repetição, sem dado de negócio).
  `cliente` é especial: sem `tenant_id`, com RLS por `id = app_cliente_atual()` e só `SELECT` para a aplicação (o
  cliente enxerga só a própria linha; criar cliente é da conta/F4).
- **D6 (decisão da sessão): todo o resto é de negócio** — as 27 tabelas: `admin`, `agente`, `numero`, `conversa`,
  `atendimento_pedido`, `mensagem`, `fato`, `perfil`, `lembrete`, `servico`, `uso`, `mensagem_enviada`,
  `webhook_evento`, `bloqueio_contato`, `central_lembrete`, `central_revisao`, `painel_usuario`, `painel_permissao`,
  `painel_auditoria`, `assistente_tecnica_mensagem`, `atendimento_config`, `atendimento_conversa`,
  `atendimento_evento`, `atendimento_comando`, `atendimento_envio_lote`, `atendimento_envio_item`,
  `atendimento_envio_painel`. As que só existem num perfil (Central no PESSOAL, `atendimento_*` no ATENDIMENTO) seguem a
  mesma regra: a regra é por tabela, não por perfil.
- **D7 (decisão da sessão): forma do schema.**
  - Coluna `tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id)`. O `DEFAULT` faz os `INSERT`
    de hoje funcionarem sem mudar o SQL; a política confere o valor.
  - `id` continua a chave primária (as identidades são globais; `WHERE id = ?` não muda). Ganham
    `UNIQUE (tenant_id, id)` as tabelas referenciadas: `numero`, `conversa`, `atendimento_pedido`, `mensagem`,
    `agente`, `painel_usuario`, `atendimento_envio_lote`.
  - As 24 chaves estrangeiras entre tabelas de negócio viram compostas `(tenant_id, x_id) REFERENCES t(tenant_id, id)`,
    com os mesmos `ON DELETE`; os `SET NULL` passam a `ON DELETE SET NULL (x_id)` (PostgreSQL 15+), senão anulariam o
    `tenant_id`. A de `mensagem.pedido_id` continua `DEFERRABLE INITIALLY IMMEDIATE`.
  - Chaves naturais que o cliente escolhe ou que vêm de fora passam a ser por cliente: `agente.nome`, `servico.nome`,
    `admin` (PK `(tenant_id, jid)`), `central_lembrete` (PK `(tenant_id, pendencia_id, lembrar_em)`), `central_revisao`
    (PK `(tenant_id, competencia, gerada_em)`), `atendimento_envio_lote.chave`, `atendimento_envio_painel` (PK
    `(tenant_id, chave)`), `ux_config_um_comandos` e `ux_numero_principal` (com `tenant_id` na frente). Uma chave de
    idempotência global deixaria um cliente bloquear (e descobrir) a do outro.
  - Ficam globais, de propósito (lista `ChavesGlobais` do teste): `numero.instancia` (o nome da instância na Evolution
    é global e resolve o webhook), `painel_usuario.login` (o login é a identidade e resolve o cliente),
    `atendimento_pedido.pedido_id` e `atendimento_comando.id_pedido` (UUIDs gerados aqui). As PKs derivadas de um pai já
    isolado (`(numero_id, wa_msg_id)`, `conversa_id`, `numero_id`, `(usuario_id, funcao)`) ficam como estão: a FK
    composta garante o mesmo cliente.
- **D8 (decisão da sessão): forma das políticas**, iguais em toda tabela de negócio, sem `TO` (valem também para o
  dono, por causa do `FORCE`):
  ```sql
  CREATE FUNCTION app_cliente_atual() RETURNS bigint LANGUAGE sql STABLE
    AS $$ SELECT nullif(current_setting('app.tenant_id', true), '')::bigint $$;
  ALTER TABLE conversa ENABLE ROW LEVEL SECURITY;
  ALTER TABLE conversa FORCE ROW LEVEL SECURITY;
  CREATE POLICY isolamento_por_cliente ON conversa
    USING (tenant_id = app_cliente_atual()) WITH CHECK (tenant_id = app_cliente_atual());
  -- cliente: USING (id = app_cliente_atual()), só SELECT
  ```
  Valor que não é número no `app.tenant_id` dá erro de conversão: também fechado. A aplicação continua sem
  `BYPASSRLS` e sem ser dona (V2); o dono também não tem `BYPASSRLS`, e migração de dados depois da V5 define
  `SET LOCAL app.tenant_id` explicitamente. Backup, restauração e `contar.sh` já rodam como superusuário (passam pelo RLS
  e levam todos os clientes).
- **D9 (decisão da sessão): resolução do cliente antes de haver cliente.** Login e instância são lidos por funções
  `SECURITY DEFINER` mínimas, que só devolvem o `tenant_id`: `cliente_do_login(text)`, `cliente_do_usuario(bigint)`,
  `cliente_da_instancia(text)`. Como o `FORCE` prende o dono, elas pertencem a um papel `NOLOGIN BYPASSRLS` próprio
  (`assistente_resolvedor`, criado pelo `postgres-assistente.sh` como superusuário), com `SELECT` só nas colunas
  `painel_usuario(id, login, tenant_id)` e `numero(instancia, tenant_id)`, `search_path` fixo e `EXECUTE` só para a
  aplicação. Nada mais atravessa o RLS.
- **D10 (decisão da sessão): fontes confiáveis.** Painel: o `sub` do JWT já conferido (assinatura e tempo) passa por
  `cliente_do_usuario`; o login, por `cliente_do_login` antes de conferir a senha (login inexistente dá o mesmo 401 de
  hoje). O formato do token não muda (sem claim nova). Webhook: a instância do caminho, depois do token HMAC, por
  `cliente_da_instancia` (instância desconhecida: a recusa de hoje, `401 {"ok": false}` idêntica à de token errado — revisto na entrega, ver pendências 2026-11-25 F2b). Gateway (`POST
  /gateway/retorno`): a chave de retorno é hoje uma por instalação (`ConfigDaEmpresa`), então resolve para o cliente da
  instalação; chave por cliente no banco é da conta/provisionamento. Central (PESSOAL): o token da Central resolve para o
  cliente da instalação. Sessão `master` (`ADMIN_PASSWORD`): cliente da instalação até a F4. **O cliente nunca vem do
  cliente HTTP**: nenhum parâmetro, cabeçalho ou campo de corpo, e o contrato não ganha nenhum.
- **D11 (decisão da sessão):** `log_servidor` é da operação e mistura clientes. Na F2b, as rotas do módulo `logs` e a
  `FerramentaBuscarLogs` só respondem para sessão do **cliente da instalação** (no ATENDIMENTO, o cliente 1, que é a
  própria operação do Deu Retorno); para os outros, a mesma resposta de "sem permissão" de hoje. A F4 troca isso pelo
  papel de equipe.
- **D12 (decisão da sessão): cliente da instalação** (`assistente.cliente-da-instalacao`, padrão `1`, conferido na
  subida: precisa existir e estar ativo). No PESSOAL é o dono; no ATENDIMENTO é o cliente da operação, dono de todo dado
  que existe hoje (não há cliente pagante em produção). Clientes reais nascem com id 2 em diante.
- **D13 (decisão da sessão): migração dos dados.** `V4` cria `parceiro` e `cliente`, insere o cliente 1
  (`'Cliente da instalação'`, sem parceiro) e acerta a identidade (`setval`), adiciona `tenant_id` com `DEFAULT 1`
  (preenche as linhas existentes sem reescrever a tabela), troca o `DEFAULT` para `app_cliente_atual()`, cria as
  chaves compostas e as FKs novas e remove as antigas pelo nome (`<tabela>_<coluna>_fkey`, os de V1). `V5` liga o RLS.
  O backfill roda antes do `FORCE`. O migrador do SQLite (F1c) passa a aplicar o schema só até a V3 (`target`), para
  uma instalação migrada depois da F2a ainda funcionar.
- **D14 (decisão da sessão): tarefas de fundo na F2.** Agendador, realertas, retenção, envio em massa, lembretes,
  rotina da Central, verificação e sincronização dos números, recuperações na subida e expurgo diário rodam cada volta
  do laço em `ContextoDoCliente.executar(clienteDaInstalacao, ...)`, marcado `// F3: percorrer os clientes`. Em
  produção nada muda (só existe o cliente 1). A F3 troca isso pelo laço por cliente. Tarefa sem contexto falha fechado
  (D4).
- **D15 (decisão da sessão): contrato estável.** A coluna `tenant_id` nunca sai pela API: os mapeadores genéricos
  (`LinhaDoBanco`, `RepositorioDeConversas.linha` e os `listOfRows` dos `SELECT *`) ignoram `tenant_id`; o golden e o
  `ContratoDasRotas*Test` passam sem regravar. Nenhum DTO ganha o campo.
- **D16 (decisão da sessão): o código não filtra por cliente.** Fora das migrações e das cláusulas `ON CONFLICT (tenant_id,
  ...)` das chaves da D7, `src/main` não escreve `tenant_id` nem `app.tenant_id` (regra do ArchUnit/grep): o RLS é o
  mecanismo único; um filtro à mão esquecido em outro lugar seria falsa segurança. A garantia 2 (filtrar por
  `conversa_id`) continua.
- **D17 (decisão da sessão): fatiamento em duas entregas mergeáveis**, cada uma com branch e PR próprios
  (`spec-f2a-schema-rls`, `spec-f2b-resolucao-do-cliente`), e esta spec como fonte das duas:
  - **F2a** — schema, RLS, contexto, conexão e testes de catálogo/banco, com **todo** ponto de entrada ligado ao
    cliente da instalação. Produção idêntica (um cliente só), mas já protegida pelo banco.
  - **F2b** — resolução por fonte confiável (login, instância, chave), restrição dos logs e os testes de dois clientes
    por rota, webhook e tarefa. Produção idêntica (ainda um cliente só).
  O merge da F2a mexe nos dois bancos de produção: **parar e pedir o ok do dono** (regra do `progresso.md`), junto com
  a confirmação da D1.

## Escopo

### F2a — schema, RLS e contexto
1. `V4__cliente_e_tenant.sql` (D7, D13): `parceiro (id, nome, criado_em)`, `cliente (id, parceiro_id NULL REFERENCES
   parceiro, nome, situacao CHECK IN ('ativo','suspenso','encerrado') DEFAULT 'ativo', criado_em)`, cliente 1, `tenant_id`
   nas 27 tabelas, `UNIQUE (tenant_id, id)`, 24 FKs compostas, chaves por cliente, índices parciais refeitos. Permissões:
   `REVOKE ALL ON parceiro`, só `SELECT` em `cliente` para `${usuario_app}` (o `ALTER DEFAULT PRIVILEGES` da V2 daria
   tudo).
2. `V5__rls.sql` (D8): `app_cliente_atual()`, `ENABLE` + `FORCE` e a política `isolamento_por_cliente` nas 27 tabelas;
   política por `id` em `cliente`.
3. Pacote `base/cliente/`: `IdDoCliente`, `ContextoDoCliente`, `SemClienteNoContexto`, `ClienteNaConexao`,
   `ClienteDaInstalacao` (D2, D3, D4, D12). `ConfiguracaoDoBanco` envolve o pool: Hikari → `AdaptadorDaBorda` →
   `ClienteNaConexao`. O pool do `GravadorDeLogs` não passa pelo `ClienteNaConexao` (só grava `log_servidor`, global).
4. `FiltroDoCliente` (filtro do servlet, antes do `SessaoInterceptor`): liga o cliente da instalação em todo pedido.
   Operações sem tabela de negócio que rodam fora de pedido (saúde, conferência do cliente da instalação) usam
   `ContextoDoCliente.global(...)`.
5. Propagação (D3) em todo ponto que entrega trabalho a outra thread: `webhook/ExecutorDoWebhook`, `webhook/FilaDaConversa`,
   `agentes/TarefasDepoisDaMensagem`, `agentes/DisparoDeLembretes` (por lembrete), `atendimento/Agendador` (por conversa),
   `atendimento/ComandosDoColaborador`, `atendimento/envios/TrabalhadorDoEnvioEmMassa`, `central/RotinaDaCentral` (volta),
   `canal/DigitandoEmLaco`; laços de fundo no cliente da instalação (D14): `Agendador` (agendador e realertas),
   `TarefasDoAtendimento` (retenção), `TrabalhadorDoEnvioEmMassa`, `DisparoDeLembretes`, `RotinaDaCentral`,
   `numeros/conexao/TarefasDeFundo`, `RecuperacaoNaSubida`, `RecuperacaoDosComandos`, `nucleo/ExpurgoDiario`.
6. SQL que muda por causa das chaves da D7 (só alvo de conflito): `EnvioPeloPainel` (`ON CONFLICT (tenant_id, chave)`),
   `RepositorioDaCentral` (lembrete e revisão), o lote do envio em massa, se inferir pela `chave`. Mapeadores genéricos
   ignoram `tenant_id` (D15).
7. Testes: infraestrutura (`PostgresDeTeste.Banco.comoApp()` passa a entregar conexão do cliente 1; `comoAppDoCliente(id)`
   e `comoAppSemCliente()` novos; extensão JUnit `ClienteDoTeste` que liga o cliente 1 por padrão em `TesteBase` e
   `TesteDeIntegracao`, sobrescrevível por `@ComoCliente(n)`; semente de um segundo cliente por SQL como dono com
   `SET LOCAL app.tenant_id`). Testes de catálogo, de banco e de contexto (ver "Testes exigidos").
8. Volta: `deploy/vps/voltar-f2a.sql` (manual, com o ok do dono): desliga o RLS, `DEFAULT 1` no `tenant_id` e recria as
   chaves únicas antigas (válidas com um cliente só), para a imagem anterior rodar sobre o schema novo. Ensaiado na
   homologação local antes do merge.
9. Docs: ADR-014 (isolamento por cliente: RLS, contexto, falha fechada, tabelas globais); garantia 9 no `CLAUDE.md`
   ("isolamento por cliente: RLS em toda tabela de negócio; o cliente vem do login, da instância ou da chave, nunca do
   pedido"); `.claude/rules/` (SQL novo sem `tenant_id` à mão; tabela nova = `tenant_id` + política ou entra em
   `TabelasGlobais` com motivo); `docs/fundacao/progresso.md`.

### F2b — resolução do cliente e testes entre dois clientes
1. `V6__resolucao_do_cliente.sql` (D9): as três funções, dono `${usuario_resolvedor}`, `REVOKE ... FROM PUBLIC`,
   `GRANT EXECUTE` para `${usuario_app}`, `SELECT` por coluna para o resolvedor. `postgres-assistente.sh` cria o papel
   (idempotente) e o `atualizar-java.sh` o roda antes de subir imagem com a V6; `PostgresDeTeste` cria o papel no
   container.
2. `base/cliente/ResolvedorDoCliente`: `doUsuario(long)`, `doLogin(String)`, `daInstancia(String)`,
   `doTokenDoGateway(String)`, `daCentral()`; cada consulta em `ContextoDoCliente.global(...)`.
3. `FiltroDoCliente` passa a resolver pelo `Authorization` (D10): token válido com `sub` numérico → `doUsuario`;
   `master` → cliente da instalação; sem token ou token inválido → nenhum cliente, e o 401 de hoje sai sem tocar em
   tabela de negócio. Rotas `@SemSessao` ligam o próprio cliente: login e troca de senha inicial (`doLogin`), passe (o
   `sub` do passe), webhook (`daInstancia`, em `ReceptorDoWebhook` antes de `numeroPorInstancia`), retorno do gateway
   (`doTokenDoGateway`), rotas da Central (`daCentral`).
4. Logs restritos ao cliente da instalação (D11).
5. Testes de dois clientes por rota, webhook e tarefa (ver "Testes exigidos"), com o arquivo
   `src/test/resources/isolamento/rotas-entre-clientes.json` classificando cada rota dos dois `openapi-*.json`.

## Fora do escopo
- Laço das tarefas de fundo por cliente, limites por cliente e webhook "pelo menos uma vez" (F3).
- Papel de equipe, "ver como o cliente", acesso entre clientes, dono como usuário do banco, tabelas de conta e
  pagamento (F4).
- Cadastro, provisionamento ou qualquer rota que crie cliente ou parceiro; chave do gateway e configuração da empresa
  por cliente (`ConfigDaEmpresa` continua uma por instalação).
- Pool maior que 1, índices novos com `tenant_id` na frente para desempenho, `tenant_id` em `log_servidor`.
- Qualquer mudança de contrato da API ou do painel; repo Python.

## Arquivos e interfaces
- Migrações (números reservados): `V4__cliente_e_tenant.sql`, `V5__rls.sql` (F2a), `V6__resolucao_do_cliente.sql`
  (F2b). Placeholders novos do Flyway: `${usuario_resolvedor}` (F2b).
- `src/main/java/br/com/confirmia/assistente/base/cliente/`:
  - `IdDoCliente` — `record IdDoCliente(long valor)`, positivo.
  - `ContextoDoCliente` — `static <T> T executar(IdDoCliente, Callable<T>)`, `static void executar(IdDoCliente, Runnable)`,
    `static <T> T global(Callable<T>)`, `static Optional<IdDoCliente> atual()`, `static IdDoCliente exigir()`,
    `static Runnable propagar(Runnable)`, `static <T> Callable<T> propagar(Callable<T>)`.
  - `SemClienteNoContexto extends IllegalStateException`.
  - `ClienteNaConexao` — `static DataSource envolver(DataSource)`.
  - `ClienteDaInstalacao` — `IdDoCliente id()`; propriedade `assistente.cliente-da-instalacao`.
  - `FiltroDoCliente` (F2a; resolve por token na F2b), `ResolvedorDoCliente` (F2b).
- Alterados: `base/banco/ConfiguracaoDoBanco`, `base/banco/migracao/SchemaDoPostgres` (`target` do migrador,
  placeholder), os pontos do escopo F2a.5 e F2a.6, `sessao/SessaoController` e `sessao/ServicoDePasse` (F2b),
  `webhook/ReceptorDoWebhook` (F2b), `atendimento/RetornoDoGatewayController` (F2b), `central/*Controller` (F2b),
  `logs/*Controller` e `atendimento/assistente/FerramentaBuscarLogs` (F2b).
- Testes novos: `arquitetura/CatalogoDoIsolamentoTest`, `arquitetura/TabelasGlobais` (lista com motivo),
  `arquitetura/ChavesGlobais`, `base/cliente/ContextoDoClienteTest`, `base/cliente/ClienteNaConexaoTest`,
  `base/cliente/IsolamentoNoBancoTest` (F2a); `base/cliente/ResolvedorDoClienteTest`,
  `isolamento/RotasEntreClientesTest`, `isolamento/WebhookEntreClientesTest`, `isolamento/TarefasEntreClientesTest`,
  `isolamento/ContratoSemClienteTest` (F2b).
- Deploy: `deploy/vps/voltar-f2a.sql` (F2a); `deploy/vps/postgres-assistente.sh`, `deploy/vps/atualizar-java.sh` e
  `deploy/tests/` (F2b).
- Nenhum endpoint, DTO ou campo novo na API.

## Critérios de aceite
F2a
- **CAF2.1** Dado o schema migrado (V1–V5), quando o catálogo é lido, então toda tabela de `public` fora de
  `TabelasGlobais` tem `tenant_id bigint NOT NULL` com `DEFAULT app_cliente_atual()` e FK para `cliente`, RLS `ENABLE`
  e `FORCE` e a política `isolamento_por_cliente` com `USING` e `WITH CHECK` por `app_cliente_atual()`; toda tabela de
  `TabelasGlobais` existe e **não** tem `tenant_id`; uma tabela nova sem isso faz o teste falhar.
- **CAF2.2** Dado o catálogo, quando lidas as restrições, então toda FK entre tabelas de negócio contém `tenant_id`
  dos dois lados, e toda chave única ou primária de tabela de negócio contém `tenant_id`, é `id`, deriva de FK composta
  (D7) ou está em `ChavesGlobais`.
- **CAF2.3** Dado o usuário da aplicação, quando consultado, então não é superusuário, não tem `BYPASSRLS`, não é dono
  de nenhuma tabela nem função, não acessa `parceiro` nem `flyway_schema_history` e só lê `cliente`.
- **CAF2.4** Dados os clientes A e B com dados equivalentes em todas as 27 tabelas, quando uma conexão da aplicação com
  o cliente A lê, altera, apaga ou insere, então só vê as linhas de A, `UPDATE`/`DELETE` em linha de B afeta 0 linhas,
  `INSERT` com `tenant_id` de B é recusado e `INSERT` de A apontando para um id de B (`conversa_id`, `numero_id`,
  `lote_id`, ...) é recusado pela FK composta.
- **CAF2.5** Dada uma conexão da aplicação sem `app.tenant_id`, quando lê qualquer tabela de negócio, então recebe 0
  linhas, e quando insere, falha; com `app.tenant_id` não numérico, falha.
- **CAF2.6** Dado código sem cliente no contexto e fora de `global(...)`, quando retira conexão, então
  `SemClienteNoContexto` é lançada e nenhuma consulta chega ao banco.
- **CAF2.7** Dada uma conexão devolvida ao pool com o cliente A, quando a próxima retirada é de `global(...)` ou do
  cliente B, então ela não enxerga linha de A (o valor é sobrescrito na retirada e zerado na devolução).
- **CAF2.8** Dada uma transação aberta no cliente A, quando o código tenta ligar o cliente B (ou aninhar outro
  cliente), então `IllegalStateException`; trabalho entregue a outra thread por `propagar` roda no cliente de quem
  entregou, e sem `propagar` falha por CAF2.6.
- **CAF2.9** Dado um banco com os dados de hoje (cópia sintética da V3 com todas as tabelas preenchidas), quando a V4 e
  a V5 rodam, então todas as linhas ficam no cliente 1, as contagens não mudam e a aplicação lê tudo no cliente 1; o
  próximo id de `cliente` é 2.
- **CAF2.10** Dada a suíte inteira, quando roda com tudo ligado ao cliente da instalação, então passa; golden e
  `ContratoDasRotas*Test` dos dois perfis passam sem regravar nenhum arquivo, e nenhuma resposta contém `tenant_id`.
- **CAF2.11** Dadas as chaves por cliente (D7), quando os clientes A e B usam a mesma `chave` de envio pelo painel, a
  mesma `chave` de lote, o mesmo nome de agente/serviço, o mesmo `jid` de admin e a mesma pendência da Central, então os
  dois gravam, e a idempotência dentro de cada cliente continua (garantia 6).
- **CAF2.12** Dado `src/main`, quando procurado, então `tenant_id` e `app.tenant_id` só aparecem nas migrações, em
  `base/cliente/` e nos alvos de `ON CONFLICT` da D7; `ScopedValue` só em `base/cliente/`. Linha de base do ArchUnit e dos
  avisos não cresce.
- **CAF2.13** Dado `voltar-f2a.sql` aplicado sobre um banco na V5, quando a imagem anterior (V3) sobe, então responde
  saudável e grava (homologação local).
- **CAF2.14** Dado `assistente.cliente-da-instalacao` apontando para cliente inexistente ou não ativo, quando a
  aplicação sobe, então a subida falha com mensagem clara.

F2b
- **CAF2.15** Dado um usuário do cliente B logado, quando chama **cada** rota dos dois contratos classificada em
  `rotas-entre-clientes.json` (lista, por id, escrita, global), então listas trazem só dados de B, rotas por id com ids
  de A respondem como id inexistente (o mesmo status e corpo de hoje), escritas com ids de A não alteram nada de A, e
  rotas globais não expõem dado de A; uma rota do contrato sem classificação faz o teste falhar.
- **CAF2.16** Dado o webhook da instância de B, quando chega uma mensagem, então ela é gravada no cliente B, nada de A
  muda e a resposta é `200 {"ok": true}`; instância desconhecida responde a recusa de hoje (`401 {"ok": false}`, idêntica à de token errado, CA03.1) sem gravar.
- **CAF2.17** Dados A (o cliente da instalação) e B com trabalho vencido (resposta agendada, realerta, lote em
  andamento, lembrete, retenção), quando cada tarefa de fundo dá uma volta, então só o de A é tratado e nada de B é lido
  nem alterado (o de B fica para a F3).
- **CAF2.18** Dado login de usuário de B, quando confere a senha, então a sessão fica no cliente B; login inexistente dá
  o 401 de hoje; token inválido ou ausente dá o 401 de hoje sem `SemClienteNoContexto`; a sessão `master` fica no
  cliente da instalação.
- **CAF2.19** Dado qualquer pedido HTTP com `tenant_id`, `cliente_id` ou `X-Tenant` em query, cabeçalho ou corpo, quando
  processado, então o cliente da transação é o da fonte confiável; os `openapi-*.json` não têm parâmetro nem campo de
  cliente.
- **CAF2.20** Dada uma sessão de B, quando chama as rotas de logs ou a assistente usa `FerramentaBuscarLogs`, então
  recebe a resposta de "sem permissão" de hoje; a sessão do cliente da instalação continua vendo os logs.
- **CAF2.21** Dadas as funções de resolução, quando chamadas pela aplicação, então devolvem só o `tenant_id` (ou nulo);
  a aplicação não consegue `SET ROLE` no resolvedor nem ler outra coluna por elas; o retorno do gateway com a chave da
  instalação liga o cliente da instalação, com outra chave dá o 401 de hoje.

## Testes exigidos
- CAF2.1/2/3 → `CatalogoDoIsolamentoTest` (integração no PostgreSQL do Testcontainers): `information_schema.columns`,
  `pg_class.relrowsecurity`/`relforcerowsecurity`, `pg_policy` (`polqual`/`polwithcheck` por
  `pg_get_expr`), `pg_constraint` (`conkey` contendo o `attnum` de `tenant_id`), `pg_roles`, `pg_class.relowner`,
  `has_table_privilege`. Caso de quebra: uma migração de teste que cria tabela sem `tenant_id` e outra sem política
  fazem o teste reprovar (o teste roda a regra num banco de rascunho com a tabela a mais).
- CAF2.4/5 → `IsolamentoNoBancoTest`: semente de A e B por tabela (como dono, `SET LOCAL app.tenant_id`), conexões
  `comoAppDoCliente(A)` e `comoAppSemCliente()`, parametrizado pelas 27 tabelas lidas do catálogo (não por lista à
  mão).
- CAF2.6/7/8 → `ContextoDoClienteTest` e `ClienteNaConexaoTest`: pool de 1 conexão real, sequência A → global → B,
  transação do Spring, thread virtual com e sem `propagar`, devolução com falha no `set_config` (a retirada seguinte
  sobrescreve).
- CAF2.9 → integração: banco na V3 com semente sintética em todas as tabelas, Flyway até a V5, contagem por tabela antes
  e depois, `tenant_id = 1` em tudo, `nextval` de `cliente`.
- CAF2.10 → esteira (`pronto`) com a suíte inteira; diff vazio em `src/test/resources/golden/` e `docs/contrato/`.
- CAF2.11 → integração por chave (painel, lote, agente, serviço, admin, Central) com A e B.
- CAF2.12 → `arquitetura/*` (ArchUnit e busca no fonte), `scripts/ci_avisos.py`.
- CAF2.13 → homologação local (VPS falsa) e `deploy/tests/` para o `voltar-f2a.sql`.
- CAF2.14 → teste de contexto com a propriedade apontando para id 99 e para cliente `suspenso`.
- CAF2.15 → `RotasEntreClientesTest`: lê os dois `openapi-*.json`, exige classificação de cada rota no JSON de
  isolamento, semeia A e B e chama cada rota como B com os ids de A; compara com a resposta de id inexistente.
- CAF2.16 → `WebhookEntreClientesTest` (canal e Evolution falsos, sem rede): instância de A, de B e desconhecida.
- CAF2.17 → `TarefasEntreClientesTest`: uma volta de cada laço com `Clock` fixo; confere linhas de B intactas.
- CAF2.18/19/20 → integração MockMvc nas rotas de sessão, passe, logs e numa rota de lista com os parâmetros forjados;
  `ContratoSemClienteTest` no `openapi-*.json`.
- CAF2.21 → `ResolvedorDoClienteTest` (funções, `SET ROLE` recusado, privilégios por coluna) e teste do retorno do
  gateway.
- Casos de quebra gerais: `app.tenant_id` `'0'`, `'-1'`, `'abc'`, `' 1'`; cliente `encerrado`; login com caixa
  diferente; instância com barra final; duas threads de clientes diferentes na mesma fila de conversa.

## Verificação ponta a ponta
- Cada fatia: `python scripts/suite.py tudo` verde (mutex), `pronto` verde na esteira, matriz CA → teste no PR.
- F2a: homologação local com cópia sintética dos dois bancos na V3 → V5 → conferência por contagem (`contar.sh`) →
  `voltar-f2a.sql` → imagem anterior saudável. **Antes do merge: parar e pedir o ok do dono** (mexe nos dois bancos de
  produção e confirma a D1), dizendo o que observar e como voltar.
- Depois do deploy da F2a: `flyway_schema_history` na V5 nos dois bancos; `select count(*) from conversa` como
  superusuário igual ao de antes e todas as linhas com `tenant_id = 1`; `current_user` = app e `rolbypassrls = false`;
  painel do PESSOAL e do ATENDIMENTO abrindo (conversas, config do número, custos, logs); webhook 200 com mensagem
  gravada; um lembrete disparando; 0 `SemClienteNoContexto` e 0 ERROR novos no log; `pg_dump` da noite com as tabelas
  novas.
- Depois do deploy da F2b: papel `assistente_resolvedor` existe e não faz login; login no painel dos dois perfis; webhook
  200; retorno do gateway (se ligado) aceito; rotas de logs abrindo para o dono; mesmos controles da F2a.
