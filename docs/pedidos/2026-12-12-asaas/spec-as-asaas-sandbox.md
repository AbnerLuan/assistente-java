# Spec AS — Asaas no sandbox, pronto para a virada

> 12/12/2026. Escrita para o Claude Code rodar no `assistente-java`. **Não refaz a spec A**: a integração (`base/equipe/cobranca/**`, `cobranca/ReceptorDoAsaas`, V29) já está na `main`, desligada por chave. Esta spec fecha o que a A deixou para "confirmar no sandbox", homologa o fluxo inteiro com chave de sandbox e deixa a virada para produção como troca de três variáveis.
>
> **Não mexer** nos arquivos que os lotes 3 a 6 da spec X estão tocando (branches `spec-x-lote*`). Trabalhar numa branch nova a partir da `main` atualizada (`git fetch` antes). Se precisar de migração, pegar o próximo número livre **no momento do merge**, não agora.

## Objetivo
Quando o CNPJ sair, ligar a cobrança real deve ser: abrir a conta de produção, trocar `ASAAS_API_KEY`, `ASAAS_URL` e `ASAAS_WEBHOOK_TOKEN`, recriar o webhook no painel de produção, e fazer uma assinatura real pequena com estorno. Nada de código nesse dia.

Pronto quando:
1. Todo item marcado "**confirmar na documentação oficial**" na `docs/specs/a-cobranca-asaas.md` foi conferido no sandbox, com o resultado registrado na própria spec A e em `docs/pendencias.md`.
2. O roteiro ponta a ponta (seção Lote 2) passou contra o sandbox: ligar, pagar, atrasar, suspender, pagar de novo, reativar, cancelar.
3. O cartão na ativação (A4, item 2) está decidido com base no teste do Lote 1 e, se aprovado, implementado atrás de `assistente.cobranca.cartao-na-ativacao`.
4. O anual em 12x no cartão (decisão de 07/12, `00-Direcao/decisoes.md`) tem caminho no sistema ou ficou explicitamente manual.
5. O checklist da virada (fim deste arquivo) está em `deploy/vps/README.md`.

## O que já existe (não refazer)
- Cliente HTTP do Asaas com `access_token` + `User-Agent: DeuRetorno/1`, prazo 10 s (`asaas/ClienteDoAsaas`, `ConfigDoAsaas`).
- **Credenciais por variável de ambiente já prontas**: `ASAAS_ATIVO`, `ASAAS_URL`, `ASAAS_API_KEY` (crua, via `Segredos`, entre aspas simples no `.env` por causa do `$`), `ASAAS_WEBHOOK_ATIVO`, `ASAAS_WEBHOOK_TOKEN`, `COBRANCA_REGUA_MODO`. A subida recusa chave `$aact_hmlg_` com URL de produção e o contrário, e recusa webhook ligado com Asaas desligado (`ConfigDoAsaas`). Documentado em `deploy/vps/README.md` (linhas ~518–533).
- Assinatura: "Ligar no Asaas" pela equipe (`POST /api/equipe/clientes/{id}/assinatura/asaas`), 1º vencimento no fim do teste/cortesia, idempotência por `externalReference`.
- Webhook `POST /api/asaas/webhook`: token em tempo constante no cabeçalho `asaas-access-token`, grava antes do `200`, idempotente, reprocesso e conciliação das 06:00. O Asaas é a fonte da verdade (lê `GET /v3/payments/{id}`).
- Inadimplência: régua `desligada | simulacao | ativa`, suspende no 5º dia, cancela no 15º (também no Asaas), reativa sozinho ao pagar se foi a régua que suspendeu. Cortesia, condição comercial, baixa manual.
- Preços no banco (`equipe.preco_do_plano`, V29): estética R$ 297/mês e R$ 2.673/ano. **Não tem** o anual 12x.
- A4 só no portão (409 `cobranca_pendente`); o passo "Forma de pagamento" do formulário **não** existe.

