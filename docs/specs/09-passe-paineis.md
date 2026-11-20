# 09 — Passe entre painéis (`/api/auth/passe` e `/api/auth/passe/trocar`)

## Objetivo

O dono passa do painel PESSOAL para o do ATENDIMENTO, e na volta, sem digitar a senha do outro lado. O Java vai fazer
isso como o Python faz hoje:

- a instalação de origem assina um passe curto e de uso único com `PAINEL_MASTER_SECRET`. É o mesmo valor nas duas
  instalações e é diferente dos `JWT_SECRET`;
- a de destino troca o passe por uma sessão do próprio `JWT_SECRET`.

É uma fatia de segurança pura. Ela tem três exigências:

- o passe e o segredo nunca vão para log, banco (só o `jti`) nem resposta;
- os erros saem com o texto exato do Python;
- a assinatura é conferida em tempo constante.

Um passe emitido pelo Python precisa valer no Java, e o contrário também.

## Decisões

Todas as decisões abaixo foram tomadas pela recomendação, pela regra de autonomia, em 2026-11-20.

- **D1. Recorte.** Entra o trecho `C:\Git\Assistente\rotas.py:413-616`:
  - as constantes;
  - `validar_outro_painel`, `url_do_painel_valida`, `outro_painel_ligado`, `outro_perfil` e `recusar_se_desligado`;
  - `motivo_para_recusar`, `corpo_grande_demais`, `ler_corpo_limitado` e `PasseIn`;
  - `trocar_passe` e `emitir_passe`.

  Entra também `db.py:750-768` (`registrar_passe_usado` e `expurgar_passes_usados`).

  A conferência booleana (`OutroPainel.ligado`) já está portada pela D3 da spec 05. Aqui entram:
  - as mensagens da subida;
  - as duas rotas;
  - o anti-replay.

  A tabela `painel_passe_usado` já existe: é a migração 0006 do Python, que está no `schema-python.sql`. O Java não a
  cria (garantia 2). A tela `/admin/entrar#passe=` do Angular fica fora: o painel não muda e o front é servido na spec 18.
- **D2. Formato do passe**, idêntico ao do PyJWT 2.15.1 do `.venv` do Python. O JWT é HS256 compacto, em base64url
  sem `=`:
  - cabeçalho `{"alg":"HS256","typ":"JWT"}`: chaves ordenadas, porque o PyJWT usa `sort_keys`;
  - payload `{"sub":"admin","iss":<perfil daqui>,"aud":<o outro perfil>,"iat":<s>,"exp":<iat+60>,"jti":<22 chars>}`,
    nesta ordem e com separadores compactos;
  - `iat` são os segundos inteiros do `Clock` injetado (o `datetime.now(UTC).replace(microsecond=0)`);
  - `jti` são 16 bytes do `SecureRandom` em base64url sem padding (o `secrets.token_urlsafe(16)`).

  A assinatura é o HMAC-SHA256 do texto `cabeçalho.payload` com a chave `PythonTexto.strip(PAINEL_MASTER_SECRET)` em
  UTF-8. É montada à mão, como o `ServicoDeToken` da spec 01. A resposta é
  `{"url": strip(PAINEL_OUTRO_URL).rstrip('/') + "/admin/entrar#passe=" + passe}`. O passe vai no fragmento, que não
  chega ao servidor do outro lado nem ao log do Caddy.
- **D3. Decodificação** com as regras do `jwt.decode` do PyJWT 2.15.1 (`api_jws.py:_load`,
  `_decode_base64url_segment`, `_validate_headers` e `_verify_signature`; `api_jwt.py:_decode_payload`). Qualquer
  falha dá o motivo `assinatura ou formato`. As regras:
  - **Segmentos.** O texto é cortado no último `.` (assinatura) e depois no primeiro (cabeçalho e payload). Um `.` a
    mais cai no segmento do payload e reprova pelo alfabeto. Na prática, são exatamente 3 segmentos.
  - **Base64url canônico em cada segmento.** São aceitos até 2 `=` finais, e só se o tamanho for múltiplo de 4. Fora
    do alfabeto `A-Za-z0-9_-` é recusado, e também `len % 4 == 1`. O texto decodificado e recodificado tem de ser
    igual ao original, o que recusa bits finais diferentes de zero. O `Base64` do JDK não confere isso sozinho.
  - **Cabeçalho.** É lido pelo leitor `json.loads` (D16) e tem de ser um objeto. Se tiver `kid`, ele é texto. `crit`,
    se presente, é uma lista não vazia de textos, cada um igual a `b64` e presente no cabeçalho. `b64: false` recusa.
    `alg` tem de ser exatamente `"HS256"` (sem `alg`, `none`, `hs256`, `HS512` e `RS256` recusam).
  - **Assinatura.** Conferida com `MessageDigest.isEqual`, **antes** de ler o payload.
  - **Payload.** Lido pelo leitor `json.loads` (D16) e tem de ser um objeto. Vale o mesmo do Python: NaN e Infinity
    são aceitos, chave repetida fica com a última, mais de 4300 dígitos ou aninhamento fundo é erro.
  - **Texto.** Cabeçalho e payload são lidos como UTF-8 com `surrogatepass`, com BOM aparado, como no
    `json.loads(bytes)` de UTF-8.

  Divergência aceita: o `json.loads(bytes)` do Python também detecta UTF-16 e UTF-32. O Java recusa esses dois. Só um
  passe forjado de propósito com o segredo mestre seria em UTF-16, e o Java é mais restrito.
