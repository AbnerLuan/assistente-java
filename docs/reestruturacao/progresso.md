# Progresso da reestruturação

Retome por aqui se a sessão for reiniciada ou compactada. Plano em `README.md`; regras no pedido do dono
(2026-11-23): uma spec por vez por frente, PR com `pronto` verde, parar nas ADRs, em dúvida de borda observada e em
mudança de contrato. Frentes independentes rodam em paralelo, cada uma no seu worktree (máximo de 3 PRs abertos).

## Estado

**Reestruturação encerrada em 2026-11-24** (20 a 30 em produção e conferidas). Próxima fase: fundação multi-cliente
(`docs/fundacao/`).

| Spec | Situação | Branch / PR | Observação |
|---|---|---|---|
| 20 — base pós-migração | **mergeada** 2026-11-23 | PR #26 | instruções, contrato do Java (`ContratoDasRotas*Test`), fim da paridade, inventário |
| 20b — painel e guias no repo Java | **mergeada** 2026-11-23 | PR #27 | em produção; secret `PYTHON_REPO_KEY` apagado pelo dono (2026-11-24) |
| 20c — fim da máquina da troca | **mergeada** 2026-11-23 | PR #30 | em produção (`ESTADO=trocado`) |
| 21 — auditoria (só leitura) | **mergeada** 2026-11-23; ADRs 001-013 **aceitas** pelo dono | PR #28 | resumo em `docs/auditoria/00-resumo.md` |
| 21b — expurgo de 90 dias da assistente técnica | **mergeada** 2026-11-23 | PR #29 | em produção |
| 22a — formatação (Spotless, 160 colunas, LF) | **mergeada** 2026-11-23 | PR #31 | ADR-003 |
| 22c — golden por rota e profile `test` em toda integração | **mergeada** 2026-11-24 | PR #32 | ADR-012; 28 GET do PESSOAL e 48 do ATENDIMENTO; união dos arquivos de teste fica para a spec do `agentes` |
| 22b — ArchUnit e Error Prone/NullAway com linha de base | **mergeada** 2026-11-24 | PR #33 | ADR-002, 003; totais abaixo |
| 23a — fatiar o `nucleo` (só mover) | **mergeada** 2026-11-24 | PR #34 | totais abaixo |
| 23b — quebrar os ciclos (expurgo por módulo, `Jids`, `ClienteHttp`, `ia/`) | **mergeada** 2026-11-24 | PR #35 | regra 1: 249 -> 0 |
| FI-1 — fim das imitações: validação e erros | **mergeada** 2026-11-24 | PR #38 | lista do resumo da auditoria aprovada pelo dono (2026-11-23) |
| 24 a 28 — módulos | **mergeadas** 2026-11-24 | PRs #36, #37, #39, #40, #42 | detalhes nas seções 24 a 28 abaixo |
| 29 — subpacotes do `atendimento` | **mergeada** 2026-11-24 | PR #44 | em produção; ArchUnit 307 -> 298, avisos 1265 -> 1227 |
| 30 — fuso do log | **mergeada** 2026-11-24 | PR #41 | em produção (`-03:00` nos dois perfis) |
| FI-2 a FI-6 | aguarda o dono | — | cada lote com a lista de mudanças aprovada; não bloqueiam a fundação |

## Ponto de partida das 23+ (spec 22b, 2026-11-24)

Violações congeladas no `archunit_store` (ArchUnit 1.5.1; as 23+ encolhem estes números e o PR mostra antes e depois):

| Regra | Congeladas |
|---|---|
| 1. sem ciclo entre módulos (uma linha por dependência de classe que fecha ciclo) | 695 |
| 2. só a raiz de outro módulo (nunca o subpacote) | 262 |
| 3. `..domain..` sem Spring, JDBC nem HTTP | 0 (não há pacote `domain`) |
| 4. `..base..` sem módulo de negócio | 0 (não há pacote `base`) |
| 5. controller não depende de `JdbcClient` | 23 |
| 6. nome de classe sem `Python`/`Py`/`Pydantic`/`Jiter` (fora de `compat`) | 12 |
| 7. teste não estende base de outro módulo | 47 |