## O que a documentação do Asaas já confirma (lido em 12/12/2026)
- Sandbox: conta separada em `sandbox.asaas.com`, **aprovação automática**, "não é necessário enviar documentos reais"; os dados só precisam ter formato válido. **Dá para abrir hoje, sem CNPJ.** URL `https://api-sandbox.asaas.com/v3`. O sandbox manda e-mail/SMS de verdade: usar só e-mails nossos nos clientes de teste.
- Webhook: cabeçalho `asaas-access-token` (confere com o código). 15 tentativas com intervalo crescente, depois **a fila é interrompida**; eventos guardados por 14 dias; e-mails de alerta na 5ª, 10ª e 15ª falha.
- Cartões de teste: aprovam `4539 6560 4839 2220` (Visa) e `5263 8372 5327 8275` (Master); recusam `4916 5613 5824 0741` (Visa) e `5184 0197 4037 3151` (Master). Validade futura qualquer, CVV fictício.
- Tokenização (`POST /v3/creditCard/tokenizeCreditCard`) guarda o cartão sem cobrar, sem pedir habilitação, **mas exige que o número do cartão passe pelo nosso servidor** (PCI). Descartada para a A4.
- **Checkout do Asaas** (`POST /v3/checkouts`) com `chargeTypes: ["RECURRENT"]` e `subscription.nextDueDate`: o cliente digita o cartão na página do Asaas e a assinatura nasce com a primeira cobrança na data dada. Eventos `CHECKOUT_PAID` e `SUBSCRIPTION_CREATED`; link vale de 10 a 1440 min. A doc **não diz** se há cobrança/pré-autorização no ato nem se o cartão fica salvo. É o teste principal do Lote 1.
- Checkout com `chargeTypes: ["INSTALLMENT"]` parcela no cartão até 21x.
- Prefixos `$aact_hmlg_` / `$aact_prod_` e a exigência de `User-Agent`: **não achei na doc**; conferir no Lote 1 com a chave real.

## Lote 0 — Abner (15 min, sem código)
1. Criar a conta em `sandbox.asaas.com` com e-mail próprio (não o de produção). Dados fictícios em formato válido servem.
2. Integrações → gerar chave da API. Guardar no gerenciador de senhas. Anotar o prefixo.
3. Gerar o token do webhook: `openssl rand -hex 24` (48 caracteres).
4. Em Configurações → Notificações, deixar só e-mail (D16).
5. Passar a chave ao Claude Code **só como variável de ambiente** da sessão (`ASAAS_SANDBOX_KEY`), nunca colada em arquivo do repositório.

## Lote 1 — Conferir o Asaas de verdade (Claude Code, só pedidos que saem)
Um script `scripts/asaas-sandbox/conferir.sh` (curl + jq), que lê `ASAAS_SANDBOX_KEY` do ambiente, **recusa rodar se a chave não começar com o prefixo do sandbox ou a URL não for a do sandbox**, nunca imprime a chave e grava as respostas (sem cabeçalhos) em `scripts/asaas-sandbox/saida/` (no `.gitignore`). Nenhum teste da suíte chama o sandbox (garantia da spec A).

Conferir e registrar:
1. Prefixo da chave; `User-Agent` obrigatório? (pedido sem ele).
2. Cliente: `POST /v3/customers` com CNPJ de teste válido; depois trocar `cpfCnpj` e `name` num cliente que já tem cobrança (pendência da spec D).
3. Assinatura mensal no cartão com `nextDueDate` daqui a 30 dias: o que o Asaas gera na hora (cobrança pendente? `invoiceUrl`?). Conferir o mapa de status que `MapaDoAsaas` usa contra os status reais.
4. Pagar a fatura com o cartão que aprova e com o que recusa; anotar os status e eventos (`PAYMENT_CREATED`, `PAYMENT_CONFIRMED`, `PAYMENT_RECEIVED`, `PAYMENT_OVERDUE`, `PAYMENT_CREDIT_CARD_CAPTURE_REFUSED`…).
5. **Teste da A4:** `POST /v3/checkouts` com `RECURRENT`, `MONTHLY`, `nextDueDate` = hoje + 30, valor 297. Pagar com o cartão de teste. Responder: (a) houve cobrança ou pré-autorização hoje? (b) a assinatura nasceu com a 1ª cobrança no dia 30? (c) o `externalReference` (ou equivalente) volta no evento, para ligar ao nosso cliente? (d) que evento chega?
6. **Teste do 12x:** cobrança parcelada `POST /v3/payments` com `billingType: CREDIT_CARD`, `installmentCount: 12`, `totalValue: 2844`, `dueDate` futuro. Ver: a fatura deixa o cliente escolher o cartão? Chegam 12 `payment` com o mesmo `installment`? Os eventos das parcelas seguintes chegam sozinhos?
7. Atualização de valor da assinatura (`POST /v3/subscriptions/{id}` com `value` e `updatePendingPayments`) e cancelamento (`DELETE`).
8. Sem `id` no evento? (a spec A tem plano B com sha256; ver se precisa.)

