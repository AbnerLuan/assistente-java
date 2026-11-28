# ADR-014 — Isolamento por cliente: o banco é a trava

- **Status:** Proposta (sessão, spec F2, 2026-11-25); a D1 (mesmo schema no PESSOAL) espera o ok do dono antes do merge da F2a.
- **Decide:** como o dado de um cliente fica fora do alcance dos outros, no banco compartilhado do ATENDIMENTO e no código único dos dois perfis.

## Contexto

A fundação multi-cliente (`docs/fundacao/README.md`) põe vários clientes no mesmo PostgreSQL do ATENDIMENTO. Um filtro `WHERE tenant_id = ?` escrito
à mão em ~355 consultas é uma falha esperando acontecer (basta uma esquecida), e um teste por consulta não prova nada sobre a próxima. A garantia 2
(`conversa_id`/`numero_id`) isola conversas, não clientes.

## Decisão

1. **RLS ligada e forçada em toda tabela de negócio** (27 hoje), com uma política só, `isolamento_por_cliente`: `USING` e `WITH CHECK` por
   `tenant_id = app_cliente_atual()`. O `FORCE` vale também para o dono do schema; a aplicação não é dona e não tem `BYPASSRLS`. A coluna é
   `tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES cliente(id)`: os `INSERT` não mudam.
2. **O código não filtra por cliente.** Fora das migrações, de `base/cliente/` e dos alvos `ON CONFLICT (tenant_id, ...)`, `src/main` não escreve
   `tenant_id` nem `app.tenant_id`: o RLS é o mecanismo único (um filtro à mão esquecido em outro lugar seria falsa segurança).
3. **O cliente vem de fonte confiável, nunca do pedido**: o `Authorization` já conferido (usuário do painel; o `master` é o cliente da instalação), o login, a
   instância da Evolution e a chave do gateway (F2b, `ResolvedorDoCliente`); a chave do gateway e a Central são uma por instalação e resolvem para o cliente da
   instalação (`assistente.cliente-da-instalacao`, padrão 1). Login, usuário e instância passam por três funções `SECURITY DEFINER` mínimas (V6), que só
   devolvem o `tenant_id`, do papel `assistente_resolvedor` (`NOLOGIN BYPASSRLS`, com `search_path` fixo e `EXECUTE` só para a aplicação): só um papel com
   `BYPASSRLS` atravessa o RLS forçado, e nada mais o atravessa. Nenhum parâmetro, cabeçalho ou campo de corpo escolhe o cliente.
4. **O contexto é um `ScopedValue<IdDoCliente>`** (`base/cliente/ContextoDoCliente`), não `ThreadLocal`: não vaza entre pedidos de uma thread
   reaproveitada e não se troca no meio. Ligar outro cliente com um já ligado, ou com uma transação do Spring aberta, é `IllegalStateException`. O
   contexto não passa sozinho para thread virtual ou executor: cada ponto que entrega trabalho usa `ContextoDoCliente.propagar`.
5. **O cliente é posto na retirada da conexão** (`ClienteNaConexao`): `select set_config('app.tenant_id', ?, false)` toda vez que o pool entrega
   uma conexão e zerado na devolução. Como a retirada sempre sobrescreve, valor esquecido numa conexão nunca chega ao pedido seguinte. Dentro de
   `@Transactional` o efeito é o de `SET LOCAL`. Custo: uma ida ao banco a mais por retirada.
6. **Falha fechada em duas camadas:** sem cliente no contexto e fora de `ContextoDoCliente.global(...)`, retirar conexão lança
   `SemClienteNoContexto` (barulho em vez de lista vazia); no banco, `app_cliente_atual()` sem valor é `NULL`: a política não devolve linha e o
   `INSERT` falha no `NOT NULL`. Valor que não é número também falha.
7. **Chaves estrangeiras compostas** `(tenant_id, x_id) REFERENCES t(tenant_id, id)`: o RLS não vale para a verificação de integridade
   referencial, então só a chave composta impede uma linha de A apontar para uma de B. `ON DELETE SET NULL (x_id)` (PostgreSQL 15+) para não anular
   o `tenant_id`. Chaves naturais que o cliente escolhe (nome de agente, `chave` de idempotência, `jid` de admin...) passam a ser por cliente.
8. **Tabelas globais, cada uma com motivo** (`arquitetura/TabelasGlobais` e `ChavesGlobais`): `flyway_schema_history`, `parceiro`, `meta`,
   `log_servidor`, `painel_passe_usado`, e `cliente` (política por `id`, só `SELECT`). Tabela nova ou tem `tenant_id` + política, ou entra na lista com
   o motivo; o `CatalogoDoIsolamentoTest` lê o catálogo do banco e reprova o contrário.
