# AG2 — Agenda: configurar no painel do cliente

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (Princípios, D1 a D15, Modelo de dados, Motor e a
seção "AG2 — Configurar a agenda no painel do cliente"). Segunda das oito entregas (AG1 a AG8). Depende da AG1
(`docs/specs/ag1-agenda-banco-e-motor.md`, módulo `agenda`, V44) mergeada. Branch `spec-ag2-agenda-configurar`, a partir da `main` com a AG1.
Migração: **a próxima livre no momento da entrega** (hoje seria a **V45**; abaixo, "V45").

## Objetivo
Com a AG1, a agenda existe no banco e no motor, mas ninguém consegue configurá-la. Esta entrega dá ao cliente a tela
`cliente/agenda/configurar`: na primeira vez, um assistente em 4 passos (quem atende, serviços, horários, como a IA age) que termina em
"Ligar a agenda"; depois, a mesma configuração em abas, com o liga/desliga no topo. Quem atende sozinha liga a agenda informando só os
serviços e as durações, sem nunca ler a palavra "recurso". Tudo atrás da chave geral `assistente.agenda.ativo` e da função extra `agenda`.

## Decisões

Valem D1 a D15, os Princípios 1 a 7 do pedido e as decisões DA1 a DA22 da AG1. Abaixo, só o que esta entrega fecha ou muda.
**[código]** = o pedido diverge do código e vale o código; **[recomendação]** = escolha desta spec, que o dono pode rever.

- **DAG2.1 [código] — Prefixo das rotas: `/api/cliente/agenda/...`, não `/api/agenda/...`.** Todas as telas do painel do cliente usam
  `/api/cliente/...` (`/api/cliente/atendimento/{numero_id}`, `/api/cliente/usuarios`, `/api/cliente/relatorios`), e o catálogo de
  permissões, o `rotas-entre-clientes.json` e o "ver como" já tratam esse prefixo. O grupo da equipe (AG7) e a ficha da equipe (AG8) não
  usam rota REST do cliente.
- **DAG2.2 [código] — Configurar a agenda é `cliente_config`; a função `agenda` nasce na AG3.** O pedido manda "reuso de `cliente_config`
  para configurar". As rotas desta entrega entram em `cliente_config` (ver nos `GET`, editar no resto). A função de painel `agenda`
  (ver/editar) e a mudança dos perfis Recepção e Gestão ficam para a AG3, junto das rotas de operar a agenda: sem rota de operar,
  `CatalogoDePermissoes.Funcao.niveis()` não ofereceria o nível editar (AG1, DA2) e a grade dos perfis teria de mudar duas vezes. Emenda à
  AG1 DA2, que previa as duas coisas "na AG2". Consequência para o CAG2.3: nesta entrega a Recepção (sem `cliente_config`) não vê o item
  Agenda nem a configuração; "a Recepção opera a agenda" é critério da AG3 (CAG3.7).
- **DAG2.3 [recomendação] — Uma agenda por cliente nas rotas.** As rotas não levam o id da agenda: operam sobre a agenda do cliente
  (a de `criada_pelo_padrao`; sem ela, a de menor id). Mais de uma agenda é fora do escopo do pedido (tela de unidades); quando vier, a
  spec dela acrescenta `?agenda_id=` sem quebrar estas rotas.
- **DAG2.4 [recomendação] — Portão e 404.** Toda rota desta entrega chama `PortaoDaAgenda#exigir()` antes de ler qualquer tabela da agenda
  e traduz `agenda_desligada` em `404 {"detail": "Not Found"}` (chave geral desligada ou função extra desligada), como as rotas de
  relatório com a chave desligada. Sem a permissão (`cliente_config`), o 403 da barreira de permissões vem antes, como em toda rota.
- **DAG2.5 [recomendação] — Abrir a configuração garante a agenda padrão.** `GET /api/cliente/agenda/configuracao` chama
  `ConfiguracaoDaAgenda#garantirPadrao()` (idempotente, AG1 DA4/DA5) antes de ler: cobre o cliente que teve a função ligada com a chave
  geral desligada. É a única escrita num `GET`; no "ver como" em leitura ela continua permitida (é criação idempotente, sem dado digitado).
- **DAG2.6 [recomendação] — "Primeira vez" = a agenda nunca foi ligada.** Coluna nova `agenda.ligada_em timestamptz NULL`, gravada pelo
  `ativar` da AG1 na primeira ativação (`COALESCE(ligada_em, agora)`) e nunca limpa. Com `ligada_em` nula, a tela abre o assistente; senão,
  as abas. Desligar e ligar de novo não volta ao assistente. Quem sai no meio do assistente volta a ele, com o que já gravou preenchido,
  no passo de `?etapa=` (padrão: o primeiro), como o G2.