- **D4. Claims** conferidas na ordem de `motivo_para_recusar` (`rotas.py:509-541`). O primeiro motivo que falha vai
  para o log com o texto exato:

  | Ordem | Regra | Motivo no log |
  |---|---|---|
  | 1 | `iat` e `exp` inteiros de JSON. Booleano, real (`60.0`, `1e2`), texto e `null` recusam; inteiro de qualquer tamanho é aceito | `iat/exp` |
  | 2 | `sub == "admin"` | `sub` |
  | 3 | `aud` igual ao perfil daqui e `iss` igual ao outro, comparando texto exato (lista recusa) | `aud/iss` |
  | 4 | `jti` texto com `[A-Za-z0-9_-]{16,64}` inteiro (`matches()`) | `jti` |
  | 5 | `exp <= agora` recusa | `vencido` |
  | 6 | `iat > agora + 30` recusa | `iat no futuro` |
  | 7 | `0 < exp - iat <= 60`, senão recusa | `validade` |
  | 8 | o `jti` ainda não foi usado (D5) | `já usado` |

  `agora` é lido uma vez só, em segundos inteiros do `Clock`.

  Aritmética: inteiro fora de `long` dá o mesmo resultado do Python, que é sempre a recusa (passa no tipo e falha em
  5, 6 ou 7). Basta recusar como `validade` sem estourar, usando `BigInteger` ou `Math.subtractExact`. O motivo no log
  não é contrato, então a ordem só importa para os testes do log.
- **D5. Anti-replay** na tabela `painel_passe_usado(jti TEXT PRIMARY KEY, usado_em TEXT NOT NULL)`:
  - o registro é `INSERT ... ON CONFLICT(jti) DO NOTHING`, e vale se afetou uma linha;
  - é o **último** passo da conferência, então passe recusado não gasta o `jti`;
  - `usado_em` é a hora local do `Clock` em `yyyy-MM-dd'T'HH:mm:ss` (o `db.agora()`, como em
    `RepositorioDeNumeros.agora`);
  - o expurgo (`DELETE ... WHERE usado_em < agora_local - 1 dia`) roda em todo trocar com corpo válido, antes da
    conferência, inclusive quando o passe é recusado. Não roda no 404, no 429 nem no 422.

  Como o banco é o mesmo, um `jti` usado no Python vale como usado no Java e vice-versa, inclusive depois de reiniciar.
- **D6. Seção crítica.** No Python não há `await` entre a segunda conferência do bloqueio e a contagem da falha
  (`rotas.py:575-597`). No Java, este trecho roda inteiro dentro de `BloqueioDeLogin.conferirEContar(ip, null, ...)`:
  1. a segunda conferência do bloqueio;
  2. a validação do `PasseIn`;
  3. o expurgo;
  4. a conferência e o `INSERT`;
  5. a contagem da falha.

  Assim, nem 30 falhas simultâneas do mesmo IP passam de 5 conferidas, nem 10 replays simultâneos dão mais de uma
  sessão. A leitura do corpo fica fora da seção, entre as duas conferências do bloqueio, como no Python. O custo é
  serializar o trocar e a comparação do login do dono. Fica aceito: o corpo tem no máximo 4 KB e a rota é rara.
- **D7. Corpo do trocar lido à mão**, como o `ler_corpo_limitado`. A rota é `@SemSessao`, sem `@ComCorpoJson`, então
  não passa pelo teto de 1 MiB nem pelo leitor `json.loads` do `SessaoInterceptor`. A ordem é a do Python:
  1. desligado: 404 `Not Found`, sem ler o corpo e sem contar falha;
  2. bloqueado: 429;
  3. `Content-Length`, conferido no texto cru do cabeçalho contra `[0-9]{1,10}`. Se não casar, sai 422
     `[{"loc":["header","content-length"],"msg":"Content-Length inválido","type":"value_error"}]`. Acima de 4096,
     sai 422 `[{"loc":["body"],"msg":"corpo grande demais","type":"too_long"}]` sem ler;
  4. leitura limitada a 4097 bytes. Passou de 4096, sai o mesmo 422 e a leitura para ali, sem consumir o resto;
  5. bloqueado de novo: 429;
  6. a seção da D6.

  O `Content-Type` é ignorado: `text/plain`, sem tipo ou formulário são lidos como JSON, igual ao
  `model_validate_json` em bytes. Nada no caminho pode chamar `getParameter`, porque isso consumiria um corpo de
  formulário. O `POST /api/auth/passe` não lê o corpo: lixo, JSON inválido ou corpo enorme não mudam a resposta.
