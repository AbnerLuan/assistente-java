# Spec CN: dados da empresa depois do CNPJ (termos v3, identificação e virada do Asaas)

> 14/12/2026. Escrita para o Claude Code rodar no `assistente-java` (Parte A) e no repositório do site (Parte B). Base: `origin/main` em 12/12 (PR #143). **Não refaz** as specs A, AS e X: só troca os dados da empresa onde eles aparecem, publica os termos na versão 3 e deixa a virada do Asaas descrita. Fonte dos dados: cartão de inscrição da Prefeitura de Curitiba e alvará 1.867.075, ambos de 14/12/2026.
>
> Trabalhe numa branch nova a partir da `main` atualizada (`git fetch` antes). Não mexa nos arquivos que os lotes em aberto da spec X estiverem tocando. Se precisar de migração, use o próximo número livre **no momento do merge**.

## Dados fixos (confirmados)

| Campo | Valor |
|---|---|
| Razão social | **DEU RETORNO LTDA** (nos textos: "Deu Retorno Ltda", como já está na v2) |
| CNPJ | **70.626.908/0001-90** |
| Sede | **Av. Sete de Setembro, 5388, conj. 903, 9º andar, Cond. Professor Octavio de, Batel, Curitiba/PR, CEP 80240-000** |
| Início | 14/12/2026 |

O endereço de Ponta Grossa que está na v2 (`Travessa Debret, 55`) **deixa de ser a sede e sai de todos os textos vigentes**. Ele continua só nas versões antigas, que não podem mudar (o sha256 delas é conferido).

## Parâmetros (o Abner confirma antes do merge)

Cada um tem um valor proposto. Use o valor proposto e marque o PR com a lista; se o Abner trocar, é só editar o texto antes do merge.

| # | Parâmetro | Proposto | Origem |
|---|---|---|---|
| P1 | E-mail de contato | `contato@deuretorno.com.br` | já está no sistema (U4, `ModelosDeEmail.EMAIL_DE_CONTATO`). Confirmar que a caixa existe e recebe |
| P2 | WhatsApp de suporte | `(42) 99933-2773` | já está nos Termos de uso v2. Confirmar que é o número do suporte, e não um pessoal |
| P3 | Encarregado de dados | `Juliana`, `juliana@deuretorno.com.br` | já está nos Termos de uso v2. Confirmar nome completo ou só o primeiro nome |
| P4 | Foro | **Curitiba/PR**, "onde fica a nossa sede" | O texto atual liga o foro à sede. Alternativa: manter Ponta Grossa/PR e **tirar** a frase "onde fica a nossa sede"/"sede da Deu Retorno" |
| P5 | Plano anual em 12x no cartão | **fora da v3** (fica "à vista por Pix ou boleto", como na v2) | a decisão do 12x ainda está com o Abner (spec AS). Se ele decidir que entra, a v3 passa a dizer "12x de R$ 237,00 no cartão (R$ 2.844,00) ou à vista R$ 2.673,00 por Pix ou boleto" nos três documentos que falam do anual |
| P6 | Novo aceite | `exige_novo_aceite: false` em todos | só mudam os dados de identificação; não há cliente pagante. Se P5 entrar, continua `false` (não muda preço de quem já aceitou), mas o Abner confirma |
| P7 | Região da hospedagem (Privacidade, tabela de terceiros) | **Brasil** se o VPS da Hostinger estiver em São Paulo; senão o país real | confira no painel da Hostinger ou pergunte ao Abner. Nunca deixe "(a informar)" |
| P8 | Google (Privacidade, tabela de terceiros) | **Estados Unidos** | login com Google |

## Parte A: `assistente-java`

### CN1. Termos na versão 3

Para cada um dos seis documentos de `src/main/resources/termos/`, crie a versão nova **a partir da vigente** (não da versão 1): `termos-de-uso/3.md`, `contrato-de-servico/3.md`, `tratamento-de-dados/3.md`, `termo-do-teste/3.md`, `termo-de-risco-da-conexao/3.md` e `privacidade/4.md`.

Em cada uma:
- Cabeçalho "Versão N · vigente desde <data do deploy>".
- Troque `CNPJ (a informar)` por `CNPJ 70.626.908/0001-90`.
- Troque o endereço de Ponta Grossa pela sede de Curitiba, **completa**, inclusive no Termo de risco, que hoje tem só "Travessa Debret, 55".
- Foro conforme **P4** (contrato 13.5 e Termos de uso §14).
- E-mail, WhatsApp e encarregado conforme **P1 a P3**, em todos os lugares onde a v2 tem contato (Termos de uso §15, Privacidade §8 e §11, Acordo §12, Termo do teste "Como cancelar" e 7 dias).
- Privacidade: as linhas "Hospedagem" e "Google" da tabela de terceiros conforme **P7** e **P8**.
- Plano anual conforme **P5**.
- Nada de `(a informar)`, `[CAMPO]`, `[A CONFIRMAR`, "RASCUNHO", nota interna ou link do cofre em nenhuma versão vigente.

Depois:
- `termos/manifesto.json`: versão nova e `sha256` novo de cada documento, `exige_novo_aceite` conforme **P6**. As versões antigas continuam no disco e legíveis.
- `PublicacaoDosTermosTest` tem de passar sem mudar a regra: ele reprova campo pendente no vigente. Acrescente nele (ou num teste novo) uma checagem de que nenhum vigente contém `(a informar)`, `Travessa Debret` ou `Ponta Grossa/PR, sede`.
- `ManifestoDosTermosTest` e `ManifestoDosTermosQaTest` verdes.
- A página pública `/termos/<codigo>` mostra a v3. Confira os links internos entre documentos (`/termos/contrato-de-servico` etc.).

**Aceite:** um cliente novo aceita a v3 no cadastro e na ativação; o aceite fica com versão, data, IP e sha256 da v3. Um cliente que já aceitou a v2 não é bloqueado (P6).

### CN2. Identificação da empresa num lugar só

Hoje o e-mail de contato está fixo em pelo menos três lugares (`ModelosDeEmail.EMAIL_DE_CONTATO`, `aguardando.page.ts`, testes). Crie **uma** fonte para os dados da empresa no back-end (razão social, CNPJ, endereço de uma linha, e-mail de contato) e exponha o que o front precisa num endpoint público já existente ou novo, sem autenticação e sem dado pessoal. Os valores vão em `application.properties` com padrão igual aos dados fixos acima (são públicos; não precisam de variável de ambiente, mas podem ser sobrescritos por ela).

Use essa fonte em:
- **Rodapé dos e-mails** (`ModelosDeEmail.html`): uma linha pequena abaixo do rodapé atual: `Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Curitiba/PR`.
- **Páginas públicas do app** (entrar, cadastro, recuperar senha, espera de aprovação e `/termos/*`): rodapé discreto com `Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR` e os links "Termos de uso" e "Privacidade". É o que o Decreto 7.962/2013 pede de quem vende pela internet e o que a Meta confere na verificação da empresa.
- **Painel do cliente**: o rodapé "Deu Retorno" que já existe ganha o CNPJ, no mesmo estilo discreto. Não aparece no relatório impresso.
- **Página de manutenção do Caddy** (`deploy/vps/caddy/manutencao/manutencao.html`): mesma linha de identificação, texto fixo (ela não pode chamar a API).

Temas claro e escuro, 390 px. Os testes que hoje fixam `contato@deuretorno.com.br` passam a ler da fonte única.

### CN3. Cobrança: nada de código, só conferir

A virada para produção é a do "Checklist da virada" da spec AS (`docs/pedidos/2026-12-12-asaas/`), feita pelo Abner no `.env` da VPS **depois** que a conta PJ do Asaas estiver aprovada para cartão recorrente. Nesta spec:
- Confirme que nada no código fixa o sandbox fora das variáveis `ASAAS_*` e que a subida recusa chave e URL trocadas (já é o comportamento esperado). Se achar algo fixo, descreva no PR; não ligue nada.
- Se o Asaas exigir, em produção, dados do **nosso** CNPJ em algum corpo de requisição (descrição da cobrança, nota fiscal), use a fonte do CN2. Nota fiscal automática continua fora (D18).

### CN4. Entrega da Parte A

Um PR para CN1, outro para CN2 (CN3 vai como comentário no PR de CN2). Em cada PR: lista P1 a P8 com o valor usado, capturas de antes e depois (claro, escuro, 390 px) e a entrada em Atualizações "Para clientes": "Atualizamos os Termos e a Política de privacidade com os dados da empresa (CNPJ e endereço). Nada muda no seu plano."

## Parte B: repositório do site (`deuretorno.com.br`)

A página de venda **não está** no `assistente-java` (a spec X chama de "repositório do site"; `deploy/vps/caddy/site/index.html` é outra página). Se você não tiver esse repositório aberto, **pare a Parte B e diga ao Abner** onde procurou.

- **CN5. Rodapé com identificação:** `Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR · contato@deuretorno.com.br` (P1), o WhatsApp de suporte (P2) e os links para Termos e Privacidade. A razão social e o CNPJ têm de ser **iguais** aos do cadastro na Meta.
- **CN6. Termos e Privacidade do site:** se o site tem cópia própria dos textos, troque pelo link para `https://app.deuretorno.com.br/termos/termos-de-uso` e `/termos/privacidade` (uma fonte só). Se mantiver cópia, ela é igual à v3 do CN1. Tire a faixa "RASCUNHO".
- **CN7. Cartão e anual:** **não mexer** no texto de cartão e 12x até a decisão P5 e a conta do Asaas aprovada (decisões de 07/12). Se P5 decidir que o 12x não entra, a página passa a dizer só o que os termos dizem.
- Lote 5 da spec X (X17 a X19) continua valendo; se ainda não entrou, entra junto.

## Fora do escopo
Nota fiscal automática (D18), Pix Automático, verificação da empresa na Meta (é feita pela Ju no Gerenciador de Negócios, usando o rodapé do CN5), migração para a API oficial, mudança de preço.

## Antes de anunciar (lista da spec X, atualizada em 14/12)
- [x] CNPJ emitido (14/12/2026).
- [ ] Opção pelo Simples confirmada (Ju, Portal do Simples).
- [ ] Conta PJ no Asaas aprovada para cartão recorrente; virada da spec AS feita e testada com estorno.
- [ ] CN1 (termos v3) e CN2 no ar.
- [ ] CN5 e CN6 no ar; X17 a X19 no ar.
