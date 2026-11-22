"""A Anthropic FALSA da paridade do cérebro (spec 10, D15): POST /v1/messages em http://127.0.0.1:18802, nada mais.

TRAVA ABSOLUTA: só escuta no loopback e na porta reservada 18802 (faixa 18800-18899 da spec 10). Nunca fala com a rede.

Os dois lados (Python e Java) recebem o MESMO roteiro, escolhido por um marcador ``#caso:<nome>`` no texto da última
mensagem do usuário (ou, no laço de ferramentas, na última mensagem que o tem). O Haiku da memória não leva marcador: o roteiro
dele vem do começo do prompt (extração ou resumo). Cada caso é uma lista de respostas, consumidas em ordem a cada pedido do
caso; passando do fim, repete a última. ``/_controle/pedidos?limpar=1`` devolve (e esvazia) os pedidos recebidos e
``/_controle/reset`` zera os contadores.

Cada pedido registrado leva o caminho, se a chave bate (nunca o valor dela), a versão da API e o corpo JSON inteiro.

Uso solto: ``python anthropic_falsa.py [porta]`` (a porta tem de estar entre 18800 e 18899).
"""
import json
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs

PORTA = 18802
CHAVE = "chave-anthropic-sintetica"
HAIKU = "claude-haiku-4-5"
MARCADOR = re.compile(r"#caso:(\S+)")
# Gancho da paridade do cérebro (spec 18b, D17): "#atraso:<segundos>" na última mensagem do usuário faz a falsa demorar a responder
ATRASO = re.compile(r"#atraso:(\d+(?:\.\d+)?)")

USO = {"input_tokens": 100, "cache_read_input_tokens": 20, "cache_creation_input_tokens": 30, "output_tokens": 40,
       "server_tool_use": {"web_search_requests": 0}}
USO_GRANDE = {"input_tokens": 1000, "cache_read_input_tokens": 2000, "cache_creation_input_tokens": 3000,
              "output_tokens": 500, "server_tool_use": {"web_search_requests": 2}}


def texto(t, uso=None, stop="end_turn"):
    return {"status": 200, "stop": stop, "blocos": [{"type": "text", "text": t}], "uso": uso or USO}


def ferramenta(id_, nome, entrada, extras=()):
    blocos = [*extras, {"type": "tool_use", "id": id_, "name": nome, "input": entrada}]
    return {"status": 200, "stop": "tool_use", "blocos": blocos, "uso": USO}


def varias(*chamadas):
    """Uma resposta com mais de um tool_use: cada item é (id, nome, entrada)."""
    return {"status": 200, "stop": "tool_use", "uso": USO,
            "blocos": [{"type": "tool_use", "id": i, "name": n, "input": e} for i, n, e in chamadas]}


def erro(status, tipo, cabecalhos=None):
    return {"status": status, "erro": tipo, "cabecalhos": cabecalhos or {}}


