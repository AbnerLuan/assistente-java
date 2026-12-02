# AG3 — Agenda: calendário no painel do cliente

Origem: pedido do dono de 01/12/2026, `docs/pedidos/2026-12-01-agenda/spec-ag-agenda.md` (Princípios, D1 a D15, Modelo de dados, Motor e a
seção "AG3 — Calendário no painel do cliente"). Terceira das oito entregas. Depende da AG1 (`docs/specs/ag1-agenda-banco-e-motor.md`) e da AG2
(`docs/specs/ag2-agenda-configurar.md`) mergeadas. Branch `spec-ag3-agenda-calendario`, a partir da `main` com a AG2. Migração: **a próxima
livre no momento da entrega** (hoje seria a **V46**; abaixo, "V46").

## Objetivo
Com a AG2 o cliente configura e liga a agenda, mas não a vê nem a opera. Esta entrega dá a tela `cliente/agenda`: calendário em Dia (uma
coluna por profissional), Semana (um por vez) e Lista (padrão no celular e alternativa acessível), onde a equipe marca à mão, move,
cancela, confirma presença, marca atendido ou falta, aprova pendentes e bloqueia horários, tudo pelo mesmo motor e pelas mesmas operações
da AG1, para que a IA (AG4) nunca ofereça horário ocupado. Ganha também o cartão "Horários" na conversa e os números da agenda no Início.

## Decisões

Valem D1 a D15, os Princípios 1 a 7 do pedido, DA1 a DA22 da AG1 e DAG2.1 a DAG2.19 da AG2 (rotas em `/api/cliente/agenda/...`, uma agenda
por cliente nas rotas, portão → 404). Abaixo, só o que esta entrega fecha ou muda. **[código]** = vale o código; **[recomendação]** = escolha
desta spec, que o dono pode rever.

- **DAG3.1 [código] — A função de painel `agenda` nasce aqui** (emenda à AG1 DA2 e à AG2 DAG2.2). `CatalogoDePermissoes` ganha
  `agenda` ("Agenda", perfil ATENDIMENTO, módulo `atendimento`): **ver** = os `GET` desta entrega; **editar** = os `POST`/`DELETE`. Não é
  função técnica (`FuncoesDoCliente.TECNICAS` não muda). `PerfisDaEquipe`: Recepção e Gestão ganham `agenda` editar; `PropriedadesDaConta`
  (`permissoes-do-responsavel`) ganha `agenda:editar`. A V46 grava `agenda` editar para **todo usuário de cliente (tenant ≠ 1) que tem
  `atendimento_conversas` editar** (Recepção, Gestão, responsável e grades personalizadas de quem atende conversas), no molde da V20
  (`NO FORCE` só na transação). Sem isso, `PerfisDaEquipe.perfilDe` passaria a ver os usuários de hoje como `personalizado`. A imagem
  anterior ignora função desconhecida (`Permissoes#efetivas` filtra por `CatalogoDePermissoes.FUNCOES`): elo 46 → 45.
- **DAG3.2 [recomendação] — Menu.** Com o portão aberto: quem tem `agenda` (qualquer nível) recebe o item `agenda` →
  `/cliente/agenda`; quem não tem `agenda` mas tem `cliente_config` editar recebe `agenda-configurar` (AG2). O calendário mostra o botão
  "Configurar" só com `pode_configurar` (= `cliente_config` editar). O item fica no menu lateral, logo depois de "Esperando você", e no
  "Mais" do celular; a barra de baixo continua com 3 itens e o "Mais" (Q3), e o Início ganha o cartão que leva à agenda (DAG3.13).
- **DAG3.3 [recomendação] — Fuso na borda, pelo servidor.** As rotas recebem datas `YYYY-MM-DD` e horas `YYYY-MM-DDTHH:MM` **no fuso da
  agenda** e devolvem instantes em ISO-8601 com o deslocamento do fuso da agenda (ex.: `2026-12-10T08:00:00-04:00`), mais `data_local` e
  `hora_local` prontos. O front desenha a grade com esses campos e nunca usa o fuso do navegador para posicionar nada (`Intl` com
  `timeZone` da agenda só para a linha do "agora"). Hora local inexistente ou ambígua no fuso → 422 `loc ["body","inicio"]`.
- **DAG3.4 [recomendação] — Prévia antes de gravar.** `POST /api/cliente/agenda/compromissos/previa` recebe o mesmo corpo de marcar (e
  `compromisso_id` quando é para mover) e **não grava**: devolve o fim, os recursos que a marcação usaria (completando "qualquer" pela mesma
  regra de `marcar`, AG1 DA9/`distribuicao`), os **conflitos** (compromissos que ocupam esses recursos no período: hora, nome do contato,
  serviço, quem atende) e os **avisos** `fora_do_expediente`, `em_bloqueio` e `fora_do_expediente_de_quem_atende`. A equipe pode marcar com
  aviso (AG1 DA10); conflito só passa com `encaixe` (CAG3.2). O `POST` de marcar/mover reconfere dentro da transação: o 409 traz os
  mesmos `conflitos` e as `alternativas` do motor. Na raiz: `ConsultasDaAgenda#previa(PedidoDeMarcacao, @Nullable Long compromissoMovido)`.
