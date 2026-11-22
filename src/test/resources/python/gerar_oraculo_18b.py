r"""Gera o oraculo da spec 18b (caminho_relativo_seguro do painel e mascarar_segredos do registro de logs) rodando o Python da extracao do
commit 2615734 (C:\Temp\par11c\python), nunca o working tree do repo Python.

Uso (na raiz do repo Java):
  python -I src/test/resources/python/gerar_oraculo_18b.py C:\Temp\par11c\python > src/test/resources/painel/oraculo-18b.json

Sem rede, sem banco, tudo sintetico. O ambiente do processo e esvaziado de toda variavel que o mascarar_segredos trataria como segredo,
para o resultado nao depender da maquina.
"""
import ast
import json
import os
import sys
from pathlib import Path, PureWindowsPath

raiz = Path(sys.argv[1]).resolve()
sys.path.insert(0, str(raiz))
import registro_logs  # noqa: E402

for nome in list(os.environ):
    if nome in registro_logs.VARIAVEIS_SECRETAS or nome.upper().endswith(registro_logs.SUFIXOS_DE_SEGREDO):
        del os.environ[nome]

# caminho_relativo_seguro, extraida do main.py sem importar o app inteiro
fonte = (raiz / "main.py").read_text(encoding="utf-8")
funcao = next(n for n in ast.parse(fonte).body if isinstance(n, ast.FunctionDef) and n.name == "caminho_relativo_seguro")
espaco = {"PureWindowsPath": PureWindowsPath}
exec(compile(ast.Module([funcao], []), "main.py", "exec"), espaco)
seguro = espaco["caminho_relativo_seguro"]

TRAVESSIAS = [
    "../segredo.txt", "../../segredo.txt", "..%2fsegredo.txt", "..%2Fsegredo.txt", "%2e%2e/segredo.txt",
    "%2e%2e%2fsegredo.txt", "..\\segredo.txt", "..%5csegredo.txt", "sub/../../segredo.txt", "sub/../../../segredo.txt",
    "./../segredo.txt", "....//segredo.txt", "..;/segredo.txt", "%252e%252e/segredo.txt", "..%00/segredo.txt",
    "..\x00/segredo.txt", "../staticx/vizinho.txt", "../static/../segredo.txt", "../static/index.html",
    "／..／segredo.txt", "．．/segredo.txt", "%c0%ae%c0%ae/segredo.txt", "..%c0%afsegredo.txt",
    "/etc/passwd", "//etc/passwd", "C:/Windows/win.ini", "C:\\Windows\\win.ini", "c:win.ini", "\\\\?\\C:\\Windows\\win.ini",
    "//127.0.0.1/c$/Windows/win.ini", "\\\\127.0.0.1\\c$\\Windows\\win.ini", "main-abc.js:Zone.Identifier",
    "main-abc.js::$DATA", "nul", "con", "aux", "com1", "lpt1", "NUL.js", "sub/..", "sub/.", ".", "..", "...",
    "main-abc.js/", "main-abc.js.", "main-abc.js ", " main-abc.js", "sub\\a.css", "SUB/A.CSS",
]
EXTRAS = ["", "agentes", "agentes/3", "conversas/5511999990000@s.whatsapp.net", "login?x=1", "nao/existe.js", "index.html",
          "conversas/%40", "ação/🎉", "a//b", "a/b/", "a/./b", "a/../b", "main-abc.js", "sub/a.css", "ａ/ｂ", "a\u202eb", "a b/c d",
          "a/" * 5000 + "x.js", "a" * 70000, "\\\\servidor\\share\\x", "//servidor/share/x", "D:", "d:\\x", "x:y"]

SAIDA = {"caminhoSeguro": [{"entrada": c, "seguro": seguro(c)} for c in TRAVESSIAS + EXTRAS], "travessias": TRAVESSIAS}

mascara = []


def caso(env, texto):
    antigos = {k: os.environ.get(k) for k in env}
    os.environ.update(env)
    try:
        mascara.append({"env": env, "texto": texto, "saida": registro_logs.mascarar_segredos(texto)})
    finally:
        for k, v in antigos.items():
            if v is None:
                os.environ.pop(k, None)
            else:
                os.environ[k] = v


for nome in registro_logs.VARIAVEIS_SECRETAS:
    valor = f"Sint-{nome.lower()}-X9k2"
    caso({nome: valor}, f"antes {valor} depois {valor}")
for nome in ["MEU_SERVICO_SECRET", "OUTRO_PASSWORD", "X_TOKEN", "Y_API_KEY", "Z_AUTH_VALOR"]:
    caso({nome: "valor-sintetico-12345"}, "x valor-sintetico-12345 y")
for valor in ["  abcdefgh12345  ", "abcdefgh12345\r", "abcdefgh12345\r\n", "\tabcdefgh12345 "]:
    caso({"CENTRAL_TOKEN": valor}, "token abcdefgh12345 fim")
    caso({"CENTRAL_TOKEN": valor}, f"cru [{valor}] fim")
caso({"ADMIN_PASSWORD": "abc", "JWT_SECRET": "1234567"}, "abc def 1234567 abcabc")
caso({"ADMIN_PASSWORD": "12345678"}, "a 12345678 b")
caso({"ADMIN_PASSWORD": "", "CENTRAL_TOKEN": "        "}, "texto  com   espacos")
caso({"ADMIN_PASSWORD": "senha-longa-12345", "JWT_SECRET": "senha-longa"}, "x senha-longa-12345 y")
caso({"JWT_SECRET": "senha-longa", "ADMIN_PASSWORD": "senha-longa-12345"}, "x senha-longa y senha-longa-12345 z")
caso({"ADMIN_PASSWORD": "çãõ-sênha-🎉-12345"}, "unicode çãõ-sênha-🎉-12345 fim")
for entrada in [
    "Authorization: Bearer abc.DEF-123_xyz", "authorization: Basic dXNlcjpwYXNz", "AUTHORIZATION=tok_super_secreto",
    "{'Authorization': 'Bearer tok123456789'}", '{"Authorization": "Bearer tok123456789"}', "headers={'apikey': 'chave-da-evolution'}",
    "apikey: K3Y-valor-1", "APIKEY=K3Y-valor-2", '"apikey":"K3Y-valor-3"', "falhou com Bearer eyJhbGciOi.payload.sig, tentando de novo",
    "(b'authorization', b'Bearer abcdefghijkl')", "bearer   minusculo-123",
    "GET falhou; Authorization: Bearer abc123, status=401", "Authorization:", "apikey", "Bearer", "bearer ", "Authorization:   ",
    "/webhook/evolution/", "POST /webhook/evolution/inst-a/TOKEN-QUALQUER-123 HTTP/1.1",
    "url https://bot/webhook/evolution/inst-b/tokenzao?x=1 falhou", "/webhook/evolution/i/x",
    "msg de 5511912345678@s.whatsapp.net (+55 11 91234-5678): 'oi, tudo bem?' lid 123456789012@lid", "", "sem nada a trocar",
]:
    caso({}, entrada)

SAIDA["mascara"] = mascara
print(json.dumps(SAIDA, ensure_ascii=True, indent=1))
