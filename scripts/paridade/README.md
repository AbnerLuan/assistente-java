# Paridade Python × Java

Compara, com o **mesmo SQLite sintético**, as respostas do backend em Python e do Java. Nunca use o banco real.

1. Gere um banco migrado pelo Python: suba o Python uma vez com `MEMORIA_DB` apontando para um arquivo novo
   (variáveis falsas, Evolution inexistente em `http://127.0.0.1:9`) e derrube. `subir_python.py` sobe o
   `main:app` do repo Python sem carregar o `.env` real.
2. `python paridade_logs.py <db> preparar` insere 700 logs sintéticos e imprime o maior id (TETO).
3. Suba o Python (porta 8765) e o Java (8766, `java -jar target/*.jar --server.port=8766`) com o mesmo
   `MEMORIA_DB` e o mesmo `JWT_SECRET` sintético (o do script), fuso America/Sao_Paulo.
4. `PYTHONIOENCODING=utf-8 python paridade_logs.py <db> comparar <TETO>`: precisa terminar com
   `TOTAL DIFERENÇAS: 0`. Use o Python do `.venv` do repo Python (tem o PyJWT).

Resultado em 2026-11-15 (spec 01): 0 diferenças em 42 verificações.

## Números (spec 02): 7 rotas de `/api/numeros`, Python x Java, com a Evolution falsa

Portas reservadas: Evolution falsa 18101, Python 18110, Java 18120. Tudo sintético: o script monta um ambiente limpo
(`PERFIL`, `MEMORIA_DB`, `JWT_SECRET` do script, `ADMIN_PASSWORD`, `MEU_NUMERO`, `EVOLUTION_URL`=falsa,
`EVOLUTION_KEY=chave-evolution-falsa`, `EVOLUTION_INSTANCE=teste|atend-teste`, `WEBHOOK_SECRET` de 32+ bytes,
`BOT_URL_INTERNA=http://bot.invalid`, HOME sintético). Nada do ambiente real nem do `.env`.

1. Gere o jar do Java: `./mvnw.cmd -q -B package -DskipTests` (ou passe `--jar`).
2. Rode, com o Python do `.venv` do repo Python, passando um arquivo `.db` NOVO numa pasta fora dos dois repos
   (o script recusa `memoria.db*` e caminhos dentro dos repos):

   `C:\Git\Assistente\.venv\Scripts\python.exe scripts\paridade\paridade_numeros.py C:\Temp\paridade
umeros.db comparar`

   `--detalhes` imprime status, corpo e pedidos de cada passo; `--jar caminho.jar` escolhe o jar; `--so-python` sobe o
   Python nos dois lados (valida a sequência e a comparação consigo mesma).
3. O script faz sozinho, para PESSOAL e depois ATENDIMENTO, e para cada lado (Python, Java): cria o banco migrado pelo
   Python, semeia agentes e serviços sintéticos (ids 101 ativo e 102 inativo), sobe o servidor, zera a Evolution falsa,
   roda a mesma sequência e derruba o servidor. Termina com `TOTAL DIFERENÇAS: N` (precisa ser 0); um passo com status
   diferente do esperado pela spec aparece com `!! ESPERADO`.
4. A sequência: listar; cadastrar (ok, duplicado, extras ignorados, Evolution fora, 422 de instância/apelido/corpo,
   perfil errado, destinos); PATCH (campos, `bot_lid`, 404, 422 do pydantic, destino); sincronizar (ok, idempotente,
   500, fora, licença); status (open, close, connecting, fora do mapa, `@lid`, 404, licença, 500, JSON inválido, corpo
   vazio, fora); desconectar (ok, "not connected", 500, fora, licença, 404); excluir (principal, com conversa, outro
   perfil, 500, fora, 404 da Evolution conta, ok); mais 401 sem token e 409 do outro perfil. Compara status, corpo, os
   pedidos recebidos pela Evolution falsa (método, caminho, query, corpo, `apikey_ok`) e o estado final do banco
   (`numero`, `atendimento_config`, `conversa`, `painel_auditoria`).
5. Normalizações (o resto é comparado como vem): ordem das chaves; `status_em` vira `<novo>`/`<igual>` (relógios
   diferentes, mas a regra de só mudar ao cruzar conectado/não conectado continua conferida); nos dumps do banco,
   `status_em` vira `<ts>`. A `apikey` nunca é gravada, só se estava certa.
6. `evolution_falsa.py` também roda sozinha (`python evolution_falsa.py 18101`); o controle fica em `/_controle/*`
   (reset, pedidos, instancias, falhas; modos 500, 404, licenca, not_connected, nao_json, vazio, recusada, timeout).
   O Python reenvia o webhook do principal na subida (`sincronizar_todos`); o script descarta esse pedido antes da
   sequência.

`subir_python.py` aceita `PARIDADE_PORTA` (padrão 8765, a da paridade dos logs).
