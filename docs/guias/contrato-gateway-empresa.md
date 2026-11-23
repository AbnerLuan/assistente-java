# Contrato do gateway de IA da empresa (v2, assíncrono)

Versão 2, **proposta** em 2026-10-19 para revisão da empresa. Parte da documentação do gateway que a
empresa mandou (autenticação, `/integracao` e a cifra AES-GCM) e acrescenta o que falta para o bot
operar: o **retorno da IA por callback**, o **histórico** da conversa e a **idempotência**. Desde
2026-10-20 tem uma segunda ação, `RECEBER_COMANDO_COLABORADOR` (seção 12): o colaborador pede uma
tarefa pelo WhatsApp e a IA da empresa a cria. Substitui,
para esta integração, o contrato síncrono v1 (`docs/contrato-llm-empresa.md`), que continua valendo
para quem usa o endpoint `POST /v1/responder`.

Os exemplos são sintéticos: nenhum número, nome, token ou chave é real.

## 1. Visão geral

```
Cliente ──WhatsApp──> Bot ──(1) POST /auth────────────────> Gateway da empresa
                       │  ──(2) POST /integracao (cifrado)─> recebe o pedido e responde "recebi"
                       │  <──── {mensagemId, status} ─────
                       │                                     a IA da empresa processa
                       │  <──(3) POST {URL_DE_RETORNO} ───── resultado cifrado (responder,
                       │  ──── 200 {"ok": true} ─────────>   nao_responder, transferir ou falha)
Cliente <──WhatsApp── Bot  envia a resposta (só o bot fala com o cliente)
```

- **Quem fala com o cliente é sempre o bot.** A empresa decide o que responder; o bot envia, sob as
  regras dele (seção 8).
- **Pré-requisito de rede:** a empresa libera o IP de saída da VPS do bot (`76.13.237.79`) no gateway,
  em UAT e em produção.

| Ambiente | Base (`{base}`) |
|---|---|
| UAT | `https://api.uat.coop.sicredi.com.br/api/v1/external/otze-integracaogateway-api` |
| Produção | `https://api.coop.sicredi.com.br/api/v1/external/otze-integracaogateway-api` |

## 2. Autenticação do bot no gateway

```
POST {base}/auth
x-client-id: <client id>
x-client-secret: <client secret>
```

Resposta `200`: `{"token": "<token>", "segundosParaExpiracao": 300}`.

- O bot manda o token em `Authorization: Bearer <token>` no `POST /integracao`.
- O bot guarda o token e renova **antes de vencer** (a 60 s do fim, ou a 20% da validade se ela for
  menor que 5 min), e também ao receber `401`. Um login por vez, nunca um por mensagem.
- Client id, client secret e chave AES de **cada ambiente** são entregues por canal seguro, fora do
  e-mail e do chat (seção 10).

## 3. Cifra (vale para os três corpos: pedido, recibo e retorno)

Todo corpo é `{"payload": "<Base64>"}`, com `Content-Type: application/json`.

| Item | Regra |
|---|---|
| Algoritmo | AES-256-GCM. |
| Chave | 32 bytes, entregue em Base64. Uma por ambiente. |
| IV (nonce) | 12 bytes **aleatórios por mensagem**, gerados por quem cifra. Nunca reaproveitado. |
| Tag | 16 bytes (128 bits). |
| AAD | Nenhum. |
| `payload` | Base64 padrão (RFC 4648, com `=`) de **IV ‖ texto cifrado ‖ tag**, o formato do JCA (`Cipher.getInstance("AES/GCM/NoPadding")` com o IV na frente). |
| Texto claro | JSON em UTF-8. |

Quem recebe um `payload` que não decifra (tag inválida, Base64 inválido, menos de 28 bytes) ou que
não é JSON descarta o corpo inteiro. A tag GCM autentica o conteúdo: só quem tem a chave produz um
`payload` válido.