Avisos do Error Prone 2.53.0 + NullAway 0.14.4 (`config/linha-de-base/error-prone.txt`): **1370**. NullAway 1318 (principais: 854 passando
`null`/`@Nullable` onde se exige `@NonNull`, 345 retornando `@Nullable`, 47 desreferenciando, 25 atribuindo, 22 campo não
inicializado, 17 inicializador, 4 `for` aprimorado, 2 unboxing: com `AnnotatedPackages=br.com.confirmia.assistente` e sem `@NullMarked`
em nada, todo o código conta como não nulo por padrão, então cada `null` passado ou devolvido é aviso); 50 de outras verificações
(BooleanLiteral 7, StringCaseLocaleUsage 6, ReferenceEquality 4, OperatorPrecedence 4, CanonicalDuration 4, ArrayRecordComponent 4, e
outras 1 a 3 cada) e 2 do javac (`SMART_LIFECYCLE_PHASE` depreciado).

Custo medido (Windows, JDK 25.0.4, Maven com `-B`, tempo de parede incluindo o Maven): compilar sem Error Prone ~7,5 s (7,1 a 8,1);
com `-Pavisos` ~18 a 22 s (+140% ou mais): acima dos 30% de D6, então o Error Prone é um job próprio da esteira (`avisos`), não
passo dos 4 shards. Os 7 testes do ArchUnit levam ~3 s (+ ~4 s de inicialização do Maven na linha de comando).

## Decisões do dono

- 2026-11-23: repo Java dono de tudo, inclusive o front; repo Python esquecido.
- 2026-11-23: transcritor (Whisper) segue em Python; o job `python` da esteira fica para ele, `deploy/tests` e
  `scripts/tests`.
- 2026-11-23: não há dado de cliente em produção; banco pode ser reestruturado (na fundação multi-cliente).
- 2026-11-23: contrato sem springdoc (rotas do Spring contra o OpenAPI herdado, que vira do Java); testes que
  conferiam a migração saem com ela.
- 2026-11-23: reestruturar para crescer com estrutura, "mesmo que signifique dar um passo atrás".
- 2026-11-23: acelerar com frentes em paralelo (cada uma no seu worktree).

## Dúvidas abertas

- ADRs 001-013 (aprovar ou ajustar) e as dúvidas da seção 7 do `docs/auditoria/00-resumo.md`; as que bloqueiam:
  lotes "fim das imitações" com lista aprovada, golden na 22, 21b antes da 22, e se há cliente da API além do painel.

## Próximo passo

Mergear 20b e 21 com a esteira verde; abrir a 21b; depois da aprovação das ADRs, a 22.

## Pendência da 22c (base única, D4)

