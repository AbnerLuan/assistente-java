# H — Atualizações: o que mudou no sistema, para a equipe acompanhar

> Pedido do Abner em 2026-11-29. Para o Claude Code: gerar a spec do repositório com `/abner:spec`
> (sugestão: `docs/specs/h-atualizacoes.md`, uma entrega). Independente das outras; pode ir primeiro.

## Objetivo

A Ju não acompanha o que entra a cada PR. Resultado: um menu **Atualizações** no painel da equipe com a lista do que
mudou, em linguagem de quem usa o sistema, sempre igual ao que está no ar, sem trabalho manual do Abner.

## Decisões

- **D1 (Abner, 29/11): menu "Atualizações" no painel da equipe, atualizado a cada PR.**
- **D2 (Abner, 29/11, aceita): a fonte é um arquivo no repositório**, `docs/novidades.md` (ou
  `src/main/resources/novidades.md`, para ir na imagem), uma entrada por PR. Vai junto com o deploy, então a tela
  mostra exatamente o que está no ar. Sem GitHub API, sem token.
- **D3 (Abner, 29/11, aceita): quem escreve a entrada é o próprio fluxo de entrega.** O `/abner:entrega` ganha o passo
  "escrever a novidade" antes de abrir o PR; o PR não fecha sem a entrada (conferido por teste).
- **D4: linguagem da Ju.** Frase curta sobre o efeito para quem usa ("Agora dá para desligar a IA numa conversa"),
  nada de nome de classe, tabela ou spec. Mudança só interna entra como "Melhorias internas" (uma linha) ou não entra.

## Escopo

1. Formato do arquivo (mais recente em cima):
   ```markdown
   ## 2026-11-29 — Configuração por conversa
   - Para: clientes | equipe
   - Agora dá para desligar a IA numa conversa específica, direto na tela de Conversas.
   - O que fazer: avisar as clínicas que usam o WhatsApp para coisas pessoais.
   <!-- pr: 93 -->
   ```
   Data, título curto, para quem é, de 1 a 4 linhas de efeito, opcional "O que fazer", número do PR em comentário.
2. Back: rota da equipe que lê o arquivo empacotado e devolve as entradas já separadas (data, título, para quem,
   linhas, o que fazer, PR). Arquivo inválido não derruba a rota: devolve as entradas válidas e registra o erro.
3. Front: menu **Atualizações** na equipe; lista por data, com filtro "Para clientes / Para a equipe / Todas";
   o "O que fazer" destacado.
4. Selo "Novo" no menu com a quantidade de entradas depois da última visita daquele membro (guardado no servidor por
   membro, ou no navegador se for mais simples; decidir na spec).
5. `/abner:entrega` (comando do repositório): passo novo, entre a verificação e o PR, que acrescenta a entrada no topo
   do arquivo seguindo o formato e a linguagem da D4.
6. Teste do arquivo: falha se o formato estiver quebrado ou se a entrada mais recente não tiver data, título e ao
   menos uma linha.
7. Carga inicial: uma entrada por spec já em produção desde o começo do Deu Retorno (resumo de uma linha cada),
   para a lista não nascer vazia.

## Fora do escopo

- Mostrar atualizações ao cliente final (pode virar "Novidades" no painel do cliente depois, usando o "Para: clientes").
- Notificação por e-mail ou WhatsApp.

## Critérios de aceite

- **CAH.1** Depois do deploy de um PR com entrada nova, a entrada aparece em Atualizações sem nenhuma ação manual.
- **CAH.2** O selo "Novo" mostra quantas entradas a Ju ainda não viu e some ao abrir a tela.
- **CAH.3** Uma entrada com formato quebrado não derruba a tela; as outras aparecem.
- **CAH.4** O teste falha num PR sem entrada no topo (ou com data ausente).
- **CAH.5** Só membros da equipe acessam a rota.

## Testes exigidos

- CAH.1, CAH.3 → unidade do leitor do arquivo e integração da rota.
- CAH.2 → spec do Angular e integração da marca de visto.
- CAH.4 → teste do arquivo.
- CAH.5 → teste de permissão.

## Verificação ponta a ponta

- Depois do deploy, abrir Atualizações e ver a entrada deste próprio PR no topo, com o selo "Novo" antes de abrir.
