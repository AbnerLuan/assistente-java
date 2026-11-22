# PoC dos logs em Java: medição

## Resultado (2026-11-15)

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Esqueleto, contrato OpenAPI, schema do Python e spec (sessão principal) | ~25 min (00h52–01h17) | n/d |
| Implementação + 101 testes (implementador) | 15,5 min | ~169 mil |
| Revisão contra a spec (revisor) | 7 min, em paralelo | ~104 mil |
| Paridade Python × Java no mesmo SQLite (sessão principal) | ~10 min, em paralelo | n/d |
| QA (bloqueado pelo guarda, só leitura) | 8 min, em paralelo | ~99 mil |
| Correção do achado do revisor (JWT_SECRET curto) | ~5 min | n/d |
| **Total da fatia, depois do esqueleto** | **~28 min (01h17–01h45)** | **~370 mil + sessão principal** |

- Paridade: **0 diferenças em 42 verificações** (26 consultas válidas, 11 inválidas, 4 de token, origens e a linha da
  auditoria, byte a byte). Scripts em `scripts/paridade/`.
- Tamanho: a fatia no Python tem ~220 linhas não vazias (de `rotas.py` e `registro_logs.py`); no Java, ~850 linhas de
  produção e ~1.700 de teste. Fator de **~3,5×** em linhas de produção, puxado pelo que o FastAPI/pydantic dão de graça.
- O backend Python tem ~16.000 linhas não vazias (sem testes); a fatia é ~1,4% dele, mas trouxe o núcleo (token,
  permissão, auditoria, erros, relógio) que as próximas rotas reaproveitam.

## Projeção para o backend inteiro

- Linear pelo tamanho: ~70 fatias como esta × ~28 min ≈ **33 h** de relógio em série.
- Ajustes: as rotas de CRUD do painel ficam mais baratas (núcleo pronto, ~0,6×); o webhook, o canal, o lock por
  conversa, as ferramentas do modelo, a Evolution, as tarefas agendadas e os perfis ficam mais caros (~2–3×), porque têm
  concorrência e efeitos externos para testar com mock.
- Estimativa: **40–60 h de relógio em série** ou **15–25 h com 3 frentes paralelas**; tokens na ordem de **25–40
  milhões**. Fica no meio da estimativa anterior (25–45 h com 3 frentes) e com menos risco: a paridade automática pegou
  zero diferenças na primeira fatia.
- Incerteza: os Logs são uma das fatias mais fáceis (só leitura, sem efeito externo). A próxima fatia de verdade deve ser
  uma com escrita e efeito externo (ex.: Números, com a Evolution mockada) para calibrar o fator 2–3×.

## Rascunho do implementador

O tempo por etapa está na tabela acima; daqui para baixo ficam o que deu trabalho, as diferenças Python x Java e a
contagem de testes.

## Tamanho

- Código de produção: 17 arquivos Java, cerca de 850 linhas (`nucleo/` 11 arquivos, `logs/` 6).
- Testes: 101 métodos (172 execuções contando os parametrizados), mais o `contextLoads` que já existia.
- Python equivalente para a mesma fatia: `listar_logs`, `listar_origens_dos_logs`, `instante`, `checar_token` e
  `conferir_permissao` somam algumas centenas de linhas em `rotas.py`; o Java é maior porque tipa e valida à mão o que o
  FastAPI/pydantic dão de graça (ver abaixo).

## Testes: portados x novos

- `tests/painel/test_spec30_logs.py` tem 65 funções. **Portadas: 55** (31 de filtros e origens, 23 de permissão e
  auditoria, 1 do `instante()`), que viraram cerca de **61 métodos Java** (algumas funções do Python viraram vários
  métodos; as parametrizadas viraram `@ParameterizedTest`).
- **Não portadas: 10**, todas fora do recorte: plano de consulta sem ordenação temporária (EXPLAIN do SQLite do Python),
  índice de nível (migração), catálogo de permissões, perfil ATENDIMENTO (o Java não tem perfil), `/api/eu` e catálogo,
  API de usuários só aceita `ver`, usuário novo sem a função, usuário com `logs` não ganha outras telas, tela de
  auditoria, garantia 3 com `mascarar_segredos` (gravação, fora do recorte).
- **Novos: cerca de 40 métodos**: token (alg `none`/HS512, `exp` no limite, `v` float/booleano, sub fora do padrão,
  401 antes do 422), permissão lida do banco a cada pedido, 403 antes do 422, contrato lido do OpenAPI (nomes, limites,
  padrões, enum), banco de teste (schema completo, banco limpo por teste, Java não altera tabela), casos de quebra da
  spec (NUL, bytes inválidos na URL, `%`/`_`, 500 registros com o mesmo `criado_em`, `antes_de` no maior INTEGER) e
  unidades de data.

## O que foi mais trabalhoso

1. **Reproduzir o que o FastAPI/pydantic fazem sozinhos**: coerção de `int` e `bool` das query strings, 422 por
   parâmetro, "último valor vence" em parâmetro repetido, `len()` em caracteres, enum, `pattern`. No Spring isso virou
   um parser de parâmetros escrito à mão (`ParametrosDeLogs`), porque `@RequestParam` tipado devolve 400 e não 422.
2. **Datas ISO**: `datetime.fromisoformat` (3.11+) aceita muita forma; escrevi um regex que cobre as comuns.
3. **Token**: reproduzir o `jwt.decode` do PyJWT (ver diferenças) e o `exp <= agora`.
4. **Erros no formato do FastAPI**: `@RestControllerAdvice` + `HandlerInterceptor`; o Spring Security ficou só como
   moldura (cadeia `permitAll`, sem CSRF e sem sessão), senão ele responde 401/403 no formato dele.
5. **Infra de teste**: SQLite em memória compartilhada recriado do `schema-python.sql` a cada teste, relógio mutável
   com fuso fixo, tokens montados à mão (para poder montar `alg: none`).
6. Descobrir os nomes de pacote do Boot 4 / Jackson 3 (`tools.jackson.*`; `AutoConfigureMockMvc` em
   `org.springframework.boot.webmvc.test.autoconfigure`).

## Diferenças de comportamento Python x Java que apareceram

- **Interceptor antes do binding**: no FastAPI o 401/403 vem antes do 422 (as dependências rodam primeiro); no Spring
  isso só vale se a conferência estiver num interceptor, não no controller. Há teste.
