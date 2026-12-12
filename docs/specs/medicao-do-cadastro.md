# Spec medicao-do-cadastro: medição do cadastro, pronta e desligada

## Objetivo
Terminar o X19 da vistoria no que cabe no app: os eventos "criou conta" e "confirmou e-mail" com a origem do acesso, no Umami (sem cookies) e no pixel da Meta
(só depois do "Aceitar"), tudo desligado por padrão para o dia de anunciar; e o texto da Política que descreve essas ferramentas e o aviso de cookies.

## Decisões
- D1 (dono, 07/12, D5/D6 da spec 02 do site). Umami e pixel da Meta, os dois desligados até o dia de anunciar. O site já repassa à URL do cadastro `utm_*`, `fbclid`, `gclid`,
  `origem` (botão) e `ref` (domínio de origem).
- D2. A configuração vem do servidor, no bloco opcional `medicao` de `GET /api/conta/config` (variáveis `MEDICAO_UMAMI_*` e `MEDICAO_META_PIXEL_*`, nomes em
  `deploy/vps/README.md`). Sem o bloco, o painel não carrega script, não faz requisição e não guarda nada. É mudança aditiva do contrato: com a medição desligada a resposta é a de
  antes (as três chaves). Ligada sem dado válido (URL https, UUID do site, pixel só com dígitos), continua desligada.
- D3. O aviso de cookies do site mora em outra origem (`deuretorno.com.br`) e a escolha dele não chega ao app (`localStorage` não cruza subdomínios). O app tem o seu próprio aviso,
  só com o pixel ligado e sem escolha: "Aceitar" carrega o pixel, "Recusar" nunca o carrega; a escolha fica em `localStorage` (`dr-consentimento-meta`).
- D4. Eventos: `cadastro_criado` (ao cadastro responder 202) e `email_confirmado` (ao confirmar o e-mail com sucesso) no Umami; no pixel, `CompleteRegistration` no cadastro
  criado e o evento próprio `email_confirmado` na confirmação (não conta duas conversões). O Umami carrega com `data-auto-track="false"`: o painel só manda esses dois eventos.
- D5. Origem = `{fonte, meio?, campanha?, local?}`, com a regra do site: fonte = `utm_source`; sem ela `fbclid` = meta, `gclid` = google, `ref` ou `direto`. Os identificadores de
  clique nunca viram valor. Cada valor tem no máximo 60 caracteres, só letras, dígitos e `_ . - :` e espaço (um e-mail ou telefone é descartado).
- D6. A origem é guardada só no navegador (`localStorage`, por 7 dias, só depois de a medição estar ligada e só no `cadastro_criado`), para a confirmação do e-mail, que abre numa
  aba nova pelo link do e-mail, e é apagada ao confirmar. Sem origem guardada (outro aparelho, mais de 7 dias), `fonte = desconhecida`. Nada vai para o banco: a origem no servidor
  fica como pendência (mudaria o contrato do cadastro e o banco).
- D7. Política: a vigente era a **2**, com 1 aceite em produção (com o `sha256` do texto de então); por isso o `2.md` não muda. O texto novo (base legal e seção 9, que
  ficavam genéricos no `2.md`) é a **versão 3** (`3.md`), vigente no manifesto com `exige_novo_aceite: false` (só nomeia as ferramentas do "consentimento para cookies de medição" que
  já estava dito; quem aceitou a 2 não é chamado de novo, e o texto aceito continua servido). Os dois marcadores do pedido só existiam no `1.md` (rascunho antigo, intacto).
- D8. Os outros `[A CONFIRMAR]` (hospedagem, Anthropic, cláusulas, prazo) ficam como estão.

## Escopo
- `ConfigDaMedicao` e o bloco `medicao` em `/api/conta/config`; propriedades `assistente.medicao.*`.
- `MedicaoService` (painel), aviso de cookies, eventos nas telas de cadastro e de confirmação do e-mail.
- Texto da Política (`termos/privacidade/2.md`) e hash no manifesto; "Para equipe" em Atualizações; README da VPS.

