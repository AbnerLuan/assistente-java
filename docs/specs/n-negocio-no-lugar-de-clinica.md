# N — "Negócio" no lugar de "clínica" nos textos do sistema

Pedido: `docs/pedidos/2026-11-28-ajustes/spec-n-negocio-no-lugar-de-clinica.md` (Abner, 29/11). Branch `spec-n-negocio`,
sobre o lote A (Q1 a Q4, Z, W, B, E, K1 a K3).

## Objetivo

O produto começa por clínicas de estética, mas vai atender marcenarias, imobiliárias e outros. Nenhum texto visível ao
cliente ou à equipe fixa o segmento; as palavras do segmento ficam só onde o segmento é escolhido de propósito (modelos de
nicho, termos e página de venda).

## Decisões

- **D1 (Abner, 29/11):** o termo genérico é "negócio".
- **D2:** preferir frases sem substantivo quando soarem melhor ("Conectar o seu WhatsApp"); "negócio" nos rótulos de campo e títulos.
- **D3:** só texto. Chaves, colunas, rotas e nomes de código (`nome_da_clinica`, `APELIDO_PADRAO`, `data-clinica`) ficam.
- **D4:** os modelos de nicho (`src/main/resources/nichos/**`) continuam falando "clínica".
- **D5:** termos jurídicos (`src/main/resources/termos/**`) não mudam nesta entrega (texto novo = versão nova); o que mudaria
  numa v3 está em `docs/pendencias.md`, "Spec N".
- **D6 (implementador):** o CAZ.12 da spec Z ("é clínica em todo o cadastro, nunca negócio") é substituído pelo inverso;
  é o pedido desta spec (CAN.3), não regressão.
- **D7 (implementador):** o rótulo da função de permissão `cliente_equipe` ("Equipe da clínica") vira "Equipe do cliente"
  (aparece no painel da equipe); a chave não muda.

## Escopo

1. Front: todo texto visível com "clínica" em `frontend/src/app` (cliente, cadastro, ativação, aguardando, equipe, ajuda), pelo glossário do pedido.
2. Back: os textos que chegam à tela ou ao e-mail (`ConvitesDeAcesso` "seu negócio", `Marco` abertura dos relatórios, rótulo `cliente_equipe`).
3. Comentários "dona/dono da clínica" como regra de linguagem viram "dono do negócio".
4. Testes de guarda: front (`guarda-sem-clinica.spec.ts`) e back (`SemClinicaNosTextosTest`), com lista de exceções.
5. Testes que conferiam o texto antigo atualizados.

## Fora do escopo

- Renomear colunas, chaves, rotas, classes ou identificadores (D3).
- `nichos/**`, `termos/**`, página de venda e site; comentários de código além do item 3.
- Rótulo por segmento.

## Arquivos e interfaces

Sem rota, DTO ou migração. Front: páginas de `cliente/`, `conta/`, `equipe/`, `shared/ajuda/textos.ts`,
`shared/entrada/passos-do-cadastro.ts`. Back: `ConvitesDeAcesso`, `Marco`, `CatalogoDePermissoes`; golden `get-api-eu.json` e
`catalogo-python.json` (rótulo). Novos: `guarda-sem-clinica.spec.ts`, `SemClinicaNosTextosTest`.

## Critérios de aceite

- **CAN.1** Nenhuma tela do cliente, do cadastro ou da equipe mostra "clínica" (guarda do front + specs das telas).
- **CAN.2** Os e-mails e textos do back que vão à tela não contêm "clínica" (o convite usa "seu negócio" quando o cliente não tem nome).
- **CAN.3** O formulário de ativação mostra "Nome do negócio" e "Segmento"; as respostas seguem nas mesmas chaves (`nome_da_clinica`, `nicho`).
- **CAN.4** `nichos/` e `termos/` sem diff.
- **CAN.5** A guarda falha se "clínica" voltar num template ou texto (detector testado com casos positivos e negativos).

## Testes exigidos

- CAN.1, CAN.5 → `guarda-sem-clinica.spec.ts` + specs atualizadas (`spec-inicio`, `spec-whatsapp`, `spec-w3-casco-e-contas`, `spec-equipe`, `spec-u4-espera`).
- CAN.2, CAN.5 → `SemClinicaNosTextosTest`; `EuTest`/golden para o rótulo.
- CAN.3 → `spec-c3-ativacao.spec.ts` e `spec-q2-cadastro-e-ativacao.spec.ts`.
- CAN.4 → `git diff --stat -- src/main/resources/nichos src/main/resources/termos` vazio.

## Verificação ponta a ponta

Suíte do painel (`npx ng test --watch=false`), `npx ng build`, testes de back das classes tocadas. Depois do deploy,
Ctrl+F "clínica" no cadastro, ativação, Início, Meu WhatsApp, Configurar a IA, Minha conta, Relatórios e ficha da equipe.
