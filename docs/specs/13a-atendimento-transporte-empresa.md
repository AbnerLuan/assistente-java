# 13a — ATENDIMENTO: o pedido vai à empresa e a decisão volta (endpoint síncrono, gateway e `/gateway/retorno`)

## Objetivo

Portar para Java os dois transportes do provedor `empresa`, que o encaixe `EmpresaDoAtendimento` da 12a/12b deixou
vazio:

- o **síncrono** (contrato v1, `POST {ATENDIMENTO_LLM_URL}/v1/responder`);
- o **gateway** (contrato v2, `docs/contrato-gateway-empresa.md`): login em `/auth`, pedido cifrado em AES-256-GCM no
  `/integracao`, recibo e a decisão pelo callback `POST /gateway/retorno`.

Ao fim da 13a, o agendador da 12b pede a decisão à empresa como o Python e recebe o mesmo `Resultado`, com os mesmos
códigos de erro, nos mesmos prazos e com a mesma idempotência. A rota pública `/gateway/retorno` responde como a do
Python: 401 sem o token, e `200 {"ok": true}` com ele, mesmo quando descarta.

Nenhum teste fala com uma empresa real, com a Anthropic, com a Evolution real ou com o WhatsApp. A empresa é sempre uma
**empresa falsa no loopback**: `EmpresaFalsa` (v1, HTTP) e `GatewayFalso` (v2, HTTPS com certificado sintético).

## Decisões

- **D1. A spec 13 foi dividida em 13a e 13b** (recomendação, regra de autonomia, 2026-11-20).
  - O recorte do roteiro e o que a 12a/12b moveram para cá somam **~1.430 linhas** de Python, contando linhas não
    vazias, sem comentário e sem docstring (o script de contagem é o mesmo da 12):
    - `gateway.py` 793, `endpoint.py` ~185 (o que a 12 não levou), `retorno.py` 63;
    - `tarefas.py` ~245 (menos os ganchos da 12a e `normalizar_autorizados`, que é do `PUT` da 14);
    - `rotas.py:910-1031` 94 (integração técnica), `roteamento.py:612-645` 25 (`_comando_do_colaborador`) e
      `pedido.de_teste` 17.
  - **Fronteira.** A 13a é **o caminho de produção do pedido do cliente**: tudo o que o agendador usa para pedir a
    decisão à empresa e recebê-la, nos dois transportes, inclusive o callback. São ~850 linhas:
    - `endpoint.py` ~154: `ler_url`, a leitura das variáveis, `configurado`, `_partes`, `host`, `_segredos`,
      `_mascarar`, `sem_segredo`, `_autenticacao`, `_CorpoGrande`, `_post`, `_chamar` e `chamar`;
    - `gateway.py` ~635: tudo menos `envelope_de_teste` (`:468-487`), os comandos (`:906-973`) e o teste do painel
      (`:976-1067`);
    - `retorno.py` inteiro (63).
  - A **13b** (~580 linhas) é o que **o painel e o colaborador** usam por cima do transporte: a integração técnica
    (`GET /api/atendimento/integracao` e `POST /api/atendimento/integracao/testar`, nos dois modos, com
    `pedido.de_teste`, `endpoint.url_publica`, `endpoint.explicar`, `gateway.envelope_de_teste`, `gateway.explicar` e
    `gateway.testar`) e os comandos do colaborador (spec 27 do Python: `tarefas.py`, `montar_envelope_comando`,
    `chamar_comando` e `_comando_do_colaborador`).
  - A 13b depende da 13a. Nenhuma rota de painel entra na 13a, e a 13a não muda nada visível no painel.
- **D2. Encaixe na 12a/12b.** O `atendimento/EmpresaDoAtendimento` (D4 da 12a, D3 da 12b) ganha a implementação real,
  `EmpresaDoAtendimentoReal`, que substitui o padrão:
  - `configurado()`: `gatewayAtivo() || !url.isEmpty()` (`provedor.py:72`, `endpoint.py:133-134`);
  - `gatewayAtivo()`: `modo == gateway` (`gateway.py:211-212`);
  - `transporte()`: `gateway` ou `sincrono` (`provedor.py:61-63`);
  - `chamar(pedido, conversaId)`: `ClienteDoGateway.chamar` no gateway, senão `ClienteDoEndpoint.chamar`
    (`provedor.py:109-111`). Nunca lança, a não ser a interrupção da thread (o cancelamento da D6 da 12b).
  - O `Resultado` da 12b já tem `transporte`, `gatewayMensagemId`, `gatewayStatus`, `aceitoEm`, `retornoEm` e
    `silenciosa`, e o `_gravar` do agendador já grava esses campos (`agendador.py:463-467`). A 13a só os preenche.
  - O `ContratoDaResposta.validar` da 12b é o único validador da decisão. O síncrono passa o corpo em bytes, e o
    gateway passa o mapa montado de `gateway.py:794-801`.
- **D3. Configuração lida na subida, na ordem do import do Python.**
  - O Python valida tudo no import (`provedor.py:22`: `endpoint`, `gateway`, `nuvem` e, por último, `provedor`). Com
    mais de uma variável errada, a primeira mensagem é a do primeiro módulo.
  - O Java junta as conferências num `ConferenciaDaSubidaDoAtendimento`, só no ATENDIMENTO, nesta ordem:
    1. `ATENDIMENTO_LLM_URL` (`endpoint.py:48-91`, 13a);
    2. `ATENDIMENTO_LLM_CONCORRENCIA` (`endpoint.py:94-105`, já da 12b, que passa a ser chamada daqui);
    3. `ATENDIMENTO_LLM_MODO` e as `ATENDIMENTO_GATEWAY_*` (`gateway.py:165-196`, 13a);
    4. as da 12a e da 12b (`ATENDIMENTO_PROVEDOR`, `ANTHROPIC_API_KEY`, retenção).
  - Erro derruba a subida com a exceção `ErroConfiguracao` e o texto do Python, sem o valor (CA13.1, CA13.2).
