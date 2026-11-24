# 21b — Expurgo de 90 dias da assistente técnica

## Objetivo
O histórico da assistente técnica (`assistente_tecnica_mensagem`) deveria perder as mensagens com mais de 90 dias no
expurgo diário do ATENDIMENTO, como no Python (`main.py`, `expurgar_diariamente`). No Java o
`AssistenteTecnica.expurgar()` existe e está testado, mas ninguém o chama: o histórico cresce sem limite. Ligar a
chamada no `ExpurgoDiario`, com o mesmo comportamento do Python.

## Decisões
- **D1 (dono, 2026-11-23, recomendação da auditoria):** correção de comportamento em spec curta, antes da 22, porque
  as specs de refatoração (23+) não podem mudar comportamento e a 23 mexe no `ExpurgoDiario`
  (`docs/auditoria/atendimento-assistente.md` #1).
- **D2 (sessão):** igual ao Python: só no ATENDIMENTO (o bean só existe nesse perfil), depois do expurgo dos logs, no
  seu próprio `try`; INFO `Expurgo: N mensagem(ns) da assistente técnica antigas apagadas` só quando N > 0; ERROR
  `Falha no expurgo diário da assistente técnica` com a exceção quando falha, sem impedir as outras partes.
- **D3 (sessão):** a dependência `nucleo → atendimento.assistente` entra por `ObjectProvider`, como a da Central; o
  expurgo por módulo (que desfaz esses ciclos) é da spec 23.

## Escopo
- `nucleo/ExpurgoDiario`: chamar `AssistenteTecnica.expurgar()` no ciclo, conforme a D2.
- Testes em `nucleo/ExpurgoDiarioAtendimentoTest` e `ExpurgoDiarioPessoalTest`.

## Fora do escopo
- Mudar a retenção (90 dias), o horário ou o laço do expurgo; refatorar o `ExpurgoDiario`.

## Arquivos e interfaces
- Alterados: `src/main/java/br/com/confirmia/assistente/nucleo/ExpurgoDiario.java`, os dois testes acima, esta spec,
  `docs/pendencias.md`. Nenhum endpoint, tabela ou migração.

## Critérios de aceite
- **CA21b.1** Dado o ATENDIMENTO com mensagens da assistente de 120, 91, 89 e 0 dias, quando o ciclo do expurgo roda,
  então só as de 89 e 0 dias ficam e o log tem o INFO com 2.
- **CA21b.2** Dado o ATENDIMENTO sem mensagem antiga, quando o ciclo roda, então nada é apagado e não há INFO da
  assistente.
- **CA21b.3** Dado o ATENDIMENTO em que o expurgo da assistente lança, quando o ciclo roda, então há o ERROR
  `Falha no expurgo diário da assistente técnica` e o dedupe do webhook e os logs foram expurgados mesmo assim.
- **CA21b.4** Dado o PESSOAL, quando o ciclo roda, então não existe bean da assistente técnica e nenhuma linha de
  `assistente_tecnica_mensagem` é apagada.

## Testes exigidos
- CA21b.1 a CA21b.3 → integração em `ExpurgoDiarioAtendimentoTest` (`ciclo()` direto, relógio de teste).
- CA21b.4 → integração em `ExpurgoDiarioPessoalTest`.

## Verificação ponta a ponta
- `./mvnw -q -B test -Dtest='br.com.confirmia.assistente.nucleo.**.*Test'` e a suíte completa via `scripts/suite.py`.
- Depois do deploy: no log do container do ATENDIMENTO, o ciclo da subida sem `Falha no expurgo diário da assistente
  técnica`.