### Vetor de teste (sintético)

Para conferir a implementação dos dois lados. A chave (bytes 0 a 31) e o IV (bytes 0 a 11) são
**fixos só neste exemplo**: em uso real o IV é aleatório a cada mensagem e a chave é a do ambiente.

| Item | Valor |
|---|---|
| Chave (Base64) | `AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8=` |
| IV (hex) | `000102030405060708090a0b` |
| Texto claro (UTF-8) | `{"idPedido":"00000000-0000-4000-8000-000000000001","mensagemId":"exemplo","status":"ENVIADA_IA"}` |
| `payload` | `AAECAwQFBgcICQoLPCC/f5WApnLpLrWxk9lIXbPmtwTAVm9MCFfIsS1ZMJ85IJ7MgvEiqESUT924txgI33tMrzezzale8E90UYfX1NJZvh++oUoOPniIHZvuep1LqPNAMy0FIby535MxsZvw+0mQP9HxgBw4RV2rBhaajA==` |

Cifrar o texto claro com essa chave e esse IV dá exatamente esse `payload`; decifrar o `payload` dá o
texto claro. Os 12 primeiros bytes do `payload` decodificado são o IV, e os 16 últimos são a tag.

## 4. Envio do pedido: `POST {base}/integracao`

```
POST {base}/integracao
Authorization: Bearer <token>
Content-Type: application/json

{"payload": "<Base64 do JSON abaixo, cifrado>"}
```

JSON decifrado (exemplo sintético):

```json
{
  "versao": 2,
  "acao": "RECEBER_MENSAGEM_WHATSAPP",
  "idPedido": "3f6c2a9e-8d1b-4c3e-9a57-2b1f0e6d4c11",
  "modo": "real",
  "enviadoEm": "2026-10-19T14:32:05-03:00",
  "conversaId": "c-1287",
  "numeroColaborador": "5542999990001",
  "nomeColaborador": "João",
  "numeroRemetente": "5542988887777",
  "nome": "Maria Silva",
  "mensagem": "Oi, quero saber o status do meu pedido\né o pedido que fiz semana passada",
  "dentroDoHorario": false,
  "fuso": "America/Sao_Paulo",
  "historico": [
    {"id": "m-50190", "autor": "atendente", "tipo": "texto", "texto": "Bom dia! Em que posso ajudar?",
     "enviadaEm": "2026-10-19T09:10:00-03:00"},
    {"id": "m-50211", "autor": "cliente", "tipo": "texto", "texto": "Oi, quero saber o status do meu pedido",
     "enviadaEm": "2026-10-19T14:30:41-03:00"},
    {"id": "m-50212", "autor": "cliente", "tipo": "audio", "texto": "é o pedido que fiz semana passada",
     "enviadaEm": "2026-10-19T14:31:02-03:00"}
  ],
  "novasAPartirDe": "m-50211"
}
```