`TesteBase` agora ativa o profile `test` (amostra de ~12 mil testes em vários módulos sem mudança de resultado). A junção
de `src/test/resources/application.properties` em `application-test.yml` ficou de fora: `TravaDoCerebroTest` e
`LembretesTarefasDeFundoDesligadasTest` leem o arquivo `application.properties` direto, então removê-lo mudaria o
resultado deles, e teste não se altera para passar. Decisão do dono: mudar esses dois testes (spec própria) e então
juntar os arquivos. Para as duas bases terem o mesmo `bot-url-interna-url`, o yml passou a usar o valor com barra final.
`ReceptorDoWebhookAtendimentoTest.ca03_3` falhou uma vez na amostra (mensagem sobrando de outro teste) e passou 2 de 2
isolado: a intermitência já registrada (auditoria #33), não da unificação.

## 23a: nucleo fatiado (só mover)

As 68 classes de D2 saíram do `nucleo` para `base.{seguranca,erro,json,tempo,config,concorrencia,rede,texto,banco}`, `sessao`,
`auditoria`, `logs` e `agentes`; os testes acompanharam e as bases de teste foram para `base.teste`. Ficam no `nucleo`
`ExpurgoDiario` (23b divide por módulo) e `ArredondamentoDoPython` (vira `compat`). Visibilidade subida a `public`: `CorpoDoPedido`
(classe, `bytes`, `texto`, `decodificar`, `json`, `doAtributo`) e `Pydantic.corpoJson(String, Erros)`. Linha de base do ArchUnit
1040 -> 571 (os ciclos entre módulos deixaram de contar `base`), avisos 1370 -> 1370.

## 23b: ciclos entre módulos desfeitos (comportamento idêntico)

Mover (commits só de `git mv` + package/import): `Jids` e `Entrada` para `base.whatsapp`; `ContextoDaMensagem` e os tipos que ele carrega
(`ConversaDaMensagem`, `CanalDoNumero`, `NumeroDoCanal`, `Envio`) foram para `base.whatsapp` e voltaram para o `canal` (a base não pode
depender do `canal`, e o canal sem eles ficaria com menos dos 4 arquivos que `IsolamentoDoEnvioTest` cobra; o ciclo
`agentes`/`webhook` some do mesmo jeito, pois os dois dependem do `canal`); `ClienteHttp` para `base.http`;
`ClienteAnthropic`, `Espera`, `EsperaReal`, `OpcoesDoCliente`, `ErroDaAnthropic` e `TravaDeRede` para o módulo `ia`.
Visibilidade subida: `ClienteAnthropic.TETO_DO_CORPO` (`public`, lido por `PoolsEHTTPTest`). Ligação (commits à parte):
- D5: `base.seguranca.TokensDoWebhook`, implementada por `WebhookDosNumeros`; `RegistroDoServidor` depende só dela.
- D3: `numeros.NumeroCriado` (evento síncrono); `GanchoNumeroCriado` publica no mesmo ponto (com o mesmo try/log de falha) e
  `atendimento.AoCriarNumero` chama `ConfigDoAtendimento.garantirConfig` na mesma thread. Hoje não há transação no fluxo, e a
  falha do gancho só vira log (não desfaz o número): igual a antes. `NumeroCriadoSincronoTest` prova a mesma thread e transação
  (rollback do chamador leva a config junto).
- D2: `base.expurgo.ParteDoExpurgo` (devolve a mensagem INFO ou vazio, e a mensagem de ERROR); partes `ExpurgoDoWebhook` (@Order 10),
  `ExpurgoDosLembretesDaCentral` (20), `ExpurgoDasRevisoesDaCentral` (30), `ExpurgoDosLogs` (40), `ExpurgoDaAssistente` (50); as
  duas da Central só no PESSOAL e a da assistente só no ATENDIMENTO (mesma condição de bean de antes). `nucleo.ExpurgoDiario` só
  faz o laço, o try por parte e o log (mesmo logger, mesmas mensagens).

Linha de base do ArchUnit (violações congeladas): regra 1 (ciclos) 249 -> 0; regra 2 (só a raiz do outro módulo) 262 -> 247
(a mudança de texto das violações restantes é só o pacote novo de `Entrada`); regras 3 e 4 0 -> 0 (a regra 4 passou a listar `ia` entre
os módulos de negócio); regra 5 23 -> 23; regra 6 12 -> 12; regra 7 25 -> 25. Total 571 -> 307. Ciclos que sobram: nenhum.
Avisos (Error Prone/NullAway): 1370 -> 1370 (só caminhos e números de linha mudaram).

## FI-1: fim das imitações na validação e nos erros de borda (6 mudanças de comportamento aprovadas)

Spec `docs/specs/fi1-validacao-e-erros.md`; testes alterados e a regra de cada um em `docs/specs/fi1-testes-alterados.md`.
1. Corpo JSON estrito: `int` só inteiro, `bool` só `true`/`false` (`Pydantic.inteiro` e `booleano`); caminho e consulta seguem convertidos.
2. 422 só com `loc` e `msg` (`ErroDeCampo(loc, msg)`, `Erros.adicionar(loc, msg)`); contrato (`ValidationError`) e 50 goldens de 422 regravados
   (48 só perdem o `type`; 2, `put-api-conversas-id`, mudam a `msg` do bool). Nenhum golden de leitura mudou.
3. JSON malformado: `loc` `["body"]`, `msg` `JSON decode error`.
4. Token, permissão e só então o corpo (400 de UTF-8, 422 de JSON); o 413 continua antes.
5. Passe lido pelo Jackson: saem `JsonDoJiter`, `JsonDoJiterTest`, `jiter-casos.json` e os 137 casos da tabela.
6. 405 pelo caminho normal do Spring (`ResponseEntity<Map>`), sem `Content-Length` explícito.
Linha de base do ArchUnit 307 -> 306 (regra 6: sai `JsonDoJiter`; o resto só mudou número de linha); avisos (Error Prone/NullAway) 1370 -> 1347.
## 24: webhook e canal (comportamento idêntico)

Entrou: `CanalEvolution` 518 -> 313 linhas (`PedidosDaEvolution`, `DigitandoEmLaco`, `Base64Tolerante`); `CanalProperties` e `TranscritorProperties`
(`@ConfigurationProperties`, mesmas chaves e padrões; os quatro prazos do canal viraram `assistente.canal.prazos.{envio,midia,presenca,instancias}`
com 15/30/13/10 s); `JsonPython` -> `LeituraDoPayload`; `MensagemRecebida` com acessores (`key()`, `tipo()`, `nomeBruto()`, `idNoPayload()`,
`textoSimples()`); `TratadorDoPessoal.tratar` (133 linhas) em etapas; `CanalDaMensagem` sem o corpo duplicado; `base.whatsapp.Telefones.soDigitos`
no lugar de três cópias; sai a `TravasDeEnvio` não usada do processador e o `NumeroDoWebhook.status`; comentários e Javadocs sem citar o Python.
Ficou de fora (e por quê) na spec: tipo 2 que muda algo observável, tipo 1, concorrência (ADR-009), `receber()` em etapas, tudo que um teste atual
exige (construtor de 9 argumentos de `Canais`, `enviarTextoSemLock`, `Envio.equals`, `quantos()`, `TranscricaoIndisponivel`).
ArchUnit: regra 6 12 -> 11 (o `JsonPython` sumiu), regra 2 247 -> 247 (só mudaram os números de linha), demais iguais; total 307 -> 306.
Avisos (Error Prone/NullAway): 1370 -> 1367 (`webhook` 40 -> 37, `canal` 13 -> 13: os 2 do canal só mudaram de classe).
Pendente para o QA: `TelefonesTest` e um teste dos prazos padrão de `CanalProperties` (CA24.3, CA24.6).

## 25: numeros (comportamento idêntico)

Entrou: `NumerosController` 330 -> 175 linhas, só valida, confere permissão e traduz; casos de uso `CadastroDeNumero` (cadastrar, conectar-novo, atualizar),
`StatusDoNumero`, `DesconexaoDoNumero`, `ExclusaoDoNumero` e `SaidaDosNumeros` no pacote do módulo (a divisão em `api/application/infra` fica para a spec de
estrutura); records de saída (`NumeroSaida`, `NumeroCadastrado`, `QrCodigo`, `QrSaida`, `StatusSaida`, `ConexaoNova`, `Falha502`, `Confirmacao`) no lugar dos `Map`;
`StatusDaConexao` no lugar de três mapas do status da Evolution; `Jids.telefoneDoJid/lidDoJid` no lugar das duas regex do controller; `NumerosProperties`
(`@ConfigurationProperties`, mesmas chaves e padrões; recusa `${` não resolvido em `evolution-url`/`-key` para a subida sem `EVOLUTION_URL`/`KEY` continuar falhando);
`EstadoDasConexoes.naCriacao/naCriacaoCom` no lugar do campo público `criacao` (mesmo monitor); fora `apagarQr`, `contarConversas` e `SaidaDoNumero`.
Ficou de fora (e por quê): `EstadoDasConexoes` em record por instância e `monitoresDoStatus` (mudam a semântica de concorrência, ADR-009), `definirWebhook` no cliente
(o webhook passaria a lançar `Licenca`), logs nas exceções engolidas (log novo), `@Scheduled`, `ClienteHttp`/`ObjectMapper` injetados, tipo 1, tipo 2 observável, BANCO.
ArchUnit: 306 -> 306 (as violações de `numeros` são de outros módulos que leem os subpacotes dele; só mudaram números de linha). Avisos (Error Prone/NullAway):
1367 -> 1353 (`numeros` 107 -> 97; `@Nullable` em `Jids.telefoneDoJid/lidDoJid/identidade` e `RepositorioDeNumeros.atualizarStatus`).
Pendente para o QA: `StatusDaConexaoTest` e `NumerosPropertiesTest` (padrões, normalização da URL, recusa de `${...}`), teste de que a subida sem `EVOLUTION_URL` falha.

## 26: agentes e central (comportamento idêntico)

Entrou: `FerramentasDaCentral` 357 -> 78 linhas (só o encaixe do cérebro); `PermissaoDaCentral` (dono, número principal, `conferir`), `TurnosDaCentral` (o `ThreadLocal`
sai do componente, mesma semântica), `ExecutoresDaCentral` (as 37 ferramentas numa tabela de uma linha cada, mesma ordem e mesma sequência vincular -> conferir -> executar),
`ColaboradoresDaCentral` (os sete colaboradores como beans, sem `new`); `CentralProperties` (`assistente.central.timeout`, mesmo padrão; as chaves da rotina ficam em `@Value` porque `PrazoDoDesligamentoTest` lê o `@Value` por reflexão); `TurnoDaCentral` com contadores e flag privados e métodos nomeados; um `ZoneId` (`FusoDaCentral`); `ClienteDaCentral.chamar`
em passos (enviar, traduzir falha, interpretar), mesmos textos, logs e corpo; `NomesDeExcecaoHttpx` de `servicos` para `base.http` (`central` deixa de depender de `servicos`);
fora `agentes/CentralVazia` e o `@Primary`; javadocs de `CentralDoCerebro`/`CerebroDoAgente` sem o "padrão vazio".
Ficou de fora (e por quê): turno explícito (os testes chamam `executar(conversa, entrada)` e aninham `iniciarTurno` na mesma thread; mudaria `ExecutorDeFerramenta` e esses testes),
laço comum de `RotinaDaCentral`/`DisparoDeLembretes` e `TaskScheduler` (ADR-009: espera antes da 1ª volta, `stop(Runnable)` em paralelo, interrupção após o prazo e o WARNING do
prazo são provados por testes), `CENTRAL_URL/TOKEN/NUMERO` em properties (a variável crua tem precedência sobre a propriedade em `Segredos` e na `Condition` da rotina), catch por
tipo Java no lugar da tabela de nomes (o nome da exceção vai ao log), mover os 64 testes da Central de `test/agentes` (as bases estendem `BaseDoCerebro`: pede composição, ADR-012), tipo 2 do lote FI-6.
ArchUnit: 306 -> 306 (sem violação nova nem removida). Avisos (Error Prone/NullAway): 1353 -> 1311 (`central` 289 -> 250; `CentralVazia` fora; os `args.get(...)` @Nullable de
`FerramentasDaCentral` mudaram para `ExecutoresDaCentral`).
Pendente para o QA: `CentralPropertiesTest` (padrões), teste que compara os nomes dos executores com os de `ferramentas.json`, na ordem (CA26.2).

## 27: módulos menores (comportamento idêntico)

Entrou: `ConversaSaida` e `DetalheDaConversa` (`@JsonUnwrapped` + `custo_hoje`/`custo_mes`) no lugar do `SELECT c.*` dinâmico de `ConsultaDeConversas` (mesmos campos de hoje, inclusive
os internos; tirar é do FI-4); `RepositorioDeConversas` fatiado em `RepositorioDoHistorico` (mensagem do cérebro, janela, busca, extração) e `RepositorioDeLembretes`, com `AgoraDoBanco`;
pacote `historico` com `ExibicaoDeMensagem` (e os dois testes, só `package`); leitor da auditoria em `RepositorioDeAuditoria` + `ItemDeAuditoria`/`PaginaDeAuditoria` (o controller deixa de usar
`JdbcClient`); `Modelo` e `OpcoesSaida` no painel. `.claude/rules/java.md` estava com o conteúdo duplicado (merge da 26 com a main): voltou a uma cópia só, com a regra do FI-1 e a desta spec.
Ficou de fora (e por quê): os três clientes HTTP (já usam `ClienteHttp`/`PrazoTotal`; o resto é a leitura do corpo e os textos de erro, observáveis), `@ConfigurationProperties` de preços e do outro painel
(`TabelaDePrecos.PRECOS` e `OutroPainel.ligado/validar` são estáticos que `TabelaDePrecosTest`/`OutroPainelTest` exercitam), `GanchoDoCadastro` (`CadastroAtomicoTest`), `AuditoriaLeitorTest` em `auditoria`
(estende `BaseDeSessao`), `alvo` ilegível (tipo 2), `Map` de mensagens/fatos/perfil (#17), `HistoricoMigrado`/`meuJid`, tipo 1, tipo 2 observável, BANCO, JWT/Nimbus.
ArchUnit: 314 -> 311 linhas no store (`AuditoriaController` deixou de usar `JdbcClient`; as demais só mudaram números de linha). Avisos (Error Prone/NullAway): 1288 -> 1286
(`@Nullable` em `Exibicao.autor`, `ExibicaoDeMensagem.marcadorDe` e `BuscaNoHistorico.naoVazio`).
Pendente para o QA: teste de que as colunas de `conversa` (menos `resumo`) são os campos de `ConversaSaida` (CA27.2).

## 28: atendimento, pacote raiz (comportamento idêntico)

Entrou: `Agendador` (1.175 linhas, 22 dependências, 33 `jdbc.sql`) cortado só por extração de método para classe, com o mesmo corpo, a mesma thread, os mesmos locks, as mesmas transações
(`estado.emTransacao` no chamador) e o mesmo logger (o do `Agendador`, para o nome sair igual nas linhas de log): `RepositorioDePedidos` (todo o SQL do agendador, texto idêntico),
`RecuperacaoNaSubida` (recuperação, batimento, avisos), `PreparacaoDoPedido`, `ConferenciaDoEnvio`, `EntregaDaResposta`, `TransferenciaAutomatica`, `ProcessamentoDaConversa` (o `processar`)
e `NumerosDoAgendador` (único ponto que lê o número do bot). O `Agendador` ficou com 350 linhas: laço, ciclo de vida (`SmartLifecycle`, fase `MAX-2100`) e a mesma API pública e constantes (os testes
e os subpacotes usam). `PedidoAoProvedor` (record com `Atendente`, `Cliente`, `Contexto`, `Mensagem`) no lugar do `Map` que `MontagemDoPedido` devolvia; `paraMapa()` produz o mapa do contrato
(mesma ordem, mesmos tipos) só na borda (`ProvedorDoAtendimento.chamar(PedidoAoProvedor, ...)`). `Preparacao` selada (`Preparado | Automatica`) no lugar do `Object`; `UltimaDoPedido` no lugar do `Long[]`.
Prova dos bytes: script descartável com 720 pedidos (6 telefones de cliente com e sem o nono dígito, 4 apelidos, 5 telefones e 3 apelidos do número, mensagens de atendente, IA, mídia e fora
da janela, real e sombra) gravou o corpo v1 (com e sem `ensure_ascii`) e o envelope v2 antes (`b5309ea`) e depois; `cmp` sem diferença, no corte e na tipagem.
Ficou de fora (e por quê): `LacoDoAgendador` (o nome `Agendador` é lido por `PrazosDoAtendimentoTest`/`AchadosDaSubidaDoRevisorTest` e pelos subpacotes: o `Agendador` é o laço);
`Map` nos clientes `ClienteDoEndpoint`/`ClienteDoGateway`/`EnvelopeDoGateway`/`IaNaNuvem` e em `ProvedorDoAtendimento.chamar(Map, ...)` (são a borda e os testes, que a spec não deixa alterar, os alimentam
com pedidos arbitrários: oráculo 13a, `EnvelopeDoGatewayTest`, `EndpointSincronoTest`, `BaseDaEmpresa`, `Passo1ECicloTest`); `chamar`/`chamarComando` do `ClienteDoGateway` num esqueleto (diferem no que
registra na espera, no prazo, nos silenciosos e no texto do log: o ganho não paga o risco do gateway); `ATENDIMENTO_LLM_CONCORRENCIA` num lugar só (a propriedade tem precedência sobre a variável e
`ProvedorDoAtendimento` relê quando `modo-llm` está setado: os testes da 12b exercitam as duas leituras); `EmpresaNaoConfigurada` (`SeparacaoNoAtendimentoTest` e `TravaESegredosTest` a usam);
`ComandosDoColaborador`/`EstadoDaConversa` (spec própria: reserva `resposta = 'enviando'`, `ON CONFLICT`, cada função uma transação); tipo 1, tipo 2 observável e BANCO.
ArchUnit: 311 -> 307 linhas no store (as violações "só a raiz do outro módulo" de `numeros` ficaram todas em `NumerosDoAgendador`; espalhadas pelas classes novas dariam 317). Avisos (Error Prone/NullAway):
1286 -> 1265 (`@Nullable` nas classes novas; as `null` passadas a `Transferencias.avisar`, `ReservasDaHora.Reserva.soltar` e `JdbcClient.params` seguem avisando, agora no arquivo novo).
QA: `PedidoAoProvedorTest` (CA28.5), `CorpoDoPedidoGoldenTest` (CA28.4, referência gravada com o código de `b5309ea`) e
`Spec28CorteDoAgendadorTest` (CA28.3). Revisão reforçada sem achado de correção. PR #42.

## 29: atendimento, subpacotes (comportamento idêntico)

Entrou: os acoplamentos de dentro do `atendimento` desfeitos. `envios` -> `painel`: o envio sob lock (`validarTexto`, `validarChave`, `enviarNaConversa`, `Recusa`, `STATUS`, a conferência da conversa e do número) saiu de
`EnvioPeloPainel` para `EnvioNaConversa` na raiz, com `EsperaDoLockDoEnvio`/`EsperaDoLockReal`; `EnvioPeloPainel` ficou com a reserva da chave (a regra da tela) e delega, na mesma ordem (lock -> reserva -> trava -> canal ->
registro -> solta), e o log de erro mantém o nome do logger de antes. `sugestoes` -> `indicadores`: `ContagemDeTransferencias` foi para a raiz, ao lado de `Transferencias`. Um teste de arquitetura (`Spec29SubpacotesTest`) prova
que nenhum dos cinco subpacotes usa outro. Mapper `ResultSet -> Map` único (`LinhaDoBanco`, eram 3 cópias) e fim do `SELECT *` virando JSON: a config do número lista as colunas da tabela (menos o JSON dos autorizados, como antes) e a
sugestão lista as colunas do pedido que a saída lê. O SQL que estava em 3 controllers (`ConversasDoAtendimentoController`, `ConfigDoNumeroController`, `SugestoesController`) foi para `ConsultaDoPainel`, `ResumoDosNumeros` e
`SaidaDaSugestao` (texto do SQL idêntico). `TrabalhadorDoEnvioEmMassa` (628 -> 574 linhas) perdeu os 18 `jdbc.sql` para o `RepositorioDoEnvioEmMassa` e os `Map<String, Object>` de lote e item para os records `LoteDoEnvio`/`ItemDoEnvio`
(as transações continuam abertas no trabalhador). `FerramentasDaAssistente` (598 -> 224 linhas) ficou como registro (esquema na ordem, permissão D11, `executar`, ganchos de teste) e cada uma das sete ferramentas virou uma classe
(`FerramentaBuscarLogs` etc., interface `FerramentaDaAssistente`). As leituras do cálculo dos indicadores foram para `LeiturasDosIndicadores`.
Ficou de fora (e por quê): `record`s de saída da API no lugar dos mapas (ADR-006: trocam tipo/`null` na borda; vão para o "fim das imitações" com a lista aprovada pelo dono; o ganho de "coluna nova não vaza" já vem da lista de
colunas); tipar a assistente (`Fonte`, `Fio`, `Situacao`, assistente #10); máquina do lote e do item do envio em massa em classe própria (pede a transação exposta); `SaidaDosIndicadores` e o cálculo puro (o `Calculo` guarda estado mutável e a
ordem das operações é contrato, D11 da spec 15); o `SELECT *` de `config_numero` na assistente (vai ao modelo, assistente #9); `LoteSaida` e as consultas da tela de lotes em `EnvioEmMassa`; BANCO.
ArchUnit: 307 -> 298 linhas no store (regra 5, controller com `JdbcClient`: 20 -> 11, nenhum do atendimento; regra 2: 243 -> 243, as de `EnvioPeloPainel` foram para `EnvioNaConversa`). Avisos (Error Prone/NullAway): 1265 -> 1227
(`@Nullable` nas classes novas; o resto é código movido, reescrito pela linha de base com o novo nome do arquivo).
Testes: `Spec29SubpacotesTest` (CA29.1, CA29.3 a CA29.6); mudaram só `import`/nome de classe movida em `EnvioPeloPainelUnidadeTest`, `EsperaDoLockDeTeste` e `TransferenciasEPreviaUnidadeTest`.

## 30: fuso do log (só o carimbo)

`LOG_DATEFORMAT_PATTERN` com America/Sao_Paulo no `logback-spring.xml`: o log do PESSOAL (container em UTC) passa a sair
com `-03:00`, igual ao do ATENDIMENTO; `TZ` e `Clock` intactos. `FusoDoLogTest` passa com a JVM em UTC e falha sem a
mudança.