- **DAG2.7 [recomendação] — "3 telas" do CAG2.1 viram "4 passos, só um com digitação".** O pedido descreve 4 passos e diz "3 telas" no
  critério. Fica: para quem atende sozinha, os passos 1 (Quem atende: "Só eu" já marcado), 3 (Horários: copiados do número na criação da
  agenda) e 4 (Como a IA age: padrões do modelo) chegam preenchidos e passam com "Continuar"; só o passo 2 (serviços e durações) pede
  digitação. O CAG2.1 cobra isso e a ausência da palavra "recurso".
- **DAG2.8 [recomendação] — "Só eu" e "Mais de um profissional".** "Só eu" usa o recurso padrão (o `profissional` criado pelo
  `garantirPadrao`, com o nome do negócio, que a tela nunca mostra). "Mais de um profissional" pede a lista de nomes (1 a 20, 1–60
  caracteres): o **primeiro nome renomeia o recurso padrão** (mesmo id: o histórico continua ligado a ele) e os demais são criados, na ordem
  da lista (`ordem` 0, 1, 2...). Tirar um nome da lista desativa o recurso (nunca apaga). Voltar para "Só eu" com vários ativos desativa
  todos menos o de menor `ordem` (com o aviso de compromissos futuros, DAG2.12). "Temos salas ou aparelhos que limitam os horários" abre a
  lista de nome + tipo ("Sala" = `sala`, "Aparelho" = `equipamento`), mesmas regras.
- **DAG2.9 [recomendação] — Não dá para desativar o último profissional ativo.** Sem nenhum `profissional` ativo, nenhum serviço é
  oferecido (AG1 DA9). `PUT` que desativaria o último responde 422 `loc ["body","ativo"]`, "A agenda precisa de pelo menos uma pessoa que
  atende." Regra nova em `ConfiguracaoDaAgendaPadrao#salvarRecurso` (AG1), com teste.
