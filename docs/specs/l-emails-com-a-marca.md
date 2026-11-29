# L — E-mails com a marca do Deu Retorno

Pedido: `docs/pedidos/2026-11-28-ajustes/spec-l-emails-com-a-marca.md` (Abner, 29/11). Branch `spec-l-emails-com-a-marca`. **É V1**: o "conta ativada" é o primeiro contato do cliente depois da aprovação.

## Objetivo

Todos os e-mails do sistema saem de um só modelo HTML (`ModelosDeEmail`), com as cores e o logo do manual da marca do Deu Retorno (hoje usam `#0f766e`, o verde da paleta "Otimiza", e só o nome em texto). O "conta ativada" ganha o próximo passo claro, e nenhum e-mail enviado por `nao-responda@` pede resposta.

## Decisões

- **D1 (Abner, 29/11):** e-mails na paleta e com a cara do Deu Retorno; entra na V1.
- **D2 (recomendação aceita):** um modelo só, com as cores do manual: fundo Areia `#FAF6F0`, cartão branco `#FFFFFF` com borda Linha `#E4DBCD`, texto Petróleo `#0F2A30`, apoio Cinza-petróleo `#4A5B5E`, botão Coral `#FF5A36` com texto Petróleo (um botão coral por e-mail), link de texto em Coral 700 `#B4320F`. Nenhuma outra cor.
- **D3 (recomendação aceita):** logo em PNG (2x, 560 px de largura, fundo transparente, gerado do SVG horizontal em cores do kit) servido pelo próprio painel em `/admin/marca/email/deu-retorno-logo-horizontal-cor.png` (o painel já serve `frontend/public/` em `/admin/**`), exibido com 140 px, com `alt="Deu Retorno"`. SVG não (Gmail e Outlook bloqueiam). Sem imagem de fundo. A rota estática do painel passa a mandar `Cache-Control: public, max-age=604800` só para `marca/email/**` (o nome do arquivo não muda; trocar o logo exige esperar a semana ou mudar o nome).
- **D4 (recomendação aceita):** compatível com cliente de e-mail: `<table>`, CSS inline, largura máxima 560 px, fontes com reserva (`Sora, Arial, sans-serif` no título, `Inter, Arial, sans-serif` no texto), botão "à prova de bala" (link com padding dentro de célula com fundo, 48 px de altura), endereço do link também em texto embaixo do botão, `color-scheme: light only` (o modelo não quebra no modo escuro).
- **D5 (recomendação aceita):** rodapé da marca em todos: "Deu Retorno · Atendimento que dá retorno." e o e-mail de contato. O WhatsApp de suporte aparece no "conta ativada" (única mensagem ao cliente que já recebe o número configurado, spec Q1); nas demais não há o número ligado, e levá-lo até os 8 pontos de envio fica para quando alguém pedir (registrado em `docs/pendencias.md`).
- **D6 (recomendação aceita):** sem "responda esta mensagem": o `cadastroRecusado` passa a dizer "fale com a gente" (e-mail de contato).
- **D7 (recomendação aceita):** nenhum texto novo com "clínica" (spec N).
- **D8 (decisão do implementador):** os dois e-mails dos avisos jurídicos (fim do teste e aceite registrado, spec J), que tinham uma cópia do mesmo modelo antigo, passam a usar o modelo único. Sem isso, "todos os e-mails" não seria verdade. São 13 modelos no total (11 do pedido + 2 jurídicos).
- **D9 (decisão do implementador):** o endereço do logo no e-mail é fixo (`https://app.deuretorno.com.br/...`, o mesmo padrão de `assistente.conta.endereco-publico`), porque `ModelosDeEmail` é estático e os 13 pontos de envio não recebem a configuração. Em homologação com outro endereço o e-mail mostra o logo de produção.

## Escopo

1. Reescrever o HTML de `ModelosDeEmail` (D2 a D5): faixa do topo com o logo; cartão branco com título (Sora 22 px, petróleo), texto (Inter 16 px, linha 1,5), botão coral opcional, endereço do link em texto pequeno; rodapé da marca em cinza-petróleo.
2. O texto puro continua igual em conteúdo.
3. PNG do logo em `frontend/public/marca/email/` e cache longo na rota estática desse caminho.
4. `cadastroRecusado` sem "responda esta mensagem".
5. "Conta ativada": título "Sua conta está ativa, <nome>!"; texto "Entre no painel e conecte o seu WhatsApp. Leva 2 minutos, com o celular na mão."; botão "Entrar no painel"; em teste, "Seu teste grátis de 30 dias começa hoje."; rodapé com WhatsApp (se configurado) e e-mail.
6. Os avisos jurídicos usam o mesmo modelo (D8).
7. Prévia: um teste grava o HTML de cada modelo em `target/emails-previa/` (para o Abner olhar antes do merge).
8. Entrada no topo de `novidades.md`.

