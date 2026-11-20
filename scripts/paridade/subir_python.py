import os, sys, dotenv
# O .env real nunca é lido: main.py faz `from dotenv import load_dotenv` depois desta troca, e nenhum outro módulo
# do bot carrega o .env. Toda configuração vem do ambiente do processo (valores sintéticos).
dotenv.load_dotenv = lambda *a, **k: False
sys.path.insert(0, r"C:\Git\Assistente")
import uvicorn
import main
# Chaves que só existem no .env real (nomes, nunca valores): se uma chegou ao ambiente, a carga do .env não foi impedida
SO_DO_ENV_REAL = ("AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD", "PAINEL_MASTER_SECRET", "PAINEL_OUTRO_URL")
vazaram = [k for k in SO_DO_ENV_REAL if k in os.environ]
if vazaram:
    sys.exit(f"Recusado: chaves do .env real no ambiente do Python da paridade: {vazaram}")
# PARIDADE_PORTA troca a porta (padrão 8765, a da paridade dos logs)
uvicorn.run(main.app, host="127.0.0.1", port=int(os.environ.get("PARIDADE_PORTA", "8765")), log_level="info")
