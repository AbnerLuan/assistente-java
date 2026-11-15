import sys, dotenv
dotenv.load_dotenv = lambda *a, **k: False
sys.path.insert(0, r"C:\Git\Assistente")
import uvicorn
uvicorn.run("main:app", host="127.0.0.1", port=8765, log_level="info")
