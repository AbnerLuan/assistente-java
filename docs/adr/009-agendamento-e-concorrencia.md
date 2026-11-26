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

## Decisão do dono na fundação (2026-11-24)

**Uma instância do backend por instalação**, sem travas distribuídas agora (decisão 2 de `docs/fundacao/README.md`). A
restrição acima continua valendo durante a fundação multi-cliente (F1 a F4) e depois dela; escalar sozinho (ex.:
Kubernetes) é possibilidade futura, não plano.

Regra para todo código novo: **não criar estado em memória que impeça duas instâncias** (fila, trava, cache com dono,
contador, "em andamento", token, deduplicação) sem registrar o motivo na spec e acrescentar o item à lista do que hoje
supõe instância única (achado transversal 19 de `docs/auditoria/00-resumo.md`). Na dúvida, o estado vai para o banco
(por exemplo, idempotência pelo `wa_msg_id`, garantia 6, e marcação de evento tratado do webhook, decisão 5). O revisor
de cada spec da fundação confere esta regra.

## F3c (webhook "pelo menos uma vez"): sai um item da lista

A deduplicação e a marcação de evento tratado do webhook (achado 19, decisão 5) deixam de depender do processo que recebeu: o `messages.upsert` com
`key.id` é gravado em `webhook_evento` antes do `200` e retomado pelo reprocesso (`webhook/ReprocessoDoWebhook`) se ficar `recebido` além do prazo. Só o
banco decide quem toma um evento vencido (um `UPDATE` condicionado à `tentativa_em` velha, compare-and-set): duas instâncias, ou o laço e a reentrega da
Evolution, não tratam o mesmo evento duas vezes. Continuam supondo instância única a fila por conversa e as travas (o reprocesso as usa, não as
substitui); a idempotência do que um reprocesso refaz é pelo `wa_msg_id` (`ux_mensagem_wa_msg_id` no ATENDIMENTO; conferência da `mensagem_enviada` no
PESSOAL).

## F3a (percurso dos clientes): o que continua supondo instância única

O batimento do agendador (`meta.atendimento_vivo_em`) é global: mede quanto tempo o **processo** ficou fora, não um cliente (D7 da spec F3). É gravado
uma vez por volta, fora de qualquer cliente, e a recuperação da subida o lê uma vez e o usa em cada cliente; só com uma instância o "vivo em" quer dizer
alguma coisa. Também seguem supondo instância única: `EstadoDoAgendador` (vagas e tarefas da instância), a fila por conversa e as travas. A F3a **não
criou estado em memória novo**: a lista de clientes é lida do banco a cada volta e a intercalação das vagas é refeita a cada volta (D19).
