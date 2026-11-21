"""Sobe o Python como o subir_python.py, para a paridade do cérebro (spec 10): sem .env e com a transcrição pelo transcritor falso.

O .env real nunca é lido: ``main`` e ``migrar`` fazem ``from dotenv import load_dotenv`` depois da troca abaixo. Depois do import,
confere (sem imprimir valor nenhum) que nenhuma chave que só existe no .env real chegou ao ambiente do processo.

O Python nunca carrega o faster-whisper aqui: ``whatsapp.transcrever`` vira um cliente do transcritor falso, com o mesmo contrato
da D12 (``POST {TRANSCRITOR_URL}/transcrever`` com os bytes, resposta ``{"texto": "..."}``), para os dois lados receberem a mesma
transcrição.
"""
import asyncio, json, os, sys, urllib.request, dotenv
dotenv.load_dotenv = lambda *a, **k: False
# Um SSLContext só para todos os httpx.AsyncClient: o certifi custa ~170 ms por cliente no OpenSSL 3.0 (Windows) e a
# sequência da paridade da spec 07 passava do limite de 30 s; as chamadas são todas http:// no loopback
import httpx, httpx._transports.default as _transporte
_contexto = httpx.create_ssl_context()
_original = _transporte.create_ssl_context
_transporte.create_ssl_context = lambda verify=True, cert=None, trust_env=True: (
    _contexto if (verify is True and cert is None) else _original(verify=verify, cert=cert, trust_env=trust_env))
def _raiz_do_python():
    """A raiz do Python (spec 11c, D2): uma extração do commit 2615734, nunca o working tree do repo Python. Vem de --raiz-python
    <pasta> ou de ASSISTENTE_PY_RAIZ; sem uma das duas o script recusa rodar."""
    raiz = None
    if "--raiz-python" in sys.argv:
        i = sys.argv.index("--raiz-python")
        raiz = sys.argv[i + 1] if i + 1 < len(sys.argv) else None
        del sys.argv[i:i + 2]
    raiz = raiz or os.environ.get("ASSISTENTE_PY_RAIZ")
    if not raiz:
        sys.exit("Recuso rodar sem --raiz-python ou ASSISTENTE_PY_RAIZ (a extração do commit 2615734, não o working tree do repo Python).")
    return raiz


sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))  # com -I a pasta do script não entra sozinha
import raiz_python
_RAIZ = _raiz_do_python()
raiz_python.conferir_sha_se_pedido(_RAIZ)
sys.path.insert(0, _RAIZ)
import uvicorn
import main  # noqa: E402  (importa rotas e agentes com o ambiente sintético)
import whatsapp  # noqa: E402

SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD", "PAINEL_MASTER_SECRET", "PAINEL_OUTRO_URL")
vazaram = [k for k in SO_DO_ENV_REAL if k in os.environ]
if vazaram:
    sys.exit(f"Recusado: chaves do .env real no ambiente do Python da paridade: {vazaram}")

URL_DO_TRANSCRITOR = os.environ["TRANSCRITOR_URL"]


def _postar(audio: bytes) -> str:
    pedido = urllib.request.Request(URL_DO_TRANSCRITOR + "/transcrever", data=audio, method="POST",
                                    headers={"Content-Type": "application/octet-stream"})
    with urllib.request.urlopen(pedido, timeout=30) as r:
        return json.loads(r.read())["texto"]


async def transcrever(audio: bytes) -> str:
    return await asyncio.to_thread(_postar, audio)


whatsapp.transcrever = transcrever
uvicorn.run(main.app, host="127.0.0.1", port=int(os.environ["PARIDADE_PORTA"]), log_level="info")
