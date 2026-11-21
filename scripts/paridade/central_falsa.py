"""A Central FALSA da paridade (spec 11a, D16; 11b, D13; 11c, D18): http.server em 127.0.0.1:19001 (parte a), 19101 (parte b) ou 19151
(parte c), só biblioteca padrão.

TRAVA ABSOLUTA: só escuta no loopback e numa porta das faixas 19000-19099 (parte a), 19100-19149 (parte b) e 19150-19199 (parte c),
reservadas a esta paridade. Nunca fala com a rede nem com a Central de verdade; o token que ela vê é o sintético da paridade.

Registra, por pedido das ferramentas central_* (os caminhos de ``CAMINHOS``), o que a paridade compara: método, alvo cru (caminho e
query como chegaram), Authorization, Idempotency-Key, Content-Type, Content-Length e os bytes do corpo. O resto (User-Agent, Accept...)
não é contrato e fica fora. Os pedidos das tarefas de fundo do Python (lembretes e revisões da Central, spec 19 e 34) não são
registrados: respondem vazio (``{"itens": []}`` e ``[]``) e contam só em ``ignorados``.

Responde por roteiro (uma fila de respostas, consumida em ordem) e, com a fila vazia, pelo padrão: imita a RN-91 (replay com
``Idempotent-Replay`` e 409 ``chave_reutilizada`` com o ``original``), o desfazer-último e o ``jaDesfeito``.

Controle (JSON, só para quem roda a paridade):
  POST /_controle/reset                 zera pedidos, fila e a memória das chaves
  GET  /_controle/pedidos[?limpar=1]    lista os pedidos recebidos (e esvazia, com limpar=1)
  PUT  /_controle/roteiro               lista de respostas para os próximos pedidos
  PUT  /_controle/rotinas               {"lembretes": [...], "revisoes": [...], "marcar404": [ids], "marcar500": [ids],
                                         "enviada404": [competências]}: liga o modo rotinas (11b)
Uma resposta do roteiro: {"status": 200, "headers": {...}, "json": <qualquer JSON>, "texto": "...", "bytes_b64": "...",
"dormir": segundos, "modo": "fechar"|"lixo"|"cortar"}. Em ``json`` e ``texto``, ``{{AUTH}}`` vira o cabeçalho Authorization e
``{{TOKEN}}`` o token, para o caso do eco do token.
"""
import base64
import json
import re
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qsl, unquote, urlsplit

PORTA = 19001
PREFIXO = "/api/v1/integracao"
CAMINHOS = ("/lancamentos", "/peso", "/refeicoes", "/treinos", "/estudos", "/desfazer-ultimo", "/registros/", "/resumo", "/catalogo",
            "/carteira", "/fluxo/mes", "/metas", "/saude", "/proventos", "/compras", "/pendencias",
            # 11c: gastos fixos, edições e investimentos
            "/contas-orcamento", "/contas-orcamento/ajustar", "/contas-orcamento/encerrar", "/movimentacoes", "/saldos-manuais",
            "/snapshots", "/carteira/simular-aporte", "/independencia")
COM_ID = re.compile(r"/(lancamentos|pendencias|movimentacoes)/[0-9]+|/compras/[0-9]+/comprar")
ESCRITAS_DA_11C = ("/contas-orcamento", "/contas-orcamento/ajustar", "/contas-orcamento/encerrar", "/movimentacoes", "/saldos-manuais",
                   "/snapshots")
ACOES_DE_PENDENCIA = re.compile(r"/pendencias/[0-9]+/(concluir|reabrir)")
MARCAR_LEMBRETE = re.compile(r"/pendencias/([0-9]+)/lembrete-enviado")
MARCAR_REVISAO = re.compile(r"/revisoes/([^/]+)/enviada")
REVISAO_DO_MES = re.compile(r"/revisoes/(?!pendentes$)[^/]+")


def _eh_da_rotina(caminho: str) -> bool:
    return (caminho in ("/pendencias/lembretes", "/revisoes/pendentes") or bool(MARCAR_LEMBRETE.fullmatch(caminho))
            or bool(MARCAR_REVISAO.fullmatch(caminho)))


def _eh_das_ferramentas(caminho: str) -> bool:
    if _eh_da_rotina(caminho):
        return False
    return (any(caminho == c or (c.endswith("/") and caminho.startswith(c)) for c in CAMINHOS)
            or bool(ACOES_DE_PENDENCIA.fullmatch(caminho)) or bool(REVISAO_DO_MES.fullmatch(caminho))
            or bool(COM_ID.fullmatch(caminho)))


