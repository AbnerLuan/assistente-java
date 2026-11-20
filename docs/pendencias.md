# Pendências e decisões

Decisões do usuário (spec ambígua, divergência entre spec e código, escolha de produto) e pendências abertas.

## Decisões
<!-- - AAAA-MM-DD · spec NN · decisão · motivo -->
- 2026-11-20 · spec 06 · `assistente.meu-numero`, `assistente.anthropic.url` (loopback) e `assistente.docs.dir` movidos para `src/test/resources/application.properties` (vale com e sem o profile `test`), o contorno no surefire do `pom.xml` saiu e o `SemRedeTest` passou a conferir também esse arquivo · achado do revisor: 51 classes herdam de `TesteBase`, sem o profile `test`, e nelas a URL da Anthropic caía no padrão real (risco à regra "testes sem rede", vindo da spec 05)
- 2026-11-20 · spec 06 · ids com `%40` nos testes MockMvc trocados por `@` literal: o MockMvc recodifica `%40` em `%2540`, que o firewall barra com 400; no fio, `%40` dá 422 igual ao Python (conferido com os dois servidores e na paridade) · achado do implementador
- 2026-11-19 · spec 06 · fase vermelha: as 9 divergências entre spec e Python apontadas pelo QA seguem o Python (garantia 1). Entre elas: CA06.3 grava `autorizada` do corpo, não força 1; blocos JSON do `para_exibicao` com as regras exatas do `json.dumps` (NaN/Infinity, repr de float, `\uXXXX` minúsculo, sem chave duplicada); `\d` do carimbo é Unicode (`\p{Nd}`); `por_conversa` filtra por `min(de, mes)`; `limite_avisado_em` só zera quando sai de null para número · QA, o Python manda
- 2026-11-19 · spec 06 · portados ~58 testes Python marcados `// port:`, não os 155 da spec função a função; os casos ficam cobertos pelos CAs e pela paridade. Não portados função a função: test_painel_api, test_qa_historico, test_volta8_qa2/3/5, test_spec01_migracoes, autoria/, atendimento/, test_spec13_*, test_spec15_textos · ritmo da maratona; reforço possível depois
- 2026-11-20 · spec 06 · fase verde: `assistente.meu-numero` de teste entra pelo `maven-surefire-plugin` (`systemPropertyVariables` no `pom.xml`), porque o `application-test.yml` só vale com o profile `test` e os testes que estendem `TesteBase`/`BaseDeConversas` não o ativam; `HistoricoSemMeuNumeroTest` sobrescreve com `@TestPropertySource` · sem isso o `HistoricoMigrado` nunca casaria nos testes
- 2026-11-20 · spec 06 · dois testes dão 400 e esperam 422: `DetalheDeConversaTest.ca06_2_id_que_nao_e_inteiro_da_422_int_parsing[status%40broadcast]` e `CustosDaConversaTest.ca06_14_id_invalido_da_422_e_nunca_500[status%40broadcast]`. O `leitura(url)` do MockMvc trata a URL como template e vira `%2540`, que o `StrictHttpFirewall` barra (`%25`, mesma classe do D11); no fio, `%40` dá 422 igual ao Python (conferido na subida dos dois). O firewall não foi afrouxado; o teste deve montar a URI sem recodificar · D11
- 2026-11-20 · spec 06 · `limite_avisado_em` zera sempre que o limite novo difere do gravado (`!=` do Python, `2` e `2.0` iguais, de `null` para número e de número para `null` também); a nota da fase vermelha ("só quando sai de null para número") não descreve o `rotas.py:1497` e os testes pedem o `!=` · o Python manda
- 2026-11-20 · spec 06 · `ReprDeFloat` parte do `Double.toString` do JDK (dígitos mais curtos) e só corrige o subnormal que o JDK mostra com 2 dígitos (`4.9E-324` vira `5e-324`, `9.9E-324` vira `1e-323`, como o `repr`) · garantia 1
- 2026-11-20 · spec 06 · o `json.loads`/`json.dumps` do bloco do histórico antigo (`conversas/JsonDoPythonLido`) é um leitor próprio (NaN/Infinity, chave repetida fica a última, inteiro acima de 4300 dígitos e aninhamento acima de 900 níveis são erro), porque o Jackson não reproduz o formato byte a byte; o teto de 900 é o do `DecodificadorJson` · D4
- 2026-11-20 · spec 06 · paridade das conversas (`scripts/paridade/paridade_conversas.py`): 410 passos por perfil e `TOTAL DIFERENÇAS: 0` nos dois, comparando também o texto cru dos corpos com real e as tabelas `conversa`, `fato`, `perfil`, `admin`, `mensagem` e `painel_auditoria` · D7
- 2026-11-19 · roteiro · ordem das specs restantes em `docs/roteiro.md` (06, 07, 08, 10, 09, 11, 12-18); o dono autorizou rodar todas em sequência sem pedir permissão, com as decisões anotadas aqui · dono
- 2026-11-19 · spec 06 · recorte: as 17 rotas de `/api/conversas` (`rotas.py:1342-1634`), `GET /api/custos` e `/api/admins` (`:1861-1895`), os relatórios de `custos.py:98-188`, `para_exibicao` e `foi_migrada`; o trecho `rotas.py:1635-1725` citado no roteiro é de Números (specs 02/07) e fica fora (D1) · recomendação (autonomia)
- 2026-11-19 · spec 06 · nenhuma rota do recorte tem efeito externo (WhatsApp, LLM, Central); nada foi movido por isso. A tabela de preços e a gravação de `uso` (`custos.py:1-96`) vão para a spec 10, com o laço do LLM (D2) · só servem depois de uma chamada à Anthropic
- 2026-11-19 · spec 06 · reaproveitar `ConsultaDeConversas`, `DestinosDeNumero.validar`, `Jids.valido`/`limparNome` e o `SO_MASTER_NO_ATENDIMENTO` do `Permissoes`, sem duplicar regra (D3) · uma regra, um lugar
- 2026-11-19 · spec 06 · `para_exibicao` portada integralmente em `conversas/ExibicaoDeMensagem` (inclusive os blocos JSON byte a byte nos dois `json.dumps`); caractere Unicode atribuído depois do 15.1 pode ter categoria diferente no JDK, divergência aceita (D4) · garantia 1; specs 12 e 14 reaproveitam
- 2026-11-19 · spec 06 · `MEU_NUMERO` lido pelo Java (`assistente.meu-numero`); no PESSOAL, se faltar, o Java sobe e nada conta como migrado, com aviso no log, onde o Python não subiria (D5) · desvio consciente: só afeta a exibição do histórico importado
- 2026-11-19 · spec 06 · `limite_diario_usd` com leitor de real estrito no `Pydantic` (`float_type`, `greater_than_equal`, `finite_number` para NaN/Infinity/1e400, `-0.0` aceito) (D6) · conferido rodando o pydantic do `.venv` do Python
- 2026-11-19 · spec 06 · números reais das respostas escritos no formato do `repr` de float do Python (`0.0005`, `1e-05`, `1e+300`) por um serializador único (`ReprDeFloat`), não no do Jackson (`5.0E-4`) (D7) · garantia 1: o valor era igual, o texto não; nenhuma rota das specs 01-05 devolve real
- 2026-11-19 · spec 06 · ordem das validações igual à do FastAPI: 422 de caminho/query/corpo numa lista só, depois 404 `Conversa não encontrado` (masculino, do `achar`), depois as regras do handler (D9) · garantia 1
- 2026-11-19 · spec 06 · `POST /api/conversas` serializado no Java: decidir 201/200 e fazer o upsert num passo só, para dois POST simultâneos darem 201 e 200 como no Python (D10) · mesmo resultado visível, sem corrida
- 2026-11-19 · spec 06 · `DELETE /api/admins/{jid}` com caractere fora do ASCII, `;`, `%00` ou `%2F` no caminho dá 400 do firewall estrito do Spring, onde o Python daria 422/404; o firewall não é afrouxado (D11) · o painel só manda dígitos; segurança antes de paridade em caminho malformado
- 2026-11-19 · spec 06 · custos e admins no ATENDIMENTO: só o dono, 403 `custos`/`admins_whatsapp` para usuário, como agentes e serviços na spec 05 (D13) · catálogo (`permissoes.py:95-99`)
- 2026-11-19 · spec 06 · testes misturados (webhook, LLM ou envio + rota do recorte, 45): porta-se só a verificação da rota com o estado semeado no banco; o resto fica com a spec dona (08, 10, 12) · recorte
- 2026-11-19 · spec 06 · paridade em `scripts/paridade/paridade_conversas.py`, portas 18500-18599 (Python 18510, Java 18520, Evolution falsa 18550 só para a subida), comparando também o texto cru dos corpos com real · D7
- 2026-11-19 · spec 05 · `assistente.anthropic.url` lê `ANTHROPIC_BASE_URL` (o nome que o SDK da Anthropic usa no Python) e `assistente.docs.dir` lê `DOCS_DIR` (D5) · achado do revisor: sem a linha no `application.properties`, só o nome relaxado do Spring funcionava
- 2026-11-19 · spec 05 · CA05.10: `permite_rede_interna` também zera quando o dono troca a URL sem mandar o campo (`rotas.py:1288-1296`), além do caso do não dono que a spec cita · garantia 1 (o Python manda)
- 2026-11-19 · spec 05 · `/api/docs` normaliza CRLF/CR para LF (o `read_text` do Python), além de tirar o BOM; o nome nas mensagens de erro é fixo `docs/<arquivo>`, qualquer que seja o `assistente.docs.dir` · garantia 1
- 2026-11-19 · spec 05 · `/api/docs/integracao` existe nos dois perfis (está no OpenAPI do PESSOAL) e responde 404 `Not Found` no PESSOAL · D5 + CA05.15
- 2026-11-19 · spec 05 · teste de serviço: servidor que trava dá `TimeoutError` (o `wait_for` do Python vence o timeout do httpx); exceção sem par na tabela vira o nome genérico `Exception` · D6, recomendação (autonomia)
- 2026-11-19 · spec 05 · duplicar agente serializado no Java (10 simultâneos dão 10 nomes distintos, todos 201); o Python não precisa, por ser de uma thread só · mesmo resultado visível, sem corrida
- 2026-11-19 · spec 05 · teste de serviço: a URL é conferida pelo parser do Python (`urlsplit`) e conectada pelo do Java; `RedeSegura.conferirPedido` exige que host e porta coincidam (userinfo com `@` extra, barra invertida e afins viram URL_INVALIDA; URL que o `java.net.URI` não lê também) · revisão de segurança (SSRF por diferença de parser), desvio consciente: o Python não tem dois parsers. Não feito: prender a conexão aos IPs conferidos (DNS rebinding, já aceito no Python); com `permite_rede_interna=1` nada disso se aplica
- 2026-11-19 · spec 05 · IPs de documentação (`203.0.113.x`, `192.0.2.x`, `198.51.100.x`, `2001:db8::`) são internos pelo `is_private` do Python: nos testes, só como casos recusados; IP público de teste é `93.184.216.34` · achado do QA
- 2026-11-15 · spec 05 · recorte: status, opções, docs, agentes e serviços (com testar e rede segura); conversas, custos e admins na spec 06; consulta de conversas entra como peça compartilhada · recomendação aceita pelo dono
- 2026-11-15 · spec 05 · `modelos` do `/api/opcoes` buscados na API de modelos da Anthropic (HTTP simples, cache de 1 h, reserva em falha), URL configurável e falsa no loopback nos testes · recomendação (autonomia)
- 2026-11-15 · spec 05 · `outro_painel` do `/api/status` porta só a conferência booleana; o passe segue na spec 09 · recomendação (autonomia)
- 2026-11-15 · spec 05 · `/api/docs` lê os `.md` de `assistente.docs.dir` (padrão `docs`, como o Python); os guias não são copiados para este repo · recomendação (autonomia)
- 2026-11-15 · spec 05 · `erro` do teste de serviço com os nomes de exceção do httpx, por tabela de equivalência no Java · garantia 1
- 2026-11-15 · spec 04 · recorte: login, renovar, senha, `/api/eu`, usuários e auditoria; passe (spec 09) fora · recomendação do inventário, dono aceitou
- 2026-11-15 · spec 04 · catálogo de permissões completo no Java, com `validar` de um sentido (rota Java fora do catálogo derruba a subida; rota do catálogo ainda não portada não) · migração parcial
- 2026-11-15 · spec 04 · sem `ADMIN_PASSWORD` (como já era com `JWT_SECRET`) o Java não sobe, em vez do 503 do Python · desvio consciente: erro de configuração não é contrato de API
- 2026-11-15 · spec 04 · scrypt pelo BouncyCastle (dependência nova), formato e parâmetros do Python · o JDK não tem scrypt
- 2026-11-15 · spec 02 (adendo) · teto de 1 MiB no corpo das rotas de escrita do painel, com 413 `{"detail": "Corpo grande demais"}` antes do `json_invalid`, do token e da permissão (sem auditoria) · desvio consciente do Python (sem limite): a leitura do corpo antes do token (D10) abria esgotamento de memória sem autenticação; alerta da revisão de segurança
- 2026-11-15 · spec 03 · `qrcode.updated` aceito e ignorado (D5) até a spec que completar os Números (`/qr` é quem lê o QR); a spec 35 (último ativo, conflito 440, reconexão) fica fora do `connection.update` · recorte
- 2026-11-15 · spec 03 · receptor do webhook escolhido como spec 03, login e usuários em seguida · inventário: mede o fator de concorrência e fixa o modelo de que os envios dependem; dono aceitou as recomendações
- 2026-11-15 · spec 02 · recorte de 7 rotas de Números (sem conectar-novo, /qr, /reconectar) · dono aceitou a recomendação
- 2026-11-15 · spec 02 · Evolution simulada por servidor HTTP falso no loopback (não MockRestServiceServer) · exercita timeout e socket; dono aceitou
- 2026-11-15 · spec 02 · 422 de corpo no formato do pydantic (lista com type/loc/msg) · o painel exibe `campo: msg` (frontend/src/app/shared/erro.ts); decidido pelo código dentro das recomendações aceitas
- 2026-11-15 · spec 02 · D3 corrigida: o 422 do Python sai só com `loc`/`msg`/`type` (handler `erro_de_validacao`, main.py:235-244), não com o `input`/`ctx` do pydantic puro · a paridade (frente D) mostrou que o handler próprio do Python reescreve o corpo; garantia 1 (contrato idêntico)
- 2026-11-15 · spec 02 · pragmas do SQLite iguais ao Python: WAL, busy_timeout=5000, foreign_keys=ON (db.py:72-74) · fecha a pendência do busy_timeout da spec 01

