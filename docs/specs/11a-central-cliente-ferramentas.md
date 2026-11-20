# 11a — Central: cliente, contrato, turno, escritas, desfazer e consultas

## Objetivo

Trocar o padrão vazio do encaixe `agentes/CentralDoCerebro` (D13 da spec 10) pela integração real com a Central, como
o `C:\Git\Assistente\central.py` faz hoje. O cliente HTTP da Central entra com token, timeout, `Idempotency-Key` e as
retentativas no mesmo turno. Entram também 16 das 21 ferramentas `central_*`: as escritas de finanças e saúde, o
desfazer, o resumo, o catálogo, a carteira e as sete consultas da RN-97.

Com isso o dono lança, desfaz e consulta a Central pelo WhatsApp no Java, com os mesmos textos que o Python devolve ao
modelo. As pendências, a revisão do mês e os envios que a Central dispara ficam na 11b (D1).

Nenhum teste nem script fala com a Central real. Tudo vai para uma Central falsa no loopback.

## Decisões

- **D1. Recorte e divisão** (recomendação, regra de autonomia, 2026-11-20).
  - O `central.py` tem 1.946 linhas: **~1.552 de Python** não vazias, sem comentário e sem docstring, contadas por
    script. Passa do teto de ~900, então a entrega se divide em **11a** e **11b**.
  - A fronteira é por tema e espelha os arquivos de teste do Python:
    - **11a** (esta): o núcleo da integração, que qualquer ferramenta usa, mais as ferramentas de finanças e saúde
      (`test_qa_central.py`, `test_spec16_consultas_central.py` e `test_contrato_central.py`);
    - **11b**: pendências (spec 19 do Python) e revisão do mês (spec 34), cada uma com a sua ferramenta e a sua rotina
      de envio no WhatsApp (`test_spec19_pendencias_central.py` e `test_spec34_revisao_central.py`).
  - A 11b depende da 11a. Ela usa o cliente (`_chamar`, `_gravar`), o texto dos erros, a troca do token, o turno, as
    validações (`_inteiro`, `_data_iso`, `_competencia`) e a regra do dono (`conversa_permitida`).
  - Por que não "cliente numa, ferramentas e envios na outra": o cliente sozinho (~300 linhas) não tem comportamento
    observável, nem ferramenta nem paridade, e a outra parte ficaria com ~1.250 linhas.
  - Entram na 11a:
    - `central.py:1-852`: configuração, erros, `_sem_token`, `_executor`, turno e chave, `_desfeitos`, dono e
      `_conferir`, `_texto_do_erro`, `_chamar`, `_consultar`, valores (`_decimal`, `_separar`, `_canonico`),
      `Gravado`, `_gravar`, `_escrever`, as cinco escritas, o desfazer, o resumo, o catálogo, a carteira e as sete
      consultas da RN-97;
    - de `central.py:879-1017`, só o que o resumo usa: `FUSO`, `LIMITE_ITENS_PENDENCIAS`, `_hora_local` e
      `_linhas_das_pendencias` (`:879`, `:882`, `:986-1017`);
    - `central.py:1492-1810`: os fragmentos de descrição e os 16 primeiros schemas de `FERRAMENTAS_CENTRAL`, de
      `central_lancar` a `central_compras`;
    - `central.py:1922-1938`: os 16 executores.
  - Somam **~980 linhas** de Python. Dessas, ~290 são schemas literais (dados copiados, não lógica, D11), e a lógica
    fica em ~690. A 11b fica com ~660 (D1 da 11b).
  - Ficam para a 11b:
    - `central.py:853-875` (`_mes_anterior`, `central_revisao`);
    - o resto de `:879-1080` (as quatro ferramentas de pendência);
    - as rotinas `:1081-1491`;
    - os schemas `:1811-1920` e os executores `:1939-1946`;
    - as funções do `db.py` de `central_lembrete`/`central_revisao` (`:770-868`) e o ciclo de vida (`main.py:126-173`).
- **D2. O que o `central.py` é de fato** (conferido função por função).
  - Não tem rota HTTP: nada do painel muda, e nenhuma rota nova entra no Java.
  - Tem duas tarefas de fundo, os lembretes e as revisões (`:1292-1490`), e as duas vão para a 11b.
  - **Não tem retry automático.** Cada chamada é um pedido só, com `httpx.AsyncClient(timeout=10)` aberto na hora
    (`:254`), sem seguir redirect.
  - "Retentativa", no Python, é o modelo pedir a mesma escrita de novo **no mesmo turno**. Nesse caso a chave do pedido
    sem desfecho é reusada (`pendentes`, `:117-119` e `:393-405`).
  - O Java faz igual (garantia 1): nenhum retry no cliente, nem no Apache HttpClient.
- **D3. Configuração** (`central.py:35-42`).
  - `CENTRAL_URL` (com `strip()` e `rstrip("/")`), `CENTRAL_TOKEN` (com `strip()`) e `CENTRAL_NUMERO` (com `strip()`)
    são lidos **crus** da variável de ambiente, pelo `nucleo/Segredos`. Ele ganha `centralUrl()`, `centralToken()` e
    `centralNumero()`, com as propriedades `assistente.central.url`, `assistente.central-token` e
    `assistente.central.numero` como reserva para testes. O `strip` é o do Python (`nucleo/PythonTexto`): só espaço
    conta como vazio (`test_variaveis_so_espaco_contam_como_vazias`).
  - O Python lê no import, e os testes dele trocam o valor no módulo. O Java lê na subida, num bean
    `central/ConfigDaCentral`. Os testes `test_cn_reload_*` viram contextos com propriedades diferentes
    (`ApplicationContextRunner`).
  - `TIMEOUT_CENTRAL` = 10 s vira `assistente.central.timeout=10s`. O profile `test` usa `1s`, e um teste com o padrão
    confere os 10 s.
  - **ATENDIMENTO:** o bean da Central não existe, como o `central = None` do Python (`agentes.py:312-315`,
    `main.py:126-133`). Fica o padrão vazio da spec 10. A recusa de `CENTRAL_*` no ATENDIMENTO já está no
    `nucleo/Perfil` (spec 04).
  - **Trava de teste** (D15):
    - no profile `test`, `ConfigDaCentral` recusa subir com `CENTRAL_URL` fora de `127.0.0.1`/`localhost` (vazia é
      permitida);
    - o `application-test.yml` põe `assistente.central.url: http://127.0.0.1:1`, que é loopback e fechada;
    - o `SemRedeTest` passa a cobrir `assistente.central.url`.
