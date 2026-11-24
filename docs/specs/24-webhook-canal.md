# 24 — webhook e canal: tipos no lugar de JSON cru, CanalEvolution fatiado, configuração tipada

## Objetivo
`webhook` (entrada do WhatsApp) e `canal` (saída pela Evolution) têm achados tipo 3 de alto retorno
(`docs/auditoria/webhook.md`, `canal.md`): `CanalEvolution` com 518 linhas e cinco responsabilidades, `JsonPython` com
Python no nome e leituras de `JsonNode` repetidas, `TratadorDoPessoal.tratar` com 133 linhas, `@Value` soltos, código morto
e cópias da mesma função. Esta spec resolve os que cabem **sem mudar nada observável**.

## Decisões
- **D1 (regra de ouro das specs 23+):** nenhuma mudança observável: resposta HTTP, corpo, status, o que é gravado no banco,
  o que é enviado à Evolution e ao serviço externo, níveis e origens de log. Texto de log só muda onde a ADR-013 permite, e
  nesta spec nada de log muda além de comentários. Suíte, `ContratoDasRotas*Test` e golden verdes do começo ao fim.
- **D2 (ADR-010):** `@ConfigurationProperties` (record) no lugar dos `@Value` do módulo, com os **mesmos nomes de chave e
  os mesmos padrões** (`assistente.evolution-url`, `assistente.evolution-key`, `assistente.transcritor.url`,
  `assistente.transcritor.timeout`). Os quatro prazos HTTP do canal (15, 30, 13 e 10 s) viram propriedades novas com esses
  mesmos valores de padrão; ninguém precisa configurá-las.
- **D3 (ADR-007/012):** `JsonNode` fica só na borda (o payload da Evolution). A mensagem recebida ganha acessores tipados
  (tipo, key, nome, texto, id) em vez de cada consumidor reler o JSON; o componente `data` continua existindo (os testes
  o leem). `JsonPython` passa a se chamar pelo que faz, sem citar o Python.
- **D4 (ADR-001):** mover/renomear em commits separados dos que mudam lógica. Classes novas ficam no pacote do módulo
  (a divisão em `api/application/infra` é da spec de estrutura, não desta).
- **D5:** o que os testes atuais exigem fica: construtor de 9 argumentos de `Canais` (estendido por `CanaisComRoteiro`),
  `enviarTextoSemLock` na interface `CanalDoNumero`, `Envio.equals`, `EnviosEmDuvida.quantos()`, `TranscricaoIndisponivel`,
  assinatura de `verificarWhatsapp`. Remover qualquer um exigiria editar teste além de import/package.