class Estado:
    def __init__(self):
        self.trava = threading.Lock()
        self.pedidos: list[dict] = []
        self.roteiro: list[dict] = []
        self.chaves: dict[str, tuple[bytes, dict]] = {}
        self.ignorados = 0
        self.desfeitos = 0
        self.rotinas = False
        self.lembretes: list = []
        self.revisoes: list = []
        self.marcar404: set = set()
        self.marcar500: set = set()
        self.enviada404: set = set()
        self.marcados: set = set()
        self.marcadas: set = set()

    def zerar(self):
        with self.trava:
            self.pedidos.clear()
            self.roteiro.clear()
            self.chaves.clear()
            self.ignorados = 0
            self.desfeitos = 0
            self.rotinas = False
            self.lembretes = []
            self.revisoes = []
            self.marcar404 = set()
            self.marcar500 = set()
            self.enviada404 = set()
            self.marcados = set()
            self.marcadas = set()


ESTADO = Estado()


def _padrao(metodo: str, caminho: str, query: str, chave: str | None, corpo: bytes):
    """(status, cabeçalhos, json) da Central de mentira, para o pedido sem roteiro."""
    if metodo == "POST" and caminho == "/desfazer-ultimo":
        with ESTADO.trava:
            ESTADO.desfeitos += 1
            n = ESTADO.desfeitos
        return 200, {}, {"descricao": f"Despesa {n} desfeita", "jaDesfeito": False}
    if metodo == "DELETE" and caminho.startswith("/registros/"):
        return 200, {}, {"descricao": "Despesa desfeita", "jaDesfeito": False}
    gravacao = (metodo == "POST" and (caminho in ("/lancamentos", "/peso", "/refeicoes", "/treinos", "/estudos", "/pendencias")
                                      or ACOES_DE_PENDENCIA.fullmatch(caminho))
                or (metodo in ("POST", "PUT") and caminho in ESCRITAS_DA_11C)
                or (metodo in ("POST", "PATCH", "DELETE") and COM_ID.fullmatch(caminho)))
    if gravacao:
        try:
            dados = json.loads(corpo) if corpo else {}
        except ValueError:
            dados = {}
        descricao = ((dados.get("descricao") or dados.get("titulo")) if isinstance(dados, dict) else None) or f"Registro em {caminho[1:]}"
        gravado = {"descricao": descricao, "chave": chave}
        if caminho.startswith("/pendencias"):
            gravado["id"] = 7
        with ESTADO.trava:
            anterior = ESTADO.chaves.get(chave) if chave else None
            if anterior is None:
                if chave:
                    ESTADO.chaves[chave] = ((metodo, caminho, corpo), gravado)
                return 200, {}, gravado
        if anterior[0] == (metodo, caminho, corpo):
            return 200, {"Idempotent-Replay": "true"}, anterior[1]
        return 409, {}, {"erro": "chave_reutilizada", "mensagem": "Chave já usada com outro corpo.", "original": anterior[1]}
    if metodo == "GET" and caminho == "/resumo":
        return 200, {}, {"texto": "Resumo: saldo R$ 10,00"}
    if metodo == "GET" and caminho == "/catalogo":
        return 200, {}, {"categorias": [{"nome": "Mercado", "tipo": "DESPESA", "grupo": "Casa"}, {"nome": "Salário", "tipo": "RECEITA"}],
                         "contas": [{"nome": "Supermercado", "categoria": "Mercado", "tipo": "DESPESA"}],
                         "modalidades": ["Corrida", "Musculação"], "tiposEstudo": ["Curso"], "formasPagamento": ["Pix", "Débito"]}
    if metodo == "GET" and caminho == "/carteira":
        return 200, {}, {"texto": "Carteira resumida", "patrimonio": 1234.5, "custo": 1000, "resultado": 234.5, "resultadoPct": 0.2345,
                         "data": "2026-10-20", "ativos": [{"codigo": "PETR4", "nome": "Petrobras", "classe": "Ações", "valor": 100.005,
                                                            "resultado": -0.0004, "resultadoPct": -0.0004, "preco": 38.5,
                                                            "dataPreco": "2026-10-19", "cotacaoDesatualizada": True}],
                         "atualizacao": {"falhas": ["VALE3"], "semTokenBrapi": False}}
    if metodo == "GET":
        return 200, {}, {"texto": f"Texto de {PREFIXO}{caminho}", "caminho": f"{PREFIXO}{caminho}",
                         "query": dict(parse_qsl(query, keep_blank_values=True)), "total": 1234.5}
    return 404, {}, {"erro": "nao_encontrado", "mensagem": "rota desconhecida"}


