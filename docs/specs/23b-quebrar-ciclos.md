# 23b — Quebrar os ciclos entre módulos

## Objetivo
A auditoria achou 8 ciclos diretos entre módulos (`docs/auditoria/00-resumo.md`, seção 3) e a regra 1 do ArchUnit (22b)
congelou as dependências que os fecham. As causas são poucas: o expurgo diário do `nucleo` chama os repositórios dos
módulos, utilitários de base moram em módulos de negócio (`webhook.Jids`, `numeros.evolution.ClienteHttp`,
`agentes.ClienteAnthropic` e afins) e o `numeros` chama o `atendimento` direto ao criar um número. Esta spec desfaz
essas causas **sem mudar comportamento**.

## Decisões
- **D1 (dono, ADR-001 aceita):** utilitários sem regra de negócio vão para `base.*`; o cliente da Anthropic vai para um
  módulo `ia`.
- **D2 (sessão):** o expurgo diário vira um laço que chama as partes registradas pelos módulos: interface
  `base.expurgo.ParteDoExpurgo` (nome, `int expurgar()` ou equivalente), uma implementação em cada módulo (webhook,
  central, logs, atendimento.assistente). Ordem, mensagens de log (INFO/ERROR), o `try` por parte e o "só no perfil"
  ficam idênticos (ordem fixada por `@Order`; os testes do expurgo da 18b e da 21b são a especificação).
- **D3 (sessão):** `numeros → atendimento` (`GanchoNumeroCriado` → `ConfigDoAtendimento`) vira evento síncrono do
  Spring (`NumeroCriado`), publicado no mesmo ponto e tratado na mesma thread e transação de hoje.
- **D4 (sessão):** mover sem mudar lógica: `webhook.Jids`, `Entrada`, `ContextoDaMensagem` → `base.whatsapp`;
  `numeros.evolution.ClienteHttp` → `base.http`; `agentes.ClienteAnthropic`, `Espera`, `OpcoesDoCliente`,
  `ErroDaAnthropic`, `TravaDeRede` (e o que mais o compilador exigir) → `ia`. Mover e mudar lógica em commits
  separados.
- **D5 (sessão):** `RegistroDoServidor` (`logs`, desde a 23a) deixa de importar `numeros.evolution.WebhookDosNumeros`:
  uma interface em `base` implementada pelo `numeros`.

## Escopo
1. D2, D3, D5 (lógica de ligação, comportamento idêntico) e D4 (mover).
2. Store do ArchUnit regravado: a regra 1 encolhe (meta: zero ciclos entre módulos; o que sobrar é listado no PR com o
   motivo); nenhuma outra regra cresce.
3. `progresso.md` com os números antes e depois.

## Fora do escopo
- Mudar texto de log, ordem do expurgo, retenções, `compat/`, cliente HTTP novo (ADR-008 é outra spec), scheduler.

## Critérios de aceite
- **CA23b.1** Dado o expurgo diário nos dois perfis, quando o ciclo roda, então as mensagens de log e o que é apagado
  são os mesmos de antes (testes do expurgo da 18b e 21b verdes sem mudança além de `import`).
- **CA23b.2** Dado a criação de um número no ATENDIMENTO, quando ela acontece, então a configuração do atendimento é
  criada como antes, na mesma transação (teste: falha na criação da config desfaz o número, se hoje desfaz).
- **CA23b.3** Dado o ArchUnit, quando roda, então a regra 1 tem menos violações que antes (número no PR) e nenhuma
  regra cresce.
- **CA23b.4** Dado a suíte, o contrato e o golden, quando rodam, então passam.

## Testes exigidos
- CA23b.1, CA23b.2 → testes existentes do expurgo e de criação de número; um teste novo para a transação do evento se
  não houver.
- CA23b.3 → ArchUnit. CA23b.4 → suíte completa e esteira.

## Verificação ponta a ponta
- Esteira verde; depois do deploy: log da subida dos dois perfis com o expurgo como antes e sem ERROR; criar número
  não é exercitado em produção.
