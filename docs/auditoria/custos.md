# custos

Grava uma linha em `uso` por chamada à Anthropic (`RegistroDeUso`), calcula o custo pela tabela de preços (`TabelaDePrecos`) e monta os relatórios de `/api/custos` e do custo da conversa (`RelatorioDeCustos`).
5 arquivos, 401 linhas. Usado por `agentes`, `atendimento` e `conversas`.
Estado: simples e certo. Sobram a imitação do overflow de inteiro do Python, os preços no código e o relatório montado em `Map` com SQL do SQLite.

Caminhos relativos a `src/main/java/br/com/confirmia/assistente/`. Painel = `frontend/` do commit `2615734` do repo Python.

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | Custo calculado "na mesma ordem de operações do Python em double", "bit a bit o do Python" | custos/TabelaDePrecos.java:18-22, :83-90 | 1 | Dado gravado: `uso.custo_usd`, somado na tela de Custos e no detalhe da conversa (`core/api.ts` `Custos`, `Conversa.custo_hoje`) | baixo | P | A fórmula fica (é a natural). Tirar a referência ao Python dos comentários |
| 2 | `BigInteger` nas contagens e exceção com a mensagem do `OverflowError` do sqlite3 ("Python int too large to convert to SQLite INTEGER") | custos/ContagensDeUso.java:7-13, :26-31; custos/RegistroDeUso.java:16-19, :26, :55-60 | 2 | A mensagem só vai para o log; contagem de tokens acima de 2^63-1 não acontece | baixo | P | `long` com conferência própria (valor fora da faixa conta como falha de registro), mensagem em português |
| 3 | Tabela de preços e preço da busca web fixos no código ("Conferidos em 12/10/2026") | custos/TabelaDePrecos.java:32-68 | 3 | Preço novo exige build e deploy | baixo | P | `@ConfigurationProperties` (`assistente.precos.*`), com estes valores como padrão. Ver dúvida 1 |
| 4 | Aviso de modelo sem preço com o nome no `repr` do Python | custos/TabelaDePrecos.java:78 | 2 | Aparece na tela de Logs, mas ninguém depende das aspas simples | baixo | P | Logar o nome sem `PythonTexto.repr` |
| 5 | Relatório montado em `LinkedHashMap`/`HashMap` com cast `(Map<String, Object>)`; `resumoGeral` tem 87 linhas e mistura 4 consultas com a montagem da resposta | custos/RelatorioDeCustos.java:53-58, :62-81, :83-169, :172-181 | 3 | A forma está em `core/api.ts` (`Custos`, `CustoDoDia`, `CustoPorConversa`, `CustoPorAgente`, `CustoPorModelo`) | médio | M | Records de saída e um método por bloco (totais, por dia, por conversa, por agente, por modelo) |
| 6 | SQL que só roda no SQLite e datas comparadas como texto: `total()`, `min(:de, :mes, :semana)` escalar, `substr(criado_em, 1, 10)` | custos/RelatorioDeCustos.java:15-16, :46, :64, :79-83, :95, :112, :128, :139 | BANCO | `total()` e `min()` com vários argumentos não existem no PostgreSQL; o Javadoc diz que "um uso com data no futuro entra nos totais" | médio | M | Fundação: `coalesce(sum(...), 0)`, `LEAST`, `date_trunc` sobre `timestamptz` |
| 7 | `criado_em` gravado como texto com formatador próprio | custos/RegistroDeUso.java:25, :47 | BANCO | Mesmo padrão de 22 lugares no repo | baixo | P | `timestamptz` na fundação |
| 8 | O relatório lê tabelas de outros módulos (`conversa`, `agente`) por `LEFT JOIN` | custos/RelatorioDeCustos.java:94-131 | BANCO | `uso` não tem FK para `conversa` (comentário em :104) | médio | M | Na fundação, com as FKs e o `tenant_id`, decidir se o relatório continua com JOIN ou pede o nome a `conversas` e `agentes` |
| 9 | Teste que compara o custo "bit a bit com o float calculado pelo Python" | src/test/java/br/com/confirmia/assistente/custos/TabelaDePrecosTest.java:18, :28, :81-90 | TESTE | Protege o valor gravado (item 1); o oráculo é um literal tirado do Python | baixo | P | Manter os valores como esperado próprio; renomear sem o Python |

## Dependências

**Usa:** `nucleo` (`Erros`, `ExigePermissao`, `Pydantic`, `PythonTexto`).

**Usado por:** `agentes` (`RegistroDeUso`, `ContagensDeUso` em `LacoDoAgente`, `ExtracaoDeFatos`, `ResumoDoHistorico`); `atendimento` (`RegistroDeUso`, `ContagensDeUso` em `IaNaNuvem`, `ProvedorDoAtendimento`, `assistente/LacoDaAssistente`); `conversas` (`RelatorioDeCustos` em `ConsultaDeConversas` e `ConversasController`).

Sem ciclos. O acoplamento real com `conversas` e `agentes` é pelo banco (item 8).

## Dúvidas para o dono

1. Os preços devem poder mudar por configuração (`.env`/`application.yml`), sem build? Ou continuam no código, conferidos a cada spec?