| Campo | Regra |
|---|---|
| `versao` | `2`. Muda só se algo incompatível mudar. |
| `acao` | `RECEBER_MENSAGEM_WHATSAPP` (mensagem de cliente, esta seção) ou `RECEBER_COMANDO_COLABORADOR` (pedido de tarefa do colaborador, seção 12). |
| `idPedido` | UUID gerado pelo bot, **único por pedido**. Chave de idempotência (seção 7) e de ligação com o retorno. |
| `modo` | `real`: o bot envia a resposta ao cliente. `sombra`: o bot só mostra a resposta no painel, **nunca** envia. A empresa pode tratar os dois igual; o campo separa métricas. |
| `enviadoEm` | ISO-8601 com fuso. |
| `conversaId` | Identificador estável da conversa (um cliente falando com um celular corporativo). O mesmo cliente com dois colaboradores = duas conversas. |
| `numeroColaborador` | O celular corporativo que recebeu a mensagem (antes `numeroDestinatario`). Só dígitos, com DDI e DDD: `55` + DDD + número. Celular sempre com o nono dígito (13 dígitos); fixo com 12. |
| `nomeColaborador` | Apelido do celular no painel do bot. Pode faltar. |
| `numeroRemetente` | O cliente. Só dígitos, com DDI e DDD. Celular sempre com o nono dígito (13 dígitos, o bot completa o jid antigo de 12); fixo com 12. É o dado para buscar o cliente na base da empresa. |
| `nome` | Nome do cliente no WhatsApp. Pode faltar; **não serve para validar identidade**. |
| `mensagem` | Os textos das mensagens novas do cliente (a partir de `novasAPartirDe`), na ordem, separados por quebra de linha. Atalho para quem não usa o histórico. |
| `dentroDoHorario`, `fuso` | Se o pedido acontece no horário comercial configurado para o celular, e o fuso dele. |
| `historico` | As mensagens recentes da conversa, da mais antiga para a mais nova: até **30 mensagens ou 24 horas**, o que vier primeiro (as que pedem resposta vão sempre). Termina sempre numa mensagem do cliente. |
| `historico[].autor` | `cliente`, `atendente` (o colaborador, pelo celular) ou `ia` (tudo o que o bot enviou, inclusive mensagens de transferência). |
| `historico[].tipo` | `texto`; `audio` (o `texto` é a transcrição automática, ou vazio); `imagem` (o `texto` é a legenda, ou vazio); `midia` (documento, vídeo, figurinha, localização, contato: a legenda, ou vazio). O conteúdo de imagens e arquivos não é enviado. |
| `novasAPartirDe` | Id da primeira mensagem do cliente ainda sem resposta. Mensagens seguidas do cliente viram um pedido só. |

O campo `jid` da documentação da empresa **deixa de ir**: é um identificador interno do WhatsApp
(pode nem ter o telefone) e `conversaId` + `numeroRemetente` o substituem.

### Recibo (resposta `200` do `/integracao`)

`{"payload": "<Base64>"}`, que decifrado dá:

```json
{"idPedido": "3f6c2a9e-8d1b-4c3e-9a57-2b1f0e6d4c11", "mensagemId": "a1b2c3", "status": "ENVIADA_IA"}
```

| `status` | Significado | O que o bot faz |
|---|---|---|
| `ENVIADA_IA` | Pedido aceito e entregue à IA. | Espera o retorno (seção 5) até o prazo. |
| `AGUARDANDO_AUTENTICACAO` | Controle da empresa: o cliente ainda vai se autenticar (desde 2026-10-28; confirmado pela empresa em 2026-11-01). | Igual a `ENVIADA_IA`. |
| `AUTENTICADO` | Controle da empresa: o cliente já se autenticou (desde 2026-10-28; confirmado pela empresa em 2026-11-01). | Igual a `ENVIADA_IA`. |
| `RECEBIDA` | Controle da empresa (desde 2026-10-28; confirmado pela empresa em 2026-11-01). | Igual a `ENVIADA_IA`. |
| `ENVIADA` | Controle da empresa (desde 2026-10-28; confirmado pela empresa em 2026-11-01). | Igual a `ENVIADA_IA`. No retorno, vale como `CONCLUIDO`. |
| `FALHA_ENVIO` | Controle da empresa (desde 2026-10-28; confirmado pela empresa em 2026-11-01). | Igual a `FALHA_IA`, no recibo e no retorno. |
| `NAO_ASSOCIADO` | O colaborador ou o cliente não está associado do lado da empresa. | Não responde nada; a conversa passa para o colaborador, com aviso à equipe. Não é falha. |
| `FALHA_CADASTRO` | Problema de cadastro do lado da empresa. | Igual a `NAO_ASSOCIADO`. |
| `FALHA_IA` | A IA não pôde processar. | Conta como falha: nada é enviado; duas falhas seguidas na conversa passam para o colaborador, com a mensagem de transferência ao cliente. |

