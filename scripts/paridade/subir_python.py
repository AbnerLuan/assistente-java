import os, sys, dotenv
# O .env real nunca é lido: main.py faz `from dotenv import load_dotenv` depois desta troca, e nenhum outro módulo
# do bot carrega o .env. Toda configuração vem do ambiente do processo (valores sintéticos).
dotenv.load_dotenv = lambda *a, **k: False
# Um SSLContext só para todos os httpx.AsyncClient: o certifi custa ~170 ms por cliente no OpenSSL 3.0 (Windows) e a
# sequência da paridade da spec 07 passava do limite de 30 s; as chamadas são todas http:// no loopback
import httpx, httpx._transports.default as _transporte
_contexto = httpx.create_ssl_context()
_original = _transporte.create_ssl_context
_transporte.create_ssl_context = lambda verify=True, cert=None, trust_env=True: (
    _contexto if (verify is True and cert is None) else _original(verify=verify, cert=cert, trust_env=trust_env))
sys.path.insert(0, os.environ.get("ASSISTENTE_PY_RAIZ", r"C:\Git\pessoal\assistente-py"))
import uvicorn
import main
# Chaves que só existem no .env real (nomes, nunca valores): se uma chegou ao ambiente, a carga do .env não foi impedida
SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD", "PAINEL_MASTER_SECRET", "PAINEL_OUTRO_URL")
vazaram = [k for k in SO_DO_ENV_REAL if k in os.environ]
if vazaram:
    sys.exit(f"Recusado: chaves do .env real no ambiente do Python da paridade: {vazaram}")
# PARIDADE_PORTA troca a porta (padrão 8765, a da paridade dos logs)
uvicorn.run(main.app, host="127.0.0.1", port=int(os.environ.get("PARIDADE_PORTA", "8765")), log_level="info")