- **D4. Segredos crus pelo `nucleo/Segredos`** (garantia 5):
  - `ATENDIMENTO_LLM_AUTH_VALOR`, `ATENDIMENTO_GATEWAY_CLIENT_ID`, `ATENDIMENTO_GATEWAY_CLIENT_SECRET`,
    `ATENDIMENTO_GATEWAY_CHAVE` e `ATENDIMENTO_GATEWAY_RETORNO_TOKEN` vêm da variável de ambiente crua, sem resolução
    de `${...}` dentro do valor, como `JWT_SECRET`. A `ATENDIMENTO_LLM_URL` também, porque pode trazer credencial
    embutida;
  - `ATENDIMENTO_LLM_AUTH_CABECALHO`, `ATENDIMENTO_LLM_MODO`, `ATENDIMENTO_GATEWAY_URL` e `ATENDIMENTO_URL_PUBLICA`
    entram como propriedades `assistente.atendimento.*`, com `strip()` como o Python;
  - a regra "nenhuma `ATENDIMENTO_GATEWAY_*` no síncrono" (`gateway.py:174-177`) varre **todas** as variáveis do
    processo com esse prefixo, inclusive nomes desconhecidos. O Java lê de um `AmbienteDoProcesso` (o
    `System.getenv()` em produção, um mapa nos testes).
  - Nenhum desses valores vai para log, resposta, banco, mensagem de exceção ou `toString` de record.
- **D5. Cliente HTTP da empresa** pelo `ClienteHttp` (Apache HttpClient 5) da spec 02:
  - sem redirecionamento (`follow_redirects=False`), sem retry automático e sem reaproveitar conexão entre pedidos,
    como o `AsyncClient` aberto por chamada;
  - leitura em streaming com teto de 256 KiB (`LIMITE_CORPO = 256 * 1024`, `endpoint.py:122`). Passou do teto, para
    de ler. Status diferente de 200 nem tem o corpo lido (`endpoint.py:263-274`);
  - timeouts por etapa do httpx: no síncrono, conexão 10 s e 300 s por leitura (`endpoint.py:115`); no gateway, 10 s e
    30 s (`gateway.py:818`). O prazo da chamada inteira é a `nucleo/PrazoTotal`, como o `asyncio.timeout`;
  - a classificação das falhas segue o httpx 0.28.1, pela tabela de `servicos/NomesDeExcecaoHttpx` (spec 05):
    - `ConnectError`: conexão recusada, DNS, TLS e certificado inválido. Repete uma vez depois de 5 s;
    - `ConnectTimeout`: vira `conexao`, sem repetir;
    - `ReadTimeout`, `WriteTimeout` e `PoolTimeout`: viram `timeout`;
    - outro `HTTPError`, como protocolo quebrado ou conexão fechada no meio: vira `conexao`;
  - a espera de 5 s antes da nova tentativa (`ESPERA_NOVA_TENTATIVA_S`) é uma `EsperaDaNovaTentativa` injetável. Os
    testes registram a duração pedida sem dormir;
  - o cancelamento usa o `Cancelavel` da 12b: interromper a thread aborta o HTTP em curso e a espera.
- **D6. Credencial embutida na URL do síncrono** (`https://usuario:senha@host/base`). O httpx faz duas coisas que o
  Java precisa reproduzir:
  - tira o `usuario:senha` do alvo do pedido;
  - monta `Authorization: Basic base64(unquote(usuario):unquote(senha))` em UTF-8. Esse cabeçalho **substitui** o de
    `ATENDIMENTO_LLM_AUTH_CABECALHO` quando os dois se chamam `Authorization` (`httpx/_client.py:469-471`,
    `_auth.py:136`). O `_segredos` já conta com esse Basic (`endpoint.py:173-185`).
- **D7. HTTPS do gateway e certificado de teste.**
  - `ATENDIMENTO_GATEWAY_URL` e `ATENDIMENTO_URL_PUBLICA` só aceitam `https://` (`gateway.py:135-152`). A empresa
    falsa do gateway é, por isso, um servidor HTTPS no loopback com certificado autoassinado sintético para
    `127.0.0.1`.
  - O cliente do gateway usa um `SSLContext` injetável, que em produção é o padrão do sistema
    (`SSLContexts.createSystemDefault()`, que respeita `javax.net.ssl.trustStore`). Os testes usam um `@Primary`
    que confia só no certificado de teste, guardado em `src/test/resources/tls/`. É um par sintético, sem uso fora do
    teste.
  - A paridade gera o par na hora: `SSL_CERT_FILE` para o Python (`httpx/_config.py:34-35`) e `-Djavax.net.ssl.*`
    para o Java.
- **D8. Rede segura (spec 05) não se aplica às URLs da empresa**, como no Python:
  - `rede_segura.py` só é chamado pelo teste de serviço. `endpoint.py` e `gateway.py` não conferem IP interno nem
    resolvem DNS antes;
  - as URLs vêm do ambiente do servidor, que só o dono edita, e nunca do painel, que só as mostra (13b). O que fecha o
    desvio por redirecionamento é não seguir `3xx` (`http_inesperado`);
  - a URL no loopback e em IP privado é aceita nos dois transportes (CA13.20). Isso é necessário para a empresa falsa
    e é o comportamento do Python.
- **D9. Esperas do gateway em memória**, como no Python (`gateway.py:531-536`):
  - um `EsperasDoGateway` com o mapa `idPedido → Espera` sob um monitor único (o `_trava_esperas`), e um
    `CompletableFuture` por espera no lugar do `asyncio.Future`;
  - `resolver` e `aplicarRecibo` decidem sob o monitor e completam o futuro fora dele;
  - `soltar` cancela o futuro não resolvido e descarta os antecipados que sobraram como `repetido`
    (`gateway.py:560-571`);
  - um reinício perde as esperas, e a recuperação da 12b marca o pedido como interrompido e o refaz com outro
    `idPedido` (`gateway.py:19-20`).
- **D10. Token do gateway em memória** (`gateway.py:323-340`):
  - o token em cache, o bloqueio de 10 s e os 8 últimos Bearer recebidos ficam num `TokenDoGateway`, nunca no banco
    nem no log;
  - um login por vez é garantido por um `ReentrantLock` com reconferência dentro dele (`gateway.py:396-425`);
  - o tempo do token é o `Monotonico` (spec 07), e o `valido_ate` mostrado no painel (13b) vem do `Clock`
    (`gateway.py:391`).
