# ADR-016 — Cobrança no Asaas: estado calculado, Asaas como fonte da verdade, webhook como aviso

- **Status:** Aceita (spec A, `docs/specs/a-cobranca-asaas.md`, entrega única A1 a A4, 2026-11-28).
- **Decide:** como o estado da assinatura nasce, como o Asaas entra, como o webhook é recebido e onde isso mora.

## Contexto

O Deu Retorno cobra por assinatura (teste de 30 dias, plano, periodicidade, cortesia) pelo Asaas. O estado manda no cliente: no 5º dia de atraso o cliente é suspenso (a IA para; as
mensagens continuam gravadas) e, ao pagar, volta sozinho. Webhooks chegam repetidos, atrasados e fora de ordem; a equipe age por cima; mais de uma instância pode rodar.

## Decisão

1. **O estado é calculado, não empilhado.** `EstadoDaAssinatura.calcular` (função pura) devolve o estado dos fatos guardados (teste, cortesia, cobranças e vencimentos, suspensão
   manual, cancelamento). Roda depois de cada fato novo e a cada volta da régua; só grava quando muda, numa transação com `SELECT ... FOR UPDATE` da assinatura. O vencimento em aberto
   mais antigo manda: 1º dia = `atrasada`, 5º = `suspensa`, 15º = `cancelada`. Estorno e contestação não contam como pagos nem como vencimento (a equipe decide).
2. **A ponte para `cliente.situacao`** é `equipe.mudar_situacao_da_cobranca` (só `ativo <-> suspenso`, só na camada da equipe), na mesma transação. `cancelada` fica `suspenso`, nunca
   `encerrado` (o cliente precisa entrar para ver o aviso e o histórico). Cliente sem assinatura nunca é tocado.
3. **O Asaas é a fonte da verdade; o webhook é só o aviso.** Ao tratar `PAYMENT_*` o código lê `GET /v3/payments/{id}` e grava o que o Asaas diz agora; o corpo do evento nunca é
   aplicado (um evento forjado que passasse pelo token não muda nada que o Asaas não confirme). Mapa de status em `MapaDoAsaas`; valores `BigDecimal` -> centavos, com no máximo duas casas.
4. **Webhook "pelo menos uma vez".** `POST /api/asaas/webhook`: token em `asaas-access-token`, comparado em tempo constante (SHA-256 dos dois); sem token, errado ou com o do servidor
   vazio, `401` sem gravar. Grava em `equipe.evento_asaas` (chave = `id` do evento) **antes** do `200`; o tratamento roda depois, em outra thread. Banco fora responde `503` (o Asaas
   reentrega; a Evolution não reentrega, por isso lá a garantia 3 manda sempre `200`). Reprocesso a cada 60 s (compare-and-set sobre `tentativa_em`), no máximo 5 tentativas, depois
   `falhou` com aviso à equipe. Conciliação diária lê as cobranças de cada assinatura ligada. O corpo some ao tratar; a tabela é expurgada em 30 dias.
5. **O receptor e as tarefas moram na camada da equipe** (ADR-015): as tabelas são do schema `equipe`, o receptor é o **único caminho sem sessão que abre a camada**, e a régua, o
   reprocesso e a conciliação percorrem assinaturas, não clientes (por isso não passam pelo `PercursoDosClientes`). O SQL fica em `base/equipe/cobranca/`.
6. **Preço no banco, nunca no código.** `equipe.preco_do_plano` (versionado, só `INSERT`), com a escolha, caso a caso, do que acontece com as assinaturas existentes (`novas`,
   `todas_em_dias`, `todas_agora`); condições por cliente em `equipe.condicao_comercial` (preço especial, desconto, teste estendido, cortesia). Um teste varre o fonte pelos valores da semente.
7. **O cartão nunca passa pelo nosso servidor:** a pessoa o digita na fatura do Asaas.
8. **Segredos:** `ASAAS_API_KEY` e `ASAAS_WEBHOOK_TOKEN` entram na garantia 4 do `CLAUDE.md` e no `MascaraDoRegistro` (sufixos `_API_KEY` e `_TOKEN` e os cabeçalhos `access_token` e
   `asaas-access-token`); nunca vão a log, resposta ou banco. A subida recusa chave de sandbox com URL de produção e o contrário.

## Consequências

- Tudo atrás de três chaves desligadas (`COBRANCA_REGUA_MODO`, `ASAAS_ATIVO`, `ASAAS_WEBHOOK_ATIVO`): a produção de hoje não muda.
- `equipe.fatos_da_cobranca(bigint)` é `SECURITY DEFINER`: o cliente lê a PRÓPRIA cobrança (`GET /api/conta/cobranca`) sem abrir a camada; devolve `NULL` para outro cliente.
- A homologação roda no sandbox do Asaas antes da chave de produção (spec A, D20). Nenhum teste fala com o Asaas: o `AsaasFalso` roda no loopback.