- **D8. JSON do trocar no formato do pydantic-core 2.46.5 (jiter)**, não no do `json.loads`. O
  `PasseIn.model_validate_json` dá mensagens próprias, conferidas no `.venv`:
  - b`""` dá `Invalid JSON: EOF while parsing a value at line 1 column 0`;
  - `nao e json` dá `Invalid JSON: expected ident at line 1 column 2`;
  - `{"passe":"a",}` dá `Invalid JSON: trailing comma at line 1 column 15`.

  Por isso entra um validador novo, `nucleo/JsonDoJiter`, que trabalha sobre os **bytes**:
  - a mensagem é `Invalid JSON: <erro> at line L column C`, com a coluna contada em bytes;
  - os erros são `EOF while parsing a value|an object|a list|a string`, `expected value`, `expected ident`,
    ``expected `:` ``, ``expected `,` or `}` ``, ``expected `,` or `]` ``, `key must be a string`, `trailing comma`,
    `trailing characters`, `invalid number`, `number out of range` (inteiro acima de 4300 dígitos), `invalid escape`,
    `unexpected end of hex escape`, `lone leading surrogate in hex escape`, `invalid unicode code point` (UTF-8
    inválido, inclusive surrogate cru `ED A0 80`), `control character (\u0000-\u001F) found while parsing a string` e
    `recursion limit exceeded` (200 níveis);
  - BOM e `\x00` dão `expected value at line 1 column 1`;
  - NaN, Infinity e `1e400` são aceitos;
  - chave repetida fica com a última: `{"passe":"a","passe":1}` dá `string_type`.

  Depois do JSON vêm os erros do modelo, com `loc` prefixado por `body` (`rotas.py:580-587`):

  | Caso | `type` | `loc` | `msg` |
  |---|---|---|---|
  | Não é objeto | `model_type` | `["body"]` | `Input should be an object` |
  | Sem `passe` | `missing` | `["body","passe"]` | `Field required` |
  | `passe` não é texto | `string_type` | `["body","passe"]` | `Input should be a valid string` |
  | `passe` vazio | `string_too_short` | `["body","passe"]` | `String should have at least 1 character` |
  | Acima de 4096 caracteres | `string_too_long` | `["body","passe"]` | `String should have at most 4096 characters` |

  O último caso é inalcançável, porque o corpo já recusa antes. Campo extra é ignorado.

  O 422 sai no formato do handler `erro_de_validacao` (`loc`, `msg`, `type`), **nunca com o `input`**.

  A tabela de casos (corpo em base64, status e corpo da resposta) é gerada uma vez pelo `.venv` do Python e fixada em
  `src/test/resources/passe/jiter-casos.json`. Tem os casos da D8, os 20 de `test_ca09_5_corpo_malformado_...` e os da
  sonda: BOM, UTF-8 inválido, surrogates, escapes, números, aninhamento, espaço e quebra de linha. Um corpo fora da
  tabela que divirja só no `msg` vai para as pendências; status, `type` e `loc` têm de bater sempre.
- **D9. Content-Length que o Tomcat recusa.** Não numérico, negativo, `²`, `0x10` ou maior que `long` recebem o 400 do
  servidor HTTP antes da aplicação. O Python sob o uvicorn também recusa na camada HTTP. A regra da aplicação (D7) é
  provada no MockMvc, onde o cabeçalho chega cru. No fio, a paridade compara só o status quando os dois servidores
  recusam antes da aplicação. Se divergirem, o caso vai para as pendências, como a D11 da spec 06: não é contrato da
  API.
- **D10. Configuração** (`validar_outro_painel`). Vale o seguinte:
  - as duas variáveis vazias depois do `strip`: o recurso fica desligado e o Java sobe;
  - qualquer outra combinação inválida: o Java **não sobe**, como o lifespan do Python, com uma das mensagens exatas de
    `rotas.py:441-463`. Cada mensagem cita a variável e nunca o valor:
    - URL sem segredo;
    - segredo sem URL;
    - segredo curto (`precisa de pelo menos 32 bytes`, em bytes UTF-8);
    - segredo igual ao `JWT_SECRET` (com ou sem `strip`);
    - URL inválida.

  A conferência a cada pedido (`outro_painel_ligado`) continua: segredo ou URL que mudem em execução para algo inválido
  dão 404 nas duas rotas e `outro_painel: false`. Isso fecha o "o passe fica para a spec 09" da D3 da spec 05.
- **D11. Sem o 503.** Com `ADMIN_PASSWORD` vazia ou `JWT_SECRET` curto, o Java já não sobe (D3 da spec 04). Os dois
  testes do 503 no trocar não se portam.
- **D12. Garantia 5 estendida.** `PAINEL_MASTER_SECRET` e o passe são segredos da garantia 5. Como defesa a mais que o
  Python (log não é contrato), o `nucleo/TokenNoLog` ganha a máscara `#passe=<valor>` → `#passe=[passe]`. Sem ela, o
  DEBUG do Spring MVC ("Writing [{url=...}]") levaria o começo do passe ao log.

  Os logs ficam com o texto do Python, no logger `assistente`:
  - recusa: WARN `Passe do outro painel recusado (<motivo>)`;
  - sucesso: INFO `Sessão aberta pelo passe do painel <perfil de origem>`.
- **D13. Auditoria** pelo mecanismo genérico da spec 04:
  - `POST /api/auth/passe` vira linha como qualquer escrita autenticada: dono com 200 ou 404, usuário com 403
    `master`;
  - 401 sem sessão não vira linha;
  - o trocar (`SEM_SESSAO`) nunca vira linha, nem com corpo inválido.
- **D14. Paridade** em `scripts/paridade/paridade_passe.py`, portas 18900-18999:
  - sobe os **dois perfis de cada lado**, para o passe cruzar entre eles;
  - os quatro processos usam o mesmo `PAINEL_MASTER_SECRET` sintético;
  - o `JWT_SECRET` é diferente por perfil e igual entre Python e Java do mesmo perfil.
