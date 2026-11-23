# logs

Leitura dos logs do servidor (`GET /api/logs`, `GET /api/logs/origens`) e o expurgo de `log_servidor` com mais de 7 dias. A gravação dos logs mora em `nucleo/GravadorDeLogs`.
6 arquivos, 474 linhas. Usado por `nucleo/ExpurgoDiario`.
Estado: o módulo mais bem tipado do grupo (`ItemDeLog`, `Pagina` e `RespostaLogs` são records). Sobram o parsing manual da query e das datas à moda FastAPI/Python, o redirect de barra final e a dependência invertida com `nucleo`.

Caminhos relativos a `src/main/java/br/com/confirmia/assistente/`. Painel = `frontend/` do commit `2615734` do repo Python.

**O que o painel observa aqui:** `logs/logs.service.ts` manda `nivel`, `limite`, `origem`, `busca`, `desde`, `ate`, `antes_de` e `auto=1`, sempre em `/api/logs` e `/api/logs/origens`, sem barra final. A tela mostra o `detail` dos erros (`shared/erro.ts:29`) e rotula as origens por prefixo (`rotuloDaOrigem`).

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | Redirect 307 da rota com barra final, imitando o `redirect_slashes` do FastAPI | logs/LogsController.java:60-71 | 2 | O painel chama sem barra (`logs.service.ts`: `'/api/logs'`, `'/api/logs/origens'`) | médio | P | Tirar. As rotas `/api/logs/` e `/api/logs/origens/` saem do contrato: atualizar `docs/contrato/openapi-*.json` na mesma spec (ver dúvida 1) |
| 2 | Query lida à mão imitando o FastAPI e o pydantic: o último valor repetido vale, booleano aceita `on/t/y/yes/off/f/n/no`, inteiro por `BigInteger`, tamanho em pontos de código | logs/ParametrosDeLogs.java:11-90 | 2 | O painel manda só `auto=1` e números simples (`logs.service.ts:122-134`). O 422 `parametro_invalido` é tipo 1: a tela de Logs mostra o `detail` | médio | M | Record com `@RequestParam` e validação, mantendo o `detail` `parametro_invalido` e os limites (200 e 40 caracteres, 1 a 500) |
| 3 | `Instantes`: parser à mão do `datetime.fromisoformat` do Python (formato básico sem hífen, `t` minúsculo, vírgula na fração, segundos no deslocamento) | logs/Instantes.java:13-75 | 1 | O painel manda data de calendário e o início do período em ISO com `Z` (`logs.service.ts:127-131`); o 422 "desde deve ser uma data ou data e hora ISO" aparece na tela. As formas extras ninguém manda | médio | M | `DateTimeFormatter` do JDK para as formas que o painel manda, com teste. As outras saem por decisão do dono (dúvida 2) |
| 4 | O alvo da auditoria da leitura é JSON montado à mão no espaçamento do `json.dumps` do Python (`{"nivel": "ERROR", ...}`) | logs/LogsController.java:86-106 | 2 | Gravado em `painel_auditoria.alvo`, mas o leitor faz `readTree` (`auditoria/AuditoriaController.java:91`): o espaçamento ninguém vê, as chaves sim (tela de Auditoria) | baixo | P | Record + Jackson. Linhas antigas e novas convivem sem problema |
| 5 | Constantes repetidas: `DIAS_RETENCAO` em duas classes e o formatador de milissegundos em três | logs/ConsultaDeLogs.java:21, :25; logs/RepositorioDeLogs.java:14, :16; logs/Instantes.java:23 | 3 | Mesmo valor, três lugares | baixo | P | Um lugar só (configuração do módulo `logs`) |
| 6 | `escaparLike` copiado | logs/ConsultaDeLogs.java:41-43 | 3 | Igual a `conversas/RepositorioDeConversas.java:253-255` | baixo | P | Um utilitário de SQL na base (ou some na fundação) |
| 7 | `listar` tem 72 linhas: monta o SQL dinâmico, converte período em limites de `id` e faz uma consulta por nível, pensando no índice do SQLite | logs/ConsultaDeLogs.java:45-118 | BANCO | Comentários em :50 e :103 explicam a estratégia pelo índice `(nivel, id)` | médio | M | Na fundação, refazer com índice em `timestamptz` |
| 8 | Dependência invertida: `nucleo/ExpurgoDiario` importa `logs.RepositorioDeLogs`; a gravação de `log_servidor` mora em `nucleo/GravadorDeLogs` | logs/RepositorioDeLogs.java:10-12 | DEP | `nucleo/ExpurgoDiario.java:13`, `:74` | médio | M | Gravação, leitura e expurgo no módulo `logs`; o agendamento do expurgo chama `logs` pela API pública dele, ou cada módulo agenda o seu expurgo |
| 9 | Javadocs que descrevem pelo Python ("spec 30 do Python", "a mesma estratégia do listar_logs do Python", "o instante() do rotas.py", "o json.dumps do Python") | logs/ConsultaDeLogs.java:17; logs/LogsController.java:22, :86; logs/Instantes.java:13-17; logs/ParametrosDeLogs.java:11-13, :18 | 2 | Só texto | baixo | P | Reescrever dizendo a regra |
| 10 | Testes que portam o Python (`test_instante_unitario`) e conferem os nomes dos parâmetros "com o OpenAPI do Python" | src/test/java/br/com/confirmia/assistente/logs/InstantesTest.java:12; logs/ParametrosDeLogs.java:18 | TESTE | Os casos de `InstantesTest` fixam as formas extras do item 3 | baixo | P | Ao fazer o item 3, manter os casos das formas que o painel manda; o contrato passa a ser o `openapi-*.json` do Java (spec 20) |

## Dependências

**Usa:** `nucleo` (`Auditoria`, `ErroHttp`, `ExigePermissao`, `RedirectDeBarra`, `SemSessao`, `Sessao`).

**Usado por:** `nucleo` (`RepositorioDeLogs` em `ExpurgoDiario`). Ciclo de módulo: `logs → nucleo` e `nucleo → logs`.

## Dúvidas para o dono

1. Pode tirar o redirect `/api/logs/` → `/api/logs` (item 1)? O painel não usa, mas é rota do contrato.
2. `desde` e `ate` podem aceitar só as formas que o painel manda (data `AAAA-MM-DD` e data e hora ISO estendida, com `Z` ou deslocamento)? Quem chama a API por script pode estar usando o formato básico.
