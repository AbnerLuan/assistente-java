# 18b — Código do corte do PESSOAL: o Java operando sozinho no lugar do Python

## Objetivo

Deixar o backend em Java capaz de atender **sozinho** o perfil PESSOAL na VPS, no lugar do serviço `assistente` do
Python. Para isso ele precisa: servir o `GET /` e o painel em `/admin`, a tela do passe inclusive; recusar um banco em
outra versão do schema; gravar o `log_servidor`; fazer o expurgo diário do que é do PESSOAL; ver o IP real atrás do
Caddy; desligar de forma ordenada; e fechar as pendências de código marcadas "antes de subir" que tocam o PESSOAL. Esta
entrega é só código Java e scripts de paridade. A imagem, o deploy e a troca são da 18c.

Caminhos sem prefixo são do repo Java (`C:\Git\pessoal\assistente-java`). `py:` indica o repo Python
(`C:\Git\pessoal\assistente-py`), lido no commit `2615734` da `main` (a extração de `C:\Temp\par11c\python`, como manda
o `CLAUDE.md`).

**Base:** o rascunho `18-corte-producao.md` (2026-11-20), que juntava os dois perfis. As decisões dele que cabem no
PESSOAL foram mantidas, com a origem citada (`rascunho D3` etc.). As que são só do ATENDIMENTO saíram (seção "O que
saiu do rascunho").

**Pré-requisito:** specs 01 a 11c mergeadas na `main` do Java (já estão: `2ae491d`). As specs 12a e 12b, também
mergeadas, não são usadas aqui. As specs 13a a 17 não são pré-requisito. Esta entrega não pode depender de nada delas.

## Decisões

Decisões técnicas tomadas pela recomendação (regra de autonomia, 2026-11-21). As que dependem do dono ficam na 18c,
seção **DECISÕES DO DONO**. Nenhuma delas bloqueia esta entrega.

- **D1. Recorte só do PESSOAL** (decisão do dono, 2026-11-21: só o PESSOAL troca agora).
  - Entra o código que o PESSOAL precisa para rodar sem o Python.
  - O que é comum aos dois perfis (`GET /`, painel, conferência do schema, `log_servidor`, IP real, desligamento) é
    escrito uma vez e vale nos dois. O ATENDIMENTO em Java continua sem ir para a produção.
  - O que é **só do ATENDIMENTO** fica fora: o expurgo da assistente técnica (spec 17), o `manual-tecnico.md`, o Caddy
    de `/gateway/retorno` (13a) e o `CENTRAL_*` no `.env.atendimento`.
- **D2. Pendências que chegam a esta entrega** (conferidas em `docs/pendencias.md` em 2026-11-21):

  | Origem | Item | Onde fica |
  |---|---|---|
  | spec 03 | expurgo de `webhook_evento` (7 dias) e `mensagem_enviada` (30 dias) | D7, CA18.10 |
  | spec 04 | `server.forward-headers-strategy` (o bloqueio de login vê só o IP do Caddy) | D8, CA18.11 |
  | spec 05 | observações (a) a (d) do revisor | D10, CA18.14 |
  | spec 05 | os guias no `assistente.docs.dir` | **18c** (a imagem copia os guias) |
  | spec 06 | `POST /api/conversas` sem `BEGIN IMMEDIATE` contra o webhook | D11, CA18.15 |
  | spec 08 | prazo do desligamento menor que o `stop_grace_period` | D9, CA18.12, CA18.17 |
  | spec 09 | a tela `/admin/entrar#passe=` servida pelo Java | D3, CA18.3 (smoke na 18c) |
  | spec 10 | teto do `retry-after` | **fechada**: `dd6bf89`, teto de 60 s (D12) |
  | spec 10 | `paridade_cerebro.py` com espera não determinística ("antes da spec 18") | D17, CA18.18 |
  | spec 11b | chamada diária de `expurgarLembretes()`/`expurgarRevisoes()` | D7, CA18.10 |
  | spec 17 (rascunho) | o Java não grava `log_servidor` | D6, CA18.9, CA18.16 |
  | inventário | `GET /`, `/admin` e os estáticos (`py:main.py:253-295`) | D3, CA18.1 a CA18.7 |

  Ficam **fechadas sem código**, só registradas: a ordem de chegada (spec 03, fechada pela 08); o desvio CESU-8 da
  spec 04 (D13); o teto do `retry-after` (D12).
- **D3. `GET /` e painel** (`py:main.py:253-295`, rascunho D3), em `painel/PainelEstatico`:
  - `GET /` devolve `200 {"status": "ok"}`, sem token. É também a rota do healthcheck (18c);
  - `GET /admin` devolve o redirect do Starlette (`307`, `Location: /admin/`);
  - `GET /admin/{caminho}` porta o `caminho_relativo_seguro` inteiro:
    - recusa caminho vazio, iniciado por `/`, com `\`, `:` ou NUL, com drive ou raiz do Windows, ou com segmento
      vazio, `.` ou `..`. A conferência é feita na string, sem tocar no disco;
    - depois resolve o caminho real, seguindo links, e só serve o arquivo se ele ficar dentro da pasta, for arquivo e
      não for o `index.html`;
    - qualquer outra rota devolve o `index.html` com `Cache-Control: no-cache` (deep link do Angular, tela
      `/admin/entrar` do passe inclusive);
    - sem `index.html`, responde `503 {"detail": "painel não buildado: rode npm run build em frontend/"}`;
  - a pasta vem de `assistente.painel.dir` (`PAINEL_DIR`, padrão `static`). É lida do sistema de arquivos, não do
    classpath, como o `PASTA_PAINEL` do Python. A imagem da 18c põe o painel em `/app/static`;
  - `Content-Type`, `HEAD` e o `405` dos métodos de escrita seguem o Python. O valor exato (o `mimetypes` mais o
    `; charset=utf-8` do Starlette nos `text/*`) é fixado pela paridade (D14), e não por suposição;
  - `ETag` e `Last-Modified` não são comparados. É desvio consciente: só servem ao cache do navegador;
  - um caminho com `%2F`, `;`, `%00` ou fora do ASCII continua dando o `400` do firewall estrito (D11 da spec 06).
    Para o painel, `400`, `404` e o `index` são todos seguros. O que conta é nunca servir nada de fora da pasta;
  - as três rotas ficam liberadas sem token no `SegurancaConfig` e fora do catálogo de permissões, como no Python
    (`include_in_schema=False`, fora do `permissoes.validar`).
- **D4. Conferência da versão do schema** (rascunho D7), em `nucleo/ConferenciaDoSchema`:
  - roda antes de qualquer bean que escreva, inclusive o gravador de logs (D6);
  - lê `max(versao)` de `schema_migracao`;
  - a versão esperada é a constante `VERSAO_DO_SCHEMA = 17`. Um teste prova que ela é a maior versão de
    `src/test/resources/banco/schema-python.sql`, e a 18c a publica como label da imagem;
  - tabela ausente, versão menor ou versão maior recusam a subida, sem escrever no banco, com a mensagem:
    - menor ou ausente: `Schema na versão <n>, o Java espera <m>: o Java não migra, e o schema de produção está congelado na 17 (DD9 da 18c)`;
    - maior: `Banco mais novo que o código (versão <n>, o Java conhece até <m>)`, o mesmo texto do
      `py:migracoes/__init__.py:138`.
  - O Java nunca migra (garantia 2). Decisão do dono (2026-11-21): o Python sai da VPS e o schema fica congelado na 17, a versão da produção; migração nova é a DD9 da 18c.
- **D5. O bootstrap não é portado** (rascunho D8). `garantir_numero_principal`, `conferir_principal_do_perfil` e
  `garantir_conversa_padrao` (`py:db.py:252-269`) não são necessários: o banco de produção já passou por eles, e um banco novo não é suportado (a subida exige a versão 17, D4). O Java não grava `numero` nem `conversa`
  na subida.
- **D6. Gravação de `log_servidor`, com a máscara** (`py:registro_logs.py:26-445`; rascunho D9). A máscara entra aqui
  porque a spec 17, que a portaria, não é pré-requisito.
  - `nucleo/MascaraDoRegistro`: porta o `mascarar_segredos`. Fica no `nucleo` para a 17 reusar.
    - Troca por `***` o valor das `VARIAVEIS_SECRETAS` (a lista do Python, inteira) e de toda variável de ambiente cujo
      nome termina num dos `SUFIXOS_DE_SEGREDO`, com no mínimo 8 caracteres (`MINIMO_DO_SEGREDO`). Os valores são
      trocados do maior para o menor.
    - Também troca os tokens de webhook dos números, recarregados do banco a cada 60 s (`RECARGA_DOS_TOKENS_S`). Uma
      falha na recarga mantém a lista anterior e tenta de novo na próxima.
    - Aplica os quatro `_PADROES`: `Authorization`, `apikey`, `Bearer` e o caminho `/webhook/evolution/<i>/<token>`.
      O nome do campo fica, e só o valor é trocado.
  - `nucleo/GravadorDeLogs`: um appender do Logback ligado no `logback-spring.xml` fora do profile `test`, mais uma
    thread de gravação.
    - Grava INFO, WARNING (o `WARN` do Logback), ERROR e CRITICAL (um `ERROR` com o marcador `FATAL`). DEBUG e TRACE
      não entram.
    - A mensagem passa pela máscara e pelo `TokenNoLog` (spec 03) e é cortada em 8 KiB. O traceback é cortado em
      32 KiB. Os dois cortes levam `… (cortado)` e contam pontos de código (D8 da 17). Surrogate solto é trocado
      como no `_sem_surrogate`.
    - A fila tem 10.000 itens. Com a fila cheia, o item é descartado e contado. A gravação é em lotes de 200, com
      `BEGIN IMMEDIATE`, 3 tentativas por lote, 0,2 s entre elas e `busy_timeout` de 2 s. O erro vai para o stderr,
      nunca para o próprio log.
    - O teto é de 50.000 por dia, contando o que já existe no banco ao subir. Ao bater, sai um único WARNING
      `teto diário de logs atingido (50000 registros); o resto do dia só vai para o console`.
    - Com a tabela ausente, os itens esperam e o gravador tenta de novo a cada 0,5 s.
    - O que é logado antes de a conferência do schema (D4) passar fica na fila. Se a subida for recusada, a fila é
      descartada sem gravar.
    - Um log disparado dentro do appender ou da thread de gravação é ignorado.
    - No desligamento, a fila é gravada por até 5 s (`PRAZO_LOGS_NO_DESLIGAMENTO`), por último (D9).
    - `origem`: os loggers do pacote `br.com.confirmia.assistente` gravam `assistente`, como o logger do Python. Os
      demais gravam o nome do próprio logger (`org.springframework...`). Assim o filtro de origem do painel (spec 01)
      acha os logs da aplicação pelo mesmo valor.
    - O traceback tem o formato do Java. É desvio consciente: o texto do stack não é contrato.
- **D7. Expurgo diário do PESSOAL** (`py:main.py:68-112`, rascunho D10), em `nucleo/ExpurgoDiario`. Roda na subida e
  depois a cada 24 h, pelo `Monotonico`. Cada parte vai num `try` próprio, com os textos do Python:
  - `webhook_evento` com mais de 7 dias e `mensagem_enviada` com mais de 30 dias (`expurgarDedupe()`, novo no
    repositório do webhook): `Expurgo: <e> evento(s) do webhook e <n> envio(s) antigos apagados`, sempre logado. Se
    falhar: `Falha no expurgo diário`;
  - `expurgarLembretes()` e `expurgarRevisoes()` da 11b, **só no PESSOAL**, com os INFOs da 11b apenas quando > 0;
  - `log_servidor` com mais de 7 dias (`expurgar()` novo em `logs/`): `Expurgo: <n> registro(s) de log antigos
    apagados`, apenas quando > 0;
  - a parte da assistente técnica (só ATENDIMENTO) **não entra**. Vem com a spec 17;
  - a chave é `assistente.expurgo.tarefas-de-fundo` (padrão `true`, `false` no profile `test`). Nos testes, o ciclo é
    chamado direto, com o `RelogioDeTeste`.
- **D8. IP real atrás do Caddy** (rascunho D11; pendência da spec 04).
  - Usa `server.forward-headers-strategy=native`, com os proxies internos padrão do Tomcat (redes privadas, loopback e
    os equivalentes IPv6 locais).
  - O Python roda com `--forwarded-allow-ips *` e se protege por não publicar a porta 8000. O Java também não publica
    porta (18c), e restringir às redes privadas é igual ou mais estrito.
  - Não se fixa o IP do Caddy, porque a rede do compose muda a cada `up`.
  - O bloqueio de login (spec 04) passa a contar o IP do cliente, e não o do Caddy.
- **D9. Desligamento ordenado** (rascunho D12, mais um achado novo).
  - **Achado:** o `webhook/ExecutorDoWebhook` declara `destroyMethod = "shutdownNow"`. Ele interrompe na hora as
    respostas em curso: a chamada ao LLM, o `sendText` e a gravação da `mensagem_enviada`. O Python espera até 25 s
    por elas (`--timeout-graceful-shutdown 25`, `py:Dockerfile:46`). Interromper no meio de um envio deixa o envio em
    dúvida (garantia 9).
  - **Correção:** um `SmartLifecycle` `webhook/DrenagemDoWebhook`, que roda logo depois de o Tomcat parar de aceitar
    pedidos.
    - Ele para de aceitar eventos novos na `FilaDaConversa` (os que chegam são recusados como numa subida, com log).
    - Espera as tarefas em curso terminarem, até um prazo comum de 25 s contado do início do desligamento. O
      desligamento gracioso do Tomcat e a drenagem dividem esses mesmos 25 s.
    - Passado o prazo, interrompe o que sobrou e loga em WARNING quantas foram interrompidas.
  - **Ordem e prazos** (constantes em `nucleo/PrazosDoDesligamento`):
    1. Tomcat gracioso e drenagem do webhook: 25 s juntos (`server.shutdown=graceful`);
    2. lembretes (08) e Central (11b): 20 s de prazo mais 10 s de cancelamento, que já existem, na fase
       `Integer.MAX_VALUE - 1000`;
    3. gravador de logs: 5 s.

    O pior caso, 25 + 30 + 5 = 60 s, fica na constante `PIOR_CASO`. A 18c põe o `stop_grace_period` do serviço Java em
    75 s e testa que ele passa do `PIOR_CASO` com folga de ao menos 10 s.
  - **Prazo por fase:** o `spring.lifecycle.timeout-per-shutdown-phase=40s` atual passa a valer por fase, pelo
    `DefaultLifecycleProcessor.setTimeoutsForShutdownPhases` (Spring 6.1+): 25 s na fase do Tomcat gracioso e 30 s na
    dos lembretes. Assim nenhuma fase espera mais que o seu prazo.
  - O `java` é o PID 1 do container (18c), para receber o SIGTERM.
- **D10. Pendências da spec 05** (rascunho D24), as observações do revisor:
  - (a) URLs com `_`, IDN, espaço ou `{`: o desvio é aceito. A conferência é conservadora e só recusa um endereço de
    serviço que o dono digitou;
  - (b) a busca de modelos sem retry **entra**: o `/v1/models` passa a ter a política de retentativa do
    `ClienteAnthropic` da spec 10. São 2 retentativas, como o `max_retries=2` do SDK, só em 408, 409, 429 e 5xx e em
    erro de conexão, com o mesmo teto de 60 s no `retry-after`. Só depois cai na `MODELOS_RESERVA`;
  - (c) a janela mínima do 409 no duplicar: o desvio é aceito;
  - (d) o pool de 5 conexões por rota: o desvio é aceito, porque o painel testa um serviço por vez.
- **D11. `POST /api/conversas` atômico** (rascunho D25; pendência da spec 06). A leitura e o upsert passam a rodar numa
  transação `BEGIN IMMEDIATE`. Conferido em 2026-11-21: a spec 08 não fechou isso (não há `IMMEDIATE` em
  `conversas/`).
- **D12. Teto do `retry-after`:** fechado pela decisão do dono de 2026-11-20 e pelo merge `dd6bf89` (teto de 60 s). Não
  tem código nesta entrega. A D10 (b) reusa o teto.
- **D13. Desvios que continuam:** o CESU-8 da spec 04 (rascunho D26) é aceito, sem código. `/docs`, `/redoc` e
  `/openapi.json` do FastAPI não são portados (rascunho D27): o Caddy já os bloqueia de fora, e o contrato fica em
  `docs/contrato/`.
- **D14. Paridade do painel estático** (rascunho D32), em `scripts/paridade/paridade_painel_estatico.py`, nas portas
  19810 (Python) e 19820 (Java) da faixa reservada 19800-19899.
  - Os dois lados sobem com a mesma pasta `static/` sintética: `index.html`, `.js`, `.css`, `.svg`, `.woff2`, `.ico`,
    `.map`, `.json`, `.webmanifest` e um arquivo sem extensão.
  - O script compara `GET`, `HEAD`, `POST`, `PUT` e `DELETE` de `/`, `/admin`, `/admin/`, de cada arquivo, dos deep
    links e das `TRAVESSIAS` do `py:tests/painel/test_painel_api.py`.
  - Em cada resposta compara o status, os cabeçalhos `Location`, `Content-Type`, `Cache-Control` e `Content-Length` e
    os bytes do corpo.
  - A única diferença aceita é o `400` do firewall estrito contra o `404`/`200` do Python, e só nas travessias com
    `%2F`, `;`, `%00` ou fora do ASCII (D3).
  - Usa a extração do commit `2615734` por `--raiz-python`, como as outras paridades.
- **D15. Mapa de variáveis do PESSOAL** (rascunho, seção "Variáveis de ambiente", sem as linhas só do ATENDIMENTO).
  - O Java lê **o mesmo nome**, do mesmo `env_file` (`.env`).
  - O `MapaDeVariaveisTest` prova a tabela de "Arquivos e interfaces": cada nome lido pelo Python no PESSOAL ou é lido
    pelo Java ou está marcado "não lida", com o motivo.
  - A única variável nova é `TRANSCRITOR_URL`. `DOCS_DIR`, `PAINEL_DIR` e `SERVER_PORT` vêm da imagem (18c).
- **D16. Tamanho.** A estimativa é de ~800 linhas novas de produção, abaixo do teto de ~900:

  | Peça | Linhas |
  |---|---|
  | painel | ~150 |
  | schema | ~50 |
  | máscara | ~120 |
  | gravador | ~280 |
  | expurgo | ~110 |
  | desligamento e drenagem | ~60 |
  | retry dos modelos | ~30 |
  | `BEGIN IMMEDIATE` | ~20 |

  Os scripts de paridade (~200) e os testes não entram na conta. **Linha de corte, se a contagem real passar de 900:**
  `spec-18b-codigo-corte-pessoal` fica com o painel, o schema, o IP, o desligamento, o expurgo sem a parte do log e as
  pendências (CA18.1 a 18.8, 18.10 a 18.15, 18.36 e 18.37). Uma `spec-18b2-log-servidor` leva a máscara, o gravador e o
  expurgo do `log_servidor` (CA18.9, CA18.16 e a parte de log do CA18.10). A 18c depende das duas.
- **D17. Espera determinística da `paridade_cerebro.py`** (pendência da spec 10, "antes da spec 18"). O script passa a
  esperar o `sendText` do caso corrente na Evolution falsa (por id do caso), e não um tempo fixo. Assim um caso
  atrasado não desloca os seguintes.

### O que saiu do rascunho

- Rascunho D5 (guias): vai para a 18c, só com os três guias da spec 05. O `manual-tecnico.md` é da 17.
- A parte "só no ATENDIMENTO" do rascunho D10 (`AssistenteTecnica.expurgar()`): vem com a spec 17.
- Rascunho D24 a D27: mantidos como D10 a D13.
- O rascunho D1 (divisão em 18a e 18b) foi substituído: hoje a 18a é a esteira de CI, a 18b é esta, e a 18c, a 18d e a 18e são a
  imagem, o deploy e a troca.

## Escopo

- `painel/PainelEstatico`: `GET /`, `GET /admin` e `GET /admin/{caminho}` (D3), liberados no `SegurancaConfig`.
- `nucleo/ConferenciaDoSchema` (D4).
- `nucleo/MascaraDoRegistro`, `nucleo/GravadorDeLogs` e a ligação no `logback-spring.xml` (D6).
- `nucleo/ExpurgoDiario`, com `expurgarDedupe()` no repositório do webhook e `expurgar()` em `logs/` (D7).
- `webhook/DrenagemDoWebhook`, `nucleo/PrazosDoDesligamento` e os prazos por fase (D9).
- No `application.properties`:
  - `server.forward-headers-strategy=native`;
  - `server.shutdown=graceful`;
  - `assistente.painel.dir=${PAINEL_DIR:static}`;
  - `assistente.expurgo.tarefas-de-fundo=true`.
- Retry da busca de modelos (D10 b).
- `BEGIN IMMEDIATE` no `POST /api/conversas` (D11).
- `scripts/paridade/paridade_painel_estatico.py` (D14) e a espera determinística da `paridade_cerebro.py` (D17).
- `MapaDeVariaveisTest` (D15).
- Em `docs/pendencias.md`: fechar as linhas da tabela da D2 que esta entrega resolve e registrar as decisões D1 a D17.
- Em `docs/poc-medicao.md`: a seção da fatia 18b.

## Fora do escopo

- `Dockerfile`, compose, scripts de VPS, workflow de deploy, homologação e runbook (18c e 18a).
- Tudo o que é só do ATENDIMENTO (D1).
- Portar o executor de migrações, as migrações ou o bootstrap (D4, D5).
- Rota nova de saúde, Actuator ou métricas.
- Mudança no painel Angular. A tela `/admin/entrar` é a do Python, só servida pelo Java.
- Mudar o comportamento dos lembretes, da Central ou do webhook, além da drenagem no desligamento (D9).

## Arquivos e interfaces

- **`src/main/java/br/com/confirmia/assistente/painel/PainelEstatico.java`**:
  - `GET /` devolve `{"status":"ok"}`, `GET /admin` devolve `307` e `GET /admin/**` serve o painel;
  - `static boolean caminhoRelativoSeguro(String)` (testável sozinho) e `servir(String)`.
- **`nucleo/ConferenciaDoSchema.java`**:
  - `public static final int VERSAO_DO_SCHEMA = 17`;
  - `conferir(DataSource)`, num `ApplicationContextInitializer` ou num `BeanFactoryPostProcessor` de ordem máxima, antes
    de qualquer escrita.
- **`nucleo/MascaraDoRegistro.java`**:
  - `String mascarar(String)` e `void recarregarTokens(JdbcClient)`;
  - constantes `VARIAVEIS_SECRETAS`, `SUFIXOS_DE_SEGREDO`, `MINIMO_DO_SEGREDO` e `RECARGA_DOS_TOKENS`.
- **`nucleo/GravadorDeLogs.java`**:
  - `AppenderBase<ILoggingEvent>` com a fila, a thread, `contadores()`, `liberar()` (chamado depois da D4) e
    `encerrar(Duration)`;
  - constantes com os nomes do Python: `FILA_MAX`, `TETO_DIARIO`, `MAX_MENSAGEM`, `MAX_TRACEBACK`, `LOTE`,
    `TENTATIVAS_POR_LOTE`, `DIAS_RETENCAO` e `PRAZO_LOGS_NO_DESLIGAMENTO`.
- **`nucleo/ExpurgoDiario.java`**: um `SmartLifecycle` com `ciclo()` público para os testes.
- **`webhook/DrenagemDoWebhook.java`** e **`nucleo/PrazosDoDesligamento.java`**:
  - `PRAZO_HTTP_E_WEBHOOK = 25s`, `PRAZO_LEMBRETES = 30s`, `PRAZO_LOGS = 5s` e `PIOR_CASO`;
  - o `ExecutorDoWebhook` deixa o `shutdownNow` para a drenagem.
- **`src/main/resources/logback-spring.xml`**: o appender só em `<springProfile name="!test">`.
- **Tabelas** (sem DDL, garantia 2):
  - escreve em `log_servidor`;
  - apaga em `webhook_evento`, `mensagem_enviada`, `log_servidor`, `central_lembrete` e `central_revisao`;
  - lê `schema_migracao` e `numero` (os tokens da máscara).
- **Variáveis do PESSOAL** (D15; `MapaDeVariaveisTest`):

  | Variável | Python | Java | Observação |
  |---|---|---|---|
  | `PERFIL` | `perfil.py` | `assistente.perfil` | padrão `PESSOAL` |
  | `MEMORIA_DB` | `db.py` | `spring.datasource.url` | a imagem define `/dados/memoria.db` |
  | `EVOLUTION_URL`, `EVOLUTION_KEY` | `canal.py` | `assistente.evolution-*` | obrigatórias |
  | `EVOLUTION_INSTANCE` | `db.py` | `assistente.evolution-instance` | o bootstrap não é portado (D5) |
  | `BOT_LID` | `db.py` | **não lida** | só o bootstrap a usa (D5) |
  | `BOT_URL_INTERNA` | `numeros.py` | `assistente.bot-url-interna-url` | igual à do Python |
  | `WEBHOOK_SECRET`, `JWT_SECRET`, `ADMIN_PASSWORD` | `numeros.py`, `rotas.py` | `nucleo/Segredos` | o Java não sobe sem elas |
  | `PAINEL_MASTER_SECRET`, `PAINEL_OUTRO_URL` | `rotas.py` | `nucleo/Segredos` (spec 09) | |
  | `MEU_NUMERO` | `db.py` | `assistente.meu-numero` | |
  | `ANTHROPIC_API_KEY`, `ANTHROPIC_BASE_URL` | SDK | `Segredos`, `assistente.anthropic.url` | |
  | `CENTRAL_URL`, `CENTRAL_TOKEN`, `CENTRAL_NUMERO` | `central.py` | `assistente.central.*`, `Segredos` | |
  | `HC_NUMEROS_URL` | `numeros.py` | `assistente.hc-numeros-url` | é segredo |
  | `WHISPER_MODELO`, `WHISPER_DEVICE`, `WHISPER_COMPUTE` | `whatsapp.py` | **não lidas** | o transcritor as lê (18c) |
  | `TZ` | processo | JVM (`systemDefaultZone`) | mesma origem nos dois |
  | `TRANSCRITOR_URL` | — | `assistente.transcritor.url` | **nova**, definida no compose (18c) |
  | `DOCS_DIR`, `PAINEL_DIR`, `SERVER_PORT` | — | imagem | **novas** (18c) |

  As variáveis só da infraestrutura (`COMPOSE_*`, `PAINEL_ENDERECO`, `IP_PUBLICO`, `HC_MONITOR_URL`,
  `HC_BACKUP_URL`, `BACKUP_AGE_RECIPIENT`, `POSTGRES_PASSWORD`, `AUTHENTICATION_API_KEY`) não são lidas pelo bot.

## Critérios de aceite

- **CA18.1 `GET /`.** Sem token, em qualquer perfil, a resposta é `200` com o corpo `{"status":"ok"}` (texto cru
  igual ao do Python) e `Content-Type: application/json`. Não grava auditoria.
- **CA18.2 `/admin`.** `GET /admin` devolve `307` com `Location: /admin/`. Status, cabeçalhos e corpo são iguais aos
  do Python (paridade).
- **CA18.3 Deep link.** Para cada caminho de `test_admin_deep_link_devolve_index_sem_cache` (`""`, `agentes`,
  `agentes/3`, `conversas/<jid>`, o grupo com hífen, `login?x=1`, `nao/existe.js`, `index.html`, `conversas/%40`,
  `ação/🎉`) e para `entrar` e `entrar#passe=x`, a resposta é `200`, o corpo é o `index.html` e vem
  `Cache-Control: no-cache`.
- **CA18.4 Arquivo.** `/admin/main-abc.js` e `/admin/sub/a.css` servem o conteúdo exato. `Content-Type` e
  `Content-Length` são iguais aos do Python para cada extensão da D14.
- **CA18.5 Sem build.** Com a pasta sem `index.html` (com ou sem outros arquivos), ou sem a pasta, `GET /admin/`,
  `/admin/agentes` e `/admin/main.js` dão `503 {"detail": "painel não buildado: rode npm run build em frontend/"}`.
- **CA18.6 Travessia.** Para cada uma das `TRAVESSIAS`:
  - o corpo nunca contém o conteúdo de `segredo.txt`, `win.ini` ou `/etc/passwd`;
  - o status é `200`, `400`, `404` ou `405`, nunca `500`;
  - todo `200` é um arquivo de dentro da pasta.

  Além disso: um link para fora da pasta, de arquivo ou de diretório, não é seguido. `"a/" * 5000 + "x.js"` e
  `"a" * 70000` não dão `500`: dão o `index`, ou o `400` do Tomcat por linha grande demais, fixado pela paridade.
- **CA18.7 Métodos e vizinhos.** `POST`, `PUT` e `DELETE` em `/admin/main-abc.js` dão `405`, e o `HEAD` segue o
  Python (paridade). `/api/agentes` sem token continua `401`, e o webhook autenticado continua `200 {"ok": true}`.
- **CA18.8 Conferência do schema** (D4).
  - Banco na versão 17: sobe.
  - Na 16, na 18 ou sem `schema_migracao`: a subida falha com a mensagem da D4, e o arquivo do banco termina byte a
    byte igual ao de antes, sem escrita nem em `log_servidor`.
  - `VERSAO_DO_SCHEMA` é igual ao maior `INSERT INTO schema_migracao` do `schema-python.sql`.
- **CA18.9 Gravação de `log_servidor`** (D6).
  - Um INFO do pacote da aplicação vira uma linha com `nivel=INFO` e `origem=assistente`. Um log do
    `org.springframework` grava o nome do logger. DEBUG não vira linha.
  - Um ERROR com exceção vira uma linha com o `traceback` preenchido. Um ERROR com o marcador `FATAL` vira
    `CRITICAL`.
  - Mensagem de 8 KiB + 1 e traceback de 32 KiB + 1, contados em pontos de código, são cortados com `… (cortado)`.
    Surrogate solto não quebra a gravação.
  - **Teto:** com 49.999 linhas de hoje já no banco, o 2º log do dia gera um único WARNING do teto, e o 3º não é
    gravado. No dia seguinte, pelo `RelogioDeTeste`, volta a gravar.
  - **Fila e banco:**
    - fila cheia (10.000) descarta o item e conta em `contadores()`;
    - com a tabela ausente, os itens esperam e são gravados quando a tabela aparece;
    - com o banco travado nas 3 tentativas, os itens vão para o stderr como descartados, e o processo segue;
    - no `encerrar`, uma fila com 500 itens é gravada em menos de 5 s;
    - o appender nunca grava log de si mesmo.
  - O que foi logado antes da conferência do schema só é gravado depois que ela passa (CA18.8 cobre a recusa).
- **CA18.10 Expurgo diário** (D7), com o `RelogioDeTeste` em 2026-11-21 12:00:
  - apaga o `webhook_evento` de 8 dias e mantém o de 6; apaga a `mensagem_enviada` de 31 dias e mantém a de 29; loga
    o INFO com as duas contagens, mesmo quando são zero;
  - chama `expurgarLembretes()` e `expurgarRevisoes()` só no PESSOAL. No ATENDIMENTO, as duas não são chamadas;
  - apaga o `log_servidor` de 8 dias e mantém o de 6;
  - uma parte que lança (repositório falso) loga o ERROR dela com o texto do Python e não impede as outras;
  - com a chave em `false`, nada roda sozinho. Com `true`, roda uma vez na subida e de novo depois de 24 h no
    `MonotonicoDeTeste`.

  A parte da assistente técnica do rascunho **saiu** (D1).
- **CA18.11 IP real** (D8). Pedidos de `127.0.0.1` com `X-Forwarded-For: 198.51.100.7`:
  - 5 senhas erradas bloqueiam o login de `198.51.100.7`;
  - um pedido com `X-Forwarded-For: 198.51.100.8` continua logando;
  - um pedido de um `RemoteAddr` público (`93.184.216.34`) com `X-Forwarded-For` forjado é contado pelo `RemoteAddr`.
- **CA18.12 Prazo do desligamento** (D9). Um teste confere:
  - `server.shutdown=graceful`;
  - os prazos por fase registrados no `DefaultLifecycleProcessor` (25 s e 30 s);
  - as constantes dos lembretes e da Central (20 s), a do gravador (5 s) e `PIOR_CASO = 60 s`.

  A comparação com o `stop_grace_period` do compose fica na 18c (CA18.22), porque o arquivo nasce lá.
- **CA18.13 Mapa de variáveis** (D15).
  - Cada nome marcado como lido aparece no `application.properties` ou nas constantes do `nucleo/Segredos` e das
    leituras das specs 02 a 11c.
  - Os marcados "não lida" não aparecem em nenhum lugar do `src/main`.
  - Nenhuma leitura de ambiente do `src/main` fica fora da tabela.
- **CA18.14 Retry dos modelos** (D10 b). Com a Anthropic falsa respondendo:
  - `429`, `529` e `200`: o `/api/opcoes` traz os modelos da falsa, em 3 pedidos;
  - `500`, `500` e `500`: traz a `MODELOS_RESERVA`, em 3 pedidos;
  - `401`: traz a reserva, em 1 pedido;
  - `429` com `retry-after: 4294967`: a espera é de 60 s no `RelogioDeTeste`, e não maior.
- **CA18.15 `POST /api/conversas` atômico** (D11).
  - Com um webhook do mesmo `jid` gravando a conversa entre a leitura e o upsert (gancho de teste), o `POST` responde
    `200`, e não `201`.
  - Com um `DELETE` no meio, nunca dá `500`, em `@RepeatedTest(50)`.
- **CA18.16 Máscara do registro** (D6, novo).
  - Com valores sintéticos de `JWT_SECRET`, `WEBHOOK_SECRET`, `CENTRAL_TOKEN`, `ANTHROPIC_API_KEY`, `HC_NUMEROS_URL`,
    de uma variável `X_API_KEY` (pelo sufixo) e do token de webhook de um número, a linha gravada tem `***` no lugar
    de cada um.
  - Um segredo de 7 caracteres não é trocado por valor.
  - `Authorization: Bearer x`, `'apikey': 'x'` e `/webhook/evolution/i/x` mantêm o nome e trocam só o valor.
  - Um número novo cadastrado tem o token mascarado em até 60 s (`MonotonicoDeTeste`).
  - As saídas são iguais às do `mascarar_segredos` do Python para os casos de `py:tests/test_spec30_registro.py`
    sobre a máscara (oráculo gerado da extração do Python).
- **CA18.17 Drenagem do webhook** (D9, novo).
  - Com uma resposta em curso (Anthropic falsa atrasando 5 s), o fechamento do contexto espera a resposta terminar: o
    `sendText` sai e a `mensagem_enviada` é gravada antes de o contexto fechar.
  - Com a falsa atrasando 60 s, o fechamento termina em até 25 s + 1 s, e sai um WARNING com `1` tarefa interrompida.
  - Um evento que chega durante a drenagem não começa tratamento novo.
- **CA18.18 Paridade do cérebro determinística** (D17, novo). `paridade_cerebro.py` termina com
  `TOTAL DIFERENÇAS: 0` em 3 rodadas seguidas, e um caso atrasado de propósito (gancho do script) não desloca os
  seguintes.

## Testes exigidos

- **CA18.1 a CA18.7:** `PainelEstaticoTest` (MockMvc, pasta temporária sintética), com os casos do
  `py:tests/painel/test_painel_api.py` sobre o painel:
  - a lista `TRAVESSIAS` inteira e o `caminhoRelativoSeguro` testado sozinho, com as mesmas entradas;
  - o link simbólico, pulado com aviso se o SO não deixar criar, como no Python;
  - a paridade da D14.
- **CA18.8:** `ConferenciaDoSchemaTest`, com bancos sintéticos nas versões 16, 17 e 18 e sem a tabela, comparando o
  SHA-256 do arquivo antes e depois.
- **CA18.9 e CA18.16:** `GravadorDeLogsTest` e `MascaraDoRegistroTest` (unitários, banco temporário, `RelogioDeTeste`
  e `MonotonicoDeTeste`).
  - Portados de `py:tests/test_spec30_registro.py`: fila, teto, base do dia, tabela ausente, tentativas, encerramento
    e máscara.
  - O oráculo da máscara é gerado por um script contra a extração do Python, no padrão do `casos-python.json`.
- **CA18.10:** `ExpurgoDiarioTest`, chamando `ciclo()` direto, nos dois perfis. Portados os testes do
  `expurgar_dedupe` e do laço de expurgo do `py:main.py`, menos os da assistente técnica.
- **CA18.11:** `IpRealTest` (MockMvc com `RemoteAddr` e `X-Forwarded-For`).
- **CA18.12:** `PrazoDoDesligamentoTest`, que lê o `application.properties`, o `DefaultLifecycleProcessor` do contexto
  e as constantes.
- **CA18.13:** `MapaDeVariaveisTest`, com uma varredura do `src/main` por `System.getenv`, `${...}` e as constantes do
  `Segredos`.
- **CA18.14:** teste com a `AnthropicFalsa` da spec 10.
- **CA18.15:** teste com o gancho entre a leitura e o upsert, em `@RepeatedTest(50)`.
- **CA18.17:** `DrenagemDoWebhookTest`: contexto de teste com a Anthropic e a Evolution falsas, fechado com
  `context.close()`, cronometrado pelo `Monotonico` real, com margem.
- **CA18.18:** três execuções do script, mais o caso atrasado de propósito.
- **Casos de quebra:**
  - travessia Unicode e Windows (UNC, drive, `\`);
  - painel sem pasta;
  - tabela de log ausente e banco travado;
  - segredo vazio, curto ou que contém outro segredo;
  - teto atingido na virada do dia;
  - expurgo com uma parte que lança;
  - desligamento com a fila de logs cheia;
  - drenagem com a resposta presa no lock da conversa.
- Nenhum teste fala com rede (o `SemRedeTest` continua verde). Nenhum dado real em fixture.

## Verificação ponta a ponta

- **Suíte:** `python scripts/suite.py backend` verde, sem regressão nas specs 01 a 12b.
- **Paridades:**
  - `python scripts/paridade/paridade_painel_estatico.py --raiz-python C:\Temp\par11c\python`, com
    `TOTAL DIFERENÇAS: 0` fora das exceções da D14;
  - `paridade_cerebro.py` com 0 diferenças em 3 rodadas (CA18.18);
  - as paridades 02 a 11c continuam com 0.
- **Smoke local** (sem Docker), com `MEMORIA_DB` num SQLite sintético em versão 17 e `PAINEL_DIR` apontando para um
  build local do `frontend/` da extração do Python:
  - `GET /` dá `{"status":"ok"}`;
  - `/admin/` abre o painel no navegador (screenshot do login e de `/admin/entrar`);
  - `/admin/logs` mostra as linhas gravadas pelo Java, com origem `assistente`.
- **Evidência de pronto:** a saída da suíte, a matriz CA → teste, a saída das paridades, as screenshots e a seção da
  fatia 18b no `poc-medicao.md`.
- **Depois do deploy:** não se aplica. Esta entrega não muda a produção. Quem leva o Java à VPS é a 18c.