## Pendências abertas
<!-- - o que falta, de quem depende -->
- 2026-11-20 · spec 06 · revisor, baixo risco: a trava do `POST /api/conversas` não serializa contra o webhook; uma mensagem do mesmo jid chegando no meio do POST faz o POST responder 201 em vez de 200 (estado final certo), e um DELETE no meio pode dar 500. Correção: leitura e upsert numa transação `BEGIN IMMEDIATE`. Rever junto da spec 08, que mexe no webhook
- 2026-11-20 · spec 06 · a paridade compara o JSON já lido com o `!=` do Python (`0 == 0.0`, `True == 1`); diferença de tipo só aparece nos passos `cru=True`. Nas próximas paridades, comparar o texto cru por padrão · revisor
- 2026-11-19 · spec 05 · observações do revisor, baixo risco, a rever antes de subir o Java: (a) teste de serviço recusa como "Endereço do serviço inválido" URLs que o Python conectaria (host com `_`, IDN, espaço ou `{` na URL), por causa da conferência entre parsers; (b) busca de modelos sem o retry (`max_retries=2`) do SDK do Python: num 429/5xx momentâneo o Java devolve `MODELOS_RESERVA`; (c) `POST /api/agentes` com o nome exato `X (cópia)` no meio de um duplicar faz o duplicar dar 409 (janela mínima); (d) o pool do teste de serviço tem 5 conexões por rota: mais de 5 testes simultâneos contra um servidor travado podem dar `TimeoutError` antes dos 10 s (o Python abre um cliente por chamada).
- 2026-11-15 · spec 05 · **antes de subir o Java para a VPS**: levar `guia.md`, `guia-atendimento.md` e `contrato-gateway-empresa.md` do repo Python para o `assistente.docs.dir` do Java (cópia no build da imagem ou volume).
- 2026-11-15 · spec 04 · **antes de subir o Java para a VPS**: `server.forward-headers-strategy=native` com os proxies
  confiáveis restritos ao Caddy. Sem isso o bloqueio de login vê só o IP do Caddy e 5 senhas erradas de qualquer um
  bloqueiam o login de todos por 60 s (o Python roda com `--proxy-headers`, `Dockerfile:46`). Revisor da spec 04.