## Fora do escopo
- O evento "clicou em testar" e o aviso de cookies do site (repositório do site; o aviso e o consentimento dele já existem lá).
- Ligar a medição em produção; criar o Umami e o pixel (dono).
- Medir o cadastro pelo Google; gravar a origem no servidor; "mudar a escolha" depois do aviso (o texto manda apagar os cookies no navegador).
- Os outros `[A CONFIRMAR]` da Política, a cópia da Política que o site mantém (`assistente-lp/src/termos`) e o CNPJ.

## Arquivos e interfaces
- `src/main/java/.../conta/ConfigDaMedicao.java`, `CadastroController.java`, `application.properties`; `docs/contrato/openapi-atendimento.json` (descrição da rota).
- `frontend/src/app/core/medicao.service.ts`, `core/api.ts`, `core/marca.service.ts` (repassa o bloco da resposta que já consulta), `conta/aviso-de-cookies.ts`,
  `conta/cadastro.page.ts`, `conta/verificar.page.ts`.
- `src/main/resources/termos/privacidade/2.md` e `termos/manifesto.json`; `src/main/resources/novidades.md`; `deploy/vps/README.md`; `docs/pendencias.md`.

## Critérios de aceite
- **CAM.1** Dado o bloco `medicao` ausente, quando o cadastro e a confirmação rodam, então nenhum script é carregado, nada é guardado no navegador e o aviso não aparece.
- **CAM.2** Dado o Umami ligado, quando o cadastro responde 202 (e só então), então o script https carrega uma vez, sem visita automática, e `cadastro_criado` sai com a origem; na
  confirmação do e-mail sai `email_confirmado`.
- **CAM.3** Dado o pixel ligado, então um aviso pede o consentimento; antes do "Aceitar" nada da Meta carrega; "Aceitar" carrega o pixel e manda `CompleteRegistration` (e repete o que
  já ocorreu na visita); "Recusar" nunca o carrega; a escolha vale nas próximas visitas.
- **CAM.4** A origem usa a regra do site; identificador de clique, e-mail, telefone e valores longos não saem.
- **CAM.5** A origem do cadastro chega à confirmação do e-mail por até 7 dias, só com os campos da origem, e é apagada ao confirmar; sem ela, `desconhecida`.
- **CAM.6** A tela de cadastro mede ao criar a conta e a de confirmação ao confirmar, nunca em erro; as duas mostram o aviso de cookies quando cabe.
- **CAM.7** `GET /api/conta/config`: desligada, as três chaves de sempre; ligada e completa, a chave `medicao` com `umami` e/ou `meta_pixel`; dado inválido não liga.
- **CAM.8** A Política vigente descreve o Umami (sem cookies) e o pixel (só com consentimento, só quando ligados) sem os dois marcadores, o hash do manifesto confere, a vigente é a 3 sem novo aceite e a 2 segue servida com o hash de antes.

## Testes exigidos
- CAM.1 a CAM.6: `frontend/src/app/conta/spec-medicao-cadastro.spec.ts`.
- CAM.7: `MedicaoDoCadastroTest`, `MedicaoDoCadastroDesligadaTest`, `MedicaoDoCadastroLigadaTest`; `CadastroDesligadoTest` e `GoogleFluxoTest` seguem verdes (as três chaves).
- CAM.8: `MedicaoDoCadastroTest#cam8...`; `ManifestoDosTermos*Test` (hash na subida).
- Nenhum teste fala com o Umami ou a Meta: o `<script>` só é inspecionado.

## Verificação ponta a ponta
`npx ng test`, `npx ng build`, Maven nas classes tocadas, `spotless:apply`. Depois do deploy, com tudo desligado: `/api/conta/config` sem `medicao` e nenhuma requisição ao Umami
ou à Meta na tela de cadastro. No dia de ligar: criar uma conta de teste e conferir `cadastro_criado` e `email_confirmado` no Umami e o `CompleteRegistration` na Meta (só após o "Aceitar").
