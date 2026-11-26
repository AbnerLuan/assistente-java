---
paths:
  - "**/*.java"
---

# Convenções do backend (Java)

Só o que vale hoje; o que mudar por ADR (`docs/adr/`) entra aqui na mesma spec.

- Formatação só por `./mvnw spotless:apply` (Eclipse JDT, `config/eclipse-formatter.xml`; tab, quebra em 160 colunas);
  `./mvnw -q -B spotless:check` na esteira. Nunca formate à mão nem junto com mudança de lógica.
- Regras de arquitetura cobradas pelo ArchUnit (`arquitetura/Regra*Test`, store congelado): sem ciclo entre módulos; só a raiz
  de outro módulo (nunca subpacote dele, salvo `compat` e `base.*`); `..domain..` sem Spring, JDBC nem HTTP; `..base..` sem módulo de
  negócio; controller sem `JdbcClient`; classe nova sem `Python`/`Py`/`Pydantic`/`Jiter` no nome (fora de `..compat..`); teste não
  estende base de outro módulo. **Linha de base não cresce**: nunca adicione violação ao `archunit_store` nem ao
  `config/linha-de-base/error-prone.txt` para passar; corrija ou, se for o caso, peça decisão. Mexeu num módulo: encolha a base dele.
- Nulos: Error Prone + NullAway em modo aviso (perfil `avisos`, `scripts/ci_avisos.py`). Pacote refatorado ganha `@NullMarked`
  (JSpecify) e zera os avisos dele; não use `null` com significado novo.
- Java 25, Spring Boot 4, Spring MVC, JDBC com `JdbcClient`. Sem JPA, sem WebFlux, sem Lombok.
- Camada da equipe (ADR-015): tabela nova da equipe vai no schema `equipe` (nunca em `public`), com RLS `ENABLE` + `FORCE`, a política `camada_da_equipe` e sem
  `tenant_id`. O SQL que cita o schema `equipe` só existe em `base/equipe/` (e na `ConferenciaDoIsolamento`), `app.camada` só em `base/cliente/`, e só essas duas
  pastas chamam `ContextoDoCliente.naCamadaDaEquipe`/`entrarNoCliente`. Teste de dois clientes cria e limpa os próprios clientes.
- Código comum fica em `base.<fatia>` (spec 23a): `seguranca`, `erro`, `json`, `tempo`, `config`, `concorrencia`, `rede`, `texto`,
  `banco`, `whatsapp` (`Jids`, `Entrada`), `http` (`ClienteHttp`), `expurgo`
  (`ParteDoExpurgo`, 23b) e `base.teste` em `src/test` (`TesteBase`, `RelogioDeTeste`, `ConfigDeTeste`...). `base` não depende de módulo de
  negócio. `nucleo` só guarda `ExpurgoDiario` (o laço das
  `ParteDoExpurgo` dos módulos) e `ArredondamentoDoPython` até o `compat`. O cliente da Anthropic mora no módulo `ia`.
- Pacote raiz `br.com.confirmia.assistente`, um pacote por módulo. Estrutura interna: a do módulo em que você
  está mexendo, até a spec de refatoração dele chegar (padrão alvo em `docs/reestruturacao/README.md`).
- Código novo não nasce com `Python` no nome nem imitando o Python. Compatibilidade com o painel ou com dado
  antigo fica no pacote de compatibilidade, com o motivo no comentário.
- Controller só valida, confere permissão e traduz a resposta; a regra mora em classes de caso de uso do módulo (modelo:
  `numeros/CadastroDeNumero`, `StatusDoNumero`, `DesconexaoDoNumero`, `ExclusaoDoNumero`). Seção sob trava compartilhada: método do
  dono da trava que recebe a seção (`EstadoDasConexoes.naCriacao`), nunca campo público para o chamador sincronizar. Status da
  conexão é `StatusDaConexao`, não texto solto.
- Colaboradores de um caso de uso são beans (`@Bean` num `@Configuration` do módulo quando o construtor precisa ser chamável à mão nos testes;
  modelo: `central/ColaboradoresDaCentral`), nunca `new` dentro de outro componente. Muitas ferramentas/rotas parecidas: uma tabela de uma linha por
  item sobre helpers pequenos (modelo: `central/ExecutoresDaCentral`), não um método com dezenas de registros. Estado por thread mora num bean próprio
  (`central/TurnosDaCentral`), não solto num componente maior.
- Resposta de rota com forma fixa é `record` com `@JsonProperty`/`@JsonPropertyOrder`, nunca `Map` montado de `SELECT *` (modelo: `conversas/ConversaSaida` e
  `DetalheDaConversa` com `@JsonUnwrapped`, `auditoria/PaginaDeAuditoria`): coluna nova no schema não vira campo da API sem decisão. Repositório por assunto
  (modelo: `conversas/RepositorioDoHistorico`, `RepositorioDeLembretes`) e SQL fora do controller (`auditoria/RepositorioDeAuditoria`). O formato da mensagem
  gravada mora em `historico` (domínio puro: `ExibicaoDeMensagem`).
- Agendador do ATENDIMENTO (spec 28): `Agendador` é o laço e o `SmartLifecycle` (nome, fase e API pública que os testes e os subpacotes usam); o que ele
  chama é uma classe por responsabilidade (`ProcessamentoDaConversa`, `PreparacaoDoPedido`, `ConferenciaDoEnvio`, `EntregaDaResposta`,
  `TransferenciaAutomatica`, `RecuperacaoNaSubida`) e todo SQL dele está em `RepositorioDePedidos`. Cada trecho continua sua transação (`estado.emTransacao`
  no chamador), o lock da conversa é tomado só para preparar e para conferir e enviar (nunca durante o provedor nem o "digitando") e o logger das classes é o
  do `Agendador` (o nome sai nas linhas de log). O pedido ao provedor é `PedidoAoProvedor`; o mapa do contrato sai só em `paraMapa()` (borda, em
  `ProvedorDoAtendimento`): os clientes da empresa e da nuvem seguem recebendo `Map` porque são a borda e os testes os alimentam com pedidos arbitrários.
