"""Receptor temporário de webhooks do Asaas SANDBOX (Lote 1, item 8 da spec AS).

Grava cada corpo recebido em scripts/asaas-sandbox/saida/eventos/ e responde 200 só quando o
cabeçalho asaas-access-token bate (tempo constante) com o token em ~/.asaas/sandbox-webhook.token.
Uso: python scripts/asaas-sandbox/receptor.py [porta]   (padrão 8799, só em 127.0.0.1)
Nunca imprime o token nem os cabeçalhos.
"""

from __future__ import annotations

import datetime as dt
import hmac
import json
import pathlib
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

PASTA = pathlib.Path(__file__).resolve().parent / "saida" / "eventos"
TOKEN = (pathlib.Path.home() / ".asaas" / "sandbox-webhook.token").read_text(encoding="utf-8").strip()


class Receptor(BaseHTTPRequestHandler):
    def do_POST(self) -> None:  # noqa: N802
        tamanho = int(self.headers.get("Content-Length") or 0)
        corpo = self.rfile.read(tamanho)
        recebido = self.headers.get("asaas-access-token") or ""
        valido = hmac.compare_digest(recebido.encode(), TOKEN.encode())
        PASTA.mkdir(parents=True, exist_ok=True)
        agora = dt.datetime.now().strftime("%H%M%S%f")
        try:
            dados = json.loads(corpo)
        except json.JSONDecodeError:
            dados = {"bruto": corpo.decode("utf-8", "replace")}
        registro = {"token_valido": valido, "user_agent": self.headers.get("User-Agent"), "corpo": dados}
        nome = f"{agora}-{dados.get('event', 'sem-evento')}.json"
        (PASTA / nome).write_text(json.dumps(registro, ensure_ascii=False, indent=2), encoding="utf-8")
        print(f"evento {dados.get('event')} id={dados.get('id')} token_valido={valido}", flush=True)
        self.send_response(200 if valido else 401)
        self.send_header("Content-Type", "application/json")
        self.end_headers()
        self.wfile.write(b'{"ok": true}' if valido else b'{"detail": "token"}')

    def log_message(self, format: str, *args: object) -> None:  # noqa: A002
        pass


if __name__ == "__main__":
    porta = int(sys.argv[1]) if len(sys.argv) > 1 else 8799
    print(f"receptor em http://127.0.0.1:{porta}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", porta), Receptor).serve_forever()