## Fora do escopo

- Editor de e-mails no admin; e-mails de marketing; modo escuro dedicado; trocar o provedor (Resend) ou o remetente.
- Mudar assunto, destinatário, chave de idempotência, cota ou qualquer regra de envio.
- Levar o WhatsApp de suporte aos demais e-mails ao cliente (D5).
- Migração: nenhuma.

## Arquivos e interfaces

- `base/email/ModelosDeEmail.java`: novo `montar`; novos públicos `html(titulo, blocosHtml, botao, link, rodape)`, `paragrafo(texto)` e `paragrafoComLink(texto, link)` para os avisos jurídicos; `contaAtivada` e `cadastroRecusado` com os textos novos.
- `base/avisos/ModelosDeAvisoJuridico.java`: usa o modelo único.
- `painel/PainelEstatico.java`: cache de 7 dias em `marca/email/**`.
- `frontend/public/marca/email/deu-retorno-logo-horizontal-cor.png` (novo).
- `src/main/resources/novidades.md`; `docs/pendencias.md` (Spec L).
- Testes: `base/email/EmailsComAMarcaTest`, `PreviaDosEmailsTest`, ajuste de `ContaAtivadaNoEmailTest`; `base/avisos/AvisosJuridicosComAMarcaTest`; caso do cache em `painel`.

## Critérios de aceite

- **CAL.1** Nenhum e-mail contém `#0f766e` nem cor fora do manual (D2): todo código de cor do HTML está na lista do manual.
- **CAL.2** Todo e-mail tem o logo (`<img>` com `alt="Deu Retorno"` e URL do PNG), o rodapé da marca e, se tem botão, o endereço do link também em texto.
- **CAL.3** O botão tem fundo coral e texto petróleo; no máximo um por e-mail.
- **CAL.4** Nenhum e-mail pede para responder (HTML e texto, sem "responda").
- **CAL.5** O HTML não quebra no Gmail (web e app), Outlook (web) e Apple Mail: conferido por envio de teste ao e-mail do Abner (manual, registrado no PR).
- **CAL.6** O texto puro é igual ao de antes, exceto o `cadastroRecusado` (D6) e o "conta ativada" (item 5).
- **CAL.7** O "conta ativada" tem o título, o texto, o botão e a linha do teste grátis (só em teste) do item 5, e o rodapé com e-mail e, se configurado, WhatsApp.
- **CAL.8** O PNG do logo é servido em `/admin/marca/email/deu-retorno-logo-horizontal-cor.png` com `image/png` e cache longo.
- **CAL.9** Os dois e-mails jurídicos passam em CAL.1 a CAL.4.
- **CAL.10** A prévia grava um HTML por modelo em `target/emails-previa/`.

## Testes exigidos

- CAL.1 a CAL.4, CAL.6, CAL.7 -> unidade sobre os 11 modelos (HTML e texto); CAL.9 sobre os 2 jurídicos. Quebras: nome com `<`/`&` continua escapado; sem link não há botão nem endereço.
- CAL.5 -> manual, com envio de teste.
- CAL.8 -> teste do `PainelEstatico` (cabeçalho e tipo) com pasta temporária.
- CAL.10 -> o próprio teste de prévia.
- Nenhum teste envia e-mail (só gera o texto).

## Verificação ponta a ponta

- `./mvnw.cmd -q -B test -Dtest='br.com.confirmia.assistente.base.email.**.*Test,br.com.confirmia.assistente.base.avisos.**.*Test,br.com.confirmia.assistente.painel.**.*Test' -Dsurefire.failIfNoSpecifiedTests=false`; avisos de compilação sem novos; suíte completa na CI do PR.
- Abrir `target/emails-previa/*.html` e anexar 2 ou 3 prints ao PR.
- Depois do deploy: aprovar um cadastro de teste e abrir "Sua conta está ativa" no Gmail do celular e do computador; conferir que o logo aparece.