- `mensagemId` é o id da empresa: o bot guarda e mostra no painel, para cruzar logs.
- `idPedido` no recibo é **pedido à empresa** (hoje o recibo só tem `mensagemId` e `status`). Se vier,
  precisa ser o mesmo do pedido; se não vier, o bot aceita.
- Outro `status`, ou recibo que não decifra, conta como falha.

## 5. Retorno da IA (callback): `POST {URL_DE_RETORNO}`

Quando a IA termina, o gateway chama o bot:

```
POST https://<DOMINIO_DO_BOT>/gateway/retorno
Authorization: Bearer <TOKEN_DE_RETORNO>
Content-Type: application/json

{"payload": "<Base64 do JSON abaixo, cifrado com a mesma chave>"}
```

- A URL é fixa e não leva segredo: a aba **Integração** do painel a mostra inteira. O token de
  retorno vai no cabeçalho `Authorization: Bearer <token>`, o mesmo esquema do `/integracao`, e nunca
  no caminho nem na query (o caminho aparece em access logs e proxies; o cabeçalho, não). O token é
  entregue à empresa pelo dono, por canal seguro: um segredo de 32+ caracteres (`A-Z`, `a-z`, `0-9`,
  `_` e `-`), distinto do client secret, que pode ser trocado a qualquer momento (o dono avisa antes).
  O painel nunca mostra o token.
- O esquema `Bearer` não diferencia maiúsculas; o token, sim. Um único cabeçalho `Authorization`,
  com um espaço entre o esquema e o token.
- **Dois fatores:** o token no cabeçalho (sem ele, ou errado: `401`) e a cifra (sem a chave, o
  `payload` não decifra e é descartado).

JSON decifrado, um formato por desfecho:

**Responder** (de 1 a 3 mensagens)

```json
{
  "versao": 2,
  "idPedido": "3f6c2a9e-8d1b-4c3e-9a57-2b1f0e6d4c11",
  "mensagemId": "a1b2c3",
  "status": "CONCLUIDO",
  "acao": "responder",
  "mensagens": ["Olá, Maria! Para consultar seu pedido, preciso confirmar alguns dados.",
                "Pode me dizer os 3 primeiros dígitos do seu CPF?"]
}
```

**Não responder**

```json
{"versao": 2, "idPedido": "3f6c2a9e-8d1b-4c3e-9a57-2b1f0e6d4c11", "mensagemId": "a1b2c3",
 "status": "CONCLUIDO", "acao": "nao_responder", "motivo": "pedido de dado sensível sem validação"}
```

**Transferir para o colaborador**

```json
{"versao": 2, "idPedido": "3f6c2a9e-8d1b-4c3e-9a57-2b1f0e6d4c11", "mensagemId": "a1b2c3",
 "status": "CONCLUIDO", "acao": "transferir", "motivo": "cliente quer cancelar",
 "mensagemCliente": "Vou verificar os detalhes com atenção e já te retorno."}
```

> Recomendação (spec 43): use no endpoint da empresa a mesma linha do exemplo acima em `mensagemCliente`. Ela não deve falar em atendente, transferência, outra pessoa nem IA: só que o pedido será verificado e o retorno vem em seguida.

**Falha da IA**

```json
{"versao": 2, "idPedido": "3f6c2a9e-8d1b-4c3e-9a57-2b1f0e6d4c11", "mensagemId": "a1b2c3",
 "status": "FALHA_IA", "motivo": "modelo indisponível"}
```

