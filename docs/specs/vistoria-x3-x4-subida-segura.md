# Vistoria X3 + X4 — Subida segura, página de manutenção e monitor

Origem: pedido `docs/pedidos/2026-12-07-vistoria/spec-x-correcoes-vistoria.md`, Lote 1, itens X3 e X4. Branch `spec-x3x4-subida-segura`. **Sem
migração e sem mudar o contrato da API.** Mexe em `deploy/vps/` e num comando novo da imagem Java.

## Objetivo
Uma versão que não sobe nunca tira a que está no ar; o serviço não reinicia em laço; quem acessa durante uma queda vê uma página na marca; o dono
recebe o aviso em até 2 minutos.

## O que se mediu (06/12)
- A queda de 11h54 a 12h03 não veio de migração: a tabela sem RLS era `zz_backup_config_c4_20261202`, criada à mão em 02/12 como backup (sessão do
  Claude Code). A esteira já roda todas as migrações num PostgreSQL vazio e sobe a imagem com a mesma trava (`deploy.yml`, passo "Prova das imagens");
  uma migração sem RLS já é barrada ali. O buraco é o banco de produção diferente do que as migrações criam: só aparece na próxima subida, e derruba a
  versão nova e a anterior (o rollback cai na mesma trava).
- Os reinícios do app não derrubam o WhatsApp: a Evolution é outro contêiner (no ar desde 05/12). As reconexões de 06/12 (15h20 `atend-abner-teste`,
  15h27 `atend-c4-1`) foram fechamentos com `statusCode: 500` do lado do WhatsApp, três horas depois da queda.
- O monitor (`deploy/vps/monitorar.sh`, cron a cada 5 min) viu a queda às 11h55 e às 12h00 e avisou o healthchecks.io; o dono recebe esses avisos por
  e-mail.

## Decisões
- **DX3.1 [recomendação, 2026-12-07] — Pré-voo em vez de duas instâncias.** Antes de parar a versão no ar, o deploy roda a imagem nova num contêiner
  de uso único com o comando `pre-voo` (classe `PreVooCli`, mesmo padrão do `EquipeCli`): aplica as migrações (Flyway, usuário dono) e roda as
  conferências da subida (`ConferenciaDoSchema`, `ConferenciaDoIsolamento`) contra o banco de produção, sem servidor web e sem tarefas de fundo, e sai
  com 0 ou 1. Falhou: a versão no ar não é tocada, o deploy reprova com o motivo (`ESTADO=recusado-no-pre-voo`). Passou: segue a troca de sempre, com o
  rollback que já existe. Duas instâncias completas lado a lado foram descartadas: as duas rodariam lembretes, retomadas e envios (efeito duplicado no
  WhatsApp). O que só falha com o app inteiro de pé (configuração, beans) já é pego pela "Prova das imagens" na esteira.
- **DX3.2 [recomendação] — Esteira.** Já barra migração sem RLS (ver acima). Esta spec só prova isso com um PR de teste (não mergeado) e acrescenta o
  `pre-voo` à "Prova das imagens" (o comando precisa funcionar).
- **DX3.3 [recomendação] — Laço de reinício.** O monitor passa a rodar a cada minuto. Contêiner do app com 5 ou mais reinícios desde a última criação
  (`RestartCount`): o monitor o para, registra "parado depois de N reinícios" e avisa o healthchecks.io (`/fail`). A política do compose continua
  `unless-stopped` (volta sozinho depois de reiniciar a VPS).
- **DX4.1 [dono, 2026-12-07] — Aviso por e-mail.** O dono já recebe o e-mail do healthchecks.io na hora; nada de WhatsApp. No healthchecks.io, o
  período do check passa a 1 minuto com 1 minuto de tolerância (ajuste do dono na conta; o PR diz como), para o aviso por silêncio (VPS fora) chegar
  em até 2 minutos.