- **DAG3.5 [código] — Mover com encaixe.** O `remarcar` da AG1 não aceita `encaixe`. `OperacoesDaAgenda` ganha
  `remarcar(long compromissoId, Instant novoInicio, @Nullable Map<Tipo,Long> recursos, boolean encaixe, Autor autor)`; a assinatura antiga
  delega com `false`. `encaixe` com `Autor.origem() == IA` → `encaixe_so_da_equipe` (como em `marcar`).
- **DAG3.6 [recomendação] — Sugestões do motor para a equipe.** O diálogo de marcar e o de mover pedem ao motor até 8 opções do dia
  escolhido (`ConsultaDeHorarios` de um dia só, portanto sem o limite de 2 por dia; `recursoPreferido` = quem atende escolhido) e mostram
  também o campo "Outro horário" (hora livre, de 5 em 5 min). As sugestões seguem as regras de oferta (antecedência, expediente); o horário
  digitado segue as da equipe (DA10). Compromisso livre (sem serviço) não tem sugestões: só hora digitada.
- **DAG3.7 [recomendação] — Contato do compromisso.** (a) **Da conversa:** a busca usa a rota que já existe,
  `GET /api/atendimento/conversas?busca=` (nome sem acento e telefone com/sem o nono dígito, U5 lote 6); sem `atendimento_conversas` ver, a
  busca some e só "Contato novo" fica. O servidor lê nome e telefone da conversa pela porta `ContatosParaAAgenda` (raiz da `agenda`,
  implementada por `atendimento/agenda/ContatosParaAAgendaDoAtendimento`: `Optional<ContatoDaConversa> daConversa(long conversaId)` → apelido ou
  nome do WhatsApp, telefone do jid), só de conversa de número apontado para a agenda; outra → 422 `loc ["body","contato","conversa_id"]`.
  O nome pode ser trocado na tela (1–120). (b) **Contato novo:** nome (1–120) e telefone opcional com a máscara de `mascara-do-telefone.ts`
  (gravado só em dígitos, com o `55` no Brasil, 8–20 dígitos). Contato novo não cria conversa nesta entrega.
- **DAG3.8 [recomendação] — Compromisso livre.** "Compromisso livre (sem serviço)": título (1–80), duração (5–480) e quem atende
  **obrigatório** (AG1 DA11: sem recurso não ocuparia nada); "qualquer" não aparece nesse caso.
- **DAG3.9 [recomendação] — Observação.** Campo de 0–300 com o aviso fixo "Não escreva assunto de saúde aqui. Esta nota é só da equipe."
  (Princípio 6). Aparece no detalhe do compromisso no painel; nunca vai a mensagem ao contato.
- **DAG3.10 [recomendação] — Ações pela máquina de estados da AG1.** O detalhe do compromisso mostra só as ações válidas: pendente →
  Aprovar, Mover, Cancelar; marcado → Confirmar presença, Mover, Cancelar e, com `inicio ≤ agora`, Atendido/Faltou; confirmado → Mover,
  Cancelar e, com `inicio ≤ agora`, Atendido/Faltou; atendido ↔ faltou (correção); cancelado → nenhuma. Sempre "Abrir a conversa" quando há
  `conversa_id` e a pessoa tem `atendimento_conversas` ver. O servidor recusa o resto com 409 `{"detail": "...", "codigo":
  "transicao_invalida"}`. **Aprovar pelo painel só muda a situação**: a mensagem "Confirmado: ..." ao contato é da AG4 (tipo `aprovado`), que
  ouve a aprovação; nesta entrega, pendente só existe por teste ou pela AG4.
- **DAG3.11 [recomendação] — "Avisar o contato" ao cancelar.** Caixa marcada por padrão quando o compromisso tem `conversa_id` (sem conversa:
  desabilitada, com "Sem conversa no WhatsApp: avise por telefone."). Primeiro o cancelamento grava (transação da AG1); depois, fora dela, a
  mensagem padrão sai pela porta `AvisoAoContatoDaAgenda` (raiz da `agenda`), implementada por `atendimento/agenda/AvisoAoContatoPeloPainel`, que
  chama `EnvioPeloPainel#enviarPeloPainel` com a chave `agenda-cancelado-<compromisso_id>`: o mesmo caminho do envio manual (lock da conversa
  e `mensagem_enviada`, garantia 8; idempotente pela chave, garantia 6; usuário do painel como autor). Texto (sem observação, sem nada de
  saúde): "Olá, {nome}! Seu horário de {serviço ou título} ({dia}, às {hora}) foi cancelado. Se quiser marcar outro, é só responder aqui." com
  `{dia}` e `{hora}` do `TextoDaOpcao` (AG1 DA14); nome gravado só com dígitos (o telefone) vira "Olá!" sem nome. *(Alterado na implementação, decisão do dono em 02/12/2026: parênteses em volta de dia e hora e saudação sem nome; a primeira redação lia mal.)* A resposta do cancelar traz `aviso: "enviado" | "incerto" | "falhou" | null`; o
  cancelamento vale mesmo se o envio falhar, e a tela diz o desfecho. Exige `atendimento_envio` editar além de `agenda` editar; sem ela, a
  caixa não aparece.