- **D4. Cliente HTTP** (`central/ClienteDaCentral`, `_chamar`, `central.py:243-295`).
  - **Pedido:** `ClienteHttp.criar(timeout)` da spec 02, com o mesmo timeout para conectar e para cada leitura, sem
    retry, sem redirect e sem reaproveitar conexão. O `ClienteHttp` ganha um parâmetro opcional de resolvedor DNS
    (`nucleo/ResolvedorDeNomes`), para o teste de "nome que não resolve" não consultar DNS nenhum. A URL é
    `{CENTRAL_URL}/api/v1/integracao{caminho}`.
  - **Cabeçalhos:**
    - `Authorization: Bearer <token>`;
    - `Idempotency-Key` só quando há chave;
    - com corpo: `Content-Type: application/json` e o corpo como o `httpx` 0.28.1 escreve, com `json.dumps(...,
      ensure_ascii=False, separators=(",", ":"), allow_nan=False)` em UTF-8. Real vai pelo `ReprDeFloat`, inteiro
      grande vai inteiro e a ordem das chaves é a de inserção;
    - POST sem corpo (`desfazer-ultimo`, e na 11b `concluir` e `reabrir`): `Content-Length: 0` e sem `Content-Type`;
    - DELETE e GET: sem corpo nem `Content-Length`.

    O resto (`User-Agent`, `Accept`, `Accept-Encoding`) não é contrato e fica fora da paridade.
  - **Query:** `urlencode` do Python, ou seja, `quote_plus` em UTF-8. Espaço vira `+`, e tudo fora de
    `A-Za-z0-9_.-~` vira `%XX`, inclusive `*`. O `URLEncoder` do JDK difere em `*` e `~` e não serve.
  - **Caminho:** vai como foi montado (o `/registros/{chave}` já vem codificado, D13), sem recodificar `%XX`.
  - **Desfechos, na ordem do `_chamar`:**
    1. **Timeout**, de conexão ou de leitura (o `ConnectTimeout` do httpx também é `TimeoutException`):
       - WARNING `Central <método> <rótulo>: sem resposta em 10 s` (`:259`);
       - em escrita, `ErroIncerto` com `A Central não respondeu em 10 s: pode ter sido <ação>; não repita sem
         conferir: use central_resumo ou pergunte ao usuário.` (`:261`, `:47`);
       - em leitura, `ErroCentral` com `A Central não respondeu em 10 s. Tente de novo daqui a pouco.` (`:262`).

       O "10" é o timeout configurado, em segundos inteiros.
    2. **Não conectou** (`ConnectError` do httpx: conexão recusada, nome que não resolve, falha no handshake TLS):
       - WARNING `Central <método> <rótulo>: falha de conexão (<nome>)`;
       - `ErroCentral` com `Não consegui conectar à Central agora; nada foi enviado. Tente daqui a pouco.` (`:265-266`).
    3. **Qualquer outra exceção** (conexão caída no meio, protocolo inválido, erro ao montar o pedido):
       - o mesmo WARNING;
       - em escrita, `ErroIncerto` com `A conexão com a Central caiu no meio do pedido: <talvez>` (`:271`);
       - em leitura, `ErroCentral` com `Não consegui falar com a Central agora. Tente de novo daqui a pouco.` (`:272`).

       No WARNING vai **só o nome** da exceção, com os nomes do httpx pela tabela da spec 05
       (`servicos/NomesDeExcecaoHttpx`), nunca a mensagem, que pode trazer URL e cabeçalho (`:267-268`).
    4. INFO `Central <método> <rótulo>: <status>` (`:273`).
    5. **3xx:** `ErroCentral` com `A Central respondeu com redirecionamento (HTTP <n>); nada foi feito. Confira
       CENTRAL_URL.` (`:274-278`). Vale também para escrita, que **não** vira incerta.
    6. **Corpo:** lido como o `json.loads(bytes)` do Python 3.13. A codificação vem do `json.detect_encoding` (UTF-8,
       UTF-8 com BOM, UTF-16 e UTF-32), e o JSON passa pelo `conversas/JsonDoPythonLido` da spec 06, com `NaN`,
       chave repetida e inteiro grande. Byte inválido conta como ilegível.
    7. **Corpo que não é objeto** (lista só onde se aceita lista, na 11b):
       - status < 300, em escrita: `ErroIncerto` com `A Central devolveu uma resposta ilegível (HTTP <n>): <talvez>`
         (`:289`);
       - status < 300, em leitura: `ErroCentral` com `A Central devolveu uma resposta ilegível (HTTP <n>).` (`:290`);
       - status ≥ 400: o corpo vira `{}` (`:291`).
    8. **5xx em escrita:** `ErroIncerto` com `<texto do erro> A Central falhou (HTTP <n>): <talvez>` (`:292-294`).
  - O rótulo do log é o caminho sem valores (`/registros/{chave}`), nunca a query nem o corpo.
- **D5. Texto dos erros da Central** (`_texto_do_erro`, `central.py:225-240`), na ordem:
  1. `erro` em `ERROS_COM_SUGESTOES` (`:44-46`) dá `<mensagem> Sugestões da Central: <lista ou nenhuma>. Pergunte ao
     usuário qual usar; não escolha sozinho.` As sugestões são só os textos não vazios da lista, com `strip`;
  2. 401, `token_ausente` ou `token_invalido` dão `A Central recusou o token do assistente (confira CENTRAL_TOKEN). Nada
     foi gravado.`;
  3. 429 ou `limite_excedido` dão `<mensagem> Muitas chamadas seguidas à Central: tente de novo daqui a pouco.`;
  4. `dados_invalidos` com `campo` dá `<mensagem> (campo: <campo>)`, e `regra_negocio` com `codigo` dá `<mensagem>
     (código: <codigo>)`. O `campo` e o `codigo` vão como vieram, sem `strip`;
  5. o resto dá a `mensagem`.

  Em todos, a `mensagem` é a da Central com `strip()`, ou `A Central recusou o pedido (HTTP <n>).` quando falta ou não
  é texto.
- **D6. Turno e `Idempotency-Key`** (`central.py:104-158`, garantia 7).
  - `iniciarTurno(mensagemId)` devolve um marcador e `encerrarTurno(marcador)` restaura o turno anterior, como
    `ContextVar.set/reset`. O turno mora num `ThreadLocal`: o laço da spec 10 roda as ferramentas em sequência, na
    thread da mensagem, e duas conversas ao mesmo tempo não misturam contadores. O `encerrarTurno` roda no `finally`,
    inclusive quando a Anthropic falha (`test_turno_e_resetado_mesmo_quando_claude_falha`).
  - **Base da chave** (`_base_da_chave`, `:127-136`):
    - sem `mensagemId` (nulo ou vazio): `uuid4().hex`, 32 caracteres minúsculos, e o turno não é determinístico;
    - com mais de 90 caracteres, ou com algum fora do ASCII visível `0x20-0x7E` (o `isascii() and isprintable()`): o
      SHA-256 em hex do UTF-8;
    - senão, o próprio id.

    O comprimento conta pontos de código, como o `len` do Python. Para ASCII é o mesmo que o `length()`. Um id com
    surrogate solto faz o `encode()` do Python levantar `UnicodeEncodeError`, e a resposta cai no erro genérico do
    `responder`. O Java lança no `iniciarTurno` e segue o mesmo caminho.
  - **Escritas:** a chave é `<base>:<n>`, com `n` contando as escritas do turno a partir de 1. Leituras não consomem.
    Fora de turno, cada chamada é um turno novo e aleatório (`:147-149`).
  - **Retentativa no mesmo turno** (`pendentes`, `_gravar`, `:393-405`):
    - a assinatura é `caminho + json.dumps(corpo, sort_keys=True, ensure_ascii=False, default=str)`, pelo
      `json.dumps` da spec 06. `1` e `1.0` dão assinaturas diferentes, e `"45.90"` e `45.9` dão a mesma depois do
      `_canonico`;
    - a chave fica pendente antes do pedido e sai depois dele, **menos** quando a chamada lança (timeout, queda, 3xx,
      corpo ilegível, 5xx) ou o status é 429;
    - a mesma assinatura pendente no turno reusa a chave, e a Central devolve o original em vez de gravar de novo
      (`test_retentativa_apos_timeout_na_mesma_resposta_reusa_a_chave` e os `test_r2_*`/`test_v3_pendente_*`).