- **D6 (dúvida resolvida pela escolha de não mudar):** as duas cópias de "`bool()` do JSON" (`JsonPython.verdadeiro` e
  `ProcessadorDoWebhook.verdadeiro`) divergem só para `NaN` (a primeira diz verdadeiro, a segunda lança e o evento é
  descartado com log de erro). Unificar mudaria o resultado para esse payload; as duas ficam, lado a lado e documentadas,
  até a spec "fim das imitações" (webhook #5 e #11).

## Escopo
1. **Mover/renomear (commits sem lógica):** `webhook/JsonPython` → `webhook/LeituraDoPayload` (nome pelo que faz, comentários
   sem Python; mesmos métodos).
2. **`CanalEvolution` fatiado**, atrás da mesma `CanalDoNumero`: `PedidosDaEvolution` (POST/GET com `apikey`, teto de
   leitura, `StatusRecusado`, registro do pedido em curso por thread para `Canais.abortarPedidoDe`), `DigitandoEmLaco`
   (o laço de "digitando"), `Base64Tolerante` (o decodificador). `CanalEvolution` fica com as operações. Os tetos "com e sem
   limite" viram dois métodos explícitos no lugar do valor mágico `Integer.MAX_VALUE - 8`.
3. **`Canais`:** `CanalProperties` (url, chave, quatro prazos); `Canais` ganha um construtor `@Autowired` que recebe as
   propriedades; o de 9 argumentos continua, delegando ao novo com os padrões. Nomes totalmente qualificados saem. A
   trava de loopback do profile `test` fica como está (texto da exceção igual).
4. **`enviarTexto`** no `CanalEvolution` deixa de conferir o perfil duas vezes (o corpo vira um método privado chamado
   depois das conferências; `enviarTextoSemLock` continua conferindo o perfil e **não** confere o lock).
5. **`base.whatsapp.Telefones.soDigitos`:** uma função só para "só dígitos ASCII do telefone", usada por `CanalEvolution`,
   `BancoDoWebhook` e `OrigemDaMensagem` (hoje três cópias; a regra de `0` numérico do canal fica no canal).
6. **`MensagemRecebida` tipada:** acessores `key()`, `tipo()`, `nomeBruto()`, `idNoPayload()`, `textoSimples()`
   (sem mudar os componentes); `TratadorDoPessoal`, `CanalDaMensagem`, `OrigemDaMensagem` e os dois pontos de
   `atendimento` que releem `data` para isso passam a usá-los.
7. **`TratadorDoPessoal.tratar` fatiado** em etapas privadas (identidade do autor, texto da mensagem, filtro do grupo,
   mídia imagem/áudio, destino), na mesma ordem de efeitos (tocar conversa → autorização → ids do bot → grupo → mídia →
   destino) e com os mesmos envios.
8. **`CanalDaMensagem`:** `enviarTexto` e `enviarTextoSemLock` partilham o corpo (trava + conferência de origem) num método
   privado; nomes qualificados saem.
9. **Código morto:** `TravasDeEnvio` injetada e não usada em `ProcessadorDoWebhook`; `NumeroDoWebhook.status` (nunca lido,
   sai também da consulta); cópias de `objeto`/`texto`/`resumo` em `ProcessadorDoWebhook` e `ReceptorDoWebhook` passam a
   usar `LeituraDoPayload` (o `resumo` mantém `None` para nulo e o corte em 60).
10. **`TranscritorHttp`:** `TranscritorProperties` (`@ConfigurationProperties("assistente.transcritor")`) no lugar dos dois
    `@Value`; resto igual.
11. **Comentários:** nos arquivos tocados, o texto que dizia a origem no Python (`roteamento.py:...`, "como o Python",
    "spec 03") passa a dizer a regra; Javadocs desatualizados (`Transcritor`, `ProcessadorDoAtendimento`,
    `TratadorDeMensagem`, `EncaminhamentoAoServico`, `TratadoresPadrao`) reescritos.
12. ArchUnit e avisos (Error Prone/NullAway) regravados: **nenhuma das duas linhas de base cresce** e as violações de
    `webhook`/`canal` diminuem. `.claude/rules/java.md` e `docs/reestruturacao/progresso.md` atualizados.

## Fora do escopo
- **Tipo 2 que muda algo observável** (lotes "fim das imitações"): coerção `bool()`/`NaN`/`mimetype` booleano (webhook #5, #9,
  #11), `b64decode` por `Base64.getMimeDecoder` (canal #8), `digitos` do número `0` (canal #10), `Envio.equals`
  (canal #12), formato `%.60r`/`None` dos logs (webhook #10).
- **Tipo 1 (borda observada):** `Jids.normalizar`/422, `limparNome`, `Entrada.paraServico` e o `timestamp` booleano,
  `PythonTexto` no texto, `FiltroDoPontoEVirgula`.
- **Tipo 3 que mexe em concorrência ou em contrato entre módulos** (outra spec cada): executor/fila/drenagem
  (webhook #17, ADR-009), despacho por perfil sem `if` e beans vazios (webhook #15, garantia 8), `numeroDaMaquina`
  (webhook #16, é API de `numeros`), `receber()` em etapas (webhook #22, garantia 4), `digitando` com `TaskScheduler`
  (canal #11), cancelamento sem mapa por thread (canal #7), decorador de perfil (canal #18), `verificarWhatsapp` com
  record (canal #14, tem teste que implementa a interface), tirar `enviarTextoSemLock` da interface (canal #2, testes
  dependem), uma trava de rede única (canal #6, ADR-008), exceção específica de transcrição e `Transcritor` como módulo
  (webhook #20), `JsonMapper` injetado (webhook #19: os construtores são chamados pelos testes de integração).
- **BANCO:** SQL do canal e do webhook, datas em texto, dedupe sem transação (webhook #25-27, canal #3 e #15).
- **Testes:** mover testes de pasta (webhook #29, canal #19-21): é do QA; só se corrige `package`/`import`, e asserção de
  ordem de chaves por `assertJsonIgual` se um `Map` virar record.

## Arquivos e interfaces
- Criar: `canal/PedidosDaEvolution`, `canal/DigitandoEmLaco`, `canal/Base64Tolerante`, `canal/CanalProperties`,
  `base/whatsapp/Telefones`, `webhook/TranscritorProperties`.
- Renomear: `webhook/JsonPython` → `webhook/LeituraDoPayload`.
- Alterar: `canal/CanalEvolution`, `canal/Canais`, `webhook/MensagemRecebida`, `webhook/TratadorDoPessoal`,
  `webhook/CanalDaMensagem`, `webhook/OrigemDaMensagem`, `webhook/BancoDoWebhook`, `webhook/ProcessadorDoWebhook`,
  `webhook/ReceptorDoWebhook`, `webhook/TranscritorHttp`, os cinco Javadocs de interface, `atendimento/ProcessadorDoModulo` e
  `atendimento/ComandosDoColaborador` (só as leituras do payload e o nome da classe renomeada).
- Sem rota, DTO, tabela ou migração nova. Propriedades novas (opcionais, com padrão): `assistente.canal.prazos.envio`,
  `prazos.midia`, `prazos.presenca`, `prazos.instancias`.

## Critérios de aceite
- **CA24.1** Dado qualquer POST do webhook (válido, JSON inválido, banco indisponível, falha ao agendar), quando recebido,
  então a resposta e o tratamento são os de antes (200 `{"ok": true}`; só 401/410 antes da autenticação).
- **CA24.2** Dado um envio, "digitando", download de mídia, verificação de telefones e descoberta dos ids do bot, quando
  executados pelo `CanalEvolution` fatiado, então o que sai para a Evolution (URL, corpo, header `apikey`), o que é
  gravado (`mensagem_enviada`, `numero.telefone`, `numero.bot_lid`), o `Envio` devolvido e os logs (nível e origem) são
  os mesmos, inclusive recusa de outro perfil e exigência do lock.
- **CA24.3** Dado `assistente.evolution-url`/`-key` e os prazos sem configuração, quando o contexto sobe, então os quatro
  clientes HTTP têm 15, 30, 13 e 10 s e a trava do profile `test` recusa URL fora do loopback com a mesma mensagem;
  o mesmo vale para `assistente.transcritor.url`/`timeout` (padrão 180 s).
- **CA24.4** Dado uma mensagem do PESSOAL (texto, imagem, áudio com e sem duração, grupo com e sem menção, conversa
  não autorizada, destino AGENTE/SERVICO/inválido), quando tratada, então `Entrada`, envios e logs são idênticos aos de antes.
- **CA24.5** Dado o canal da mensagem, quando outro número do bot é a origem, então a resposta continua descartada sob a
  trava de envio, por `enviarTexto` e por `enviarTextoSemLock`.
- **CA24.6** Dado `Telefones.soDigitos`, quando recebe texto com formatação, então só os dígitos ASCII `0-9` voltam
  (o mesmo que as três cópias de antes, inclusive Unicode digit não passa).
- **CA24.7** Dado o contrato (`ContratoDasRotas*Test`) e o golden, quando rodam, então passam sem alteração.
- **CA24.8** Dado o ArchUnit e os avisos, quando regravados, então nenhuma linha de base cresce e a de `webhook`/`canal`
  diminui (números no PR).
- **CA24.9** Dado `CanalEvolution`, quando contado, então tem bem menos linhas que as 518 de antes (meta: cerca de 300; ficou em 313) e
  nenhum arquivo novo passa de 200.

## Testes exigidos
- CA24.1, CA24.4, CA24.5 → testes existentes do `webhook`, `canal` (tratador, áudio, grupo, eco, origem, lock) sem mudar
  asserção.
- CA24.2 → `EnviarTextoTest`, `GarantiaDoLockTest`, `FalhasDoEnvioTest`, `BaixarMidiaTest`, `OutroPerfil*`, `Digitando*`,
  `SegredosNoEnvioTest`, `VerificarWhatsappDoCanalTest`.
- CA24.3 → `TravaAbsolutaTest`, `SubidaDaAplicacaoTest`, `PoolsEHTTPTest`, testes do transcritor. Se nenhum confere os
  quatro prazos padrão, um teste novo de `CanalProperties` (QA).
- CA24.6 → teste novo `TelefonesTest` (formatado, vazio, nulo, dígito Unicode).
- CA24.7 → `ContratoDasRotas*Test`, `golden/*`. CA24.8 → `arquitetura/*` e `scripts/ci_avisos.py`. CA24.9 → `wc -l`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test` nos pacotes `webhook`, `canal`, `numeros`, `atendimento`, `agentes`, `contrato`, `golden`,
  `arquitetura`; depois `python scripts/suite.py backend` uma vez.
- Depois do deploy: webhook de teste (instância de homologação) responde 200; mensagem de texto e de áudio no PESSOAL
  chegam ao agente; "digitando" aparece; o log da subida não traz ERROR novo.