- **D11. JSON e texto como o Python.**
  - Toda leitura de corpo da empresa (resposta v1, `/auth`, recibo, envelope e retorno decifrado) usa o
    `conversas/JsonDoPythonLido` (spec 06), com o `json.loads` do Python 3.13: aceita `NaN`, último valor de chave
    repetida e int distinto de float. `segundosParaExpiracao` `300.0` ou `true` é recusado (`gateway.py:386-388`).
  - O corpo do v1 sai como `json.dumps(pedido, ensure_ascii=False)` com separadores `", "` e `": "`
    (`endpoint.py:345`). O texto claro do envelope sai com `ensure_ascii=False` e `separators=(",", ":")`
    (`gateway.py:240`), e o corpo do `/integracao` como `json.dumps({"payload": ...})` (`gateway.py:691`). Todos
    passam pelo escritor da 06.
  - O Base64 aceita só o que `b64decode(validate=True)` aceita: alfabeto padrão, padding obrigatório, sem espaço e
    sem `-`/`_`. O decodificador do Java aceita padding ausente e precisa de conferência própria.
  - Tamanhos, cortes e a máscara contam **pontos de código**, não `char` UTF-16. Surrogate solto é o
    `_texto_gravavel` falso da 12b.
- **D12. A máscara de segredos é um algoritmo, não um `replace`.** `MascaraDeSegredos` reproduz
  `endpoint._mascarar` (`endpoint.py:188-203`):
  - segredo com menos de 4 pontos de código só é trocado inteiro;
  - nos maiores, todo trecho de 4 ou mais pontos de código que também seja trecho do segredo vira `[credencial]`;
  - os segredos são aplicados do mais longo para o mais curto.

  `sem_segredo_inteiro` (`gateway.py:286-291`), usado no texto ao cliente, só troca o segredo inteiro (CA13.18).
- **D13. A rota `/gateway/retorno` é pública e fica fora do núcleo do painel.**
  - Leva `@SemSessao` e `@NoPerfilAtendimento`. No PESSOAL ela nem existe, e o Spring responde o 404
    `{"detail": "Not Found"}` padrão.
  - Entra no `FirewallDoWebhook` (spec 03), para `%00`, `%2F`, `;` e não-ASCII no caminho darem o 404/405 do
    Starlette em vez do 400 do firewall estrito.
  - Fica fora do teto de 1 MiB das rotas de escrita (adendo da spec 02). Corpo de 2 MiB autenticado dá `200`
    `{"ok": true}` com o descarte `corpo_grande`, sem 413.
  - O corpo é lido cru do `InputStream`, sem depender do `Content-Type` e antes de qualquer `getParameter`. Senão o
    Tomcat consumiria um `application/x-www-form-urlencoded`.
  - O token passa pelo `TokenNoLog` (spec 03), que já troca `Bearer <valor>` por `Bearer [token]` em todo log.
- **D14. Limite do corpo do callback: o do código (256 KiB), não o do contrato (64 KiB).**
  - `docs/contrato-gateway-empresa.md:252` diz "Corpo acima de 64 KiB é descartado", mas `retorno.py:36` usa o
    `endpoint.LIMITE_CORPO` de 256 KiB, e os testes do Python provam 256 KiB (`test_qa_spec28_ataques.py:560-573`).
    Os 64 KiB são o `max_size 64KB` do Caddy na frente (`deploy/Caddyfile:69`).
  - O Java segue o código, e o Caddy continua na frente no corte (18). Fica nas pendências corrigir o texto do
    contrato no repo Python.
- **D15. Garantia 7 (idempotência) na empresa.**
  - Síncrono: o `Idempotency-Key` é o `pedido_id` da 12b. A única repetição é a do `ConnectError`, com o mesmo id
    (`endpoint.py:346-356`).
  - Gateway: o mesmo `idPedido` na repetição por `ConnectError` e na repetição depois do `401` com o token renovado
    (`gateway.py:688-717`). O retorno vale **uma vez** por `idPedido`: o repetido, o atrasado e o desconhecido são
    descartados com `200` (`gateway.py:615-643`).
  - A resposta ao cliente sai uma vez só, pelo agendador da 12b (CA12.37).
- **D16. Garantia 8.** Todo bean novo leva `@NoPerfilAtendimento`. No PESSOAL:
  - nenhuma das variáveis da empresa é lida, nem com valor inválido;
  - `/gateway/retorno` dá 404;
  - não existe `EmpresaDoAtendimentoReal`, `ClienteDoGateway` nem `TokenDoGateway`.
- **D17. Testes portados com troca de preparo.**
  - O `httpx.MockTransport` do Python vira a `EmpresaFalsa` e o `GatewayFalso` no loopback, com handler por roteiro,
    pedidos guardados, atraso, silêncio, corpo em pedaços, status arbitrário, conexão recusada (porta fechada) e
    conexão fechada no meio.
  - O `monkeypatch` de prazos vira `PrazosDaEmpresa`, um record injetável só no profile `test`. Os prazos de
    produção são constantes: 300 s total, 30 s do teste do painel, 15 s do `/auth`, 30 s do `/integracao` e 5 s de
    nova tentativa.
  - Teste cuja asserção é a rota da integração fica com a 13b. Teste de migração, `Dockerfile`, `Caddyfile` e
    `.env.example` do Python não se porta.

## Escopo

- `atendimento/ConfigDaEmpresa` (record sem segredo no `toString`) e `LeituraDaConfigDaEmpresa`:
  - `ler_url` (`endpoint.py:48-91`), `AUTH_CABECALHO` (padrão `Authorization`) e `AUTH_VALOR` (`:108-110`);
  - `ler_config` do gateway (`gateway.py:135-196`): `_ler_endereco`, `_ler_chave` e o `TOKEN_RETORNO`;
  - a `ConferenciaDaSubidaDoAtendimento` (D3).
- `atendimento/MascaraDeSegredos` (D12).
- `atendimento/ClienteDoEndpoint` (síncrono): `configurado`, `host`, `segredos`, `semSegredo`, `autenticacao`, `post`
  e `chamar`, com o log por pedido.
- `atendimento/CifraDoGateway`: `cifrar` e `decifrar` (`gateway.py:237-265`), com `SecureRandom` para o IV
  (`AES/GCM/NoPadding` do JCA, tag de 128 bits, sem AAD). Uma sobrecarga com IV fixo, só para o vetor do contrato.
- `atendimento/TokenDoGateway`: `login`, `obterToken`, `invalidar`, `tokenValidoAte` e os tokens recentes.
- `atendimento/EnvelopeDoGateway.montar` (`gateway.py:431-465`), com o `telefoneParaEmpresa` da 12b.
- `atendimento/EsperasDoGateway`: `Espera`, `registrar`, `soltar`, `resolver`, `aplicarRecibo`, `descartar`,
  `descartes` (os 20 mais novos), `idLegivel` e `destinoDivergente`.
