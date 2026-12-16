# AS3 — Telefone no checkout, mensagens legíveis e aviso único no estorno parcelado

> Achados do Lote 2 da spec AS (16/12/2026, produção com o Asaas no sandbox), registrados em `docs/pendencias.md`:
> 1. "Gerar link do cartão" do cliente 6 falhou com 502 `asaas_indisponivel`: o Asaas recusou o checkout com 400
>    `invalid_object` ("O campo phone deve existir") porque o customer foi criado sem telefone (a ficha não tinha o
>    telefone do responsável).
> 2. A tela mostra o código cru (`dados_de_cobranca`, `asaas_indisponivel`) em vez de uma frase.
> 3. O log do 400 só traz `errors[].code`; sem a descrição não dá para saber o que o Asaas pediu.
> 4. O estorno de uma assinatura anual em 12x gerou 12 e-mails à equipe (um por parcela).

## Objetivo
O link do cartão nunca falha por falta de telefone sem dizer isso com clareza; quem usa o painel lê uma frase, não um
código; o log diz o que o Asaas recusou; um estorno parcelado gera um aviso só.

## Decisões
- **DAS3.1 — Telefone obrigatório antes de chamar o Asaas, só no checkout do cartão.** `CheckoutDoAsaas` confere, depois
  de `BaseDaLigacao.ler` e antes de qualquer POST, que a versão vigente dos dados cadastrais tem `responsavel_telefone`
  com 10 ou 11 dígitos depois da normalização da DAS3.3; senão `422 telefone_obrigatorio`. Nada é criado no Asaas (nem o customer). A ligação do
  anual e a de boleto/PIX não mudam (o Asaas não pediu telefone nelas).
- **DAS3.2 — Customer que já existe sem telefone.** Se o customer do Asaas já existe (ligado ou achado por
  `dr-cliente-<id>`), antes do checkout o sistema manda o `mobilePhone` da versão vigente pelo mesmo caminho de
  `DadosNoAsaas` (update do customer), sob a mesma trava por cliente dos envios da versão e relendo o telefone da versão
  vigente sob a trava (uma versão salva entre a leitura e o envio nunca é sobrescrita pelo telefone velho). Falha nesse update = `502 asaas_indisponivel` e nenhum checkout. Assim os clientes
  criados antes da AS3 (como o 6) passam a gerar o link depois de preencher o telefone.
- **DAS3.3 — O telefone vai só com dígitos** (`mobilePhone` sem máscara, sem `+55`): o que o Asaas aceita para celular
  brasileiro. Uma normalização só (`DadosNoAsaas.normalizarTelefone`), usada pelo corpo do cliente e pelo update: só
  dígitos; com 12 ou 13 dígitos começando em 55, tira o 55; vale com 10 ou 11 dígitos. Com 11 dígitos (9 depois do DDD) o número vai em `mobilePhone`; com 10 (fixo), em `phone`, no corpo do cliente e no update antes do checkout.
- **DAS3.4 — Contrato estável: a API continua devolvendo o código em `detail`.** As frases moram no painel: um mapa
  único `mensagens-da-cobranca.ts` (código → frase) usado só nas ações do Asaas: "Ligar no Asaas" e "Gerar link do cartão"
  da equipe e "Cadastrar cartão" do cliente (as demais ações da equipe seguem mostrando o `detail` como antes). Qualquer
  outro `detail` em texto (maiúsculas, hífen, ponto, `__proto__`, frase) mostra "Não foi possível concluir. Tente de novo em instantes." (nunca o código); só a equipe vê texto livre (com espaços, como "O cliente não tem assinatura") como veio. Códigos mapeados:
  `dados_de_cobranca`, `telefone_obrigatorio`, `asaas_indisponivel`, `ligacao_em_curso`, `assinatura_cancelada`,
  `nao_e_mensal`, `ja_ligada`, `assinatura_sem_preco`, `nao_ligado` e, só para a equipe, `checkout_em_aberto`, `plano_sem_parcelado`, `parcelado_so_no_cartao` (os outros códigos que "Ligar no Asaas" e "Gerar link do cartão" devolvem). Para a equipe, `dados_de_cobranca` e
  `telefone_obrigatorio` dizem qual campo preencher na ficha; para o cliente, dizem para falar com o suporte.
  `docs/contrato/openapi-atendimento.json` ganha `telefone_obrigatorio` na descrição do 422 da rota do checkout (equipe
  e cliente), sem mudar formato.
