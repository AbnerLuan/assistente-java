"""Sobe o Python como o subir_python.py, mas com os guias .md e a Anthropic sintéticos (paridade do painel, spec 05).

O Python lê os guias de docs/ ao lado do rotas.py (sem variável de ambiente): aqui o caminho é trocado, antes de subir, pelo
diretório sintético de PARIDADE_DOCS (que precisa se chamar "docs", porque o nome entra nas mensagens de erro). A Anthropic
falsa entra por ANTHROPIC_BASE_URL (o SDK a lê do ambiente). O .env real nunca é lido.
"""
import os, sys, dotenv
dotenv.load_dotenv = lambda *a, **k: False
# Um SSLContext só para todos os httpx.AsyncClient: o certifi custa ~170 ms por cliente no OpenSSL 3.0 (Windows) e a
# sequência da paridade da spec 07 passava do limite de 30 s; as chamadas são todas http:// no loopback
import httpx, httpx._transports.default as _transporte
_contexto = httpx.create_ssl_context()
_original = _transporte.create_ssl_context
_transporte.create_ssl_context = lambda verify=True, cert=None, trust_env=True: (
    _contexto if (verify is True and cert is None) else _original(verify=verify, cert=cert, trust_env=trust_env))
sys.path.insert(0, r"C:\Git\pessoal\assistente-py")
from pathlib import Path
import uvicorn
import main  # noqa: E402  (importa rotas e agentes com o ambiente sintético)
import rotas  # noqa: E402

# Chaves que só existem no .env real (nomes, nunca valores): se uma chegou ao ambiente, a carga do .env não foi impedida
SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD", "PAINEL_MASTER_SECRET", "PAINEL_OUTRO_URL")
vazaram = [k for k in SO_DO_ENV_REAL if k in os.environ]
if vazaram:
    sys.exit(f"Recusado: chaves do .env real no ambiente do Python da paridade: {vazaram}")
docs = Path(os.environ["PARIDADE_DOCS"])
assert docs.name == "docs"
rotas.GUIA = docs / "guia.md"
rotas.GUIA_ATENDIMENTO = docs / "guia-atendimento.md"
rotas.CONTRATO_EMPRESA = docs / "contrato-gateway-empresa.md"
uvicorn.run(main.app, host="127.0.0.1", port=int(os.environ["PARIDADE_PORTA"]), log_level="info")