- **D7. Respostas de escrita** (`Gravado`, `_gravar`, `_escrever`, `central.py:374-440`).
  - **409 `chave_reutilizada`:** vale o `original` (objeto, ou `{}` se não for), com `descricao` e `chave` em texto
    (ou a chave enviada) e `id` só se for inteiro, não booleano. O texto é `Já estava lançado na Central (esta
    mensagem já tinha sido processada): <descricao ou registro anterior desta mesma mensagem>. Chave: <chave>. Não
    lance de novo.` (`:433-438`).
  - **Outro ≥ 400:** `ErroCentral(_texto_do_erro)` (`:413-414`). Isso inclui outro 409 e o 404 em escrita.
  - **2xx:** `Idempotent-Replay` igual a `true`, sem diferenciar maiúsculas, marca replay. O texto é `<Já estava
    lançado na Central | Lançado na Central>: <descricao ou registro feito>. Chave (para central_desfazer): <chave>`
    (`:439-440`).
  - **Campos** (`_escrever`, `:422-431`):
    - nomes fora da lista da ferramenta dão `Campos que a Central não aceita aqui: <ordenados, por vírgula>.`, sem
      rede;
    - `null` e texto só de espaço somem do corpo;
    - `valor`, `pesoKg`, `cinturaCm` e `distanciaKm` passam por `_canonico(_decimal(x))` (D8);
    - o resto vai como o modelo mandou, com o tipo JSON preservado (`"500"` continua texto, `500.0` continua real);
    - a ordem do corpo é a dos argumentos do modelo.
  - As cinco escritas e os campos de cada uma estão em `central.py:446-472`.
- **D8. Valores decimais** (`_decimal`, `_separar` e `_canonico`, `central.py:310-371`), com as mensagens exatas.
  - Booleano dá `Valor numérico inválido: mande um número, não verdadeiro/falso.` (`:343`).
  - Inteiro vai pelo `str`, sem limite de dígitos (`BigInteger`).
  - Real:
    - não finito dá `Valor numérico inválido.` (`:348`);
    - finito vai por `format(Decimal(format(v, ".15g")), "f")`. No Java: `new BigDecimal(v)` arredondado a 15
      algarismos em `HALF_EVEN` (o `.15g` arredonda o valor binário exato), sem zeros à direita e em
      `toPlainString()`. `1e-07` vira `0.0000001`, e `0.1+0.2` vira `0.3`.
  - Texto e outros tipos: `str(valor)` do Python (`PythonStr` da spec 10), sem `R$` e sem nenhum espaço Unicode (o
    `split()` do Python). Depois:
    - notação científica (`_CIENTIFICA`) dá `Valor <repr> em notação científica: mande o valor por extenso, ex.:
      1500.00.`;
    - `_separar` decide os separadores: com `,` e `.`, o último é o decimal; mais de uma `,` é ambíguo; mais de um `.`
      é milhar; três dígitos depois do único separador, com parte inteira diferente de vazio e de `0`, é ambíguo.
      Ambíguo dá o `AMBIGUO` (`:310-313`).
  - Depois, valendo para todos:
    - começa com `-`, ou é ≤ 0: `Valor <repr> inválido: o valor deve ser positivo; use tipo DESPESA/RECEITA.`;
    - fora de `[0-9]+(\.[0-9]+)?`: `Valor <repr> não é um número. Mande como número (45.9) ou texto ('45.90').`.
  - O `<repr>` é o `repr` do Python do valor original (`nucleo/ReprDePython` das specs 06 e 10: aspas simples,
    escapes, `True`, `None`, lista e dict).
  - `_canonico` mexe só no texto: tira os zeros à esquerda (ou deixa `0`), tira os zeros da fração e tira o ponto
    final. Nunca faz aritmética (`test_v3_canonico_inteiro_enorme_chega_inteiro`).
- **D9. Troca do token** (`_trocar_segredo`, `_sem_token` e `_executor`, `central.py:58-101`, garantia 5).
  - Formas trocadas, nesta ordem e sem repetir:
    1. `json.dumps(token)[1:-1]` com `ensure_ascii` ligado;
    2. a mesma com `ensure_ascii` desligado;
    3. o token cru.
  - Cada forma vira `[token]`:
    - forma com menos de 8 caracteres: só a ocorrência inteira;
    - com 8 ou mais: também qualquer pedaço inicial de 8 ou mais caracteres. O algoritmo é o do `:61-75`, que estende
      o casamento caractere a caractere.
  - Vale para a saída de **toda** ferramenta, no sucesso e no erro. O erro mantém a classe (`ErroIncerto` continua
    incerto).
  - Token vazio não troca nada.
  - **No log**, o token nunca aparece:
    - o cliente só loga rótulo, status e nome de exceção;
    - o `TokenNoLog` (spec 03) já troca `Bearer <valor>`;
    - nesta entrega, o `TokenNoLog` passa também a trocar o **valor** do `CENTRAL_TOKEN` (8 ou mais caracteres) por
      `***`, como o `registro_logs.mascarar_segredos` do Python (`registro_logs.py:45-104`).

    Assim, mesmo com o log `DEBUG` do `org.apache.hc` ligado (cabeçalhos e fio), o token não sai.
  - O token não entra em prompt: as descrições das ferramentas não o citam, e o system prompt da spec 10 não lê o
    ambiente.
- **D10. Dono da Central e garantia 6** (`central.py:172-210`, `agentes.py:332-339`).
  - **`jidDoDono()`:**
    - `CENTRAL_NUMERO` vazio: vale o `MEU_JID` (`assistente.meu-numero`, como o `HistoricoMigrado` da spec 06);
    - senão, tira `[\s+()-]` (com `\s` Unicode); de 10 a 15 dígitos ASCII, vale `<dígitos>@s.whatsapp.net`;
    - fora disso, `null`, e tudo fica bloqueado.
  - **`conversaPermitida(conversa)`:** o dono não é nulo, `tipo_jid` é `individual`, o `jid` é o do dono e o
    `numero_id` é o do número principal (`numero WHERE principal = 1`, lido a cada chamada). Um LID sem `remoteJidAlt`
    do dono não casa (`test_cn_webhook_lid_*`).
  - **Oferta:** o `RegistroDeFerramentas` da spec 10 só oferece `central_*` onde `conversaPermitida` vale.
  - **Execução** (`_conferir`), sempre antes de validar argumento e sem rede:
    - dono nulo: `CENTRAL_NUMERO inválido: a integração com a Central está bloqueada até ser corrigido.` (`:204`);
    - outra conversa ou outro número: `A integração com a Central só funciona na conversa do dono da Central; aqui ela
      não pode ser usada.` (`:206-207`);
    - URL ou token vazio: `A integração com a Central não está configurada (faltam CENTRAL_URL e CENTRAL_TOKEN).`
      (`:210`).

    O `_conferir` olha só `jid` e número, não `tipo_jid` (`:205`), e o Java repete isso.
  - Nenhum argumento do modelo escolhe conversa, jid ou número (garantia 3, `test_jid_injetado_nos_argumentos_*`).
