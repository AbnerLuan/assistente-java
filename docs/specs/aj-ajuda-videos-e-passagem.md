# AJ — Vídeos da Ajuda e mensagem ao passar para a equipe

## Objetivo
Publicar os quatro vídeos da Ajuda e fazer o cliente receber a frase configurada quando a IA passa a conversa para a equipe.

## Decisões
- Na nuvem, a frase configurada vence a que a IA escreve. Exceção: `pergunta_de_saude` (a regra do segmento proíbe citar a equipe). Sessão, 2026-12-29.
- Os vídeos ficam na VPS, fora do git, servidos pelo Caddy (o painel estático do Java não atende Range). Sessão, 2026-12-29.
- Nomes de pessoas reais são cobertos no vídeo antes de publicar. Sessão, 2026-12-29.
- O caso "sem resposta" de 28/12 às 10:30 não é defeito: a clínica escreveu pelo próprio WhatsApp às 10:29, o que põe a conversa com a equipe.

## Escopo
- `EntregaDaResposta`: escolha do texto da passagem.
- `cliente.json`: links, título do 4º tópico e textos definitivos.
- Caddy: rota `/admin/ajuda/videos/*.mp4`; o deploy regrava a cópia em uso (`reaplicar-caddy`).

## Fora do escopo
- Prompt da IA, sistema da empresa (gateway), sugestões do modo acompanhado.

## Arquivos e interfaces
- `EntregaDaResposta.java`, `frontend/public/ajuda/cliente.json`, `frontend/src/app/shared/ajuda/textos.ts`, `deploy/vps/caddy/atendimento-aberto*.caddy`. Sem migração nem mudança de contrato.

## Critérios de aceite
- **CAAJ.1** Dada a IA na nuvem e uma frase configurada, quando a IA transfere (com ou sem frase própria, inclusive pré-agendamento), então o cliente recebe só a configurada.
- **CAAJ.2** Dada uma pergunta de saúde, quando a IA transfere com frase própria, então sai a dela; sem frase, a configurada.
- **CAAJ.3** Dada a Ajuda, então os quatro tópicos têm vídeo https, o 4º se chama "Ler o Início, Indicadores e Relatórios" e nenhum texto diz "exemplo".
- **CAAJ.4** Dado o domínio aberto, quando se pede um vídeo com Range, então o Caddy responde 206 `video/mp4`; o deploy troca a cópia antiga do Caddy.
- **CAAJ.5** Dada uma frase configurada que ainda tem marcador do modelo (`[A JU ESCREVE]`), quando a conversa passa para a equipe (pela IA, pelo sistema ou pela agenda), então o cliente recebe a frase padrão.

## Testes exigidos
- CAAJ.1, CAAJ.2 e CAAJ.5 → `TransferenciaPorSaudeTest`, `ProximoPassoNaNuvemTest`, `NuvemTest`, `EnsaioProximoPassoETransferenciaTest`.
- CAAJ.3 → `spec-plano-e-ajuda.spec.ts`, lendo o arquivo publicado.
- CAAJ.4 → `deploy/tests/test_atendimento.py`, `test_caddy.py` e smoke com o Caddy real.

## Verificação ponta a ponta
- Depois do deploy: os quatro links respondem 206 e a tela Ajuda mostra quatro botões. Nenhuma mensagem de WhatsApp é enviada no teste.