- **D15. "Dois perfis no mesmo processo" nos testes Java.** Vira dois contextos Spring no mesmo JVM: PESSOAL e
  ATENDIMENTO, cada um com seu `JWT_SECRET` e seu SQLite temporário, falando pelo loopback. A configuração em execução
  (o `ligar` dos testes Python) entra por `@MockitoSpyBean Segredos` ou por um contexto por configuração, a critério do
  implementador. O tempo vem do `RelogioDeTeste`.
- **D16. Leitor `json.loads` compartilhado.** `conversas/JsonDoPythonLido.ler` passa para `nucleo/` como classe pública
  e não muda de comportamento. As specs 06 e 09 usam a mesma regra (NaN, chave repetida, 4300 dígitos, 900 níveis). Os
  testes da spec 06 continuam verdes sem mudança.

## Escopo

- `POST /api/auth/passe`: emissão (D2), na ordem do Python:
  1. token: 401;
  2. permissão: 403 `master` para usuário e 403 `trocar_senha`;
  3. desligado: 404 `Not Found`;
  4. `sub != admin`: 403 `Só o dono passa para o outro painel`. É inalcançável pelo catálogo, mas fica;
  5. 200 `{"url"}` com `Cache-Control: no-store`.
- `POST /api/auth/passe/trocar`: corpo (D7, D8), conferência (D3, D4), anti-replay (D5) e seção crítica (D6). O
  sucesso é 200 `{"token","expira_em"}`, uma sessão normal de 12 h com `sub=admin` emitida pelo `ServicoDeToken.emitir`,
  com `Cache-Control: no-store`. O 401 é `{"detail":"Passe inválido ou expirado"}`, sem `WWW-Authenticate` e sem dizer
  qual regra falhou.
- O bloqueio compartilhado com o login (spec 04, D5): todo 401 do trocar conta por IP, e o 429 `Muitas tentativas
  erradas: espere um minuto` vem com `Retry-After`.
- Validação da subida com as mensagens (D10) e o desligado em execução.
- `nucleo/JsonDoJiter` (D8), o leitor `json.loads` em `nucleo/` (D16) e a máscara do `TokenNoLog` (D12).
- `scripts/paridade/paridade_passe.py` e a seção da fatia em `docs/poc-medicao.md`.
- `docs/pendencias.md`: as decisões desta spec e o que a paridade apontar.

## Fora do escopo

- A tela `/admin/entrar` e o seletor de painel do Angular (o painel não muda), e servir o front (spec 18).
- Qualquer outra rota do login ou de usuários (spec 04, já feita) e o `/api/status` (spec 05, já tem o `outro_painel`).
- A migração 0006 e os testes dela: o schema é do Python.
- O 503 de configuração (D11).
- `server.forward-headers-strategy` para o IP real atrás do Caddy: continua a pendência da spec 04, antes de subir.
- Mudança no repo Python ou no schema.

## Arquivos e interfaces

- **`sessao/`**:
  - `PasseController` (as duas rotas);
  - `ServicoDePasse`: `emitir()`, `motivoParaRecusar(String passe)` (devolve `null` ou o motivo da D4) e o
    decodificador HS256 da D3;
  - `RepositorioDePasses`: `registrarUsado(jti)` e `expurgar()`;
  - `ModelosDeSessao` ganha a leitura do `PasseIn` (D8).
- **`painel/OutroPainel`**: ganha `validar(...)`, que lança `ErroConfiguracaoPainel` com as mensagens da D10, e o
  `outroPerfil`. A subida chama `validar` num componente que derruba o contexto, antes de qualquer escrita.
- **`nucleo/`**:
  - `JsonDoJiter` (novo, D8);
  - o leitor `json.loads`, vindo de `conversas/JsonDoPythonLido` (D16);
  - `TokenNoLog`, com a máscara `#passe=`;
  - `BloqueioDeLogin`, sem mudança de regra: a D6 usa o `conferirEContar`;
  - `CatalogoDePermissoes` já lista `POST /api/auth/passe` em `SO_MASTER` e o trocar em `SEM_SESSAO`. Só se confere.
- **Tabelas**, sem migração: `painel_passe_usado`, escrita e expurgada; `painel_auditoria`, pela spec 04.
- **Propriedades**: nenhuma nova (`assistente.painel-master-secret` e `assistente.painel-outro-url` já existem). No
  `application-test.yml`, as duas ficam vazias: o recurso começa desligado, como no `conftest.py`.
- **Testes**: `src/test/java/.../sessao/` e `.../painel/`, com `ca09_N_...` no nome e `// port: <arquivo>::<teste>`
  nos portados. Fixture `src/test/resources/passe/jiter-casos.json`.
- **Paridade**: `scripts/paridade/paridade_passe.py` e a seção nova no `scripts/paridade/README.md`.

## Critérios de aceite

- **CA09.1 Emissão.** Com o recurso ligado, no PESSOAL, `POST /api/auth/passe` com a sessão do dono responde 200:
  - corpo só `{"url"}` e `Cache-Control: no-store`;
  - `url` começa com `<PAINEL_OUTRO_URL sem barras finais>/admin/entrar#passe=`, sem query e com caminho
    `/admin/entrar` (uma ou três barras finais não duplicam);
  - o passe decodifica com o segredo mestre pelo PyJWT: cabeçalho `{"alg":"HS256","typ":"JWT"}`; claims exatamente
    `sub, iss, aud, iat, exp, jti`, nesta ordem; `sub=admin`, `iss=PESSOAL`, `aud=ATENDIMENTO`; `iat` igual ao
    `Clock`; `exp - iat = 60`; `jti` com 22 caracteres base64url que decodificam para 16 bytes;
  - não vale com nenhum `JWT_SECRET`;
  - 20 emissões dão 20 `jti` distintos e nenhuma linha em `painel_passe_usado`;
  - no ATENDIMENTO, `iss` e `aud` se invertem e a URL é a do PESSOAL;
  - `GET /api/auth/passe` dá 405 `{"detail":"Method Not Allowed"}` com `Allow: POST`.
