# B — Plano na aprovação do cadastro (a assinatura em teste nasce junto)

> Pedido do dono (2026-11-29, opção B). Base: `main` depois da spec A (cobrança) e da W3 (tela Plano do cliente).

## Objetivo
Hoje aprovar um cadastro ativa o cliente sem assinatura, e a tela "Plano e pagamento" dele fica vazia até a equipe lembrar de usar "Criar assinatura" em `equipe/clientes/:id/cobranca`. Passa a valer: a equipe escolhe o plano na ficha do cadastro, e aprovar cria a assinatura em teste (30 dias) na mesma operação. Pronto quando o cliente aprovado já abre o painel vendo "Teste grátis: dia 1 de 30".

## Decisões
- **Plano obrigatório na aprovação (dono, 2026-11-29):** o corpo de `POST /api/equipe/cadastros/{id}/aprovar` passa a ser `{"plano": "<código>"}`. Sem corpo (ou `null`): 422 com loc `["body"]`; corpo `{}`: loc `["body","plano"]` (o comportamento FastAPI de sempre, "Field required"). Plano inexistente, inativo ou sem preço mensal vigente: 422 com loc `["body","plano"]` e msg `plano_inexistente`, `plano_inativo` ou `plano_sem_preco`. Em qualquer 422 nada é aprovado.
- **Mesmo serviço, sem regra duplicada (dono):** a assinatura nasce por `Cobranca` (o miolo que o "Criar assinatura" usa, extraído para `criarNaTransacao`): mesma validação, mesma versão de preço, mesmo recálculo, mesmo evento (`criacao`, origem `equipe`, motivo "assinatura criada na aprovação do cadastro no plano X") e mesma linha na auditoria do cliente. Com o Asaas desligado (produção), nasce sem ligação no Asaas, como o "Criar assinatura".
- **Periodicidade e prazo (sessão, registrar):** a assinatura nasce **mensal** e com `teste_ate = hoje + 29` (o 30º dia contando o de hoje; é o que a W3 lê como "dia 1 de 30" no primeiro dia). Trocar para anual ou estender o teste continua sendo ação da equipe na tela Cobrança.
- **Atomicidade (dono, ou outra escolha justificada):** aprovar e criar a assinatura rodam numa transação só (`Cobranca.aprovarComAssinatura`). Se criar a assinatura falhar, o cliente não fica aprovado (nem conta de cobrança, nem permissões, nem e-mail "conta ativada"). Escolhida porque o inverso (aprovado sem assinatura) é exatamente o buraco que esta spec fecha.
- **Já tem assinatura viva:** a aprovação não cria outra (a existente fica como está). O plano enviado ainda é conferido (422 igual). Vale, por exemplo, com `assistente.cobranca.cartao-na-ativacao` ligada, em que a assinatura precisa existir antes da aprovação.
- **Pré-seleção (sessão, registrar):** o modelo não tem plano "padrão"; a ficha vem com o **mais barato** (menor preço mensal vigente) marcado. A lista é a de `GET /api/equipe/planos` (já existente) filtrada no painel: ativos e com preço mensal vigente. Nenhuma rota nova, nenhuma migração.
- **Link "Quer outro plano? Fale com a gente":** já existe na tela Plano do cliente (bloco "Fale com a gente", W3); nada a fazer. A troca de plano pelo cliente é outra spec.

## Escopo
- `POST /api/equipe/cadastros/{id}/aprovar` com o corpo acima, aprovando e criando a assinatura na mesma transação.
- Ficha do cadastro (`equipe/ficha-do-cadastro`): seletor de plano (nome e preço mensal), mais barato marcado, "Aprovar" desabilitado sem plano, aviso se não há plano elegível, mensagem para o 422.
- Contrato `docs/contrato/openapi-atendimento.json` (corpo do aprovar) e o motivo do golden.
- Testes e este registro nas pendências ("Spec B").

## Fora do escopo
- Troca de plano pelo cliente; periodicidade anual ou teste diferente de 30 dias na aprovação; ligar o Asaas; mudar `Criar assinatura`; nova rota de planos; migração.

