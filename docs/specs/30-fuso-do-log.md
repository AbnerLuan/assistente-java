# 30 — Fuso do log do PESSOAL

## Objetivo
O container do PESSOAL roda em UTC e o do ATENDIMENTO com `TZ=America/Sao_Paulo`: o horário das linhas de log dos dois
perfis difere em 3 horas, o que confunde quem cruza os logs. Esta spec põe o horário do **log** em America/Sao_Paulo
nos dois perfis, sem tocar no relógio de negócio.

## Decisões
- **D1 (dono, 2026-11-24):** igualar só o LOG do PESSOAL; não mexer no `TZ` do container nem no `Clock`. O relógio de
  negócio do PESSOAL é UTC desde o Python (achado registrado para a fundação multi-cliente).
- **D2 (sessão):** a mudança vai no `logback-spring.xml` (propriedade `LOG_DATEFORMAT_PATTERN` com o fuso como segundo
  argumento do `%d` do Logback, antes do `defaults.xml`), valendo para os dois perfis. Não vai em
  `application.properties` porque o de `src/test/resources` sombreia o de produção e o teste não veria a linha. No
  ATENDIMENTO o texto do log não muda (o fuso padrão da JVM já é America/Sao_Paulo); no PESSOAL muda só o fuso do
  carimbo. Mesmo formato do Spring Boot
  (`yyyy-MM-dd'T'HH:mm:ss.SSSXXX`), com o deslocamento explícito (`-03:00`), então nenhuma linha fica ambígua.

## Escopo
- `src/main/resources/logback-spring.xml`: `LOG_DATEFORMAT_PATTERN=yyyy-MM-dd'T'HH:mm:ss.SSSXXX, America/Sao_Paulo`.
- Teste que sobe o contexto e confere o carimbo de uma linha de log.

## Fora do escopo
- `TZ` dos containers, `Clock`, `ZoneId.systemDefault()`, horário gravado no banco, `logs` gravados em tabela, horário
  mostrado no painel.

## Arquivos e interfaces
- `src/main/resources/logback-spring.xml` (uma propriedade).
- `src/test/java/br/com/confirmia/assistente/logs/FusoDoLogTest.java` e
  `src/test/java/br/com/confirmia/assistente/base/tempo/RelogioConfigTest.java` (novos).
- Sem endpoint, DTO, migração ou contrato.

## Critérios de aceite
- **CA30.1** Dado qualquer fuso padrão da JVM (o PESSOAL roda em UTC), quando a aplicação escreve uma linha no console, então o carimbo está
  em America/Sao_Paulo, com o deslocamento `-03:00` no formato `yyyy-MM-dd'T'HH:mm:ss.SSSXXX`.
- **CA30.2** O `Clock` da aplicação continua no fuso padrão da JVM (nada muda no relógio de negócio).

## Testes exigidos
- CA30.1 → `logs/FusoDoLogTest` (`TesteDeIntegracao` + `OutputCaptureExtension`): uma linha logada tem o carimbo com
  `-03:00` e a hora local de São Paulo do instante em que foi escrita (independe do fuso da JVM).
- CA30.2 → `base/tempo/RelogioConfigTest`: o `Clock` de produção está em `ZoneId.systemDefault()`.

## Verificação ponta a ponta
- `python scripts/suite.py backend`.
- Depois do deploy: `docker logs --tail 5` do PESSOAL na VPS mostra carimbo `-03:00`; o do ATENDIMENTO continua igual.
