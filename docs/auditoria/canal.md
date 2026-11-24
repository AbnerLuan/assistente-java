# canal

Saída do WhatsApp pela Evolution: `Canais` (fábrica e clientes HTTP) e `CanalEvolution` (enviar texto e gravar
`mensagem_enviada`, "digitando", baixar mídia, verificar telefones, descobrir os ids do bot), mais `EnviosEmDuvida` (eco de envio
incerto, em memória). 6 classes, 774 linhas, das quais 518 no `CanalEvolution`. Estado: é onde moram as garantias 7, 8 e 9 do lado
da saída; funciona e é bem testado, mas concentra tudo numa classe, com SQL, threads e configuração presos no código.

**Onde as garantias estão protegidas (não mexer sem teste):**
- **Garantia 9 (envio sob o lock, `mensagem_enviada` antes de soltar):** `CanalEvolution.java:142-145` lança se a thread não segura
  o lock da conversa; `:176-191` grava `mensagem_enviada` antes de voltar (falha do `INSERT` só loga: a mensagem já saiu).
  Testes: `canal/GarantiaDoLockTest`, `canal/EnviarTextoTest`, `canal/OrdemEConcorrenciaTest`.
- **Garantia 7 (idempotência e eco):** `mensagem_enviada` com `ON CONFLICT(numero_id, wa_msg_id) DO NOTHING` (`:183-185`); envio
  incerto ou sem `key.id` vai para `EnviosEmDuvida` (`:168-173`, `:177-180`), que o atendimento consome
  (`atendimento/ProcessadorDoModulo.java:142`). Testes: `canal/FalhasDoEnvioTest`, `canal/EnviosEmDuvidaTest`, `canal/EcoEmCursoTest`.
- **Garantia 8 (separação dos perfis):** `deOutroPerfil` antes de toda operação (`CanalEvolution.java:79-86`, chamado em
  `:139,151,210,356,371,452,493`). Testes: `canal/OutroPerfilNoPessoalTest`, `canal/OutroPerfilNoAtendimentoTest`.