- `atendimento/ClienteDoGateway`: `postar`, `falhaHttp`, `lerRecibo` e `motivoDoRecibo`, `aplicarRetorno`, `chamar`,
  `semSegredo`, `semSegredoInteiro` e `limpo`, com os logs.
- `atendimento/RetornoDoGatewayController`: `POST /gateway/retorno` e `POST /gateway/retorno/` (`retorno.py`).
- `atendimento/EmpresaDoAtendimentoReal` (D2).
- `nucleo/Segredos` com os novos segredos (D4), `nucleo/FirewallDoWebhook` com `/gateway/retorno` (D13) e o teto de
  1 MiB sem a rota.
- Testes portados, a parte `a` da paridade e a seção da fatia 13a no `docs/poc-medicao.md`.

## Fora do escopo

- **13b:**
  - `GET /api/atendimento/integracao` e `POST /api/atendimento/integracao/testar`;
  - `pedido.de_teste`, `endpoint.url_publica`, `endpoint.explicar`, `gateway.envelope_de_teste`, `gateway.explicar`
    e `gateway.testar`;
  - os comandos do colaborador (`tarefas.py`, `montar_envelope_comando`, `chamar_comando`, `_comando_do_colaborador`
    e a `RecuperacaoDosComandos` real).
- **14:** `GET /api/atendimento/comandos`, o `gateway_ativo` e o `provedor_configurado` da config do número
  (`rotas.py:405-416`, `:505-508`), e `normalizar_autorizados`.
- **17:** o uso de `sem_segredo` pela assistente técnica (`assistente_tecnica.py:130`, `:157`).
- **18:** Caddy (`max_size 64KB` e o caminho exato), `Dockerfile` e a cópia do contrato para o `assistente.docs.dir`
  (pendência da spec 05).
- `/api/docs/integracao`: já é servido pela spec 05, sem mudança.
- Mudança de schema e mudança do contrato com a empresa.

## Arquivos e interfaces

- **`atendimento/`** (todos com `@NoPerfilAtendimento`):
  - `ConfigDaEmpresa`, `LeituraDaConfigDaEmpresa` e `ConferenciaDaSubidaDoAtendimento`;
  - `MascaraDeSegredos`, `ClienteDoEndpoint`, `EsperaDaNovaTentativa` e `PrazosDaEmpresa`;
  - `CifraDoGateway`, `TokenDoGateway`, `EnvelopeDoGateway`, `EsperasDoGateway` e `ClienteDoGateway`;
  - `RetornoDoGatewayController` e `EmpresaDoAtendimentoReal`.
- **`nucleo/`:** `Segredos` (5 leitores novos), `AmbienteDoProcesso`, `FirewallDoWebhook` e o filtro do teto de
  1 MiB.
- **Configuração:**
  - sem linha para `ATENDIMENTO_LLM_URL` nem para os 5 segredos: vêm crus pelo `Segredos` (D4);
  - `assistente.atendimento.llm-auth-cabecalho` (`${ATENDIMENTO_LLM_AUTH_CABECALHO:}`);
  - `assistente.atendimento.modo-llm` (já da 12b, validado aqui);
  - `assistente.atendimento.gateway-url` (`${ATENDIMENTO_GATEWAY_URL:}`) e `assistente.atendimento.url-publica`
    (`${ATENDIMENTO_URL_PUBLICA:}`).
- **`application-test.yml` e `SemRedeTest`:** `ATENDIMENTO_LLM_URL` e `ATENDIMENTO_GATEWAY_URL` vazias ou no loopback.
  Qualquer outro host derruba o teste.
- **Rotas:** `POST /gateway/retorno` e `POST /gateway/retorno/` (404 fixo), conforme o OpenAPI
  (`openapi-python-atendimento.json`, `/gateway/retorno`, `retorno_gateway_retorno_post`, sem parâmetro e sem
  `authorization` declarado). Não entram no catálogo de permissões, como rota pública (o `validar` do catálogo
  continua aceitando a subida).
- **Tabelas** (sem DDL): `atendimento_pedido` (só pelos campos do `Resultado`, que a 12b grava) e `conversa` (o `jid`
  da espera, `gateway.py:856-860`).
- **Testes:**
  - `EmpresaFalsa` (HTTP) e `GatewayFalso` (HTTPS) em `src/test/java/.../atendimento/`, com o par TLS sintético;
  - `EsperaDaNovaTentativaDeTeste` e `PrazosDaEmpresa` curtos;
  - a `BaseDoAtendimento` da 12a, com a `EvolutionFalsa`.

## Critérios de aceite

Textos citados de `C:\Git\pessoalssistente-py\modulos\atendimento\`. A numeração é CA13.x e continua na 13b.

- **CA13.1 URL do síncrono** (`endpoint.py:48-91`).
  - Vazia ou só espaço: não configurado, `host()` `-`.
  - Sem `http(s)://` ou sem host: derruba com `ATENDIMENTO_LLM_URL precisa começar com https:// ou http:// e ter o
    endereço do endpoint da empresa (ou ficar vazia, com o endpoint desligado)` (`:60-63`).
  - Porta inválida, mais de um `@` no netloc ou `@` no caminho: derruba com o texto de `:75-80`.
  - `?` ou `#` em qualquer lugar, mesmo vazios: derruba com o texto de `:86-90`.
  - Barra final é tirada: `.../base/` chama `.../base/v1/responder`, sem barra dobrada.
  - A credencial codificada (`%40`, `%2F`, `%3F`, `%23`) é aceita.
  - Nenhuma mensagem leva o valor: com a sentinela na senha, no caminho ou na query, ela não aparece na exceção, no
    stderr nem no log da subida derrubada.
