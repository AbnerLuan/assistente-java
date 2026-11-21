import os, sys, dotenv
# Igual ao subir_python.py, mais a troca da pasta do painel (spec 18b, D14): o main.PASTA_PAINEL do Python é a static/ ao lado do
# main.py (dentro da extração, que não se altera); aqui ela vira PARIDADE_PAINEL_DIR, a mesma pasta sintética que o Java lê em PAINEL_DIR.
# O .env real nunca é lido (load_dotenv trocado) e as chaves que só existem nele continuam recusadas.
dotenv.load_dotenv = lambda *a, **k: False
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
import mimetypes, pathlib
# Só a tabela embutida do mimetypes, como no python:3.13-slim de produção (sem mime.types do sistema): no Windows o registro a mudaria
mimetypes._db, mimetypes.inited = mimetypes.MimeTypes(), True
import uvicorn
import main
main.PASTA_PAINEL = pathlib.Path(os.environ["PARIDADE_PAINEL_DIR"]).resolve()
SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD")
vazaram = [k for k in SO_DO_ENV_REAL if k in os.environ]
if vazaram:
    sys.exit(f"Recusado: chaves do .env real no ambiente do Python da paridade: {vazaram}")
uvicorn.run(main.app, host="127.0.0.1", port=int(os.environ.get("PARIDADE_PORTA", "8765")), log_level="info")