- **D11. Schemas e ordem das ferramentas.**
  - Os 16 schemas (`central.py:1495-1810`) saem do Python por `scripts/paridade/exportar_ferramentas_central.py`, que
    importa o `central.py` do repo Python e grava `src/main/resources/central/ferramentas.json` (lista em ordem, com
    `json.dumps(..., ensure_ascii=False, indent=2)`). A 11a grava até `central_compras`, e a 11b regrava com as 21.
  - O Java carrega o arquivo com a ordem das chaves preservada e manda cada objeto como está ao modelo (registro
    `central`, quarto da lista da spec 10). As descrições e os enums (`ESCOPOS`, `TIPOS`) são os do Python, byte a
    byte, e a paridade compara o `tools` recebido pela Anthropic falsa.
  - Cada propriedade de cada `input_schema` é aceita pela assinatura do executor
    (`test_schemas_sao_validos_e_executores_aceitam_todas_as_propriedades`).
- **D12. Argumentos dos executores.** O executor recebe a conversa e depois o `input` do modelo, como em `f(conversa,
  **input)`, pelo `nucleo/ArgumentosDoPython` da spec 10. Cada ferramenta declara a assinatura do Python:
  - as escritas recebem `**campos` e aceitam qualquer nome, que o D7 confere;
  - `central_desfazer(chave=None)`, `central_resumo(escopo="tudo", data=None)`, `central_catalogo()` e
    `central_carteira(atualizar=True)`;
  - as consultas recebem só argumentos nomeados (`*, competencia=None`, ...) e `central_compras()`.

  Argumento a mais dá `<f>() got an unexpected keyword argument '<x>'`, sem rede
  (`test_campo_extra_nas_outras_vira_is_error_sem_rede`). O `_executor` só troca o token no `ErroCentral`. Outra
  exceção segue para o laço como está.
- **D13. Desfazer** (`central.py:475-566`).
  - **Com chave:**
    - a chave precisa ser texto; outro tipo dá `A chave tem que ser o texto devolvido pela Central no lançamento.`;
    - a chave com `strip()` vai em `DELETE /registros/<quote(chave, safe="") com "." como %2E>`. O `quote` é o do
      Python, em UTF-8, com `A-Za-z0-9_.-~` livres antes da troca do ponto. Isso impede `.` e `..` como segmento
      (`test_desfazer_com_chave_maliciosa_fica_em_registros`);
    - a ação é `desfeito`, e 4xx dá `ErroCentral`.
  - **Sem chave** (vazia ou só espaço), é o desfazer-último:
    - **Bloqueio:** se o turno já tem um desfazer incerto, dá `O desfazer anterior pode ter sido feito; confira com
      central_resumo ou pergunte ao usuário antes de desfazer outro.` (`:497-501`).
    - **Turno determinístico:** cada desfazer-último do turno ganha a memória `<base>:<k>`, com `k` contando só esses
      desfazeres. A memória fica num mapa do processo, com validade de 24 h pelo `Monotonico` (spec 07); o que passou
      da validade é apagado a cada chamada.
    - **Memória já presente:**
      - `EM_ANDAMENTO`: marca o turno como incerto e devolve o texto de `:517-520`;
      - `INCERTO`: marca o turno e devolve `:523-526`;
      - resultado: devolve `Esta mesma mensagem já tinha sido atendida; nada novo foi desfeito. <resultado>` (`:527`).
    - **Memória ausente:** reserva `EM_ANDAMENTO` **antes** do pedido, numa seção crítica (`synchronized` com
      `putIfAbsent`), porque no Java duas reentregas rodam de verdade em paralelo. Depois:
      - incerto, ou qualquer `Throwable` que não seja `ErroCentral` (interrupção, erro): grava `INCERTO`;
      - outro `ErroCentral` (4xx, redirect): apaga a memória;
      - sucesso: grava o resultado (`:528-543`).
    - **O pedido** (`_desfazer_ultimo`): `POST /desfazer-ultimo` sem corpo. Incerto ou exceção inesperada, mesmo depois
      do 2xx, marca o turno como incerto (`:552-566`). 4xx é definitivo.
    - **Sem turno determinístico:** não há memória (`test_r3_sem_id_nao_memoriza`).
  - **Resultado:** `Já estava desfeito na Central: <descricao>.` com `jaDesfeito` igual a `true` (só o booleano), senão
    `Desfeito na Central: <descricao ou registro>.`.
- **D14. Resumo, catálogo e carteira** (`central.py:569-694`).
  - **`central_resumo`:**
    - escopo que não é texto da lista: `Escopo inválido: use financas, saude, tudo.`;
    - `data` truthy no Python vai na query como `str(data)` (D8);
    - a saída é o `texto` da Central com `strip`, ou `json.dumps(corpo, ensure_ascii=False, default=str)` com os
      separadores padrão (`:306-307`);
    - com `tarefas.itens`, acrescenta `\n\nTarefas atrasadas e de hoje (o id serve para central_pendencia_concluir):\n`
      e as linhas de `_linhas_das_pendencias` (até 50, e `… e mais <n>`, `:1000-1016`), com a hora local de
      `_hora_local` (`:986-997`).
  - **`central_catalogo`:** monta as linhas na ordem do `:592-610`, ou dá `A Central devolveu o catálogo vazio.`. Item
    que não é objeto ou não tem nome some.
  - **`central_carteira`:**
    - `atualizar` cujo `str().strip().lower()` é `false` manda `?atualizar=false`; o resto não manda query;
    - 404 dá `A consulta da carteira ainda não está disponível na Central.`;
    - o texto é o de `_texto_da_carteira` (`:629-680`). `_reais` é o `f"{n:,.2f}"` com `.` e `,` trocados, e `_pct` é
      o `f"{n*100:.1f}%"` com vírgula;
    - no Java, os dois saem por `BigDecimal(double)` em `HALF_EVEN` (o `format` do Python arredonda o binário exato),
      com o sinal de `-0.0` e de negativo que arredonda a zero preservado (`-0,0%`), como o Python;
    - inteiro JSON além do `double` faz o `float()` do Python levantar `OverflowError: int too large to convert to
      float`, e o Java lança a mesma mensagem.
  - `_hora_local` usa o `datetime.fromisoformat` do Python 3.13. Ele entra como `nucleo/FromIsoFormat`, porte literal
    do `_pydatetime` do CPython 3.13: formato básico, frações de 1 a 6 dígitos, `Z` e semanas ISO. O que não lê volta
    cru. Sem fuso, vale `America/Sao_Paulo`, e a saída é `dd/MM/yyyy HH:mm`.
