# AG1 — Agenda: banco e motor

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (Princípios, D1 a D15, Modelo de dados,
Motor de horários e a seção "AG1 — Banco e motor"). Primeira das oito entregas da agenda (AG1 a AG8), nesta ordem. Branch
`spec-ag1-agenda-banco-e-motor`, sobre `origin/main` em `561239c1` (migrações até a V43). Migração reservada: **V44**.

## Objetivo
A IA hoje só pré-agenda; para que ela (AG4), o painel (AG2/AG3) e o grupo da equipe (AG7) marquem de verdade, falta a base:
um módulo `agenda` com o schema completo, horário duplo impossível no banco e um motor de horários único que todos vão usar.
Esta entrega cria essa base atrás da chave geral `assistente.agenda.ativo` (desligada) e da função extra `agenda` por cliente
(desligada), sem rota REST e sem tocar no caminho do atendimento: com qualquer uma desligada, o atendimento é o de hoje, byte a byte.

## Decisões

Valem as decisões D1 a D15 e os Princípios 1 a 7 do pedido. Abaixo, só o que esta entrega fecha ou muda. **Onde o pedido diverge do
código, vale o código** (marcado **[código]**); **[recomendação]** é escolha desta spec, que o dono pode rever.

- **DA1 [código] — Sem rota REST na AG1.** As rotas `/api/agenda/...` entram na AG2, com `docs/contrato/openapi-atendimento.json`,
  golden e `rotas-entre-clientes.json`. `ContratoDasRotasAtendimentoTest`/`ContratoDasRotasPessoalTest` ficam verdes sem mexer
  no contrato: a AG1 não registra rota nenhuma.
- **DA2 [código] — A função de painel `agenda` e os perfis Recepção/Gestão ficam para a AG2.** O pedido põe na AG1 a função `agenda`
  (ver/editar) no `CatalogoDePermissoes` e `agenda` editar nos perfis Recepção e Gestão. No código:
  (a) `CatalogoDePermissoes.Funcao.niveis()` (`src/main/java/br/com/confirmia/assistente/base/seguranca/CatalogoDePermissoes.java`)
  só oferece um nível quando há rota daquele nível: sem rota, a função não se concede e aparece vazia na grade e no `GET /api/eu`
  (contrato); (b) `PerfisDaEquipe.perfilDe` (`src/main/java/br/com/confirmia/assistente/cliente/PerfisDaEquipe.java`) reconhece o
  perfil pela grade **exata**: acrescentar `agenda` à grade faria todo usuário Recepção/Gestão de hoje virar `personalizado`, o que
  exige migrar `painel_permissao` junto. As duas coisas nascem com as rotas, na AG2. A AG1 só prevê o reuso de `cliente_config` para
  configurar (nada a fazer agora). Para a AG2: `agenda` **não** é função técnica (`FuncoesDoCliente.TECNICAS`), porque a Recepção a
  recebe e `PerfisDaEquipe` recusa função técnica em perfil; a trava "sem a função extra, 404" (CAG2.4) fica no código da rota, pelo
  `PortaoDaAgenda` (DA6), e não pela barreira de funções liberáveis.
- **DA3 [código] — A função extra.** `FuncoesExtras.CATALOGO`
  (`src/main/java/br/com/confirmia/assistente/base/equipe/FuncoesExtras.java`) ganha `new Funcao("agenda", "Agenda", "<descrição>",
  Tipo.LIGA, 0, 0, null)`: liga/desliga, padrão desligada, `permissao` nula (DA2). Aparece em Administração › Acessos do cliente e é
  ligada pela rota que já existe, `PUT /api/equipe/clientes/{id}/acessos/{funcao}` (`equipe/AcessosDoClienteController` →
  `base/equipe/FuncoesDosClientes#mudar`), com motivo e histórico em `equipe.funcao_do_cliente` (V39). Nenhuma rota nova.
- **DA4 [código] — O gancho de "ligar a função".** Hoje a função é ligada só em `FuncoesDosClientes#mudar`, dentro de
  `ContextoDoCliente.naCamadaDaEquipe`, sem transação. `base.equipe` não pode depender de módulo de negócio (Regra 4 do ArchUnit),
  então `mudar` passa a publicar, **depois** de sair da camada da equipe, o evento síncrono `FuncaoDoClienteMudou(clienteId, funcao,
  ligada)` (record novo em `base.equipe`). O módulo `agenda` o trata em `AoLigarAAgenda`: com a chave geral ligada e `funcao =
  "agenda"` e `ligada = true`, entra no cliente (`ContextoDoCliente.executar(IdDoCliente, ...)`) e chama
  `ConfiguracaoDaAgenda#garantirPadrao()`. Desligar não apaga nada (os dados ficam; CAG8.1). Falha no tratamento vira log de erro sem
  dado pessoal e **não** desfaz a linha do histórico: `garantirPadrao()` é idempotente e a AG2 o chama de novo ao abrir a
  configuração (cobre também o cliente que teve a função ligada com a chave geral desligada).
