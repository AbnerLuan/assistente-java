# Spec Y: telas de cadastro e login com a marca Deu Retorno

## Objetivo
Refazer a tela "Criar conta" (e, no segundo commit, a de login) com o manual da marca Deu Retorno, a partir do
design de 28/11 (`docs/design/cadastro/`, fora do repo). Só front: contrato da API, regras de negócio e chaves
(`cadastro-aberto`, Google) ficam como estão.

## Decisões
- D1. Tokens `--dr-*` em `frontend/src/styles/dr/tokens.css` (valores do manual, os mesmos da LP); componentes
  da marca (campo, botão, aviso, divisor) em `styles/dr/dr.css`, escopados em `.dr-tela`. O resto do painel segue
  no otz.
- D2. Fontes Sora (600/700/800) e Inter (400/500/600/700) do kit, em `public/fonts`, `font-display: swap`; logo
  horizontal negativo do kit em `public/marca`. Nada de CDN.
- D3. Moldura reutilizável `shared/entrada/moldura-de-entrada` (coluna da marca + conteúdo; até 820 px, faixa no
  topo), com `conversa-de-exemplo` e `passos-do-cadastro`.
- D4. O aceite dos termos continua na tela do link (`verificar.page`, checkbox obrigatório): no cadastro a frase é
  informativa ("Ao confirmar o e-mail, você lê e aceita..."), com links para as versões vigentes de
  `GET /api/conta/termos`; sem a consulta, a frase fica sem links.
- D5. A API não revela se o e-mail existe (sempre 202): não há aviso "Este e-mail já tem conta".
- D6. Botão do Google só com `google: true` (C4), com o "G" oficial e o texto "Continuar com o Google"; o divisor
  "ou com seu e-mail" só aparece junto com ele.
- D7. "Reenviar" usa `POST /api/conta/verificar/reenviar`, liberado depois de 45 s.

## Escopo
Cadastro (formulário, validação ao sair do campo, enviando, falha, "Confira seu e-mail") e login na mesma moldura.

## Fora do escopo
API, textos jurídicos, tela do link (`verificar`), ativação (C3), demais telas de entrada (`/entrar`, `/senha`).

## Critérios de aceite
- CAY.1 Estrutura: `main` e `h1` únicos, rótulo ligado a cada campo, logo do kit, um só botão coral, 3 passos.
- CAY.2 Validação só ao sair do campo ou no envio; some ao corrigir; `aria-invalid` e `aria-describedby`; check no válido.
- CAY.3 Envio vazio: os dois erros, sem chamada à API, foco no primeiro campo com erro.
- CAY.4 Enviando: botão desabilitado, `aria-busy`, "Criando sua conta…", sem envio duplo.
- CAY.5 Falha do servidor: aviso `role=alert` acima do botão e os campos mantêm o que foi digitado.
- CAY.6 Sucesso: "Confira seu e-mail" com o endereço, reenvio em 0:45 que vira "Reenviar e-mail", reenvio chama a API e
  volta a contar; "Usar outro e-mail" volta ao formulário preenchido; passo 1 marcado "Agora".
- CAY.7 Sem Google na config, nem botão nem divisor; com Google, os dois.
- CAY.8 A frase do aceite liga às versões vigentes; sem a consulta, sem link.
- CAY.9 Login na mesma moldura, com os comportamentos de hoje (testes do login verdes).

## Testes exigidos
`frontend/src/app/conta/spec-y-cadastro-marca.spec.ts` (CAY.1-CAY.8), `spec-c2-cadastro` e `spec-c4-google`
ajustados; testes do login (CAY.9).

## Verificação ponta a ponta
`ng build`, `npm run lint:css`, `ng test`; prints em 1440x900 e 390x844 (normal, erro e "Confira seu e-mail").