- **CA09.2 Emissão recusada.** Os 14 cabeçalhos de `test_ca09_2_passe_sem_sessao_valida_401` dão 401 sem `passe=` na
  resposta: sem cabeçalho, vazio, `Bearer` sem token, `Basic`, vencido, segredo errado, assinado com o segredo mestre,
  `sub` estranho, sem `sub`, sem `exp`, HS512, lixo e `a.b.c`. Também dão 401:
  - `alg: none`;
  - a sessão do ATENDIMENTO no PESSOAL.

  Usuário do painel com todas as permissões recebe 403 `{"detail":"master"}`. Com o recurso desligado, o dono recebe
  404 `{"detail":"Not Found"}` e o usuário continua 403, porque a permissão vem antes. Corpo lixo ou JSON inválido no
  `POST /api/auth/passe` não muda nada (200 para o dono).
- **CA09.3 Troca.** Um passe válido para esta instalação, no trocar, responde 200:
  - corpo só `{"token","expira_em"}` e `Cache-Control: no-store`;
  - o token é do `JWT_SECRET` daqui, com `sub=admin`, `exp - iat = 12 h` e sem `jti`, `aud` nem `iss`;
  - `expira_em` coincide com o `exp`;
  - o token funciona no `/api/status` (`perfil` daqui, `outro_painel: true`);
  - o `jti` fica em `painel_passe_usado` com `usado_em` na hora local do `Clock`.

  Também valem:
  - Bearer lixo junto não atrapalha;
  - campo extra no corpo é ignorado;
  - `Content-Type: text/plain`, sem `Content-Type` ou formulário dão o mesmo resultado que `application/json`.
- **CA09.4 Uso único.** Valem estes casos:
  - o mesmo passe duas e três vezes dá 200 e depois 401 `Passe inválido ou expirado`, com uma linha só;
  - um passe emitido pela rota e trocado no outro perfil só vale uma vez;
  - com 2 e com 10 trocas simultâneas do mesmo passe (threads reais, `CountDownLatch`, `@RepeatedTest`), exatamente
    uma dá 200, `min(n-1, 5)` dão 401 e o resto 429. Fica uma linha;
  - 5 passes diferentes em paralelo dão todos 200;
  - depois de reiniciar o contexto no mesmo arquivo SQLite, o passe usado continua 401 e um novo dá 200;
  - passes com o mesmo `jti` e outra regra quebrada (`aud` errado, vencido, outro segredo) não gastam o `jti`: o
    legítimo dá 200 depois.
- **CA09.5 Passes forjados.** Os 83 casos de `_todos_os_forjados` dão 401 genérico, sem o valor recebido na resposta
  e sem linha em `painel_passe_usado`. Os casos cobrem:
  - `alg` none, `None`, `hs256`, HS384, HS512, RS256 com HMAC, RS256 com lixo, ES256 e ausente;
  - cabeçalho que não é objeto;
  - cada `JWT_SECRET`, segredo vazio, mestre com espaço, truncado ou em maiúsculas;
  - sem assinatura, 2 e 4 segmentos, payload trocado;
  - cada claim ausente;
  - `aud`/`iss` em lista, `exp`/`iat` em texto, real, booleano, `null`, `10**30` e `1e400`;
  - `sub` e `jti` de tipo errado;
  - as variações de `sub`, `aud`/`iss` e `jti` (vazio, 15, 65, 2000, `/`, `+`, `=`, `\n`, `\0`, unicode, emoji,
    SQL e espaços);
  - um ano de validade, `exp == iat`, `exp < iat`, 61 s, `iat` 1 h no futuro, zero e negativo;
  - payload lista ou texto;
  - `...`, texto qualquer, espaços, prefixo `Bearer `, espaço em volta, base64 inválido e unicode.

  O controle (o passe base dos forjados) dá 200. Também valem as regras de formato da D3:
  - bits finais diferentes de zero recusam;
  - um `=` de padding num segmento de tamanho múltiplo de 4 é aceito, como no PyJWT;
  - `crit: ["b64"]` com `b64: true` é aceito; `b64: false` recusa;
  - `kid` numérico recusa;
  - claim extra com NaN no payload é aceita;
  - chave repetida fica com a última.

  Para cada regra há um caso que passa e um que recusa.
- **CA09.6 Relógio e validade**, com o `RelogioDeTeste`:
  - idade 0, 1 e 59 s dão 200; 60, 61 e 3600 s dão 401;
  - `iat` adiantado 1, 29 e 30 s dá 200; 31 e 90 s dão 401;
  - validade 1 e 60 s dá 200; 61, 0 e -1 s dão 401;
  - o mesmo passe recusado 61 s depois não gasta o `jti` e vale de novo ao voltar o relógio.

  Cada recusa vai para o log com o motivo da D4, um caso por motivo.