- **DAG3.12 [recomendação] — Bloqueios.** Diálogo "Bloquear": para "a agenda toda" ou para um profissional/sala/aparelho; "Dia inteiro"
  (de uma data até outra, no máximo 60 dias: férias) ou "Intervalo" (uma data, hora de início e de fim); motivo 0–80 com o mesmo aviso da
  DAG3.9. Antes de gravar, `POST /api/cliente/agenda/bloqueios/previa` devolve os compromissos não cancelados no período (dos recursos
  afetados) e a tela avisa: "Há N compromissos neste período. Eles continuam marcados: mova ou cancele um a um." O bloqueio aparece na grade
  como faixa listrada com o motivo e o texto "Bloqueado"; tocar abre "Remover bloqueio" (`DELETE`, AG1 DA17).
- **DAG3.13 [recomendação] — Início sem mexer na rota do Início.** `GET /api/cliente/inicio` não muda (golden; não depende da agenda). Com o
  item `agenda` no menu, o Início chama `GET /api/cliente/agenda/hoje` e mostra três cartões: "Hoje na agenda" (total, confirmados, sem
  confirmação), "Pendentes de aprovação" (total e até 5, cada um com "Ver") e "Marcados pela IA nos últimos 7 dias". Agenda desligada: um
  cartão só, "A agenda não está ligada", com "Configurar" para quem pode. Definições: **total** = compromissos do dia (fuso da agenda) não
  cancelados; **confirmados** = `confirmado` + `atendido`; **sem confirmação** = `marcado` do dia; **pendentes** = `pendente` com `inicio > agora`
  (qualquer dia); **marcados pela IA** = compromissos com `origem = 'ia'` e `criado_em` nos últimos 7 dias (qualquer situação). Até a AG4, o
  último é 0.
- **DAG3.14 [recomendação] — Cartão "Horários" na conversa.** Em `cliente/conversas/:id`, com o item `agenda` no menu: os próximos
  compromissos **desta conversa** (`inicio ≥ agora`, não cancelados, até 5, mais cedo primeiro), cada um com dia/hora/serviço/quem atende/
  situação e link para o compromisso na agenda; botão "Marcar" (com `agenda` editar) abre o diálogo de marcar com o contato da conversa já
  escolhido. Rota: `GET /api/cliente/agenda/compromissos?conversa_id=` (a conversa precisa ser de número apontado para a agenda; senão 404).
- **DAG3.15 [recomendação] — Grade própria, sem biblioteca e sem arrastar** (D12). Dia: coluna de horas à esquerda e uma coluna por
  profissional ativo (alternador "Profissionais / Salas e aparelhos" quando há sala/aparelho); faixa visível do menor início ao maior fim do
  expediente do dia (agenda e recursos), ou 07:00–20:00 sem expediente, ampliada para caber compromisso fora dele; linhas a cada `passo_min`;
  compromisso posicionado por minuto; dois compromissos sobrepostos na mesma coluna (encaixe) dividem a largura. Semana: 7 colunas de um
  recurso (o filtro escolhe; padrão o primeiro profissional). Lista: compromissos e bloqueios do período (dia ou semana), agrupados por dia,
  em ordem de horário, com todas as ações; padrão abaixo de 640 px e escolhível em qualquer largura. "Mostrar cancelados" só na Lista
  (desligado por padrão). Navegação: "Hoje", setas (dia ou semana), `input type="date"`; a visão, o filtro e a data ficam na URL
  (`?visao=dia|semana|lista&data=YYYY-MM-DD&recurso=<id>`).
