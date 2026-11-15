# Pendências e decisões

Decisões do usuário (spec ambígua, divergência entre spec e código, escolha de produto) e pendências abertas.

## Decisões
<!-- - AAAA-MM-DD · spec NN · decisão · motivo -->
- 2026-11-15 · spec 02 · recorte de 7 rotas de Números (sem conectar-novo, /qr, /reconectar) · dono aceitou a recomendação
- 2026-11-15 · spec 02 · Evolution simulada por servidor HTTP falso no loopback (não MockRestServiceServer) · exercita timeout e socket; dono aceitou
- 2026-11-15 · spec 02 · 422 de corpo no formato do pydantic (lista com type/loc/msg) · o painel exibe `campo: msg` (frontend/src/app/shared/erro.ts); decidido pelo código dentro das recomendações aceitas
- 2026-11-15 · spec 02 · D3 corrigida: o 422 do Python sai só com `loc`/`msg`/`type` (handler `erro_de_validacao`, main.py:235-244), não com o `input`/`ctx` do pydantic puro · a paridade (frente D) mostrou que o handler próprio do Python reescreve o corpo; garantia 1 (contrato idêntico)
- 2026-11-15 · spec 02 · pragmas do SQLite iguais ao Python: WAL, busy_timeout=5000, foreign_keys=ON (db.py:72-74) · fecha a pendência do busy_timeout da spec 01

## Pendências abertas
<!-- - o que falta, de quem depende -->
- 2026-11-15 · spec 02 · achado 2 do revisor: o FastAPI decodifica o corpo JSON antes das dependências (token,
  permissão); o Java confere token/permissão antes. Com corpo inválido sem token o Python dá 422 e o Java 401; com
  usuário só `ver`, 422 contra 403 (e a auditoria segue o status). Com `Content-Type` que não é JSON e corpo válido, o
  Python dá 422 `model_attributes_type` e o Java aceita. O painel sempre manda JSON válido com `application/json`.
  Decidir antes da próxima fatia de escrita se o núcleo passa a ler o corpo antes do token.
- 2026-11-15 · spec 02 · achado 4 do revisor: resposta da Evolution que manda os headers e trava no corpo. O timeout do
  `HttpClient` do JDK só cobre até os headers; o httpx limita cada leitura. A troca para o Apache HttpClient 5
  (`responseTimeout` por leitura) deve cobrir, mas falta um teste com a Evolution falsa em modo "headers e silêncio".
- ~~2026-11-15 · spec 01 · busy_timeout/WAL do SQLite~~ → resolvida pela D4 da spec 02.
- 2026-11-15 · spec 03 · D5: `qrcode.updated` é aceito e ignorado (DEBUG). O QR em memória e o `GET /api/numeros/{id}/qr`
  vêm com a spec que completar os Números (`/qr`, `/reconectar`, `conectar-novo`).
- 2026-11-15 · spec 03 · o eco de envio em curso de outro número (`_eco_de_envio_em_curso`) e a trava de envio por destino
  (`locks.py:59-105`) saem desta entrega (D9) e entram com a spec do canal, junto com quem envia.
- 2026-11-15 · spec 03 · o firewall do Spring Security (estrito) barra com 400 caminhos com `;`, `%00` ou fora do ASCII;
  só `/webhook*` ganhou um firewall sem essas travas (`nucleo/FirewallDoWebhook`), para dar a recusa 401 do FastAPI. O
  resto da aplicação segue no estrito.
