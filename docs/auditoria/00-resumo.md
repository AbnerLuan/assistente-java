# Auditoria pós-migração — resumo

Consolidação da spec 21 (2026-11-23), a partir dos 21 arquivos desta pasta. Só leitura: nada em `src/` mudou. Para o
dono aprovar: a ordem das specs (seção 4), as ADRs (seção 5, arquivos em `docs/adr/`) e as dúvidas marcadas como
**bloqueia** (seção 7).

Em uma frase: o código está correto e muito testado, as garantias estão amarradas e comentadas. O que pesa é o desenho
herdado do Python, não algum defeito: 196 achados de desenho (tipo 3), 103 imitações que ninguém observa (tipo 2) e 67
bordas observadas a isolar (tipo 1). Há **um defeito de comportamento** (o expurgo da assistente técnica nunca roda) e
**uma lacuna de rede** que bloqueia refatorar com segurança (o corpo das respostas não tem teste que sobreviva à troca de
`Map` por `record`).

## 1. Totais

Contagem das linhas das tabelas de cada arquivo, pelo **primeiro** tipo da coluna. Onde o arquivo deu tipo duplo, vale o
primeiro: `nucleo` tem 6 "1 / 2", 2 "2 / BANCO" e 1 "3 / DEP"; `testes-e-esteira` tem 2 "1 (dúvida)", 1 "2 / 1",
1 "2 (dúvida)" e 1 "TESTE / BANCO".

| Módulo | 1 | 2 | 3 | BANCO | TESTE | DEP | Total |
|---|---:|---:|---:|---:|---:|---:|---:|
| [nucleo](nucleo.md) | 10 | 17 | 25 | 8 | 2 | 3 | 65 |
| [atendimento](atendimento.md) (raiz) | 5 | 7 | 21 | 6 | 2 | 5 | 46 |
| [numeros](numeros.md) | 5 | 6 | 17 | 7 | 4 | 0 | 39 |
| [agentes](agentes.md) | 8 | 4 | 18 | 5 | 2 | 1 | 38 |
| [central](central.md) | 4 | 10 | 16 | 3 | 3 | 1 | 37 |
| [testes-e-esteira](testes-e-esteira.md) | 2 | 5 | 2 | 0 | 21 | 5 | 35 |
| [webhook](webhook.md) | 4 | 6 | 15 | 3 | 2 | 0 | 30 |
| [atendimento-painel](atendimento-painel.md) | 1 | 6 | 15 | 3 | 0 | 0 | 25 |
| [atendimento-assistente](atendimento-assistente.md) | 2 | 6 | 9 | 5 | 1 | 0 | 23 |
| [conversas](conversas.md) | 6 | 2 | 7 | 4 | 2 | 1 | 22 |
| [canal](canal.md) | 0 | 4 | 12 | 2 | 3 | 0 | 21 |
| [atendimento-envios](atendimento-envios.md) | 2 | 2 | 12 | 3 | 0 | 0 | 19 |
| [atendimento-indicadores](atendimento-indicadores.md) | 3 | 6 | 4 | 5 | 1 | 0 | 19 |
| [sessao](sessao.md) | 4 | 5 | 2 | 2 | 2 | 1 | 16 |
| [painel](painel.md) | 2 | 4 | 6 | 0 | 1 | 2 | 15 |
| [servicos](servicos.md) | 3 | 3 | 4 | 2 | 1 | 2 | 15 |
| [atendimento-sugestoes](atendimento-sugestoes.md) | 2 | 3 | 4 | 2 | 0 | 0 | 11 |
| [logs](logs.md) | 1 | 4 | 2 | 1 | 1 | 1 | 10 |
| [custos](custos.md) | 1 | 2 | 2 | 3 | 1 | 0 | 9 |
| [auditoria](auditoria.md) | 1 | 1 | 2 | 1 | 0 | 1 | 6 |
| [admins](admins.md) | 1 | 0 | 1 | 2 | 0 | 1 | 5 |
| **Total** | **67** | **103** | **196** | **67** | **49** | **24** | **506** |

Leitura: tipo 3 (refatora nas 23+) é 39%; tipo 2 (sai) é 20%, mas parte dele muda status ou corpo de borda e por isso
não cabe nas 23+ (seção 4); BANCO (67) fica para a fundação multi-cliente; o ATENDIMENTO inteiro (raiz + 5 subpacotes)
soma 143 achados, 28% do total.

## 2. Os 20 achados de maior retorno

Critério: o que destrava as outras specs, o que protege garantia ou o que tira mais código/risco por esforço.