- **DX4.2 [recomendação] — Saúde.** `/api/status` não existe; vale `/saude` (spec U3, D10).
- **DX4.3 [recomendação] — Página de manutenção.** No Caddy, `handle_errors 502 503 504` nos blocos do painel e do atendimento: páginas servem
  `manutencao.html` (na marca Deu Retorno, "Voltamos em instantes", link do WhatsApp de suporte) com status 503 e `Retry-After`; `/api/*` responde
  `503 {"detail": "Voltamos em instantes."}` (o painel já trata `detail`). O número do suporte vem do ambiente do Caddy (`SUPORTE_WHATSAPP`, o mesmo do
  painel), pela diretiva `templates`, sem número no repositório.
- **DX4.4 [dono] — Conferência ao vivo.** Parar o app de propósito para ver a página e o e-mail, a partir das 02h.

## Escopo
- `PreVooCli` + chamada no `deploy/vps/atualizar-java.sh` antes do `up`; o comando na "Prova das imagens".
- `deploy/vps/monitorar.sh`: limite de reinícios, cron a cada minuto (sem reiniciar a Evolution duas vezes pelo mesmo conflito 440 na janela de 5 min).
- Caddy: `handle_errors`, `deploy/vps/caddy/manutencao/manutencao.html`, `SUPORTE_WHATSAPP` no serviço do Caddy (compose).
- Runbook (`deploy/vps/README.md`): pré-voo recusado, serviço parado pelo monitor, período do healthchecks.io.
- Entrada em Atualizações só para a equipe (o cliente não vê mudança fora da página de manutenção).

## Fora do escopo
- Aviso por WhatsApp; duas instâncias do app; mudar a política de reinício do compose; ferramenta de monitoramento externa nova.

## Arquivos e interfaces
- `src/main/java/br/com/confirmia/assistente/base/.../PreVooCli.java` (novo) e teste.
- `deploy/vps/atualizar-java.sh`, `deploy/vps/monitorar.sh`, `deploy/vps/docker-compose.yml` (env do Caddy), `deploy/vps/caddy/Caddyfile`,
  `deploy/vps/caddy/atendimento-aberto*.caddy`, `deploy/vps/caddy/manutencao/manutencao.html` (novo), `deploy/vps/README.md`, `deploy/tests/`.
- `.github/workflows/deploy.yml` (passo do pré-voo na prova).

## Critérios de aceite
- **CAX3.1** Com uma tabela sem RLS no banco (teste com PostgreSQL de teste), `pre-voo` sai com 1 e a mensagem da trava; com o banco certo, sai com 0.
- **CAX3.2** `atualizar-java.sh` com o pré-voo reprovado não chama `compose up` nem troca as tags `:atual`/`:anterior`, imprime
  `ESTADO=recusado-no-pre-voo` e sai com 1 (teste com docker falso em `deploy/tests/`).
- **CAX3.3** PR de teste com uma migração que cria tabela sem RLS é barrado na esteira (link do run no PR; o PR de teste é fechado sem merge).
- **CAX3.4** `monitorar.sh` com um contêiner do app em 5 reinícios: para o serviço, registra o motivo e pinga `/fail`; com 4, não para.
- **CAX3.5** O monitor a cada minuto não reinicia a Evolution de novo dentro da mesma janela de 5 min de um conflito 440 já tratado.
- **CAX4.1** Com o app parado, `GET /admin/cadastro` responde 503 com a página de manutenção (marca, "Voltamos em instantes", link `wa.me` do suporte);
  `GET /api/eu` responde 503 com `{"detail": ...}` (teste do Caddyfile em `deploy/tests/test_caddy.py` e conferência ao vivo).
- **CAX4.2** (ao vivo, a partir das 02h) Parar o app: a página aparece e o e-mail do healthchecks.io chega em até 2 minutos; ao subir, chega o de volta.

## Testes exigidos
- Java: CAX3.1 com o PostgreSQL de teste (Testcontainers).
- `deploy/tests/`: CAX3.2, CAX3.4, CAX3.5, CAX4.1 (configuração do Caddy validada com `caddy validate` quando disponível e por texto).
- CAX3.3 e CAX4.2: evidência no PR (run da esteira; horário, captura da página e do e-mail).

## Verificação ponta a ponta
1. Suíte (`python scripts/suite.py backend`) e `python -I -m unittest discover -s deploy/tests` verdes; `pronto` verde.
2. Deploy: o log mostra o pré-voo aprovado antes do `up`; `ESTADO=trocado`.
3. CAX4.2 na madrugada combinada.