def _casos():
    futuro = "2099-01-01T09:00"
    busca = {"type": "server_tool_use", "id": "srvtoolu_1", "name": "web_search", "input": {"query": "cotação do dólar"}}
    achado = {"type": "web_search_tool_result", "tool_use_id": "srvtoolu_1",
              "content": [{"type": "web_search_result", "url": "https://exemplo.invalid/a", "title": "t",
                           "encrypted_content": "EqgfCioIAhgB=="}]}
    return {
        "simples": [texto("resposta simples", USO_GRANDE)],
        "grupo": [texto("linha um\n\nlinha dois")],
        "criar": [ferramenta("toolu_c1", "criar_lembrete", {"quando": futuro, "texto": "pão"}), texto("anotado")],
        "criar-passado": [ferramenta("toolu_c2", "criar_lembrete", {"quando": "2000-01-01T09:00", "texto": "x"}), texto("ok")],
        "criar-ontem": [ferramenta("toolu_c3", "criar_lembrete", {"quando": "ontem", "texto": "x"}), texto("ok")],
        "criar-sem-quando": [ferramenta("toolu_c4", "criar_lembrete", {"texto": "x"}), texto("ok")],
        "criar-com-jid": [ferramenta("toolu_c5", "criar_lembrete", {"quando": futuro, "texto": "x", "jid": "outro"}), texto("ok")],
        "criar-quando-numero": [ferramenta("toolu_c6", "criar_lembrete", {"quando": 123, "texto": "x"}), texto("ok")],
        "listar": [ferramenta("toolu_l1", "listar_lembretes", {}), texto("listei")],
        "listar-extra": [ferramenta("toolu_l2", "listar_lembretes", {"x": 1}), texto("ok")],
        "cancelar-proprio": [ferramenta("toolu_x1", "cancelar_lembrete", {"id": 901}), texto("cancelei")],
        "cancelar-de-outro": [ferramenta("toolu_x2", "cancelar_lembrete", {"id": 902}), texto("ok")],
        "cancelar-abc": [ferramenta("toolu_x3", "cancelar_lembrete", {"id": "abc"}), texto("ok")],
        "cancelar-real": [ferramenta("toolu_x4", "cancelar_lembrete", {"id": 1.9}), texto("ok")],
        "buscar-acento": [ferramenta("toolu_b1", "buscar_historico", {"termos": "sao paulo"}), texto("achei")],
        "buscar-curinga": [ferramenta("toolu_b2", "buscar_historico", {"termos": "100%"}), texto("ok")],
        "buscar-eszett": [ferramenta("toolu_b3", "buscar_historico", {"termos": "strasse", "limite": 3}), texto("ok")],
        "buscar-limite-lixo": [ferramenta("toolu_b4", "buscar_historico", {"termos": "viagem", "limite": "abc"}), texto("ok")],
        "buscar-sem-termos": [ferramenta("toolu_b5", "buscar_historico", {"termos": "  "}), texto("ok")],
        "buscar-com-jid": [ferramenta("toolu_b6", "buscar_historico", {"termos": "viagem", "jid": "outro"}), texto("ok")],
        "desabilitada": [varias(("toolu_d1", "apagar_tudo", {}), ("toolu_d2", "buscar_historico", {"termos": "x"})), texto("ok")],
        "inventada": [ferramenta("toolu_i1", "web_search", {"query": "x"}), texto("ok")],
        "pause": [{"status": 200, "stop": "pause_turn", "blocos": [busca, achado], "uso": USO}, texto("R$ 5")],
        "loop": [ferramenta(f"toolu_p{i}", "listar_lembretes", {}) for i in range(10)],
        "vazio": [texto("   ")],
        "erro-400": [erro(400, "invalid_request_error")],
        "erro-429": [erro(429, "rate_limit_error", {"retry-after": "1"}), texto("depois do 429")],
        "erro-500": [erro(500, "api_error")] * 3,
        "imagem": [texto("vi a imagem")],
        "audio": [texto("ouvi o áudio")],
        "extracao": [texto("resposta da extração")],
        "resumo": [texto("resposta do resumo")],
        "desconhecido": [texto("modelo desconhecido", USO_GRANDE)],
        "haiku": [texto("do haiku como agente")],
        "blocos-estranhos": [{"status": 200, "stop": "tool_use", "uso": USO,
                              "blocos": [{"type": "text", "text": "vou ver"},
                                         {"type": "tool_use", "id": "toolu_e1", "name": "listar_lembretes", "input": {}}]},
                             texto("fim")],
    }


CASOS = _casos()
# O Haiku da memória: o roteiro vem do começo do prompt (nenhum marcador)
MEMORIA = {"extracao": "- Mora em Recife\nNADA\n\n• Tem um gato", "resumo": "Resumo de paridade: falaram de teste."}


def _textos(mensagem):
    c = mensagem.get("content")
    if isinstance(c, str):
        yield c
    elif isinstance(c, list):
        for b in c:
            if isinstance(b, dict) and b.get("type") == "text" and isinstance(b.get("text"), str):
                yield b["text"]


