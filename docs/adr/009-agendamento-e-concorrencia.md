# ADR-009 — Agendamento e concorrência

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** o que passa a usar o agendador do Spring, o que fica feito à mão e a premissa de instância única.

## Contexto

Não há `@Scheduled` nem `@EnableScheduling` no projeto. Todo laço periódico é thread virtual com `while (true)` e
`sleep`: expurgo diário olhando o relógio a cada 100 ms ([nucleo #37](../auditoria/nucleo.md)), verificação dos números
([numeros #23](../auditoria/numeros.md)), lembretes ([agentes #23](../auditoria/agentes.md)), rotina da Central (mesmo
desenho, [central #27](../auditoria/central.md)), retenção às 04:00 e realertas dentro do `Agendador`
([atendimento #18](../auditoria/atendimento.md)). A fase de desligamento `Integer.MAX_VALUE - 1000` está escrita em 5
classes ([nucleo #38](../auditoria/nucleo.md)). As tarefas depois da mensagem são threads avulsas cortadas no
desligamento ([agentes #24](../auditoria/agentes.md)).

O cancelamento imita o `CancelledError` do Python: `CancellationException` lançada a partir da interrupção, recapturada
em cada camada ([atendimento #19](../auditoria/atendimento.md)).

O que o Spring não resolve e é garantia: a fila serial por conversa que mantém a ordem das mensagens
([webhook #17](../auditoria/webhook.md)), as travas por conversa e por destinatário com reserva na ordem de chegada
(garantia 9; [nucleo #40](../auditoria/nucleo.md)), o envio em massa que aborta o HTTP em curso ao cancelar
([atendimento-envios #2](../auditoria/atendimento-envios.md), [canal #7](../auditoria/canal.md)).

Todo esse estado vive na memória de **uma** instância: fila, travas, envios em dúvida, esperas e token do gateway,
desfazer da Central, resumos em andamento ([canal #13](../auditoria/canal.md), [atendimento #39](../auditoria/atendimento.md),
[central #28](../auditoria/central.md), [agentes #29](../auditoria/agentes.md)).

## Opções

1. **`TaskScheduler`/`@Scheduled` para os laços periódicos; o resto fica à mão, documentado; exceção única de
   cancelamento.**
   - Prós: tira os `sleep` e as threads dos laços simples; `Clock` e prazo de término pelo Spring; o que é garantia
     continua com o desenho que os testes de corrida provam.
   - Contras: dois estilos convivendo (justificados).
2. **Tudo no Spring** (`TaskExecutor` para a fila por conversa, `@Async`).
   - Contras: o Spring não tem fila serial por chave nem trava justa com reserva; reescrever isso arrisca as garantias
     4, 7 e 9.
3. **Manter tudo à mão.** Contras: seis laços quase iguais, desligamento escrito cinco vezes.

## Recomendação

**Opção 1.**
- `ThreadPoolTaskScheduler` (threads virtuais, prazo de término configurado) para: expurgo (cada módulo agenda o seu,
  o que desfaz os ciclos do `nucleo`), verificação dos números, lembretes e rotina da Central (um componente comum),
  retenção (`cron` às 04:00 com o `Clock`), realertas (tarefa própria de 60 s), monitor de conexões.
- **Ficam à mão, documentados:** a fila serial por conversa, `LocksDeConversa`/`TravasDeEnvio`, o laço do agendador
  do atendimento e as tarefas por conversa, o trabalhador do envio em massa com o aborto do HTTP.
- **Uma exceção de cancelamento** (`TarefaCancelada`) e um ponto único de conversão de `InterruptedException`, sem mudar
  a semântica de "nunca reenviar".
- A fase de desligamento vira constante pública única.
- **Restrição registrada:** **uma instância do backend por instalação** enquanto esse estado for em memória. A fundação
  multi-cliente revisita (trava distribuída, fila no banco ou instância por cliente).

## Consequências

- **Spec 23:** `@EnableScheduling` e o scheduler configurado em `base`; constante da fase; `TarefaCancelada`; interface
  de expurgo implementada por módulo.
- **Specs 24-29:** cada laço migra na spec do seu módulo; os testes chamam o ciclo direto, como hoje (`Esperador`).
- **Fundação:** a restrição de instância única entra na lista dela.
