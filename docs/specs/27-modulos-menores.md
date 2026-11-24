# 27 — módulos menores: saída tipada da conversa, repositório fatiado, pacote `historico`, leitor da auditoria

## Objetivo
`conversas`, `auditoria` e `painel` (`docs/auditoria/{conversas,auditoria,painel}.md`) têm achados tipo 3 de bom retorno: o detalhe e a
lista da conversa saem de `SELECT c.*` num `Map` (toda coluna nova do schema vira campo da API sem ninguém decidir), o
`RepositorioDeConversas` mistura o CRUD do painel com o cérebro dos agentes, o formato da mensagem gravada
(`ExibicaoDeMensagem`) mora em `conversas` e é usado por seis módulos, o leitor da auditoria tem SQL e montagem de `Map` no
controller e os modelos do painel são `Map<String, String>`. Esta spec resolve o que cabe **sem mudar nada observável**.

## Decisões
- **D1 (regra de ouro das specs 23+):** nenhuma mudança observável: HTTP (rotas, status, corpo com as mesmas chaves e valores,
  `null` onde hoje há `null`), banco, o que vai a serviço externo, textos e níveis de log. Suíte, `ContratoDasRotas*Test` e golden
  verdes do começo ao fim; teste só muda `package`/`import` de classe movida (e ordem de chaves por `assertJsonIgual`, se algum
  travar). Não se mexe no FI-1 (422 só `loc`+`msg`, coerção estrita).
- **D2 (conversas #3/#4):** `ConversaSaida` tem **os mesmos campos de hoje**, inclusive os internos (`contexto_desde_id`,
  `janela_desde_id`, `resumo_versao`, `extraido_ate_id`, `limite_avisado_em`); tirar campo é do FI-4. Continuam de fora o texto do
  `resumo` e, no detalhe, entram `custo_hoje` e `custo_mes`. `autorizada` e `responder_sempre` são `boolean`.
- **D3 (ADR-001, parcial):** classes novas no pacote raiz do módulo. A divisão em `api/application/infra` é da spec de estrutura de
  cada módulo. Exceção: `historico` nasce como módulo novo, só com domínio puro (sem Spring, JDBC nem HTTP).