- Dado com forma fixa é `record`. `Map<String, Object>` e `JsonNode` só na borda (JSON de terceiros).
- Dinheiro em `BigDecimal`, nunca `double`/`float`.
- Erros da API: o formato atual (`{"detail": ...}`) pelo tratador central `base/erro/TratadorDeErros`. Não crie outro
  formato sem ADR. O 422 de validação é `{"detail": [{"loc": [...], "msg": "..."}]}`: só `loc` e `msg` (sem `type`, `input`,
  `ctx`, `url`). Campo `int`/`bool` do corpo JSON é estrito (só inteiro e só `true`/`false`); JSON malformado dá `loc` `["body"]`
  e `msg` `JSON decode error`. Nas escritas com JSON a ordem é token, permissão e só então o corpo (o teto de 1 MiB, 413, vale antes).
- Rota nova ou removida muda `docs/contrato/openapi-<perfil>.json` junto (`ContratoDasRotas*Test` cobra).
- Tempo por `Clock` injetado, nunca `Instant.now()` direto.
- Configuração: nada de `@Value` novo espalhado; agrupe por módulo num `record` com `@ConfigurationProperties` (com `@DefaultValue`
  igual ao valor antigo) e `@EnableConfigurationProperties` no componente que o usa (modelo: `canal/CanalProperties`,
  `webhook/TranscritorProperties`, `numeros/NumerosProperties`, `central/CentralProperties`). Chave obrigatória que vem de `${VARIAVEL}` sem padrão: o binder aceita
  o placeholder sem valor como texto literal e a subida não cai; recuse `${` no construtor do record (como `NumerosProperties`). O payload da Evolution é lido por `MensagemRecebida` (acessores `key()`, `tipo()`,
  `textoSimples()`...) e `webhook/LeituraDoPayload`, não com `data.get(...)` repetido.
- Toda query filtra por `conversa_id` ou `numero_id`; nunca só por `jid`.
- Isolamento por cliente (ADR-014, garantia 9): o banco filtra, o código não. SQL novo **não escreve** `tenant_id` nem `app.tenant_id` (só migrações,
  `base/cliente/` e o alvo de `ON CONFLICT (tenant_id, ...)` das chaves por cliente). Tabela nova de negócio nasce com `tenant_id bigint NOT NULL
  DEFAULT app_cliente_atual() REFERENCES cliente(id)`, chave estrangeira composta `(tenant_id, x_id)` e a política `isolamento_por_cliente` (copie a V5),
  ou entra em `arquitetura/TabelasGlobais` com o motivo; o `CatalogoDoIsolamentoTest` reprova o resto. Todo ponto que entrega trabalho a outra thread
  (`Thread.ofVirtual`, executor) usa `ContextoDoCliente.propagar(...)`; laço de fundo roda cada volta em `ContextoDoCliente.executar(...)`; mapa genérico de
  linha (`SELECT *`, `listOfRows`) passa por `LinhaSemCliente`. `ScopedValue` só em `base/cliente/`. O cliente de um pedido vem do token (`FiltroDoCliente`) ou, em rota
  `@SemSessao`, de `ResolvedorDoCliente` (login, instância, chave) com `ContextoDoCliente.naRota(...)`; nunca de parâmetro, cabeçalho ou corpo. Pedido HTTP de dois
  clientes no teste corre numa thread sem cliente (`base/teste/ForaDoContexto`); rota nova entra em `isolamento/rotas-entre-clientes.json`.
- Segredo nunca em log, resposta, prompt, mensagem ou banco.
- Chamada externa sempre com timeout e erro tratado.
- Teste de integração estende `base/teste/TesteBase` (profile `test`) ou `TesteDeIntegracao` (profile `test`): PostgreSQL do
  Testcontainers (`base/teste/PostgresDeTeste`; um banco por JVM, esvaziado por TRUNCATE a cada teste, nunca DDL por teste), sem rede. A extensão `ClienteDoTeste` (já nas duas
  bases) liga o cliente 1; `@ComoCliente(n)` troca; DML do dono e da aplicação no banco de teste usa `comoDono()`/`comoApp()` (cliente 1), `comoAppDoCliente(n)` ou `comoAppSemCliente()`.
  Falha de banco no teste: `PostgresDeTeste.tirarTabela/gatilho`. SQL de produção é do PostgreSQL (boolean de verdade, `ILIKE`,
  `SqlPortavel.semAcento`); a leitura volta ao formato do contrato pela borda `base/banco/AdaptadorDaBorda`. URL externa nova precisa de
  entrada em `application-test.yml` apontando para o loopback (`SemRedeTest` cobra).
- Resposta de rota do painel: `golden/` (`assertJsonIgual`, sem ordem de chaves); gravar com `-Dgolden.gravar=true`
  só com o motivo no PR. Não crie asserção nova que trave a ordem das chaves de um JSON.
- Nome de teste cita o critério: `CA20_3_...` (ou `ca20_3_...`, como o módulo já usa).
- Em spec de refatoração: nenhuma mudança de comportamento; não altere teste para fazer passar.
