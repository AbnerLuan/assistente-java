# F1e — o deploy continua com o script novo depois do `git reset`

## Objetivo
O `deploy/vps/atualizar-java.sh` faz `git reset --hard <sha>` no meio da execução; o bash já tem o arquivo (e o `comum.sh`) na memória e segue
com a lógica ANTIGA. Em 2026-11-25 (deploy do PR #48) isso fez a lógica antiga recusar a imagem nova ("schema ausente, esperado 17") e foi preciso
rodar o deploy de novo. Depois do reset, se esses scripts mudaram, o deploy passa a continuar com a versão nova.

## Decisões
- **D1 (sessão, 2026-11-25): o que se compara.** O hash (sha256) do `atualizar-java.sh` mais o `comum.sh`, antes e depois do reset: são os únicos
  arquivos que o bash tem na memória. Os outros `deploy/vps/*.sh` (`postgres-assistente.sh` etc.) são lidos do disco quando chamados, depois do reset.
- **D2: re-executar.** Mudou e não há marca: `exec bash <script> <sha>` com `ATUALIZAR_JAVA_REEXEC=<PID>`. A execução nova refaz tudo do começo
  (fetch, reset idempotente, imagens, ...) com a lógica nova. Qualquer marca presente na entrada impede nova re-execução: sem laço.
- **D3: a trava é herdada, não solta.** A trava é o `flock` no fd 9, que o `exec` preserva (mesmo PID, mesma descrição de arquivo aberto). Soltar e pegar
  de novo abriria uma brecha para outro deploy entrar no meio. A marca é o PID: só quem tem `ATUALIZAR_JAVA_REEXEC == $$` pula o `pegar_trava`;
  uma marca "de fora" (ambiente sujo, execução à mão) pega a trava como sempre e nunca re-executa.
- **D4:** a saída (`ESTADO=`) e os códigos de saída ficam os de hoje; só entra uma linha `==> os scripts do deploy mudaram no reset: ...`.

## Escopo
- Hash antes/depois do reset e `exec` com marca no `atualizar-java.sh`.
- Testes em `deploy/tests` e o falso do `git reset` que muda um script (`FAKE_GIT_RESET_MUDA_SCRIPT`, `FAKE_GIT_RESET_APENDA`).
- `deploy/vps/README.md` e `docs/pendencias.md`.

## Fora do escopo
- Qualquer mudança na lógica do deploy, da troca do banco ou do rollback.
- Trocar o `git reset` por outro mecanismo (checkout em pasta separada).
- O deploy que implanta esta própria entrega ainda roda a versão antiga (sem re-exec) uma vez; só os seguintes têm a proteção.

## Arquivos e interfaces
- `deploy/vps/atualizar-java.sh` (`hash_dos_scripts`, `principal`), `deploy/vps/README.md`.
- `deploy/tests/falsos.py`, `deploy/tests/test_atualizar_java.py` (classe `CAF1e_ReexecucaoDepoisDoReset`).
- Interface: variável de ambiente `ATUALIZAR_JAVA_REEXEC` (interna; o CI e quem roda à mão não a definem).

## Critérios de aceite
- **CAF1e.1** Dado que o reset trocou o `atualizar-java.sh` ou o `comum.sh`, quando o deploy roda, então ele re-executa uma vez e a versão nova decide
  (a regra nova do `comum.sh` recusa a imagem que a antiga aceitaria; a saída e o código de saída são os da versão nova).
- **CAF1e.2** Dado que os scripts não mudaram, então não há re-execução (um só `git reset`).
- **CAF1e.3** Dado que já existe marca de re-execução, então nunca re-executa de novo, ainda que o script mude outra vez (sem laço).
- **CAF1e.4** A trava continua exclusiva: pega uma única vez e é herdada pela execução nova; trava ocupada não roda nada; marca que não é o PID não
  herda a trava.
- **CAF1e.5** Saída `ESTADO=` e códigos de saída iguais aos de hoje, inclusive no rollback.
- **CAF1e.6** O mesmo sha chega à execução nova, por `SSH_ORIGINAL_COMMAND` ou por argumento.

## Testes exigidos
- `deploy/tests/test_atualizar_java.py::CAF1e_ReexecucaoDepoisDoReset` (CAF1e.1 a CAF1e.6) e a suíte `deploy/tests` inteira, com os falsos.

## Verificação ponta a ponta
- `cd deploy/tests && python -m unittest discover`. Na VPS: no deploy seguinte a uma mudança do `atualizar-java.sh`/`comum.sh`, a saída traz a linha
  "os scripts do deploy mudaram" e termina em `ESTADO=trocado`, sem precisar rodar o deploy de novo.
