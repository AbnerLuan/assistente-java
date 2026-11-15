# Pendências e decisões

Decisões do usuário (spec ambígua, divergência entre spec e código, escolha de produto) e pendências abertas.

## Decisões
<!-- - AAAA-MM-DD · spec NN · decisão · motivo -->
- 2026-11-15 · spec 02 · recorte de 7 rotas de Números (sem conectar-novo, /qr, /reconectar) · dono aceitou a recomendação
- 2026-11-15 · spec 02 · Evolution simulada por servidor HTTP falso no loopback (não MockRestServiceServer) · exercita timeout e socket; dono aceitou
- 2026-11-15 · spec 02 · 422 de corpo no formato do pydantic (lista com type/loc/msg) · o painel exibe `campo: msg` (frontend/src/app/shared/erro.ts); decidido pelo código dentro das recomendações aceitas
- 2026-11-15 · spec 02 · pragmas do SQLite iguais ao Python: WAL, busy_timeout=5000, foreign_keys=ON (db.py:72-74) · fecha a pendência do busy_timeout da spec 01

## Pendências abertas
<!-- - o que falta, de quem depende -->
- ~~2026-11-15 · spec 01 · busy_timeout/WAL do SQLite~~ → resolvida pela D4 da spec 02.