- **D15. Consultas da RN-97** (`central.py:697-850`).
  - **Ordem:** primeiro o `_conferir`, depois a validação, ambas sem rede.
  - **Parâmetros** (`_parametros`): só os informados (nem `null` nem texto vazio), cada um validado com a mensagem
    exata:
    - `ano` de 2000 a 2100, `mes` de 1 a 12 e `limite` de 1 a 50, pelo `_inteiro` (`:718-732`): booleano recusado;
      real só se for inteiro; texto só com dígitos ASCII depois do `strip`;
    - `competencia` (`:735-739`);
    - `data` (`:742-750`), que precisa existir no calendário;
    - `tipo`, em maiúsculas (`:753-757`);
    - `busca` e `categoria` (`:760-769`): `splitlines` do Python com mais de uma linha, ou mais de 100 pontos de
      código, dão erro.

    Os valores vão na query como `str` do valor validado, na ordem dos argumentos da função.
  - **Resposta:**
    - 404 dá `Essa consulta ainda não está disponível na Central.` (Central de antes da RN-97, `:795-797`);
    - ≥ 400 dá `ErroCentral`;
    - senão, `_texto_e_dados` (`:706-715`): o `texto`, e `Dados: <json compacto do resto>`, cortado em 6.000 **pontos
      de código** com `… (cortado)`. Só os dados são cortados.
- **D16. Paridade** (`scripts/paridade/paridade_central.py`, parte `a`, portas **19000-19099**):
  - Central falsa 19001 (`scripts/paridade/central_falsa.py`, nova);
  - Anthropic falsa 19002 (a da spec 10);
  - Evolution falsa 19003 (`evolution_falsa.py`);
  - Python 19010 e Java 19020.

  Detalhes na Verificação ponta a ponta.
- **D17. Contrato e versão** (garantia 1 e skill `abner:contrato`).
  - O contrato é a spec 09 da Central (`C:\Git\meta-pessoal\docs\spec\09-integracao-assistente.md`, RN-90 a RN-111)
    e o OpenAPI exportado de lá, cuja cópia está em `C:\Git\Assistente\docs\contrato\integracao-openapi.json`
    (`info.version` `1`).
  - O Java ganha uma cópia **byte a byte** em `docs/contrato/integracao-openapi.json`. O teste de contrato lê essa
    cópia, e a paridade confere o SHA-256 dos dois repos antes de rodar.
  - Enquanto o Python for a produção, a mudança de contrato chega pelo `/abner:contrato consumir` no repo Python. O
    Java copia o mesmo arquivo na spec que portar a mudança.
  - **Compatibilidade de versão**, como o Python: o cliente não manda nem lê cabeçalho de versão. Central antiga é
    reconhecida pelo 404 nas rotas novas (carteira e consultas da RN-97, D14 e D15). Campo desconhecido na resposta é
    ignorado.
  - Esta spec não muda o contrato e não avisa a sessão da Central.
- **D18. Herdado.**
  - Nenhuma tabela nova (garantia 2). A 11a não grava no banco: só lê `numero` e a conversa.
  - Webhook sempre 200 (garantia 4, spec 08): falha da Central vira `tool_result` com `is_error` e não derruba o
    webhook nem o laço.
  - O envio da resposta sai sob o lock (garantia 9, specs 08 e 10).
  - O `Clock` é a única fonte de hora (o desfazer usa o `Monotonico`).

## Escopo

- `central/`:
  - `ConfigDaCentral`, `ClienteDaCentral`, `ErroCentral`/`ErroIncerto`, `TurnoDaCentral` e `SemToken`;
  - `ValoresDaCentral` (`_decimal`, `_separar`, `_canonico`, `_inteiro`, `_competencia`, `_data_iso`, `_tipo`,
    `_filtro`, `_parametros`) e `GravacaoNaCentral` (`Gravado`, `_gravar`, `_escrever`);
  - `DesfazerNaCentral` (com a memória por mensagem), `ConsultasDaCentral` (resumo, catálogo, carteira e RN-97) e
    `TextoDaCarteira`;
  - `FerramentasDaCentral`, que implementa o `CentralDoCerebro` e substitui o padrão vazio só no PESSOAL;
  - o recurso `central/ferramentas.json`.
- `nucleo/FromIsoFormat` (D14) e o `quote`/`quote_plus` do Python (`nucleo/UrlDoPython` ganha os dois, se ainda não
  tiver).
- `nucleo/Segredos` com os três `central*()`.
- `nucleo/TokenNoLog` com a troca do valor do `CENTRAL_TOKEN` (D9).
- `ClienteHttp` com resolvedor opcional (D4).
- `docs/contrato/integracao-openapi.json` (cópia, D17).
- Testes: `central/CentralFalsa` (servidor HTTP de teste no loopback) e os casos de "Testes exigidos".
- `scripts/paridade/central_falsa.py`, `scripts/paridade/exportar_ferramentas_central.py` e
  `scripts/paridade/paridade_central.py` (parte `a`).
- `docs/poc-medicao.md`: seção da fatia 11a. `docs/pendencias.md`: as decisões desta spec.

## Fora do escopo

- Pendências (`central_pendencia_*`, `central_pendencias`), `central_revisao`, as rotinas de lembretes e revisões, as
  tabelas `central_lembrete`/`central_revisao`, o ciclo de vida e o expurgo: **11b**.
- `X-Dry-Run` (RN-95): o Python não usa.
- Retry automático (D2), cache de resposta e qualquer mudança no contrato da Central ou no repo da Central.
- Mudança de schema, rota HTTP nova ou mudança no painel.
- Aviso a outra sessão (`SendMessage`) e alteração nos repos `C:\Git\Assistente` e `C:\Git\meta-pessoal`.

## Arquivos e interfaces

- **`central/`** (pacote novo), só no PESSOAL:
  - `ConfigDaCentral`: `url()`, `token()`, `numero()`, `timeout()`, `configurada()`;
  - `ClienteDaCentral`: `Resposta chamar(String metodo, String caminho, String rotulo, JsonNode corpo,
    Map<String,String> query, String chave, String acao, boolean aceitaLista)`, onde `Resposta(int status, JsonNode
    corpo, Headers cabecalhos)`;
  - `ErroCentral` e `ErroIncerto extends ErroCentral` (runtime);
  - `TurnoDaCentral`: `iniciar(String mensagemId)`, `encerrar(Object marcador)` e `atual()`, com `base`,
    `deterministico`, `escritas`, `desfazeres`, `desfazerIncerto` e `pendentes`;
  - `SemToken`: `trocar(String)`;
  - `FerramentasDaCentral implements CentralDoCerebro`: `ferramentas()` (lista de `JsonNode` do recurso),
    `executores()` (nome → executor com a assinatura do D12), `conversaPermitida(conversa)` e
    `iniciarTurno`/`encerrarTurno`. O bean é `@Primary` no PESSOAL; no ATENDIMENTO não existe.