Saída do lote: uma seção "Conferido no sandbox em DD/MM" no fim da `docs/specs/a-cobranca-asaas.md`, cada "confirmar na documentação oficial" riscado com o resultado, e as divergências corrigidas no código com teste no `AsaasFalso`. Se o item 5(a) mostrar cobrança no ato, **parar** e trazer para o Abner antes do Lote 3.

## Lote 2 — Homologação ponta a ponta contra o sandbox
Em vez de pôr a produção no sandbox já agora (D20), rodar primeiro **local**, para poder encurtar os dias da régua sem mexer na produção:
1. Subir local com `ASAAS_ATIVO=true`, `ASAAS_URL=https://api-sandbox.asaas.com/v3`, `ASAAS_API_KEY` do sandbox, `ASAAS_WEBHOOK_ATIVO=true`, `ASAAS_WEBHOOK_TOKEN`, `COBRANCA_REGUA_MODO=ativa`, e os dias da régua encurtados por propriedade (`dias-para-suspender=1`, `dias-para-cancelar=2`, `intervalo=1m`).
2. Expor o webhook com um túnel temporário (`cloudflared tunnel --url http://localhost:<porta>`, sem conta) e cadastrar o webhook no painel do **sandbox** com a URL do túnel, o token e os eventos `PAYMENT_*` (+ `CHECKOUT_*`/`SUBSCRIPTION_*` se o Lote 3 for adiante).
3. Roteiro, com um cliente de teste por cenário e e-mail nosso:
   - ligar a cobrança mensal → cliente e assinatura aparecem no painel do sandbox, `link_fatura` na ficha;
   - pagar com cartão que aprova → `ativa`, evento gravado e tratado, faixa do cliente some;
   - fatura que vence sem pagar (usar "confirmar pagamento"/vencimento do sandbox ou uma cobrança com vencimento hoje e esperar a virada do dia) → `atrasada` → `suspensa` (a IA para, mensagens continuam gravadas) → pagar → reativa sozinho;
   - suspensão manual da equipe não reativa por pagamento;
   - cancelamento no dia `dias-para-cancelar` cancela também no Asaas;
   - cortesia até uma data → 1º vencimento depois dela (é o caminho do piloto: grátis até a virada, depois R$ 297);
   - webhook com token errado → 401, nada gravado; derrubar a aplicação 5 min → o Asaas reentrega e a conciliação das 06:00 (rodar à mão) fecha sem diferença.
4. Registrar o resultado em `docs/pendencias.md`. Só depois disso, se o Abner quiser, a semana de produção apontando para o sandbox da D20 (com os dias normais da régua).

## Lote 3 — Cartão na ativação (A4, item 2), só se o Lote 1 confirmar "sem cobrança no ato"
Usar o Checkout do Asaas, nunca a tokenização (o número do cartão não passa pelo nosso servidor):
1. Passo "Forma de pagamento" no formulário de ativação: o servidor cria o checkout `RECURRENT` com `nextDueDate` = fim do teste e devolve só o link; o cliente vai para a página do Asaas.
2. `CHECKOUT_PAID`/`SUBSCRIPTION_CREATED` no receptor existente (mesma caixa `equipe.evento_asaas`, mesma regra "lê o Asaas antes de aplicar"): grava `asaas_assinatura_id` e `cartao_confirmado_em`.
3. Link expirado: botão "gerar outro link". Sem cartão, o portão da A4 (409) já segura a aprovação; cortesia passa.
4. Testes no `AsaasFalso` (checkout criado, evento repetido, evento fora de ordem, link expirado), tudo atrás de `cartao-na-ativacao=false` por padrão.
Se o Lote 1 mostrar cobrança no ato: fica o fluxo de hoje (cartão cadastrado ao pagar a 1ª fatura no dia 31) e a página de venda/Termos precisam parar de dizer "pede cartão" — levar ao Abner.

