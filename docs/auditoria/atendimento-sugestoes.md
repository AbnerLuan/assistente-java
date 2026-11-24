# atendimento.sugestoes

O modo sombra do ATENDIMENTO: lista das sugestões (o que a empresa ou a IA responderia), o resumo com contagens e a avaliação
(boa, aceitável, ruim). 4 classes, 375 linhas. Pequeno e direto, mas com SQL e gravação no controller, saída montada da linha
crua do banco e três imitações de falha do Python que dão 500.

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | 500 que imita o Starlette (`allow_nan=False`) e o `json.loads` do Python: NaN/infinito ou um `mensagens_json` ilegível derrubam a lista inteira | `SaidaDaSugestao.java:63-74`, `:87-97` | 2 | `ErroInternoDoPython("valor fora do JSON")` e `("mensagens_json ilegível")`; uma linha ruim tira a tela Sombra do ar | baixo | P | Mostrar a sugestão com `mensagens: []` e logar WARN; numa spec de correção (muda o status) |
| 2 | 500 para data `desde` fora de 0001-9999 e aceitação de todos os formatos do `fromisoformat` do Python | `DesdeDaSugestao.java:28-46` | 2 | `IsoDoPython.momento` e `ErroInternoDoPython("date value out of range")`; o painel manda a data do seletor | baixo | P | `LocalDate`/`OffsetDateTime.parse` com 422 único; junto da mesma decisão de `atendimento-indicadores.md` #6 |
| 3 | Saída "com as 21 chaves na ordem do Python" montada a partir de `SELECT p.*` | `SaidaDaSugestao.java:21-31`, `:76-115` | 3 | `LinkedHashMap` com chaves fixas copiadas da linha crua; o mapper genérico `ResultSet → Map` (`:39-46`) é a 3ª cópia (ver `atendimento-painel.md` #3) | médio | M | `record SugestaoSaida` com os mesmos nomes (tipo 1: tela Sombra lê esses campos); ordem das chaves é tipo 2 |
| 4 | SQL de leitura e o `UPDATE` da avaliação dentro do controller; resumo devolvido como a linha crua do `SELECT` (alias = campo JSON) | `SugestoesController.java:33`, `:59-95`, `:106-131`, `:153-158` | 3 | `JdbcClient` injetado no controller; `new LinkedHashMap<>(linha)` em `:129` | médio | M | `RepositorioDeSugestoes` (infra) e caso de uso `AvaliarSugestao`; resumo como record |
| 5 | Média de duração com o `round()` do Python (meio-par) | `SugestoesController.java:130-131` | 1 | Quem observa: tela Sombra, resumo (`sombra.page.ts:165-166`, `segundos(r.duracao_media_ms)`) | baixo | P | Fica em `compat/` com os outros arredondamentos (ver `atendimento-indicadores.md` #3) |
| 6 | Motivos de transferência automática repetidos como texto fixo | `SugestoesController.java:133-137` | 3 | `List.of("limite_hora", "erro_ia", "muitos_turnos")` e a chave `"ia"`; a lista oficial é `Transferencias.AUTOMATICAS` (raiz) e os grupos são de `ContagemDeTransferencias` | baixo | P | Usar as constantes do domínio (enum de motivo) |
| 7 | `sugestoes` usa uma classe do subpacote `indicadores` | `SugestoesController.java:14`, `:36`, `:132` | 3 | `ContagemDeTransferencias.contar` | baixo | P | A contagem é regra de transferências: mover para a API pública do `atendimento` (junto de `Transferencias`) |
| 8 | `count(*) FILTER (WHERE ...)`, `avg` sobre inteiro e datas em texto comparadas com `>=` | `SugestoesController.java:79-83`, `:112-128` | BANCO | `p.iniciado_em >= ?` com texto ISO formatado por `DesdeDaSugestao` | baixo | M | `timestamptz` na fundação; o SQL de agregação vale nos dois bancos |
| 9 | `mensagens_json` em texto lido com `JsonDoPythonLido` | `SaidaDaSugestao.java:88-95` | BANCO | JSON guardado como texto em `atendimento_pedido` | médio | P | `jsonb` na fundação |
| 10 | Validação do `AvaliacaoIn` e dos filtros reproduz o pydantic | `ModelosDeSugestao.java:24-51`; `SugestoesController.java:49-58`, `:102-105`, `:148-151` | 1 | Quem observa: `loc` e `msg` do 422 no `mensagemErro` do painel (`shared/erro.ts:10-35`) | médio | M | Ver o achado agrupado em `atendimento-painel.md` #1 |
| 11 | Comentários de rastreio do Python (`rotas.py:...`, "o strip do pydantic", "Starlette") | `DesdeDaSugestao.java:15`; `ModelosDeSugestao.java:10`, `:17`; `SaidaDaSugestao.java:22-23`, `:63`; `SugestoesController.java:25` | 2 | 48 menções a `.py`, Python, pydantic ou Starlette no subpacote | baixo | P | Reescrever ao refatorar |

## Dependências

**Usa:**
- `atendimento.indicadores`: `ContagemDeTransferencias`.
- `conversas`: `ExibicaoDeMensagem` (texto do cliente com marcador).
- `webhook`: `Jids` (`telefoneDoJid`).
- `nucleo`: `ArredondamentoDoPython`, `ErroInternoDoPython`, `IsoDoPython`, `FromIsoFormat`, `JsonDoPythonLido`, `PythonTexto`,
  `Pydantic`, `Erros`, `ErroHttp`, `ExigePermissao`, `NoPerfilAtendimento`, `SoNoAtendimento`, `ComCorpoJson`.
- Tabelas: `atendimento_pedido` (leitura e escrita de `avaliacao`, `avaliacao_nota`), `conversa`, `numero`, `mensagem`.

**É usado por:** nenhuma classe de produção. A avaliação gravada é lida por `indicadores/SaudeESombra.java:152-155` (taxa do
sombra) e por `painel/ResumoDosNumeros.java:108-110` (sugestões sem avaliação).

## Dúvidas para o dono

1. **500 por linha ruim (#1):** aceita trocar por "mostra a sugestão sem as mensagens e loga" numa spec de correção?
