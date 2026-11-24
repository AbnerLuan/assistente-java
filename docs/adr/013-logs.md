# ADR-013 — Texto de log não é contrato

- **Status:** Aceita (dono, 2026-11-23, com as recomendações; proposta na spec 21).
- **Decide:** se o texto das mensagens de log é borda observada (tipo 1) ou imitação interna (tipo 2).

## Contexto

Tudo de INFO para cima vai para `log_servidor` e aparece na tela Logs do painel, que mostra a `mensagem` como texto e
filtra por nível, origem, busca e período (`logs/logs.service.ts`, `logs.page.ts`). Ninguém interpreta o texto.

Os arquivos de auditoria classificaram o mesmo tipo de achado de forma diferente:
- **tipo 1:** [agentes #11](../auditoria/agentes.md) (`None`, `%.4f`), [central #15](../auditoria/central.md) (`%s` do
  prazo, nome de exceção).
- **tipo 2:** [webhook #10](../auditoria/webhook.md) (`%.60r`, `None`), [atendimento #25](../auditoria/atendimento.md),
  [servicos #8](../auditoria/servicos.md), [custos #4](../auditoria/custos.md),
  [atendimento-assistente #3](../auditoria/atendimento-assistente.md) (`RateLimitError`).

O nome do logger: [agentes #12](../auditoria/agentes.md), [sessao #9](../auditoria/sessao.md) e
[painel #14](../auditoria/painel.md) tratam `LoggerFactory.getLogger("assistente")` como tipo 1 por causa do filtro
"Origem"; [numeros #8](../auditoria/numeros.md) mostra que o `GravadorDeLogs` já grava a origem `assistente` para
**qualquer** logger do pacote `br.com.confirmia.assistente` (`nucleo/GravadorDeLogs.java:109-110`, conferido), então
trocar para o logger da classe não muda a coluna `origem`. O que a tela realmente observa: os níveis gravados
(`INFO`/`WARNING`/`ERROR`/`CRITICAL`) e as origens existentes ([nucleo #27](../auditoria/nucleo.md)).

## Opções

1. **Texto de log é tipo 2**: pode mudar nas 23+; ficam os níveis gravados e as origens que a tela filtra.
   - Prós: tira `None`, `repr`, `%.60r` e nomes do SDK Python sem cerimônia; logger por classe em todo lugar.
   - Contras: quem procura um texto antigo na busca da tela não acha o novo (aceitável: é diagnóstico).
2. **Texto de log é tipo 1** até a tela mudar.
   - Contras: mantém imitação sem leitor; trava toda mensagem de log das 23+.

## Recomendação

**Opção 1.** Texto de log não é contrato. Mantêm-se: os **níveis gravados** (enum em `compat/` com o texto de hoje), as
**origens** que a tela filtra e rotula, e a regra de **segredo nunca no log** (garantia 5). Logger por classe
(`LoggerFactory.getLogger(Classe.class)`) em todo o código. Fica a dúvida para o dono confirmar que nenhum monitor
externo (VPS, alerta, `grep`) depende de um texto específico ([atendimento-assistente, Dúvidas](../auditoria/atendimento-assistente.md)).

## Consequências

- **Spec 22:** regra (ArchUnit ou Error Prone) contra logger com nome fixo, com linha de base.
- **Specs 23+:** cada módulo reescreve as mensagens de log que imitam o Python na sua spec, sem spec de contrato.
- Os testes que conferem texto de log passam a conferir o fato (nível, origem, ausência de segredo), não a frase.