- **DA5 [recomendação] — A agenda padrão e o sentido da dependência.** O pedido manda copiar o expediente do horário do número; esse
  horário é do `atendimento` (`atendimento_config.horario_json`/`fuso`), e `agenda` não pode depender de `atendimento`. Desenho por
  interface (ADR-001): `agenda` define na raiz a porta `DadosIniciaisDaAgenda` (`List<Long> numeros()`, `Optional<String>
  horarioJson()`, `Optional<String> fuso()`, `String nomeDoNegocio()`); o `atendimento` a implementa
  (`atendimento/DadosIniciaisParaAAgenda`), lendo o número de **menor id** do cliente com `horario_json` não vazio, o fuso dele e o
  nome de exibição do cliente (`painel_do_cliente.nome_exibicao`, senão `cliente.nome`, cortado em 60). `garantirPadrao()` cria, se
  não existir nenhuma agenda no cliente: agenda "Agenda" (`ativa = false`, `modo_ia = 'marca'`, demais padrões do modelo), fuso e
  expediente copiados (sem número com horário: `{}` e o fuso de `assistente.fuso`), um recurso `profissional` com o nome do negócio
  (`ordem = 0`) e `agenda_numero` para todos os números do cliente. Se já existe agenda, só aponta para ela os números que ainda não
  apontam para nenhuma (com mais de uma agenda, não aponta: a tela de unidades é fora do escopo). Tudo numa transação, com
  `ON CONFLICT DO NOTHING`; chamado duas vezes ou em paralelo, o resultado é o mesmo (índice único parcial "uma agenda criada pelo
  padrão por cliente", ver Modelo).
- **DA6 [recomendação] — Um portão só.** `PortaoDaAgenda` (raiz do módulo) é o único ponto que decide se a agenda vale:
  `valeParaCliente()` = `assistente.agenda.ativo` **e** `FuncoesLiberadas#ligada("agenda")` (lê `equipe.funcoes_do_cliente_atual()`,
  que não é tabela da agenda). As operações e o motor recusam com `ErroDaAgenda(agenda_desligada)` quando o portão fecha, **sem ler
  tabela da agenda**. A AG4 acrescenta `valeParaNumero(numeroId)` (agenda ativa, número apontado, `modo_ia`) e é por ele que o
  atendimento entra; na AG1, nenhuma classe do caminho do atendimento chama a agenda.
- **DA7 [recomendação] — O que é "caminho do atendimento" (CAG1.10).** É o processamento de mensagem: webhook → fila da conversa →
  `Agendador`/`ProcessamentoDaConversa` → `PreparacaoDoPedido`/`MontagemDoPedido` → `IaNaNuvem`/empresa → `EntregaDaResposta`/envio,
  mais retomada, realertas e o painel de conversas. **Não** inclui a retenção diária nem a exclusão do titular: elas tocam as tabelas
  da agenda sempre, com a chave ou a função desligadas, porque apagar e anonimizar dado pessoal é obrigação (LGPD) e os dados ficam
  depois de desligar a função (CAG8.1). Com as tabelas vazias, é um `DELETE`/`UPDATE` que não acha linha.
- **DA8 [código] — Validação do expediente: extrair, não duplicar.** O formato e a validação de `horario_json` moram em
  `atendimento/HorarioComercial#validarHorario` e `#validarFuso`, que a agenda não pode importar. A parte pura (validar e normalizar
  o JSON de dias/faixas/feriados, validar o fuso, responder "esta data/hora está numa faixa") vai para `base.tempo.HorarioSemanal`
  (sem Spring, sem `Clock`), e `HorarioComercial` passa a delegar a ela, com as **mesmas mensagens**, byte a byte (são o texto do 422
  que o painel mostra). Mover em commit separado, antes de qualquer lógica nova, com a suíte do atendimento verde. Faixas continuam
  sem cruzar a meia-noite (máximo 23:59); para a agenda, faixas encostadas do mesmo dia (`08:00–12:00` e `12:00–18:00`) contam como
  uma só.
- **DA9 [recomendação] — Serviço sem recurso listado.** O pedido diz "usa o recurso padrão da agenda". Fica: serviço sem recurso
  listado exige **um `profissional` ativo qualquer** da agenda. Com um profissional só (quem atende sozinha), é exatamente o recurso
  padrão; com vários, a escolha segue `distribuicao` (D3). Evita uma coluna "padrão" que a tela teria de manter.
- **DA10 [recomendação] — Regras por origem.** `antecedencia_min`, `horizonte_dias`, expediente, bloqueio, `intervalo_depois_min`,
  `ia_pode_marcar` e `max_futuros_por_contato` são **regras de oferta e da IA** (`origem = 'ia'`): `marcar`/`remarcar` vindos da IA só
  aceitam início que o motor considera livre **agora** (recalculado dentro da transação). A equipe (`painel`, `grupo`) marca qualquer
  início futuro, inclusive fora do expediente ou em bloqueio (a tela avisa, AG3); o que a trava para a equipe é só a restrição de
  exclusão (ou `encaixe`). Para todas as origens: nunca no passado (`inicio > agora` pelo `Clock`), serviço e recursos ativos da mesma
  agenda, `fim > inicio`.
- **DA11 [recomendação] — Compromisso livre** (sem serviço; só equipe): título obrigatório, `fim` informado, e pelo menos um recurso
  explícito (sem recurso, não ocuparia nada e não bloquearia o horário).
- **DA12 [recomendação] — Expirar.** `situacao` não tem `expirado`: o pendente vencido vira `cancelado`, com evento `expirado`, e as
  ocupações saem na mesma transação. Aviso à equipe e mensagem de transferência ao contato (pedido, "Pendente vencido") dependem do
  envio e do grupo e ficam para a AG4; a AG1 publica o evento de domínio `CompromissoExpirado(compromissoId, agendaId)`, sem ouvinte.
- **DA13 [recomendação] — Quem fez.** `criado_por` (compromisso, bloqueio) e `por` (evento) são `bigint` nulo: o id do usuário do
  painel; nulo quando a origem é `ia`, `grupo` ou `sistema`. Nada de telefone ou nome de participante do grupo (Princípio 6).
- **DA14 [recomendação] — Texto da opção.** "quinta, 12/12, às 15:00, com Carla": dia da semana por extenso e data no fuso da agenda,
  calculados no servidor; "com <nome>" **sem artigo** (o gênero do recurso não é conhecido) e só quando a agenda tem mais de um
  profissional ativo (quem atende sozinha não ouve o próprio nome). Sala e equipamento não entram no texto.
- **DA15 [recomendação] — Grade de inícios.** Os candidatos são (a) a grade de `passo_min` ancorada no começo de cada faixa do
  expediente da agenda e (b) os inícios "colados": o fim (mais o intervalo) de cada ocupação dos recursos do serviço e o início de
  cada ocupação menos a duração e o intervalo, quando caem em múltiplo de 5 minutos. É o que faz a oferta inteligente achar o 10:00
  mesmo com passo de 60 a partir de 09:30.
- **DA16 [recomendação] — Bloqueio não é trava de banco.** O bloqueio é conferido pelo motor (e por `marcar`/`remarcar` da IA dentro
  da transação), não pela restrição de exclusão: um bloqueio de agenda inteira viraria uma ocupação por recurso e o encaixe da equipe
  em bloqueio deixaria de ser possível. Corrida bloqueio × marcação da IA no mesmo instante fica aceita (a AG3 avisa os compromissos no
  período ao bloquear).
- **DA17 [recomendação] — `remover bloqueio`.** O pedido lista `bloquear`; a AG1 já traz `removerBloqueio(bloqueioId)` (a AG3 desfaz
  bloqueio e a AG6 reage a "bloqueio removido").
- **DA18 [recomendação] — Retenção (D14).** Prazo `assistente.agenda.retencao-dias` (padrão 365; aceita 30 a 3650; fora disso a subida
  cai sem citar o valor, como `Retencao#lerDias`). Saem: compromissos com `fim` anterior a `agora − prazo` (ocupações, eventos e envios
  saem por `ON DELETE CASCADE`), bloqueios com `upper(periodo)` anterior ao limite, entradas da espera em `atendida`/`expirada`/`saiu`
  criadas antes do limite e reservas de envio sem compromisso (`compromisso_id` nulo) reservadas antes do limite. O que tem
  exatamente o prazo fica (mesma regra da `Retencao`). As contagens vão a log; o mapa de contagens de `Retencao#expurgar` **não** ganha
  chave (é contrato).
- **DA19 [recomendação] — Exclusão do titular (D14).** Em `Retencao#apagarTitular`, **antes** do `DELETE FROM conversa`, a agenda
  anonimiza: os compromissos da conversa e os compromissos **sem conversa** das agendas apontadas por aquele número cujo
  `contato_telefone` é uma das formas do telefone do titular (`ComandosDoAtendente#formasDoTelefone`, com e sem o nono dígito) ficam
  com `contato_nome = '(apagado)'`, `contato_telefone = NULL`, `observacao = ''` e, nos livres, `titulo = '(apagado)'`. Horário,
  serviço, recursos, situação, ocupações e eventos ficam (indicadores). A lista de espera da conversa sai pela cascata. A resposta da
  exclusão (`DELETE /api/atendimento/contatos/{numero_id}/{jid}`) não muda: nenhuma chave nova no mapa de contagens.
- **DA20 [código] — `btree_gist` sem passo manual.** A V44 roda `CREATE EXTENSION IF NOT EXISTS btree_gist`. O Flyway roda como o dono
  do schema (`spring.flyway.user=${ASSISTENTE_DB_DONO_USUARIO}` em `src/main/resources/application.properties`; o migrador de
  `deploy/vps/atualizar-java.sh` usa `--usuario "assistente_${inst}_dono"`), e esse papel é **dono do banco**
  (`deploy/vps/postgres-assistente.sh`, `criar_banco`: `CREATE DATABASE ... OWNER <dono>`). Conferido na produção em 01/12 (16h):
  `assistente_pessoal` e `assistente_atendimento` têm como dono `assistente_pessoal_dono`/`assistente_atendimento_dono`, não
  superusuários; PostgreSQL 16; `btree_gist` 1.7 disponível e não instalada. `btree_gist` é extensão confiável (*trusted*) desde o
  PostgreSQL 13: o dono do banco a cria sem superusuário. Logo, **nenhum passo manual**; o `deploy/vps/README.md` ganha só a nota de
  que a V44 cria a extensão pelo dono e o comando de socorro (`CREATE EXTENSION btree_gist;` como superusuário no banco) para um banco
  restaurado com outro dono. `postgres-assistente.sh` não muda (`deploy/tests/test_troca_banco.py` confere a lista de extensões dele).
  Nos testes, `PostgresDeTeste` cria os bancos com `OWNER assistente_dono` e aplica o Flyway como dono sobre `postgres:16-alpine`, que
  traz o contrib: a extensão nasce no banco-modelo e vai para as cópias (`CREATE DATABASE ... TEMPLATE`).
- **DA21 [código] — Padrões do código que valem aqui:** tabelas com `tenant_id bigint NOT NULL DEFAULT app_cliente_atual() REFERENCES
  cliente(id)`, chave primária `(tenant_id, id)`, chaves estrangeiras compostas, RLS ligada e forçada com a política
  `isolamento_por_cliente` (como V37 e V43); privilégios da aplicação pelo `ALTER DEFAULT PRIVILEGES` da V2; `ON DELETE SET NULL
  (conversa_id)` só da coluna, como a V4 (`mensagem_pedido_id_fkey`), para não anular o `tenant_id`. Laço periódico como
  `LacoDaMemoria` (`SmartLifecycle`, thread virtual, `ContextoDoCliente.propagar`, `PercursoDosClientes.paraCada`), ligado só com
  `assistente.atendimento.tarefas-de-fundo` (os testes desligam e chamam o ciclo direto) e com a chave geral. Tempo pelo `Clock`
  injetado; transação pelo `TransactionTemplate`. Beans só no perfil ATENDIMENTO (`@NoPerfilAtendimento`); as tabelas existem nos
  dois bancos e ficam vazias no PESSOAL (garantia 7).
- **DA22 — Estado em memória:** nenhum. Concorrência resolvida pelo banco (restrição de exclusão, índices únicos), em linha com a
  ADR-009 (uma instância, mas sem estado novo que impeça duas).

## Escopo

1. **Migração V44** (`V44__agenda.sql`): `btree_gist` e as dez tabelas do Modelo (abaixo), com CHECKs, índices, RLS e privilégios;
   `Dockerfile` (`LABEL br.com.confirmia.flyway="44"`); elo `44) echo 43 ;;` em `versao_compativel_com` de
   `deploy/vps/atualizar-java.sh` (a V44 só acrescenta: extensão e tabelas novas; a imagem anterior ignora) e o comentário da tabela de
   compatibilidade; `deploy/tests/test_flyway_no_rollback.py` (o caso "banco além do último elo" passa para 45); nota no
   `deploy/vps/README.md` (DA20).
2. **Módulo `agenda`** (`br.com.confirmia.assistente.agenda`, ADR-001): raiz (API pública), `domain/` (regras puras), `application/`
   (casos de uso, dono da transação), `infra/` (repositório `JdbcClient`, laço, ouvintes). Sem `api/` nesta entrega (DA1).
3. **Configuração:** `PropriedadesDaAgenda` (`assistente.agenda.ativo`, padrão `false`; `assistente.agenda.retencao-dias`, padrão 365);
   `assistente.agenda.ativo=${AGENDA_ATIVO:false}` em `src/main/resources/application.properties`. Sem URL externa (o `SemRedeTest`
   não muda).
4. **Função extra** `agenda` (DA3), evento `FuncaoDoClienteMudou` (DA4), `PortaoDaAgenda` (DA6).
5. **Agenda padrão** idempotente ao ligar a função (DA4, DA5), e número criado depois (evento `NumeroCriado`, do módulo `numeros`)
   apontado para a agenda quando o portão está aberto e o cliente tem exatamente uma agenda.
6. **Configuração da agenda** (`ConfiguracaoDaAgenda`, sem rota): criar/editar agenda, recurso, serviço e os recursos do serviço;
   ativar/desativar; apontar número. Todas as validações do Modelo no código, com erro por campo em português (`ErrosDeValidacao`:
   campo → mensagem), e as mesmas como CHECK no banco. Ativar exige pelo menos um serviço ativo e expediente com alguma faixa.
7. **Motor de horários** (`MotorDeHorarios#horariosLivres`), passos 1 a 5 do pedido com DA9, DA14 e DA15.
8. **Operações** (`OperacoesDaAgenda`): `marcar`, `remarcar`, `cancelar`, `aprovar`, `confirmar`, `marcarFalta`, `marcarAtendido`,
   `bloquear`, `removerBloqueio`, `expirarVencidos`; uma transação cada, gravando compromisso, ocupações e `agenda_evento`; a máquina de
   estados abaixo; `23P01` (exclusão) → `ErroDaAgenda(horario_ocupado)` com novas opções do motor (até `ofertas`); idempotência por
   `(conversa_id, wa_msg_id)`.
9. **Tarefa periódica** do pendente vencido (`LacoDaExpiracao`, 60 s, cada cliente ativo com o portão aberto).
10. **Retenção e anonimização** (DA18, DA19) chamadas por `atendimento/Retencao` pela interface `RetencaoDaAgenda` da raiz.
11. **Extração** de `base.tempo.HorarioSemanal` (DA8), em commit próprio, sem mudar comportamento.
12. **Testes**: os da seção "Testes exigidos", mais as listas de tabelas dos testes de banco (`SementeDeTodasAsTabelas`,
    `IsolamentoNoBancoTest`, `logs/BancoDeTesteTest`) e `MigracaoDaV44Test`/`VoltaDaV44ParaV43Test`.

### Modelo (V44)

Contrato de tipos e limites do pedido, com o que o código pede. Todas com `tenant_id` (DA21). `id bigint GENERATED BY DEFAULT AS
IDENTITY`, chave `(tenant_id, id)`. Datas `timestamptz`, gravadas pelo `Clock`.

| Tabela | Colunas e regras (além de `tenant_id`, `id`) |
|---|---|
| `agenda` | `nome` 1–60; `fuso` text (validado no código por `HorarioSemanal`); `expediente_json` jsonb (`jsonb_typeof = 'object'`; formato do `horario_json`); `ativa` (false); `modo_ia` ∈ marca/sugere/desligada (marca); `antecedencia_min` 0–10080 (120); `horizonte_dias` 1–90 (30); `passo_min` ∈ 5,10,15,20,30,60 (30); `ofertas` 1–4 (3); `max_futuros_por_contato` 1–10 (3); `ia_altera_ate_horas` 0–168 (2); `distribuicao` ∈ equilibrio/prioridade; `sugerir_apos_faltas` 1–20 ou nulo (2); `pendente_validade_min` 5–10080 (720); `confirmacao_ativa` (true); `confirmacao_hora` `HH:MM` (17:00); `lembrete_min_antes` 30–1440 ou nulo; `lista_de_espera` (true); `texto_confirmacao`, `texto_lembrete` 1–300 ou nulo; `criada_pelo_padrao` bool (índice único parcial `(tenant_id) WHERE criada_pelo_padrao`: idempotência da DA5); `criado_em`, `atualizado_em` |
| `agenda_numero` | `numero_id`, `agenda_id`; PK `(tenant_id, numero_id)`; FKs `(tenant_id, numero_id) → numero` e `(tenant_id, agenda_id) → agenda`, as duas `ON DELETE CASCADE` |
| `agenda_recurso` | `agenda_id` (CASCADE); `tipo` ∈ profissional/sala/equipamento; `nome` 1–60; `expediente_json` jsonb ou nulo; `ordem` int ≥ 0; `ativo` (true); único `(tenant_id, agenda_id, id)` (alvo das FKs com agenda) |
| `agenda_servico` | `agenda_id` (CASCADE); `nome` 1–80; `duracao_min` 5–480; `pausa_inicio_min`, `pausa_min` (os dois ou nenhum; `pausa_inicio_min ≥ 5`, `pausa_min ≥ 5`, `pausa_inicio_min + pausa_min ≤ duracao_min − 5`); `intervalo_depois_min` 0–120 (0); `ia_pode_marcar` (true); `nota_para_ia` 0–200 (''); `ativo` (true); único `(tenant_id, agenda_id, id)` |
| `agenda_servico_recurso` | `agenda_id`, `servico_id`, `recurso_id`; PK `(tenant_id, servico_id, recurso_id)`; FKs `(tenant_id, agenda_id, servico_id)` e `(tenant_id, agenda_id, recurso_id)` CASCADE: serviço e recurso da mesma agenda **no banco** |
| `agenda_compromisso` | `agenda_id`; `servico_id` nulo (FK `(tenant_id, agenda_id, servico_id)`, RESTRICT: serviço com histórico se desativa, não se apaga); `titulo` 0–80 (`servico_id IS NOT NULL OR char_length(titulo) ≥ 1`); `conversa_id` nulo, FK `(tenant_id, conversa_id) → conversa ON DELETE SET NULL (conversa_id)`; `contato_nome` 1–120; `contato_telefone` nulo, 8–20 dígitos; `inicio`, `fim` (`fim > inicio`); `situacao` ∈ pendente/marcado/confirmado/atendido/faltou/cancelado; `origem` ∈ ia/painel/grupo; `encaixe` (false; `NOT (encaixe AND origem = 'ia')`); `observacao` 0–300 (''); `pendente_ate` (`(situacao = 'pendente') = (pendente_ate IS NOT NULL)`); `wa_msg_id` nulo; `criado_por` bigint nulo (DA13); `criado_em`, `atualizado_em`. Índices: único parcial `(tenant_id, conversa_id, wa_msg_id) WHERE wa_msg_id IS NOT NULL`; `(tenant_id, agenda_id, inicio)`; `(tenant_id, conversa_id, inicio)`; parcial `(tenant_id, pendente_ate) WHERE situacao = 'pendente'` |
| `agenda_ocupacao` | `compromisso_id` (FK composta, CASCADE); `recurso_id` (FK composta, RESTRICT); `periodo tstzrange` (`NOT isempty`, limites finitos, `[)`); `encaixe` bool; `EXCLUDE USING gist (tenant_id WITH =, recurso_id WITH =, periodo WITH &&) WHERE (NOT encaixe)`; índice `(tenant_id, compromisso_id)` |
| `agenda_bloqueio` | `agenda_id` (CASCADE); `recurso_id` nulo (FK composta com a agenda); `periodo tstzrange` (mesmos CHECKs); `motivo` 0–80; `origem` ∈ painel/grupo/externa; `criado_por` bigint nulo; `criado_em`; índice gist `(tenant_id, agenda_id, periodo)` |
| `agenda_evento` | só inclusão: `compromisso_id` (CASCADE); `tipo` ∈ criado/aprovado/remarcado/cancelado/confirmado/atendido/faltou/expirado/confirmacao_pedida/lembrete_enviado/oferta_da_espera; `origem` ∈ ia/painel/grupo/sistema; `de_inicio`, `para_inicio` nulos; `por` bigint nulo; `em`. `REVOKE UPDATE, DELETE` da aplicação (como `painel_auditoria`, V28); sai só pela cascata |
| `agenda_espera` | `agenda_id` (CASCADE); `conversa_id` (CASCADE); `servico_id` (FK com a agenda, CASCADE); `recurso_id` nulo; `preferencia_json` jsonb objeto; `valido_ate` date; `situacao` ∈ ativa/ofertada/atendida/expirada/saiu; `ofertado_inicio`, `ofertado_ate` nulos; `criado_em`. Sem código na AG1 além da retenção |
| `agenda_envio` | `numero_id` (CASCADE); `compromisso_id` nulo (CASCADE); `espera_id` nulo (CASCADE); exatamente um dos dois; `tipo` ∈ confirmacao/lembrete/oferta_da_espera/aprovado/aviso_da_equipe; `referencia_inicio`; `reservada_em`; `enviada_em`, `wa_msg_id` nulos; únicos parciais `(tenant_id, compromisso_id, tipo, referencia_inicio) WHERE compromisso_id IS NOT NULL` e `(tenant_id, espera_id, tipo, referencia_inicio) WHERE espera_id IS NOT NULL`. Sem código na AG1 além da retenção |

Notas do modelo:
- O pedido põe `UNIQUE (tenant_id, compromisso_id, tipo, referencia_inicio)` em `agenda_envio`; com `compromisso_id` nulo (oferta da
  espera) o único não pegaria nada, daí os dois índices parciais.
- `aviso_da_equipe` em `agenda_envio` tem `compromisso_id` ou `espera_id`; se a AG5/AG7 precisar de aviso sem nenhum dos dois, a
  migração dela relaxa o CHECK.
- Ocupações existem só para `pendente`, `marcado`, `confirmado`, `atendido` e `faltou`. Pausa: o `profissional` ganha duas ocupações
  (`[inicio, inicio+pausa_inicio)` e `[inicio+pausa_inicio+pausa, fim)`); sala e equipamento, uma (`[inicio, fim)`).
- O intervalo depois não vira ocupação (D4: regra de oferta).

### Máquina de estados

| De \ ação | aprovar | confirmar | remarcar | cancelar | marcarAtendido / marcarFalta | expirar (sistema) |
|---|---|---|---|---|---|---|
| pendente | marcado | — | pendente (novo `pendente_ate`) | cancelado | — | cancelado + evento `expirado` |
| marcado | — | confirmado | marcado | cancelado | atendido / faltou (só com `inicio ≤ agora`) | — |
| confirmado | — | — | marcado | cancelado | atendido / faltou (idem) | — |
| atendido / faltou | — | — | — | — | troca entre os dois (correção da equipe) | — |
| cancelado | — | — | — | — | — | — |

"—" = `ErroDaAgenda(transicao_invalida)`. Cancelar e expirar apagam as ocupações na mesma transação; remarcar apaga as velhas e grava
as novas na mesma transação (falhou a nova, a velha fica). Toda ação grava `agenda_evento`.

### Erros de domínio

`ErroDaAgenda(codigo, alternativas)`: `agenda_desligada`, `nao_encontrado` (inclusive id de outra agenda ou cliente),
`horario_ocupado` (com até `ofertas` alternativas do motor), `fora_da_oferta` (IA pedindo início que o motor não ofereceria agora),
`no_passado`, `transicao_invalida`, `limite_de_futuros` (IA), `servico_nao_marcavel_pela_ia`, `recurso_invalido` (inativo, de outra
agenda ou faltando o tipo exigido), `encaixe_so_da_equipe`. `ErrosDeValidacao` para a configuração (campo → mensagem em português).

## Fora do escopo
- Rotas REST, contrato da API, telas do painel, função de painel `agenda` e perfis (AG2/AG3; DA1, DA2).
- Ferramentas da IA, `<agenda>`/`<regras_da_agenda>`, `proximo_passo` (D13), modo `sugere` aplicado a faltosos, sombra (AG4).
- Avisos ao grupo e mensagem ao contato na expiração (AG4; DA12). Confirmação, lembrete, faltas no cartão (AG5). Lista de espera
  (AG6; só o schema entra). Comandos do grupo e resumo (AG7). Indicadores e ficha da equipe (AG8).
- Segunda agenda pela tela, mover número entre agendas, Google Agenda (D15), e tudo do "Fora do escopo" do pedido.
- Mudar `deploy/vps/postgres-assistente.sh` (DA20).

## Arquivos e interfaces

Migração e deploy:
- `src/main/resources/db/migration/V44__agenda.sql` (novo); `Dockerfile` (label 44); `deploy/vps/atualizar-java.sh` (elo `44) echo 43`
  e comentário da compatibilidade); `deploy/tests/test_flyway_no_rollback.py`; `deploy/vps/README.md` (nota da extensão).

Módulo novo `src/main/java/br/com/confirmia/assistente/agenda/`:
- Raiz (API pública): `PortaoDaAgenda`; `PropriedadesDaAgenda` (`@ConfigurationProperties("assistente.agenda")`: `ativo`,
  `retencaoDias`); `MotorDeHorarios` (interface) com `List<Opcao> horariosLivres(ConsultaDeHorarios)`, onde `ConsultaDeHorarios(long
  agendaId, long servicoId, Instant de, Instant ate, @Nullable Long recursoPreferido, @Nullable Periodo periodo, int quantidade)` e
  `Opcao(Instant inicio, Instant fim, List<RecursoEscolhido> recursos, String texto)`; `OperacoesDaAgenda` (interface) com
  `Compromisso marcar(PedidoDeMarcacao)`, `Compromisso remarcar(long compromissoId, Instant novoInicio, @Nullable Map<Tipo,Long>
  recursos, Autor)`, `cancelar`, `aprovar`, `confirmar`, `marcarFalta`, `marcarAtendido` (`long compromissoId, Autor`),
  `Bloqueio bloquear(PedidoDeBloqueio)`, `removerBloqueio(long bloqueioId, Autor)`, `int expirarVencidos()`; `ConfiguracaoDaAgenda`
  (interface) com `garantirPadrao()`, `salvarAgenda`, `salvarRecurso`, `salvarServico`, `ativar`, `desativar`, `apontarNumero`;
  `DadosIniciaisDaAgenda` (porta implementada pelo `atendimento`, DA5); `RetencaoDaAgenda` (interface) com `Map<String,Long>
  expurgar(Instant agora)` e `int anonimizarTitular(long numeroId, @Nullable Long conversaId, List<String> formasDoTelefone)`;
  records `Compromisso`, `PedidoDeMarcacao(agendaId, @Nullable servicoId, @Nullable titulo, inicio, @Nullable fim, @Nullable
  Map<Tipo,Long> recursos, Contato(@Nullable conversaId, nome, @Nullable telefone), Origem, boolean encaixe, boolean pendente,
  String observacao, @Nullable waMsgId, Autor)`, `PedidoDeBloqueio`, `Autor(Origem, @Nullable Long usuarioId)`, `ErroDaAgenda`,
  `ErrosDeValidacao`, evento `CompromissoExpirado`.
- `domain/`: `Expediente` (sobre `HorarioSemanal`, faixas por data local, faixas encostadas unidas), `PartesDoServico` (pausa),
  `CandidatosDeInicio` (grade e colados, DA15), `OfertaInteligente` (agrupamento, ordem, 2 por dia, período), `Distribuicao`,
  `TextoDaOpcao` (DA14), `MaquinaDeEstados`, `ValidacaoDaAgenda` (regras do Modelo, mensagens em português). Sem Spring, JDBC nem HTTP.
- `application/`: `MotorDeHorariosPadrao`, `OperacoesDaAgendaPadrao`, `ConfiguracaoDaAgendaPadrao`, `RetencaoDaAgendaPadrao` (donos da
  transação, `TransactionTemplate`, `Clock`).
- `infra/`: `RepositorioDaAgenda` (`JdbcClient`; traduz `23P01` em `horario_ocupado` e `23505` do índice de `wa_msg_id` em "devolve o
  existente"), `LacoDaExpiracao` (`SmartLifecycle`, 60 s), `AoLigarAAgenda` (ouve `FuncaoDoClienteMudou`), `AoCriarNumeroNaAgenda`
  (ouve `NumeroCriado`).

Alterados:
- `base/equipe/FuncoesExtras.java` (linha `agenda`); `base/equipe/FuncaoDoClienteMudou.java` (novo record);
  `base/equipe/FuncoesDosClientes.java` (publica o evento depois da camada da equipe).
- `base/tempo/HorarioSemanal.java` (novo, extraído); `atendimento/HorarioComercial.java` (delega; mesmas mensagens).
- `atendimento/Retencao.java` (chama `RetencaoDaAgenda` no `expurgar` e no `apagarTitular`, dentro da mesma transação);
  `atendimento/DadosIniciaisParaAAgenda.java` (novo, implementa a porta).
- `src/main/resources/application.properties` (`assistente.agenda.ativo`).
- Testes de catálogo: `base/teste/SementeDeTodasAsTabelas.java`, `base/cliente/IsolamentoNoBancoTest.java` (`agenda_evento` em
  `SO_INCLUSAO`; `agenda_numero` em `UMA_POR_PAI`), `logs/BancoDeTesteTest.java` (as dez tabelas); os testes de Acessos do cliente que
  listam o catálogo (`isolamento/AcessosDoClienteTest.java`, `frontend/src/app/equipe/acessos-do-cliente/spec-o5-acessos-do-cliente.spec.ts`
  se conferirem a lista exata).
- Nenhuma rota, nenhum arquivo de `docs/contrato/` (DA1).

## Critérios de aceite

Os dez do pedido (CAG1.1 a CAG1.10), com o cenário fechado, e os que faltavam para cobrir o escopo (CAG1.11 a CAG1.21).

- **CAG1.1** Dado um serviço de 60 min com um profissional e o horário 15:00 livre, quando 50 chamadas simultâneas de `marcar` (conexões
  distintas, mesmo recurso, mesmo início, sem `encaixe`) rodam, então exatamente uma grava (um compromisso, uma ocupação, um evento
  `criado`) e as outras 49 recebem `horario_ocupado` com alternativas, sem compromisso órfão.
- **CAG1.2** Dado o serviço de 90 min com pausa de 30 min começando aos 30 min, que exige profissional e sala, marcado às 10:00, quando
  se marca outro serviço de 30 min às 10:30 com o mesmo profissional e outra sala, então grava; com a mesma sala, `horario_ocupado`; e o
  motor oferece 10:30 para o profissional e não para a sala.
- **CAG1.3** Dado um serviço que exige `profissional` e `sala`, a oferta só traz inícios com um de cada livre; e nunca traz horário fora
  do expediente da agenda ou do recurso, em feriado, em bloqueio (da agenda ou do recurso), antes de `agora + antecedencia_min`, além de
  `hoje + horizonte_dias`, sem caber inteiro numa faixa, ou sem o `intervalo_depois_min` livre (do próprio serviço e do compromisso
  anterior).
- **CAG1.4** Dado expediente 09:00–18:00, passo 30, 09:00–10:00 ocupado e serviço de 60 min, então a primeira opção do dia é 10:00 (não
  11:30); a ordem respeita o grupo "encosta sem buraco menor que o menor serviço" antes dos demais, o mais cedo primeiro, no máximo 2
  opções no mesmo dia (salvo consulta de um dia só), o `periodo` pedido e o `recursoPreferido`.
- **CAG1.5** Dado um compromisso marcado às 15:00, quando a equipe marca outro às 15:00 no mesmo recurso com `encaixe = true`, então
  grava (ocupações com `encaixe`); sem `encaixe`, o banco recusa (`23P01` → `horario_ocupado`); com `origem = 'ia'` e `encaixe`, recusa
  com `encaixe_so_da_equipe` no código e pelo CHECK no banco.
- **CAG1.6** Cancelar apaga as ocupações na mesma transação e o horário volta à oferta na consulta seguinte; remarcar troca as ocupações
  na mesma transação: em nenhum momento observável os dois horários estão ocupados nem nenhum (leitura concorrente durante a remarcação
  vê o velho ou o novo), e remarcar para horário ocupado mantém o original intacto.
- **CAG1.7** Um cliente não lê nem grava agenda de outro: em cada uma das dez tabelas novas, a conexão da aplicação como o cliente B não
  vê as linhas de A, não as altera e não insere linha com `tenant_id` de A; FK composta recusa apontar compromisso de B para conversa,
  número, serviço ou recurso de A; e as operações e o motor chamados no cliente B com ids de A devolvem `nao_encontrado`.
- **CAG1.8** Dada a agenda em `America/Manaus` com a instalação (`assistente.fuso`, sessão do banco) em `America/Sao_Paulo` e o relógio em
  2026-12-10T03:30Z (quinta 00:30 em São Paulo, quarta 23:30 em Manaus), então "hoje" é quarta 09/12 para a agenda: o horizonte de 1 dia
  termina no fim de quinta 10/12 em Manaus (sem opção na sexta), o expediente e os feriados são lidos no fuso de Manaus, e o texto da
  primeira opção diz "quinta, 10/12, às 08:00" para o instante 2026-12-10T12:00Z.
- **CAG1.9** Dado um compromisso pendente com `pendente_ate` no passado, quando `expirarVencidos` roda (direto no teste; no laço de 60 s em
  produção), então ele fica `cancelado`, as ocupações saem, o evento `expirado` é gravado (origem `sistema`), `CompromissoExpirado` é
  publicado, e o horário volta à oferta; pendente ainda válido não muda; rodar de novo não grava outro evento.
- **CAG1.10** Com a função `agenda` desligada para o cliente (chave geral ligada) e com a chave geral desligada, uma mensagem processada
  pelo caminho do atendimento (DA7: webhook até a resposta, com a IA simulada) não lê nenhuma tabela `agenda_*`, e o pedido à IA e a
  resposta são os do golden de hoje.
- **CAG1.11** Dada a chave geral ligada, quando a equipe liga a função `agenda` para um cliente com dois números (o de menor id com horário
  e fuso próprios), então nasce uma agenda "Agenda" desativada, com o fuso e o expediente desse número, um recurso `profissional` com o
  nome do negócio e os dois números apontados; ligar de novo (desligar e ligar), chamar `garantirPadrao()` duas vezes ou em paralelo não
  cria nada a mais; desligar não apaga nada; número criado depois é apontado para a agenda; com a chave geral desligada, ligar a função
  não cria nada (e nenhuma tabela da agenda é tocada).
- **CAG1.12** As validações do Modelo recusam no código, com mensagem em português por campo, e no banco, pelo CHECK: nome vazio ou longo,
  pausa sem o par, pausa fora da duração ou com menos de 5 min antes/depois, duração fora de 5–480, passo fora da lista, faixa invertida
  ou sobreposta, fuso desconhecido, `confirmacao_hora` malformada, serviço e recurso de agendas diferentes, compromisso sem serviço e sem
  título, `fim ≤ inicio`.
- **CAG1.13** Ativar a agenda sem serviço ativo ou com expediente vazio é recusado com o motivo; com um serviço ativo e uma faixa, ativa.
- **CAG1.14** O mesmo `marcar` com a mesma `(conversa_id, wa_msg_id)` chamado duas vezes, em sequência ou simultâneo, resulta em um
  compromisso, uma ocupação e um evento, e as duas chamadas devolvem o mesmo compromisso.
- **CAG1.15** A máquina de estados recusa toda transição fora da tabela com `transicao_invalida`; atendido/falta antes do início é
  recusado; nenhuma origem marca no passado; a IA respeita `max_futuros_por_contato`, `ia_pode_marcar`, expediente, bloqueio,
  antecedência e horizonte (`fora_da_oferta`/`limite_de_futuros`/`servico_nao_marcavel_pela_ia`), e a equipe marca fora do expediente e
  em bloqueio (DA10).
- **CAG1.16** O texto de cada opção traz dia da semana, data e hora no fuso da agenda calculados no servidor e "com <nome>" só com mais de
  um profissional ativo (DA14); serviço sem recurso listado usa um profissional ativo qualquer, escolhido por `distribuicao`
  (`equilibrio`: menos minutos marcados no dia; `prioridade`: menor `ordem`).
- **CAG1.17** Retenção: com o prazo de 365 dias, o compromisso com `fim` há 365 dias e 1 segundo sai com ocupações, eventos e envios; o de
  exatamente 365 dias fica; bloqueios, esperas encerradas e reservas sem compromisso seguem a DA18; o mapa de contagens de
  `Retencao#expurgar` não muda; prazo fora de 30–3650 derruba a subida sem citar o valor.
- **CAG1.18** Exclusão do titular: depois de `DELETE /api/atendimento/contatos/{numero_id}/{jid}`, os compromissos da conversa e os sem
  conversa com o telefone do titular (com e sem o nono dígito) na agenda do número têm `contato_nome = '(apagado)'`, telefone nulo,
  observação vazia e `conversa_id` nulo, com horário, serviço, situação, ocupações e eventos intactos; compromissos de outro número ou
  outro telefone não mudam; a resposta da rota é idêntica à de hoje.
- **CAG1.19** A V44 sobe sobre a V43 sem mexer no que existe: cria `btree_gist` como o dono (não superusuário), as dez tabelas com RLS
  ligada e forçada e a política `isolamento_por_cliente`, os privilégios da aplicação (sem UPDATE/DELETE em `agenda_evento`), a restrição
  de exclusão e as FKs (apagar conversa anula `conversa_id`; apagar número tira o `agenda_numero`; apagar compromisso leva ocupações,
  eventos e envios); a imagem anterior sobe sobre o banco na 44 (elo 44 → 43).
- **CAG1.20** Arquitetura: o ArchUnit não ganha violação nova; `agenda` não depende de `atendimento` (só de `base.*` e da raiz de `numeros`); `agenda.domain` sem Spring/JDBC/HTTP; no `atendimento`, só `Retencao` e `DadosIniciaisParaAAgenda`
  dependem da `agenda`, e só da raiz dela.
- **CAG1.21** Nada muda fora da agenda: a suíte, os goldens e os testes de contrato passam sem alteração de expectativa (exceto as listas
  de tabelas e a linha nova do catálogo de Acessos do cliente); nenhuma rota nova; `HorarioComercial` devolve as mesmas mensagens; no
  perfil PESSOAL nenhum bean da agenda sobe.

## Testes exigidos

Integração com o PostgreSQL de teste (`PostgresDeTeste`, Testcontainers `postgres:16-alpine`), relógio injetado (`RelogioDeTeste`),
sem rede. Concorrência fora do contexto do Spring (o contexto de teste segura um pool pequeno): serviço montado sobre
`PostgresDeTeste.migrado().comoAppDoCliente(1)`, uma conexão por thread, partida simultânea por `CountDownLatch`.

- **CAG1.1** → `agenda/ConcorrenciaDaMarcacaoTest`: 50 threads, mesmo recurso e início; conta 1 sucesso, 49 `horario_ocupado`, e no banco
  1 compromisso, 1 ocupação, 1 evento. Quebra: 50 threads em recursos diferentes gravam 50.
- **CAG1.2** → `agenda/PausaDoServicoTest` (integração): as quatro combinações profissional/sala na pausa; motor e operação.
- **CAG1.3** → `agenda/domain/MotorDeHorariosCasosTest` (unidade, tabela de casos: expediente da agenda e do recurso, feriado, bloqueio de
  agenda e de recurso, antecedência, horizonte, cabe na faixa, faixas encostadas, intervalo do próprio e do anterior, dois tipos de
  recurso) e `agenda/MotorDeHorariosIntegracaoTest` (os mesmos cortes com o banco).
- **CAG1.4** → `agenda/domain/OfertaInteligenteTest` (unidade, tabela de casos: o 10:00 antes do 11:30, buraco menor que o menor serviço,
  2 por dia, consulta de um dia, período, recurso preferido, colados fora da grade da DA15).
- **CAG1.5** → `agenda/EncaixeTest`: encaixe da equipe grava; sem encaixe o banco recusa (`23P01`); IA com encaixe recusada no código e,
  por SQL direto, pelo CHECK.
- **CAG1.6** → `agenda/CancelarERemarcarTest`: cancelar libera e o motor volta a oferecer; remarcar para ocupado mantém o original;
  leitura concorrente (outra conexão em laço contando ocupações do compromisso durante 200 remarcações) nunca vê 0 nem 2 conjuntos.
- **CAG1.7** → `isolamento/AgendaEntreClientesTest`: por tabela, ler/alterar/inserir como o outro cliente; FKs compostas entre clientes;
  operações e motor com ids do outro cliente → `nao_encontrado`. Mais `CatalogoDoIsolamentoTest` (automático) e `IsolamentoNoBancoTest`
  com a semente das tabelas novas.
- **CAG1.8** → `agenda/FusoDaAgendaTest`: o cenário do CA com `RelogioDeTeste`; mais um caso com agenda em `America/Sao_Paulo` e instalação em `America/Manaus` (inverso).
- **CAG1.9** → `agenda/ExpiracaoDoPendenteTest`: chama `expirarVencidos()` direto; vencido, válido, rodar duas vezes, evento publicado
  (ouvinte de teste). `LacoDaExpiracao` só sobe com `tarefas-de-fundo` e a chave (teste de subida com as duas combinações).
- **CAG1.10** → (a) `arquitetura/AgendaForaDoCaminhoDoAtendimentoTest` (ArchUnit): nenhuma classe do `atendimento` além da lista fechada
  (`Retencao`, `DadosIniciaisParaAAgenda`) depende do pacote `agenda` (a AG4 acrescenta o ponto de entrada pelo portão); (b)
  `agenda/AtendimentoSemAgendaTest` (integração, `BaseDaNuvem` com a Anthropic falsa): com as tabelas da agenda semeadas, processa uma
  mensagem nos dois cenários (função desligada; chave desligada) e confere que `seq_scan + idx_scan` de cada `agenda_*` em
  `pg_stat_user_tables` não mudou (antes de ler: `pg_stat_force_next_flush()` na conexão da aplicação e `pg_stat_clear_snapshot()` na de
  leitura), e que o corpo do pedido à IA é o golden; controle: a mesma medição sobe quando o motor é chamado com o portão aberto (prova
  que a medida enxerga leitura).
- **CAG1.11** → `agenda/AgendaPadraoTest`: ligar pela rota `PUT /api/equipe/clientes/{id}/acessos/agenda` (sessão da equipe); estado
  criado; repetir (desligar/ligar), `garantirPadrao()` duas vezes e em 10 threads; número criado depois (`NumeroCriado`); chave desligada.
- **CAG1.12** → `agenda/domain/ValidacaoDaAgendaTest` (unidade, um caso por regra, mensagem por campo) e `agenda/ChecksDoBancoTest` (o
  mesmo valor inválido por SQL direto é recusado pelo CHECK/FK).
- **CAG1.13** → `agenda/AtivarAgendaTest`.
- **CAG1.14** → `agenda/IdempotenciaDaMarcacaoTest`: em sequência e com 10 threads.
- **CAG1.15** → `agenda/domain/MaquinaDeEstadosTest` (tabela completa de/para) e `agenda/RegrasPorOrigemTest` (integração: passado,
  limite de futuros, serviço não marcável, fora da oferta para a IA; equipe fora do expediente e em bloqueio).
- **CAG1.16** → `agenda/domain/TextoDaOpcaoTest` e `agenda/domain/DistribuicaoTest`.
- **CAG1.17** → `agenda/RetencaoDaAgendaTest` (via `Retencao#expurgar` com o relógio na borda: 365 dias exatos e 365 dias + 1 s; mapa de
  contagens igual ao de hoje) e um caso de subida com `assistente.agenda.retencao-dias` inválido.
- **CAG1.18** → `agenda/ExclusaoDoTitularNaAgendaTest` (pela rota de exclusão; titular com e sem nono dígito; outro telefone e outro
  número intocados; resposta igual ao golden da rota).
- **CAG1.19** → `base/cliente/MigracaoDaV44Test` (sobre a V43, como o dono não superusuário: extensão, tabelas, RLS, política, grants,
  exclusão, cascatas, `SET NULL (conversa_id)`) e `base/cliente/VoltaDaV44ParaV43Test`; `deploy/tests/test_flyway_no_rollback.py`.
- **CAG1.20** → regras 1 a 6 de `arquitetura/` sem entrada nova no `archunit_store` e `AgendaForaDoCaminhoDoAtendimentoTest`.
- **CAG1.21** → `python scripts/suite.py backend` verde com os goldens e contratos intocados; `atendimento` (testes de horário e de 422
  do config) verdes antes e depois do commit da extração (DA8); teste de subida no perfil PESSOAL sem bean da agenda.

## Verificação ponta a ponta
- `python scripts/suite.py backend` (mutex com os outros projetos) e, por módulo, `./mvnw.cmd -q -B test
  -Dtest=br.com.confirmia.assistente.agenda.**.*Test -Dsurefire.failIfNoSpecifiedTests=false`; `deploy/tests` (Python) para o elo e o
  label.
- Sem tela nem rota nesta entrega: o smoke é de banco. Depois do deploy (merge na `main`), nos dois bancos, como leitura:
  `SELECT extversion FROM pg_extension WHERE extname = 'btree_gist'` (1.7) e `SELECT max(version) FROM flyway_schema_history` (44); a
  saúde dos dois perfis (`/abner:pos-deploy`); um atendimento normal na conta de demonstração respondendo como antes (a chave
  `AGENDA_ATIVO` segue desligada na produção).
- Na conta de demonstração, só quando o dono ligar a chave: ligar a função `agenda` em Acessos do cliente e conferir, pela ficha
  técnica ou consulta de leitura, a agenda "Agenda" desativada, o recurso com o nome do negócio e os números apontados. O resto da
  verificação do pedido ("ligar a função, passar o assistente...") é da AG2/AG3.

## Riscos e deploy
1. **`btree_gist`** (risco 5 do pedido): conferido na produção em 01/12 16h (DA20): o Flyway usa `assistente_*_dono`, que é dono dos dois
   bancos; a extensão é confiável no PostgreSQL 16 e está disponível (1.7). Sem passo manual. Se um banco for restaurado com outro dono,
   a V44 falha na subida com `permission denied to create extension "btree_gist"` e o runbook manda criar a extensão como superusuário
   antes de subir de novo.
2. **Volta da imagem:** a V44 só acrescenta (extensão e tabelas que a imagem anterior não lê): elo 44 → 43; a extensão fica no banco
   depois da volta, sem efeito.
3. **Corrida de bloqueio** (DA16) e **limite de futuros** sem trava de banco (duas marcações da IA para o mesmo contato no mesmo instante
   podem passar do limite em 1; a AG4 marca sob o lock da conversa, garantia 8, o que fecha o caso).
4. **Extração do `HorarioSemanal`** (DA8): mexe em classe do atendimento; mitigado por commit só de mover, mensagens conferidas pelos
   testes atuais do 422 e do horário.
5. **Tamanho da migração:** dez tabelas de uma vez (decisão do pedido, para não espalhar o schema); o que a AG5–AG7 descobrir de
   diferente entra por migração própria, sem reescrever a V44.