| Campo | Regra |
|---|---|
| `idPedido` | Obrigatório: o do pedido. É ele que liga o retorno ao pedido e à conversa. |
| `mensagemId` | O mesmo do recibo. Se o bot já tiver o recibo e os dois não baterem, o retorno é descartado. |
| `status` | `CONCLUIDO` (com `acao`) ou `FALHA_IA`. |
| `acao` | `responder`, `nao_responder` ou `transferir`. Outro valor conta como falha. |
| `mensagens` | Só em `responder`: de 1 a 3 textos, até 10.000 caracteres cada, enviados em sequência. Texto puro com a formatação do WhatsApp (`*negrito*`, `_itálico_`). |
| `motivo` | Em `nao_responder`, `transferir` e `FALHA_IA`. Até 200 caracteres. **Uso interno**: aparece no painel e no aviso à equipe, nunca vai ao cliente. |
| `mensagemCliente` | Opcional, só em `transferir` (é o `mensagem_cliente` da v1). Se faltar, ou passar de 10.000 caracteres, o bot usa a mensagem de transferência configurada no painel. |
| `conversaId`, `numeroRemetente`, `numeroColaborador`, `numeroComandos`, `jid` | Opcionais. **O destino da resposta é sempre o do pedido** (o bot guarda conversa, celular e cliente pelo `idPedido`); esses campos nunca o mudam. Se vierem e não forem os do pedido, o retorno é recusado e nada é enviado. |

### Resposta do bot ao retorno

- Sem o cabeçalho `Authorization`, com outro esquema ou com o token errado: `401`, sem corpo útil (o
  corpo nem é lido). O caminho antigo, com o token (`/gateway/retorno/<token>`), não existe: `404`.
- Token certo: **sempre `200 {"ok": true}`**, em menos de 1 segundo, mesmo quando o retorno é
  descartado (cifra inválida, pedido desconhecido, repetido, atrasado ou fora do contrato). O bot não
  envia WhatsApp dentro dessa requisição. O motivo do descarte fica no log e na tela de integração do
  painel do bot (sem o conteúdo).
- Corpo acima de 64 KiB é descartado.

## 6. Prazos

| Etapa | Prazo |
|---|---|
| `POST /auth` | 15 s. |
| `POST /integracao` (até o recibo) | 30 s. |
| Pedido inteiro, do início até o retorno | **5 minutos**. Passou disso, o bot conta como falha e ignora o retorno que chegar depois. |
| Resposta do bot ao retorno | < 1 s. |

Se a chamada do retorno falhar por rede (sem o `200`), a empresa pode repetir o mesmo retorno, com o
mesmo conteúdo, até o fim dos 5 minutos (sugestão: 3 tentativas, com 5, 15 e 45 s de espera).

## 7. Idempotência: nada é processado nem enviado duas vezes

- **Do lado da empresa:** o bot pode reenviar o **mesmo `idPedido`** (só quando a conexão nem abriu,
  ou depois de um `401` com o token renovado). A empresa **deduplica pelo `idPedido`**: devolve o
  mesmo recibo e não aciona a IA de novo.
- **Do lado do bot:** um retorno vale uma vez por `idPedido`. Retorno repetido, de pedido já resolvido
  (respondido, com falha ou vencido) ou de pedido desconhecido é ignorado (`200`). A resposta ao
  cliente sai uma vez só.
- **Pedido novo na mesma conversa:** depois do prazo, de um reinício do bot ou de mensagem nova do
  cliente, o bot pode mandar outro pedido (outro `idPedido`) enquanto o anterior ainda roda na
  empresa. Pedimos que a empresa **aceite** o novo (sem `409`); o retorno do antigo é ignorado.
- Uma conversa nunca tem dois pedidos em aberto do lado do bot.

## 8. O que o bot faz com o retorno

- **`responder`:** envia as mensagens, a não ser que, durante a espera, o colaborador tenha escrito,
  o cliente tenha mandado mensagem nova (sai um pedido novo, com o histórico atualizado), o modo do
  celular tenha mudado, o celular esteja desligado ou desconectado, o limite de respostas por hora
  tenha sido atingido ou a conversa tenha sido silenciada. Nesses casos a resposta é descartada e o
  descarte fica no painel.