- **CA13.2 Modo e variáveis do gateway** (`gateway.py:165-196`). Cada caso de `INVALIDAS`
  (`tests/atendimento/test_spec28_gateway.py:306-333`) derruba a subida com o texto do Python, que traz `ATENDIMENTO_`
  e nunca a sentinela nem a chave:
  - modo fora de `sincrono`/`gateway`: `:173`;
  - `ATENDIMENTO_GATEWAY_*` com valor no síncrono, inclusive com o modo vazio, em ordem alfabética: `:177`;
  - gateway com `ATENDIMENTO_PROVEDOR=nuvem`: `:180`; com `ATENDIMENTO_LLM_URL` ou `ATENDIMENTO_LLM_AUTH_VALOR`:
    `:183`; faltando ou vazia alguma das 6 obrigatórias: `:186`;
  - URL `http://`, sem host, com credencial, `?`, `#`, porta inválida, espaço ou controle, e URL pública com caminho:
    `:150-151`;
  - chave que não é o Base64 padrão de 32 bytes, inclusive o urlsafe: `:161`;
  - token com menos de 32 caracteres ou fora de `[A-Za-z0-9_-]`: `:193`; token igual ao `WEBHOOK_SECRET` ou ao client
    secret: `:195`.
  - Válidos: barras finais tiradas, `" sincrono "` igual ao vazio, e `ATENDIMENTO_LLM_URL` continua valendo no
    síncrono.
  - Com dois erros, sai o primeiro na ordem da D3.
  - No PESSOAL, os mesmos valores inválidos não impedem a subida.
- **CA13.3 Pedido síncrono** (`endpoint.py:342-374`). Com a `EmpresaFalsa`:
  - `POST {base}/v1/responder` com o corpo do `json.dumps` da 12b, `Content-Type: application/json`,
    `Idempotency-Key: <pedido_id>` e o cabeçalho de autenticação só quando `AUTH_VALOR` existe;
  - com a credencial na URL, o alvo do pedido não traz `usuario:senha`, e o `Authorization` é o Basic da D6;
  - `200` válido vira a decisão do `ContratoDaResposta`, com `http_status` 200 e `duracao_ms` preenchida.
- **CA13.4 Empresa fora do ar (síncrono)** (`:353-364`).
  - Porta fechada: espera 5 s, tenta **uma** vez de novo com o mesmo `pedido_id` e dá `conexao`. A falsa vê o mesmo
    `Idempotency-Key` nas duas.
  - Recusa e depois aceita: sucesso na segunda.
  - Certificado inválido conta como recusa.
  - Conexão que não abre no prazo de conexão: `conexao`, sem nova tentativa.
  - Conexão fechada no meio da resposta: `conexao`.
- **CA13.5 Timeout (síncrono)** (`:342-362`, `:115-118`).
  - O prazo padrão é 300 s para a chamada inteira, nova tentativa e espera de 5 s incluídas.
  - Uma resposta que manda um byte a cada pouco não renova o prazo: dá `timeout` no prazo total.
  - A falsa que nunca responde dá `timeout`. O prazo que estoura durante a espera da nova tentativa também.
  - O cancelamento da tarefa propaga como interrupção, não vira `timeout`, e aborta a conexão (a falsa vê fechada).
- **CA13.6 Resposta malformada (síncrono)** (`:263-274`, `:365-374`).
  - Corpo não JSON, JSON que não é objeto, `pedido_id` diferente e fora do contrato dão o `erro` e o `detalhe` do
    `validar`, com `http_status` 200.
  - 256 KiB exatos passam. Um byte a mais dá `resposta_grande` com `http_status` 200, e a leitura para logo depois do
    teto (a falsa em pedaços de 1 KiB entrega no máximo 262).
  - 4xx dá `http_4xx`, 5xx dá `http_5xx`, e 3xx, 1xx ou 201 dão `http_inesperado`. O corpo do status diferente de
    200 nem é lido.
  - O redirecionamento não é seguido: a falsa recebe um pedido só.
- **CA13.7 Nunca lança** (`endpoint.py:377-395`).
  - Exceção inesperada vira `erro="interno"` com o ERROR `Endpoint da empresa: falha inesperada no pedido <id>
    (<Tipo>)` (`:387`), sem a mensagem da exceção, mesmo quando ela carrega a URL ou o cabeçalho.
  - Cada pedido grava o INFO `Endpoint da empresa (<host>): pedido <id>, conversa <c>, modo <m>, HTTP <s>, <n> ms,
    <acao ou erro>` (`:390-394`), sem corpo e sem a URL além do host.
- **CA13.8 Cifra** (`gateway.py:237-265`).
  - Ida e volta, com o IV novo a cada cifra: mil cifras do mesmo texto dão mil IVs distintos.
  - O vetor sintético do contrato (`docs/contrato-gateway-empresa.md:69-82`) decifra para o texto esperado.
  - O claro sai com `separators=(",", ":")` e `ensure_ascii=False`.
  - As recusas levantam `ErroCifra` com as mensagens de `:246`, `:250`, `:252`, `:256`, `:260`, `:262` e `:264`:
    não texto, Base64 inválido (inclusive sem padding e urlsafe), menos de 28 bytes, tag inválida, não UTF-8, não JSON
    e não objeto. Nenhuma mensagem leva o payload ou a chave.
- **CA13.9 Envelope** (`gateway.py:431-465`).
  - A partir do pedido montado pela 12b, sem nova leitura do banco, o envelope tem `versao` 2,
    `RECEBER_MENSAGEM_WHATSAPP`, `idPedido`, `modo`, `enviadoEm`, `conversaId`, `numeroColaborador`,
    `nomeColaborador`, `numeroRemetente`, `nome`, `mensagem`, `dentroDoHorario`, `fuso`, `historico` e
    `novasAPartirDe`, nessa ordem.
  - Os telefones passam pelo `telefone_para_empresa`: o jid de 12 dígitos dá 13 no envelope, e o banco, o jid e o
    envio ao cliente não mudam.
  - `mensagem` junta com `\n` os textos do cliente a partir de `novasAPartirDe`.
  - Não há `jid`. Sem telefone do atendente, não há `numeroColaborador`, e sem nome, não há `nome`.
  - Sem `numeroColaborador`, o pedido dá `sem_numero_colaborador` sem nenhum pedido ao gateway
    (`gateway.py:873-874`).
- **CA13.10 Token do gateway** (`gateway.py:355-425`).
  - 50 pedidos simultâneos fazem **um** login. O token é renovado a 60 s do fim, ou a 20% da validade se ela for
    menor que 5 min.
  - `/auth` com `x-client-id` e `x-client-secret`, corpo vazio e prazo de 15 s.
  - `/auth` com 4xx dá `auth_4xx`, com 5xx `auth_5xx`, sem resposta no prazo `auth_timeout`, sem conexão
    `auth_conexao`, e outro status ou corpo fora do contrato `auth_fora_do_contrato`: token fora de `[\x21-\x7e]{1,4096}`
    ou `segundosParaExpiracao` que não é int de 1 a 86400.
  - Login com erro bloqueia novos logins por 10 s, com o WARNING `Gateway da empresa (<host>): login recusado ou sem
    resposta (<codigo>): novos logins só daqui a 10 s` (`:418-419`). Nesse intervalo, o pedido falha na hora com o
    mesmo código ou usa o token antigo que ainda vale. Nunca usa o vencido.