- **CA09.7 Sessão não é passe, e passe não é sessão.** Como passe, dão 401:
  - o Bearer do próprio painel, o do outro lado, o token do login e o token do próprio trocar;
  - um passe com claims certas assinado com o `JWT_SECRET` (inclusive com `exp`).

  Um passe válido usado como Bearer em `/api/status`, `POST /api/auth/passe`, `/api/agentes` e `/api/conversas` dá
  401 e não gasta o `jti`: a troca depois dá 200. Os tokens de usuário assinados com o `PAINEL_MASTER_SECRET`, com o
  recurso ligado, dão 401 em `/api/numeros` e `/api/eu`.
- **CA09.8 Corpo** (D7, D8, D9):
  - corpo de 4097 bytes, 64 KB e 10 MB dá 422 `too_long` com resposta abaixo de 2000 bytes e sem o conteúdo;
  - 10 MB chunked também dá 422 `too_long`;
  - corpo em 12 pedaços acima do limite dá 422, e a leitura para antes do fim (sobram bytes no fluxo);
  - `Content-Length` com `²`, `¹²³`, 5000 dígitos, `-1`, `1e3`, ` 10`, `0x10` e vazio dá, no MockMvc, 401, 413 ou 422
    e nunca 500. O texto exato do 422 `Content-Length inválido` é conferido;
  - os 20 corpos de `test_ca09_5_corpo_malformado_...` dão 401 ou 422, nunca 500;
  - cada linha de `jiter-casos.json` dá o status e o corpo idênticos ao Python;
  - um passe válido dentro de corpo de tipo errado ou JSON quebrado nunca volta na resposta, nem só a assinatura, e
    continua válido depois;
  - passe com 3000 `A` no fim dá 401;
  - passes de 4000, 4084, 4085, 4096 e 4097 caracteres dão 401 ou 422.
- **CA09.9 Bloqueio** (spec 04, D5; D6 e D7):
  - a 6ª tentativa no minuto, do mesmo IP, dá 429 com `Retry-After >= 1`, e o login do dono com a senha certa também
    dá 429;
  - bloqueado, um passe válido dá 429 e não é gasto (200 depois de liberar);
  - 3 senhas erradas mais 2 passes ruins bloqueiam;
  - cada tipo de recusa conta: replay, vencido, forjado e `aud`;
  - bloqueado, um corpo de 10 MB dá 429 sem ser lido;
  - 20 falhas de 20 IPs bloqueiam um 21º IP;
  - 30 inválidos simultâneos do mesmo IP, inclusive com o corpo chegando depois dos cabeçalhos, dão no máximo 5
    respostas 401, e um passe válido logo depois dá 429;
  - em série com corpo atrasado, dá `[401]*5 + [429]*2`;
  - 10 sucessos seguidos não deixam falha contada.
- **CA09.10 Subida.** Os 20 casos de `test_ca09_7_subida_falha_e_cita_a_variavel_nunca_o_valor` impedem a subida do
  contexto. A mensagem da exceção é a do Python, cita a variável indicada e não contém o valor do segredo, da URL nem
  do `JWT_SECRET`, também no log capturado. O banco fica intacto: nenhuma linha nova em tabela alguma. Sobem e ficam
  ligados:
  - os 6 casos válidos de `test_ca09_7_configuracoes_validas_sobem`, inclusive `ç`×16 (32 bytes);
  - as duas vazias (desligado).

  `ç`×15 + `x` (31 bytes) falha citando `PAINEL_MASTER_SECRET`.
- **CA09.11 Desligado em execução.** Com o recurso desligado:
  - `/api/status` traz `outro_painel: false` e nada de URL nem `PAINEL`;
  - as duas rotas dão 404, inclusive para um passe que seria válido e para um corpo de 10 MB, sem ler nem contar
    falha: 10 trocas com 404 e o login do dono continua 200;
  - nenhuma linha nova em `painel_passe_usado`.

  As 5 configurações de `test_ca09_8_config_invalida_em_execucao_vira_desligado`, aplicadas em execução, dão
  `outro_painel: false` e 404 nas duas rotas. Ligado, `/api/status` traz `true` sem a URL. O profile `test` começa
  desligado.
- **CA09.12 Nada vaza** (garantia 5, D12). Há uma varredura em toda classe de teste desta spec:
  - roda no fim de cada teste, com o log em DEBUG em todos os loggers (inclusive `org.springframework.web`), por
    `OutputCaptureExtension`;
  - procura o `PAINEL_MASTER_SECRET`, cada passe criado ou recebido, a assinatura e o payload sozinhos (quando têm 16
    ou mais caracteres);
  - não os encontra no log nem no despejo do SQLite (`.dump` de todas as tabelas).

  Também valem:
  - nenhuma resposta de erro traz o passe, a assinatura ou o segredo;
  - o fluxo completo PESSOAL → ATENDIMENTO deixa só o `jti` no banco; `painel_passe_usado` tem só as colunas `jti` e
    `usado_em`;
  - a recusa aparece no log com `recusado` e o motivo;
  - `TokenNoLog.mascarar("...#passe=abc.def.ghi ...")` devolve `#passe=[passe]`.
- **CA09.13 Expurgo** (D5):
  - um `jti` gravado há 1 dia e 1 min some no próximo trocar com corpo válido, mesmo recusado; um de 23 h fica;
  - pelo `RelogioDeTeste`, com 23h59 não expurga, com 24h01 expurga um;
  - um `jti` recente sobrevive ao expurgo e continua recusado;
  - `registrarUsado` devolve `true`, depois `false` para o mesmo `jti`, e `true` para outro;
  - o 422 e o 429 não expurgam.
