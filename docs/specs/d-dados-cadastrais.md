# D — Dados cadastrais do cliente (negócio, responsável, cobrança) com histórico

> Pedido do Abner em 2026-11-29. Três entregas, uma branch e um PR cada: D1 (banco, regras e API; branch `spec-d1-dados-cadastrais`, migração `V33`),
> D2 (Minha conta) e D3 (Equipe). Estado: a D1 e a D2 estão implementadas; a D3 depende das rotas descritas em "Formato das rotas da D1".
> D7 (sem bloqueio duro) e D10 (CEP pelo servidor) foram adotadas; as decisões de implementação estão em `docs/pendencias.md`, seção "Spec D".

## Objetivo

Hoje guardamos do cliente só o que o formulário de ativação pede e, em `equipe.conta`, razão social, documento e e-mail de
cobrança. Falta o que a nota fiscal, o contrato e o contato exigem: tipo de pessoa, endereço, responsável, telefone de
contato, e-mail para a nota. E nada tem histórico. Resultado esperado: o cliente (e a equipe por ele) preenche e corrige
esses dados em **Minha conta**, depois do cadastro, sem travar a entrada; cada alteração vira uma versão que nunca é
apagada; a cobrança no Asaas e a ficha da equipe usam sempre a versão vigente.

## Decisões

- **D1 (Abner, 29/11): não pedir no cadastro inicial.** O formulário de ativação não ganha campo. Os dados novos são
  preenchidos depois, em Minha conta.
- **D2 (Abner, 29/11): o lugar é Minha conta**, em blocos empilhados (sem abas), cada um com o seu "Editar":
  Acesso (o que já existe), Dados do negócio, Responsável, Dados de cobrança. Plano e pagamento não ganha formulário,
  só o resumo e o atalho.
- **D3 (Abner, 29/11): nem todo cliente é clínica e nem todo cliente tem CNPJ.** Nenhum texto novo diz "clínica";
  o rótulo é "negócio". O cliente escolhe "Pessoa física" ou "Empresa".
- **D4 (Abner, 29/11): dados do responsável também quando há CNPJ**: nome completo, papel, telefone, e-mail.
  O CPF do responsável é **opcional** quando o contratante é empresa (recomendação aceita); quando é pessoa física,
  o CPF é o próprio documento e não se pede duas vezes.
- **D5 (Abner, 29/11): toda alteração é versionada.** Cada salvamento grava a ficha inteira como versão nova; a tabela
  só aceita inclusão (sem UPDATE, sem DELETE), como `aceite` e a auditoria. Salvar sem mudar nada não cria versão.
- **D6 (Abner, 29/11): trocar tipo de pessoa ou CPF/CNPJ depois do primeiro pagamento confirmado é só pela equipe.**
  Antes disso o cliente troca sozinho. Os demais campos o cliente altera sempre.
- **D7 (recomendação, a confirmar na spec): sem bloqueio duro nesta entrega.** O painel do cliente não tem botão de
  pagar (o cartão é digitado na fatura do Asaas, spec A D9) e o Asaas cria o cliente só com nome, CPF/CNPJ e e-mail.
  Então dado incompleto **não impede** aprovar nem ligar a cobrança; gera aviso para o cliente e selo para a equipe.
  O que o endereço trava é a emissão da nota, que hoje é manual.
- **D8 (recomendação): `equipe.conta` continua sendo o registro de cobrança** (com `asaas_cliente_id`). `razao_social`,
  `documento` e `email_cobranca` dela passam a ser cópia da versão vigente, atualizada na mesma transação. Assim
  `Cobranca`, `LigacaoNoAsaas` e `FichasDosClientes` não mudam de fonte.
- **D9 (recomendação): "clínica" → "negócio" só na tela.** A coluna/chave `nome_da_clinica` não é renomeada agora
  (a Q1 está mexendo nela na `V32`). Renomear vira entrega própria, se valer.