- **Sem rede nos testes:** `Canais.java:50-53` recusa subir no profile `test` com Evolution fora do loopback (`canal/TravaAbsolutaTest`).
- **Segredos:** a `apikey` vai só no header (`CanalEvolution.java:97,460`); nem ela nem o texto vão para o log (`canal/SegredosNoEnvioTest`).

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | `CanalEvolution` tem 518 linhas e mistura envio com registro no banco, verificação de telefones, laço de "digitando" em thread própria, mídia com base64 manual, descoberta dos ids do bot com gravação em `numero` | `canal/CanalEvolution.java:39-518` | 3 | seções `// --- enviarTexto`, `verificarWhatsapp`, `digitando`, `baixarMidia`, `idsDoBot` (`:134,206,273,363,449`) | alto (garantias 7, 8 e 9) | M | Uma classe por operação atrás da mesma `CanalDoNumero`, com a conferência de perfil e o cliente HTTP comuns |
| 2 | `enviarTextoSemLock` é público na interface, fura a garantia 9 e não tem chamador de produção | `canal/CanalDoNumero.java:25-26`, `canal/CanalEvolution.java:149-150`, `webhook/CanalDaMensagem.java:69-78` | 3 | `grep SemLock src/main`: só as definições e a chamada interna em `CanalEvolution.java:146`; nos testes, `canal/GarantiaDoLockTest` e `canal/CanaisComRoteiro` | baixo (reduz o risco) | P | Tirar da interface; vira método privado do `CanalEvolution` chamado depois da conferência do lock |
| 3 | O canal tem SQL próprio e grava em tabela de outro módulo: `mensagem_enviada` no envio; `numero.bot_lid` e `numero.telefone` dentro de `idsDoBot`/`telefoneNaEvolution` (efeito colateral num método de leitura) | `canal/CanalEvolution.java:183-185,474-484,495-508`, `canal/Canais.java:37` | BANCO | `canais.jdbc.sql("UPDATE numero SET bot_lid ...")` e `("UPDATE numero SET telefone ...")`; `JdbcClient` guardado na fábrica de canais | — | — | Fundação: repositório de `numero` em `numeros/infra` e de `mensagem_enviada` no próprio canal; o `INSERT` continua dentro do envio (garantia 9) |
| 4 | `Canais` é um objeto de contexto com campos de pacote lidos direto pelo `CanalEvolution` | `canal/Canais.java:34-45`, `canal/CanalEvolution.java:76,97,131,142,172,183,297,460` | 3 | `canais.url`, `canais.chave`, `canais.jdbc`, `canais.locks`, `canais.emDuvida`, `canais.monotonico`, `canais.relogio`, `canais.emCurso` | médio | M | Dependências explícitas por operação (achado 1); `Canais` fica só como fábrica |
| 5 | Configuração presa no código: `@Value` soltos e os quatro prazos HTTP fixos (15, 30, 13 e 10 s) | `canal/Canais.java:42-47` | 3 | os prazos não são configuráveis, o que obriga testes de 15 a 30 s em relógio real (achado 21) | baixo (sem mudar os valores) | P | `@ConfigurationProperties` do canal com os mesmos padrões; os testes encolhem os prazos |
| 6 | Trava de loopback própria, duplicando a `agentes.TravaDeRede` que o transcritor usa | `canal/Canais.java:50-53,64-72`, `webhook/TranscritorHttp.java:41` | 3 | duas implementações da mesma regra ("nenhum teste fala com serviço real") | baixo | P | Uma trava só na base (`nucleo`/shared), usada por todo cliente HTTP |
| 7 | Registro manual `Map<Thread, AtomicReference<HttpPost>>` (com nomes totalmente qualificados) para o envio em massa abortar o pedido de outra thread | `canal/Canais.java:74-85`, `canal/CanalEvolution.java:112-122` | 3 | o único usuário é `atendimento/envios/TrabalhadorDoEnvioEmMassa.java:565` | médio (cancelamento do envio em massa no desligamento) | M | Cancelamento explícito passado ao envio (alça devolvida ao chamador), sem mapa global por thread |
| 8 | `b64decode` escrito à mão para imitar o `base64.b64decode` do Python (ignora fora do alfabeto, erro de preenchimento) | `canal/CanalEvolution.java:398-447` | 2 | ninguém observa a leniência: os bytes vão para o transcritor e o LLM; a Evolution devolve base64 padrão | médio (mídia de áudio e imagem) | P | `java.util.Base64.getMimeDecoder()` (JDK, não é biblioteca nova), com um teste de equivalência sobre respostas reais anonimizadas |
| 9 | `StatusRecusado` explicado pelo `raise_for_status` do `httpx` e teto de leitura sinalizado pelo valor mágico `Integer.MAX_VALUE - 8` | `canal/CanalEvolution.java:64-73,88-110` | 3 | o mesmo número aparece em `:90` e `:107` para dizer "sem teto" | baixo | P | Dois caminhos explícitos (com e sem teto); comentário sem citar o `httpx` |
| 10 | `digitos` imita `re.sub(r"[^0-9]", "", str(valor or ""))` (o número 0 vira vazio) e repete a normalização de telefone do webhook | `canal/CanalEvolution.java:257-271`, `webhook/BancoDoWebhook.java:133`, `webhook/OrigemDaMensagem.java:63` | 2 | a Evolution devolve `number` como texto; o caso `0` só existe por imitação | baixo | P | Uma função única de dígitos do telefone na base |
| 11 | "Digitando" em thread virtual própria com `sleep`, `CountDownLatch` e espera de 100 ms feitos à mão | `canal/CanalEvolution.java:275-361` | 3 | uma thread por bloco de "digitando", com laço e interrupção manuais | médio (aborto do pedido no fechamento) | M | Candidato a ADR (execução assíncrona): agendamento de repetição do Spring (`TaskScheduler`) ou manter, documentado |
| 12 | `Envio.equals` ignora `incerto` e `recusado` para imitar `field(compare=False)` do Python | `canal/Envio.java:5-23` | 2 | nenhum `equals` de `Envio` em `src/main`; só `canal/EnvioTest` confere a regra | baixo | P | Sai o `equals`/`hashCode` próprio; os testes comparam campo a campo |
| 13 | `EnviosEmDuvida`: estado em memória (`HashMap` sincronizado, 600 s), perdido no reinício e preso a uma instância; `quantos()` sem uso em produção | `canal/EnviosEmDuvida.java:15-32,82-85` | 3 | o consumidor é só `atendimento/ProcessadorDoModulo.java:142`; `quantos()` só nos testes | médio (eco de envio incerto no atendimento) | P | Fica em memória até a decisão de multi-instância (ver Dúvidas); `quantos()` vai para o teste |
| 14 | `verificarWhatsapp` devolve `Map<String, String>` em que `null` quer dizer "sem WhatsApp" | `canal/CanalDoNumero.java:34-39`, `canal/CanalEvolution.java:208-255` | 3 | ordem e ausência codificadas num `LinkedHashMap` com valor nulo | baixo | P | `record` de resultado por telefone (`telefone`, `Optional` do jid) |
| 15 | Data em texto ISO local sem fuso, com formatador repetido do webhook | `canal/CanalEvolution.java:43,130-132`, `webhook/BancoDoWebhook.java:23` | BANCO | `enviada_em` gravado como `uuuu-MM-dd'T'HH:mm:ss` | — | — | Fundação (`timestamptz`) |
| 16 | O canal depende do `webhook` (`Jids`, ciclo) e de classes internas de `numeros` (`evolution.ClienteHttp`, `banco.Lids`) | `canal/CanalEvolution.java:28-29`, `canal/EnviosEmDuvida.java:13`, `canal/Canais.java:18` | 3 | a fábrica de clientes HTTP e o normalizador de LID moram em subpacotes de `numeros` | baixo | P | `Jids`, `Lids` e `ClienteHttp` na base (ver `webhook.md`, achado 1) |
| 17 | Comentários de rastreabilidade do Python (`canal.py:…`, "o EvolutionCanal do Python", "como o Python") | `canal/Canais.java:22`, `canal/CanalDoNumero.java:9`, `canal/CanalEvolution.java:35,64,138,257,398`, `canal/Envio.java:6-7`, `canal/EnviosEmDuvida.java:16` | 2 | só texto | baixo | P | Reescrever dizendo a regra |
| 18 | Conferência de perfil repetida em cada método (e duas vezes no `enviarTexto`, que chama o `enviarTextoSemLock`) | `canal/CanalEvolution.java:139,151,210,356,371,452,493` | 3 | sete chamadas a `deOutroPerfil` com retornos diferentes (envio falso, lança, vazio, nulo) | médio (garantia 8) | P | Conferir uma vez na criação do canal (`Canais.doNumero`) ou num decorador, mantendo o retorno de cada operação |
| 19 | A pasta de teste `canal/` tem 43 classes e testa também webhook, agentes e lembretes | `src/test/java/br/com/confirmia/assistente/canal/LimiteDiarioTest.java:19`, `canal/LembretesDisparoTest.java:23`, `canal/ComandosNoWebhookTest.java:20`, `canal/TratadorDoPessoalTest.java`, `canal/WebhookSempre200Test.java` | TESTE | as três primeiras estendem `BaseDoTratador` e testam `agentes` | baixo | P | Mover cada teste para o pacote do que testa |
| 20 | `ContratoDoEnvioTest` confere "toda rota do Java está no OpenAPI do Python", o que já é o `ContratoDasRotas*Test` da spec 20 | `src/test/java/br/com/confirmia/assistente/canal/ContratoDoEnvioTest.java:17,46-56` | TESTE | lê `docs/contrato/openapi-{perfil}.json`, o mesmo arquivo de `contrato/ContratoDasRotasBase` | baixo | P | Apagar o método duplicado; manter só a conferência de que nenhuma rota de envio (`/message`, `/chat`) foi exposta |
| 21 | Testes em relógio real por causa dos prazos fixos (cerca de 115 s somados) | `src/test/java/br/com/confirmia/assistente/canal/FalhasDoEnvioTest.java:70` (~15 s), `canal/RetryEFalhaNoMeioTest.java:183` (~15 s), `canal/BaixarMidiaTest.java:98` (~30 s), `canal/DesligamentoDeLembretesTest.java:19` (~20 s), `canal/LembretesTarefasDeFundoLigadasTest.java:17` (~35 s) | TESTE | comentários "Leva ~N s de relógio real"; os três primeiros esperam os prazos de `Canais.java:42-45` | baixo | P | Com o achado 5, os testes configuram prazos curtos; os de lembretes vão para a auditoria de `agentes` |

