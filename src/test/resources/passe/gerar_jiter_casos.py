r"""Gera src/test/resources/passe/jiter-casos.json (spec 09, D8) a partir do pydantic-core do .venv do Python.

Uso (na raiz do repo Java):
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/passe/gerar_jiter_casos.py > src/test/resources/passe/jiter-casos.json

Cada caso: nome, corpo (base64 dos bytes que chegam ao POST /api/auth/passe/trocar), status e resposta (HTTP, com o
limite de 4096 bytes) e modelo (a mesma resposta sem o limite, para o JsonDoJiter sozinho: o "number out of range" de
4300 digitos so aparece sem o limite). A logica e a de rotas.trocar_passe: PasseIn.model_validate_json; erro vira 422 no formato
do handler erro_de_validacao (loc com "body" na frente, msg, type; nunca o input); corpo sem erro de modelo chega a
conferir o passe, que aqui e sempre lixo, entao 401. Sem rede, sem banco, sem segredo.
"""
import base64, json, sys
from typing import Annotated

from pydantic import BaseModel, StringConstraints, ValidationError

LIMITE = 4096


class PasseIn(BaseModel):
    passe: Annotated[str, StringConstraints(min_length=1, max_length=LIMITE)]


def resposta(corpo: bytes, com_limite: bool = True):
    if com_limite and len(corpo) > LIMITE:
        return 422, {"detail": [{"loc": ["body"], "msg": "corpo grande demais", "type": "too_long"}]}
    try:
        PasseIn.model_validate_json(corpo)
    except ValidationError as erro:
        return 422, {"detail": [{"loc": ["body", *e.get("loc", ())], "msg": e.get("msg", ""), "type": e.get("type", "")}
                                for e in erro.errors()]}
    return 401, {"detail": "Passe inválido ou expirado"}


