# N — "Negócio" no lugar de "clínica" nos textos do sistema

> Pedido do Abner em 2026-11-29. Para o Claude Code: gerar a spec do repositório com `/abner:spec`
> (sugestão: `docs/specs/n-negocio-no-lugar-de-clinica.md`, uma entrega só). Partir da main depois do merge das
> Q1 a Q4, Z e W (mexem nos mesmos textos) e antes da D (dados cadastrais), que já nasce com "negócio".
> Levantamento em `origin/main` `d5e46fe1`: 64 linhas com "clínica" em `frontend/src/app` (fora testes), 5 textos no
> Java, e os termos e e-mails em `src/main/resources`.

## Objetivo

O produto começa por clínicas de estética, mas vai atender marcenarias, imobiliárias e outros. Hoje a tela diz
"clínica" em todo lugar. Resultado: nenhum texto visível ao cliente ou à equipe fixa o segmento; as palavras do
segmento ficam só onde o segmento é escolhido de propósito (os modelos de nicho e a página de venda).

## Decisões

- **D1 (Abner, 29/11): o termo genérico é "negócio".**
- **D2 (recomendação): preferir frases sem substantivo quando soarem melhor.** "Conecte o seu WhatsApp" em vez de
  "Conecte o WhatsApp do seu negócio"; "o celular conectado" em vez de "o celular do negócio". "Negócio" entra nos
  rótulos de campo e nos títulos.
- **D3 (recomendação): só texto.** Chaves, colunas, rotas e nomes de código (`nome_da_clinica`, `APELIDO_PADRAO`
  etc.) ficam como estão; renomear é outra entrega, se valer.
- **D4 (recomendação): os modelos de nicho continuam falando "clínica".** `src/main/resources/nichos/estetica/*` é o
  texto da IA para estética, onde "clínica" é o certo. Cada nicho novo terá o seu.
- **D5 (recomendação): termos jurídicos não mudam nesta entrega.** Mudar o texto de `termos/*` exige versão nova e,
  dependendo do caso, novo aceite. Fica anotado para a próxima versão dos termos (junto com o que a spec D pede na
  política de privacidade).

## Escopo

1. Trocar todo texto visível com "clínica"/"clínicas" no front (cliente, cadastro, ativação, aguardando, equipe,
   relatórios, ajuda, títulos de página) seguindo o glossário abaixo.
2. Textos do back que chegam à tela ou ao e-mail (mensagens de erro, e-mails de conta ativada, convite, aviso):
   mesmo glossário.
3. Comentários de código que citam "dona da clínica" como regra de linguagem: trocar por "dono do negócio" (para o
   próximo dev não reintroduzir o termo). Os demais comentários podem ficar.
4. Teste de guarda: um teste do front que falha se aparecer "clínica" em template ou texto de `frontend/src/app`
   (fora `*.spec.ts`), e um equivalente para os textos do back que vão a tela ou e-mail, com lista de exceções
   explícita (nichos, termos).
5. Os testes existentes que procuram o texto antigo são atualizados.

### Glossário

| Hoje | Passa a ser |
|---|---|
| Nome da clínica | Nome do negócio |
| Tipo de clínica | Segmento |
| Informações da clínica (Configurar a IA) | Informações do negócio |
| Sua clínica (passo da ativação) | Seu negócio |
| WhatsApp da clínica / Conectar o WhatsApp da clínica | Seu WhatsApp / Conectar o seu WhatsApp |
| WhatsApp da clínica conectado | WhatsApp conectado |
| Celular da clínica / No celular da clínica | O celular com o WhatsApp que vai ser conectado / No celular conectado |
| Outro celular (não o da clínica) | Outro celular (não o conectado) |
| Contar à IA como a clínica atende / IA já sabe como a clínica atende | Contar à IA como você atende / A IA já sabe como você atende |
| Conte um pouco sobre a clínica / Falta contar sobre a clínica | Conte um pouco sobre o seu negócio / Falta contar sobre o seu negócio |
| Logo da clínica | Logo do negócio |
| Equipe da clínica / pessoas da clínica | Sua equipe / pessoas da sua equipe |
| enquanto a clínica estava fechada | fora do horário de atendimento |
| aceito pela clínica | aceito por você (cliente) / aceito pelo cliente (equipe) |
| A clínica precisa de pelo menos um responsável | A conta precisa de pelo menos um responsável |
| A saúde de cada clínica (equipe) | A saúde de cada cliente |
| A clínica no painel (equipe) | O cliente no painel |
| Passe a senha à clínica (equipe) | Passe a senha ao cliente |

Caso não previsto: usar "negócio" em rótulo, "você/seu" em frase para o cliente, "cliente" em tela da equipe.

## Fora do escopo

- Renomear colunas, chaves de API, rotas ou classes (D3).
- Textos dos modelos de nicho (D4), termos jurídicos (D5), página de venda de estética e o site.
- Rótulo por segmento ("clínica" para estética, "loja" para outro): se um dia valer, é configuração no modelo de nicho.

## Arquivos e interfaces

- Front: os arquivos de `frontend/src/app` listados por `git grep -n -i "clínica" -- frontend/src/app ':!*.spec.ts'`
  (maior concentração: `cliente/inicio.page.ts`, `cliente/whatsapp.page.ts`, `cliente/identidade-do-cliente.ts`,
  `conta/ativacao.page.ts`, `cliente/shell-do-cliente.ts`, `cliente/rotulos-do-cliente.ts`, `cliente/conta.page.ts`,
  `cliente/configurar.page.ts`, `equipe/novo-cliente.page.ts`, `conta/aguardando.page.ts`, `cliente/qr-tela-cheia.ts`).
- Back: os textos com "clínica" em `src/main/java` e os modelos de e-mail em `src/main/resources` (fora `nichos/` e
  `termos/`).

## Critérios de aceite

- **CAN.1** Nenhuma tela do cliente, do cadastro ou da equipe mostra "clínica" (conferido pelo teste de guarda e
  navegando nas telas principais).
- **CAN.2** Os e-mails enviados pelo sistema (conta ativada, convite, recuperação) não contêm "clínica".
- **CAN.3** O formulário de ativação mostra "Nome do negócio" e "Segmento"; os dados gravados continuam nas mesmas
  chaves.
- **CAN.4** Os modelos de nicho e os termos não mudaram (diff vazio nessas pastas).
- **CAN.5** O teste de guarda falha se alguém reintroduzir "clínica" num template.

## Testes exigidos

- CAN.1, CAN.5 → teste de guarda do front (varredura dos fontes) e specs existentes atualizadas.
- CAN.2 → testes dos modelos de e-mail.
- CAN.3 → spec da ativação.
- CAN.4 → conferência no PR (diff).

## Verificação ponta a ponta

- Suíte completa. Depois do deploy, percorrer cadastro, ativação, Início, Meu WhatsApp, Configurar a IA, Minha
  conta, Relatórios e a ficha da equipe procurando "clínica" na página (Ctrl+F).