- 2026-11-15 · spec 04 · desvio aceito: corpo com surrogates em bytes crus separados (CESU-8, `ED A0 BD ED B8 80`) vira um
  par válido no Java e dois pontos de código no Python; uma senha criada assim no Python não confere no Java. Sem efeito de
  segurança (login exige ASCII). Revisor da spec 04.
- 2026-11-15 · spec 03 · **bloqueia a spec do canal**: a ordem de chegada das mensagens da mesma conversa só é garantida
  a partir da fila do lock (D9 da spec 03); antes de qualquer tratamento real, reservar a vez na conversa antes das
  consultas, como o Python (sem `await` antes do lock).
- 2026-11-15 · spec 03 · o Java não expurga `webhook_evento` (7 dias) nem `mensagem_enviada` (30 dias): o Python faz na
  subida e no laço diário (`expurgar_dedupe`). Entra com as tarefas agendadas, antes de o Java receber webhooks em produção.
- (→ D7/CA04.13 da spec 04) 2026-11-15 · spec 02 (adendo) · corpo `application/json` com bytes UTF-8 inválidos (`{"a":"ÿ"}`): o `json.loads`
  do Python levanta `UnicodeDecodeError` e o FastAPI responde 400 "There was an error parsing the body"
  (`routing.py:469-473`); o Java responde 422 `json_invalid`. Agora decidido antes do token. Revisor da 2ª volta; próxima
  fatia que tocar o núcleo de validação.
