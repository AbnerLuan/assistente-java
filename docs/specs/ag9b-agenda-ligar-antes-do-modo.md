# AG9b — Agenda: ligar antes de mudar o modo da IA

Origem: sugestão do revisor da AG9 (PR #126). Em Configurar, "Ligar e deixar a IA marcar sozinha" grava `modo_ia = marca` e só depois chama
`POST /ligar`. Se `/ligar` falha (por exemplo, 422 porque falta configurar algo), o interruptor volta para desligado, mas o modo da IA já ficou gravado
como `marca`: a pessoa acha que nada mudou e o modo mudou. Branch `spec-ag9b-ligar-antes-do-modo`. **Só painel; sem migração e sem mudar o contrato.**

## Objetivo
Uma falha ao ligar a agenda não deixa nenhuma mudança gravada pela metade.

## Decisões
- **DAG9b.1 [recomendação, 2026-12-07] — Ligar primeiro, depois o modo.** A ordem passa a ser `POST /ligar` e, só se der certo, `PUT /configuracao` com
  `modo_ia = marca`. `/ligar` não depende do `modo_ia` (`ConfiguracaoDaAgendaController.ligar`), então a ordem não muda o resultado quando tudo dá certo.
  Desfazer o modo depois de uma falha foi descartado: o desfazer também pode falhar.
- **DAG9b.2 [recomendação] — Se só o modo falhar.** A agenda fica ligada com a IA sem usar, que é o mesmo resultado de "Só ligar" e um estado válido (a AG9
  já avisa ao lado do interruptor). O interruptor fica ligado e aparece o erro "A agenda foi ligada, mas a IA continua sem marcar horários. Mude em IA e
  avisos." no mesmo lugar dos erros da ligação.

## Escopo
- `alternarLigacao` em `configurar-agenda.page.ts`: nova ordem e o tratamento das duas falhas.
- Ajustar o teste de CAG9.5 à nova ordem e cobrir as falhas.

## Fora do escopo
- Backend, contrato, os textos da confirmação da AG9 e o desligar.

## Arquivos e interfaces
- `frontend/src/app/cliente/agenda/configurar-agenda.page.ts` (`alternarLigacao`).
- `frontend/src/app/cliente/agenda/spec-ag9-ia-sem-usar.spec.ts`.

## Critérios de aceite
- **CAG9b.1** Dada uma agenda desligada com `modo_ia = desligada`, quando a pessoa escolhe "Ligar e deixar a IA marcar sozinha", então o painel chama
  `POST /ligar` antes de `PUT /configuracao` (`{"modo_ia": "marca"}`), o interruptor fica ligado e o aviso de IA sem usar some.
- **CAG9b.2** Se `POST /ligar` falha, nenhum `PUT /configuracao` é enviado, o interruptor volta para desligado e o erro da ligação aparece (o `detail` do 422).
- **CAG9b.3** Se `/ligar` dá certo e o `PUT` falha, o interruptor fica ligado, aparece o erro de DAG9b.2 e o aviso de IA sem usar continua.
- **CAG9b.4** "Só ligar" e ligar com a IA já marcando seguem como na AG9 (só `POST /ligar`, sem `PUT`).

## Testes exigidos
- Vitest em `spec-ag9-ia-sem-usar.spec.ts`: CAG9b.1 a CAG9b.4 (a ordem é conferida respondendo as requisições na sequência; `expectNone` do `PUT` em
  CAG9b.2).

## Verificação ponta a ponta
1. `npm test` e o build do painel verdes; `pronto` verde na esteira.
2. Depois do deploy: painel 200 e 0 ERROR no log. Mudança só de painel, sem conferência manual no cliente.
