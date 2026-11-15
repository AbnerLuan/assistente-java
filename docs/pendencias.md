# Pendências e decisões

Decisões do usuário (spec ambígua, divergência entre spec e código, escolha de produto) e pendências abertas.

## Decisões
<!-- - AAAA-MM-DD · spec NN · decisão · motivo -->

## Pendências abertas
<!-- - o que falta, de quem depende -->
- 2026-11-15 · spec 01 · `application.properties` só tem `hikari.maximum-pool-size=1`; sem `busy_timeout` explícito
  (padrão do sqlite-jdbc) nem `journal_mode=WAL`. Com o Python escrevendo no mesmo arquivo, o Java pode levar
  `SQLITE_BUSY`. Decidir (dono) antes de o Java gravar algo além da auditoria; casar com o que o Python configura.