- **CA09.14 Dois perfis** (D15):
  - o passe que o PESSOAL emite vale no ATENDIMENTO e é recusado no próprio PESSOAL;
  - a sessão nova é do `JWT_SECRET` do ATENDIMENTO, não vale no PESSOAL, e o `/api/status` dela diz `ATENDIMENTO`;
  - o Bearer do PESSOAL dá 401 no ATENDIMENTO;
  - a volta (ATENDIMENTO → PESSOAL) é simétrica;
  - com segredo mestre diferente nos dois lados, dá 401;
  - com o destino desligado, dá 404 sem o passe na resposta.
- **CA09.15 Contrato e catálogo.** Parâmetros, corpo, `maxLength`/`minLength` do `PasseIn` e respostas das duas rotas
  batem com `docs/contrato/openapi-python-{pessoal,atendimento}.json`. `POST /api/auth/passe` está em `SO_MASTER` e o
  trocar em `SEM_SESSAO`, e a subida valida o catálogo. A auditoria segue a D13: dono 200/404 e usuário 403 viram
  linha; 401 e trocar com qualquer corpo, inclusive `{x`, não viram.
- **CA09.16 Paridade.** `paridade_passe.py` termina com `TOTAL DIFERENÇAS: 0` e com o cruzamento Python ↔ Java aceito
  nos quatro sentidos (seção Verificação).

## Testes exigidos

- **Integração** por MockMvc (`TesteDeIntegracao`, profile `test`), com SQLite temporário, `RelogioDeTeste` e o
  recurso ligado por teste (D15). Cobre CA09.1 a CA09.13 e CA09.15.
- **CA09.14 e o reinício do CA09.4**: dois contextos (ou dois em sequência no mesmo arquivo) no mesmo JVM, só
  loopback.
- **Concorrência real** (`CountDownLatch`, `@RepeatedTest(20)`) em CA09.4 (replay simultâneo) e CA09.9 (30 falhas e
  corpo atrasado). O corpo atrasado é um `InputStream` que espera antes de entregar, num servidor de verdade em porta
  aleatória do loopback.
- **Unitários**:
  - `JsonDoJiter`, com a tabela `jiter-casos.json` mais um fuzz de ida e volta que nunca lança fora do erro esperado;
  - o decodificador da D3, com cada regra de base64, cabeçalho e payload;
  - `motivoParaRecusar`, um caso por motivo e na ordem;
  - `OutroPainel.validar`, com as mensagens;
  - `TokenNoLog`, com `#passe=`.
- **CA09.10**: subida do contexto com cada configuração (`ApplicationContextRunner` ou `SpringApplicationBuilder`),
  conferindo a mensagem da causa e o banco intacto.
- **CA09.15** lendo o OpenAPI e o catálogo, como as specs 04 a 06.
- **Portados de `C:\Git\Assistente\tests\`** (contagem por função `test_`; entre parênteses, os casos com o
  `parametrize` expandido):
  - `painel/test_spec09_passe.py`: **59 de 61** (221 de 223 casos). Ficam fora `test_ca09_3_trocar_com_admin_password_vazia_503`
    e `test_ca09_3_trocar_com_jwt_secret_curto_503` (D11). Dois são adaptados:
    - `test_ca09_8_conftest_comeca_desligado` vira "o profile `test` começa desligado";
    - `test_ca09_7_lifespan_chama_a_validacao_antes_do_bootstrap` vira "a subida falha antes de qualquer escrita no
      banco".
  - `painel/test_qa_spec09_passe.py`: **4** (11 casos). O `Content-Length` estranho é provado no MockMvc (D9).
  - `painel/test_spec13_permissoes.py`: **1** (`test_ca13_4_passe_continua_so_do_master_com_o_recurso_ligado`).
  - `painel/test_spec13_usuarios.py`: **2 complementos**:
    - em `test_tokens_forjados`, os dois tokens assinados com `PAINEL_MASTER_SECRET` com o recurso ligado;
    - em `test_volta1_corpo_nao_json_em_rota_fora_da_api_nao_vira_linha`, o trocar.
  - `banco/test_relogio.py`: **1** (`test_expurgo_do_passe_usado_segue_o_relogio`). Fica fora
    `test_monkeypatch_antigo_de_db_agora_vale_por_cima_da_fixture`, que testa um mecanismo do pytest.
  - `banco/test_spec09_migracao_0006.py`: **0 de 8** (9 casos). A migração é do Python e o Java não cria tabela
    (garantia 2). O schema dela já está no `schema-python.sql`.

  Somam **65 portados diretos + 2 complementos**, de 78 funções que tocam o passe.
- **Dado sintético**:
  - segredo mestre `segredo-mestre-dos-dois-paineis-com-mais-de-32-bytes`;
  - URLs `https://atendimento.exemplo.invalid` e `https://painel.exemplo.invalid`;
  - `JWT_SECRET` de teste diferentes por perfil;
  - `jti` `jtiTeste<NN>`;
  - IPs `10.0.0.x` e `127.0.x.y`;
  - nenhum dado real.

## Verificação ponta a ponta

- `python scripts/suite.py tudo` verde, sem regressão nas specs 01 a 08 e 10. Os testes da spec 06 que usam o leitor
  `json.loads` (D16) não mudam.