CASOS = {
    # D8
    "vazio": b"",
    "nao-e-json": b"nao e json",
    "virgula-sobrando": b'{"passe":"a",}',
    # os 20 de test_ca09_5_corpo_malformado_401_ou_422_nunca_500
    "t-vazio": b"",
    "t-nao-e-json": b"nao e json",
    "t-chave-aberta": b"{",
    "t-lista-vazia": b"[]",
    "t-lista-de-texto": b'["x"]',
    "t-null": b"null",
    "t-numero": b"123",
    "t-texto": b'"passe"',
    "t-objeto-vazio": b"{}",
    "t-passe-null": b'{"passe": null}',
    "t-passe-numero": b'{"passe": 123}',
    "t-passe-true": b'{"passe": true}',
    "t-passe-lista": b'{"passe": ["a.b.c"]}',
    "t-passe-objeto": b'{"passe": {"x": 1}}',
    "t-passe-vazio": b'{"passe": ""}',
    "t-outro-campo": b'{"senha": "senha-admin-teste"}',
    "t-bytes-invalidos": b"\xff\xfe\x00{",
    "t-surrogate-escapado": b'{"passe": "\\ud800"}',
    "t-nul-cru": b'{"passe": "\x00"}',
    "t-nul-escapado": b'{"passe": "\\u0000"}',
    # sonda: BOM, NUL, UTF-8 invalido, surrogates
    "bom": b'\xef\xbb\xbf{"passe":"a"}',
    "bom-sozinho": b"\xef\xbb\xbf",
    "nul-no-inicio": b'\x00{"passe":"a"}',
    "nul-no-fim": b'{"passe":"a"}\x00',
    "utf8-invalido-no-texto": b'{"passe":"\xff"}',
    "utf8-truncado": b'{"passe":"\xc3"}',
    "surrogate-cru": b'{"passe":"\xed\xa0\x80"}',
    "surrogate-alto-sozinho": b'{"passe":"\\ud800x"}',
    "surrogate-baixo-sozinho": b'{"passe":"\\udc00"}',
    "surrogate-par-valido": b'{"passe":"\\ud83d\\ude00"}',
    "surrogate-alto-e-alto": b'{"passe":"\\ud800\\ud800"}',
    "hex-truncado": b'{"passe":"\\u12"}',
    "hex-truncado-no-fim": b'{"passe":"\\u12',
    "hex-invalido": b'{"passe":"\\uzzzz"}',
    "escape-invalido": b'{"passe":"\\q"}',
    "escape-no-fim": b'{"passe":"\\',
    "escapes-validos": b'{"passe":"\\n\\t\\"\\\\\\/\\b\\f\\r"}',
    "controle-no-texto": b'{"passe":"a\x01b"}',
    "tab-no-texto": b'{"passe":"a\tb"}',
    "quebra-no-texto": b'{"passe":"a\nb"}',
    "del-no-texto": b'{"passe":"a\x7fb"}',
    # unicode valido
    "unicode-valido": '{"passe":"çãõ-مرحبا-😀"}'.encode(),
    "chave-unicode": '{"pass\u00e9":"a"}'.encode(),
    "chave-escapada": b'{"pass\\u0065":"a"}',
    # numeros
    "numero-negativo": b'{"passe":-1}',
    "numero-zero-a-esquerda": b'{"passe":01}',
    "numero-so-menos": b'{"passe":-}',
    "numero-ponto-final": b'{"passe":1.}',
    "numero-ponto-inicial": b'{"passe":.5}',
    "numero-expoente": b'{"passe":1e5}',
    "numero-expoente-vazio": b'{"passe":1e}',
    "numero-muito-grande": b'{"passe":1e400}',
        "numero-nan": b'{"passe":NaN}',
    "numero-infinity": b'{"passe":Infinity}',
    "numero-menos-infinity": b'{"passe":-Infinity}',
    "nan-fora-do-passe": b'{"passe":"a","x":NaN}',
    "numero-hexa": b'{"passe":0x10}',
    "numero-mais": b'{"passe":+1}',
    # literais
    "literal-truncado": b'{"passe":tru}',
    "literal-maiusculo": b'{"passe":True}',
    "literal-null-maiusculo": b'{"passe":NULL}',
    "literal-colado": b'{"passe":nullx}',
    # estrutura
    "chave-repetida": b'{"passe":"a","passe":1}',
    "chave-repetida-ao-contrario": b'{"passe":1,"passe":"a"}',
    "chave-repetida-vazia": b'{"passe":"a","passe":""}',
    "chave-sem-aspas": b'{passe:"a"}',
    "chave-aspas-simples": b"{'passe':'a'}",
    "chave-numero": b'{1:"a"}',
    "sem-dois-pontos": b'{"passe" "a"}',
    "dois-pontos-demais": b'{"passe"::"a"}',
    "sem-virgula": b'{"passe":"a" "x":1}',
    "virgula-no-inicio": b'{,"passe":"a"}',
    "virgula-sobrando-na-lista": b'{"passe":["a",]}',
    "lista-sem-virgula": b'{"passe":["a" "b"]}',
    "lista-aberta": b'{"passe":["a"',
    "objeto-aberto": b'{"passe":"a"',
    "objeto-aberto-com-virgula": b'{"passe":"a",',
    "objeto-aberto-sem-valor": b'{"passe":',
    "objeto-aberto-sem-dois-pontos": b'{"passe"',
    "objeto-aberto-sem-chave": b"{",
    "texto-aberto": b'{"passe":"a',
    "chave-aberta": b'{"pas',
    "lixo-no-fim": b'{"passe":"a"} x',
    "dois-objetos": b'{"passe":"a"}{"passe":"a"}',
    "feche-sobrando": b'{"passe":"a"}}',
    "fecha-lista-sem-abrir": b"]",
    "so-virgula": b",",
    "so-dois-pontos": b":",
    # espaco e quebra de linha
    "espaco-em-volta": b'  {"passe":"a"}  ',
    "quebra-de-linha-no-fim": b'{"passe":"a"}\n',
    "quebra-no-meio": b'{\n"passe"\n:\n"a"\n}',
    "crlf": b'{\r\n"passe":"a"\r\n}',
    "tab-em-volta": b'\t{"passe":"a"}\t',
    "so-espacos": b"   ",
    "so-quebra": b"\n",
    "quebra-e-lixo-na-linha-3": b'{\n"passe":\n x}',
    "espaco-unicode": b'\xc2\xa0{"passe":"a"}',
    "form-feed": b'\x0c{"passe":"a"}',
    "vt": b'\x0b{"passe":"a"}',
    # aninhamento
    "aninhamento-199": b'{"passe":' + b"[" * 198 + b"]" * 198 + b"}",
    "aninhamento-200": b'{"passe":' + b"[" * 199 + b"]" * 199 + b"}",
    "aninhamento-201": b'{"passe":' + b"[" * 200 + b"]" * 200 + b"}",
    "aninhamento-900": b'{"passe":' + b"[" * 899 + b"]" * 899 + b"}",
    "aninhamento-sem-fechar": b"[" * 300,
    "aninhamento-de-objetos": b'{"a":' * 150 + b"1" + b"}" * 150,
    "aninhamento-de-objetos-250": b'{"a":' * 250 + b"1" + b"}" * 250,
    # modelo
    "passe-texto-ok": b'{"passe":"a.b.c"}',
    "passe-e-campo-extra": b'{"passe":"a","senha":"x","admin":true}',
    "passe-lista-vazia": b'{"passe":[]}',
    "passe-falso": b'{"passe":false}',
    "passe-float": b'{"passe":1.5}',
    "passe-so-espaco": b'{"passe":" "}',
    "passe-com-escapes": b'{"passe":"a\\u0000b"}',
    "raiz-numero-negativo": b"-1",
    "raiz-true": b"true",
    "raiz-lista-de-objetos": b'[{"passe":"a"}]',
    "raiz-string-vazia": b'""',
    "raiz-nan": b"NaN",
    "raiz-infinity": b"Infinity",
    # limites do corpo
    "corpo-4096": b'{"passe":"' + b"a" * (4096 - 12) + b'"}',
    "corpo-4097": b'{"passe":"' + b"a" * (4097 - 12) + b'"}',
    "espaco-depois-da-virgula": b'{"passe": "a",}',
    "colchetes-199": b'{"passe":' + b"[" * 199 + b"]" * 199 + b"}",
    "colchetes-201": b'{"passe":' + b"[" * 201 + b"]" * 201 + b"}",
    "colchetes-202": b'{"passe":' + b"[" * 202 + b"]" * 202 + b"}",
    "puro-colchetes-199": b"[" * 199 + b"]" * 199,
    "puro-colchetes-200": b"[" * 200 + b"]" * 200,
    "puro-colchetes-201": b"[" * 201 + b"]" * 201,
    "puro-colchetes-202": b"[" * 202 + b"]" * 202,
    "numero-4300-digitos-sozinho": b'{"passe":' + b"9" * 4300 + b"}",
    "numero-4301-digitos-sozinho": b'{"passe":' + b"9" * 4301 + b"}",
    "numero-negativo-4301-digitos": b'{"passe":-' + b"9" * 4301 + b"}",
    "decimal-4301-digitos": b'{"passe":1.' + b"9" * 4301 + b"}",
    "passe-4096-caracteres": b'{"passe":"' + b"a" * 4096 + b'"}',
}


def principal():
    saida = []
    for nome, corpo in CASOS.items():
        status, corpo_resp = resposta(corpo)
        m_status, m_resp = resposta(corpo, com_limite=False)
        saida.append({"nome": nome, "corpo": base64.b64encode(corpo).decode(), "status": status,
                      "resposta": corpo_resp, "modelo": {"status": m_status, "resposta": m_resp}})
    json.dump(saida, sys.stdout, ensure_ascii=False, indent=0)
    sys.stdout.write("\n")


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    principal()