- **Propriedades:**
  - `assistente.central.url=${CENTRAL_URL:}`, `assistente.central.numero=${CENTRAL_NUMERO:}` e
    `assistente.central.timeout=10s`, com a leitura crua pelo `Segredos` valendo antes (D3);
  - no `application-test.yml`: `assistente.central.url: http://127.0.0.1:1`, `assistente.central-token:
    tok-sintetico-central-0001` e `assistente.central.timeout: 1s`.
- **Tabelas**, só leitura e sem migração: `numero` (`principal`) e a conversa da mensagem.
- **Contrato:** `docs/contrato/integracao-openapi.json`.
- **Testes:** `ca11a_N_...`, com `// port: <arquivo>::<teste>` nos portados.

## Critérios de aceite

- **CA11a.1 Trava** (D3, D16). Com a suíte inteira e a paridade rodadas:
  - nenhum pedido sai do loopback, e todo pedido à Central aparece no registro da `CentralFalsa` ou da
    `central_falsa.py`;
  - o `SemRedeTest` cobre `assistente.central.url`;
  - o profile `test` recusa subir com `assistente.central.url=https://central.exemplo.test`;
  - `paridade_central.py` termina com erro, antes de subir qualquer lado, se `CENTRAL_URL`, `ANTHROPIC_BASE_URL` ou
    `EVOLUTION_URL` não forem as portas dela, e não lê `.env`;
  - o token de teste é sintético, e nenhum JID real aparece.
- **CA11a.2 Perfil e configuração** (D3, D10).
  - No ATENDIMENTO, não há bean `FerramentasDaCentral`, o registro não tem `central`, e nenhum executor `central_*`
    existe (`test_ca16_7_*`).
  - No PESSOAL, com o agente sem `central` habilitada, nenhuma `central_*` é oferecida. Com `central`, as 16 são
    oferecidas na conversa do dono, na ordem do recurso.
  - Sem URL ou sem token (inclusive só espaço), toda ferramenta na conversa do dono devolve, sem rede, `A integração com
    a Central não está configurada (faltam CENTRAL_URL e CENTRAL_TOKEN).` (`central.py:210`).
- **CA11a.3 Só na conversa do dono** (D10, garantia 6). Para os jids do dono, de outro contato, de grupo, do dono em
  outro número do bot e de LID sem alt:
  - a oferta e a execução seguem a tabela de `test_ca02_8_regra_completa`, com `CENTRAL_NUMERO` vazio e definido;
  - fora do dono, a execução direta dá `A integração com a Central só funciona na conversa do dono da Central; aqui
    ela não pode ser usada.` (`central.py:206-207`), sem nenhum pedido, inclusive com argumento inválido;
  - `CENTRAL_NUMERO` com 9 ou 16 dígitos, letra ou vazio só de símbolos recusa tudo com o texto de `central.py:204`,
    mesmo para o `MEU_JID` e mesmo sem URL;
  - com 10 e 15 dígitos e os formatos com `+`, espaço, parênteses e hífen, o mesmo jid é derivado;
  - um `tool_use` `central_lancar` vindo de uma conversa sem permissão volta `Erro: a ferramenta central_lancar não está
    habilitada neste agente.` e não executa (`agentes.py:508-512`).
- **CA11a.4 Pedido HTTP** (D4). `central_lancar` com `{"tipo": "DESPESA", "valor": "45,90", "categoria": "Mercado",
  "descricao": "Pão ☕"}` faz a falsa receber:
  - `POST /api/v1/integracao/lancamentos`, com `Authorization: Bearer tok-sintetico-central-0001`,
    `Idempotency-Key: <id>:1` e `Content-Type: application/json`;
  - o corpo exato `{"tipo":"DESPESA","valor":"45.9","categoria":"Mercado","descricao":"Pão ☕"}` em UTF-8.

  Além disso:
  - `central_lancamentos` com `busca="café & ç+/ x*~"` manda a query no `quote_plus` do Python;
  - `central_desfazer()` manda `POST /desfazer-ultimo` com `Content-Length: 0` e sem `Content-Type`;
  - a falsa respondendo 302 não é seguida (um pedido só);
  - nenhum caso faz mais de um pedido por chamada (sem retry).
- **CA11a.5 Central fora do ar e timeout** (D4). Para cada falha abaixo, em escrita e em leitura, o texto exato e o
  WARNING só com o nome da exceção:
  - conexão recusada e nome que não resolve dão `central.py:266`, inclusive em escrita;
  - timeout de leitura (a falsa dorme além do timeout) e timeout de conexão dão `central.py:261` em escrita e `:262` em
    leitura. Com o padrão, o pedido desiste entre 10 e 11 s (`test_timeout_configurado`);
  - conexão fechada depois do pedido e resposta com protocolo inválido dão `central.py:271` em escrita e `:272` em
    leitura;
  - pelo laço, cada uma das 16 ferramentas com cada falha de `FALHAS` (`test_qa_central.py:539-584`) dá um
    `tool_result` com `is_error: true` e conteúdo não vazio, e o laço termina no texto final
    (`test_falha_vira_is_error_sem_derrubar`).
- **CA11a.6 Resposta malformada** (D4).
  - Escrita com 200 e corpo `<html>`, vazio, `null`, `[]`, `"texto"` ou `{quebrado` nunca confirma o lançamento e dá
    `central.py:289`.
  - Leitura com 200 e corpo `<html>`, `[]` ou `{quebrado` dá `central.py:290`.
  - 301, 302 e 307 dão `central.py:277`.
  - 500 com HTML, 502 e 503 com lista em escrita dão `<A Central recusou o pedido (HTTP n).> A Central falhou (HTTP n):
    pode ter sido gravado; ...` (`:294`).
  - 500 com `mensagem` objeto ou nula usa o texto padrão.
  - Corpo UTF-8 com BOM é lido; byte inválido conta como ilegível.
- **CA11a.7 Erros da Central** (D5).
  - 422 com cada um dos quatro erros de sugestão chega ao modelo com `Sugestões da Central: <a>, <b>. Pergunte ao
    usuário qual usar; não escolha sozinho.`, e com sugestões que não são lista (ou só com não texto) dá `nenhuma`.
  - 401, com e sem corpo, dá `central.py:233`.
  - 429 dá `:235`.
  - `dados_invalidos` com `campo` e `regra_negocio` com `codigo` trazem o detalhe (`:237`, `:239`).
  - 404 em escrita é erro (`test_404_em_escrita_e_erro`).
- **CA11a.8 Idempotência** (D6, D7, garantia 7).
  - Duas escritas na mesma resposta saem com `<wa_msg_id>:1` e `:2`, na ordem.
  - Reprocessar a mesma mensagem repete as chaves; leitura não consome número.
  - Sem id, a chave é `<32 hex>:1`.
  - Id de 90 caracteres fica, o de 91 vira o SHA-256, e id com acento ou emoji vira o SHA-256.
  - Pelo webhook, a reentrega da mesma mensagem repete a chave
    (`test_webhook_usa_id_da_mensagem_e_reentrega_repete_a_chave`).
  - **Retentativa no turno:**
    - timeout, queda, 3xx, ilegível, 5xx ou 429 seguidos da mesma escrita reusam a chave;
    - 2xx, 4xx diferente de 429 e 409 liberam;
    - `"45.90"` e `45.9` caem na mesma chave;
    - corpos diferentes ganham chaves novas;
    - duas conversas concorrentes não trocam pendentes.
  - **Respostas:**
    - 409 `chave_reutilizada` dá `central.py:436-437` com a descrição do `original`, ou `registro anterior desta mesma
      mensagem` se o `original` for malformado;
    - `Idempotent-Replay: true` dá `Já estava lançado na Central: ...`;
    - outro 409 é erro.