- **D10 (recomendação): busca de CEP pelo servidor** (ViaCEP, tempo limite de 3 s). Se falhar ou não achar, os campos
  de endereço abrem para digitação. A busca nunca impede salvar.

## Escopo

### D1 — Banco, regras e API

1. Tabela nova `equipe.dados_cadastrais` (uma linha por versão):

   | Coluna | Tipo | Observação |
   |---|---|---|
   | `id` | bigint identity | |
   | `cliente_id` | bigint FK `public.cliente` | |
   | `versao` | int | 1, 2, 3… por cliente; `UNIQUE (cliente_id, versao)` |
   | `tipo_pessoa` | text | `fisica` ou `juridica`; nulo enquanto não escolhido |
   | `nome_do_negocio` | text | o nome que aparece no painel (hoje `nome_da_clinica`) |
   | `nome_legal` | text | razão social (empresa) ou nome completo (pessoa física) |
   | `documento` | text | só dígitos; CPF (11) ou CNPJ (14), coerente com `tipo_pessoa` |
   | `responsavel_nome` | text | |
   | `responsavel_papel` | text | `dono`, `socio`, `gerente`, `outro` |
   | `responsavel_telefone` | text | só dígitos, com DDD; **não** é o WhatsApp conectado à IA |
   | `responsavel_email` | text | nasce com o e-mail de acesso |
   | `responsavel_cpf` | text | opcional; nulo quando `tipo_pessoa = fisica` (vale o `documento`) |
   | `cep` | text | 8 dígitos |
   | `logradouro`, `numero`, `complemento`, `bairro`, `cidade`, `uf` | text | `complemento` opcional |
   | `codigo_ibge` | text | vem da busca do CEP; nulo se digitado à mão |
   | `email_fiscal` | text | para nota e cobrança; nasce com o e-mail de acesso |
   | `criado_em` | timestamptz | |
   | `alterado_por_tipo` | text | `cliente`, `equipe`, `sistema` |
   | `alterado_por_id` | bigint | usuário do cliente ou membro da equipe (sem FK, como a auditoria) |
   | `origem` | text | `painel`, `equipe`, `aprovacao`, `migracao` |

   Schema `equipe`, RLS ligada e forçada, sem `tenant_id` (padrão da V12). A aplicação recebe só `SELECT` e `INSERT`.
   A versão vigente é a de maior `versao` do cliente.
2. Acesso do próprio cliente: no mesmo padrão em que o painel do cliente lê a cobrança dele (função restrita ao
   `app.tenant_id` da conexão). O cliente lê **só a versão vigente**; o histórico é da equipe.
3. Gravação numa transação: insere a versão nova e atualiza a cópia em `equipe.conta` (D8) quando a conta existe.
   Concorrência: dois salvamentos ao mesmo tempo não podem gerar a mesma `versao` (a `UNIQUE` segura; repetir uma vez).
4. Carga inicial (na migração): versão 1 para cada cliente existente, com `origem = 'migracao'`, a partir de
   `equipe.conta` (razão social, documento, e-mail de cobrança), das respostas do formulário de ativação (nome do
   negócio, cidade) e do usuário responsável (`equipe.ativacao.responsavel_usuario_id`: nome e e-mail).
   `tipo_pessoa` deduzido do tamanho do documento. O que não existe fica nulo.
5. Na aprovação do cadastro (`equipe.aprovar_cliente`): grava a versão 1 com `origem = 'aprovacao'`, do mesmo jeito.
6. Validação no servidor (a mesma na tela): CPF e CNPJ com dígito verificador; `documento` coerente com `tipo_pessoa`;
   telefone com DDD (10 ou 11 dígitos); CEP com 8 dígitos; UF válida; e-mails válidos; limites de tamanho. Salvar
   **parcial é permitido**: campo vazio não é erro, campo preenchido errado é.
7. "Completo" é calculado, não gravado: a API devolve `completo: boolean` e `faltando: string[]`. Obrigatórios para
   estar completo: `tipo_pessoa`, `nome_do_negocio`, `nome_legal`, `documento`, `responsavel_nome`,
   `responsavel_papel`, `responsavel_telefone`, `responsavel_email`, `cep`, `logradouro`, `numero`, `bairro`,
   `cidade`, `uf`, `email_fiscal`.