- **`nao_responder`:** nada ao cliente; a conversa continua com a IA.
- **`transferir`:** envia `mensagemCliente` (ou a mensagem configurada), passa a conversa ao
  colaborador e avisa a equipe com o motivo.
- O bot também passa a conversa ao colaborador sozinho: duas falhas seguidas, muitas respostas da IA
  sem o colaborador, limite por hora, cliente sem telefone e os recibos `NAO_ASSOCIADO` e
  `FALHA_CADASTRO`. A empresa não é avisada dessas transferências.

## 9. Erros do `/auth` e do `/integracao`

| Situação | O que o bot faz |
|---|---|
| `/auth` com erro (4xx, 5xx, timeout) | O pedido conta como falha. O bot espera 10 s antes de outro login. |
| `/integracao` com `401` | Renova o token uma vez e repete o mesmo `idPedido`. O segundo `401` conta como falha. |
| `/integracao` com outro 4xx | Falha, sem repetir. |
| `/integracao` com 5xx, timeout, redirecionamento (3xx), corpo > 64 KiB, recibo que não decifra ou fora do contrato | Falha. Só repete (uma vez, mesmo `idPedido`) se a conexão nem abriu. |
| Gateway fora do ar | Nada vai ao cliente; o colaborador continua respondendo pelo celular. Duas falhas seguidas na conversa passam a conversa a ele. |

## 10. Segurança

- Client id, client secret, chave AES e token de retorno: **um conjunto por ambiente** (UAT e
  produção), entregue por canal seguro (cofre de senhas ou mensagem cifrada), nunca por e-mail ou
  chat. Rotação combinada: troca de um lado, aviso, troca do outro.
- O bot nunca grava nem mostra esses valores nem o Bearer (logs, painel, banco, mensagens).
- O bot só aceita `https://` para o gateway e não segue redirecionamentos.

## 11. Perguntas em aberto para a empresa

1. **Retorno por callback:** a empresa aceita chamar a URL de retorno do bot (seção 5)? O token vai
   no cabeçalho `Authorization: Bearer <token de retorno>`, o padrão que a empresa já usa
   (decidido em 2026-10-20).
2. **Deduplicação por `idPedido`** (seção 7): confirmam? E aceitam um pedido novo da mesma conversa
   com o anterior em curso, sem `409`?
3. **`idPedido` no recibo e no retorno:** podem ecoar? No retorno é obrigatório.
4. **Significado exato de `NAO_ASSOCIADO` e `FALHA_CADASTRO`:** é o colaborador, o cliente ou os dois?
   Muda de um pedido para o outro (vale tentar de novo na próxima mensagem do cliente)?
5. **Campos novos e renomeados:** `numeroColaborador` no lugar de `numeroDestinatario`, sem `jid`, com
   `idPedido`, `modo`, `conversaId`, `historico` e `novasAPartirDe`. Algum campo obrigatório do lado
   de vocês ficou de fora?
6. **Formato dos números:** só dígitos com DDI e DDD está bom? O bot sempre manda o celular com o nono dígito (13 dígitos); isso atende?
7. **Prazos:** a IA responde em até 5 minutos? A empresa repete o retorno em falha de rede?
8. **AAD na cifra:** nenhum, como na documentação? E o IV sempre na frente, com a tag no fim?
9. **Validade do token:** os 300 s valem sempre? Há limite de logins por minuto?
10. **IP de saída do gateway** (de onde vem o retorno), para o bot poder restringir no futuro.
11. **Credenciais de produção:** quando e por qual canal seguro?

## 12. Comandos do colaborador: `RECEBER_COMANDO_COLABORADOR`