## Arquivos e interfaces
- `base/equipe/cobranca/Cobranca.java`: `criarNaTransacao` (miolo extraído, sem mudar o `criarAssinatura`) e `aprovarComAssinatura(clienteId, plano, quem, aprovar)`.
- `base/equipe/provisionamento/Aprovacao.java`: `aprovar(clienteId, membro, plano)`.
- `equipe/CadastrosDaEquipeController.java`: lê e valida o corpo (`@ComCorpoJson`, campo extra proibido, 1 a 60 caracteres).
- Front: `equipe.service.ts` (`aprovar(id, plano)`), `ficha-do-cadastro.page.ts`.
- Sem rota nova: `CatalogoDePermissoes` não muda (a aprovação já exige a função `equipe`). Auditoria: a escrita da rota já é auditada; a criação da assinatura soma a linha `POST /api/equipe/clientes/{id}/assinatura` no cliente.

## Critérios de aceite
- **CAB.1** Dado um cadastro pendente com formulário enviado e um plano ativo com preço mensal, quando a equipe aprova com `{"plano": código}`, então o cliente fica `ativo` e existe uma assinatura `teste`, mensal, nesse plano, com `teste_ate` = hoje + 29, sem ligação no Asaas, com o evento `criacao`.
- **CAB.2** Dado o corpo ausente, sem `plano`, com `plano` vazio ou não texto, ou com campo a mais, quando aprova, então 422 (loc `["body"]` sem corpo; `["body","plano"]` nos demais casos) e o cliente segue pendente, sem assinatura.
- **CAB.3** Dado um plano inexistente, inativo ou sem preço mensal vigente, quando aprova, então 422 com loc `["body","plano"]` e nada é aprovado; com um plano bom a mesma ficha aprova.
- **CAB.4** Só a equipe aprova: usuário do cliente, sessão de acesso e usuário pendente recebem 403 e nada muda (já coberto pela fila, agora com o corpo novo).
- **CAB.5** Dado um cliente que já tem assinatura viva, quando aprova, então aprova sem criar outra e a existente fica intacta.
- **CAB.6** Dado que criar a assinatura falha depois de liberar o cliente, então a aprovação desfaz: cliente pendente, ativação sem decisão, sem conta de cobrança, sem permissões, sem e-mail.
- **CAB.7** Dado o cliente aprovado, quando abre "Plano e pagamento", então `GET /api/conta/cobranca` entrega `estado: teste`, `teste_ate` e o plano, e a tela mostra "Teste grátis: dia 1 de 30".
- **CAB.8** O contrato descreve o corpo (`openapi-atendimento.json`) e `ContratoDasRotas*Test` e o golden seguem verdes.
- **CAB.9** A ficha lista só planos ativos com preço mensal, mais barato marcado, "Aprovar" envia o plano escolhido, sem plano elegível avisa e bloqueia, e o 422 mostra que o plano não está disponível.

## Testes exigidos
- CAB.1, 2, 3, 4, 5: `AprovacaoComPlanoTest` e `FilaDeAprovacaoTest` (integração, Postgres). CAB.5 também em `AprovacaoComCobrancaTest` (assinatura criada antes).
- CAB.6: `AprovacaoAtomicaTest` (falha injetada em `inserirAssinatura`).
- CAB.7: `AprovacaoComPlanoTest` (API do cliente) e `spec-w3-casco-e-contas.spec.ts` (tela).
- CAB.8: `ContratoDasRotas*Test`, `GoldenAtendimentoTest`.
- CAB.9: `spec-c3-fila.spec.ts`.

## Verificação ponta a ponta
- `./mvnw.cmd -q -B test -Dtest='AprovacaoComPlanoTest,AprovacaoAtomicaTest,AprovacaoComCobrancaTest,FilaDeAprovacaoTest,Cobranca*Test,ContratoDasRotas*Test,*Golden*' -Dsurefire.failIfNoSpecifiedTests=false`; front `npx ng test --watch=false --include='src/app/equipe/**/*.spec.ts' --include='src/app/cliente/**/*.spec.ts'` e `npx ng build`.
- Depois do deploy: aprovar um cadastro de teste escolhendo o plano; conferir em `equipe/clientes/:id/cobranca` a assinatura em teste e, entrando como o cliente, "Teste grátis: dia 1 de 30".