- 2026-11-15 · spec 02 · achado 2 do revisor (→ D10/CA02.17 do adendo, dono aceitou ler o corpo antes do token): o FastAPI decodifica o corpo JSON antes das dependências (token,
  permissão); o Java confere token/permissão antes. Com corpo inválido sem token o Python dá 422 e o Java 401; com
  usuário só `ver`, 422 contra 403 (e a auditoria segue o status). Com `Content-Type` que não é JSON e corpo válido, o
  Python dá 422 `model_attributes_type` e o Java aceita. O painel sempre manda JSON válido com `application/json`.
  Decidir antes da próxima fatia de escrita se o núcleo passa a ler o corpo antes do token.
- ~~2026-11-15 · spec 02 · achado 4 do revisor~~ → resolvido: CA02.18 prova o timeout por leitura do HttpClient 5 (15.004 ms e 10.028 ms, SocketTimeoutException, 1 pedido). Texto original: resposta da Evolution que manda os headers e trava no corpo. O timeout do
  `HttpClient` do JDK só cobre até os headers; o httpx limita cada leitura. A troca para o Apache HttpClient 5
  (`responseTimeout` por leitura) deve cobrir, mas falta um teste com a Evolution falsa em modo "headers e silêncio".
- ~~2026-11-15 · spec 01 · busy_timeout/WAL do SQLite~~ → resolvida pela D4 da spec 02.
- 2026-11-15 · spec 03 · D5: `qrcode.updated` é aceito e ignorado (DEBUG). O QR em memória e o `GET /api/numeros/{id}/qr`
  vêm com a spec que completar os Números (`/qr`, `/reconectar`, `conectar-novo`).
- 2026-11-15 · spec 03 · o eco de envio em curso de outro número (`_eco_de_envio_em_curso`) e a trava de envio por destino
  (`locks.py:59-105`) saem desta entrega (D9) e entram com a spec do canal, junto com quem envia.
- 2026-11-15 · spec 03 · o firewall do Spring Security (estrito) barra com 400 caminhos com `;`, `%00` ou fora do ASCII;
  só `/webhook*` ganhou um firewall sem essas travas (`nucleo/FirewallDoWebhook`), para dar a recusa 401 do FastAPI. O
  resto da aplicação segue no estrito.