def atraso_do_pedido(corpo: dict) -> float:
    for m in reversed(corpo.get("messages") or []):
        if m.get("role") == "user":
            achados = [a for t in _textos(m) for a in ATRASO.findall(t)]
            return float(achados[-1]) if achados else 0.0
    return 0.0


def caso_do_pedido(corpo: dict) -> str | None:
    mensagens = corpo.get("messages") or []
    if corpo.get("model") == HAIKU and mensagens:
        primeiro = next(_textos(mensagens[0]), "")
        if primeiro.startswith("Você extrai fatos"):
            return "memoria:extracao"
        if primeiro.startswith("Você mantém o resumo"):
            return "memoria:resumo"
    for m in reversed(mensagens):
        if m.get("role") != "user":
            continue
        achados = [a for t in _textos(m) for a in MARCADOR.findall(t)]
        if achados:
            return achados[-1]
    return None


class Estado:
    def __init__(self):
        self.trava = threading.Lock()
        self.pedidos: list[dict] = []
        self.contagem: dict[str, int] = {}

    def zerar(self):
        with self.trava:
            self.pedidos.clear()
            self.contagem.clear()


ESTADO = Estado()


class Manipulador(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _enviar(self, status, corpo: bytes, cabecalhos=None):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(corpo)))
        for k, v in (cabecalhos or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(corpo)

    def do_GET(self):
        url = urlsplit(self.path)
        if url.path == "/_controle/pedidos":
            with ESTADO.trava:
                saida = list(ESTADO.pedidos)
                if parse_qs(url.query).get("limpar"):
                    ESTADO.pedidos.clear()
            self._enviar(200, json.dumps(saida).encode())
        else:
            self._enviar(404, b"{}")

    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0)
        bruto = self.rfile.read(n) if n else b""
        if self.path == "/_controle/reset":
            ESTADO.zerar()
            return self._enviar(200, b"{}")
        if self.path != "/v1/messages":
            return self._enviar(404, b"{}")
        try:
            corpo = json.loads(bruto)
        except ValueError:
            corpo = {}
        caso = caso_do_pedido(corpo) or "padrao"
        if atraso_do_pedido(corpo) > 0:
            time.sleep(atraso_do_pedido(corpo))
        with ESTADO.trava:
            vez = ESTADO.contagem.get(caso, 0)
            ESTADO.contagem[caso] = vez + 1
            ESTADO.pedidos.append({"caminho": self.path, "apikey_ok": self.headers.get("x-api-key") == CHAVE,
                                   "versao": self.headers.get("anthropic-version"), "caso": caso, "corpo": corpo})
        if caso.startswith("memoria:"):
            resp = texto(MEMORIA[caso.split(":")[1]])
        else:
            roteiro = CASOS.get(caso) or [texto("resposta padrão")]
            resp = roteiro[min(vez, len(roteiro) - 1)]
        if "erro" in resp:
            corpo_erro = {"type": "error", "error": {"type": resp["erro"], "message": "erro sintético da falsa"}}
            return self._enviar(resp["status"], json.dumps(corpo_erro).encode(), resp.get("cabecalhos"))
        mensagem = {"id": "msg_paridade", "type": "message", "role": "assistant", "model": corpo.get("model"),
                    "content": resp["blocos"], "stop_reason": resp["stop"], "stop_sequence": None, "usage": resp["uso"]}
        self._enviar(200, json.dumps(mensagem).encode())


class Servidor(ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        pass  # cliente que fecha a conexão no meio (o retry do SDK): não é erro da falsa


def iniciar(porta: int = PORTA) -> ThreadingHTTPServer:
    """Sobe a falsa numa thread. Só no loopback e só na faixa 18800-18899."""
    assert 18800 <= porta <= 18899, "a Anthropic falsa só usa a faixa 18800-18899"
    servidor = Servidor(("127.0.0.1", porta), Manipulador)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


if __name__ == "__main__":
    porta = int(sys.argv[1]) if len(sys.argv) > 1 else PORTA
    iniciar(porta)
    print(f"Anthropic falsa em http://127.0.0.1:{porta}/v1/messages")
    threading.Event().wait()
