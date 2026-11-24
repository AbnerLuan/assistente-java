# servicos

CRUD de `/api/servicos`, os dois testes de serviço (salvo e com os valores do formulário) e o destino SERVICO (repassa a mensagem do WhatsApp ao webhook do cliente e devolve o `reply`). Só no PESSOAL.
7 arquivos, 955 linhas (o maior é `ServicosController`, com 225). `NomesDeExcecaoHttpx` é usado por `central` e `atendimento`.
Estado: segurança cuidada (rede segura, prazo total, nada de cabeçalho em log). Sobram a tradução de exceções para nomes do httpx, dois leitores diferentes de `headers_json`, três clientes HTTP montados à mão e regras de negócio no controller.

Caminhos relativos a `src/main/java/br/com/confirmia/assistente/`. Painel = `frontend/` do commit `2615734` do repo Python.

**O que o painel observa aqui:** `core/api.ts` `Servico` (com `headers` já mascarados para quem só vê) e `ResultadoTeste` (`ok`, `status`, `tempo_ms`, `corpo`, `erro`). O `erro` aparece cru na tela do serviço (`servicos/servico-editor.page.ts:532-533`). Os 422 de validação aparecem como "campo: msg" (`shared/erro.ts:13-17`).

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | `NomesDeExcecaoHttpx`: traduz a exceção do Java para o nome da exceção do httpx (`ConnectError`, `ReadTimeout`, `RemoteProtocolError`...) | servicos/NomesDeExcecaoHttpx.java:23-79 | 1 | O `erro` do teste aparece na tela do serviço (`servico-editor.page.ts:533`) | médio | M | Fica, em `compat/`, com nome que diga o motivo. Trocar por mensagens em português é decisão do dono (dúvida 1) |
| 2 | Outros módulos usam os nomes do httpx como controle de fluxo e como texto gravado | servicos/NomesDeExcecaoHttpx.java:33-45 | DEP | `atendimento/HttpDaEmpresa.java:103` (`switch` sobre o nome); `central/ClienteDaCentral.java:146` | médio | M | Uso interno passa a ser um `enum` de falha de rede na base (`shared/http`); só a borda do teste de serviço traduz para o nome do httpx |
| 3 | Corpos `ServicoIn` e `ServicoTesteIn` validados à mão imitando o pydantic v2, com mensagens em inglês (`String should match pattern '^https?://'`) | servicos/ModelosDeServico.java:11-140 | 1 | O 422 aparece na tela do serviço (`shared/erro.ts:13-17`) | médio | M | Records + tradutor único do 422 em `compat/` (mesmo achado de `conversas` #2 e `sessao` #4) |
| 4 | Regras de cabeçalho "com a mensagem do Python", com o nome no `repr` | servicos/HeadersDeServico.java:12, :30-55 | 1 | O 422 "headers: Value error, O header 'Host' é controlado..." aparece na tela | baixo | P | As regras ficam (são proteção). O `repr` vai para o formatador único em `compat/` |
| 5 | Dois leitores de `headers_json`: `JsonLoads` (o `json.loads` do Python) no repasse e Jackson com `FAIL_ON_TRAILING_TOKENS` nas rotas; `ClassCastException` lançada para imitar o `TypeError` | servicos/EncaminhamentoHttp.java:156-174; servicos/ServicosController.java:46, :188-202 | 2 | O nome do erro só vai para o log (repasse) ou para o `erro` do teste, já traduzido. As duas leituras podem discordar sobre o mesmo dado gravado | baixo | P | Um leitor só (`HeadersGravados`, record) com exceção própria |
| 6 | Três clientes HTTP montados à mão (`ClienteHttp.criar` + `@PreDestroy` + `PrazoTotal` com `abort`), cada um com a sua leitura limitada do corpo | servicos/EncaminhamentoHttp.java:78, :90-93, :177-206; servicos/TestadorDeServico.java:46, :53-56, :83-107 | 3 | O mesmo padrão em `painel/ClienteAnthropicModelos.java:58` | médio | M | Um bean de cliente HTTP compartilhado com prazo total e teto de corpo. `RestClient` do Spring sobre o `httpclient5` que já está no `pom.xml:57`: candidato a ADR (cliente HTTP) |
| 7 | Corpo do ping montado como string "compacto como o json= do httpx 0.28" | servicos/TestadorDeServico.java:109-113 | 2 | O serviço do cliente lê JSON; ordem e espaços não mudam nada para ele. Os campos sim | baixo | P | Record `Ping` serializado pelo Jackson |
| 8 | Logs com o nome no `repr` do Python e `"None"` para id nulo | servicos/EncaminhamentoHttp.java:100-101, :120, :130, :152; servicos/TestadorDeServico.java:69, :77 | 2 | Aparecem na tela de Logs, mas ninguém depende do formato | baixo | P | Logar sem `PythonTexto.repr` |
| 9 | `postar` engole qualquer falha com o mesmo aviso "Serviço X falhou": inclusive falha ao gravar a mensagem no banco | servicos/EncaminhamentoHttp.java:111-132 | 3 | `gravarMensagem` (:114-115) roda dentro do `try` que trata erro do serviço; uma falha de banco vira "Serviço falhou: Exception" | baixo | P | Separar a gravação do `try` da chamada HTTP; a falha de banco vai para o log de erro com a exceção |
| 10 | O destino SERVICO depende de `agentes` (`EscritaDoHistorico`, `SystemPromptDoAgente.carimboAgora`, `TarefasDepoisDaMensagem`) para gravar no formato do histórico do agente | servicos/EncaminhamentoHttp.java:18-31, :113-115 | DEP | Comentário em :113: "Mesmo formato do destino AGENTE" | médio | M | O formato do histórico vai para o pacote `historico` (ver `conversas` #15); `servicos` deixa de importar `agentes` |
| 11 | Regras de negócio no controller: liberação da rede interna só pelo dono, queda da liberação ao trocar a URL, mascaramento dos cabeçalhos, "em uso" ao desativar | servicos/ServicosController.java:84, :110-122, :181-186 | 3 | Decisões de permissão e de domínio misturadas com HTTP | médio | M | Caso de uso em `application/` (`CadastroDeServico`) |
| 12 | Saídas como `Map<String, Object>` | servicos/ServicosController.java:205-224; servicos/TestadorDeServico.java:130-141 | 3 | Formas fixas em `core/api.ts` (`Servico`, `ResultadoTeste`) | baixo | P | Records `ServicoSaida` e `ResultadoDoTeste` |
| 13 | Nome repetido detectado pela palavra `CONSTRAINT` na mensagem da exceção; `INSERT` seguido de `SELECT id ... WHERE nome = ?`; data como texto | servicos/RepositorioDeServicos.java:19, :52-63, :81-92 | BANCO | Depende do texto de erro do driver do SQLite | médio | P | Fundação: `RETURNING id`, código SQLSTATE `23505`, `timestamptz` |
| 14 | `headers_json` gravado no formato do `json.dumps` do Python (`JsonDoPython.objeto`) | servicos/ServicosController.java:88, :125 | BANCO | Dado gravado; quem lê é o Java (item 5), que não depende do espaçamento | baixo | P | `jsonb` na fundação; até lá fica |
| 15 | Teste que fixa a tabela de nomes do httpx ("os nomes saem dos casos dos testes do Python") | src/test/java/br/com/confirmia/assistente/servicos/NomesDeExcecaoHttpxTest.java:25-26 | TESTE | Protege o `erro` que a tela mostra (item 1) | baixo | P | Manter enquanto o item 1 for tipo 1 |

## Dependências

**Usa:** `nucleo` (`CatalogoDePermissoes`, `ComCorpoJson`, `ErroHttp`, `Erros`, `ExigePermissao`, `JsonDoPython`, `JsonLoads`, `LocksDeConversa`, `Permissoes`, `PrazoTotal`, `Pydantic`, `PythonTexto`, `RedeSegura`, `Sessao`, `SoNoPerfil`, `TextoParaBanco`); `conversas` (`RepositorioDeConversas`, `DestinosEmUso`); `agentes` (`EscritaDoHistorico`, `SystemPromptDoAgente`, `TarefasDepoisDaMensagem`); `webhook` (`EncaminhamentoAoServico`, que `EncaminhamentoHttp` implementa, `ContextoDaMensagem`, `Entrada`); `numeros.evolution` (`ClienteHttp`).

**Usado por:** `atendimento` (`NomesDeExcecaoHttpx` em `HttpDaEmpresa`); `central` (`NomesDeExcecaoHttpx` em `ClienteDaCentral`); `webhook` pela interface `EncaminhamentoAoServico` (inversão correta: `webhook` não importa `servicos`).

Sem ciclos de import. A dependência `servicos → agentes` existe só pelo formato do histórico (item 10).

## Dúvidas para o dono

1. O `erro` do teste de serviço pode passar a ser uma mensagem em português ("Não conectou", "Demorou mais de 10 s"...) no lugar do nome da exceção do httpx? O painel mostra o texto como vier.
