"""A raiz do Python das paridades (spec 11c, D2) e a conferência dos SHA-256 da extração do commit 2615734 (D2/D3)."""
import hashlib, os, sys
from pathlib import Path

PADRAO = r"C:\Git\pessoal\assistente-py"
SHA_CENTRAL = "9613464a977655a5458c83e9489d08397e9dcdc5c69cf8b8aab9db6676286924"
SHA_OPENAPI = "456adc58e8b44abc561e4691f1e0460deaec5b2a14a9a9f635a39c01dd9e975f"
# paridade_central.py liga isto no ambiente dos lados: só então os subir_python*.py conferem os SHA-256 (o working tree padrão não bate)
VARIAVEL_CONFERE_SHA = "PARIDADE_CONFERE_SHA_CENTRAL"


def raiz_das_paridades_antigas() -> str:
    """--raiz-python (tirada do argv), senão ASSISTENTE_PY_RAIZ, senão o repo Python padrão. É repassada ao processo filho."""
    raiz = None
    if "--raiz-python" in sys.argv:
        i = sys.argv.index("--raiz-python")
        raiz = sys.argv[i + 1] if i + 1 < len(sys.argv) else None
        del sys.argv[i:i + 2]
    return str(raiz or os.environ.get("ASSISTENTE_PY_RAIZ") or PADRAO)


def conferir_sha_se_pedido(raiz: str) -> None:
    """Quando o chamador é a paridade da Central, recusa a raiz cujo central.py ou OpenAPI não é o do commit 2615734."""
    if os.environ.get(VARIAVEL_CONFERE_SHA) != "1":
        return
    for rel, esperado in (("central.py", SHA_CENTRAL), ("docs/contrato/integracao-openapi.json", SHA_OPENAPI)):
        arquivo = Path(raiz) / rel
        if not arquivo.is_file() or hashlib.sha256(arquivo.read_bytes()).hexdigest() != esperado:
            sys.exit(f"Recusado: o SHA-256 de {rel} em {raiz} não é o do commit 2615734 ({esperado[:8]}...).")