O colaborador manda um pedido em texto ou áudio para um **número de comandos** do bot (por exemplo
"adiciona na minha lista ligar para o fornecedor até sexta às 15h"). O bot transcreve o áudio e
repassa o texto ao gateway; a IA da empresa entende o pedido, cria a tarefa na lista dela e devolve,
pelo mesmo callback da seção 5, o texto que o bot responde ao colaborador. A autenticação (seção 2), a
cifra (seção 3), o `POST /integracao` e o recibo (seção 4), os prazos (seção 6), a idempotência
(seção 7) e os erros (seção 9) são os mesmos.

```
Colaborador ──WhatsApp──> Número de comandos (bot) ──POST /integracao──> Gateway ──> IA cria a tarefa
Colaborador <──WhatsApp── bot envia o texto do retorno <──POST {URL_DE_RETORNO}──┘
```

Quem pode mandar comando, conferido pelo bot **antes** de chamar o gateway: os celulares corporativos
cadastrados no bot e uma lista de telefones autorizados no painel. Mensagem de qualquer outro telefone
é ignorada e nunca chega à empresa. A empresa **valida de novo** pelo `numeroRemetente` (é ela quem
sabe a qual usuário da lista de tarefas o telefone pertence).

### 12.1 Envio

JSON decifrado (exemplo sintético):

```json
{
  "versao": 2,
  "acao": "RECEBER_COMANDO_COLABORADOR",
  "idPedido": "9b2e4f7a-1c3d-4e5f-8a6b-7c8d9e0f1a2b",
  "numeroRemetente": "5542999990001",
  "numeroComandos": "5542999990099",
  "nome": "João",
  "mensagem": "Adiciona na minha lista ligar para o fornecedor até sexta às 15h",
  "tipo": "audio",
  "enviadaEm": "2026-10-20T09:15:08-03:00",
  "fuso": "America/Sao_Paulo"
}
```

| Campo | Regra |
|---|---|
| `versao` | `2`. |
| `acao` | `RECEBER_COMANDO_COLABORADOR`. |
| `idPedido` | UUID gerado pelo bot, **único por comando**. A empresa deduplica por ele: o mesmo `idPedido` **nunca cria duas tarefas** (o bot só o repete nos casos da seção 7). |
| `numeroRemetente` | Quem pediu: só dígitos, com DDI e DDD. Celular sempre com o nono dígito (13 dígitos); fixo com 12. É o dado para achar o usuário na lista de tarefas. |
| `numeroComandos` | O número de comandos que recebeu a mensagem, só dígitos, celular com o nono dígito (13 dígitos). |
| `nome` | Nome do remetente no WhatsApp. Pode faltar; **não serve para validar identidade**. |
| `mensagem` | O texto, ou a transcrição automática do áudio (pode ter erros de transcrição). Até 4.000 caracteres. Nunca vazio. |
| `tipo` | `texto` ou `audio`. Imagem e documento não chegam à empresa nesta versão. |
| `enviadaEm` | Quando o colaborador mandou a mensagem, ISO-8601 com fuso. Base para "amanhã", "sexta" etc. |
| `fuso` | Fuso configurado para o número de comandos (IANA). |

Não vão: `conversaId`, `numeroColaborador`, `modo`, `historico`, `novasAPartirDe`, `jid`. Cada comando
vale sozinho, sem as mensagens anteriores.

### 12.2 Recibo

O mesmo da seção 4. O que o bot faz com cada `status` num comando:

| `status` | O que o bot faz |
|---|---|
| `ENVIADA_IA` | Espera o retorno até 5 minutos. |
| `NAO_ASSOCIADO` / `FALHA_CADASTRO` | Responde ao colaborador: "Seu número não está liberado para criar tarefas. Fale com o administrador." |
| `FALHA_IA` | Responde: "Não consegui confirmar a tarefa agora. Confira na sua lista ou tente de novo." |

### 12.3 Retorno (callback)

A mesma URL, o mesmo token (no cabeçalho `Authorization: Bearer`) e a mesma cifra da seção 5. Exemplos sintéticos:

**Tarefa criada (responder, de 1 a 3 mensagens)**