- **`scripts/paridade/paridade_passe.py`**, com o Python do `.venv` do repo Python, termina com
  `TOTAL DIFERENÇAS: 0`. Uso: `paridade_passe.py <db> comparar [--so-python] [--jar] [--detalhes]`. O `<db>` é um
  arquivo novo fora dos dois repos, e o script recusa `memoria.db*`.
  - **Portas reservadas 18900-18999**, e no fim nada fica escutando nelas:

    | Porta | Uso |
    |---|---|
    | 18910 | Python PESSOAL |
    | 18911 | Python ATENDIMENTO |
    | 18920 | Java PESSOAL |
    | 18921 | Java ATENDIMENTO |
    | 18930-18931 | subidas com configuração inválida (Python, Java) |

    Não há Evolution: `EVOLUTION_URL=http://127.0.0.1:9`, como no `paridade_sessao.py`.
  - **Ambiente**: o sintético do `paridade_sessao.py` (importado), sem `.env`, mais:
    - `PAINEL_MASTER_SECRET=segredo-mestre-sintetico-da-paridade-0123456789abcdef` nos quatro processos;
    - `JWT_SECRET` do PESSOAL `smoke-jwt-secret-0123456789abcdef0123456789abcdef` e do ATENDIMENTO
      `smoke-jwt-secret-atendimento-0123456789abcdef0123`;
    - `PAINEL_OUTRO_URL` `https://atendimento.paridade.invalid` no PESSOAL e `https://pessoal.paridade.invalid` no
      ATENDIMENTO, iguais nos dois lados e nunca acessadas.
  - **Fase A, a mesma sequência no par Python e no par Java**, cada processo no seu banco migrado pelo Python. Cada
    passo usa um IP próprio (`127.x.y.z`):
    - emitir no PESSOAL e trocar no ATENDIMENTO, e o contrário;
    - replay;
    - o próprio perfil recusa;
    - 401 sem token e com os cabeçalhos do CA09.2;
    - usuário 403;
    - GET 405;
    - os 83 forjados, gerados pelo script com o segredo mestre e o relógio do momento;
    - os casos de relógio (idade 59/60/61, futuro 30/31, validade 60/61);
    - a tabela `jiter-casos.json`;
    - 4096 e 4097 bytes, 10 MB chunked e `Content-Length` estranhos (D9);
    - campo extra, `text/plain` e sem tipo;
    - sessão como passe e passe como Bearer.
  - **Fase B, cruzado**: Python PESSOAL → Java ATENDIMENTO, Java PESSOAL → Python ATENDIMENTO, Python ATENDIMENTO →
    Java PESSOAL e Java ATENDIMENTO → Python PESSOAL. Os quatro dão 200 com sessão válida no destino. Isso prova que o
    formato da D2 é o mesmo dos dois lados.
  - **Fase C, anti-replay compartilhado**: Python ATENDIMENTO e Java ATENDIMENTO no **mesmo** SQLite. Um passe trocado
    num é 401 no outro, nos dois sentidos, e fica uma linha.
  - **Fase D, bloqueio**, com servidores novos e o mesmo IP:
    - 5 recusas e depois 429 com `Retry-After`;
    - login certo dá 429;
    - 10 MB bloqueado dá 429;
    - 20 IPs bloqueiam o 21º.
  - **Fase E, configuração**:
    - desligado: 404 nas duas rotas, `outro_painel: false`, 10 trocas que não bloqueiam o login;
    - os 20 casos inválidos do CA09.10: os dois processos saem sem subir, a saída cita a variável e nunca contém o
      valor.
  - **Comparação**:
    - status e corpo;
    - cabeçalhos `Cache-Control` (exatamente `no-store`), `Retry-After` (faixa `1..61`), `Allow`,
      `WWW-Authenticate` e `Content-Type`;
    - o passe emitido, decodificado: cabeçalho e claims na ordem, `sub`/`iss`/`aud`, `exp - iat`, formato do `jti` e
      prefixo da `url`;
    - o token do trocar, normalizado como no `paridade_sessao.py`;
    - `painel_passe_usado` (quantidade, formato do `jti`, `usado_em` vira `<ts>`) e `painel_auditoria`.

    Recusa na camada HTTP (D9) compara só o status. `--detalhes` imprime o passe mascarado (`#passe=[passe]`), e o
    script nunca grava passe em arquivo.
- **`docs/poc-medicao.md`** ganha a seção **"Fatia 09: passe entre painéis"**, no formato da fatia 05:
  - suíte (execuções e falhas);
  - paridade (passos por fase e perfil, diferenças, os quatro sentidos do cruzamento);
  - tamanho: linhas Java de produção contra as **~165 do Python** (`rotas.py:413-616` e `db.py:750-768`, linhas não
    vazias e sem comentário, das quais ~47 de validação já portadas como booleano na spec 05);
  - portados (65 + 2 complementos, com a lista) e novos;
  - achados do QA, do revisor e da paridade, em especial o jiter (D8) e o base64 canônico do PyJWT (D3);
  - tabela de tempo e tokens por etapa;
  - custo por linha comparado às fatias 04, 05 e 06.

  O esperado é perto de 1× da fatia 05 e um tamanho de ~3,5×, porque esta fatia porta pedaços de biblioteca (PyJWT e
  jiter) byte a byte, que pesam mais que o CRUD. O fator observado vai para a seção.