- **DAG3.16 [recomendação] — Cartão do compromisso e acessibilidade.** Cartão: hora de início–fim, nome, serviço (ou título), quem atende
  (só na Lista e na Semana; no Dia a coluna já diz), ícone + rótulo curto de origem ("IA", "Painel", "Grupo") e de situação ("Pendente",
  "Confirmado", "Atendido", "Faltou"; "Marcado" não leva selo), "Encaixe" quando for o caso; cor da situação sempre acompanhada de texto ou
  ícone. Cada cartão é um `<button>` com `aria-label` completo ("15:00 a 16:00, Ana, Limpeza de pele, com Carla, marcado pela IA,
  pendente"), na ordem de horário no Tab. A grade tem `aria-hidden` nos traços e um link "Ver em lista" no topo para leitor de tela. Os
  diálogos usam `ui/dialog` (foco preso, Esc fecha, foco volta ao cartão).
- **DAG3.17 [recomendação] — Atualização.** A tela relê compromissos e bloqueios do período ao voltar o foco (`visibilitychange`/`focus`) e
  a cada 60 s enquanto visível (pausa com a aba escondida), sem perder o diálogo aberto; a linha do "agora" anda a cada minuto. Depois de
  cada ação, relê na hora.
- **DAG3.18 [recomendação] — Período das leituras.** `de` e `ate` (datas no fuso da agenda, inclusivas), `ate − de ≤ 31 dias`, senão 422.

## Escopo

1. **Migração V46** (`V46__agenda_no_painel.sql`): `agenda` editar para os usuários da DAG3.1; `Dockerfile` (label 46); elo `46) echo 45 ;;`;
   `deploy/tests/test_flyway_no_rollback.py`.
2. **Permissões e perfis** (DAG3.1): `CatalogoDePermissoes`, `PerfisDaEquipe`, `PropriedadesDaConta`.
3. **Raiz da `agenda`** (acréscimos): `ConsultasDaAgenda` ganha `compromissos(LocalDate de, LocalDate ate, @Nullable Long recursoId, boolean
   comCancelados)`, `compromissosDaConversa(long conversaId)`, `bloqueios(LocalDate de, LocalDate ate)`, `previa(...)` (DAG3.4),
   `previaDoBloqueio(PedidoDeBloqueio)`, `hoje()` (DAG3.13); records `Previa(Instant fim, List<RecursoEscolhido> recursos,
   List<Conflito> conflitos, Set<Aviso> avisos)`, `Conflito(long compromissoId, Instant inicio, Instant fim, String contatoNome,
   @Nullable String servicoNome, String recursoNome)`, `Aviso` (enum), `ResumoDeHoje`; `OperacoesDaAgenda#remarcar` com `encaixe` (DAG3.5);
   portas `ContatosParaAAgenda` (DAG3.7) e `AvisoAoContatoDaAgenda` (DAG3.11).
4. **`agenda/api/`**: `CalendarioDaAgendaController` e `CompromissosDaAgendaController` com as rotas abaixo; `TratadorDosErrosDaAgenda` (AG2)
   ganha `horario_ocupado` → 409 com `conflitos` e `alternativas`, `transicao_invalida`/`no_passado`/`recurso_invalido` → 409/422 com
   `detail` em português.
5. **`atendimento/agenda/`** (o pacote da cola com a agenda, o mesmo da AG4): `ContatosParaAAgendaDoAtendimento`, `AvisoAoContatoPeloPainel` (fora do caminho de processamento de mensagem).
6. **Menu** (DAG3.2) em `PainelDoCliente`.
7. **Contrato**: rotas em `openapi-atendimento.json`, golden por rota, `rotas-entre-clientes.json`, `CatalogoDePermissoesAtendimentoTest`
   (catálogo e `GET /api/eu` com a função nova).
8. **Front**: página `cliente/agenda` (Dia, Semana, Lista), diálogos (marcar, mover, cancelar, bloquear, detalhe), cartão na conversa,
   cartões no Início, item de menu.

### Rotas (todas sob o portão: 404 com ele fechado; função `agenda`)

| Método e rota | Nível | Corpo / parâmetros | Resposta |
|---|---|---|---|
| `GET /api/cliente/agenda` | ver | — | 200 `{agenda: {fuso, ativa, passo_min, expediente}, recursos: [{id, tipo, nome, ordem, expediente}] (ativos), servicos: [{id, nome, duracao_min, recurso_ids}] (ativos), pode_configurar, pode_avisar_contato, pode_abrir_conversa, hoje}` |
| `GET /api/cliente/agenda/compromissos` | ver | `de`, `ate`, `recurso_id?`, `cancelados?` **ou** `conversa_id` | 200 `[CompromissoOut]`; 422 período (DAG3.18); 404 conversa de outro cliente/número |
| `GET /api/cliente/agenda/bloqueios` | ver | `de`, `ate` | 200 `[BloqueioOut]` |
| `GET /api/cliente/agenda/horarios` | ver | `servico_id`, `data`, `recurso_id?` | 200 `[{inicio, fim, data_local, hora_local, recursos, texto}]` (até 8, DAG3.6) |
| `GET /api/cliente/agenda/hoje` | ver | — | 200 `{data, ativa, total, confirmados, sem_confirmacao, pendentes: {total, itens: [{id, inicio, hora_local, data_local, contato_nome, servico_nome}]}, marcados_pela_ia_7_dias}` |
| `POST /api/cliente/agenda/compromissos/previa` | editar | `MarcacaoIn` + `compromisso_id?` | 200 `{fim, recursos, conflitos, avisos}` (não grava) |
| `POST /api/cliente/agenda/compromissos` | editar | `MarcacaoIn` | 201 `CompromissoOut`; 409 `{detail, codigo: "horario_ocupado", conflitos, alternativas}`; 422 |
| `POST /api/cliente/agenda/compromissos/{id}/mover` | editar | `{inicio, recursos?, encaixe}` | 200 `CompromissoOut`; 409; 404 |
| `POST /api/cliente/agenda/compromissos/{id}/cancelar` | editar | `{avisar_contato}` | 200 `{compromisso: CompromissoOut, aviso: "enviado"\|"incerto"\|"falhou"\|null}`; 403 `avisar_contato` sem `atendimento_envio` editar |
| `POST /api/cliente/agenda/compromissos/{id}/aprovar` | editar | — | 200 `CompromissoOut`; 409 `transicao_invalida` |
| `POST /api/cliente/agenda/compromissos/{id}/confirmar` | editar | — | idem |
| `POST /api/cliente/agenda/compromissos/{id}/atendido` | editar | — | idem (409 antes do início) |
| `POST /api/cliente/agenda/compromissos/{id}/falta` | editar | — | idem |
| `POST /api/cliente/agenda/bloqueios/previa` | editar | `BloqueioIn` | 200 `{compromissos: [CompromissoOut resumido]}` (não grava) |
| `POST /api/cliente/agenda/bloqueios` | editar | `BloqueioIn` | 201 `BloqueioOut`; 422 |
| `DELETE /api/cliente/agenda/bloqueios/{id}` | editar | — | 204; 404 |

DTOs (`snake_case`; instantes com o deslocamento do fuso da agenda, DAG3.3):
- `MarcacaoIn`: `{servico_id | null, titulo?, duracao_min? (só livre), inicio ("YYYY-MM-DDTHH:MM", fuso da agenda), recursos: {profissional?,
  sala?, equipamento?} (ids; ausente = qualquer), contato: {conversa_id?, nome, telefone?}, observacao, encaixe}`. Origem sempre `painel`,
  autor `Autor.painel(usuarioId)` (o id do usuário da sessão; na sessão de acesso da equipe, nulo, AG1 DA13).
- `CompromissoOut`: `{id, inicio, fim, data_local, hora_local, hora_fim_local, situacao, origem, encaixe, servico: {id, nome} | null, titulo,
  contato: {nome, telefone, conversa_id}, recursos: [{id, tipo, nome}], observacao, pendente_ate, acoes: [...]}`; `acoes` = as válidas
  agora pela DAG3.10 (a tela não recalcula a máquina de estados).
- `BloqueioIn`: `{recurso_id | null, dia_inteiro: bool, de: "YYYY-MM-DD", ate: "YYYY-MM-DD" (dia inteiro), inicio: "HH:MM", fim: "HH:MM"
  (intervalo, na data `de`), motivo}`. `BloqueioOut`: `{id, recurso_id, inicio, fim, motivo, origem}`.

### Telas (front)

- **Rota** `cliente/agenda` em `app.routes.ts` (`data: { funcao: 'agenda' }`, título "Agenda"); o item de menu conforme DAG3.2.
- **Topo**: título "Agenda", "Hoje", setas, data, seletor de visão (Dia/Semana/Lista), filtro de quem atende, botões "Marcar" e "Bloquear"
  (com `agenda` editar) e "Configurar" (com `pode_configurar`). Agenda desligada: faixa "A agenda não está ligada: a IA não marca horários.
  O que você marcar aqui continua valendo." (a equipe pode operar mesmo assim).
- **Marcar** (`dialogo-marcar.ts`): contato (busca ou "Contato novo"), serviço (ou "Compromisso livre"), quem atende ("Qualquer um" quando
  o serviço permite), data e horário (sugestões em botões + "Outro horário"), observação com aviso; ao escolher o horário, a prévia; com
  aviso, o texto do aviso ("Fora do horário da agenda", "Horário bloqueado") e "Marcar mesmo assim"; com conflito, a lista do que conflita e
  **"Encaixar mesmo assim"**, que abre a confirmação "Vai ficar mais de um atendimento no mesmo horário com <quem>. Confirmar o encaixe?".
  Tocar num horário vazio da grade abre o diálogo com data, hora e quem atende daquela célula.
- **Detalhe** (`detalhe-do-compromisso.ts`): os dados, a observação, as `acoes` como botões, "Abrir a conversa".
- **Mover** (`dialogo-mover.ts`): data + sugestões + "Outro horário" + prévia, mesma regra de aviso e encaixe.
- **Cancelar** (`dialogo-cancelar.ts`): confirmação com a caixa "Avisar o contato pelo WhatsApp" (DAG3.11) e a prévia do texto.
- **Bloquear** (`dialogo-bloquear.ts`): DAG3.12.
- **Conversa**: `cliente/conversa.page.ts` ganha `app-horarios-da-conversa` (DAG3.14), no molde de `memoria-do-contato.ts`.
- **Início**: `cliente/inicio.page.ts` ganha `app-agenda-no-inicio` (DAG3.13).

## Fora do escopo
- Arrastar e soltar, impressão, exportação, visão de mês (D12 e "Fora do escopo" do pedido).
- Mensagem ao contato ao aprovar, marcar ou mover pelo painel (AG4 para aprovar; marcar/mover pelo painel não avisa o contato nesta versão).
- Contador de faltas no cartão, confirmação e lembrete (AG5); lista de espera (AG6); grupo e avisos (AG7); indicadores e ficha da equipe (AG8).
- Criar conversa para contato novo (AG5 cria no envio). Recorrência, pacote, segunda agenda.
- Mudar `GET /api/cliente/inicio` ou a tela da conversa além do cartão novo.

## Arquivos e interfaces

Migração e deploy: `src/main/resources/db/migration/V46__agenda_no_painel.sql`; `Dockerfile`; `deploy/vps/atualizar-java.sh`;
`deploy/tests/test_flyway_no_rollback.py`.

Back (novos):
- Raiz `agenda/`: `Previa.java`, `Conflito.java`, `Aviso.java`, `ResumoDeHoje.java`, `ContatosParaAAgenda.java` (+ record
  `ContatoDaConversa(String nome, @Nullable String telefone, long numeroId)`), `AvisoAoContatoDaAgenda.java` (`String avisar(long
  conversaId, String texto, String chave, @Nullable Long usuarioId)` → `enviado`/`incerto`/`falhou`).
- `agenda/api/CalendarioDaAgendaController.java`, `agenda/api/CompromissosDaAgendaController.java`, `agenda/api/CalendarioJson.java`.
- `atendimento/agenda/ContatosParaAAgendaDoAtendimento.java`, `atendimento/agenda/AvisoAoContatoPeloPainel.java`.

Back (alterados):
- `agenda/ConsultasDaAgenda.java`, `agenda/OperacoesDaAgenda.java` (DAG3.5); `agenda/application/ConsultasDaAgendaPadrao.java`,
  `agenda/application/OperacoesDaAgendaPadrao.java`; `agenda/infra/RepositorioDaAgenda.java` (leituras por período, por conversa,
  conflitos, resumo de hoje); `agenda/api/TratadorDosErrosDaAgenda.java`.
- `base/seguranca/CatalogoDePermissoes.java`, `cliente/PerfisDaEquipe.java`, `base/equipe/provisionamento/PropriedadesDaConta.java`,
  `cliente/PainelDoCliente.java`.
- `arquitetura/AgendaForaDoCaminhoDoAtendimentoTest` (lista fechada ganha as duas classes do `atendimento`).
- `docs/contrato/openapi-atendimento.json`; `rotas-entre-clientes.json`; mapa do `GoldenAtendimentoTest`; testes que listam o catálogo e os
  perfis (`CatalogoDePermissoesAtendimentoTest`, `spec-equipe.spec.ts` se conferir a grade exata).

Front (novos), em `frontend/src/app/cliente/agenda/`:
- `agenda.service.ts` (HTTP das rotas acima), `agenda.page.ts` (topo, estado na URL, atualização), `grade-do-dia.ts`, `grade-da-semana.ts`,
  `lista-da-agenda.ts`, `cartao-do-compromisso.ts`, `linha-do-agora.ts`, `dialogo-marcar.ts`, `dialogo-mover.ts`, `dialogo-cancelar.ts`,
  `dialogo-bloquear.ts`, `detalhe-do-compromisso.ts`, `horarios-da-conversa.ts`, `agenda-no-inicio.ts`, `posicao-na-grade.ts` (funções puras:
  minuto → posição, sobreposição → colunas), `agenda.tipos.ts` (acréscimos).

Front (alterados): `app.routes.ts`; `cliente/shell-do-cliente.ts`; `cliente/painel-do-cliente.service.ts`; `cliente/conversa.page.ts`;
`cliente/inicio.page.ts`; `cliente/agenda/configurar-agenda.page.ts` (volta para `/cliente/agenda` com o item `agenda`).

## Critérios de aceite

Os seis do pedido (CAG3.1 a CAG3.6) com o cenário fechado e os que faltavam para cobrir o escopo (CAG3.7 a CAG3.17).

- **CAG3.1** Dada uma agenda ativa com um profissional, expediente 09:00–18:00 e o serviço de 60 min, quando a equipe marca às 15:00 pelo
  painel, então `MotorDeHorarios#horariosLivres` (o que a IA usará) deixa de oferecer 15:00 na consulta seguinte; mover para 16:00 devolve
  15:00 e tira 16:00; cancelar devolve 16:00; bloquear 10:00–12:00 tira as opções desse intervalo e remover o bloqueio as devolve.
- **CAG3.2** Mover (ou marcar) para horário ocupado sem `encaixe` responde 409 com os conflitos (hora, nome, serviço, quem atende) e
  alternativas, e o original fica intacto; a tela mostra o conflito e só grava com "Encaixar mesmo assim" seguido da confirmação; com
  encaixe, os dois ficam no mesmo horário, lado a lado na coluna, com o selo "Encaixe".
- **CAG3.3** Abaixo de 640 px a visão padrão é a Lista, e nela se faz tudo o que a grade faz: marcar, abrir detalhe, cada ação válida,
  mover, cancelar com aviso, bloquear e remover bloqueio; em 360 px nenhuma tela ou diálogo da agenda tem rolagem horizontal.
- **CAG3.4** Só com teclado, na Lista, chega-se a todo compromisso, todo bloqueio e toda ação, com foco visível e devolvido ao fechar cada
  diálogo; cada cartão tem nome acessível completo; situação e origem nunca dependem só de cor (texto ou ícone com rótulo).
- **CAG3.5** O cartão "Horários" da conversa A mostra só os compromissos futuros não cancelados de A (nunca os de B, mesmo com o mesmo
  nome ou telefone), e "Marcar" abre o diálogo com o contato de A escolhido.
- **CAG3.6** Um dia com 60 compromissos em 6 colunas (dados locais do teste, API simulada) renderiza a grade completa em menos de 1 s no
  ambiente de teste, medido do recebimento dos dados ao fim da renderização.
- **CAG3.7** Permissões: com a V46 aplicada, os usuários Recepção, Gestão e responsável de hoje passam a ter `agenda` editar e continuam
  reconhecidos como `recepcao`/`gestao`/`responsavel`; a Recepção vê o item Agenda, opera o calendário e não vê "Configurar"; Gestão e
  responsável veem "Configurar"; quem tem `agenda` ver lê tudo, não vê botões de ação e recebe 403 nos `POST`/`DELETE`; cliente novo
  aprovado depois da V46 nasce com `agenda` editar no responsável.
- **CAG3.8** Fuso: agenda em `America/Manaus`, navegador em `America/Sao_Paulo`: o compromisso das 08:00 de Manaus aparece às 08:00 na grade,
  na Lista e no cartão da conversa, e marcar às 08:00 pela tela grava `12:00Z`; a linha do "agora" usa a hora de Manaus.
- **CAG3.9** Marcar com contato da conversa grava `conversa_id`, o nome (editável) e o telefone da conversa; com contato novo grava nome e
  telefone sem conversa; compromisso livre exige título, duração e quem atende; "Qualquer um" é completado pelo servidor segundo
  `distribuicao`; a observação aparece com o aviso de saúde e não sai do painel.
- **CAG3.10** O detalhe mostra exatamente as `acoes` da DAG3.10 para cada situação (tabela completa), Atendido/Faltou só a partir do início;
  ação fora da tabela chamada direto na rota responde 409 `transicao_invalida`; aprovar pelo painel muda para `marcado` e não envia mensagem.
- **CAG3.11** Cancelar com "Avisar o contato" envia uma vez a mensagem padrão pela conversa (lock e `mensagem_enviada`; repetir o pedido não
  envia de novo, chave `agenda-cancelado-<id>`), sem a observação e sem texto do contato; envio que falha não desfaz o cancelamento e a
  tela diz o desfecho; sem conversa, a caixa fica desabilitada com o motivo; sem `atendimento_envio` editar, a caixa não aparece e o pedido
  com `avisar_contato` responde 403.
- **CAG3.12** Bloquear "Dia inteiro" de 22/12 a 02/01 para a Carla, com 3 compromissos dela no período, mostra "Há 3 compromissos neste
  período..." antes de gravar; gravado, aparece listrado na grade de cada dia com o motivo, os 3 compromissos ficam, e "Remover bloqueio" o
  apaga; intervalo com fim antes do início ou período acima de 60 dias responde 422 junto do campo.
- **CAG3.13** Início com a agenda ligada: "Hoje na agenda" com total, confirmados e sem confirmação segundo a DAG3.13, "Pendentes de
  aprovação" com até 5 e o total, "Marcados pela IA nos últimos 7 dias"; agenda desligada: o cartão único; sem o item `agenda`, nenhum
  cartão e nenhuma chamada a `/api/cliente/agenda/hoje`; `GET /api/cliente/inicio` igual ao golden.
- **CAG3.14** A tela relê o período ao voltar o foco e a cada 60 s só com a aba visível; um compromisso criado por outra sessão aparece sem
  recarregar a página; a releitura não fecha um diálogo aberto.
- **CAG3.15** Um cliente não lê nem opera a agenda de outro: cada rota com id de compromisso, bloqueio, serviço, recurso ou conversa de outro
  cliente responde 404 (ou 422 no corpo), sem efeito; a conversa de um número do mesmo cliente que não aponta para a agenda também.
- **CAG3.16** Com a função extra ou a chave geral desligada, todas as rotas respondem 404, o menu, o Início e a conversa ficam como hoje
  (sem item, cartões ou chamadas da agenda).
- **CAG3.17** Contrato e o que não muda: as 16 rotas no `openapi-atendimento.json` (`ContratoDasRotasAtendimentoTest`), nenhuma no PESSOAL;
  golden por rota; `rotas-entre-clientes.json` atualizado; `GET /api/eu` traz a função `agenda`; a V46 sobe sobre a V45 e a imagem anterior
  sobe sobre o banco na 46 (elo 46 → 45); a suíte e os goldens das outras rotas não mudam.

## Testes exigidos

Back: integração com o PostgreSQL de teste, relógio injetado, Evolution falsa em loopback para o aviso. Front: Vitest/Angular `TestBed`,
`HttpTestingController`, dados sintéticos, relógio falso (`vi.useFakeTimers`) e fuso do processo de teste diferente do da agenda.

- **CAG3.1** → `agenda/api/PainelRefleteNoMotorTest` (pelas rotas; depois de cada uma, `MotorDeHorarios#horariosLivres` direto).
- **CAG3.2** → `agenda/api/ConflitoEEncaixeRotasTest` (409 com conflitos e alternativas; original intacto; encaixe grava; mover com encaixe
  pela assinatura nova, DAG3.5; IA com encaixe recusada) e `spec-ag3-marcar.spec.ts`/`spec-ag3-mover.spec.ts` (fluxo do conflito e da
  confirmação).
- **CAG3.3** → `spec-ag3-celular.spec.ts` (media query estreita: Lista como padrão; cada ação alcançável na Lista; estrutura sem largura fixa)
  e as capturas a 360 px do smoke.
- **CAG3.4** → `spec-ag3-acessibilidade.spec.ts` (ordem de Tab, `aria-label` dos cartões, foco devolvido, selos com texto; padrão de
  `spec-z-acessibilidade`).
- **CAG3.5** → `agenda/api/CompromissosDaConversaTest` (duas conversas com o mesmo nome e telefone) e `spec-ag3-horarios-da-conversa.spec.ts`.
- **CAG3.6** → `spec-ag3-desempenho.spec.ts` (60 compromissos sintéticos em 6 colunas; `performance.now()` em volta de `detectChanges` e
  `whenStable`; < 1000 ms) e `posicao-na-grade.spec.ts` (unidade: posição e colunas de sobreposição).
- **CAG3.7** → `base/cliente/MigracaoDaV46Test` (grades de hoje ganham `agenda` editar; `perfilDe` igual), `cliente/PerfisDaEquipeTest`,
  `agenda/api/PermissoesDoCalendarioTest` (ver × editar × sem função, por rota; `menu` de cada um),
  `base/equipe/provisionamento/...` (aprovação nova com `agenda` editar) e `spec-ag3-permissoes.spec.ts` (sem botões com ver; sem
  "Configurar" na Recepção).
- **CAG3.8** → `agenda/api/FusoNasRotasTest` (entrada local → instante; saída com deslocamento e `data_local`/`hora_local`; hora inexistente
  → 422) e `spec-ag3-fuso.spec.ts` (`TZ` do processo diferente; posição e textos pela hora da agenda).
- **CAG3.9** → `agenda/api/MarcarPeloPainelTest` (contato da conversa via porta; conversa de número não apontado → 422; contato novo;
  livre; "qualquer"; telefone normalizado) e `spec-ag3-marcar.spec.ts`.
- **CAG3.10** → `agenda/api/AcoesDoCompromissoTest` (tabela situação × ação pelas rotas, `acoes` do `CompromissoOut`; aprovar sem envio:
  Evolution falsa sem chamada) e `spec-ag3-detalhe.spec.ts`.
- **CAG3.11** → `agenda/api/CancelarComAvisoTest` (Evolution falsa: uma mensagem com o texto padrão; repetir → nenhuma nova; falha da
  falsa → cancelado e `aviso = "falhou"`; `mensagem_enviada` gravada; sem `atendimento_envio` → 403) e `spec-ag3-cancelar.spec.ts`.
- **CAG3.12** → `agenda/api/BloqueiosRotasTest` (prévia conta os do período; dia inteiro em várias datas; intervalo; 422; remover) e
  `spec-ag3-bloquear.spec.ts`.
- **CAG3.13** → `agenda/api/HojeNaAgendaTest` (cenário fixo com cada situação, origem e dia; virada de dia no fuso) e
  `spec-ag3-inicio.spec.ts` (três cartões; desligada; sem item = sem chamada).
- **CAG3.14** → `spec-ag3-atualizacao.spec.ts` (relógio falso: 60 s com a aba visível relê, escondida não; foco relê; diálogo aberto fica).
- **CAG3.15** → `isolamento/AgendaCalendarioEntreClientesTest` e `RotasEntreClientesAtendimentoTest`.
- **CAG3.16** → `agenda/api/AgendaDesligadaRotasTest` (estendido às rotas novas) e `spec-ag3-desligada.spec.ts`.
- **CAG3.17** → `ContratoDasRotasAtendimentoTest`, `ContratoDasRotasPessoalTest`, `GoldenAtendimentoTest`,
  `CatalogoDePermissoesAtendimentoTest`, `VoltaDaV46ParaV45Test`, `deploy/tests/test_flyway_no_rollback.py`, `python scripts/suite.py tudo`.

## Verificação ponta a ponta
- `python scripts/suite.py tudo`; por módulo `./mvnw.cmd -q -B test -Dtest=br.com.confirmia.assistente.agenda.**.*Test
  -Dsurefire.failIfNoSpecifiedTests=false`; `npm test` (`spec-ag3-*`) e `npm run build` em `frontend/`.
- **Smoke local** (perfil ATENDIMENTO, `AGENDA_ATIVO=true`, Evolution e Anthropic falsas), na conta de demonstração já configurada pela AG2
  ("só eu", 2 serviços): marcar com contato de conversa e com contato novo; mover; encaixar com confirmação; bloquear um intervalo e um dia
  inteiro; cancelar com "Avisar o contato" (conferir a mensagem na conversa); confirmar presença; marcar falta depois do horário; abrir a
  conversa e ver o cartão "Horários"; ver os cartões do Início. Em 360 px (Lista) e 1280 px (Dia e Semana), capturas anexadas ao PR. Como
  Recepção: opera e não vê "Configurar".
- **Depois do deploy** (`AGENDA_ATIVO` segue desligada em produção): `/abner:pos-deploy` nos dois perfis; `max(version)` = 46; na conta de
  demonstração, a grade de Recepção/Gestão continua reconhecida (tela Equipe) e `GET /api/eu` lista a função `agenda`.

## Notas de alinhamento com a AG4 a AG8
- **AG4:** aprovar, cancelar e mover pelo painel passam pelas `OperacoesDaAgenda`, que na AG4 publicam `CompromissoMudou`; a mensagem
  "Confirmado: ..." da aprovação é da AG4 (DG4.14). O "avisar o contato" desta entrega (DAG3.11) é ação explícita da equipe e não passa por
  `agenda_envio`; a AG4 não deve mandar outra mensagem para o cancelamento de origem `painel`.
- **AG5:** o contador de faltas entra no `CompromissoOut` e no cartão desta entrega; a ação "Faltou" já existe aqui.
- **AG6/AG8:** a lista de espera e os indicadores ganham rotas próprias em `/api/cliente/agenda/...` com a função `agenda` criada aqui
  (DAG3.1); "Marcados pela IA nos últimos 7 dias" do Início (DAG3.13) é o mesmo número que a AG8 detalha.
- **Pacote da cola:** `ContatosParaAAgendaDoAtendimento` e `AvisoAoContatoPeloPainel` em `atendimento/agenda/`, listados por nome no
  `AgendaForaDoCaminhoDoAtendimentoTest` (a AG4 generaliza para o pacote).
