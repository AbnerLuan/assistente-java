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