- **D4 (conversas #7):** o fatiamento é só de classe: `RepositorioDoHistorico` (mensagem do cérebro, janela, busca, extração),
  `RepositorioDeLembretes` e o `RepositorioDeConversas` (conversa, fatos, perfil, resumo, mensagens do painel). SQL, ordem e
  transação **idênticos**; os beans são públicos porque `agentes` e `servicos` os usam. `emTransacao`, `CADASTRO` e
  `GanchoDoCadastro` ficam onde estão (BANCO/TESTE: `CadastroAtomicoTest` depende do gancho).
- **D5 (conversas #15):** só `ExibicaoDeMensagem` (todos os membros já são `public static`) vai para `historico`; o formato gravado
  e o de exibição não mudam. `HistoricoMigrado` (JDBC, `@Value`) e `EscritaDoHistorico` (`agentes`) ficam, são de outra spec.
- **D6 (auditoria #1, #5):** a gravação (`Auditoria`, `AuditoriaDeEscritas`) já mora em `auditoria`; entra a leitura em
  `RepositorioDeAuditoria` + records `ItemDeAuditoria` e `PaginaDeAuditoria`, com o mesmo SQL e os mesmos filtros. O `alvo` que não
  é JSON continua derrubando a página (auditoria #4 é tipo 2 observável).
- **D7 (painel #7):** `Modelo(id, nome)` no lugar de `Map<String, String>` e `OpcoesSaida` no lugar do `Map` de `/api/opcoes`.
- **D8 (por que ficam de fora):** os três clientes HTTP já usam `ClienteHttp` e `PrazoTotal` (spec 23a); o que resta de duplicado é
  a leitura do corpo (por bytes, por pontos de código, por `Content-Length`) e os textos de erro, que são observáveis: uniformizar
  muda comportamento. `TabelaDePrecos.PRECOS`/`PRECO_BUSCA_WEB` e `OutroPainel.ligado/validar` são estáticos exercitados por testes
  (`TabelaDePrecosTest`, `OutroPainelTest`) que a spec proíbe alterar; `@ConfigurationProperties` deles pede spec com teste novo.
  `GanchoDoCadastro` fica (`CadastroAtomicoTest`). JWT pelo Nimbus (ADR-011) é spec própria (segurança).

## Escopo
1. **`ConversaSaida` e `DetalheDaConversa`** (`conversas`): `ConsultaDeConversas.consultar` devolve `List<ConversaSaida>` e `detalhe`
   devolve `DetalheDaConversa` (a conversa + `custo_hoje` + `custo_mes`); o `ResultSetMetaData` dinâmico sai. As rotas
   `GET /api/conversas`, `GET /api/conversas/{id}` (e as que devolvem o detalhe: cadastro, PUT, destino, limpar) e
   `GET /api/agentes/{id}/conversas` usam os tipos.
2. **`RepositorioDeConversas` fatiado** em `RepositorioDoHistorico` e `RepositorioDeLembretes`, com o formato de data do banco num
   lugar só do módulo; os chamadores em `agentes` e `servicos` trocam o tipo injetado.
3. **Pacote `historico`:** `ExibicaoDeMensagem` (e os dois testes dela) para `br.com.confirmia.assistente.historico`; os imports de
   `agentes`, `atendimento` e `conversas` mudam. Só mover, em commit separado.
4. **Leitor da auditoria:** `AuditoriaController` só lê os parâmetros e traduz; `RepositorioDeAuditoria`, `ItemDeAuditoria`,
   `PaginaDeAuditoria`. `AuditoriaLeitorTest` fica em `sessao` (estende `BaseDeSessao`; a regra do ArchUnit proíbe teste estender base de outro módulo).
5. **Painel:** `Modelo` e `OpcoesSaida`; `ClienteAnthropicModelos.MODELOS_RESERVA` e `modelos()` passam a `List<Modelo>`.
6. Comentários dos arquivos tocados dizem a regra, sem citar linha do Python.
7. ArchUnit e avisos (Error Prone/NullAway) regravados: **nenhuma linha de base cresce**. `.claude/rules/java.md` e
   `docs/reestruturacao/progresso.md` atualizados.

## Fora do escopo
- Tipo 1 e tipo 2 observável (validação à moda pydantic, `repr`, 404 no masculino, 422/409 com `repr`, `HEAD` 405, MIME, redirect
  de barra, `Instantes`, `alvo` ilegível), BANCO (trava `CADASTRO`, `emTransacao`, SQL de SQLite, datas em texto), JWT/Nimbus.
- Tirar campo interno da conversa (FI-4); `Map` de mensagens, fatos, perfil e resumo (#17: o `SELECT *` de `mensagem` ainda recebe
  `tipo`/`autor`/`texto` no controller; fica para a spec de estrutura de `conversas`); `HistoricoMigrado`/`meuJid` (#13, #14).
- Unificar os três clientes HTTP, `@ConfigurationProperties` de preços, de modelos de reserva e do outro painel (D8).
- Mover os testes além dos dois de `ExibicaoDeMensagem` (o `AuditoriaLeitorTest` fica em `sessao`).

## Arquivos e interfaces
- Criar: `conversas/{ConversaSaida,DetalheDaConversa,RepositorioDoHistorico,RepositorioDeLembretes}`; `historico/` (movido);
  `auditoria/{RepositorioDeAuditoria,ItemDeAuditoria,PaginaDeAuditoria}`; `painel/{Modelo,OpcoesSaida}`.
- Alterar: `ConsultaDeConversas`, `ConversasController`, `RepositorioDeConversas`, `agentes/{AgentesController,BuscaNoHistorico,
  ComandosDoWhatsapp,ExtracaoDeFatos,FerramentasDeLembrete,RespostaComLlm,ResumoDoHistorico,SystemPromptDoAgente}`,
  `servicos/EncaminhamentoHttp`, `auditoria/AuditoriaController`, `painel/{ClienteAnthropicModelos,OpcoesController}`,
  `atendimento/painel/GravacaoDaConfig`.
- Sem rota, tabela, migração nem propriedade nova.

## Critérios de aceite
- **CA27.1** Dado `GET /api/conversas`, `GET /api/conversas/{id}`, o cadastro/PUT/destino/limpar e `GET /api/agentes/{id}/conversas`,
  quando chamados (PESSOAL e ATENDIMENTO), então o corpo tem as mesmas chaves e valores de antes (sem `resumo`; com os campos
  internos; `autorizada`/`responder_sempre` booleanos; `custo_hoje`/`custo_mes` no detalhe), com `null` onde havia.
- **CA27.2** Dado o schema da tabela `conversa`, quando comparado com `ConversaSaida`, então toda coluna exceto `resumo` tem campo
  (uma coluna nova no schema quebra o teste, em vez de virar campo da API em silêncio).
- **CA27.3** Dados a janela, a busca, a extração, o resumo e os lembretes, quando executados, então SQL, ordem e efeitos são os de antes;
  `RepositorioDeConversas` não contém mais `janela`, `buscarMensagens`, `gravarMensagem` nem os lembretes.
- **CA27.4** Dado `ExibicaoDeMensagem`, quando usada por `conversas`, `agentes` e `atendimento`, então `ExibicaoDeMensagemTest` e
  `EscaparDigitadoTest` passam só com `package` trocado e a classe mora em `historico`, sem depender de Spring, JDBC nem de outro módulo.
- **CA27.5** Dado `GET /api/auditoria` (filtros `usuario`, `desde`, `ate`, `antes_de`, `limite`), quando chamado, então a página
  (`itens`, `proximo`, `alvo` JSON ou `null`) e os erros 422 são os de antes; `AuditoriaController` não depende de `JdbcClient`.
- **CA27.6** Dado `GET /api/opcoes` e a lista de modelos do `ia_modelo`, quando chamados, então `modelos` tem `{id, nome}` como antes
  (da Models API, ou a reserva em falha), e `ferramentas` e `tipos_destino` não mudam.
- **CA27.7** Dado o contrato (`ContratoDasRotas*Test`) e o golden, quando rodam, então passam sem alteração.
- **CA27.8** Dado o ArchUnit e os avisos, quando regravados, então nenhuma linha de base cresce.

## Testes exigidos
- CA27.1 → `golden/*` (conversas, agentes), `AgentesConversasTest`, `ConversasDetalheTest` e os testes de `conversas`, sem mudar asserção.
- CA27.2 → teste novo (QA): colunas de `conversa` (`PRAGMA table_info`) menos `resumo` = campos de `ConversaSaida`.
- CA27.3 → `agentes/*` (janela, resumo, extração, lembretes, busca), `conversas/*`, `CadastroAtomicoTest`.
- CA27.4 → `ExibicaoDeMensagemTest`, `EscaparDigitadoTest` (movidos). CA27.5 → `AuditoriaLeitorTest`, `Auditoria*Test`.
- CA27.6 → `painel/Opcoes*`, `ModelosComRetentativaTest`, `ConfigNaNuvemTest`.
- CA27.7 → `ContratoDasRotas*Test`, `golden/*`. CA27.8 → `arquitetura/*` e `scripts/ci_avisos.py`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test` nos pacotes `conversas`, `agentes`, `auditoria`, `painel`, `servicos`, `atendimento`, `contrato`, `golden`,
  `arquitetura`; depois `python scripts/suite.py backend` uma vez.
- Depois do deploy: painel abre a lista e o detalhe de uma conversa (mesmos campos e custo do dia), a tela de Auditoria pagina e
  filtra, a tela de agente lista os modelos; o log da subida não traz ERROR novo.