- **CA13.11 Envio e 401** (`gateway.py:688-717`).
  - `/integracao` com `{"payload": ...}`, `Content-Type: application/json` e `Authorization: Bearer <token>`.
  - `401` invalida o token (só se ainda for o atual), faz um login, repete **uma** vez com o mesmo `idPedido` e o
    payload cifrado de novo pelo mesmo corpo. O segundo `401` dá `http_4xx` 401.
  - 20 pedidos simultâneos com `401` fazem um login só.
  - O `ConnectError` repete uma vez depois de 5 s com o mesmo `idPedido`. O segundo dá `conexao`.
- **CA13.12 Recibo** (`gateway.py:747-777`, `:827-842`).
  - Status diferente de 200 dá `http_4xx`, `http_5xx` ou `http_inesperado`. O 3xx não é seguido.
  - Corpo acima de 256 KiB dá `resposta_grande`.
  - Corpo que não é JSON, ou sem `payload` em texto, dá `recibo_invalido`, e payload que não decifra dá
    `cifra_invalida`.
  - Status fora dos 10 de recibo, `mensagemId` ausente, vazio, com mais de 200 caracteres ou com surrogate, e
    `idPedido` diferente dão `recibo_invalido`. Cada um grava o WARNING `Gateway da empresa: recibo fora do contrato
    no pedido <id>: <motivo> (campos: <nomes>)` (`:742-743`), só com os nomes dos campos (até 10, com forma de nome),
    nunca os valores. O status só aparece quando tem forma de código.
  - `NAO_ASSOCIADO` e `FALHA_CADASTRO` dão `transferir` com `silenciosa` e motivo `nao_associado`/`falha_cadastro`.
  - `FALHA_IA` e `FALHA_ENVIO` dão `falha_ia` com o motivo pelo `_motivo` da 12b.
  - `ENVIADA_IA`, `RECEBIDA`, `ENVIADA`, `AGUARDANDO_AUTENTICACAO` e `AUTENTICADO` esperam o retorno.
  - O `gateway_mensagem_id` gravado passa pelo `sem_segredo`.
- **CA13.13 Retorno da decisão** (`gateway.py:780-807`).
  - `CONCLUIDO` ou `ENVIADA` com `responder`, `nao_responder` ou `transferir` viram a decisão pelo `validar` da 12b.
  - `FALHA_IA` e `FALHA_ENVIO` viram `falha_ia` com o motivo.
  - Outro status vira `fora_do_contrato` com o detalhe `o campo status do retorno precisa ser CONCLUIDO, ENVIADA,
    FALHA_IA ou FALHA_ENVIO` e ` (veio <STATUS>)` só quando o status tem forma de código (`:791-792`).
  - Mensagens inválidas (vazia, 4 itens, mais de 10.000 caracteres, não texto) dão `fora_do_contrato`.
  - Unicode chega ao cliente como veio.
- **CA13.14 Prazos do gateway** (`gateway.py:810-853`, contrato seção 6).
  - Sem retorno em 300 s desde o início, o pedido dá `sem_retorno`, o futuro é cancelado e nada fica registrado.
  - O prazo que estoura no login dá `auth_timeout`, e no envio, `timeout`.
  - O `/integracao` que não responde em 30 s dá `timeout`.
  - O recibo lento que passa do prazo total não espera o retorno.
  - Durante a espera, nenhuma conexão fica aberta e nenhum lock da conversa é segurado.
- **CA13.15 Callback sem autenticação** (`retorno.py:70-94`).
  - Sem `Authorization`, com outro esquema, token vazio, token errado, token de outra instalação, token com caixa
    trocada, não-ASCII ou dois cabeçalhos `Authorization`: `401` `{"ok": false}`.
  - O corpo nem é lido (a falsa que conta os bytes lidos vê zero), e nada entra nos descartes.
  - A sessão do painel (`Bearer <jwt>`) não substitui o token. O token na query não vale.
  - O esquema `bearer`, `BEARER` ou `Bearer` vale. O token é comparado em tempo constante (`MessageDigest.isEqual`
    sobre os bytes, `gateway.py:227-231`).
  - A resposta nunca traz o token.
- **CA13.16 Callback autenticado: sempre 200** (`retorno.py:41-67`, `:95-100`). Com o token certo, cada descarte
  responde `200 {"ok": true}`, entra na fila (até 20, o mais novo primeiro) e grava o WARNING `Gateway da empresa:
  retorno descartado (<codigo>), pedido <id ou ->` (`gateway.py:548`):
  - corpo acima de 256 KiB: `corpo_grande`;
  - não JSON, não objeto ou `payload` que não é texto: `json_invalido`;
  - payload que não decifra: `cifra_invalida`;
  - sem `idPedido` em texto: `sem_id_pedido`;
  - pedido desconhecido, repetido, `mensagemId` diferente ou destino divergente: o código do `resolver`.
  - O `idPedido` só vai ao log e à fila quando casa `[0-9A-Za-z-]{1,64}`. Senão vai `-` ou `null`.
  - O aceito grava o INFO `Gateway da empresa: retorno do pedido <id> aceito` (`retorno.py:66`).
  - Exceção no tratamento vira o ERROR `Gateway da empresa: falha ao tratar um retorno (<Tipo>)` (`retorno.py:99`) e
    `200`.
  - Qualquer `Content-Type` é lido.
  - A resposta sai sem nenhum I/O de rede ou WhatsApp: com a Evolution falsa travada, o `200` chega em menos de 1 s.
