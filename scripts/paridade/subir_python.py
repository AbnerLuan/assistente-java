import os, sys, dotenv
# O .env real nunca é lido: main.py faz `from dotenv import load_dotenv` depois desta troca, e nenhum outro módulo
# do bot carrega o .env. Toda configuração vem do ambiente do processo (valores sintéticos).
dotenv.load_dotenv = lambda *a, **k: False
sys.path.insert(0, r"C:\Git\Assistente")
import uvicorn
# PARIDADE_PORTA troca a porta (padrão 8765, a da paridade dos logs)
uvicorn.run("main:app", host="127.0.0.1", port=int(os.environ.get("PARIDADE_PORTA", "8765")), log_level="info")