## Lote 4 — Anual 12x no cartão (precisa de decisão do Abner antes)
Hoje o banco só tem `mensal` e `anual` (à vista). Recomendação: **periodicidade nova `anual_12x`** (CHECK + preço semente 284400 numa migração nova; nada de preço no código, `SemPrecoNoCodigoTest`), cobrada como **cobrança parcelada** do Lote 1 item 6, com vencimento no fim do teste e renovação a cada 12 meses pela régua. A vigência conta da 1ª parcela confirmada; as parcelas seguintes não mudam o estado salvo estorno/contestação. Alternativa mais barata: deixar manual (a equipe cria o parcelamento no painel do Asaas e dá baixa manual), como dizia a resposta 9 da spec A — funciona para os 5 primeiros clientes, mas a régua não enxerga o atraso.

## Lote 5 — Pequenos fechamentos
1. Sugestão pendente da spec A (pendências, 28/11): no cancelamento `fim_do_periodo`, cancelar no Asaas na hora do agendamento, para não gerar a cobrança do dia do vencimento.
2. `deploy/vps/README.md`: incluir o checklist da virada abaixo e o runbook do webhook atualizado com o que o Lote 1 confirmou (fila interrompida após 15 falhas, alertas por e-mail).

## Fora do escopo
Nota fiscal (D18), Pix Automático, Pix de ativação, split, subcontas, migração da Evolution para a Meta.

## Checklist da virada para produção (o dia do CNPJ)
Pré-requisitos: CNPJ ativo; conta PJ do Asaas aberta no CNPJ (Ju titular) e **aprovada para cartão recorrente**; taxas conferidas; notificações só por e-mail.
1. Gerar a chave de produção (`$aact_prod_…`) e um token de webhook **novo** (não reaproveitar o do sandbox).
2. No `.env` do ATENDIMENTO na VPS: `ASAAS_URL=https://api.asaas.com/v3`, `ASAAS_API_KEY='$aact_prod_…'` (aspas simples), `ASAAS_WEBHOOK_TOKEN=…`, `ASAAS_ATIVO=true`, `ASAAS_WEBHOOK_ATIVO=true`, `COBRANCA_REGUA_MODO=simulacao`.
3. Reiniciar. A subida tem de passar (ela recusa chave e URL de ambientes trocados).
4. No painel de **produção** do Asaas: webhook `https://app.deuretorno.com.br/api/asaas/webhook`, token novo, eventos `PAYMENT_*` (+ checkout/assinatura se o Lote 3 entrou), fila não sequencial. Desativar o webhook do sandbox que apontava para a produção, se existir.
5. Ids do sandbox gravados no banco (`asaas_cliente_id`, `asaas_assinatura_id`) **não valem** em produção: limpar os clientes de teste internos antes (lista e SQL no runbook do Lote 2; nenhum cliente real pode ter id do sandbox).
6. Assinatura real do Abner no plano mensal, pagar com cartão próprio, ver o evento tratado, **estornar** no painel e ver o estorno avisar a equipe sem suspender (D17).
7. `COBRANCA_REGUA_MODO=simulacao` por 2–3 dias, ler a prévia (`previa`) e o log; então `ativa`.
8. Pilotos: encerrar a cortesia com data e ligar a cobrança de cada um (1º vencimento = data combinada, R$ 297).
9. Termos v3 com CNPJ e o anual 12x publicados antes do primeiro cliente pagante.
Voltar: `ASAAS_ATIVO=false` e `COBRANCA_REGUA_MODO=desligada` (reinício, sem deploy); desativar o webhook no painel do Asaas **antes** de desligar `ASAAS_WEBHOOK_ATIVO`.

## Riscos
- Sandbox manda e-mail de verdade: clientes de teste só com e-mails nossos.
- Túnel temporário expõe o local: desligar ao fim do teste; o token protege a rota, mas não deixar rodando.
- Se a fila do webhook for interrompida (15 falhas), nada chega até reativar no painel; a conciliação diária cobre, mas com até 24 h de atraso numa reativação.
- O piloto em produção não tem assinatura: a régua nunca o toca (D3). Só passa a ser cobrado quando a equipe ligar a cobrança.
