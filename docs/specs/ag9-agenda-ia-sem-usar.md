# AG9 — Agenda: avisar quando a IA não usa a agenda

Origem: teste do dono em 2026-12-02 (cliente de teste 4, número 9). A agenda estava ligada e o calendário não mostrava aviso, mas o modo da IA estava
"Não usar a agenda" (`modo_ia = desligada`). Por isso a IA transferiu para a equipe todos os pedidos de consulta. Depois que o modo passou para "Marcar
sozinha", a IA ofereceu horários e marcou na hora. Branch `spec-ag9-agenda-ia-sem-usar`. **Sem migração; o contrato só ganha um campo.**

## Objetivo
Quem configura a agenda precisa ver na hora que a IA não está marcando e saber onde mudar isso, sem ter que perguntar ao suporte.

## Decisões
- **DAG9.1 [recomendação] — Três estados, não dois.** Para a tela, a agenda fica em um destes estados:
  1. **desligada** (`ativa = false`): mantém o aviso atual ("A agenda não está ligada: a IA não marca horários…");
  2. **ligada sem a IA** (`ativa = true` e `modo_ia = desligada`): aviso novo, alerta amarelo;
  3. **ligada com a IA** (`marca` ou `sugere`): sem aviso.
- **DAG9.2 [recomendação] — Texto do aviso novo.** Calendário: "A agenda está ligada, mas a IA não usa: ela não oferece nem marca horários e passa os pedidos para a
  equipe. Para mudar, vá em Configurar › IA e avisos." Quem pode configurar vê o link "Configurar › IA e avisos", que abre a aba direto. No Início, o cartão
  de hoje mostra uma linha curta: "A IA não marca horários nesta agenda."
- **DAG9.3 [recomendação] — Configurar.** Ao lado do interruptor "Agenda ligada", quando o estado é 2, aparece a mesma frase com um botão que abre a aba "IA e avisos".
  Ao ligar a agenda (o interruptor passa de desligado para ligado) com `modo_ia = desligada`, a confirmação diz que a IA continua sem usar a agenda e oferece
  "Ligar e deixar a IA marcar sozinha" (manda `modo_ia = marca` no mesmo salvamento) ou "Só ligar".
- **DAG9.4 [código] — Contrato.** `GET /api/cliente/agenda` (calendário) e `GET /api/cliente/agenda/hoje` passam a devolver `modo_ia` no objeto da agenda. O campo é
  aditivo e já existe em `/configuracao`. O contrato e o painel mudam juntos, como exige a garantia 1.
- **DAG9.5 [recomendação] — Fora do horário não impede marcar.** No teste, a IA repetiu "estamos fora do horário" e disse que a equipe veria o agendamento. A
  regra fixa manda informar o horário quando o pedido chega fora dele. Com a agenda valendo, as **regras da agenda** (camada publicada pela equipe em Camadas da
  IA › Regras da agenda, versionada) ganham a linha: "Fora do horário de atendimento você continua marcando pela agenda. Não diga que a equipe vai verificar
  horários; consulte a agenda e ofereça." Isso é publicado pelo painel da equipe, sem código. Esta spec só registra o texto, e o critério CAG9.6 confere a
  conversa de teste depois da publicação.
- **DAG9.6 [recomendação] — Instruções do cliente que contradizem a agenda ficam fora.** No cliente de teste, as instruções da IA mandavam "pedir agendamento de
  consulta → transfira". Detectar esse conflito automaticamente é heurística frágil. Fica registrado em pendências como ideia (aviso ao salvar as instruções
  quando a agenda está ligada), fora do escopo.

## Escopo
- Backend: incluir `modo_ia` na agenda do calendário e de `/hoje`, e atualizar `docs/contrato/openapi-atendimento.json`.
- Painel: aviso do estado 2 no calendário (`agenda.page.ts`), no Início (`agenda-no-inicio.ts`) e em Configurar (`configurar-agenda.page.ts`), mais a confirmação
  de DAG9.3 ao ligar.
- Texto novo das regras da agenda (DAG9.5), publicado pela equipe no painel.

## Fora do escopo
- Mudar o comportamento da IA, o portão (`PortaoDaAgenda`) ou os modos.
- Detectar conflito entre as instruções do cliente e a agenda (DAG9.6).
- Mudar a regra fixa de "fora do horário" no prompt base.

## Arquivos e interfaces
- `src/main/java/br/com/confirmia/assistente/agenda/...`: o DTO do calendário e o de `/hoje` ganham `modo_ia`.
- `docs/contrato/openapi-atendimento.json`: `modo_ia` (enum `marca|sugere|desligada`) nos dois esquemas.
- `frontend/src/app/cliente/agenda/agenda.tipos.ts`: `CalendarioDaAgenda.agenda.modo_ia` e o tipo de `/hoje`.
- `frontend/src/app/cliente/agenda/agenda.page.ts`, `agenda-no-inicio.ts`, `configurar-agenda.page.ts`, `passo-ia-e-avisos.ts` (link direto para a aba).

## Critérios de aceite
- **CAG9.1** Dada uma agenda com `ativa = true` e `modo_ia = desligada`, quando o calendário abre, então aparece o aviso de DAG9.2 (`data-agenda-sem-ia`) e não
  aparece o de desligada.
- **CAG9.2** Dada uma agenda com `ativa = true` e `modo_ia` igual a `marca` ou `sugere`, então nenhum dos dois avisos aparece; com `ativa = false`, aparece só o de desligada,
  como hoje.
- **CAG9.3** O link do aviso abre Configurar já na aba "IA e avisos"; quem não pode configurar vê o aviso sem o link.
- **CAG9.4** No Início, o cartão de hoje de uma agenda no estado 2 mostra "A IA não marca horários nesta agenda."
- **CAG9.5** Em Configurar, ligar a agenda com `modo_ia = desligada` pede a confirmação de DAG9.3. "Ligar e deixar a IA marcar sozinha" grava `ativa = true` e
  `modo_ia = marca`; "Só ligar" grava só `ativa = true`.
- **CAG9.6** `GET /api/cliente/agenda` e `GET /api/cliente/agenda/hoje` devolvem `modo_ia`. `ContratoDasRotas*Test` e os testes de contrato do módulo seguem verdes com o
  OpenAPI atualizado.
- **CAG9.7** (verificação manual, depois de publicar DAG9.5) Numa conversa de teste fora do horário, pedir "consulta com cardiologista" recebe a oferta de horários,
  e a IA não diz que a equipe vai verificar.

## Testes exigidos
- Front (Vitest): CAG9.1 a CAG9.5 em `spec-ag9-ia-sem-usar.spec.ts`, cobrindo os três estados, o link por permissão e os dois botões da confirmação.
- Backend: CAG9.6 no teste de contrato do calendário e de `/hoje` (campo presente com os três valores).

## Verificação ponta a ponta
1. `./mvnw.cmd -q -B test` e o build do painel verdes.
2. No cliente de teste: pôr `modo_ia` em "Não usar a agenda" e ver o aviso no calendário, no Início e em Configurar (screenshot); voltar para "Marcar sozinha" e ver os
   avisos sumirem.
3. CAG9.7 na conversa de teste, depois de publicar o texto de DAG9.5.