8. D6 no servidor: pedido do cliente que mude `tipo_pessoa` ou `documento` é recusado (409, código próprio) quando o
   cliente já tem pagamento confirmado em `equipe.pagamento`. A equipe pode sempre.
9. Busca de CEP: rota para usuário autenticado, que devolve logradouro, bairro, cidade, UF e código IBGE, ou
   "não encontrado" / "indisponível" (dois estados distintos). Tempo limite de 3 s, sem repetição automática.
10. Asaas: ao criar o cliente (`LigacaoNoAsaas`), além de `name`, `cpfCnpj` e `email`, mandar `mobilePhone`,
    `postalCode`, `addressNumber` e `addressComplement` quando existirem; `name` = `nome_legal` (ou
    `nome_do_negocio` se vazio). A cada versão nova de cliente com `asaas_cliente_id`, atualizar o cliente no Asaas
    (conferir o verbo na documentação). Falha do Asaas **não desfaz** a versão: registra e deixa para a equipe repetir.
    Só com `assistente.cobranca.asaas.ativo`.
11. Log e auditoria: nunca gravar CPF, CNPJ, telefone ou endereço em log; a auditoria leva ids e nomes de campo
    alterados, não valores.

### D2 — Minha conta (painel do cliente)

1. `Minha conta` passa a ter, nesta ordem: **Acesso** (o cartão atual: nome, e-mail de acesso, Trocar senha),
   **Dados do negócio**, **Responsável**, **Dados de cobrança**, e por último os documentos aceitos.
2. Cada bloco novo mostra os dados em leitura, com um botão secundário "Editar" (tamanho normal, não o botão largo).
   Editar abre o formulário no próprio bloco, com "Salvar" e "Cancelar". Um bloco aberto por vez.
3. Campos por bloco:
   - **Dados do negócio:** Nome do negócio; Segmento (só leitura, vem do cadastro).
   - **Responsável:** caixa "Sou eu o responsável" (marcada por padrão: preenche nome e e-mail com os da conta);
     Nome completo; Papel (Dono, Sócio, Gerente, Outro); Telefone de contato, com a ajuda "Para a nossa equipe falar
     com você. Não é o número atendido pela IA."; E-mail; CPF (só quando "Empresa", com "opcional" no rótulo).
   - **Dados de cobrança:** escolha "Pessoa física" / "Empresa"; Nome completo e CPF, ou Razão social e CNPJ;
     CEP, Número, Complemento (opcional); Rua, Bairro, Cidade e UF preenchidos pela busca do CEP e editáveis;
     E-mail para nota fiscal e cobrança. Texto de apoio do bloco: "Usamos estes dados para emitir a sua nota fiscal."
4. Máscaras e teclado: CPF, CNPJ, CEP e telefone com máscara e limite de caracteres; `inputmode="numeric"` neles;
   `autocomplete` correto (`postal-code`, `tel`, `email`, `name`, `organization`).
5. CEP: ao completar 8 dígitos, busca. Achou: preenche e leva o foco para Número. Não achou: "Não encontramos este
   CEP. Confira ou preencha o endereço abaixo." Indisponível: "Não conseguimos buscar o endereço agora. Preencha
   abaixo." Nos dois casos os campos ficam abertos.
6. D6 na tela: com pagamento confirmado, o tipo de pessoa e o CPF/CNPJ aparecem só leitura, com "Para trocar o CPF ou
   CNPJ, fale com a gente." e o atalho do suporte que o painel já usa.
7. Bloco incompleto mostra, em leitura, "Faltam: CEP, número" (a lista do `faltando` daquele bloco) em vez de traços.
8. Depois de salvar: mensagem "Dados salvos." e, no rodapé do bloco, "Atualizado em dd/mm/aaaa". O cliente não vê
   histórico.
