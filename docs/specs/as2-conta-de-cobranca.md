# AS2 — Conta de cobrança para todo cliente (correção achada no Lote 2)

> Achado da homologação da spec AS no sandbox (16/12/2026, Lote 2): um cliente criado pela equipe em "Novo cliente"
> (`Provisionamento.criarCompleto`) não tem linha em `equipe.conta`. Só `equipe.aprovar_cliente` (aprovação do cadastro)
> cria a linha; `equipe.gravar_dados_cadastrais` (V33) só faz `UPDATE`. Resultado: mesmo com os dados de cobrança
> completos na ficha, "Ligar no Asaas" e "Gerar link do cartão" recusam com 422 `dados_de_cobranca`
> (`BaseDaLigacao.ler`), para sempre.

## Objetivo
Todo cliente com dados cadastrais de cobrança tem a sua linha em `equipe.conta`, venha ele do cadastro ou da equipe,
para que a ligação no Asaas funcione igual nos dois caminhos.

## Decisões
- **DAS2.1 — A correção mora no banco, na gravação dos dados** (a D8 da spec D já diz que a gravação copia razão social,
  documento e e-mail de cobrança para `equipe.conta`; a função só esqueceu o caso da linha ausente). Migração **V56**
  recria `equipe.gravar_dados_cadastrais` igual à da V33, trocando o `UPDATE` da cópia por: atualiza se existe; se não
  existe, **insere só quando `nome_legal`, `documento` e `email_fiscal` da versão gravada estão TODOS preenchidos**, com
  `criado_em`/`atualizado_em` = `p_momento`. Ficha incompleta não cria conta (conta com `''` seria lida como dado real:
  a aprovação só faz UPDATE de conta existente e manteria o e-mail vazio; a trava D6 compararia o documento vazio; o aviso
  ao responsável iria para `''`); a aprovação continua criando a conta como hoje. Mesma assinatura, mesmo dono, mesmas concessões.
- **DAS2.2 — Backfill na V56**: para cada cliente com versão vigente em `equipe.dados_cadastrais` **com os três campos
  preenchidos** e sem linha em `equipe.conta`, insere a linha a partir da versão vigente. Versão incompleta não cria.
  Idempotente (`WHERE NOT EXISTS`).
- **DAS2.3 — Sem mudança em Java nem no contrato da API.** `BaseDaLigacao` continua exigindo razão social, documento e
  e-mail preenchidos.
- **DAS2.5 — Nome do item do checkout** (achado no sandbox: 400 `invalid_object`, "o campo name só pode conter no máximo 30 caracteres"): `CheckoutDoAsaas` manda só o nome do plano cortado em 30 pontos de código em `items[].name`; "Deu Retorno" vai no `description`. O `AsaasFalso` passa a recusar `items[].name` acima de 30.
- **DAS2.4 — Voltar**: a imagem anterior roda sobre a V56 (`atualizar-java.sh`: `56) echo 55`), porque só a função muda
  e as linhas novas são do mesmo formato.

## Escopo
- `src/main/resources/db/migration/V56__conta_de_cobranca_para_todo_cliente.sql`.
- `deploy/vps/atualizar-java.sh`: entrada `56) echo 55`; `deploy/tests/test_flyway_no_rollback.py` (caso "sem volta"
  passa para V57, como foi feito na V55).
- Testes.

## Fora do escopo
- Mensagem amigável para o código `dados_de_cobranca` na tela de cobrança da equipe (registrar em pendências).
- Qualquer mudança no fluxo de criação de cliente.

## Critérios de aceite
- **CAAS2.1** Cliente criado pela equipe (sem `equipe.conta`): gravar dados cadastrais com nome legal, documento e
  e-mail fiscal cria a linha em `equipe.conta` com esses valores.
- **CAAS2.2** Cliente que já tem `equipe.conta`: gravar dados continua atualizando como hoje (o que a versão deixa vazio
  não apaga o que a conta tem), sem linha duplicada.
- **CAAS2.3** Depois de CAAS2.1, gerar o link do cartão (checkout) e ligar no Asaas não recusam mais com
  `dados_de_cobranca` (com o `AsaasFalso`).
- **CAAS2.4** O backfill da V56 cria a linha para o cliente com dados vigentes completos e sem conta, e não toca quem já tem nem cria para versão incompleta.
- **CAAS2.5** `atualizar-java.sh` e o teste de "sem volta" aceitam a V56.
- **CAAS2.7** Pendente que grava ficha parcial (sem e-mail fiscal): nenhuma conta é criada; a aprovação, com o e-mail do formulário, deixa a conta com esse e-mail.
- **CAAS2.8** Cliente sem conta, com baixa manual `pago`, grava ficha sem documento (nenhuma conta) e depois informa o documento pela 1ª vez: não é `bloqueada`.
- **CAAS2.6** O checkout manda `items[].name` com no máximo 30 caracteres para qualquer nome de plano (o `AsaasFalso` recusa acima de 30, como o sandbox).

## Testes exigidos
Integração (Testcontainers, como os testes da V33/V55) para CAAS2.1, 2.2, 2.4; teste do fluxo da ligação com o
`AsaasFalso` para CAAS2.3; o teste Python do deploy para CAAS2.5. Nada fala com rede.

## Verificação ponta a ponta
Depois do deploy: no painel de produção (Asaas no sandbox), o cliente de homologação criado pela equipe gera o link do
cartão sem recusa.