- **CA13.17 Retorno repetido e fora de ordem** (`gateway.py:615-677`).
  - O mesmo retorno 5 vezes, em série ou em 5 threads ao mesmo tempo, resolve **uma** vez. Os outros dão `repetido`,
    e o cliente recebe uma resposta.
  - O retorno que chega antes do recibo vale quando o recibo confirma o `mensagemId`.
  - Antes do recibo:
    - o que bate o `mensagemId` vence o sem `mensagemId`;
    - os de outro `mensagemId` são descartados como `mensagem_id_diferente` quando o recibo chega;
    - o sexto guardado dá `repetido`;
    - `mensagemId` que não é texto dá `mensagem_id_diferente`, antes e depois do recibo;
    - o destino divergente é recusado na hora.
  - Depois do recibo, o `mensagemId` diferente é descartado.
  - Com recibo que não espera retorno, os antecipados são descartados e nada fica pendurado.
  - O retorno atrasado (depois do prazo) e o do pedido anterior a um reinício dão `pedido_desconhecido`. O pedido
    refeito tem outro `idPedido`.
  - 500 esperas resolvidas em ordem aleatória entregam cada decisão à sua tarefa.
- **CA13.18 Isolamento (garantia 3)** (`gateway.py:493-593`).
  - Com `conversaId`, `numeroRemetente`, `numeroColaborador`, `numeroComandos` ou `jid` presentes e diferentes do
    pedido (inclusive `true`, número que não bate e o `numeroComandos` que o pedido de cliente não tem), o retorno é
    `destino_divergente`, e nada é enviado.
  - Um int é comparado como texto.
  - O retorno de A com dados de B não resolve A nem B.
  - Pedidos cruzados, fora de ordem e repetidos em duas conversas, e o mesmo jid em dois números, entregam cada
    decisão à sua conversa, pela instância do seu número.
  - O destino do envio é sempre o que o agendador leu do banco, nunca um campo do retorno.
- **CA13.19 Rota do callback** (`retorno.py:81-94`, D13).
  - ATENDIMENTO no síncrono: `POST /gateway/retorno` dá 404 `{"detail": "Not Found"}`, com ou sem token.
  - PESSOAL: 404 em qualquer método.
  - `GET /gateway/retorno` no ATENDIMENTO dá 405 `{"detail": "Method Not Allowed"}`.
  - `/gateway/retorno/` dá 404, sem redirect e sem entrega, mesmo seguindo redirect com o token.
  - `/gateway/retorno/<token>`, `/<token>/extra`, `/x/<token>`, `%20`, `%00`, `%2F` e `..%2F` dão 404 ou 405, nunca
    400 nem 200. A resposta não traz o token, e nada entra nos descartes.
- **CA13.20 Rede (D8).**
  - `ATENDIMENTO_LLM_URL=http://127.0.0.1:<porta>/base`, IP privado e host de nome qualquer são aceitos sem resolução
    de DNS na subida. O mesmo vale para `https://127.0.0.1:<porta>` no gateway.
  - O `3xx` de qualquer chamada não é seguido: a falsa do destino do `Location` não recebe nada.
  - O profile `test` recusa `ATENDIMENTO_LLM_URL` e `ATENDIMENTO_GATEWAY_URL` fora do loopback (`SemRedeTest`).
- **CA13.21 Segredos (garantia 5)** (`endpoint.py:168-213`, `gateway.py:268-302`).
  - Com a sentinela em `ATENDIMENTO_LLM_AUTH_VALOR`, na senha da URL (literal, decodificada e no Basic), no client id,
    no client secret, na chave, no token de retorno e no Bearer recebido (o atual e os 8 recentes), nenhum desses
    valores aparece:
    - em log, inclusive no access log e no ERROR das exceções;
    - em `atendimento_pedido`, `mensagem`, `mensagem_enviada` ou qualquer tabela;
    - na resposta do callback;
    - na mensagem de erro da subida;
    - no que a Evolution falsa recebe.
  - É assim mesmo quando a empresa ecoa o segredo no `motivo`, no `mensagemId` ou nas mensagens.
  - No texto ao cliente só o segredo **inteiro** vira `[credencial]`: "Vou te atender" segue igual mesmo com um
    trecho comum com o segredo. O motivo e o `mensagemId` são mascarados também por pedaço.
  - `sem_segredo` mascara o segredo inteiro e o pedaço de 4 ou mais pontos de código, e o segredo de 3 só inteiro.
  - O log do pedido do gateway segue `gateway.py:897-902`, e o detalhe é sempre um texto fixo nosso.
- **CA13.22 Fluxo ponta a ponta pelo agendador (12b).** Com o `GatewayFalso`:
  - o `ia_primeiro` com `responder` envia as mensagens e grava `transporte='gateway'`, `gateway_status`,
    `gateway_mensagem_id`, `aceito_em` e `retorno_em`;
  - o modo mudado, o atendente que escreveu ou a conversa apagada durante a espera descartam pelas conferências da
    12b;
  - `transferir` usa a `mensagemCliente` ou a configurada, e `nao_responder` não envia nada e deixa a conversa com a IA;
  - o recibo silencioso no real avisa a equipe sem mensagem ao cliente, e no sombra só registra;
  - duas `falha_ia` seguidas transferem com `erro_ia`, e no sombra não transferem;
  - mensagem nova do cliente durante a espera não abre outro pedido, e o retorno velho morre.

  Com a `EmpresaFalsa`, o síncrono segue o mesmo fluxo da 12b (`test_ca28_1_sincrono_continua_no_endpoint_v1`).
- **CA13.23 Separação dos perfis (garantia 8, D16).**
  - No PESSOAL, `ATENDIMENTO_LLM_MODO=xyz` e `ATENDIMENTO_LLM_URL=ftp://x` não impedem a subida.
  - No PESSOAL, `/gateway/retorno` dá 404, e os beans da D16 não existem.
- **CA13.24 Paridade da parte `a`** com `TOTAL DIFERENÇAS: 0` (Verificação).

## Testes exigidos

- **Unitários:**
  - `LeituraDaConfigDaEmpresa`: uma linha por caso de CA13.1 e de `INVALIDAS`, com a sentinela;
  - `MascaraDeSegredos`: segredo de 3 e de 4+, pedaço no começo e no fim, sobreposição, unicode e surrogate. A tabela
    de casos é gerada pelo `_mascarar` do Python num script (`scripts/paridade/gerar_casos_mascara.py`) e conferida
    byte a byte;
  - `CifraDoGateway`: vetor do contrato, recusas e o Base64 estrito, com a tabela de casos do `b64decode` do Python;
  - `EnvelopeDoGateway` e `EsperasDoGateway` (`resolver`/`aplicarRecibo`/`soltar`, com threads reais).