9. Avisos de incompleto (D7): um item na lista de primeiros passos do Início, "Complete os dados para a nota fiscal",
   que leva a Minha conta e some quando `completo`; e, em Plano e pagamento, uma linha "Nota fiscal em nome de
   <nome_legal>, <documento mascarado>. Alterar" ou, se incompleto, "Faltam dados para a sua nota fiscal. Completar".
10. Só o responsável da conta edita; usuário convidado da equipe do cliente vê Dados do negócio e não vê Responsável
    nem Dados de cobrança. No "Ver como" tudo é só leitura.
11. Celular (largura de 360 a 400 px): campos em uma coluna, fonte de 16 px nos campos, alvos de toque de 44 px.

### D3 — Equipe

1. Ficha do cliente (`equipe/clientes/:id`): bloco "Dados cadastrais" com os mesmos três grupos, editável pela equipe
   (mesma validação), incluindo tipo de pessoa e CPF/CNPJ mesmo com pagamento confirmado. A versão gravada leva
   `alterado_por_tipo = 'equipe'` e o membro.
2. Histórico na ficha: lista das versões (data e hora, quem alterou, origem) e, ao abrir uma, os campos que mudaram em
   relação à anterior (antes → depois).
3. Selo "Dados incompletos" na lista de clientes e na tela de cobrança do cliente, com os campos que faltam ao passar
   o mouse ou tocar. Sem bloquear nenhuma ação (D7).
4. Quando a atualização no Asaas falhar (D1 item 10), a ficha mostra "Não atualizado no Asaas" e um "Tentar de novo".

## Fora do escopo

- Mexer no formulário de ativação ou no cadastro (é das Q2 e Z).
- Emitir nota fiscal pelo sistema ou pelo Asaas (segue manual; a pergunta 10 da base contábil continua aberta).
- Renomear `nome_da_clinica` no banco (D9).
- Inscrição municipal, inscrição estadual, data de nascimento, CPF obrigatório do responsável quando há CNPJ.
- Preencher dados a partir do CNPJ por consulta externa.
- Mais de um endereço, mais de um responsável, dados bancários.
- Apagar ou anonimizar versões antigas (política de retenção: entrega própria, junto com o jurídico).
- Alterar o texto da política de privacidade (pendência do dono; ver "Pendências fora do código").

## Arquivos e interfaces

- Migração `V33` (a `V31` é da spec E e a `V32` da Q1). Tabela,
  RLS, concessões (`SELECT`, `INSERT`), funções de leitura/gravação para o próprio cliente, carga inicial e alteração
  de `equipe.aprovar_cliente`. Conferir a `ConferenciaDoIsolamento` e a tabela de compatibilidade do deploy.
- Java (perfil atendimento): pacote novo ao lado de `base/equipe/cobranca` para o repositório, a regra de "completo",
  a validação e o comparador de versões; rota de CEP; ajuste em `LigacaoNoAsaas` e `ClienteDoAsaas` (atualizar
  cliente); `FichasDosClientes` devolve a versão vigente e o histórico; `PainelDoCliente` ganha o passo dos dados.
- Rotas (nomes a decidir no padrão existente): cliente lê a vigente; cliente salva; busca de CEP; equipe lê vigente e
  histórico; equipe salva; equipe repete a atualização no Asaas.
- Front: `frontend/src/app/cliente/conta.page.ts` (blocos novos; vale extrair um componente por bloco),
  `plano.page.ts` (linha da nota), a lista de primeiros passos do Início, a ficha do cliente e a cobrança em
  `frontend/src/app/equipe/`. Estilo `otz-`, sem classe nova se já houver equivalente.

## Formato das rotas da D1

Cliente (`@SoNoAtendimento`, permissão `LIVRE`; erros no formato `{"detail": ...}`, `422` com `loc` `["body", "<campo>"]`):