## Dependências

**Este usa:**
- `nucleo`: `LocksDeConversa` (conferência do lock no envio), `Monotonico` (digitando, envios em dúvida), `Perfil` (garantia 8).
- `numeros`: `evolution.ClienteHttp` (os quatro clientes HTTP de `Canais`), `banco.Lids` (`CanalEvolution`).
- `webhook`: `Jids` (`CanalEvolution`, `EnviosEmDuvida`).

**Usam este:**
- `webhook`: `Canais`, `CanalDoNumero` (`TratadorDoPessoal`), `CanalDoNumero`, `Envio` (`CanalDaMensagem`), `CanalDoNumero`, `NumeroDoCanal`
  (`ContextoDaMensagem`), `NumeroDoCanal` (`BancoDoWebhook`).
- `agentes`: `Canais`, `Envio`, `NumeroDoCanal` (`DisparoDeLembretes`), `CanalDoNumero` (`LimiteDiario`).
- `atendimento`: `Canais`, `CanalDoNumero`, `Envio`, `NumeroDoCanal` (`Agendador`, `ComandosDoColaborador`), `Canais`, `Envio`,
  `NumeroDoCanal` (`ComandosDoAtendente`, `Transferencias`, `envios/TrabalhadorDoEnvioEmMassa` com `abortarPedidoDe`,
  `painel/EnvioPeloPainel`), `Canais`, `CanalDoNumero`, `EnviosEmDuvida`, `NumeroDoCanal` (`ProcessadorDoModulo`), `Canais`,
  `NumeroDoCanal` (`painel/ImagemDaMensagem`).
- `central`: `NumeroDoCanal` (`DestinoDaRotina`), `Canais`, `Envio` (`EnvioDaRotina`).

**Ciclos:** `canal`↔`webhook` (por `Jids`). Sai quando `Jids` for para a base.

## Dúvidas para o dono

1. **Multi-instância:** `EnviosEmDuvida` (e, no `webhook`, a fila por conversa e as travas de envio) vive na memória de uma
   instância. Se a fundação multi-cliente rodar mais de uma instância do backend, o eco de envio incerto deixa de ser reconhecido
   na outra. Isso entra como ADR da fundação?
2. **Base64 da Evolution (achado 8):** podemos colher, sem dado real, uma resposta de `getBase64FromMediaMessage` de homologação para
   provar que o decodificador do JDK dá o mesmo resultado antes de trocar?
