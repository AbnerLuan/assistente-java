import os, sys, dotenv
# Igual ao subir_python.py, menos a recusa de PAINEL_MASTER_SECRET e PAINEL_OUTRO_URL: a paridade do passe (spec 09) as define
# de propósito, com valores sintéticos. O .env real nunca é lido (load_dotenv trocado) e as chaves que só existem nele
# continuam recusadas. Toda configuração vem do ambiente do processo.
dotenv.load_dotenv = lambda *a, **k: False
sys.path.insert(0, r"C:\Git\pessoal\assistente-py")
import uvicorn
import main
SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD")
vazaram = [k for k in SO_DO_ENV_REAL if k in os.environ]
if vazaram:
    sys.exit(f"Recusado: chaves do .env real no ambiente do Python da paridade: {vazaram}")
uvicorn.run(main.app, host="127.0.0.1", port=int(os.environ.get("PARIDADE_PORTA", "8765")), log_level="info")