- **DAS3.5 — Log do 400 com a descrição mascarada.** `ClienteDoAsaas` passa a logar, junto dos códigos, a
  `errors[].description` com: antes de tudo, cada valor de texto do corpo enviado nessa chamada (3 ou mais caracteres, sem
  diferenciar maiúsculas; nome, documento, e-mail, telefone, endereço, referências, itens) trocado por `***`; sem diferenciar acentos nos dois lados (`Clinica` casa com `Clínica`); depois, endereços de e-mail trocados por `***@***`,
  sequências de 3 ou mais dígitos por `***` e toda palavra que começa com maiúscula por `***`, inclusive a que abre a frase (início ou depois de `. ! ?`), exceto uma lista
  fixa de palavras comuns das mensagens do Asaas (O, A, Os, As, Não, Já, É, Este, Esta, Campo, Cliente, Cobrança, Valor, Informe,
  Para, Data, Ocorreu, Erro, Assinatura, Checkout, Telefone) quando abrem a frase (cobre nome e endereço guardados no Asaas que o 400 cita só pelo id); cortada em 200
  caracteres por erro, sem partir um par substituto. A mensagem da `FalhaNoAsaas` continua sem descrição (só o log).
- **DAS3.6 — Um aviso por parcelamento.** Quando a cobrança estornada/contestada pertence a um parcelamento
  (`installment` no pagamento do Asaas), a chave do aviso passa a ser `<estado>:parcelamento:<installment>` e o texto, fixo e idêntico entre as parcelas (a
  `Idempotency-Key` do provedor exige o mesmo corpo) e neutro ("Uma ou mais parcelas do parcelamento ... ficaram <estado>. Confira no Asaas quais parcelas..."), não afirma que o parcelamento inteiro foi atingido; as outras parcelas do mesmo parcelamento caem na mesma chave e não geram outro e-mail. Sem
  `installment`, segue `<estado>:<asaasId>`. O estado de cada cobrança continua gravado como hoje.

## Escopo
- `base/equipe/cobranca/asaas/CheckoutDoAsaas.java` (DAS3.1, DAS3.2), `DadosNoAsaas.java` (telefone só dígitos, update
  usado pelo checkout), `ClienteDoAsaas.java` (DAS3.5), `AplicadorDePagamentos.java` (DAS3.6).
- `AsaasFalso` dos testes: recusa checkout com 400 `invalid_object` quando o customer não tem `mobilePhone`, como o
  sandbox.
- Painel: `mensagens-da-cobranca.ts` e o uso dele nas telas de cobrança da equipe e do plano do cliente.
- `docs/contrato/openapi-atendimento.json` (descrição do 422), `docs/pendencias.md` (achados fechados).
- Testes.

## Fora do escopo
- Telefone na ligação do anual e no boleto/PIX.
- Validação do telefone na própria ficha (o formulário de dados cadastrais não muda).
- Virada para a chave de produção e limpeza dos clientes de teste 5 e 6.

## Critérios de aceite
- **CAAS3.1** Versão vigente sem `responsavel_telefone` (ou com menos de 10 dígitos): gerar o link do cartão (equipe e
  cliente) responde `422 telefone_obrigatorio` e o `AsaasFalso` não recebe nenhum POST.
- **CAAS3.2** Com telefone, cliente novo no Asaas: o customer nasce com `mobilePhone` só com dígitos e o checkout sai.
- **CAAS3.3** Customer já existente sem telefone e versão vigente com telefone: o sistema atualiza o customer com
  `mobilePhone` antes do checkout, e o checkout sai.
- **CAAS3.4** Falha no update do customer de CAAS3.3: `502 asaas_indisponivel`, nenhum checkout criado nem guardado.
- **CAAS3.5** O painel nunca mostra os códigos da DAS3.4: cada um vira a sua frase, nas telas da equipe e do cliente;
  código desconhecido vira a frase genérica.
- **CAAS3.6** Um 400 do Asaas com descrição contendo e-mail e números loga a descrição mascarada (sem o e-mail e sem
  sequências de 3+ dígitos), com no máximo 200 caracteres por erro; a `FalhaNoAsaas` não leva a descrição.
- **CAAS3.7** Estorno das 12 parcelas de um parcelamento (12 eventos): um único aviso à equipe; as 12 cobranças ficam
  `estornado`. Estorno de cobrança avulsa continua com um aviso por cobrança.
- **CAAS3.8** `ContratoDasRotas*Test` e os testes de contrato seguem verdes com o openapi atualizado.

## Testes exigidos
Java com `AsaasFalso` (sem rede) para CAAS3.1–3.4 e 3.7; teste de unidade do mascaramento para CAAS3.6; vitest das telas
para CAAS3.5; contrato para CAAS3.8.

## Verificação ponta a ponta
Depois do deploy, na produção (Asaas ainda no sandbox): o cliente de teste 6 sem telefone recebe a frase do telefone; com
o telefone preenchido na ficha, "Gerar link do cartão" devolve o link.