```json
{
  "versao": 2,
  "idPedido": "9b2e4f7a-1c3d-4e5f-8a6b-7c8d9e0f1a2b",
  "mensagemId": "t-7781",
  "status": "CONCLUIDO",
  "acao": "responder",
  "mensagens": ["Tarefa criada: *Ligar para o fornecedor*, prazo sexta, 24/10, às 15h."]
}
```

**Pedido não entendido ou recusado (responder, explicando)**

```json
{"versao": 2, "idPedido": "9b2e4f7a-1c3d-4e5f-8a6b-7c8d9e0f1a2b", "mensagemId": "t-7781",
 "status": "CONCLUIDO", "acao": "responder",
 "mensagens": ["Não entendi o prazo da tarefa. Pode repetir com o dia e a hora?"]}
```

**Não responder**

```json
{"versao": 2, "idPedido": "9b2e4f7a-1c3d-4e5f-8a6b-7c8d9e0f1a2b", "mensagemId": "t-7781",
 "status": "CONCLUIDO", "acao": "nao_responder", "motivo": "mensagem sem pedido de tarefa"}
```

**Falha da IA**

```json
{"versao": 2, "idPedido": "9b2e4f7a-1c3d-4e5f-8a6b-7c8d9e0f1a2b", "mensagemId": "t-7781",
 "status": "FALHA_IA", "motivo": "lista de tarefas indisponível"}
```

| Campo | Regra no comando |
|---|---|
| `idPedido`, `mensagemId`, `status`, `motivo` | Como na seção 5. `motivo` é interno: nunca vai ao colaborador. |
| `acao` | `responder` (o normal: confirma a tarefa ou explica o problema), `nao_responder` (nada ao colaborador) ou `transferir`. **`transferir` não se aplica a comando**: o bot envia `mensagemCliente`, se vier válida, e nada mais; sem ela, nada é enviado. |
| `mensagens` | De 1 a 3 textos, até 10.000 caracteres cada, enviados ao colaborador em sequência. |
| `numeroRemetente`, `numeroComandos` | Opcionais. Se vierem, precisam ser os do envio; senão o retorno é recusado. |
| `conversaId`, `numeroColaborador`, `jid` | **Não devem vir** num retorno de comando: se vierem, o retorno é recusado e nada é enviado. |

### 12.4 O que o bot garante

- **Uma tarefa, uma resposta:** a mesma mensagem do WhatsApp gera um só `idPedido`; o mesmo retorno
  repetido gera uma só resposta.
- **Sem retorno em 5 minutos**, erro de autenticação, de envio ou de cifra, ou retorno fora do
  contrato: o bot responde "Não consegui confirmar a tarefa agora. Confira na sua lista ou tente de
  novo." e ignora o retorno que chegar depois. Ele **não reenvia** o comando (para não criar tarefa
  duplicada): por isso a mensagem manda conferir a lista.
- **Reinício do bot** no meio da espera: o mesmo tratamento (o comando não é reenviado).
- O texto do comando não fica guardado no bot; os logs não têm telefone, nome nem texto.

### 12.5 Perguntas para a empresa

1. Aceitam a ação `RECEBER_COMANDO_COLABORADOR` no mesmo `/integracao` e no mesmo callback?
2. Como ligam o `numeroRemetente` ao usuário da lista de tarefas? Um telefone fora do cadastro deve
   voltar `NAO_ASSOCIADO` no recibo?
3. Deduplicam o comando pelo `idPedido` (nunca duas tarefas para o mesmo)?
4. Precisam das mensagens anteriores do colaborador para contexto ("muda o prazo para segunda")? Hoje
   cada comando vai sozinho.
5. A IA responde em até 5 minutos? O texto de `responder` confirma a tarefa (título e prazo)?
6. Algum campo obrigatório do lado de vocês ficou de fora (por exemplo o nome do usuário ou um id)?