- **Integração** (`BaseDoAtendimento` da 12a):
  - `EmpresaFalsa` e `GatewayFalso` com roteiro, atraso, silêncio, corpo em pedaços, porta fechada e conexão
    derrubada;
  - `EsperaDaNovaTentativaDeTeste`, `PrazosDaEmpresa` curtos, `MonotonicoDeTeste` e `RelogioDeTeste`;
  - `MockMvc` e um cliente HTTP real contra a porta aleatória para o callback: cabeçalhos repetidos, bytes não-ASCII e
    `%00`, que o `MockMvc` não reproduz;
  - CA13.16 com a Evolution falsa travada.
- **Portados de `C:\Git\pessoalssistente-py\tests\atendimento\`**, por função `test_`, sem expandir o `parametrize`, com
  `// port:`:
  - `test_spec28_gateway.py`: **73** de 92 (13 de situação e testar na 13b; 6 não se portam: `.env.example`,
    `Dockerfile`, `Caddyfile` e os 3 da migração 0010);
  - `test_qa_spec28_ataques.py`: **37** de 39 (2 na 13b: o teste do painel e a sessão das rotas de integração);
  - `test_spec28b_bearer.py`: **18** de 23 (3 da situação na 13b; 2 não se portam: Caddy e texto dos guias);
  - `test_spec17_integracao.py`: **13** de 88 (`ler_url`, a subida que recusa a URL e o `chamar` com `@`; o resto é
    da 13b ou da 05);
  - `test_spec05_endpoint_sombra.py`: **10** de 74 (o cliente HTTP, pela conta da 12b);
  - `test_qa_spec05_endpoint.py`: **13** de 21 (o cliente HTTP; os 8 do `validar` são da 12b);
  - `test_qa_spec05_volta1.py`: **8** de 15 (o prazo total e o cancelamento do `endpoint.chamar`; 5 do `PUT` sem
    endpoint são da 14). A 12b contou 10 aqui e 4 lá: a fase vermelha confere e registra nas pendências;
  - `test_nono_digito_empresa.py`: **10** de 23 (o envelope v2 e o corpo v1; 6 na 12b, 6 na 13b, 1 na 14).

  Somam **~182 portados**. A separação fina é conferida na fase vermelha, e cada teste que mudar de spec vai para as
  pendências.
- **Novos:**
  - D6 (Basic que substitui o cabeçalho);
  - D13 (2 MiB sem 413, `form-urlencoded` lido cru, firewall);
  - CA13.20 (3xx não seguido no gateway);
  - CA13.23 (PESSOAL com valores inválidos);
  - a sentinela de CA13.21 varrendo log, todas as tabelas e os pedidos da Evolution falsa.
- **Dado sintético.** Usa as constantes dos testes do Python: chave `bytes(range(32))`, `MARCA=SEGREDOMARCADO`, hosts
  `*.invalid` só como texto e telefones `5500000000NNN`. Nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-12b.
- **`scripts/paridade/paridade_gateway.py --parte a`:**
  - **Portas** (faixa 19300-19399): Evolution falsa 19301, empresa falsa v1 (HTTP) 19302, gateway falso (HTTPS) 19303,
    Python 19310 e Java 19320. O script recusa:
    - `ATENDIMENTO_LLM_URL`, `ATENDIMENTO_GATEWAY_URL` e `EVOLUTION_URL` fora de `127.0.0.1` e dessas portas;
    - `ANTHROPIC_*` no ambiente;
    - `.env`, `memoria.db*` e banco dentro dos repos.
  - **Mesma empresa falsa nos dois lados:** `empresa_falsa.py`, um processo único com o v1 e o gateway, que guarda os
    pedidos, decifra os envelopes com a chave sintética e chama `http://127.0.0.1:<porta do lado>/gateway/retorno`
    com o token sintético. O par TLS é gerado na hora (D7).
  - **Um lado por vez**, cada um sobre uma cópia do mesmo seed, porque as esperas, o token e os descartes são em
    memória e o callback vai para o lado que está de pé. Cada lado sobe **duas vezes**: uma no síncrono (com
    credencial na URL e `AUTH_VALOR` sentinela) e uma no gateway.
  - **Roteiro por marcador `#caso-N`** no texto do cliente, igual nos dois lados:
    - síncrono: `responder` com 1 e 3, `transferir` com e sem mensagem, `nao_responder`, não JSON, `pedido_id`
      diferente, fora do contrato, 401, 503, 302, corpo de 300 KiB, eco da credencial no motivo e porta fechada
      (a nova tentativa de 5 s);
    - gateway: recibo `ENVIADA_IA` e retorno `responder`, retorno antes do recibo, `NAO_ASSOCIADO`, `FALHA_IA` no
      recibo e no retorno, status estranho no retorno, retorno 3 vezes, destino divergente, `mensagemId` diferente,
      `/auth` 401 (bloqueio de 10 s) e `/integracao` 401 (renova uma vez).
  - **Chamadas diretas ao callback**, comparando status e corpo cru: sem token, token errado, dois `Authorization`,
    `bearer` minúsculo, `/gateway/retorno/`, `GET`, `/gateway/retorno/<token>`, `%00`, corpo de 256 KiB + 1, não
    JSON, cifra inválida, sem `idPedido` e pedido desconhecido.
  - **Compara:**
    - o que a empresa falsa recebeu: método, caminho, cabeçalhos (`Idempotency-Key`, `Authorization` normalizado,
      `x-client-*`) e o corpo ou o envelope decifrado, normalizando `pedido_id`/`idPedido` e os horários;
    - `atendimento_pedido` (sem `id`, horários e `duracao_ms`), `mensagem`, `mensagem_enviada` e os envios da
      Evolution falsa;
    - as linhas de log `Endpoint da empresa`/`Gateway da empresa`, com ids e ms normalizados;
    - a varredura da sentinela em log, banco e pedidos da Evolution: zero ocorrências.
  - Timeout de 300 s e `sem_retorno` ficam só nos testes, com prazos curtos: a paridade não espera 5 min.
- **`docs/poc-medicao.md`**, seção "Fatia 13a: transporte da empresa (síncrono, gateway e callback)":
  - suíte (execuções, falhas, tempo);
  - paridade (passos, diferenças, tabelas comparadas);
  - linhas de produção Java contra ~850 do Python e o fator;
  - os achados do QA e do revisor;
  - a tabela de relógio e tokens por etapa, como a fatia 06.
  - Fator esperado: ~1,5× pela cifra e pelo cliente (o JCA cobre o AES-GCM), e ~2× nas esperas e na máscara, que
    precisam de threads reais e de pontos de código.