9. **Mesmo schema e mesmo código nos dois bancos** (D1): o PESSOAL é uma instalação separada, com um cliente só (o 1, o dono). A alternativa
   registrada, se o dono mantiver "sem `tenant_id` no PESSOAL", é `db/migration/comum` + `db/migration/atendimento` e `ContextoDoCliente` sem efeito
   no PESSOAL.

## Risco aceito

A role da aplicação pode trocar `app.tenant_id` com `set_config` (ela precisa de `set_config` para o `ClienteNaConexao`), então, **se houvesse injeção de SQL**,
o atacante poderia assumir outro cliente. É um limite conhecido do desenho D2/D8, aceito: a mitigação é o `JdbcClient` com parâmetros em todo o código (nenhum SQL é
montado com texto vindo do pedido) e a regra de que o cliente nunca vem do pedido. A subida confere o resto do desenho (`ConferenciaDoIsolamento`: usuário sem
superusuário nem BYPASSRLS, uma só política por tabela com a expressão da V5, `app_cliente_atual()` como na V4, nenhuma marca da volta).

## Consequências

- Esquecer o cliente num caminho novo (thread, tarefa, agendador) quebra alto (`SemClienteNoContexto`) e não em silêncio.
- A coluna `tenant_id` nunca sai pela API nem entra em prompt (`base/cliente/LinhaSemCliente`); o contrato fica idêntico.
- Backup, restauração e `contar.sh` rodam como superusuário e atravessam o RLS; migração de dados depois da V5 define `app.tenant_id` antes.
- O `log_servidor` mistura clientes (é da operação): as rotas de logs ficam restritas ao cliente da instalação na F2b.
- A F3a (V7) trocou o "cliente da instalação" nas tarefas de fundo pelo percurso dos clientes (`base/cliente/PercursoDosClientes`): a lista vem de
  `clientes_do_percurso()` (`SECURITY DEFINER` do `assistente_resolvedor`, só `id` e `situacao`), lida a cada volta, e cada unidade de trabalho roda em
  `ContextoDoCliente.executar` com `try/catch` por cliente (a falha de um vira `ERROR` com a tarefa e o id, e o percurso segue). Tarefas que enviam, chamam
  IA ou falam com a Evolution percorrem só os `ativo`; retenção e expurgo percorrem todos. Só a rotina da Central fica no cliente da instalação (uma por
  instalação). A F4 cria o caminho explícito de equipe entre clientes.
- A `MarcosDoRelatorio` (spec R, R2 e R4) é tarefa que lê na camada da equipe e trabalha por cliente: lê a lista `(cliente_id, início do teste)` em
  `base/equipe/InicioDoTeste` (o `criado_em` da assinatura ou, sem ela, `equipe.ativacao.aprovado_em`), sai da camada e emite cada relatório no contexto do
  cliente pelo `PercursoDosClientes` (só os `ativo`). É tarefa do sistema, não acesso de membro: não vai à auditoria; o `emitido_por` é `sistema`.
- Uma tarefa que **lê por cliente e grava na camada da equipe** (a `FotografiaDosClientes` do suporte, S1) percorre os clientes (`TODOS`) só para medir, guarda as medidas
  em memória durante a volta e grava depois do percurso, em `naCamadaDaEquipe` (a camada não se abre dentro do contexto de um cliente). A falha de um cliente grava só o
  `erro_em` dele; a lista e a ficha leem só a camada (`equipe.resumo_do_cliente`), sem abrir o banco de nenhum cliente por pedido.
- **J (V27, spec avisos jurídicos):** três tabelas novas. `aviso_juridico` (reserva do e-mail "faltam 3 dias para o fim do teste", chave `fim-do-teste`) e
  `registro_de_acesso` (um por login bem-sucedido de usuário do cliente: usuário, login, IP, momento; guardado 6 meses, Marco Civil art. 15) são de negócio, com
  `tenant_id` e a política padrão; a aplicação tem `SELECT`, `INSERT` e `DELETE` (o expurgo de 6 meses e o soltar da reserva; nada se corrige). `equipe.registro_de_acesso_do_membro`
  é da camada da equipe (login de membro), mesma retenção. O `AvisoDoFimDoTeste` lê a lista na camada da equipe, reserva o aviso no contexto de cada cliente ativo e **envia fora de
  qualquer contexto** (a cota do e-mail mora na camada da equipe, que não se abre dentro de um cliente). A `ConfirmacaoDoAceite` lê no contexto de quem aceitou e envia numa thread sem contexto.
- As funções `SECURITY DEFINER` permitidas são cinco, todas do `assistente_resolvedor`, com `search_path` fixo e `EXECUTE` só da aplicação: as três de
  resolução (V6) e `clientes_do_percurso()` e `instancias_do_webhook()` (V7). O resolvedor lê `cliente (id, situacao)` e `numero (instancia, tenant_id)`.