- **CA11a.9 Token** (D9, garantia 5).
  - A falsa ecoando o token inteiro, em pedaço de 8 ou mais caracteres, escapado em JSON (com `\"` e `\\`) ou em JSON
    aninhado no resumo devolve `[token]` em toda ferramenta, no sucesso e no erro.
  - Com token de menos de 8 caracteres, só a ocorrência inteira é trocada. As mensagens próprias ficam intactas.
  - Em todos os casos do CA11a.5 ao CA11a.8, com o log em `DEBUG` (inclusive `org.apache.hc`), o token não aparece no
    log capturado, e a mensagem `Connection refused ... Bearer <token>` não chega nem ao log nem ao modelo.
- **CA11a.10 Valores** (D8). Os casos de `test_decimal_normaliza`, `test_decimal_v2_*`, `test_v3_decimal_*`,
  `test_v3_canonico_*` e `test_v4_canonico_*` saem com os mesmos textos ou mensagens:
  - `1.234,56` vira `1234.56`, `1,5` vira `1.5` e `1.234.567` vira `1234567`;
  - `1.500` e `1,500` são ambíguos;
  - `1e3`, `True`, `NaN`, `-5`, `0,00`, `abc` e `45.` são recusados;
  - `0.1+0.2` vira `0.3`, `1e-07` vira `0.0000001` e um inteiro de 40 dígitos vai inteiro;
  - o erro chega ao modelo sem rede.
- **CA11a.11 Escritas e campos** (D7, D12).
  - Cada uma das cinco escritas manda só os campos da sua lista.
  - Campo fora dela dá `Campos que a Central não aceita aqui: <ordenados>.` sem rede.
  - Campo `null` ou vazio some; texto grande com emoji chega igual.
  - Argumento a mais nas outras ferramentas dá `<f>() got an unexpected keyword argument '<x>'`.
  - `escopo` inválido dá `central.py:576` sem rede.
- **CA11a.12 Desfazer** (D13).
  - Por chave: `../x`, `a/b`, `.`, `..`, `%2F` e unicode ficam dentro de `/registros/`; chave numérica dá o texto de
    `:486`; `jaDesfeito` dá `:478`.
  - Último:
    - a reentrega da mesma mensagem não desfaz de novo (`:527`);
    - "desfaz os dois últimos" desfaz dois, e a reentrega nenhum;
    - duas reentregas simultâneas (threads reais) fazem um pedido só, e a outra recebe `:517-520`;
    - incerto bloqueia o próximo desfazer do turno (`:498-500`), e 4xx ou conexão recusada não bloqueiam;
    - a memória expira em 24 h pelo `MonotonicoDeTeste`;
    - sem id não memoriza;
    - falha 4xx não é memorizada;
    - exceção inesperada depois do 2xx bloqueia o turno.

    Cobre todos os `test_r3_*`, `test_v3_*` do desfazer, `test_v4_*` e `test_v5_*`.
- **CA11a.13 Resumo, catálogo e carteira** (D14).
  - O `texto` do resumo volta; sem `texto`, ou com `texto` que não é texto, volta o JSON no `json.dumps` do Python.
  - `tarefas.itens` acrescenta as linhas com id, `feita`, observação e lembrete em `dd/MM/yyyy HH:mm` de São Paulo, até
    50 e `… e mais <n>`. Tarefas estranhas não quebram, e o resumo sem tarefas fica igual ao de antes (os três
    `test_ca19_9_resumo_*`).
  - Catálogo malformado nunca quebra o laço; catálogo vazio dá `:610`.
  - Carteira: com `R$ 1.234,57`, `25,0%`, `-0,0%`, `?` para não número e o aviso de cotação desatualizada ou de falha
    (`:677-679`); `atualizar` `false`/`"False"` manda a query, e o resto não; 404 dá `:691`.
- **CA11a.14 Consultas da RN-97** (D15).
  - As sete ferramentas mandam o GET certo, só com os parâmetros informados (`test_ca16_2_*`).
  - `ano` `"2026"` e `tipo` `despesa` são aceitos, e os limites valem inclusive.
  - Cada inválido do `test_ca16_3_*` dá a mensagem exata, sem rede.
  - 404 dá `central.py:797`.
  - A resposta vem como `<texto>\n\nDados: <json>`, e os dados acima de 6.000 pontos de código saem cortados com `…
    (cortado)` sem partir um emoji.
  - Sete consultas simultâneas não misturam respostas.
- **CA11a.15 Contrato e versão** (D17).
  - `docs/contrato/integracao-openapi.json` tem o mesmo SHA-256 da cópia do Python, e `info.version` é `1`.
  - Toda requisição que cada uma das 16 ferramentas monta (e o desfazer por chave e o último) existe no contrato, com
    método, query, `Idempotency-Key` declarada e campos do corpo (`test_cada_ferramenta_monta_requisicao_do_contrato`).
  - O validador aponta caminho, query e campo inventados.
  - Resposta com campo desconhecido é aceita, e 404 nas rotas novas dá o texto de "ainda não está disponível".
- **CA11a.16 Webhook e laço** (garantias 4 e 9).
  - Com a Central em timeout, o webhook do dono responde `200 {"ok": true}`.
  - O texto final do modelo sai na `EvolutionFalsa`, sob o lock e com `mensagem_enviada`, e nenhum envio tem `Deu
    problema` (`test_falha_da_central_nao_derruba_o_webhook`).
  - Ferramentas síncronas antigas (lembretes, histórico) continuam no mesmo laço, e o turno é encerrado mesmo quando a
    Anthropic falha.
- **CA11a.17 Paridade** (D16). `paridade_central.py --parte a` termina com `TOTAL DIFERENÇAS: 0` em todos os passos da
  Verificação ponta a ponta.

## Testes exigidos

- **Unitários:**
  - `ValoresDaCentral`: os casos do CA11a.10;
  - `SemToken`;
  - `_base_da_chave`;
  - `_texto_do_erro`;
  - `TextoDaCarteira` e `_reais`/`_pct`, inclusive arredondamento `HALF_EVEN` de binário exato, `-0.0` e `1e300`;
  - `_texto_e_dados`;
  - `FromIsoFormat` contra uma tabela gerada no Python 3.13, com válidos, inválidos e semanas ISO;
  - o `quote_plus` e o `quote` contra uma tabela gerada no Python.