- `GET /api/conta/dados-cadastrais` -> `{versao | null, atualizado_em | null, dados{18 campos}, completo, faltando[], pode_trocar_documento, somente_leitura}`. Usuário que não é o responsável recebe só `{versao, atualizado_em, dados{nome_do_negocio}, somente_leitura: true}`.
- `PUT /api/conta/dados-cadastrais` com qualquer dos 18 campos (ausente mantém, vazio ou `null` limpa); devolve a mesma visão do GET. `403 responsavel` (não é o responsável), `403 somente_leitura` (sessão de acesso da equipe), `409 documento_bloqueado` (D6), `409 conflito_de_versao`, `422`.
- `GET /api/conta/cep/{cep}` -> `{estado: "achado", logradouro, bairro, cidade, uf, codigo_ibge}` | `{estado: "nao_encontrado"}` | `{estado: "indisponivel"}`; `422` se o CEP não tem 8 dígitos.

Equipe (`403 master` fora do membro na instalação dele):

- `GET /api/equipe/clientes/{id}/dados-cadastrais` -> a visão do cliente com `historico[]` (mais nova primeiro: `versao`, `criado_em`, `alterado_por_tipo`, `alterado_por_id`, `alterado_por_login`, `origem`, `campos_alterados[]`, `dados{}`) e `asaas{ligado, pendente}`; `404`.
- `PUT /api/equipe/clientes/{id}/dados-cadastrais` (mesmo corpo; sem a trava da D6; a versão leva o membro).
- `POST /api/equipe/clientes/{id}/dados-cadastrais/asaas` -> `{atualizado: true}`; `409 nao_ligado`, `502 asaas_indisponivel`, `404` com o Asaas desligado.
- `GET /api/equipe/cep/{cep}` (igual ao do cliente).

Os campos: `tipo_pessoa`, `nome_do_negocio`, `nome_legal`, `documento`, `responsavel_nome`, `responsavel_papel`, `responsavel_telefone`, `responsavel_email`, `responsavel_cpf`, `cep`, `logradouro`, `numero`, `complemento`, `bairro`, `cidade`, `uf`, `codigo_ibge`, `email_fiscal`.

## Critérios de aceite

- **CAD1.1** Dado um cliente com versão 3 vigente, quando ele salva o telefone novo, então existe a versão 4 com o
  telefone novo, a versão 3 continua igual, e a leitura do cliente devolve a 4.
- **CAD1.2** Dado o mesmo conteúdo da versão vigente, quando se salva, então nenhuma versão é criada.
- **CAD1.3** A aplicação não consegue `UPDATE` nem `DELETE` em `equipe.dados_cadastrais` (erro de permissão).
- **CAD1.4** Um cliente nunca lê nem grava dados cadastrais de outro cliente; o cliente não lê versões antigas.
- **CAD1.5** CPF ou CNPJ com dígito errado, documento incoerente com o tipo, CEP ou telefone com tamanho errado: 422
  com o campo indicado, e nada é gravado.
- **CAD1.6** Salvar só o telefone, com o resto vazio, funciona; a resposta traz `completo: false` e `faltando` com os
  demais obrigatórios.
- **CAD1.7** Com pagamento confirmado, o cliente que tenta trocar `documento` ou `tipo_pessoa` recebe 409 e nada é
  gravado; a mesma troca pela equipe grava.
- **CAD1.8** Ao gravar versão nova de cliente com conta, `equipe.conta` fica com `razao_social`, `documento` e
  `email_cobranca` iguais aos da versão, na mesma transação.
- **CAD1.9** Depois da migração, todo cliente existente tem a versão 1 com o que já se sabia, e nenhum dado anterior
  de `equipe.conta` mudou.
- **CAD1.10** Aprovar um cadastro cria a versão 1 (`origem = 'aprovacao'`).
- **CAD1.11** Busca de CEP: achado devolve endereço e código IBGE; inexistente devolve "não encontrado"; serviço fora
  do ar ou acima de 3 s devolve "indisponível"; em nenhum caso há erro 5xx para a tela.