| # | Achado | Onde | Tipo | Por que rende | Vai para |
|---|---|---|---|---|---|
| 1 | **Defeito:** o expurgo de 90 dias da assistente técnica nunca roda (`AssistenteTecnica.expurgar()` não é chamado pelo `ExpurgoDiario`; o Python chamava em `main.py:102`) | [atendimento-assistente #1](atendimento-assistente.md) | 3 | Dado guardado além do prazo; correção de uma linha com teste | 21b |
| 2 | O OpenAPI não tem schema de resposta (158 `"schema": {}`); o corpo que o painel lê só é segurado por asserções avulsas | [testes-e-esteira #2](testes-e-esteira.md) | TESTE | Sem golden de resposta, as 23+ refatoram sem rede no corpo | 22 (ADR-012) |
| 3 | 84 igualdades de texto cru e 112 `containsExactly` de chaves travam a ordem do JSON, que o painel não observa | [testes-e-esteira #11](testes-e-esteira.md) | 2 | A troca de `Map` por record quebra centenas de testes sem mudança real | 22 (ADR-006/012) |
| 4 | O contrato da spec 20 só trava rota e método | [testes-e-esteira #1](testes-e-esteira.md) | TESTE | Estender a status e parâmetros é barato e é rede | 22 |
| 5 | Validação manual à moda pydantic (`Pydantic`, 18 métodos, 25 classes em 9 módulos), repetida em todo controller | [nucleo #12](nucleo.md), [atendimento-painel #1](atendimento-painel.md) | 3 | Maior desenho à moda Python; Bean Validation já está no `pom.xml` sem uso | 23 (tradutor) + 24-29 (ADR-005) |
| 6 | Cinco leitores e três escritores de JSON no núcleo, mais ~15 mappers estáticos fora do Spring | [nucleo #24](nucleo.md), [agentes #20](agentes.md) | 3 | Um mapper só; ~1.500 linhas de parser próprio saem ou encolhem | 23-29 (ADR-007) |
| 7 | O núcleo importa `webhook`, `logs`, `central` e `numeros` (expurgo e máscara): a base depende do negócio | [nucleo #37, #50](nucleo.md) | 3 / DEP | Quebra 4 dos 8 ciclos | 23 (ADR-001/009) |
| 8 | `Jids` (e `Entrada`, `ContextoDaMensagem`) moram no `webhook` e são base de 9 módulos | [webhook #1](webhook.md), [atendimento #44](atendimento.md) | 3 | Quebra os ciclos com `canal`, `numeros` e `agentes` | 23 |
| 9 | `ClienteHttp` (base HTTP de 7 módulos) mora em `numeros.evolution`; trava de rede duplicada; prazos fixos | [numeros #13](numeros.md), [canal #5, #6](canal.md) | 3 | Fábrica única com timeout e trava; destrava os prazos curtos nos testes | 23 (ADR-008) |
| 10 | `agentes` virou biblioteca: `ClienteAnthropic`, `TravaDeRede`, histórico usados por 5 módulos | [agentes #14](agentes.md), [painel #8](painel.md) | 3 | Módulo `ia/` para os dois perfis; tira o ATENDIMENTO de dentro do PESSOAL | 23 / 26 |
| 11 | `enviarTextoSemLock` é público na interface do canal, fura a garantia 9 e não tem chamador | [canal #2](canal.md) | 3 | Reduz risco da garantia 9 com esforço P | 24 |
| 12 | `catch (Exception)` no laço do agente manda a mensagem de qualquer exceção ao modelo (um erro de SQL iria ao prompt) | [agentes #27](agentes.md) | 3 | Fecha um vazamento de texto interno para a Anthropic, esforço P | 26 |
| 13 | `Agendador` com 1.175 linhas e 22 dependências mistura threads, recuperação, pedido, envio, transferências e SQL | [atendimento #1](atendimento.md) | 3 | Maior arquivo do projeto; o corte em 7 classes já está desenhado | 28 |
| 14 | JWT do painel e do passe assinados à mão (o passe "byte a byte o PyJWT") | [nucleo #35](nucleo.md), [sessao #1](sessao.md) | 3 / 2 | Nimbus já no classpath; tira código de segurança caseiro | 23 / 27 (ADR-011) |
| 15 | `SELECT *` virando JSON por mapper genérico em 3 cópias: toda coluna nova vaza para a API (e, na config, para o modelo) | [atendimento-painel #3](atendimento-painel.md), [conversas #3](conversas.md), [atendimento-assistente #9](atendimento-assistente.md) | 3 | Fecha o contrato no código; prepara a fundação | 27-29 (ADR-006) |
| 16 | `EstadoDasConexoes`: 14 mapas paralelos e 40 métodos `synchronized` | [numeros #21](numeros.md) | 3 | Um record por instância num `ConcurrentHashMap`; some o "esquecer de limpar um mapa" | 25 |
| 17 | `PyValor`: modelo de valores do Python atravessando validação, mensagens e corpo da Central | [central #5](central.md) | 3 | Maior imitação de um módulo; sai com records do contrato da Central | 26 (ADR-007) |
| 18 | Os testes mais lentos esperam o prazo real de produção (60, 30, 20, 15 s); ~24 min de CPU por suíte | [testes-e-esteira #21, #22](testes-e-esteira.md), [canal #21](canal.md) | TESTE | Prazo por configuração encurta a suíte e a esteira | 22-24 (ADR-010/012) |
| 19 | Estado em memória (fila por conversa, travas, envios em dúvida, esperas e token do gateway, desfazer da Central) supõe uma instância | [atendimento #39](atendimento.md), [canal #13](canal.md), [central #28](central.md) | 3 | Registrar a restrição evita um defeito silencioso na fundação | ADR-009 |
| 20 | Um `dados_json` ou `mensagens_json` malformado derruba Indicadores e Sombra inteiros com 500, para imitar o `KeyError` do Python | [atendimento-indicadores #7](atendimento-indicadores.md), [atendimento-sugestoes #1](atendimento-sugestoes.md) | 2 | Uma linha ruim tira uma tela do ar | fim das imitações (500 herdados) |

Logo abaixo da linha de corte: dois mascaradores de segredo com regras sobrepostas ([nucleo #31](nucleo.md), garantia
5), máscara da assistente consultando o banco por folha de texto ([atendimento-assistente #11](atendimento-assistente.md)),
`ComandosDoColaborador` e `ClienteDoGateway` acima de 600 linhas ([atendimento #4, #8](atendimento.md)) e o `TesteBase`
recriando o banco inteiro antes de cada um dos ~16 mil casos ([testes-e-esteira #24](testes-e-esteira.md)).

## 3. Grafo de dependências entre módulos

Calculado pelos imports de `src/main` (nome totalmente qualificado incluído) e conferido com as seções "Dependências"
dos arquivos. Todos os 14 módulos usam o `nucleo`; essas setas foram omitidas, salvo as que fecham ciclo. As setas
vermelhas e grossas são **ciclos diretos** (8); o número é a quantidade de referências.

```mermaid
flowchart LR
  nucleo <==>|"expurgo 1 / 16"| webhook
  nucleo <==>|"expurgo 1 / 7"| logs
  nucleo <==>|"expurgo 1 / 41"| central
  nucleo <==>|"máscara 1 / 16"| numeros
  webhook <==>|"7 / Jids 2"| canal
  webhook <==>|"6 / Jids 1"| numeros
  webhook <==>|"RespostaDoAgente, TravaDeRede 2 / Entrada, Jids 13"| agentes
  numeros <==>|"gancho 1 / 36"| atendimento

  atendimento --> webhook
  atendimento --> canal
  atendimento --> agentes
  atendimento --> conversas
  atendimento --> custos
  atendimento -->|"ClienteAnthropicModelos"| painel
  atendimento -->|"NomesDeExcecaoHttpx"| servicos
  agentes --> canal
  agentes --> conversas
  agentes --> custos
  agentes -->|"ClienteHttp"| numeros
  central --> agentes
  central --> canal
  central -->|"meuJid"| conversas
  central -->|"ClienteHttp"| numeros
  central -->|"NomesDeExcecaoHttpx"| servicos
  servicos --> agentes
  servicos --> conversas
  servicos --> webhook
  servicos -->|"ClienteHttp"| numeros
  conversas --> custos
  conversas -->|"numeros.banco"| numeros
  conversas -->|"Jids"| webhook
  painel --> agentes
  painel --> numeros
  sessao -->|"OutroPainel"| painel
  admins -->|"Jids"| webhook
  canal -->|"ClienteHttp, Lids"| numeros
  auditoria

  linkStyle 0,1,2,3,4,5,6,7 stroke:#d33,stroke-width:3px
```

**Ciclos diretos (8):** `nucleo`↔`webhook`, `nucleo`↔`logs`, `nucleo`↔`central` (todos pelo `ExpurgoDiario`),
`nucleo`↔`numeros` (`RegistroDoServidor` → `WebhookDosNumeros`), `webhook`↔`canal` (`Jids`), `webhook`↔`numeros`
(`MaquinaDeConexao`/`Lids` contra `Jids`), `webhook`↔`agentes` (`RespostaDoAgente`/`TravaDeRede` contra
`Entrada`/`ContextoDaMensagem`/`Jids`), `numeros`↔`atendimento` (`GanchoNumeroCriado` → `ConfigDoAtendimento`).

**Ciclos longos** que somem junto: `webhook`→`numeros`→`atendimento`→`webhook` e
`atendimento`→`agentes`→`webhook`→`numeros`→`atendimento`.

**Dependências fora do lugar** (não são ciclo, mas saem na 23): `central`/`atendimento` → `servicos` só por
`NomesDeExcecaoHttpx`; 5 módulos → `numeros` só por `ClienteHttp`; `central` → `conversas` só por `meuJid`;
`servicos` → `agentes` só pelo formato do histórico; `sessao` → `painel` só por `OutroPainel`.

**Dentro do `atendimento`:** sem ciclos. Os subpacotes usam a raiz (painel 19 referências, indicadores 7, envios 4,
assistente 3), `envios` usa `painel` (3) e `sugestoes` usa `indicadores` (1); a raiz não importa os subpacotes. Os três
últimos são acoplamentos a desfazer na 29 ([atendimento-envios #8](atendimento-envios.md),
[atendimento-sugestoes #7](atendimento-sugestoes.md)).

Quebra proposta: o expurgo vira tarefa de cada módulo (ADR-009); `RegistroDoServidor` recebe uma interface de "tokens a
mascarar" implementada por `numeros`; `Jids`/`Lids`/`Entrada`/`ContextoDaMensagem` vão para `base.whatsapp`; o gancho de
número criado vira o evento `NumeroCriado`; `webhook` chama `agentes` por interface. Os oito ciclos somem na 23 e na 24.

## 4. Ordem recomendada das specs

Regra das 23+: **nenhuma mudança de comportamento**. Por isso o que é tipo 2 e muda status ou corpo de borda vai para
specs próprias ("fim das imitações"), e a correção do defeito vai antes de tudo.

| Ordem | Spec | Escopo | Justificativa (achados) |
|---|---|---|---|
| 0 | **20b** e **20c** (já na fila) | 20b: painel e guias no repo Java, build sem o repo Python. 20c: fim da máquina da troca (`trocar.sh` volta, homologação do Python, `referencia/`), nome do schema e a esteira sem Maven para `docs/**` | [inventário](../reestruturacao/inventario-python.md); [testes-e-esteira #30-#32](testes-e-esteira.md) completam a lista. Junto, a esteira deixar de rodar o Maven para `docs/**` fora de `docs/contrato/` ([testes-e-esteira #27](testes-e-esteira.md)) |
| 1 | **21b** | Ligar `AssistenteTecnica.expurgar()` no expurgo diário, com `try` próprio e o INFO, e teste | Defeito de comportamento ([atendimento-assistente #1](atendimento-assistente.md)); spec curta; precisa vir antes da 22 porque as 23+ não podem mudar comportamento e a 23 mexe justamente no `ExpurgoDiario` |
| 2 | **22** | Ferramentas: ArchUnit com linha de base, Spotless (commit só de formatação), Error Prone + NullAway em aviso; **rede**: golden de resposta por rota do painel comparado como JSON sem ordem de chaves, contrato estendido a status e parâmetros, base de teste única, utilitários de espera e falsas | ADR-002, 003, 012. Sem o golden ([testes-e-esteira #2, #11](testes-e-esteira.md)) as 23+ refatoram sem rede no corpo |
| 3 | **23** | Base: fatiar o `nucleo` em `base.*` + `compat/` + donos; quebrar os ciclos (expurgo por módulo, `Jids`/`Entrada`/`ContextoDaMensagem` para `base.whatsapp`, `ClienteHttp` para `base.http` com a trava de rede única, `ClienteAnthropic` e afins para `ia/`); tradutor do 422 em `compat/`; JWT do painel no Nimbus; configuração tipada da base; scheduler e `TarefaCancelada` | ADR-001, 004, 005, 007, 008, 009, 010, 011; [nucleo, proposta de fatiamento](nucleo.md); [nucleo #37, #50](nucleo.md), [webhook #1, #28](webhook.md), [numeros #13, #27](numeros.md), [agentes #14](agentes.md) |
| 4 | **24** | `webhook` + `canal` | [webhook #6, #15, #17, #22, #23](webhook.md); [canal #1, #2, #4, #7](canal.md). Entrada e saída do WhatsApp juntas: compartilham `CanalDaMensagem`, travas e testes (`test/canal` testa o webhook: [webhook #29](webhook.md)) |
| 5 | **25** | `numeros` | [numeros #19, #21, #23, #26](numeros.md); depende de `base.http` e do evento `NumeroCriado` |
| 6 | **26** | `agentes` + `central` (+ `ia/` se a 23 não fechar) | [agentes #19, #23, #27, #28](agentes.md), [central #5, #17, #18, #22, #27](central.md); laço de lembretes e rotina da Central num componente comum; 64 testes da Central saem de `test/agentes` |
| 7 | **27** | `conversas`, `sessao`, `painel`, `custos`, `logs`, `servicos`, `auditoria`, `admins`, com o pacote `historico` (formato da mensagem gravada, hoje `ExibicaoDeMensagem`) | [conversas #7, #15](conversas.md), [sessao #1, #8](sessao.md), [painel #5, #8](painel.md), [servicos #6, #10, #11](servicos.md), [auditoria #1, #5](auditoria.md). Módulos pequenos, sem ciclo entre si |
| 8 | **28** | `atendimento` raiz: `Agendador` em 7 classes, `ClienteDoGateway`, `ComandosDoColaborador`, `EstadoDaConversa`, `PedidoAoProvedor` tipado, enums de estado e modo | [atendimento #1, #4, #8, #10, #11, #12](atendimento.md) |
| 9 | **29** | Subpacotes do `atendimento` (`assistente`, `envios`, `indicadores`, `painel`, `sugestoes`) | [atendimento-assistente #8, #10](atendimento-assistente.md), [atendimento-envios #1, #3, #8](atendimento-envios.md), [atendimento-indicadores #8](atendimento-indicadores.md), [atendimento-painel #3, #5, #9](atendimento-painel.md) |
| — | **Fim das imitações** (fora das 23+, por lote) | Tipo 2 que muda status ou corpo em borda; cada spec traz a lista de mudanças de comportamento **aprovada pelo dono** e atualiza o contrato | Ver lotes abaixo |
| depois | Fundação multi-cliente | Os 67 achados BANCO, PostgreSQL, Flyway, `tenant_id`, transações; revisita a instância única | [README da reestruturação](../reestruturacao/README.md) |

**Lotes "fim das imitações"** (propostos; o dono aprova a lista de cada um):

- **FI-1 Validação e erros de borda** (recomendado **logo depois da 23**, porque sem ele as 24-29 teriam de reproduzir a
  coerção lax do pydantic em Bean Validation, ADR-005): JSON malformado sem token passa de 422 a 401 (ordem natural
  token → permissão → corpo) ([nucleo #5](nucleo.md)); `loc` do `json_invalid` sem a posição do Python
  ([nucleo #2](nucleo.md)); jiter no passe ([nucleo #3](nucleo.md), [sessao #2, #3](sessao.md),
  [testes-e-esteira #7](testes-e-esteira.md)); campos `type`/`input`/`ctx` e `extra_forbidden` por último
  ([atendimento-painel #1](atendimento-painel.md)); coerção lax ([nucleo #12](nucleo.md), [logs #2](logs.md));
  405 sem `Content-Length` explícito ([nucleo #8](nucleo.md)).
- **FI-2 500 herdados de dado ruim:** [nucleo #9](nucleo.md), [atendimento-indicadores #6, #7](atendimento-indicadores.md),
  [atendimento-sugestoes #1, #2](atendimento-sugestoes.md), [auditoria #4](auditoria.md).
- **FI-3 Rotas e respostas que só imitam o FastAPI/Starlette:** redirect de barra final `/api/logs/` e
  `/api/logs/origens/` ([nucleo #52](nucleo.md), [logs #1](logs.md), [testes-e-esteira #4](testes-e-esteira.md));
  `HEAD` 405 e MIME do Python ([painel #1, #2](painel.md)); 404 do Starlette no `/gateway/retorno` e o
  `EncodedSolidusHandling` global ([atendimento #26](atendimento.md), [nucleo #53, #54](nucleo.md)).
- **FI-4 Textos e campos visíveis** (só se o dono quiser mudar): "Conversa não encontrado"
  ([conversas #1](conversas.md)), `repr` de listas no `detail` ([numeros #5](numeros.md), [agentes #2](agentes.md),
  [conversas #5](conversas.md), [sessao #7](sessao.md)), mensagens do pydantic em inglês, nomes do httpx no `erro` do
  teste de serviço ([servicos #1](servicos.md)), `endpoint_configurado` ([atendimento-painel #13](atendimento-painel.md)),
  campos internos no detalhe da conversa ([conversas #3](conversas.md)), `201` com jid repetido
  ([admins, Dúvidas](admins.md)), `Cache-Control: no-store` no login ([sessao, Dúvidas](sessao.md)).
- **FI-5 Entradas impossíveis da Evolution e do modelo:** coerção de `fromMe`/`mimetype`/`NaN`
  ([webhook #5, #9, #11](webhook.md)), `timestamp` booleano ao serviço ([webhook #7](webhook.md)), lembrete com texto
  não-string ([agentes #8](agentes.md)), `statusReason` "como o `int()`" ([numeros #7](numeros.md)).
- **FI-6 Textos ao modelo** (se o dono decidir que mudam fora das 23+): erros do Python como `tool_result`
  ([agentes #6, #7](agentes.md), [central #4, #6, #7](central.md), [atendimento-assistente #4, #5](atendimento-assistente.md)).
- **Fios externos** (dependem de resposta, seção 7): corpo para a empresa no formato do `json.dumps`
  ([atendimento #29](atendimento.md)) e para a Central ([central #1](central.md)).

## 5. ADRs propostas

Todas com status "Proposta", em `docs/adr/`.

| ADR | Título | Recomendação |
|---|---|---|
| [001](../adr/001-estrutura-do-modulo.md) | Estrutura do módulo | `api/ application/ domain/ infra/` por módulo, raiz = API pública; módulos `base.*` sem regra de negócio (`base.json`, `base.http`, `base.tempo`, `base.erro`, `base.seguranca`, `base.config`, ...); módulo `ia/`; um `compat/` único para a borda observada |
| [002](../adr/002-verificacao-de-arquitetura.md) | Verificação de arquitetura | ArchUnit (regras finas de camada e pacote, `FreezingArchRule` como linha de base, só em teste); Spring Modulith fica como opção futura |
| [003](../adr/003-formatacao-e-analise-estatica.md) | Formatação e análise estática | Spotless com Eclipse JDT no estilo atual (tab, 120 colunas) num commit só de formatação, normalizando para LF; Error Prone + NullAway (JSpecify) em aviso com linha de base |
| [004](../adr/004-formato-de-erro.md) | Formato de erro da API | Manter `{"detail": ...}` em tudo; `ProblemDetail` só se houver `/api/v1`; `type`/`input`/`ctx` saem só numa spec "fim das imitações" aprovada |
| [005](../adr/005-validacao-de-entrada.md) | Validação de entrada | Records com Bean Validation (já no `pom`, sem uso) + um tradutor único do 422 em `compat/` com o formato atual; `Pydantic.*` sai módulo a módulo |
| [006](../adr/006-saida-da-api.md) | Saída da API | Records com campos explícitos, fim do `SELECT *` virando JSON e do `Map` na resposta; ordem de chaves não é contrato (salvo onde a tela a usa); rede = golden sem ordem da 22 |
| [007](../adr/007-json.md) | JSON | Um `JsonMapper` do Spring injetado; `JsonNode`/`Map` só na borda de terceiros; as imitações saem nas "fim das imitações" se mudam algo observável, nas 23+ se não mudam |
| [008](../adr/008-cliente-http.md) | Cliente HTTP | `RestClient` sobre o `httpclient5` do `pom`; fábrica única em `base.http` com timeout obrigatório e a trava de rede única; falhas por tipo Java; `NomesDeExcecaoHttpx` só no `compat/` |
| [009](../adr/009-agendamento-e-concorrencia.md) | Agendamento e concorrência | `TaskScheduler`/`@Scheduled` nos laços periódicos; ficam à mão, documentados, a fila por conversa, as travas de envio e o cancelamento do envio em massa; exceção única de cancelamento; restrição "uma instância por instalação" |
| [010](../adr/010-configuracao.md) | Configuração | `@ConfigurationProperties` tipado por módulo; `Segredos` continua lendo a variável crua (exceção documentada) |
| [011](../adr/011-autenticacao-e-jwt.md) | Autenticação e JWT | Nimbus (já no classpath) para o token e o passe; trocar o interceptor por Spring Security fica para depois, não recomendado agora |
| [012](../adr/012-rede-de-testes.md) | Rede de testes | Golden por rota do painel (JSON sem ordem), uma base de teste, falsas e "esperar até" consolidadas, prazos de teste por configuração; sem biblioteca nova |
| [013](../adr/013-logs.md) | Logs | Texto de log não é contrato (tipo 2, muda nas 23+); ficam os níveis gravados e as origens que a tela filtra |

**Decisões de padrão levantadas e não propostas agora** (sem arquivo):
- **SDK oficial `anthropic-java`** no lugar do HTTP cru ([agentes, Dúvidas 6d](agentes.md)): hoje o HTTP cru garante
  que os blocos de conteúdo (`server_tool_use`) voltam idênticos; reavaliar depois da 26.
- **Testcontainers (PostgreSQL)** nos testes ([testes-e-esteira, Candidatos](testes-e-esteira.md)): entra com a
  fundação multi-cliente.
- **springdoc-openapi** para gerar o contrato com schema de resposta ([testes-e-esteira #2, #3](testes-e-esteira.md)):
  o dono decidiu "contrato sem springdoc" na spec 20; o golden (ADR-012) cobre a necessidade.
- **Awaitility** e **WireMock/MockWebServer** ([testes-e-esteira #15, #19](testes-e-esteira.md)): opção dentro da
  ADR-012, não recomendadas agora.
- **Spring Security no lugar do interceptor** ([nucleo #35](nucleo.md)): opção dentro da ADR-011, depois.
- **Spring Modulith** (eventos persistentes): opção dentro da ADR-002, se a fundação pedir.
- **Mascarador de segredos único com contribuições por módulo** ([nucleo #31](nucleo.md)): é desenho, não
  biblioteca; decide-se na spec 23 com os testes de máscara como especificação.
- **Turno explícito no lugar de `ThreadLocal`** ([central #17](central.md)): padrão local da Central, decide-se na 26.
- **Gerador de records a partir do `integracao-openapi.json`** ([central, Dúvidas 5d](central.md)): não; records à mão.
- **Cache do Spring** ([painel #10](painel.md)): o cache à mão funciona; só se outro módulo precisar.
- **Execução paralela do JUnit** ([testes-e-esteira #25](testes-e-esteira.md)): só configuração; avaliar na 22 depois
  de isolar as falsas.

## 6. Divergências entre os arquivos de auditoria

Achados que se contradizem ou que não conferem com o código; o resumo e as ADRs já tomam partido.

1. **Bean Validation:** [agentes #1](agentes.md) diz que `spring-boot-starter-validation` é dependência nova;
   [numeros #1](numeros.md) e [sessao #4](sessao.md) dizem que já está no `pom.xml:47`. Conferido: está, sem uso em
   `src/main`. A ADR-005 parte disso.
2. **Texto de log:** tipo 1 em [agentes #11](agentes.md) e [central #15](central.md); tipo 2 em [webhook #10](webhook.md),
   [atendimento #25](atendimento.md), [servicos #8](servicos.md), [custos #4](custos.md) e
   [atendimento-assistente #3](atendimento-assistente.md). A ADR-013 propõe tipo 2.
3. **Logger com nome fixo `"assistente"`:** tipo 1 em [agentes #12](agentes.md), [sessao #9](sessao.md) e
   [painel #14](painel.md) (filtro "Origem"); tipo 2 em [numeros #8](numeros.md). Conferido em
   `nucleo/GravadorDeLogs.java:109-110`: qualquer logger do pacote da aplicação já grava a origem `assistente`, então é
   tipo 2.
4. **`json.dumps` em colunas `*_json` lidas só pelo Java:** tipo 1 em [agentes #3](agentes.md) (`ferramentas_json`) e
   [atendimento #28](atendimento.md) (`dados_json`, `mensagens_json`); tipo 2 em [nucleo #21](nucleo.md),
   [atendimento-painel #14](atendimento-painel.md) e [atendimento-assistente #19](atendimento-assistente.md). Na prática
   o efeito é o mesmo: fica até a fundação (`jsonb`), custo zero. Cuidado registrado: há comparação de texto `'{}'` em
   `ResumoDosNumeros.java:116` e `FerramentasDaAssistente.java:393`.
5. **Passe (`/api/auth/passe/trocar`):** [nucleo #3](nucleo.md) e [sessao #2](sessao.md) dão tipo 2 (o painel ignora o
   corpo do erro); [testes-e-esteira #7](testes-e-esteira.md) deixa "1 (dúvida)" porque quem chama é o outro painel.
   Prevalece a dúvida até o dono confirmar (seção 7, B4).
6. **Ordem de chaves:** [atendimento #7](atendimento.md) e [atendimento-indicadores #5](atendimento-indicadores.md) dão
   tipo 2, mas [atendimento-indicadores #4](atendimento-indicadores.md) mostra que a ordem de `saude.falhas.por_codigo`
   **é** observada (`Object.entries`). A ADR-006 faz a exceção explícita.
7. **Expurgo dos passes:** [sessao #12](sessao.md) propõe levá-lo para o `ExpurgoDiario`, enquanto [nucleo #37](nucleo.md)
   e a ADR-009 propõem desmontar o `ExpurgoDiario` em tarefas por módulo. Prevalece a ADR: o `sessao` agenda o seu.
8. **Inventário da spec 20:** diz que o `schema-python.sql` é usado por 3 testes; [testes-e-esteira #31](testes-e-esteira.md)
   acha mais 2 (`PaineisDeTeste`, `DrenagemDoWebhookTest`), e [testes-e-esteira #30](testes-e-esteira.md) acha
   dependências de deploy fora do inventário. Entram na 20b.
9. **Verificação da spec 21:** a spec diz que um PR só de `docs/` não dispara o Maven; [testes-e-esteira #27](testes-e-esteira.md)
   mostra que dispara para `docs/auditoria/` e `docs/adr/`. O PR desta spec vai rodar a suíte inteira.
10. **Nomes de módulo-base:** os arquivos usam `shared/...` (como o README); a ADR-001 usa `base.*`, por pedido do dono.

## 7. Dúvidas para o dono

Consolidadas dos 21 arquivos, sem repetição. **Bloqueia** = sem a resposta, a spec indicada não pode fechar o escopo.
Entre parênteses, a recomendação.

### A. Escopo das specs

1. **Bloqueia a 23+.** Tipo 2 que muda status ou corpo em borda que o painel não produz vai para specs "fim das
   imitações" próprias, por lote, com a lista aprovada por você, e as 23+ ficam sem mudança de comportamento?
   ([nucleo, D1](nucleo.md)) (Sim; FI-1 logo depois da 23.)
2. **Bloqueia a 22.** A 22 inclui o golden de resposta por rota do painel antes das 23+?
   ([testes-e-esteira, D4](testes-e-esteira.md)) (Sim.)
3. **Bloqueia a 21b.** Corrigir o expurgo de 90 dias da assistente técnica numa spec curta antes da 22?
   ([atendimento-assistente, D1](atendimento-assistente.md)) (Sim.)
4. A esteira para de rodar o Maven para `docs/**` fora de `docs/contrato/`? ([testes-e-esteira, D5](testes-e-esteira.md))
   (Sim, junto da 20b.)

### B. Quem observa a API e os fios externos

1. **Bloqueia FI-1, FI-3 e FI-4.** Existe algum cliente da API além do painel Angular (script, monitoramento, outra
   instalação, Central) que compare o texto do JSON, leia `type`/`input`/`ctx` do 422, dependa dos 422 de
   `extra_forbidden`/id não inteiro, das rotas com barra final, das formas extras de data em `desde`/`ate` ou dos campos
   internos do detalhe da conversa? ([nucleo, D4](nucleo.md); [numeros, D2](numeros.md);
   [conversas, D2, D4](conversas.md); [logs, D1, D2](logs.md); [testes-e-esteira, D3](testes-e-esteira.md))
2. **Bloqueia o tipo de [central #1](central.md).** A Central compara o corpo de um reenvio com a mesma
   `Idempotency-Key` byte a byte ou pelo JSON lido? O repo da Central não foi encontrado nesta máquina
   (`C:\Git\pessoal\central` não existe; busca em `C:\Git`, `C:\Temp`, `IdeaProjects` e `Documents` sem resultado), e o
   contrato só diz "com corpo diferente, 409 chave_reutilizada" (`docs/contrato/integracao-openapi.json:2131`).
   Enquanto não se souber, o corpo fica byte a byte (tipo 1). Observação: o risco real só existe se a forma de
   serializar mudar entre o envio e o reenvio (por exemplo, um deploy no meio do turno).
3. **Bloqueia o tipo de [atendimento #29](atendimento.md).** O endpoint e o gateway da empresa dependem dos bytes exatos
   do JSON (espaço depois de `,` e `:` no v1, forma compacta dentro da cifra)? (Hoje não há cliente em produção: decidir
   antes de ligar o primeiro.)
4. **Bloqueia FI-1 (passe).** As duas instalações que trocam passe estão no Java e alguém lê o `detail` do 422 do
   `POST /api/auth/passe/trocar`? ([sessao, D1](sessao.md); [testes-e-esteira, D1](testes-e-esteira.md)) (Se ninguém,
   os 137 casos do jiter saem.)
5. Algum gateway chama `/gateway/retorno` com `;`, `%2F`, `%00`, `//` ou não-ASCII e depende do 404?
   ([atendimento, D2](atendimento.md)) (Não; sai em FI-3 com o `passthrough` global.)
6. Algum serviço externo consome o `messageTimestamp: true` do destino SERVICO? ([webhook, D2](webhook.md)) (Não; vira
   só número em FI-5.)
7. Podemos assumir os tipos da Evolution (`fromMe` booleano, `mimetype` texto, sem `NaN`)? ([webhook, D3](webhook.md))
   (Sim, em FI-5.) E colher, sem dado real, uma resposta de `getBase64FromMediaMessage` de homologação para provar o
   decodificador do JDK? ([canal, D2](canal.md))
8. Ainda existe número com o webhook antigo, ou a rota `POST /webhook` (410) pode sair? ([webhook, D6](webhook.md))

### C. Textos visíveis, logs e modelo

1. **Bloqueia FI-4.** Mensagens do pydantic em inglês na tela: manter o texto literal em `compat/` ou traduzir?
   ([nucleo, D2](nucleo.md); [atendimento-painel, D1](atendimento-painel.md)) (Manter até o painel mudar.) Na mesma
   linha: `repr` de listas no `detail` ([numeros, D1](numeros.md); [agentes, D2](agentes.md)); "Conversa não encontrado"
   ([conversas, D1](conversas.md)); `erro` do teste de serviço com o nome do httpx ([servicos, D1](servicos.md));
   `endpoint_configurado` ([atendimento-painel, D2](atendimento-painel.md)); `201` com jid repetido
   ([admins, D1](admins.md)); `Cache-Control: no-store` no login e no renovar ([sessao, D2](sessao.md)); tabela MIME e
   `HEAD` ([painel, D1](painel.md)).
2. Texto de log conta como borda? E algum monitor externo (VPS, alerta, `grep`) depende de um texto, como
   `RateLimitError`? ([agentes, D1](agentes.md); [central, D2](central.md); [webhook, D1](webhook.md);
   [atendimento-assistente, D2](atendimento-assistente.md)) (Não; ADR-013.)
3. Textos que as ferramentas devolvem ao modelo (erros do Python, `repr`, `TypeError`): trocar por mensagens próprias
   entra nas 23+ ou num lote próprio? ([agentes, D5](agentes.md); [central, D3](central.md);
   [testes-e-esteira, D2](testes-e-esteira.md)) (Lote FI-6, para as 23+ ficarem sem mudança; tipo 1 só para o que a
   Central recebe: corpo, caminho, query.)
4. Lembrete com `texto` não-string: recusar ou manter a conversão do `sqlite3`? ([agentes, D4](agentes.md)) (Recusar,
   em FI-5.)
5. "Fontes:" anexado à resposta da assistente: manter o anexo no formato atual ou confiar no modelo?
   ([atendimento-assistente, D3](atendimento-assistente.md)) (Manter até a tela mudar.)
6. 500 por dado ruim (indicadores, sugestões, `ErroInternoDoPython`): trocar por 422 com texto (data absurda) e por
   "conta como sistema + WARN" (evento malformado)? ([nucleo, D3](nucleo.md);
   [atendimento-indicadores, D1](atendimento-indicadores.md); [atendimento-sugestoes, D1](atendimento-sugestoes.md))
   (Sim, em FI-2.)

### D. Dado gravado

1. O banco de produção do PESSOAL ainda tem o histórico importado do Python v1 (`meta.migracao_v1`,
   `historico_migrado`)? ([conversas, D3](conversas.md)) (Se não, `HistoricoMigrado` e o `foi_migrada` saem.)
2. `central_lembrete.lembrar_em` com o `+00:00` literal: manter até a fundação? ([central, D4](central.md)) (Sim.)
3. `ferramentas_json` com espaço: fica até virar `jsonb`? ([agentes, D3](agentes.md)) (Sim, custo zero.)
4. Datas sem fuso (`expira_em`, `proxima_tentativa`, `status_em`) lidas como hora local do navegador: ficam até a
   fundação ou vale spec antes? ([numeros, D3](numeros.md)) (Até a fundação.)
5. Arredondamento meio-par dos indicadores como regra documentada? ([atendimento-indicadores, D2](atendimento-indicadores.md))
   (Sim.)
6. `#ia <telefone>` com espaço Unicode raro: exatamente como hoje ou basta `UNICODE_CHARACTER_CLASS`?
   ([atendimento, D5](atendimento.md)) (Basta, com os casos do oráculo como prova.)

### E. Operação e fundação

1. A fundação multi-cliente prevê mais de uma instância do backend (ou do ATENDIMENTO)? ([nucleo, D5](nucleo.md);
   [webhook, D5](webhook.md); [canal, D1](canal.md); [atendimento, D4](atendimento.md)) (Registrar "uma instância por
   instalação" na ADR-009; não bloqueia as 23+.)
2. Dedupe "no máximo uma vez" do webhook (evento marcado antes do tratamento): é a semântica desejada na fundação?
   ([webhook, D4](webhook.md))
3. Manter threads e `SmartLifecycle` à mão no envio em massa? ([atendimento-envios, D1](atendimento-envios.md)) (Sim,
   ADR-009.)
4. A configuração do outro painel (`PAINEL_MASTER_SECRET`, `PAINEL_OUTRO_URL`) precisa mudar sem reiniciar?
   ([painel, D2](painel.md)) (Não; validada na subida. Afeta o escopo da 27.)
5. Preços da Anthropic por configuração, sem build? ([custos, D1](custos.md)) (Sim, com os valores de hoje como padrão.)
6. A senha do dono continua sendo a `ADMIN_PASSWORD` do `.env` na fundação, ou o dono vira usuário do banco?
   ([sessao, D3](sessao.md)) (Decidir na fundação.)