- Os tokens do webhook que o gravador de logs mascara vêm de `instancias_do_webhook()`, de todos os clientes (garantia 4): um token de outro cliente num
  log seria segredo exposto. O pool do gravador segue no cliente da instalação.
- Os limites por cliente (F3b, V8) moram em `limite_do_cliente` (uma linha por cliente, `NULL` = sem limite) e são **lidos sob o RLS**: o código não escreve
  `tenant_id`, o banco devolve só a linha do cliente da conexão. A aplicação só tem `SELECT` nessa tabela (o cliente não sobe o próprio limite; quem grava é o
  dono por SQL até a F4) e `SELECT, INSERT` em `aviso_de_limite`. Cliente sem linha usa os padrões da configuração (falha fechada). O consumo é contado das tabelas
  que já existem (`uso`, `mensagem_enviada`, `atendimento_envio_item`), nunca em memória (decisão 2); o aviso é idempotente pela chave
  `(tenant_id, tipo, periodo, limiar)` e `ON CONFLICT DO NOTHING`, então sai uma vez por período com qualquer número de instâncias.
- **F4a (V10):** a camada da equipe mora no schema `equipe`, fora de `public` e fora do RLS do cliente (ADR-015). As funções `SECURITY DEFINER` permitidas passam de
  cinco para oito, todas do `assistente_resolvedor`, com `search_path` fixo: `login_da_equipe(text)` (em `public`, só `true`/`false`, `EXECUTE` só da aplicação) e as
  duas dos gatilhos de login único entre as camadas (`equipe.recusar_login_de_membro()` e `equipe.recusar_login_de_usuario()`, sem `EXECUTE` para ninguém: gatilho não
  precisa). O resolvedor lê `equipe.membro (login)`. A F4b (V11) leva o total a dez, todas do `assistente_resolvedor` e com `search_path` fixo: `equipe.clientes()` (só devolve linha se a conexão está na camada da equipe; o
  resolvedor passa a ler `cliente (nome)`) e `situacao_do_cliente(bigint)` (só a situação; usada pelo login, pela sessão e pelo webhook). O único gatilho de `public` é o do login
  único em `painel_usuario`.
- **C1 (V14, spec conta e cadastro):** duas funções `SECURITY DEFINER` do resolvedor, com `search_path` fixo e `EXECUTE` só da aplicação, são o único caminho para criar um cliente e mudar a situação dele (a aplicação continua sem `INSERT`/`UPDATE` em `cliente`): `equipe.criar_cliente(text)` (cria sempre `pendente`) e `equipe.mudar_situacao_do_cliente(bigint, text, text)` (só `pendente -> ativo|encerrado`); as duas só fazem algo de dentro da camada da equipe (`NULL`/`false` fora dela). A C2 (V17) soma `cliente_da_identidade(text, text)` (só o `tenant_id`), `equipe.verificar_cadastro(text, text, text, text)` (consome o código e cria cliente `pendente`, usuário, identidade e aceites numa transação) e `equipe.redefinir_senha(text, text, text)`; `identidade_do_usuario` é tabela de negócio e `equipe.cadastro`, `equipe.codigo` e `equipe.tentativa` são da camada. O `aceite` é tabela de negócio em que a aplicação só tem `SELECT, INSERT`; `equipe.ativacao` é tabela da camada. A C3 (V22) soma `equipe.aprovar_cliente(...)` (a liberação da C1 e a conta de cobrança numa transação), `equipe.recusar_cliente(...)` (cliente `encerrado`, motivo só na ativação) e `equipe.aprovados_desde(timestamptz)` (só a contagem de aprovações, sem checar a camada: não devolve dado de cliente); `formulario_de_ativacao` é tabela de negócio (RLS, `SELECT/INSERT/UPDATE/DELETE`; o `DELETE` é do expurgo dos recusados).
- **A (V29, spec cobrança no Asaas):** duas funções `SECURITY DEFINER` do resolvedor, com `search_path` fixo e `EXECUTE` só da aplicação: `equipe.mudar_situacao_da_cobranca(bigint, text, text)` (só `ativo <-> suspenso`, só de dentro da camada; a da C1 continua só com as saídas de `pendente`) e `equipe.fatos_da_cobranca(bigint)` (os fatos da cobrança em `jsonb`; responde só na camada da equipe ou ao PRÓPRIO cliente da conexão, `NULL` fora disso; nunca devolve motivo interno). `preco_do_plano`, `condicao_comercial`, `evento_da_assinatura` e `evento_asaas` são tabelas da camada (ADR-015/016). O resolvedor passa a ler `assinatura`, `plano`, `pagamento`, `condicao_comercial` e `preco_do_plano`.