def _trocar(valor, auth: str):
    if isinstance(valor, str):
        return valor.replace("{{AUTH}}", auth).replace("{{TOKEN}}", auth.removeprefix("Bearer "))
    if isinstance(valor, list):
        return [_trocar(v, auth) for v in valor]
    if isinstance(valor, dict):
        return {_trocar(k, auth): _trocar(v, auth) for k, v in valor.items()}
    return valor


class Manipulador(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *a):
        pass

    def _enviar_json(self, status, cabecalhos, corpo):
        self._enviar_bytes(status, cabecalhos, json.dumps(corpo, ensure_ascii=False).encode("utf-8"), "application/json")

    def _enviar_bytes(self, status, cabecalhos, dados: bytes, tipo: str | None = "application/json"):
        self.send_response(status)
        if tipo:
            self.send_header("Content-Type", tipo)
        self.send_header("Content-Length", str(len(dados)))
        for k, v in (cabecalhos or {}).items():
            self.send_header(k, v)
        self.end_headers()
        self.wfile.write(dados)

    def _tratar(self, metodo: str):
        n = int(self.headers.get("Content-Length") or 0)
        corpo = self.rfile.read(n) if n else b""
        url = urlsplit(self.path)
        if url.path.startswith("/_controle/"):
            return self._controle(metodo, url, corpo)
        caminho = url.path[len(PREFIXO):] if url.path.startswith(PREFIXO) else None
        if caminho is None:
            return self._enviar_json(404, {}, {})
        auth = self.headers.get("Authorization") or ""
        chave = self.headers.get("Idempotency-Key")
        if _eh_da_rotina(caminho) and ESTADO.rotinas:
            return self._rotina(metodo, caminho, auth, chave, corpo)
        if not _eh_das_ferramentas(caminho):
            # Rotinas de fundo (lembretes e revisões) fora do modo rotinas: nada a comparar
            with ESTADO.trava:
                ESTADO.ignorados += 1
            if caminho.startswith("/revisoes/pendentes"):
                return self._enviar_json(200, {}, [])
            return self._enviar_json(200, {}, {"itens": []})
        with ESTADO.trava:
            ESTADO.pedidos.append({
                "metodo": metodo, "alvo": self.path, "authorization": auth or None, "idempotency_key": chave,
                "content_type": self.headers.get("Content-Type"), "content_length": self.headers.get("Content-Length"),
                "corpo_b64": base64.b64encode(corpo).decode(), "corpo": corpo.decode("utf-8", errors="replace")})
            resposta = ESTADO.roteiro.pop(0) if ESTADO.roteiro else None
        if resposta is None:
            status, cabecalhos, dados = _padrao(metodo, caminho, url.query, chave, corpo)
            return self._enviar_json(status, cabecalhos, dados)
        self._responder_roteiro(resposta, auth)

    def _rotina(self, metodo: str, caminho: str, auth: str, chave, corpo: bytes):
        """O modo rotinas (11b): registra o pedido e responde pelo que foi configurado."""
        with ESTADO.trava:
            ESTADO.pedidos.append({
                "metodo": metodo, "alvo": self.path, "authorization": auth or None, "idempotency_key": chave,
                "content_type": self.headers.get("Content-Type"), "content_length": self.headers.get("Content-Length"),
                "corpo_b64": base64.b64encode(corpo).decode(), "corpo": corpo.decode("utf-8", errors="replace")})
            if caminho == "/pendencias/lembretes":
                itens = [i for i in ESTADO.lembretes if not (isinstance(i, dict) and i.get("id") in ESTADO.marcados)]
                return self._enviar_json(200, {}, {"itens": itens, "texto": "Lembretes"})
            if caminho == "/revisoes/pendentes":
                itens = [i for i in ESTADO.revisoes if not (isinstance(i, dict) and i.get("competencia") in ESTADO.marcadas)]
                return self._enviar_json(200, {}, itens)
            achou = MARCAR_LEMBRETE.fullmatch(caminho)
            if achou:
                id_ = int(achou.group(1))
                if id_ in ESTADO.marcar404:
                    return self._enviar_json(404, {}, {"erro": "nao_encontrada", "mensagem": "Pendência não encontrada."})
                if id_ in ESTADO.marcar500:
                    return self._enviar_json(500, {}, {"erro": "interno", "mensagem": "Erro interno"})
                ESTADO.marcados.add(id_)
                return self._enviar_json(200, {}, {"id": id_, "texto": "ok"})
            competencia = MARCAR_REVISAO.fullmatch(caminho).group(1)
            if competencia in ESTADO.enviada404:
                return self._enviar_json(404, {}, {"erro": "revisao_inexistente", "mensagem": "Revisão não encontrada."})
            ESTADO.marcadas.add(competencia)
            return self._enviar_json(200, {}, {"competencia": competencia})

    def _responder_roteiro(self, resposta: dict, auth: str):
        if resposta.get("dormir"):
            time.sleep(float(resposta["dormir"]))
        modo = resposta.get("modo")
        if modo == "fechar":
            self.close_connection = True
            return
        if modo == "lixo":
            self.wfile.write(b"ISTO-NAO-E-HTTP\r\n\r\n")
            self.close_connection = True
            return
        status, cabecalhos = resposta.get("status", 200), resposta.get("headers") or {}
        if "json" in resposta:
            dados, tipo = json.dumps(_trocar(resposta["json"], auth), ensure_ascii=False).encode("utf-8"), "application/json"
        elif "texto" in resposta:
            dados, tipo = _trocar(resposta["texto"], auth).encode("utf-8"), "text/html"
        elif "bytes_b64" in resposta:
            dados, tipo = base64.b64decode(resposta["bytes_b64"]), resposta.get("tipo", "application/json")
        else:
            dados, tipo = b"", None
        if modo == "cortar":
            self.send_response(status)
            self.send_header("Content-Length", str(len(dados) + 100))
            self.end_headers()
            self.wfile.write(dados)
            self.close_connection = True
            return
        self._enviar_bytes(status, cabecalhos, dados, tipo)

    def _controle(self, metodo, url, corpo):
        if url.path == "/_controle/reset" and metodo == "POST":
            ESTADO.zerar()
            return self._enviar_json(200, {}, {})
        if url.path == "/_controle/pedidos" and metodo == "GET":
            with ESTADO.trava:
                saida = {"pedidos": list(ESTADO.pedidos), "ignorados": ESTADO.ignorados}
                if "limpar=1" in url.query:
                    ESTADO.pedidos.clear()
            return self._enviar_json(200, {}, saida)
        if url.path == "/_controle/roteiro" and metodo == "PUT":
            with ESTADO.trava:
                ESTADO.roteiro[:] = json.loads(corpo)
            return self._enviar_json(200, {}, {})
        if url.path == "/_controle/rotinas" and metodo == "PUT":
            dados = json.loads(corpo)
            with ESTADO.trava:
                ESTADO.rotinas = True
                ESTADO.lembretes = list(dados.get("lembretes", []))
                ESTADO.revisoes = list(dados.get("revisoes", []))
                ESTADO.marcar404 = set(dados.get("marcar404", []))
                ESTADO.marcar500 = set(dados.get("marcar500", []))
                ESTADO.enviada404 = set(dados.get("enviada404", []))
                ESTADO.marcados = set()
                ESTADO.marcadas = set()
            return self._enviar_json(200, {}, {})
        if url.path == "/_controle/rotinas" and metodo == "DELETE":
            with ESTADO.trava:
                ESTADO.rotinas = False
            return self._enviar_json(200, {}, {})
        self._enviar_json(404, {}, {})

    def do_GET(self):
        self._tratar("GET")

    def do_POST(self):
        self._tratar("POST")

    def do_PUT(self):
        self._tratar("PUT")

    def do_PATCH(self):
        self._tratar("PATCH")

    def do_DELETE(self):
        self._tratar("DELETE")


class Servidor(ThreadingHTTPServer):
    def handle_error(self, request, client_address):
        pass  # cliente que fecha a conexão no meio (o timeout do pedido): não é erro da falsa


def iniciar(porta: int = PORTA) -> ThreadingHTTPServer:
    """Sobe a falsa numa thread. Só no loopback e só nas faixas 19000-19099 (parte a), 19100-19149 (b) e 19150-19199 (c)."""
    assert 19000 <= porta <= 19199, "a Central falsa só usa a faixa 19000-19199"
    servidor = Servidor(("127.0.0.1", porta), Manipulador)
    servidor.daemon_threads = True
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    return servidor


if __name__ == "__main__":
    porta = int(sys.argv[1]) if len(sys.argv) > 1 else PORTA
    iniciar(porta)
    print(f"Central falsa em http://127.0.0.1:{porta}{PREFIXO}")
    threading.Event().wait()