- **DAG2.10 [recomendação] — Serviço "avançado".** Fechado por padrão em cada serviço. Campos: pausa (começa aos N min, dura M min; os dois
  ou nenhum), intervalo depois (0–120 min, rótulo "Tempo de arrumação depois"), "Quem faz" (só aparece com mais de um profissional
  ativo; nenhum marcado = qualquer um, AG1 DA9), "Sala ou aparelho necessário" (só aparece com sala/aparelho ativo; marcar dois do mesmo
  tipo = "um ou outro"), "A IA pode marcar este serviço" (padrão sim) e "Nota para a IA" (0–200, com o exemplo "Ex.: só depois de
  avaliação"). Duração: lista 15, 20, 30, 40, 45, 50, 60, 75, 90, 120, 150, 180, 240 e "Outra" (5–480).
- **DAG2.11 [recomendação] — "Sugerir a partir da base da IA" pela porta `SugestaoDeServicos`.** O texto da base e o cliente da Anthropic
  são do `atendimento`, e a `agenda` não depende dele (ADR-001, AG1 CAG1.20). A `agenda` define na raiz a porta
  `SugestaoDeServicos#sugerir(): ResultadoDaSugestao(List<String> nomes, String motivo)` e o `atendimento` a implementa
  (`atendimento/agenda/SugestaoDeServicosDaBase`): lê a seção "Serviços e preços" (`SecoesDaBase.ler(..., Secao.SERVICOS)`) da base do número de
  **menor id** apontado para a agenda que tenha essa seção não vazia; sem seção, devolve `nomes = []`, `motivo = "sem_servicos_na_base"` e
  **não chama o modelo**. Com seção: uma chamada ao modelo da memória (`MODELO_MEMORIA`, o mesmo da extração; barato) pelo
  `clienteDaNuvem`, com ferramenta forçada `sugerir_servicos {nomes: string[]}`, `max_tokens` 400, prazo 20 s; o texto da seção vai
  escapado dentro de `<servicos>` e o `system` manda listar só nomes de serviço que aparecem no texto, sem preço, sem inventar. Saída
  limpa no servidor: aparada, sem duplicata (sem acento/maiúscula), 1–80 caracteres, no máximo 20, sem os nomes que já são serviços da
  agenda. **Nada é gravado**: a tela mostra a lista com caixas de marcar; os marcados viram linhas novas do passo 2, **sem duração**, e só
  vão ao banco no "Continuar"/"Salvar" com a duração preenchida (CAG2.6).
- **DAG2.12 [recomendação] — Custo e freio da sugestão.** Cada chamada ao modelo grava uma linha em `uso` com `tipo = 'agenda_sugestao'`,
  `conversa_id` nulo e `jid = '-'` (o `CHECK` de `uso.tipo` ganha o valor na V45; `RegistroDeUso` ganha
  `registrarSemConversa(String modelo, String tipo, JsonNode usage)`). Limite de 5 sugestões por hora por cliente, contado em `uso`
  (sem estado em memória, AG1 DA22): a sexta devolve 429 `{"detail": "Você já pediu 5 sugestões na última hora. Digite os serviços ou tente
  mais tarde."}`. Falha ou prazo do modelo: 503 `{"detail": "Não deu para sugerir agora. Digite os serviços ou tente de novo."}`; o uso é
  gravado se a resposta trouxe `usage`. O texto da base e a resposta do modelo não vão a log.
- **DAG2.13 [recomendação] — Desativar com compromissos futuros.** As listas de serviços e de recursos do `GET` trazem
  `compromissos_futuros` (compromissos com `inicio > agora`, situação `pendente`, `marcado` ou `confirmado`, que usam o serviço ou ocupam o
  recurso). Ao desativar um com `compromissos_futuros > 0`, a tela confirma: "Há N compromissos marcados com <nome>. Eles continuam
  marcados; só não serão oferecidos horários novos." O servidor desativa e mantém os compromissos (não há recusa).
- **DAG2.14 [recomendação] — Fuso da agenda.** O passo Horários mostra o fuso (lista `FUSOS_DO_BRASIL` do `configurar`), que nasce o do
  número (AG1 DA5). Mudar o fuso não move compromissos (são `timestamptz`).
- **DAG2.15 [código] — O editor de horário vira componente.** O horário do número é editado dentro de `cliente/configurar.page.ts` (não há
  componente). O pedido diz "mesmo componente de horário já usado no número": o bloco (dias, faixas, "Preencher: seg a sex, 8h às 18h") é
  extraído para `cliente/editor-de-horario.ts` (`app-editor-de-horario`, `input` = faixas por dia, `output` = mudança), **em commit
  separado e sem mudar comportamento** (specs de `configurar` verdes antes e depois), e a agenda o reusa para a agenda e para cada
  profissional. Feriados da agenda: os do número copiados na criação; a edição de feriados fica como no número (sem tela nova nesta entrega).
- **DAG2.16 [recomendação] — Expediente por profissional.** No passo Horários, com mais de um profissional, cada um tem "Mesmo horário da
  agenda" (padrão; grava `expediente_json` nulo) ou "Horário próprio" (abre o editor). Sala e aparelho seguem o da agenda (sem tela).
- **DAG2.17 [recomendação] — Menu.** `GET /api/cliente/painel` manda o item `agenda-configurar` no `menu` quando o portão está aberto
  **e** a pessoa tem `cliente_config` editar. O casco mostra "Agenda" (ícone `pi-calendar`) no menu lateral e no "Mais" do celular,
  apontando para `/cliente/agenda/configurar`. Na AG3 o item passa a `agenda` (o calendário) para quem tem a função `agenda`. Sem o
  portão, o `menu` é o de hoje, byte a byte.
- **DAG2.18 [recomendação] — Os campos da AG5/AG6 já entram no passo 4.** Confirmação na véspera, lembrete no dia e lista de espera são
  gravados desde já (colunas da V44) e aparecem na tela, como o pedido manda. Até a AG5/AG6, gravar não envia nada; a chave geral segue
  desligada em produção (ver "Perguntas para o dono").
- **DAG2.19 [recomendação] — Gravação por item.** O assistente e as abas gravam cada recurso e cada serviço na sua rota (`POST` novo, `PUT`
  existente), em sequência, para o 422 apontar o campo da linha certa; o passo só avança com tudo gravado. As regras da agenda (passo 4,
  expediente, fuso) vão num `PUT` parcial (só os campos enviados), como o `PUT /api/cliente/atendimento/{numero_id}`.

## Escopo

1. **Migração V45** (`V45__agenda_configurar.sql`): `ALTER TABLE agenda ADD COLUMN ligada_em timestamptz`; troca do `CHECK` de `uso.tipo`
   pela lista atual mais `'agenda_sugestao'`; `Dockerfile` (label 45); elo `45) echo 44 ;;` em `deploy/vps/atualizar-java.sh` (só acrescenta
   coluna nula e relaxa um CHECK: a imagem anterior ignora) e `deploy/tests/test_flyway_no_rollback.py`.
2. **Módulo `agenda`, camada `api/`** (nova): `ConfiguracaoDaAgendaController` com as rotas da tabela abaixo, DTOs de entrada e saída em
   `snake_case`, `ErrosDeValidacao` (AG1) traduzido em 422 no formato de hoje (`ErroDeValidacao`/`ErroDeCampo` de `base.erro`:
   `{"detail": [{"loc": ["body", "<campo>"], "msg": "<mensagem em português>", "type": "value_error"}]}`), `ErroDaAgenda` traduzido
   (`agenda_desligada` → 404, `nao_encontrado` → 404).
3. **Raiz do módulo `agenda`** (API pública, acréscimos): `ConsultasDaAgenda` (interface) com `VisaoDaConfiguracao configuracao()`;
   records `VisaoDaConfiguracao(Agenda agenda, @Nullable Instant ligadaEm, List<RecursoComUso> recursos, List<ServicoComUso> servicos)`,
   `RecursoComUso(Recurso recurso, long compromissosFuturos)`, `ServicoComUso(Servico servico, long compromissosFuturos)`; porta
   `SugestaoDeServicos` e record `ResultadoDaSugestao`. `ConfiguracaoDaAgendaPadrao#ativar` grava `ligada_em` (DAG2.6) e
   `#salvarRecurso` recusa o último profissional (DAG2.9).
4. **`atendimento/agenda/SugestaoDeServicosDaBase`** (DAG2.11, DAG2.12) e `custos/RegistroDeUso#registrarSemConversa`.
5. **Menu**: `cliente/PainelDoCliente#menu` com `agenda-configurar` (DAG2.17).
6. **Permissões**: as rotas novas em `cliente_config` no `CatalogoDePermissoes` (ver: os `GET`; editar: o resto).
7. **Contrato**: as rotas em `docs/contrato/openapi-atendimento.json` (descrição, parâmetros, corpos `AgendaConfigIn`, `RecursoDaAgendaIn`,
   `ServicoDaAgendaIn`, status 200/201/404/409/422/429/503), golden por rota (`GoldenAtendimentoTest`), `rotas-entre-clientes.json`
   (classe de cada rota). `openapi-pessoal.json` não muda (beans `@NoPerfilAtendimento`).
8. **Front**: rota `cliente/agenda/configurar`, página com assistente e abas, os quatro passos como componentes, serviço HTTP, tipos,
   item de menu, extração do editor de horário (DAG2.15).
9. **Testes** da seção "Testes exigidos".

### Rotas (todas sob o portão, DAG2.4; função `cliente_config`)

| Método e rota | Nível | Corpo | Resposta |
|---|---|---|---|
| `GET /api/cliente/agenda/configuracao` | ver | — | 200 `ConfiguracaoDaAgendaOut` (abaixo); chama `garantirPadrao()` antes (DAG2.5) |
| `PUT /api/cliente/agenda/configuracao` | editar | `AgendaConfigIn` (parcial) | 200 `ConfiguracaoDaAgendaOut`; 422 por campo |
| `POST /api/cliente/agenda/recursos` | editar | `RecursoDaAgendaIn` | 201 `RecursoOut`; 422 |
| `PUT /api/cliente/agenda/recursos/{id}` | editar | `RecursoDaAgendaIn` (parcial; `tipo` não muda: 422 se vier diferente) | 200 `RecursoOut`; 404 (outro cliente/inexistente); 422 (inclusive DAG2.9) |
| `POST /api/cliente/agenda/servicos` | editar | `ServicoDaAgendaIn` | 201 `ServicoOut`; 422 |
| `PUT /api/cliente/agenda/servicos/{id}` | editar | `ServicoDaAgendaIn` (parcial) | 200 `ServicoOut`; 404; 422 |
| `POST /api/cliente/agenda/ligar` | editar | — | 200 `{"ativa": true, "ligada_em": "..."}`; 422 `{"detail": "Para ligar a agenda, cadastre pelo menos um serviço e um horário."}` com o motivo da AG1 |
| `POST /api/cliente/agenda/desligar` | editar | — | 200 `{"ativa": false, "ligada_em": "..."}` (dados ficam) |
| `POST /api/cliente/agenda/servicos/sugestao` | editar | — | 200 `{"nomes": [...], "motivo": null \| "sem_servicos_na_base"}`; 429; 503 |

DTOs (JSON, `snake_case`; instantes em ISO-8601 com o deslocamento do fuso da agenda):
- `ConfiguracaoDaAgendaOut`: `{"agenda": {nome, fuso, expediente (objeto no formato do horario_json), ativa, ligada_em, modo_ia,
  antecedencia_min, horizonte_dias, passo_min, ofertas, max_futuros_por_contato, ia_altera_ate_horas, distribuicao, sugerir_apos_faltas,
  pendente_validade_min, confirmacao_ativa, confirmacao_hora, lembrete_min_antes, lista_de_espera, texto_confirmacao, texto_lembrete},
  "recursos": [RecursoOut], "servicos": [ServicoOut], "fusos": [...]}`. Sem o id da agenda (DAG2.3).
- `RecursoOut`: `{id, tipo, nome, expediente (objeto ou null), ordem, ativo, compromissos_futuros}`.
- `ServicoOut`: `{id, nome, duracao_min, pausa_inicio_min, pausa_min, intervalo_depois_min, ia_pode_marcar, nota_para_ia, ativo,
  recurso_ids, compromissos_futuros}`.
- `AgendaConfigIn`: qualquer subconjunto dos campos de `agenda` acima, menos `ativa` e `ligada_em` (ligar/desligar têm rota própria). O
  `nome` da agenda não aparece na tela (fica "Agenda").
- `RecursoDaAgendaIn`: `{tipo, nome, expediente, ordem, ativo}`. `ServicoDaAgendaIn`: `{nome, duracao_min, pausa_inicio_min, pausa_min,
  intervalo_depois_min, ia_pode_marcar, nota_para_ia, ativo, recurso_ids}`; `recurso_ids` de outra agenda/cliente → 422
  `loc ["body","recurso_ids"]`.

### Telas (front)

- **Rota** `cliente/agenda/configurar` em `app.routes.ts`: `data: { funcao: 'cliente_config' }`, `canDeactivate: [alteracoesPendentesGuard]`,
  título "Agenda".
- **Assistente** (com `ligada_em` nula), indicador de passos igual ao G2/U5 (`cliente-etapas`, `aria-current="step"`, `?etapa=`):
  1. **Quem atende** (`passo-quem-atende.ts`): rádio "Só eu" (padrão) / "Mais de um profissional" (lista de nomes com "Adicionar" e
     remover); caixa "Temos salas ou aparelhos que limitam os horários" (lista nome + tipo). Texto de apoio: "Se você atende sozinha, é só
     continuar."
  2. **Serviços** (`passo-servicos.ts`): linhas nome + duração; "Adicionar serviço"; "Mais opções" por linha (DAG2.10); botão
     "Sugerir a partir da base da IA" (DAG2.11; some quando a resposta é `sem_servicos_na_base`, com a frase "A base da IA ainda não tem
     a seção Serviços e preços."). Pelo menos um serviço para continuar.
  3. **Horários** (`passo-horarios.ts`): fuso; `app-editor-de-horario` da agenda (frase: "Os horários em que a agenda aceita marcação. A
     IA continua respondendo fora deles."); com mais de um profissional, um bloco por profissional (DAG2.16).
  4. **Como a IA age** (`passo-ia-e-avisos.ts`): "Marcar sozinha" (`marca`, padrão) / "Só sugerir; a equipe confirma" (`sugere`) / "Não usar
     a agenda" (`desligada`); antecedência mínima (sem mínimo, 30 min, 1 h, 2 h, 4 h, 1 dia, 2 dias); até quantos dias à frente (7, 15, 30,
     60, 90); quantas opções oferecer (1 a 4); confirmação na véspera (sim/não e hora); lembrete no dia (desligado, 1 h, 2 h, 3 h antes);
     lista de espera (sim/não). Fecha com **"Ligar a agenda"** (desabilitado com o motivo visível enquanto não houver serviço ativo ou faixa
     no expediente).
- **Abas** (com `ligada_em` preenchida): "Serviços", "Quem atende", "Horários", "IA e avisos", cada uma com o mesmo componente do passo e
  "Salvar". No topo: `app-switch` "Agenda ligada" (desligar pede confirmação: "A IA deixa de marcar horários. Os compromissos ficam.") e o
  aviso fixo: "Com a agenda ligada, marque aqui também o que combinar por telefone, para a IA não oferecer horário ocupado."
- **Erros**: o 422 aparece junto do campo da linha (`mensagemErro`/`foco-erro`), nunca só no topo; validações locais iguais às do servidor
  (pausa fora da duração, faixa invertida, duração fora de 5–480) avisam antes de gravar.
- **Vocabulário**: nenhum texto visível diz "recurso"; "profissional", "sala", "aparelho", "quem atende".
- **Casco**: item `agenda-configurar` em `ITENS_DO_MAIS` e no bloco do menu lateral, rótulo "Agenda", ícone `pi-calendar`.

## Fora do escopo
- Calendário, marcar à mão, ações em compromisso, bloqueios, cartão na conversa e Início (AG3). Função de painel `agenda` e perfis (AG3, DAG2.2).
- Ferramentas da IA, `<regras_da_agenda>`, modo `sugere` aplicado (AG4). Envio de confirmação/lembrete e edição dos textos deles
  (`texto_confirmacao`, `texto_lembrete`: a API aceita; a tela é da AG5). Lista de espera em funcionamento (AG6). Grupo e avisos (AG7).
- Segunda agenda, mover número entre agendas, edição de feriados próprios da agenda, `passo_min`, `distribuicao`, `ia_altera_ate_horas`,
  `max_futuros_por_contato`, `sugerir_apos_faltas` e `pendente_validade_min` na tela (a API aceita; ficam nos padrões do modelo).
- Sugerir durações pela IA; ler outra seção da base além de "Serviços e preços".

## Arquivos e interfaces

Migração e deploy: `src/main/resources/db/migration/V45__agenda_configurar.sql`; `Dockerfile`; `deploy/vps/atualizar-java.sh`;
`deploy/tests/test_flyway_no_rollback.py`.

Back (novos):
- `agenda/ConsultasDaAgenda.java`, `agenda/VisaoDaConfiguracao.java`, `agenda/RecursoComUso.java`, `agenda/ServicoComUso.java`,
  `agenda/SugestaoDeServicos.java`, `agenda/ResultadoDaSugestao.java` (raiz).
- `agenda/application/ConsultasDaAgendaPadrao.java`.
- `agenda/api/ConfiguracaoDaAgendaController.java`, `agenda/api/ConfiguracaoDaAgendaJson.java` (DTOs e conversão),
  `agenda/api/TratadorDosErrosDaAgenda.java` (`@RestControllerAdvice` restrito ao pacote `agenda.api`).
- `atendimento/agenda/SugestaoDeServicosDaBase.java`.

Back (alterados):
- `agenda/application/ConfiguracaoDaAgendaPadrao.java` (DAG2.6, DAG2.9); `agenda/infra/RepositorioDaAgenda.java` (`ligada_em`, contagens
  de futuros por serviço e recurso).
- `custos/RegistroDeUso.java` (`registrarSemConversa`).
- `cliente/PainelDoCliente.java` (menu, DAG2.17).
- `base/seguranca/CatalogoDePermissoes.java` (rotas em `cliente_config`).
- `arquitetura/AgendaForaDoCaminhoDoAtendimentoTest` (lista fechada ganha `SugestaoDeServicosDaBase`).
- `docs/contrato/openapi-atendimento.json`; `src/test/resources/isolamento/rotas-entre-clientes.json`; mapa do `GoldenAtendimentoTest`.

Front (novos), em `frontend/src/app/cliente/agenda/`:
- `agenda.tipos.ts` (interfaces dos DTOs), `agenda-config.service.ts` (HTTP das 9 rotas), `configurar-agenda.page.ts` (assistente e abas),
  `passo-quem-atende.ts`, `passo-servicos.ts`, `servico-avancado.ts`, `passo-horarios.ts`, `passo-ia-e-avisos.ts`, `sugestao-de-servicos.ts`
  (diálogo da sugestão).
- `frontend/src/app/cliente/editor-de-horario.ts` (extraído de `configurar.page.ts`, DAG2.15).

Front (alterados): `app.routes.ts`; `cliente/shell-do-cliente.ts` (item); `cliente/painel-do-cliente.service.ts` (tipo do `menu`);
`cliente/configurar.page.ts` (usa o editor extraído).

## Critérios de aceite

Os seis do pedido (CAG2.1 a CAG2.6) com o cenário fechado e os que faltavam para cobrir o escopo (CAG2.7 a CAG2.16).

- **CAG2.1** Dado um cliente com a função `agenda` ligada (chave geral ligada), um número com horário seg–sex 08:00–18:00 e o responsável
  logado, quando ele abre Agenda, deixa "Só eu", cadastra "Limpeza de pele" (60 min) e "Design de sobrancelha" (30 min) e avança os passos
  3 e 4 sem mexer, então "Ligar a agenda" grava a agenda ativa com dois serviços ativos, o expediente igual ao do número, um único
  profissional ativo, `modo_ia = 'marca'` e os demais padrões; em nenhum passo, rótulo, mensagem ou `aria-label` aparece a palavra "recurso".
- **CAG2.2** As validações do modelo aparecem em português junto do campo, vindas do servidor (422 `loc` → campo) e também antes de gravar:
  pausa sem o par, pausa fora da duração ou com menos de 5 min antes/depois, duração fora de 5–480, faixa invertida ou sobreposta, nome
  vazio ou longo, nota para a IA acima de 200; nada é gravado no item recusado.
- **CAG2.3** Responsável e Gestão (`cliente_config` editar) veem o item Agenda e configuram; Recepção (sem `cliente_config`) não vê o item, e
  as rotas desta entrega respondem 403 a ela; quem tem `cliente_config` ver lê a configuração e recebe 403 ao gravar, e a tela mostra os
  campos sem "Salvar".
- **CAG2.4** Com a função extra `agenda` desligada para o cliente, ou com a chave geral desligada, todas as rotas desta entrega respondem
  404 (sem ler tabela da agenda), o `menu` de `GET /api/cliente/painel` é o de hoje (golden) e `/cliente/agenda/configurar` mostra
  "Página não encontrada".
- **CAG2.5** Em 360 px de largura, os quatro passos e as quatro abas não têm rolagem horizontal; o editor de horário, a lista de serviços com
  "Mais opções" aberto e o diálogo da sugestão cabem na largura.
- **CAG2.6** A sugestão nunca grava: depois de `POST /api/cliente/agenda/servicos/sugestao`, a tabela `agenda_servico` não muda; os nomes
  escolhidos só viram serviço depois de preenchida a duração e salvo o passo; cada chamada ao modelo grava uma linha em `uso` com
  `tipo = 'agenda_sugestao'`, `conversa_id` nulo, modelo e tokens; sem a seção "Serviços e preços", nenhuma chamada e nenhuma linha.
- **CAG2.7** O primeiro `GET /api/cliente/agenda/configuracao` de um cliente sem agenda (função ligada com a chave desligada) cria a agenda
  padrão; chamado de novo ou em paralelo, não cria nada a mais. Com `ligada_em` nula a tela abre o assistente; depois de ligar uma vez, abre
  as abas, mesmo com a agenda desligada.
- **CAG2.8** "Mais de um profissional" com "Carla" e "Bia": o recurso padrão passa a se chamar "Carla" (mesmo id) e "Bia" é criada com
  `ordem = 1`; "Horário próprio" para a Bia (ter e qui, 09:00–17:00) grava o expediente dela e "Mesmo horário da agenda" grava nulo; tirar a
  Bia da lista a desativa; salas e aparelhos são criados com o tipo certo.
- **CAG2.9** O "Mais opções" de um serviço grava e relê pausa, intervalo depois, quem faz, sala/aparelho, "a IA pode marcar" e a nota;
  "Quem faz" só aparece com mais de um profissional ativo e "Sala ou aparelho" só com sala/aparelho ativo.
- **CAG2.10** "Ligar a agenda" sem serviço ativo ou com expediente vazio fica desabilitado com o motivo, e a rota responde 422 com o motivo;
  desligar pelo topo das abas pede confirmação e mantém serviços, recursos e compromissos; o aviso fixo sobre marcar o que foi combinado por
  telefone aparece nas abas.
- **CAG2.11** Desativar serviço ou profissional com compromissos futuros mostra a contagem antes e, confirmado, desativa sem tocar nos
  compromissos (situação, ocupações e horário iguais).
- **CAG2.12** Desativar o último profissional ativo responde 422 com "A agenda precisa de pelo menos uma pessoa que atende." e nada muda.
- **CAG2.13** Um cliente não lê nem grava a configuração de outro: `PUT` de recurso ou serviço com id de outro cliente responde 404,
  `recurso_ids` de outro cliente responde 422, e a sugestão lê só a base dos números do próprio cliente.
- **CAG2.14** Sugestão: a sexta chamada na mesma hora responde 429 sem chamar o modelo; falha ou prazo do modelo responde 503 com a mensagem
  da DAG2.12; nenhum log leva o texto da base nem a resposta do modelo.
- **CAG2.15** Contrato: as 9 rotas estão em `openapi-atendimento.json` e o `ContratoDasRotasAtendimentoTest` passa; o perfil PESSOAL não
  registra nenhuma delas (`ContratoDasRotasPessoalTest` igual); `rotas-entre-clientes.json` classifica cada uma; golden por rota.
- **CAG2.16** Nada muda fora da agenda: a extração do editor de horário não muda a tela Configurar a IA (specs `spec-configurar`,
  `spec-g2-configurar-por-etapas` e `specu5-configurar-passos` verdes antes e depois do commit de extração); a V45 sobe sobre a V44, a
  imagem anterior sobe sobre o banco na 45 (elo 45 → 44), e o `uso` aceita os tipos de antes; a suíte e os goldens das outras rotas não mudam.

## Testes exigidos

Back: integração com o PostgreSQL de teste (`TesteDeIntegracao`, `PostgresDeTeste`), Anthropic falsa em loopback (`application-test.yml`;
`SemRedeTest` igual), relógio injetado. Front: Vitest/Angular `TestBed`, `HttpTestingController`, dados sintéticos.

- **CAG2.1** → `cliente/agenda/spec-ag2-assistente.spec.ts` (o caminho "Só eu" passo a passo; varredura do DOM inteiro de cada passo, inclusive
  `aria-label` e `title`, sem "recurso"); `agenda/api/AssistenteDaAgendaRotasTest` (a sequência de chamadas da tela pelas rotas: estado
  final no banco).
- **CAG2.2** → `spec-ag2-validacoes.spec.ts` (cada regra local, e o 422 do servidor posto no campo da linha certa);
  `agenda/api/ValidacaoDasRotasDaAgendaTest` (cada regra → 422 com o `loc` e a mensagem, nada gravado).
- **CAG2.3** → `agenda/api/PermissoesDaConfiguracaoDaAgendaTest` (responsável, Gestão, Recepção, `cliente_config` ver: status por rota; o
  `menu` de cada um); `spec-ag2-permissoes.spec.ts` (sem "Salvar" com ver).
- **CAG2.4** → `agenda/api/AgendaDesligadaRotasTest` (chave e função, cada rota → 404; leitura de `pg_stat_user_tables` das `agenda_*` igual,
  como o CAG1.10; `menu` igual ao golden); `spec-ag2-menu.spec.ts` (item só com `agenda-configurar` no menu).
- **CAG2.5** → `spec-ag2-celular.spec.ts` (media query estreita: estrutura e regras de CSS sem largura fixa, como `spec-q3-celular`) e as
  capturas a 360 px do smoke.
- **CAG2.6** → `agenda/api/SugestaoDeServicosTest` (Anthropic falsa: tabela `agenda_servico` igual depois; linha em `uso`; sem seção = zero
  chamadas à falsa e zero linhas; nomes limpos, sem duplicata, sem os já cadastrados, no máximo 20); `atendimento/agenda/SugestaoDeServicosDaBaseTest`
  (escolha do número de menor id com a seção; corpo do pedido com a ferramenta forçada); `spec-ag2-sugestao.spec.ts` (marcados viram
  linhas sem duração; "Continuar" bloqueado até preencher).
- **CAG2.7** → `agenda/api/AgendaPadraoPelaTelaTest` (GET cria; 2 vezes e 10 threads: uma agenda); `spec-ag2-assistente-ou-abas.spec.ts`.
- **CAG2.8** → `agenda/api/QuemAtendeRotasTest` e `spec-ag2-quem-atende.spec.ts`.
- **CAG2.9** → `agenda/api/ServicoAvancadoRotasTest` (ida e volta de todos os campos) e `spec-ag2-servicos.spec.ts`.
- **CAG2.10** → `agenda/api/LigarEDesligarRotasTest` (422 sem serviço/expediente; `ligada_em` gravada uma vez; desligar mantém tudo) e
  `spec-ag2-abas.spec.ts` (confirmação, aviso fixo).
- **CAG2.11** → `agenda/api/DesativarComFuturosTest` (compromissos semeados por `OperacoesDaAgenda#marcar`; contagem no GET; desativar não
  mexe neles) e `spec-ag2-desativar.spec.ts`.
- **CAG2.12** → `agenda/api/UltimoProfissionalTest`.
- **CAG2.13** → `isolamento/AgendaConfigEntreClientesTest` e `RotasEntreClientesAtendimentoTest` (catálogo atualizado).
- **CAG2.14** → `agenda/api/SugestaoDeServicosTest` (limite contado em `uso`, relógio na borda da hora; falsa com erro e com atraso;
  captura de log sem o texto).
- **CAG2.15** → `ContratoDasRotasAtendimentoTest`, `ContratoDasRotasPessoalTest`, `GoldenAtendimentoTest`, `CatalogoDePermissoesAtendimentoTest`.
- **CAG2.16** → specs de `configurar` (antes e depois do commit de extração), `base/cliente/MigracaoDaV45Test`, `VoltaDaV45ParaV44Test`,
  `deploy/tests/test_flyway_no_rollback.py`, `python scripts/suite.py tudo`.

## Verificação ponta a ponta
- `python scripts/suite.py tudo` (backend e front, mutex); por módulo: `./mvnw.cmd -q -B test
  -Dtest=br.com.confirmia.assistente.agenda.**.*Test -Dsurefire.failIfNoSpecifiedTests=false`; `npm test` em `frontend/` para os
  `spec-ag2-*`; `npm run build` do front.
- **Smoke local** (perfil ATENDIMENTO, `AGENDA_ATIVO=true`, Anthropic falsa): ligar a função `agenda` em Acessos do cliente; como
  responsável da conta de demonstração, passar o assistente como "Só eu" com 2 serviços e ligar; reabrir (abas); "Mais de um profissional"
  com 2 nomes e horário próprio para um; "Sugerir a partir da base da IA"; desligar e ligar. Capturas a 360 px e a 1280 px de cada passo e
  de cada aba, anexadas ao PR. Como Recepção: sem o item Agenda.
- **Depois do deploy** (merge = deploy; `AGENDA_ATIVO` segue desligada em produção): `/abner:pos-deploy` nos dois perfis;
  `SELECT max(version) FROM flyway_schema_history` = 45; `GET /api/cliente/painel` da conta de demonstração sem o item novo.

## Perguntas para o dono
- **Ligar para um cliente real antes da AG5/AG6?** O passo 4 já mostra confirmação na véspera, lembrete e lista de espera (DAG2.18), que só
  passam a enviar na AG5/AG6. Recomendação: ligar a chave `AGENDA_ATIVO` para cliente real só depois da AG4 e avisar no roteiro da
  implantação que esses três avisos "começam a sair em breve"; se preferir, a AG2 esconde os três campos até a AG5/AG6 (mudança pequena).

## Notas de alinhamento com a AG1 e a AG4 a AG8
- **AG1:** esta entrega acrescenta à raiz da `agenda` a interface `ConsultasDaAgenda` (leituras); a AG3, a AG4, a AG5, a AG6 e a AG7 só a
  estendem (a AG4 a chama de "interface nova" porque foi escrita antes de saber disso: vale a criada aqui). Emenda à DA2 da AG1 (DAG2.2).
- **Pacote da cola:** o que o `atendimento` implementa para a agenda mora em `atendimento/agenda/` (o mesmo pacote que a AG4 usa).
  `AgendaForaDoCaminhoDoAtendimentoTest` (AG1) passa a aceitar, além de `Retencao` e `DadosIniciaisParaAAgenda`, as classes de
  `atendimento.agenda` listadas por nome (aqui, `SugestaoDeServicosDaBase`); a AG4 generaliza para o pacote.
- **Migrações:** AG1 = V44, AG2 = V45, AG3 = V46 (cada uma reserva a próxima livre ao abrir a branch); a AG4 fica com a seguinte.
- **`uso`:** `RegistroDeUso#registrarSemConversa` nasce aqui e a AG7 o reusa (tipo `agenda_comando`, na migração dela).