- **CAD1.12** Com o Asaas ativo: a criação do cliente leva telefone, CEP, número e complemento quando existem; versão
  nova de cliente já ligado dispara a atualização; falha do Asaas mantém a versão gravada e marca a pendência.
- **CAD1.13** Nenhum log ou linha de auditoria contém CPF, CNPJ, telefone ou endereço.
- **CAD2.1** Minha conta mostra os quatro blocos na ordem definida; nenhum texto novo contém "clínica".
- **CAD2.2** "Editar" abre só aquele bloco; "Cancelar" descarta; "Salvar" grava, mostra "Dados salvos." e a data.
- **CAD2.3** Trocar entre "Pessoa física" e "Empresa" troca rótulos, máscara e validação do documento.
- **CAD2.4** Com "Sou eu o responsável" marcada, nome e e-mail vêm da conta; desmarcada, ficam editáveis e vazios.
- **CAD2.5** CEP válido preenche rua, bairro, cidade e UF e leva o foco ao Número; CEP não encontrado ou busca
  indisponível mostram a mensagem certa e deixam os campos abertos; dá para salvar nos três casos.
- **CAD2.6** Com pagamento confirmado, tipo e CPF/CNPJ ficam só leitura com a frase e o atalho do suporte.
- **CAD2.7** Com dados incompletos, o Início mostra o item "Complete os dados para a nota fiscal" e Plano e pagamento
  mostra "Faltam dados para a sua nota fiscal. Completar"; completos, o item some e a linha mostra nome e documento
  mascarado.
- **CAD2.8** Usuário convidado não vê Responsável nem Dados de cobrança; no "Ver como" não há "Editar".
- **CAD2.9** Em 360 px de largura não há rolagem horizontal, os campos ficam em uma coluna e não há zoom ao focar.
- **CAD3.1** A equipe edita os dados na ficha, inclusive CPF/CNPJ de cliente com pagamento confirmado; a versão
  registra o membro.
- **CAD3.2** O histórico lista as versões em ordem, com quem e quando, e mostra antes → depois dos campos alterados.
- **CAD3.3** Cliente incompleto aparece com o selo "Dados incompletos" na lista e na cobrança; nenhuma ação é
  bloqueada por isso.
- **CAD3.4** Com atualização pendente no Asaas, a ficha mostra o aviso e "Tentar de novo" resolve.

## Testes exigidos

- CAD1.1 a CAD1.4, CAD1.8 a CAD1.10 → integração com PostgreSQL real (permissões, RLS, concorrência de duas gravações
  simultâneas, migração sobre base com clientes).
- CAD1.5 a CAD1.7 → unidade da validação e do "completo" (CPF/CNPJ válidos e inválidos, só dígitos repetidos, parcial)
  e integração da rota.
- CAD1.11, CAD1.12 → cliente HTTP simulado (nenhum teste fala com ViaCEP ou Asaas de verdade): achado, não achado,
  tempo esgotado, 5xx.
- CAD1.13 → teste que grava com valores sentinela e procura por eles no log capturado e na auditoria.
- CAD2.x e CAD3.x → specs do Angular por bloco (leitura, edição, cancelar, erros, máscaras, CEP nos três estados,
  só leitura do documento, convidado, "Ver como") e um teste de largura estreita.

## Verificação ponta a ponta

- Suíte completa do back e do front, no padrão do `/abner:entrega`.
- Depois do deploy, com a conta de teste: preencher os três blocos pelo celular; trocar o telefone duas vezes e ver as
  três versões na ficha da equipe; desligar a rede no meio da busca do CEP e salvar à mão; conferir no sandbox do
  Asaas que o cliente recebeu endereço e telefone; conferir que um cliente antigo ganhou a versão 1.

## Pendências fora do código (dono)

- Política de privacidade: incluir estes dados, a finalidade (cobrança, nota fiscal, contato) e a guarda do histórico.
  Publicar a versão nova antes ou junto do D2.
- Confirmar com uma nota de teste no emissor nacional quais campos do tomador são exigidos para CPF e para CNPJ.
- Decidir o prazo de guarda das versões antigas.