- **Integração** (`TesteDeIntegracao`, profile `test`), com a `CentralFalsa` no loopback em porta efêmera.
  - A `CentralFalsa`:
    - registra método, caminho cru, query crua, cabeçalhos e bytes do corpo;
    - responde por roteiro: status, cabeçalhos, corpo em bytes, dormir, fechar a conexão sem responder, linha de
      status inválida e eco do token;
    - simula a RN-91 (replay com `Idempotent-Replay` e 409 `chave_reutilizada` com `original`), o desfazer-último e o
      `jaDesfeito`.
  - "Recusa" é uma porta fechada. "DNS" é o `ResolvedorPorTabela` sem entrada.
  - O laço roda pela `AnthropicFalsa` da spec 10, com `tool_use` de ids fixos.
  - Concorrência com threads reais e `CountDownLatch`.
- **CA11a.15:** o validador de `test_contrato_central.py` portado em Java, sobre o recurso copiado.
- **Portados de `C:\Git\Assistente\tests\`** (contagem por função `test_`, sem expandir o `parametrize`). Os
  parametrizados por `NOMES` passam a iterar os executores do bean, e a 11b estende para 21 sem mexer no teste:
  - `agente/test_qa_central.py`: **165** (todos):
    - 21 de `CENTRAL_NUMERO`, dos quais 7 `test_cn_reload_*` viram contextos com propriedades;
    - `test_opcoes_do_painel_oferecem_central` já passa pelo `FerramentasDoPerfil` da spec 05 e é conferido de novo.
  - `agente/test_spec16_consultas_central.py`: **53** de 54. `test_ca16_8_guia_*` lê o `docs/guia.md` do Python e
    não se porta, porque o guia não está neste repo (pendência da spec 05).
  - `agente/test_contrato_central.py`: **5** (os gerais). Os 5 `test_ca34_9_*` vão para a 11b.
  - `webhook/test_spec02_canal.py`: **3** (`test_ca02_8_*`).
  - `agente/test_spec19_pendencias_central.py`: **3** (`test_ca19_9_resumo_*`, que testam o resumo desta entrega).
  - `painel/test_spec30_registro.py`: **3**, só a parte do `CENTRAL_TOKEN` mascarado no log, contra o `TokenNoLog`.

  Somam **232 portados**. Não se portam:
  - os 4 de `test_spec04_atendimento.py` sobre `CENTRAL_*`, já portados na spec 04 (`nucleo/Perfil`);
  - `atendimento/test_spec08_deploy.py::test_ca08_2_central_*`, que é do deploy (spec 18);
  - os 42 de `banco/test_spec19_migracao_0009.py` e `test_spec34_migracao_0015.py`, que testam migração Python
    (garantia 2).
- **Contagem corrigida:** a spec 10 estimou 43 testes da Central. São **449** funções `test_` nos cinco arquivos
  `agente/*central*` mais os 3 `ca02_8`. Dessas, 229 ficam nesta entrega (os outros 3 dela vêm do `test_spec30`),
  218 vão para a 11b e 2 leem o guia e não se portam.
- **Dado sintético:** `MEU_NUMERO=5500000000001`, `CENTRAL_NUMERO` vazio ou `5500000000009`, outro contato
  `5500000000077@s.whatsapp.net`, grupo `120363000000000077@g.us` e token `tok-sintetico-central-0001`. Categorias,
  valores e descrições são inventados.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01-10.
- **`scripts/paridade/paridade_central.py --parte a`**, com Python e Java no mesmo seed SQLite (cópia por lado, fora
  dos repos, recusando `memoria.db*`).
  - **Portas** 19000-19099:
    - Central falsa 19001;
    - Anthropic falsa 19002;
    - Evolution falsa 19003;
    - Python 19010 e Java 19020.
  - **Ambiente:**
    - `CENTRAL_URL=http://127.0.0.1:19001` e `CENTRAL_TOKEN=tok-sintetico-paridade-central-0001`;
    - `CENTRAL_NUMERO` vazio, e uma rodada com `5500000000001`;
    - `MEU_NUMERO=5500000000001`;
    - fuso America/Sao_Paulo;
    - segredos sintéticos.

    Recusa rodar com qualquer URL fora dessas portas.
  - **Antes de subir:**
    - compara o SHA-256 de `docs/contrato/integracao-openapi.json` nos dois repos;
    - roda o `exportar_ferramentas_central.py` e confere que o recurso do Java é igual aos 16 primeiros de
      `FERRAMENTAS_CENTRAL`.
  - **Execução:** cada `#caso` roda no Python e depois no Java. A Central falsa zera o estado entre os lados e responde
    pelo mesmo roteiro, e a Anthropic falsa usa o mesmo roteiro da spec 10 (o marcador `#caso` no texto da mensagem).
    Cada caso é uma mensagem de webhook do dono com `wa_msg_id` fixo `PAR-<caso>`, com `tool_use` `central_*` e o
    texto final.
  - **Casos:**
    - sucesso das 16 ferramentas;
    - duas escritas numa resposta;
    - campo fora da lista e valores do CA11a.10;
    - 409 `chave_reutilizada` (com o original bom e malformado) e replay;
    - os 422 com sugestões, `dados_invalidos` e `regra_negocio`;
    - 401, 403 HTML, 404 em escrita, na carteira e numa consulta da RN-97;
    - 429 seguido da retentativa com a mesma chave;
    - 500 HTML, 500 JSON, 502 e 503 lista;
    - 302;
    - 200 HTML, vazio e lista;
    - timeout (falsa dormindo 11 s) e queda da conexão, em escrita e em leitura;
    - eco do token cru, em pedaço e escapado;
    - desfazer por chave maliciosa, desfazer-último duas vezes e reentrega do webhook com o mesmo id;
    - conversa de outro contato e de grupo pedindo `central_*`;
    - carteira com números de arredondamento difícil;
    - resumo com tarefas e com `lembrarEm` com e sem fuso;
    - `_texto_e_dados` acima de 6.000.
  - **Compara:**
    - os pedidos à Central: método, caminho e query crus, `Authorization`, `Idempotency-Key`, `Content-Type`,
      `Content-Length` e bytes do corpo;
    - os `tool_result` (`content` e `is_error`) no pedido seguinte à Anthropic, byte a byte;
    - o `tools` do primeiro pedido, tirando do lado Python as 5 ferramentas da 11b, por nome;
    - os `sendText` na Evolution falsa;
    - as tabelas `mensagem`, `mensagem_enviada` e `uso`.

    A comparação é sobre o texto cru, por padrão (pendência da spec 06). Normaliza só os horários gerados.
  - Cada pedido registrado também passa pelo validador do contrato.
- **`docs/poc-medicao.md`, seção "Fatia 11a: Central, cliente, contrato e ferramentas de finanças e saúde"**, com:
  - suíte e paridade (passos e diferenças);
  - tamanho (linhas de produção sem comentário contra ~690 de lógica mais ~290 de schema do Python);
  - testes portados contra novos;
  - achados (QA, revisor, paridade);
  - divergências aceitas: surrogate em UTF-8 cru no corpo da Central, que o Python lê com `surrogatepass` e o Java
    trata como ilegível;
  - a tabela de etapas com relógio e tokens;
  - o fator por linha, comparado com a fatia 10.