- **`min(id)`/`max(id)` sem linhas**: `JdbcClient.query(ResultSetExtractor)` não aceita `null` ("No result from
  ResultSetExtractor"), o que deu 500 no período sem registros. O Python devolve `None` e segue. Os testes pegaram.
- **JSON numérico**: no PyJWT `type(v) is int` recusa `True`; no Jackson `true` é nó booleano e `1.0` é nó de ponto
  flutuante, então recusei por `isIntegralNumber()`. `exp` booleano/texto também recusado (o PyJWT faz `int(exp)`).
- **PyJWT**: `exp <= agora` já vence; `nbf` e `iat` no futuro recusam; `alg` tem de ser HS256 (inclusive `none`).
  A assinatura foi conferida à mão com HMAC-SHA256, porque as bibliotecas Java (ex.: Nimbus) recusam segredo com menos
  de 256 bits e aceitam o algoritmo que o cabeçalho disser conforme a configuração; o PyJWT não tem a primeira
  restrição. Base64url é decodificado sem padding.
- **Dígitos**: `Integer.parseInt` do Java aceita dígitos Unicode ("٣"); o Python-teste espera 422. Usei `[0-9]`.
- **Tamanho de texto**: `String.length()` conta UTF-16, o `len()` do Python conta pontos de código (emoji = 2 x 1);
  usei `codePointCount`.
- **Booleano `auto`**: o pydantic aceita `1/0/true/false/yes/no/on/off/t/f/y/n` em qualquer caixa; reproduzido.
- **Datas**: Java `LocalDateTime` não limita o ano a 1..9999 (o Python lança `OverflowError`/`ValueError`): conferi o
  ano depois da conversão de fuso e da soma do dia. `ZoneOffset` do Java só vai até 18h (o Python vai a 23h59). Datas
  de semana ISO (`2026-W41-1`) não são aceitas no Java. Fração de segundo é truncada para milissegundos nos dois.
- **Fuso local**: o Python usa o fuso do processo (`astimezone()`); no Java vem do `Clock` injetado, o que deixou o
  teste determinístico.
- **LIKE**: igual (é o mesmo SQLite): `ESCAPE '\'`, `%`, `_` e `\` escapados; é case-insensitive só para ASCII nos dois.
  NUL na busca não deu 500 nem truncou (conferido por teste).
- **Inteiros do SQLite**: o `sqlite-jdbc` devolve `Integer` para INTEGER pequeno e `Long` para grande; só afetou os
  testes. O `id` sai como número JSON, como no Python.
- **Auditoria**: o `alvo` é `json.dumps` do Python (`", "` e `": "` como separadores); montei a string à mão para sair
  idêntica e legível pelo painel. O `criado_em` é `LocalDateTime` do `Clock` em segundos (`db.agora()`).
- **422**: o corpo é `{"detail": "parametro_invalido"}` (texto fixo, sem eco do valor) e não a lista de erros do
  pydantic; a spec D3 aceita, o painel só lê o status.
- **Booleano de `ativo`/`trocar_senha`**: lidos como inteiro (0/1), como o Python faz com truthiness.

## Achados do QA (só leitura: o guarda do plugin não deixou escrever testes fora do repo da sessão)

- **Possível bug, sem teste ainda:** `auto=1` simultâneos do mesmo usuário podem gravar mais de uma linha de
  auditoria (`leituraRecente` e `registrar` não são atômicos; no Python não há `await` entre os dois). Só gera linhas a
  mais, sem efeito na resposta. Próxima volta: teste com 20 pedidos em paralelo esperando 1 linha, e o par sob um lock.
- Divergências sem efeito no painel (o painel nunca manda essas formas; o token só o servidor assina):
  - Token: `aud`, `jti`/`kid` não string e `crit` passam no Java (401 no PyJWT); `exp`/`nbf` como string numérica
    passa no PyJWT (401 no Java); lixo depois do JSON do payload passa no Java.
  - Parâmetros: `limite=5.0` e `1_0` passam no Python (422 no Java); `auto=" true"` passa no Java (422 no Python).
  - Datas: `z` minúsculo passa no Java; nbsp, espaço antes do offset, offset de 19h a 23h59 e semana ISO só no Python.
- Faltam conferir: `/api/logs/` com barra final (FastAPI 307) e `POST /api/logs` (405).

## QA no repo Java (2026-11-15, depois do `/abner:adotar`)

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| QA (19 testes novos, 3 achados) | 4,7 min | ~54 mil |
| Correção dos 3 achados (implementador) | 4 min | ~31 mil |

- **Auditoria duplicada confirmada** (`ConcorrenciaDeAuditoriaTest`, 20 `auto=1` simultâneos, `@RepeatedTest(5)`): saíam
  2 a 13 linhas em vez de 1, e o SQLite de teste (memória compartilhada) dava `database table is locked`. Corrigido com
  um lock em `Auditoria.registrarLeitura` em volta de checagem + gravação (o event loop do Python faz o mesmo papel).
- **405** sem `{"detail": "Method Not Allowed"}`: tratado no `TratadorDeErros`, com o header `Allow`.
- **Barra final**: `/api/logs/` e `/api/logs/origens/` davam 404; agora 307 para a rota sem barra, com a query, antes da
  autenticação (`@SemSessao`), como o `redirect_slashes` do FastAPI.
- Suíte: **197 testes, 0 falhas** (eram 178). Lição para a projeção: concorrência é onde o Java diverge sem avisar;
  as fatias com lock por conversa precisam de teste concorrente desde a primeira volta.

## Pendências desta entrega

- `busy_timeout`/WAL do SQLite de produção (o Python escreve no mesmo arquivo): ver `docs/pendencias.md`.

## Fatia 02: Números com a Evolution simulada (2026-11-15)

Primeira fatia com escrita e efeito externo: 7 das 10 rotas de `/api/numeros`, cliente da Evolution, token do webhook,
perfil, auditoria das escritas e validação no formato do FastAPI (spec `docs/specs/02-numeros.md`).

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Mapa da fatia no Python (Explore) e spec (sessão principal) | ~25 min | ~135 mil + sessão principal |
| Vermelho: 407 testes novos e a Evolution falsa (QA) | 40 min (09h22–10h02) | ~405 mil |
| Verde em 4 frentes paralelas (núcleo, Evolution, banco, paridade) + integração | 46 min (10h02–10h48) | ~536 mil (A 304, B 47, C 59, D 126) |
| Correção da D3 pela paridade (QA + implementador) | dentro do verde | ~46 mil + parte do A |
| **Total da fatia, depois da spec** | **~86 min** | **~1,1 milhão + sessão principal** |

- Suíte: **619 testes, 0 falhas** (eram 197; 608 antes dos achados do revisor). Testes da fatia: 181 métodos `ca02_*`, 411 execuções; 2 testes lentos de
  timeout custam ~15 s e ~10 s (a suíte foi de 12 s para ~49 s).
- Paridade Python × Java (`scripts/paridade/paridade_numeros.py`, Evolution falsa servindo os dois): **0 diferenças** em
  134 verificações (PESSOAL) e 126 (ATENDIMENTO), status, corpo, banco e pedidos recebidos pela Evolution.
- Portados: 21 dos 26 de `test_spec02_canal.py` (5 fora do recorte) e ~30 de `test_spec03_numeros.py` (51 marcas
  `// port:`); o resto são casos novos de quebra, perfil, concorrência e contrato.
- Tamanho: a fatia no Python tem ~450–500 linhas não vazias; no Java, **~1.760** de produção (728 no `nucleo/`, que as
  próximas rotas de escrita reaproveitam, e 1.034 em `numeros/`) e ~3.550 de teste. Fator de **~3,7×**, próximo dos
  3,5× da fatia 01.

### O que a paridade e o QA pegaram

- **422 do Python não é o do pydantic**: o `main.py` tem um handler próprio (`erro_de_validacao`) que devolve só
  `loc`/`msg`/`type`. A spec e os testes tinham sido escritos com o corpo do pydantic puro; só a paridade com o app real
  mostrou. Lição: capturar o contrato do **app** Python, não de um FastAPI de brinquedo.
- **`json_invalid` com a posição do `json.loads`**: o Java ganhou um validador que imita o `json/decoder.py` do CPython
  (conferido em 3.163 casos contra o Python real).
- **Retry escondido do JDK**: o `HttpClient` refaz sozinho GET com conexão caída (até 5 vezes); o httpx faz 1 pedido.
- **Pool de conexões**: o `application.properties` de teste substitui o de `main`; com 10 conexões no SQLite de memória
  compartilhada, os testes concorrentes davam `table is locked`. O pool de 1 ficou no código.
- **`foreign_keys=ON`** (igual ao Python) quebrou a recriação do banco de teste; o `TesteBase` passou a recriar sem FKs.
- Detalhes do pydantic que o Java erra sozinho: `strip` com U+00A0/U+3000, `$` do regex, tamanho em pontos de código,
  booleano lax (`yes`/`on`).

### Calibração da projeção

- Por linha de Python, a fatia 02 custou ~0,18 min de relógio e ~2,4 mil tokens, contra ~0,13 min e ~1,7 mil da fatia
  01: **~1,4×** a fatia de leitura, abaixo do 2–3× projetado, porque o núcleo (token, permissão, auditoria, erros) já
  existia e a validação agora também fica pronta.
- O paralelismo em 4 frentes encurtou o verde (núcleo, Evolution e banco foram escritos ao mesmo tempo); o vermelho, que
  é um QA só, ficou como a etapa mais longa. Dá para dividir o QA por CA nas próximas fatias.
- Projeção revista para o backend (~16.000 linhas): **~40–50 h de relógio em série**, ou **~15–20 h com 3–4 frentes**, e
  **~35–40 milhões de tokens**. As fatias com lock por conversa e tarefas agendadas (webhook, canal, envios) seguem como
  o maior risco e pedem teste concorrente desde o vermelho.

## Fatia 03: receptor do webhook, dedupe e lock por conversa (2026-11-15)

Entrada do caminho da mensagem: `POST /webhook` (410) e `POST /webhook/evolution/{instancia}/{token}`, processamento em
segundo plano, dedupe, lock por conversa e token fora do log (spec `docs/specs/03-receptor-webhook.md`). É a primeira
fatia com concorrência de verdade, o fator que a projeção ainda não tinha medido.

- Suíte: **1.103 execuções** (eram 619 antes da fatia); a fatia tem ~484 delas, em 20 classes. Estado da verde: 1.074
  passam. As 29 que não passam (20 falhas e 9 erros) estão em 3 classes e têm causa nos testes, não no código (ver o
  relatório da entrega): linha de `webhook_evento` da mensagem-sentinela contada por `eventosGravados()` (20) e marca
  de sessão encerrada que vaza entre testes pelo bean singleton (9).
- Tamanho: ~812 linhas não vazias de produção (Jids 168, ProcessadorDoWebhook 238, ReceptorDoWebhook 107,
  LocksDeConversa 92, BancoDoWebhook 84, TokenNoLog 48, FirewallDoWebhook 42, logback 17, executor 16). A fatia no
  Python tem ~330 linhas (roteamento.py:255-424, locks.py:1-58 e os helpers de jid), logo **~2,5×**, abaixo dos 3,5 a
  3,7× das fatias 01 e 02: o modelo de concorrência (executor de threads virtuais, `Semaphore` justo com contagem de
  usuários) é mais curto que o `asyncio` equivalente, porque o código fica sequencial.
- Concorrência, o que custou: um lock com 92 linhas (o do Python tem 58), nenhum estado compartilhado fora dele, e o pool
  de 1 conexão não vira gargalo porque nenhum trecho segura conexão enquanto espera (o processamento só pega a
  conexão por comando). 25 pedidos de conversas diferentes com o tratador bloqueado respondem todos em menos de 1 s e
  entram no tratador ao mesmo tempo; 20 entregas simultâneas do mesmo evento dão uma linha em `webhook_evento`.
- Achados: o firewall estrito do Spring Security responde 400 a caminhos com `;`, `%00` ou fora do ASCII antes do
  controller (o FastAPI dá 401), então `/webhook*` ganhou um firewall sem essas travas; o filtro de token no log
  precisou de conversores do Logback para a mensagem e para a exceção (um `TurboFilter` não troca o texto).

## Fatia 04: login, usuários e permissões (2026-11-15)

Ciclo de sessão do painel (`POST /api/auth/login|renovar|senha`, `GET /api/eu`), usuários (`/api/usuarios`, 6 rotas), leitor
da auditoria e catálogo de permissões completo (spec `docs/specs/04-login-usuarios.md`).

- Suíte: **1.503 execuções** (1.143 antigas + 360 da fatia); 1.500 passam. As 3 que não passam são contradições entre o teste e o
  Python (ver o relatório da entrega): `BloqueioDeLoginTest` linha 169, `CorpoJsonUtf8InvalidoTest` (caso ED A0 80) e
  `AuditoriaLeitorTest` linha 94 (o `%20%20` que o MockMvc codifica duas vezes). `BloqueioDeLoginTest` e o teste de tempo do CA04.5
  rodados 3 vezes cada: estáveis.
- Paridade Python × Java (`scripts/paridade/paridade_sessao.py`, portas 18310 e 18320): **0 diferenças** nos dois perfis; 257 passos
  do fluxo e 39 do bloqueio comparados por perfil (status, corpo, cabeçalhos do contrato, usuários, permissões e auditoria no
  banco), mais 13 passos do hash cruzado (Python, Java, Python no mesmo banco). Normaliza só token, `iat`/`exp`, horários, senha
  provisória e `Retry-After`.
- Tamanho: **~1.776 linhas não vazias de produção** em `src/main` (228 delas são o catálogo, dados do `permissoes.py`; 100 o validador
  da subida), contra ~750 não vazias, sem comentário, no Python (`rotas.py` 73-120, 169-208, 211-411, 600-901, `db.py` 874-915,
  `main.py` 190-244 e `permissoes.py`): **~2,4×**, abaixo dos 2,5 a 3,7× das fatias 02 e 03. O tempo de relógio e os tokens
  da fatia não foram medidos pelo implementador.
- Achados da paridade: o corpo JSON `null` é `missing` no FastAPI (o Java dava `model_attributes_type`; vale também em `/api/numeros`);
  `bytes` de surrogate (ED A0 80) decodificam no `json.loads` do Python (`surrogatepass`) e viram senha, não 400.
- Decisões de implementação: o scrypt usa um semáforo (cada hash tem ~16 MiB; o Python limita pelo executor); a leitura do hash na troca
  de senha filtra pela `versao_sessao` do token, para uma troca concorrente dar 401 como no Python (onde token e hash saem do mesmo
  turno do laço de eventos); o validador da subida lê os `@RequestMapping` dos beans do projeto, e não só o que o Spring mapeou
  (o Spring 7 só mapeia classe com `@Controller`).


### Tempo, tokens e calibração da fatia 04 (orquestrador)

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho: 360 testes novos (QA) | ~28 min (15h03–15h31) | ~280 mil |
| Verde + paridade da sessão (implementador) | ~38 min | ~392 mil |
| Três testes alinhados ao Python (sessão principal), revisão, achados 1/2/4 (QA + implementador) | ~29 min | ~244 mil |
| **Total da fatia, depois da spec** | **~95 min (15h03–16h38)** | **~916 mil + sessão principal** |

- Suíte: **1521 testes, 0 falhas**; paridades da sessão e dos Números com 0 diferenças (hash scrypt cruzado
  Python↔Java).
- Por linha de Python (~750 linhas na faixa portada): ~0,13 min e ~1,2 mil tokens, contra ~0,18 min e ~2,4 mil da fatia
  02: **~0,5–0,7×** a fatia de escrita com efeito externo, confirmando a hipótese de ~0,6× para o CRUD de painel com o
  núcleo pronto.
- O que a revisão pegou: segredo com `${` expandido pelo Spring (e o valor na mensagem de erro, garantia 5), o teste
  de tempo que era cronômetro, duas brechas no validador do catálogo. Lição: segredo nunca passa pelo resolvedor de
  placeholders; vale para toda variável nova.


## Fatia 05: status, opções, docs, agentes e serviços (2026-11-19)

`/api/status`, `/api/opcoes`, `/api/docs` e `/api/docs/integracao`, CRUD de agentes (com duplicar e conversas), CRUD de
serviços com os dois testes e a rede segura (spec `docs/specs/05-agentes-servicos.md`).

- Suíte (`python scripts/suite.py tudo`, depois dos 5 testes alinhados ao Python): **2.608 execuções, 0 falhas**, em
  293 s (eram 1.521; +1.087 da fatia).
- Paridade Python × Java (`scripts/paridade/paridade_painel.py`, portas 18400-18499): **0 diferenças**, com 197 passos
  no PESSOAL e 90 no ATENDIMENTO, e as tabelas `agente`, `servico` e `painel_auditoria` iguais. Os casos de servidor que
  trava, Anthropic lenta e Evolution lenta deram o mesmo resultado nos dois lados.
- Tamanho: **~2.124 linhas não vazias de produção** em `src/main`, contra ~600 do Python portado (D1): **~3,5×**,
  acima das fatias 02 a 04. O que pesa: `UrlDoPython` (o `urlsplit` do 3.13), `FaixasDeIp` (o `ipaddress` do 3.13),
  o prazo total dos clientes HTTP, `JsonDoPython` e o `repr`. São o custo de reproduzir no Java a biblioteca padrão
  do Python. Testes: ~6.560 linhas.
- Achados:
  - **QA:** 6 divergências entre spec e Python, decididas pelo Python (pendências de 2026-11-19).
  - **Revisão de segurança automática:** SSRF por diferença entre parsers, já que a URL é conferida pelo parser do
    Python e conectada pelo do Java. Fechada com `conferirPedido`.
  - **Implementador:** 5 testes contradiziam o Python. Conferi cada um no Python (o do surrogate rodando o
    pydantic 2.13) e alinhei os testes.
  - **Revisor:** `DOCS_DIR` e `ANTHROPIC_BASE_URL` não estavam ligados às propriedades.

### Tempo, tokens e calibração da fatia 05 (orquestrador)

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho: ~365 métodos de teste (QA) | ~42 min (21h07–21h49) | ~512 mil |
| Verde, SSRF e paridade (implementador) | ~45 min (21h50–22h35) | ~423 mil |
| 5 testes alinhados, suíte, revisor, correção (sessão principal + revisor) | ~15 min | ~136 mil + sessão principal |
| **Total da fatia, depois da spec** | **~103 min (21h07–22h50)** | **~1,07 milhão + sessão principal** |

- **Por linha de Python** (~600 linhas):
  - Esta fatia: ~0,17 min e ~1,8 mil tokens.
  - Fatia 04: ~0,13 min e ~1,2 mil.
  - Fatia 02: ~0,18 min e ~2,4 mil.
  - Fator contra a fatia 02: **~0,95× no relógio e ~0,75× nos tokens**. Fica acima dos ~0,6× previstos para CRUD de
    painel.
- **Lição:** ~0,6× vale para CRUD puro. Fatias que portam pedaços da biblioteca padrão do Python (parser de URL,
  `ipaddress`, `repr`, httpx com prazo total) voltam para perto de 1×, tanto no tempo quanto no tamanho (3,5×). Na
  projeção, as rotas de integração e rede devem ser contadas como 1×.

## Fatia 06: conversas, fatos, resumo, perfil, custos e admins (2026-11-20)

Rotas de `/api/conversas` (17), `GET /api/custos` e `/api/admins`, com `para_exibicao`, `foi_migrada` e os relatórios de
custos (spec `docs/specs/06-conversas-custos-admins.md`). Primeira fatia da maratona autônoma: a spec foi escrita por
um agente, sem entrevista, com as decisões nas pendências.

- Suíte (`python scripts/suite.py tudo`): **3.847 execuções, 0 falhas** em 256 s, antes do ajuste de propriedades
  de teste. Depois dele, a suíte rodou de novo antes do merge.
- Paridade Python × Java (`scripts/paridade/paridade_conversas.py`, portas 18500-18599): **0 diferenças**, com 410
  passos por perfil. As tabelas `conversa`, `fato`, `perfil`, `admin`, `mensagem` e `painel_auditoria` terminaram
  iguais. O `repr` de float bateu byte a byte (`1e-05`, `0.30000000000000004`, `5e-324`).
- Tamanho: **~1.670 linhas de produção** sem comentário (2.006 adicionadas), contra ~550 do Python: **~3×**. Pesam
  `JsonDoPythonLido` (o `json.loads`/`json.dumps` do bloco migrado, byte a byte), o `ReprDeFloat` e o leitor de real
  estrito do pydantic.
- Achados:
  - O QA achou 9 divergências entre a spec e o Python; todas seguiram o Python.
  - O implementador achou que o MockMvc recodifica `%40`.
  - O revisor achou que 51 classes de teste rodavam sem o profile `test`, com a URL da Anthropic no padrão real. A
    correção foi pela raiz, e o `SemRedeTest` agora cobre esse caso.

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Spec (agente, sem entrevista) | ~13 min | ~169 mil |
| Vermelho (QA) | ~38 min (23h11–23h49) | ~498 mil |
| Verde e paridade (implementador) | ~40 min | ~447 mil |
| Alinhamento, revisor, correções e suíte | ~25 min | ~131 mil + sessão principal |
| **Total** | **~1h55 (22h58–00h45)** | **~1,25 milhão** |

- Por linha de Python: ~0,21 min e ~2,3 mil tokens, contando a spec. Sem a spec, ~0,19 min e ~2,0 mil, perto da
  fatia 05: a leitura byte a byte do formato do Python volta a custar ~1×.

## Fatia 07: Números restantes e conexão (2026-11-20)

`POST /api/numeros/conectar-novo`, `GET /api/numeros/{id}/qr`, `POST /api/numeros/{id}/reconectar`, o `qrcode.updated` e o
`connection.update` completos (último ativo, conflito 440, sessão perdida), a reconexão automática e a verificação
periódica com healthchecks (spec `docs/specs/07-numeros-conexao.md`). É a primeira fatia com tarefas de fundo e estado
em memória concorrente.

- Suíte (`python scripts/suite.py tudo`): **4.398 execuções, 0 falhas** (eram 3.848). Rodou de novo depois das
  correções do revisor, antes do merge.
- Paridade Python × Java (`scripts/paridade/paridade_numeros_conexao.py`, portas 18600-18699): **0 diferenças**, com
  107 passos no PESSOAL e 106 no ATENDIMENTO, comparando o texto cru. As paridades das specs 02 e 03 continuam com 0
  diferenças.
- Tamanho: **~1.600 linhas de produção** (+1.701/−101, com comentários) contra ~570 do Python: **~3×**.
- Achados:
  - **QA:** 5 divergências entre a spec e o Python (atomicidade da reconexão, GET com zero números, `statusReason`
    Unicode, `reiniciarTudo`, D8 revista).
  - **Implementador:** 7 testes contradiziam o Python; o QA os alinhou.
  - **Revisor:**
    - `connection.update` sem atomicidade entre memória e banco;
    - contexto com o laço real de 5 min sobrevivendo no cache dos testes.
    - Os dois foram corrigidos.

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Spec (agente, em paralelo com a 06) | ~15 min | ~249 mil |
| Vermelho, 328 métodos (QA) | ~43 min (00h48–01h31) | ~423 mil |
| Verde e paridade (implementador) | ~50 min (01h32–02h22) | ~355 mil |
| 7 testes (QA), revisor, correções e duas suítes | ~30 min | ~190 mil + sessão principal |
| **Total, sem a spec** | **~2h05 (00h48–02h50)** | **~0,97 milhão** |

- Por linha de Python (~570): ~0,22 min e ~1,7 mil tokens, sem a spec. O fator de concorrência e tarefas de fundo
  ficou perto de 1,2× a fatia 05, abaixo dos 2 a 3× previstos: o estado em memória do Python, sem await, vira seções
  `synchronized` diretas.

## Fatia 08: Envio no WhatsApp (2026-11-20)

Canal da Evolution (`sendText`, `digitando`, mídia, ids do bot), envios em dúvida, trava de envio e eco em curso, fila
por conversa com reserva FIFO do lock, tratador do PESSOAL sem LLM (comandos, grupo, áudio, imagem, limite diário) e
o disparo de lembretes (spec `docs/specs/08-envio-whatsapp.md`). É a fatia da garantia 9, com a trava absoluta de
nunca falar com a Evolution real.

- Suíte (`python scripts/suite.py tudo`): **4.928 execuções, 0 falhas** (eram 4.398), 17 ignoradas; rodou depois do revisor, antes do merge.
- Paridade Python × Java (`scripts/paridade/paridade_envio.py`, portas 18700-18799): **0 diferenças**, com 40 passos no
  PESSOAL e 3 no ATENDIMENTO (o resto do atendimento é da spec 12).
- Tamanho: **~2.200 linhas de produção** (+2.342/−120) e ~6.600 linhas de teste (530 execuções novas, 166 testes
  Python portados).
- Achados:
  - **QA:** 6 divergências entre spec e Python (áudio só de quebras, `conversaId` anulável, canal sem trava, etc.).
  - **Implementador:** 4 defeitos de apoio dos testes corrigidos sem enfraquecer asserção; 8 decisões de
    concorrência (fila só da fase 1, reserva do lock na ordem de chegada).
  - **Revisor:** sem achado de correção; observação de baixo risco sobre o `load_dotenv()` do Python da paridade,
    que virou pendência.

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho, ~300 métodos (QA) | ~2h08 (02h47–04h55) | ~520 mil |
| Verde e paridade (implementador) | ~53 min (04h56–05h49) | ~482 mil |
| Revisor | ~13 min | ~159 mil |
| **Total, sem a spec** | **~3h15 (02h47–06h05)** | **~1,16 milhão** |

- O vermelho foi a etapa mais cara: os testes de concorrência e de relógio real (timeouts de 15 s, 20 s, 30 s) exigiram
  muitas rodadas numa cópia com stubs.

## Fatia 10: cérebro do PESSOAL (laço do LLM, ferramentas, memória, custos, serviço e transcrição) (2026-11-20)

Cliente da Anthropic por HTTP cru (com as 2 retentativas, o `x-should-retry` e o `retry-after` do `anthropic==1.8.0`), laço de
até 5 chamadas, ferramentas de lembrete e de busca no histórico presas à conversa, system prompt, escrita do histórico, memória
automática (fatos e resumo pelo Haiku), tabela de preços e `uso`, encaminhamento ao serviço, transcrição pelo `transcritor/`
lateral e o encaixe da Central (spec `docs/specs/10-cerebro-pessoal.md`). É a fatia da garantia 6, com a trava absoluta de nunca
falar com a Anthropic, a Evolution, um serviço ou um transcritor reais.

- Suíte (`python scripts/suite.py tudo`, depois das correções do revisor, antes do merge): **5.748 execuções, 0 falhas**, 17
  ignoradas, em 618 s (eram 4.928). O alvo `transcritor` (também no `tudo`): 8 testes, com o `WhisperModel` falso, em 5 s.
- Paridades anteriores com o jar final: envio (spec 08), números (02), sessão (04), painel (05) e conversas (06) com **0
  diferenças**. As de webhook (03) e números e conexão (07) falham **do lado Python**, igual com os scripts da `main` (o Python
  derruba uma conexão no webhook e passa dos 30 s na de conexão): não é regressão do Java, e ficou como pendência.
- Paridade Python × Java (`scripts/paridade/paridade_cerebro.py`, portas 18800-18899): **0 diferenças**, com 45 casos no
  PESSOAL e 2 no ATENDIMENTO, comparando texto canônico (chaves ordenadas; `1`, `1.0` e `true` diferem) e o corpo do webhook cru.
  Cada lado mandou **72 pedidos à Anthropic falsa** e os dois receberam o mesmo corpo JSON inteiro (inclusive os blocos
  `server_tool_use` e `web_search_tool_result` ecoados), as mesmas respostas de ferramenta com as mensagens de erro do Python, o
  mesmo `uso` (`custo_usd` pelo `repr`) e as mesmas tabelas `mensagem`, `fato`, `lembrete` e `conversa`. No ATENDIMENTO, zero
  pedidos à Anthropic, ao serviço e ao transcritor. Nada ficou escutando nas portas 18800-18899.
- Tamanho: **~2.900 linhas de produção Java** (30 arquivos novos, 2.769 linhas, mais ~170 alteradas) e **~1.880 sem comentário,
  importação nem pacote**, contra ~745 linhas de Python (D1): **~2,5×**. Pesam o cliente HTTP com a política de retentativa
  (`ClienteAnthropic`), o `sem_acento` com ICU4J e o registro de função no pool (`SemAcento`), a semântica de texto do Python
  (`PythonInt`, `PythonStr`, `Strptime`, `ArgumentosDoPython`), a busca no histórico e o `EncaminhamentoHttp`. Fora do Java:
  `transcritor/` (98 linhas de servidor e 135 de teste), `paridade_cerebro.py` (601) e `anthropic_falsa.py` (222). A previsão
  era ~1,2× a fatia 08; o fator observado é maior porque o texto do Python (`int()`, `str()`, `strptime`, `casefold`) e o cliente HTTP
  reproduzem a biblioteca padrão e o SDK.
- Testes (do QA, commit do vermelho): ~7.560 linhas e 813 execuções novas; **200 marcas `// port:`** (os 170 portados diretos
  mais os complementos das fatias 06 e 08), os 43 da Central ficam para a spec 11.
- Achados:
  - **QA:** 7 decisões entre spec e Python já nas pendências (`Strptime`, `NADA`, `ǅ`, `retry-after` etc.).
  - **Implementador:** 3 testes contradiziam o Python e foram alinhados, cada um conferido no `.venv` do repo Python
    (`retry-after` enorme vale 4.294.967 s, `cancelar_lembrete` com id fora de 64 bits dá o `OverflowError` do `sqlite3`,
    `conferir_url` não confere o esquema); 3 defeitos de apoio dos testes (`SemAcentoTest` com `single()` de valor nulo,
    a ordem dos `@DynamicPropertySource` do pai e do filho, e o `GanchosPadraoTest` da spec 08, cujos ganchos padrão agora
    são os reais) corrigidos sem enfraquecer asserção.
  - **Paridade:** o único ponto de diferença da primeira rodada foi o "digitando…" (o Python o cancela antes de chamar a Evolution
    quando a falsa responde na hora; o Java o dispara na hora), que ficou fora da comparação.
  - **`.env`:** a pendência do revisor da spec 08 estava coberta pela troca de `dotenv.load_dotenv`; agora os `subir_python*.py`
    também conferem que as chaves só do `.env` real não chegaram ao processo.
  - **Revisão automática de segurança:** 2 achados, corrigidos (resposta do serviço sem teto; `Content-Length` negativo no
    `transcritor/`).
  - **Revisor:** pools HTTP no padrão do Apache (5 por rota) na Anthropic, no serviço e no transcritor, segurando o lock na
    6ª chamada simultânea (o Python usa 1000); faltava o teste de conexão recusada; tetos de corpo na Anthropic, no
    transcritor e na mídia. Tudo corrigido, com testes que falham com o pool antigo. O `retry-after` gigante segurando o lock
    ficou como decisão do dono (recomendação: teto de 60 s).
  - **Suíte completa:** 1 teste da spec 08 (`ca08_13`) conferia o mapa de locks antes de a última thread soltar a vaga;
    corrigido com prazo, sem vazamento na produção.

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho, 421 métodos e ~813 casos (QA) | ~1h08 (06h15-07h23) | ~615 mil |
| Verde, paridade e `transcritor/` (implementador) | ~1h10 (07h25-08h35) | ~645 mil |
| Revisor, correções, paridades anteriores e duas suítes | ~1h (08h35-09h30) | ~196 mil + ~30 mil + sessão principal |
| **Total, sem a spec** | **~3h15 (06h15-09h30)** | **~1,5 milhão** |

- Custo por linha de Python (~745): ~0,26 min e ~2,0 mil tokens, sem a spec; acima das fatias 05 (~0,17 min) e 06 (~0,19 min)
  pelo tempo de relógio das suítes e paridades repetidas, com tokens no mesmo patamar.

## Fatia 09: passe entre painéis (2026-11-20)

`POST /api/auth/passe` e `POST /api/auth/passe/trocar` (spec `docs/specs/09-passe-paineis.md`): passe HS256 curto e de uso
único com `PAINEL_MASTER_SECRET`, no formato do PyJWT 2.15.1, anti-replay pelo `jti` na `painel_passe_usado`, validação da
subida, leitor de JSON no formato do jiter (pydantic-core 2.46.5) e máscara `#passe=` no log.

- Suíte (`python scripts/suite.py tudo`, depois do revisor, antes do merge): **6.663 execuções, 0 falhas**, 17 ignoradas, em 758 s
  (eram 5.756 na `main`); transcritor ok.
- Paridade Python × Java (`scripts/paridade/paridade_passe.py`, portas 18900-18999): **`TOTAL DIFERENÇAS: 0`**.
  - A (mesma sequência nos dois pares): 301 passos no Python e 301 no Java, 0 diferenças; `painel_passe_usado` (PESSOAL 1
    linha, ATENDIMENTO 16), as colunas e `painel_auditoria` (8 e 1 linhas) iguais.
  - B (cruzado): Python PESSOAL → Java ATENDIMENTO, Java PESSOAL → Python ATENDIMENTO, Python ATENDIMENTO → Java PESSOAL e
    Java ATENDIMENTO → Python PESSOAL, os quatro com 200 e sessão válida no destino.
  - C (anti-replay compartilhado, mesmo SQLite): 200 num e 401 no outro, nos dois sentidos, 2 linhas.
  - D (bloqueio): 37 passos por lado, 0 diferenças. E (configuração): desligado, 14 passos, 0 diferenças; 20
    configurações inválidas × 2 processos, todos saem sem subir, citam a variável e nunca o valor.
- Tamanho: **~750 linhas não vazias e sem comentário de produção em arquivos novos** (`JsonDoJiter` 402,
  `ServicoDePasse` 197, `PasseController` 109, `RepositorioDePasses` 27, e as duas classes de configuração) mais ~95
  alteradas (`OutroPainel.validar`, `ModelosDeSessao.lerPasseIn`, `TokenNoLog`, `JsonDoPythonLido` movido para `nucleo/`),
  contra as **~165 do Python**: **~5×**, acima dos ~3,5× esperados. O que pesa é o `JsonDoJiter` (o jiter, com a posição
  exata de cada erro) e o decodificador do PyJWT.
- Achados do implementador:
  - **jiter:** a coluna do UTF-8 inválido é medida na fita decodificada (os escapes contam pelo que viram) e o número
    acima de 4300 dígitos aponta para `min(fim, início + 4302)`; descobertos por diferencial contra o `.venv` em 20 mil
    corpos mutados (0 divergências no fim).
  - **Testes alinhados ao Python** (5): `JsonDoJiterTest` (detail em texto), `PasseBloqueioTest` (iat +30 s),
    `PasseDoisPaineisTest` (expurgo no recusado), `PasseServidorRealTest` (resposta chunked) e
    `OutroPainelNoStatusInvalidoTest` da spec 05 (a configuração inválida agora é em execução; na subida o Java falha).
  - **Paridade:** `subir_python.py` recusa `PAINEL_*` no ambiente; usei um `subir_python_passe.py` novo.
- Achados do revisor: nenhum de correção ou CA (2.052 testes da fatia rodados por ele). Duas sugestões viraram pendência:
  mascarar `token=eyJ...` no `TokenNoLog` (o DEBUG do Spring MVC loga o começo do token do trocar, sem a assinatura, como
  o login da spec 04) e tratar sem pilha o cliente que cai no meio do corpo do trocar (hoje 500 com stack no log).
- Tempo e tokens por etapa:

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho, 906 execuções (QA) | ~34 min (09h35-10h10) | ~341 mil |
| Verde, `JsonDoJiter` e paridade (implementador) | ~1h15 (10h20-11h35) | ~364 mil |
| Revisor | ~15 min | ~138 mil |
| Suíte completa (esperou ~1h40 uma suíte do Python travada no mutex) | ~13 min de execução | sessão principal |
| **Total, sem a spec e sem a espera** | **~2h20** | **~0,84 milhão** |

## Fatia 11a: cliente da Central e ferramentas `central_*` (2026-11-20)

Cliente HTTP da Central (`/api/v1/integracao`, spec `docs/specs/11a-central-cliente-ferramentas.md`) e as 16 ferramentas
`central_*` do PESSOAL (finanças, saúde, desfazer, resumo, catálogo, carteira e consultas da RN-97), só na conversa do dono,
com idempotência pelo `wa_msg_id`, desfazer-último em memória por 24 h, token da Central mascarado (`***`) no log e cópia
byte a byte do contrato (`docs/contrato/integracao-openapi.json`, SHA-256 `1eedd95a…`).

- Suíte (`python scripts/suite.py tudo`, depois do revisor, antes do merge): **8.206 execuções, 0 falhas**, 17 ignoradas,
  backend em 844 s (eram 6.663 na `main`); transcritor ok.
- Paridade Python × Java (`scripts/paridade/paridade_central.py --parte a`, portas 19000-19099): **`TOTAL DIFERENÇAS: 0`**.
  124 casos (120 com `CENTRAL_NUMERO` vazio e 4 com número definido), 114 + 3 pedidos à Central falsa em cada lado, e os
  **234 pedidos validados contra o contrato** (método, caminho, query, cabeçalhos, Idempotency-Key e corpo), sem violação.
- Tamanho: **~1.925 linhas não vazias e sem comentário de produção** (14 classes em `central/` e `nucleo/FromIsoFormat`),
  mais as alterações em `Segredos`, `TokenNoLog`, `UrlDoPython`, `ArgumentosDoPython` ("Did you mean" do 3.13) e
  `ClienteHttp` (resolvedor DNS), contra as **~1.610 do `central.py`**: **~1,2×**, bem abaixo das fatias anteriores, porque
  o grosso é texto e regra de negócio, não leitor de formato.
- Achados do QA: 1.543 execuções em 29 classes, 230 de 232 testes do Python portados ou cobertos; 9 divergências da spec
  registradas (o Python manda). As travadas intermitentes ("condição não atingida em 10 s") eram do teste: o `LogCompleto`
  ligava DEBUG do `org.apache.hc` também no console, e corpos de até 5 MB entupiam o pipe do surefire no Windows
  (jstack: thread do webhook em `FileOutputStream.writeBytes`); corrigido destacando o console enquanto o log é capturado.
- Achados do revisor: nenhum de correção no código; três lacunas na verificação (comando `--parte a`, validador do
  contrato na paridade, token cru no `TokenNoLog`), corrigidas.
- Tempo e tokens por etapa:

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho, 1.543 execuções (QA) | ~68 min | ~656 mil |
| Verde e paridade (implementador) | ~55 min | ~483 mil |
| Ajustes de teste e causa das travadas (QA) | ~19 min | ~62 mil |
| Revisor | ~9 min | ~156 mil |
| Achados do revisor (implementador) | ~16 min | ~59 mil |
| Suíte completa | ~15 min de execução | sessão principal |

## Fatia 11b: pendências, revisão do mês e envios da Central (2026-11-20)

As quatro ferramentas de pendência (`central_pendencia_criar`, `central_pendencias`, `central_pendencia_concluir`,
`central_pendencia_reabrir`), `central_revisao` e as duas rotinas de fundo do PESSOAL que mandam mensagem ao dono (lembretes
das pendências, RN-103; revisões do mês, RN-110), com envio uma vez só sob o lock da conversa (spec 08), reserva no banco
(`central_lembrete` e `central_revisao`, sem migração), laço com desligamento em 20 s e `ferramentas.json` com as 21.

- Suíte (`python scripts/suite.py tudo`, depois do revisor e das correções, antes do merge): **9.402 execuções, 0 falhas**,
  17 ignoradas, backend em 937 s (eram 8.206 na `main`); transcritor ok. Antes, na entrega do implementador, eram 12 falhas em
  5 testes da 11b, todas do teste (strip do Python, `repr(1e300)`, regra da falsa apagada, texto esperado, ordem de classes);
  corrigidas pelo QA conferindo cada uma no Python.
- Paridade (`scripts/paridade/paridade_central.py --parte b`, portas 19100-19199, às 17:55 de São Paulo): **`TOTAL DIFERENÇAS: 0`**.
  Ferramentas pelo laço: 40 casos, 40 pedidos à Central falsa em cada lado, com as 21 no `tools`. Rotinas: 13 lembretes e 7
  revisões, duas voltas dos lembretes (~140 s por lado) e uma consulta das revisões, **19 pedidos à Central, 14 `sendText`,
  11 WARNINGs** iguais nos dois lados, e as tabelas `central_lembrete`, `central_revisao` e `mensagem_enviada` iguais. 118 pedidos
  validados contra o contrato, sem violação. Parte a de novo, com as 21 conferidas: `TOTAL DIFERENÇAS: 0` (124 casos, 234 pedidos).
- Tamanho: **~1.075 linhas não vazias e sem comentário de produção** (8 classes novas em `central/`, mais ~25 em
  `FerramentasDaCentral`) contra as **~660 do Python** (**~1,6×**; a 11a foi 1,2× e a 08, ~1,5×): o `RotinaDaCentral` com a
  `Condition`, a thread do laço e o prazo do desligamento, e a separação em `DestinoDaRotina` e `EnvioDaRotina`, não existem no
  asyncio do Python.
- Portados contra novos: o oráculo `pendencias-python-11b.json` (458 casos gerados pelo Python) e os portes dos 218 testes; a
  produção não teve teste novo (o QA escreveu tudo antes).
- Achados do implementador: (1) `lembrarEm` com surrogate solto falha o item como o `sqlite3` do Python (`UnicodeEncodeError`), o Java gravaria
  `?`; (2) `CanalEvolution.enviarTexto` passou a conferir a instância de outro perfil antes do lock, como o Python; (3) 5 testes
  da 11b contradizem o Python ou dependem de ordem.
- Etapas com relógio e tokens: implementador ~1 h de relógio (produção ~20 min; paridade ~25 min, quase toda espera dos laços
  reais); tokens não medidos pelo agente.
- Achado do revisor: as duas rotinas de lembrete (Central e spec 08) estão na mesma fase do `SmartLifecycle`, mas só tinham
  `stop()` síncrono, e o Spring as parava em série (pior caso ~65 s, contra 20 s do Python com `asyncio.gather`). Corrigido com
  `stop(Runnable)` nas duas e `spring.lifecycle.timeout-per-shutdown-phase=40s`; o `DesligamentoDaFaseTest` fecha o contexto
  com as duas presas e mede 20,8 s (a soma seria ~32 s), e falha sem o `stop(Runnable)`.
- Tempo e tokens por etapa:

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho, 1.187 execuções (QA) | ~49 min | ~504 mil |
| Verde e paridade (implementador) | ~47 min | ~325 mil |
| Revisor | ~11 min | ~145 mil |
| 12 falhas de teste (QA) | ~24 min | ~78 mil |
| Desligamento em paralelo (implementador) | ~6 min | ~27 mil |
| Testes do desligamento (QA) | ~11 min | ~66 mil |
| Suíte completa | ~16 min de execução | sessão principal |

## Fatia 12a: ATENDIMENTO, estado da conversa, comandos, avisos e retenção (2026-11-20)

O webhook do ATENDIMENTO (`ProcessadorDoModulo`), a máquina de estados (`ia`, `humano`, `silenciada`), bloqueios, volta à IA por tempo,
`responder_em` por modo e horário comercial pelo `Clock`, os comandos `#ia` e `#silenciar`, o aviso à equipe e os realertas, a retenção e a
exclusão por titular, a escolha do provedor e os encaixes da 13. Nada pede decisão a provedor.

- Suíte (`python scripts/suite.py tudo`, depois do revisor e das correções, antes do merge): **9.859 execuções, 0 falhas**, 17 ignoradas,
  backend em 1.089 s (eram 9.402 na `main`); transcritor ok. Na entrega do implementador eram 44 vermelhas no alvo e 2 na regressão
  (`PerfisDoCerebroTest`, que esperava o ATENDIMENTO sem gravar nem transcrever); todas do teste, corrigidas pelo QA conferindo cada uma no
  Python (a sentinela `aquietarAtendimento` criava conversa, seed contra `ux_pedido_em_aberto`, `
` depois de `Motivo:`, 200 sem JSON é ok,
  argumento repetido na subida). Duas da produção, achadas pelo implementador na regressão, já corrigidas na entrega (`PERFIL=" ATENDIMENTO "`
  e o nome do bean padrão).
- Paridade (`paridade_atendimento.py --parte a`, portas 19200-19299): **`TOTAL DIFERENÇAS: 0`**. 60 casos pelo webhook, 7 tabelas por caso e,
  no fim, 13 `sendText`, os logs do módulo e zero pedidos à Anthropic falsa, iguais nos dois lados. A primeira rodada achou a hora local do
  Python 3 h adiante (a variável `TZ` no Windows), um erro do script e não da produção.
- Tamanho: **~1.890 linhas não vazias e sem comentário** em `atendimento/` contra ~1.060 do Python (**~1,8x**; a 11b foi 1,6x): transações
  explícitas, records, `LinhaDeEstado`/`Config` tipados e os encaixes da 13.
- Portados contra novos: 172 marcadores `// port:` do QA e o oráculo do Python; a produção não teve teste novo.
- Divergência aceita: fuso só pelos nomes do `ZoneId` (D10).
- Etapas: implementador ~2 h de relógio (produção ~50 min, paridade e regressão ~70 min, a maior parte espera de Maven e dos laços);
  tokens não medidos pelo agente.
- Revisor: nenhum defeito de correção; duas sugestões de paridade aplicadas (`ensure_ascii` no JSON do realerta e da retomada; cancelamento
  no desligamento sem o ERROR que o Python não loga).
- Tempo e tokens por etapa:

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Verde e paridade (implementador) | ~71 min | ~631 mil |
| Revisor | ~15 min | ~197 mil |
| 44 testes com defeito (QA) | ~27 min | ~115 mil |
| Ajustes do revisor (implementador) | ~8 min | ~21 mil |
| Suíte completa | ~18 min | — |

## Fatia 12b: ATENDIMENTO, pedido, IA na nuvem e agendador (2026-11-21)

O pedido ao provedor (`MontagemDoPedido`, `ContratoDaResposta`, `ProvedorDoAtendimento`), a IA na nuvem pela Anthropic (`IaNaNuvem`, segunda
instância do `ClienteAnthropic`) e o `Agendador` (passo 1, envio sob o lock e a trava de destino, automáticas, recuperação da subida,
desligamento por `SmartLifecycle`), em threads virtuais.

- Suíte do alvo (`atendimento.**.*Test`): **1.221 execuções, 0 falhas, 0 erros, 0 ignoradas** (os 1.213 de antes, agora verdes, mais os 8 dos achados do revisor: `AchadosDaSubidaDoRevisorTest` e `AchadosDoEnvioDoRevisorTest`). Antes, 49 falhas e 2 erros, todos defeito dos testes (corrigidos pelo QA, lista em `docs/pendencias.md`). A regressão do resto (`!atendimento.**`) foi **9.402 execuções, 0 falhas**, 17 ignoradas (as mesmas da `main`).
- Achados do revisor (4 de produção, corrigidos): (1) CA12.26, `ATENDIMENTO_LLM_CONCORRENCIA` e `ATENDIMENTO_LLM_MODO` nunca chegavam ao provedor: entraram no `application.properties` e como padrão aninhado do `@Value` (o `application.properties` de `src/test/resources` sombreia o de `main` no classpath de teste); (2) CA12.35, o `Agendador` (MAX-1000) recuperava depois de o Tomcat (MAX-2048) aceitar requisições: fase MAX-2100; (3) CA12.30, `conferirCancelamento()` entre o `sendText` e o INSERT da `assistant`: movida para depois da transação; (4) CA12.33, `reserva.soltar(1)` fora da transação do INSERT: agora dentro dela. Sugestões: `Monotonico` injetável no `Agendador.encerrar` e no `CanalEvolution.close()`; `tratar` mantém a mensagem do cliente se `agendarResposta` falhar, como o Python (decisão em `docs/pendencias.md`).
- Paridade (`paridade_atendimento.py --parte b`, portas 19200-19299): **`TOTAL DIFERENÇAS: 0`** à primeira com o Java: 24 pedidos, 51 mensagens,
  19 linhas de `uso`, 20 pedidos à Anthropic falsa (corpo inteiro), 8 destinos de `sendPresence`, 15 de `sendText` e 6 WARNING/ERROR, iguais.
  Antes, o Python contra ele mesmo (`--so-python`) achou duas diferenças do script e não da produção (os ids de mensagem e a ordem dos avisos
  ao grupo dependem de qual conversa terminou primeiro): os ids viram a posição na conversa e, no grupo, só o conjunto conta. A parte a
  continua em **0** com o mesmo jar.
- Tamanho: **~1.860 linhas não vazias e sem comentário** (`Agendador` 960, `IaNaNuvem` 311, `MontagemDoPedido` 169, `ContratoDaResposta` 131,
  `ProvedorDoAtendimento` 90, `EstadoDoAgendador` 78, `ReservasDaHora` 57 e o resto) contra ~1.035 do Python (`agendador.py` 625,
  `nuvem.py` 170, `pedido.py` e `endpoint.py` no recorte, `provedor.py` o resto): **~1,8x** (a 12a foi 1,8x, a 11b 1,6x e a 10, no laço do LLM,
  menor). Os custos são os de sempre: transações explícitas, records, o estado em memória num componente com monitor, o `REGRAS` e o schema
  da ferramenta como código, e o cancelamento por interrupção com pontos de verificação onde o Python tinha `await`.
- Portados contra novos: 375 marcadores `// port:` em 421 métodos de teste (46 novos: concorrência com threads reais, abort do HTTP, ferramenta
  estranha, contexto PESSOAL, sentinela de segredos) e o oráculo gerado pelo Python (`oraculo-12b.json`) para o contrato, o corpo da nuvem
  byte a byte, `telefone_para_empresa`, `com_offset`, `tipo_e_texto` e `ler_concorrencia`.
- Divergências aceitas: o cancelamento é a interrupção da thread virtual mais o `abort()` do `HttpPost` (o Apache bloqueante não para com
  `interrupt`); a recuperação e a `RecuperacaoDosComandos` rodam no `start()` e o resto numa thread virtual; `canal.digitando().close()` dá até
  100 ms ao primeiro `sendPresence` antes de abortá-lo; threads virtuais no lugar de tarefas do asyncio, com `registrarCliente` e
  `agendarResposta` numa transação só (o que o laço único do Python dava de graça).
- Etapas: produção (contrato, montagem, nuvem, provedor, agendador, ciclo de vida) ~80 min; Maven até o alvo verde nas classes que dependem só
  da produção ~35 min; análise dos vermelhos contra o Python e a cópia de prova ~50 min; script e rodadas da paridade ~45 min; regressão
  (~25 min de Maven) e documentos ~25 min. Tokens não medidos pelo agente.

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Produção e verde do alvo (implementador) | ~115 min | não medidos |
| Vermelhos contra o Python e cópia de prova | ~50 min | não medidos |
| Paridade, partes a e b | ~45 min | não medidos |
| Regressão do resto (Maven) | ~25 min | — |
- Suíte (`python scripts/suite.py tudo`, depois do revisor e das correções, antes do merge): **10.623 execuções, 0 falhas**, 17 ignoradas,
  backend em 1.326 s (eram 9.859 na `main`); transcritor ok. Na entrega do implementador eram 51 vermelhas no alvo, todas do teste (jid inteiro
  no `sendText`, rota `presence`, esperas e seeds), corrigidas pelo QA conferindo cada uma no Python.
- Tempo e tokens por etapa:

| Etapa | Relógio | Tokens dos agentes |
|---|---|---|
| Vermelho, 205 portes (QA) | ~37 min | ~485 mil |
| Vermelho, portes restantes (QA) | ~28 min | ~333 mil |
| Verde e paridade (implementador) | ~99 min | ~549 mil |
| Revisor | ~16 min | ~202 mil |
| 51 testes com defeito e testes dos achados (QA) | ~52 min | ~198 mil |
| Achados do revisor (implementador) | ~35 min | ~94 mil |
| Suíte completa | ~23 min | — |

## Fatia 11c: gastos fixos, edições e investimentos da Central (2026-11-21)

As 16 ferramentas novas do grupo `central` (specs 46, 47 e 48 do Python, que passaram de 21 para 37): `central_contas`,
`central_conta_ajustar`, `central_conta_encerrar`, `central_conta_criar`, `central_lancamento_editar`,
`central_lancamento_excluir`, `central_pendencia_editar`, `central_compra_comprar`, `central_movimentacao_lancar`,
`central_movimentacoes`, `central_movimentacao_editar`, `central_movimentacao_excluir`, `central_saldo_manual`, `central_snapshot`,
`central_simular_aporte` e `central_independencia`. Mais as mudanças no núcleo da 11a e da 11b: método na gravação (POST, PUT, PATCH e
DELETE, com o método na assinatura da retentativa), `Turno.hoje` congelado em São Paulo, corte dos Dados por item inteiro, textos
novos (cabeçalho das tarefas, ativos no catálogo, itens das pendências) e três erros novos da Central. Sem tabela, sem migração.

- Suíte (`python scripts/suite.py backend`): **15.036 execuções, 2 falhas, 17 ignoradas** (as mesmas 17 de antes), backend em 1.555 s. As 2 falhas são de teste: o caso [23] do `CentralOraculo11cTest` (contradiz o Python, o dublê do gerador devolve a lista crua) e o `TravaDoCerebroTest` (hosts e jids nos `*QaTest` da 11c). As classes `CentralContas*`, `CentralEdicoes*`, `CentralInvestimentos*` e o `TurnoHojeTest` (2.043 execuções) passam com `-Duser.timezone=UTC` e com `-Duser.timezone=America/Sao_Paulo`.
- Alvo da spec (`central.**` e `agentes.**`, antes da suíte): 7.843 execuções, 15 falhas na primeira rodada da produção, 1 depois do
  ajuste do log e do catálogo (o caso [23] do oráculo, que contradiz o Python) e a falha do `TravaDoCerebroTest`, dos testes do QA
  (hosts e jids fora do padrão sintético).
- Paridade (`scripts/paridade/paridade_central.py`, extração `C:\Temp\par11c\python`, jar `C:\Temp\par13\app.jar`):
  - **Parte c** (portas 19150-19199, 04:07 de São Paulo): **`TOTAL DIFERENÇAS: 0`**; 107 casos, **155 pedidos à Central falsa em cada
    lado**, 310 validados contra o contrato (POST, PUT, PATCH com `null` do `limpar` e DELETE sem corpo), sem violação; o `tools`
    inteiro com as 37 igual nos dois lados.
  - **Parte a** de novo, contra o Python `2615734` com o `tools` inteiro: **`TOTAL DIFERENÇAS: 0`** (114 + 3 pedidos, 234 validados).
  - **Parte b**: **não rodou nesta sessão**: o script recusa fora da janela das revisões (08:00 a 21:39 de São Paulo) e a sessão ia das 03:00 às 05:00. Comando pronto na seção de paridade do README (`--parte b --raiz-python C:\Temp\par11c\python`, jar `C:\Temp\par11c\app.jar`); ele já confere as 37 e o OpenAPI antes de subir.
- Tamanho: **~680 linhas não vazias e sem comentário de produção** (`ValidadoresDaCentral` 270, `InvestimentosDaCentral` 167,
  `EdicoesDaCentral` 155, `ContasDaCentral` 56, `ResultadoDeEscrita` 25, mais ~45 em `FerramentasDaCentral`, `GravacaoNaCentral`,
  `TurnoDaCentral`, `TextoDoErro`, `ConsultasDaCentral` e `TokenNoLog`) contra as **~460 de lógica do Python** (**~1,5×**; a 11a foi
  1,2× e a 11b, 1,6×). Os 16 schemas (~400 linhas de dado literal) saem do recurso `ferramentas.json`, gerado do Python.
- Portados: 383 funções `test_` do Python (31 + 43 + 57 + 61 + 81 + 97 + 13), mais os oráculos gerados do Python (`casos-python.json`,
  5,7 MB) contra os testes já portados que mudaram (`CentralConsultasTest`, `CentralResumoCarteiraTest`, `PendenciasCentralTest`,
  `CentralOfertaTest` e o validador do contrato). A produção não teve teste novo (o QA escreveu tudo antes).
- Achados do implementador: (1) um teste do QA espera `'list' object has no attribute 'get'` para uma lista na raiz, mas o gerador
  trocou o `_chamar` por um dublê; o `central.py` real devolve "resposta ilegível" e o Java também (o teste contradiz o Python); (2) o
  teste do log exige que o DEBUG do Apache HC não leve o `obs` do dono: `TokenNoLog` passou a mascarar o corpo do fio e o id do item;
  (3) um surrogate solto no argumento de uma ferramenta derruba o turno inteiro no Python (ao gravar o histórico) e o Java segue:
  é do núcleo da spec 10, e o caso saiu da paridade (fica no oráculo); (4) o `extract` do `git archive` sem
  `-c core.autocrlf=false -c core.eol=lf` gera CRLF e o SHA do `central.py` não bate; (5) `TravaDoCerebroTest` falha por hosts e jids
  nos testes `*QaTest` da 11c.
- Etapas com relógio e tokens: produção ~1 h 10 min de relógio (leitura do Python e dos testes ~15 min; código ~25 min; scripts, parte c
  e correções ~30 min); a paridade c leva ~11 min e a a ~19 min por execução; tokens não medidos pelo agente.
- Fechamento: suíte (`python scripts/suite.py tudo`, depois do revisor e das correções) **15.041 execuções, 0 falhas**, 17 ignoradas,
  backend em 1.415 s (eram 10.623 na `main`); transcritor ok. Paridade `--parte b` contra a extração 2615734, com o jar de 36a2698:
  **`TOTAL DIFERENÇAS: 0`** (40 pedidos das ferramentas, 19 das rotinas, 14 `sendText`, 11 WARNINGs, 118 pedidos validados). Com a a e a c, as três
  partes em 0 (CA11c.21).
- Achados do revisor (corrigidos): os `subir_python*.py` recusavam subir nas paridades antigas, que não repassavam a raiz do Python; o fio do
  Apache HC em DEBUG soltava as linhas de continuação do corpo (achado do QA no teste ponta a ponta: a continuação que começa com aspas vazava
  `obs`, `valor` e `descricao`); a conferência dos SHA nos `subir_python*.py`.
- Uma rodada da suíte foi morta pelo Claude Code por falta de memória da máquina (outra suíte de outro projeto rodando junto); repetida com o ok do dono.

## Fatia 18b: código do corte do PESSOAL (2026-11-21)

- Escopo: painel estático (`GET /`, `/admin`, `/admin/**`), conferência do schema, máscara e gravador do `log_servidor`, expurgo diário,
  IP real (`forward-headers-strategy=native`), desligamento ordenado (drenagem do webhook e prazos por fase), retry da busca de modelos e
  `POST /api/conversas` atômico; mais `paridade_painel_estatico.py` e a espera determinística do `paridade_cerebro.py`.
- Tamanho: **829 linhas de código de produção** (não vazias, sem comentário e sem chave solta; 1.275 linhas adicionadas contando
  Javadoc e chaves, em 20 arquivos de `src/main`), abaixo do teto de ~900 e perto da estimativa de ~800 da D16. Por peça (código):
  `GravadorDeLogs` 257, `ExpurgoDiario` 82, `PainelEstatico` 75, `MascaraDoRegistro` 74, `DrenagemDoWebhook` 67, `RegistroDoServidor` 46,
  `ConferenciaDoSchema` 39, `ClienteAnthropicModelos` 34, `RepositorioDeLogs` 26, `PrazosDoDesligamento` 26, `ExecutorDoWebhook` 25,
  `RepositorioDeConversas` 18, `application.properties` 13 e o resto em oito arquivos pequenos.
- Os testes do QA estavam em `1c2d843` (383 testes, 260 vermelhos, 15 classes). Depois da implementação, as 15 classes passam, menos os
  defeitos de teste listados em `docs/pendencias.md` (seção de 2026-11-21, spec 18b): HEAD e Content-Type contra o Python no
  `PainelEstaticoTest`, `DrenagemDoWebhookTest` (fecha um contexto em cache do Spring Test), `IpRealTest.java:110` (regex contra CIDR),
  `ExpurgoDiarioAgendadoTest` (appender estático apagado pelo Logback do Boot) e os 6 casos da spec 05 em `OpcoesBase` que a D10 (b) tirou.
- Suíte completa (`./mvnw.cmd -B test`, uma rodada de ~26 min): **15.424 execuções, 14 falhas e 2 erros, 18 ignoradas**, tudo catalogado: 13
  falhas e os 2 erros são os defeitos de teste acima; 1 falha do `DesligamentoDaFaseTest` era regressão minha (a propriedade
  `spring.lifecycle.timeout-per-shutdown-phase=40s` que eu tinha tirado) e foi corrigida depois da rodada (a classe passa isolada); 1
  falha do `Envio06Test` (corrida de tempo, passa isolada). A primeira rodada da suíte achou uma regressão séria: a `DrenagemDoWebhook`
  fechava a fila e desligava o executor no `stop()`, e o Spring Test para contextos em cache sem uso (depois os reinicia), o que matava o
  webhook de toda classe seguinte (`CentralEdicoesTest` com "condição não atingida em 10 s"); agora só age depois do `ContextClosedEvent`.
- Paridade do painel estático (jar da 18b, extração `C:\Temp\par11c\python`, portas 19810 e 19820): **`TOTAL DIFERENÇAS: 0`**, 375 pedidos
  por lado (5 métodos em `/`, `/admin`, `/admin/`, 10 arquivos, 12 deep links e as 50 `TRAVESSIAS` lidas do teste do Python), 156
  exceções aceitas (400 do firewall estrito do Spring Security contra o 200 ou 405 do Python; 1 é o espaço final do Windows). A paridade
  fixou o que a spec deixou para ela: HEAD = 405, Content-Type da tabela do mimetypes do Python 3.13 (`.map` e woff2 = octet-stream),
  405 com `Content-Length`, e `Cache-Control` sem o `no-store` do Spring Security nas rotas do painel.
- Smoke real com o jar (sem Docker, banco migrado pelo Python na versão 17): a conferência do schema passou, o `GET /` deu 200, o
  expurgo rodou na subida e o `log_servidor` recebeu as linhas do Java (origem `assistente` para o pacote da aplicação e o nome do
  logger para o Spring, o Tomcat e o Hikari). Screenshots do painel no navegador: **não feitos** nesta sessão (sem navegador).
- `paridade_cerebro.py` (D17): sem o gancho, **`TOTAL DIFERENÇAS: 0`** (uma rodada completa, nenhum caso esperou o limite de 20 s). Com o
  gancho (`--atrasar-caso "resposta simples individual=3"`) **4 rodadas em 4 falharam** (46 a 48 diferenças): o Python (os dois lados são ele, `--so-python`)
  recebe a resposta da Anthropic falsa do caso seguinte e não manda o `sendText` por mais de 20 s, o que desloca o resto da sequência. A
  espera por `sendText` está correta (sem o gancho nenhum caso esperou o limite); o travamento depois de uma resposta lenta é do
  Python ou da Evolution falsa (que responde dentro do lock global), e fica para investigar. **CA18.18 (3 rodadas com o gancho em 0) não
  foi atendido.**
- Etapas com relógio: produção e testes ~3 h; as rodadas de paridade do cérebro (15 min cada, 4 delas) e a suíte (26 min, 2 rodadas
  parciais e 1 completa) dominaram o tempo; tokens não medidos pelo agente.

## Fatia 13a: transporte da empresa (síncrono, gateway e callback) (2026-11-21)

Escopo: `ConfigDaEmpresa`/`LeituraDaConfigDaEmpresa` (D3, ordem do import), `MascaraDeSegredos`, `ClienteDoEndpoint`, `HttpDaEmpresa`,
`CifraDoGateway`, `TokenDoGateway`, `EnvelopeDoGateway`, `EsperasDoGateway`, `ClienteDoGateway`, `RetornoDoGatewayController` (+ filtro do `;`,
valve de erro e `SemCallbackNoPessoal`), `EmpresaDoAtendimentoReal`, `AmbienteDoProcesso`. Sem tabela, sem migração.

- Suíte (`./mvnw.cmd -B test`, uma rodada no fim): **16.289 execuções, 12 falhas e 2 erros, 18 ignoradas**, 24 min (eram 15.041 na `main`).
  Os 14 vermelhos estão todos em classes da 13a e são defeitos dos testes ou de ambiente, conferidos no Python um a um (lista curta com
  arquivo:linha em `docs/pendencias.md`, 12 itens); **nenhum vermelho novo** nas specs 01-12b. Pacote `atendimento`: 3.012 execuções.
- Paridade (extração `C:\Temp\par13\python`, commit 2615734; jar `C:\Temp\par13\app.jar`):
  - **`paridade_gateway.py --parte a`** (portas 19301/19302/19303/19310/19320): **`TOTAL DIFERENÇAS: 0`**. Dois modos por lado (síncrono com
    credencial na URL e `AUTH_VALOR`; gateway): síncrono 13 casos + porta fechada, gateway 11 casos + auth recusado + 17 chamadas diretas
    ao callback. Tabelas comparadas: `atendimento_pedido` (14 e 12 linhas), `mensagem`, `mensagem_enviada`, `atendimento_conversa`,
    `atendimento_evento`, o que a empresa falsa recebeu (13 e 15 pedidos), `sendText`, 14 e 33 linhas de log e a sentinela (0 ocorrências).
  - `paridade_atendimento.py --parte a` e `--parte b` (mesmo jar e extração): **`TOTAL DIFERENÇAS: 0`** nas duas.
- Tamanho: **~1.855 linhas não vazias de produção Java** (chaves, anotações e construtores contam) contra **~850 do Python**: **~2,2×**
  (previsto 1,5-2×): o JCA cobriu a cifra, mas o cliente HTTP precisou de fechamento imediato, prazos por etapa em threads e valves do Tomcat.
- Achados do implementador: (1) o fechamento normal do Apache HC lê o resto do corpo: sem `CloseMode.IMMEDIATE` o status diferente de 200 e a
  leitura de 256 KiB estouravam o prazo; (2) o Tomcat recusa `%00`, `%2F` e `//` antes de qualquer filtro e o firewall do Spring Security
  não chega a rodar: valve de erro próprio e `encodedSolidusHandling=passthrough`; o byte não-ASCII cru ainda dá 400 (o Python/h11 também);
  (3) o corpo de erro do Boot ecoava o caminho (com o token): 404 `{"detail": "Not Found"}` em todo o app; (4) o v1 do Python não mascara
  o eco da credencial no pedido (só o gateway mascara): CA13.21 vale só para o gateway; (5) nomes de bean sem "gateway" por causa do 12b ca12_40.
- Etapas com relógio e tokens: ~3 h 20 min de relógio (leitura do Python e dos testes ~35 min; produção e testes por classe ~1 h 40 min; paridade
  e correções ~1 h 05 min); a paridade 13a leva ~13 min, a 12a ~8 min e a 12b ~25 min; tokens não medidos pelo agente.

## Fatia 13b: integração técnica e comandos do colaborador (2026-11-22)

Escopo: `IntegracaoController`/`IntegracaoDoPainel`, `ControleDoTesteDaEmpresa`, `ErroParaOPainel`,
`ExplicacaoDoErro`, `PedidoDeTeste`, `EnvelopeDoComando`, `ComandosDoColaborador`, e em `ClienteDoGateway`/`ClienteDoEndpoint`/`TokenDoGateway`
o `testar`, o `chamarComando`, a `urlPublica` e o login próprio. Sem tabela, sem migração.

- Suíte (`python scripts/suite.py backend`): **16.757 execuções, 1 falha, 19 ignoradas** (eram 16.289 na 13a); a falha era o `ContratoDoEnvioTest.ca08_33` acima, corrigida e reexecutada (verde) junto com `IntegracaoNoPessoalTest` e `SeparacaoNo*Test`. Nenhum vermelho nas specs 01-13a.
- Pacote `atendimento` antes da suíte completa: 2.552 execuções com 3 falhas e 3 erros, todos de testes da 12a que assumiam os padrões dos
  encaixes (`NumeroDeComandosTest`, `SeparacaoNoPessoalTest` por causa do controller no pacote, `TarefasDoAgendadorTest` por dois `@Primary`);
  corrigidos (padrões apagados, controller só no ATENDIMENTO). Na suíte completa, um stub de PESSOAL com `@SoNoAtendimento` derrubou `ContratoDoEnvioTest.ca08_33` (rota `/api/**` fora do OpenAPI do PESSOAL) e foi removido: a rota nem existe no PESSOAL.
- Testes novos: 81 em 8 classes (CA13.25-CA13.43), cobrindo ~90 funções `test_` do Python (de ~162 previstas; lista do que falta em
  `docs/pendencias.md`).
- Paridade (`--parte b`): **não feita** (o script só aceita `--parte a`; pendência aberta).
- Tamanho: ~940 linhas não vazias de produção Java novas (sem comentário) mais ~150 de alteração nos arquivos da 13a/12a, contra ~580 do Python:
  **~1,9×** (previsto ~1,5× nos comandos).
- Achados do implementador: (1) `Map.of(...).containsKey(null)` lança NPE: o `decidir` do comando com erro nulo e sem `gateway_status` caía em
  "interno" em vez de FALHA; (2) o `ProcessadorDoModulo` da 12a não passava o `messageTimestamp` para a `Entrada`; (3) o índice único parcial de
  `atendimento_pedido` (um aberto por conversa) obriga o teste a semear cada erro numa conversa própria; (4) o relógio monotônico de teste não
  anda sozinho: `duracao_ms` do teste do painel vale 0 nos testes; (5) D6 da spec trocava a ordem da máscara em relação ao código.
- Etapas com relógio e tokens: ~4 h de relógio (leitura do Python e dos testes ~35 min; produção ~1 h 10 min; testes ~1 h 30 min; suíte e
  correções da 12a ~45 min); tokens não medidos pelo agente.
