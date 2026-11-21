r"""Gera os valores fixados dos testes da spec 13a (ler_url, ler_config, mascara, Base64 estrito, cifra, envelope) rodando o Python 3.13 do repo Assistente.

Uso (na raiz do repo Java), com o Python da main do repo Assistente extraida (git archive) numa pasta qualquer:
  python -I src/test/resources/python/gerar_oraculo_13a.py --raiz-python C:\Temp\par13\python > src/test/resources/atendimento/oraculo-13a.json
A raiz tambem pode vir da variavel ASSISTENTE_PY_RAIZ. Sem relogio, sem rede, sem banco real (MEMORIA_DB temporario), tudo sintetico: as
entradas fixam os valores (nada de "agora" nem de aleatorio sem semente).
"""
import argparse, base64, json, os, random, sys, tempfile

_p = argparse.ArgumentParser()
_p.add_argument("--raiz-python", default=os.environ.get("ASSISTENTE_PY_RAIZ"))
RAIZ = _p.parse_args().raiz_python
if not RAIZ:
    raise SystemExit("informe --raiz-python ou ASSISTENTE_PY_RAIZ")
os.environ["MEMORIA_DB"] = os.path.join(tempfile.mkdtemp(prefix="oraculo13a-"), "oraculo.sqlite")
for chave, valor in {"MEU_NUMERO": "5500000000001", "EVOLUTION_URL": "http://127.0.0.1:1", "EVOLUTION_KEY": "x",
                     "EVOLUTION_INSTANCE": "atend-teste", "PERFIL": "ATENDIMENTO", "ADMIN_PASSWORD": "senha-sintetica",
                     "JWT_SECRET": "segredo-jwt-sintetico-com-mais-de-32-caracteres", "BOT_LID": "",
                     "WEBHOOK_SECRET": "segredo-webhook-sintetico-com-mais-de-32-bytes"}.items():
    os.environ[chave] = valor
for var in list(os.environ):
    if var.startswith("ATENDIMENTO_") or var == "ANTHROPIC_API_KEY" or var == "BOT_URL_INTERNA":
        os.environ.pop(var, None)
sys.path.insert(0, RAIZ)

from modulos.atendimento import endpoint, gateway  # noqa: E402

MARCA = "SEGREDOMARCADO"
CHAVE_OK = base64.b64encode(bytes(range(32))).decode()
SAIDA = {}


def tentar(f, *a):
    try:
        return {"ok": f(*a)}
    except Exception as e:  # noqa: BLE001
        return {"erro": str(e), "tipo": type(e).__name__}


# --- ler_url (CA13.1) ---
URLS = ["", "   ", None, "https://ia.empresa.invalid", "http://ia.empresa.invalid/base/", "https://ia.empresa.invalid/base///",
        " https://ia.empresa.invalid/v2 ", "ftp://x.invalid", "ia.empresa.invalid", "https://", "https:///x", "HTTPS://IA.EMPRESA.INVALID/Base",
        "http://127.0.0.1:8080/base", "http://10.0.0.5/base", "http://localhost:9/x", "https://ia.invalid:99999/x", "https://ia.invalid:abc/x",
        "https://ia.invalid:0/x", "https://usuario:senha@ia.invalid/base", "https://usuario:%40senha%2F%3F%23@ia.invalid/base/",
        "https://us%40er:p%40ss@ia.invalid", "https://u:s@ia.invalid/a@b", "https://u@s@ia.invalid/base", "https://u:s@x@ia.invalid",
        "https://ia.invalid/base?", "https://ia.invalid/base#", "https://ia.invalid/base?k=v", "https://ia.invalid/base#frag",
        "https://u:s?x@ia.invalid/base", "https://u:s#x@ia.invalid/base", "https://u:s/x@ia.invalid/base", "https://ia.invalid?x=1",
        "https://ia.invalid/ba se", "https://[::1]:8443/base", "https://[::1/base", "https://ia.invalid/%E2%82%AC",
        "https://ia.invalid:65535/x", "https://ia.invalid:65536/x", "https://:senha@ia.invalid/x", "https://usuario:@ia.invalid/x",
        f"https://u:{MARCA}@ia.invalid/x?a=1", f"https://ia.invalid/{MARCA}?q", f"https://ia.invalid:99999/{MARCA}", "https://ia.invalid/\u00e1gua",
        "https://ia.invalid\u00e1/x", "  \t ", "http:/ia.invalid", "https://ia.invalid/base/\n", "https://ia.invalid/a\tb"]
SAIDA["ler_url"] = [[u, tentar(endpoint.ler_url, u)] for u in URLS]

# --- host e segredos da URL (CA13.21) ---
def _segredos(url, auth):
    endpoint.URL, endpoint.AUTH_VALOR = url, auth
    return endpoint._segredos()

URLS_SEG = ["", "https://usuario:senha@ia.invalid/base", "https://us%C3%A9r:p%40ss%2Fx@ia.invalid", "https://so@ia.invalid", "https://:so@ia.invalid",
            "https://u:ab@ia.invalid", "https://ia.invalid/base", "https://u:%ff%fe@ia.invalid", "http://127.0.0.1:19302/base", "https://[::1]:8443/x",
            "https://u:p:q@ia.invalid"]
SAIDA["segredos_url"] = []
for url in URLS_SEG:
    for auth in ("", "tok-sintetico-1234", "abc"):
        endpoint.URL, endpoint.AUTH_VALOR = url, auth
        SAIDA["segredos_url"].append({"url": url, "auth": auth, "host": endpoint.host(), "segredos": endpoint._segredos()})
endpoint.URL, endpoint.AUTH_VALOR = "", ""

# --- mascara (D12) ---
rnd = random.Random(13)
ALFABETO = "ab Cd\u00e9\u00f1\u20ac\U0001F600-_[]"
SEGREDOS = ["abc", "abcd", "tok-sintetico-1234", "SEGREDOMARCADO", "x", "ab", "\u00e9\u00f1\u20ac\U0001F600ab", "aaaa", "abababab", "a-b-c-d", "[credencial]",
            "\U0001F600\U0001F600\U0001F600\U0001F600\U0001F600"]
TEXTOS = ["", "sem nada", "abc", "xabcx", "abcd", "xabcdx", "abcabc", "Vou te atender", "tok-sintetico-1234", "o tok-sintetico no meio",
          "tok- sint etic o-1234", "ico-12 e tok-s e 1234", "SEGREDOMARCADO e SEGREDO e MARCADO e MARCADOX", "aaaaaaaa", "aaa", "ab ab abab ababab",
          "\u00e9\u00f1\u20ac\U0001F600 e \U0001F600ab e \u20ac\U0001F600ab!", "abcdabcd abc d abcd", "a-b-c-d a-b-c a-b a-b-c-d-e", "[credencial] [cred] cred",
          "x" * 50 + "abcd" + "y" * 50, "\ud83d solto abcd \ude00"]
casos = [[t, s, endpoint._mascarar(t, s)] for s in SEGREDOS for t in TEXTOS]
for _ in range(400):
    s = "".join(rnd.choice(ALFABETO) for _ in range(rnd.randint(1, 9)))
    t = "".join(rnd.choice(ALFABETO) for _ in range(rnd.randint(0, 30)))
    casos.append([t, s, endpoint._mascarar(t, s)])
SAIDA["mascara"] = casos
SAIDA["sem_segredo_endpoint"] = []
for url, auth, texto in [("https://usuario:senha@ia.invalid/b", "tok-sintetico-1234", "eco usuario:senha e dXN1YXJpbzpzZW5oYQ== e tok-sint e sen e usuario"),
                         ("", "tok-sintetico-1234", "Vou te atender com tok-sintetico-1234 e sintetico-12"),
                         ("https://ab:cd@ia.invalid", "abc", "ab cd abc ab:cd YWI6Y2Q=")]:
    endpoint.URL, endpoint.AUTH_VALOR = url, auth
    SAIDA["sem_segredo_endpoint"].append({"url": url, "auth": auth, "texto": texto, "saida": endpoint.sem_segredo(texto)})
endpoint.URL, endpoint.AUTH_VALOR = "", ""

# --- ler_config (CA13.2) ---
def com(**mudar):
    amb = {"ATENDIMENTO_LLM_MODO": "gateway", "ATENDIMENTO_GATEWAY_URL": "https://gw.empresa.invalid/base",
           "ATENDIMENTO_GATEWAY_CLIENT_ID": f"{MARCA}-id", "ATENDIMENTO_GATEWAY_CLIENT_SECRET": f"{MARCA}-secret",
           "ATENDIMENTO_GATEWAY_CHAVE": CHAVE_OK, "ATENDIMENTO_GATEWAY_RETORNO_TOKEN": f"{MARCA}_{'x' * 30}",
           "ATENDIMENTO_URL_PUBLICA": "https://atendimento.exemplo.invalid", "WEBHOOK_SECRET": "w" * 40}
    for k, v in mudar.items():
        if v is None:
            amb.pop(k, None)
        else:
            amb[k] = v
    return amb

INV = {
    "modo_invalido": com(ATENDIMENTO_LLM_MODO=f"assincrono{MARCA}"), "gateway_com_nuvem": com(ATENDIMENTO_PROVEDOR="nuvem"),
    "gateway_com_url_v1": com(ATENDIMENTO_LLM_URL=f"https://{MARCA}.invalid"), "gateway_com_auth_v1": com(ATENDIMENTO_LLM_AUTH_VALOR=MARCA),
    **{f"falta_{n}": com(**{n: None}) for n in gateway.OBRIGATORIAS}, **{f"vazia_{n}": com(**{n: "  "}) for n in gateway.OBRIGATORIAS},
    "sincrono_com_gateway_url": {"ATENDIMENTO_GATEWAY_URL": f"https://{MARCA}.invalid"},
    "sincrono_com_client_secret": {"ATENDIMENTO_LLM_MODO": "sincrono", "ATENDIMENTO_GATEWAY_CLIENT_SECRET": MARCA},
    "sincrono_modo_vazio_com_gateway": {"ATENDIMENTO_LLM_MODO": "", "ATENDIMENTO_GATEWAY_CHAVE": MARCA, "ATENDIMENTO_GATEWAY_CLIENT_ID": MARCA,
                                        "ATENDIMENTO_GATEWAY_NOME_QUALQUER": MARCA},
    "url_http": com(ATENDIMENTO_GATEWAY_URL=f"http://gw.invalid/{MARCA}"), "url_sem_host": com(ATENDIMENTO_GATEWAY_URL=f"https:///{MARCA}"),
    "url_com_credencial": com(ATENDIMENTO_GATEWAY_URL=f"https://usuario:{MARCA}@gw.invalid/base"),
    "url_com_query": com(ATENDIMENTO_GATEWAY_URL=f"https://gw.invalid/base?k={MARCA}"),
    "url_com_fragmento": com(ATENDIMENTO_GATEWAY_URL=f"https://gw.invalid/base#{MARCA}"),
    "url_porta_invalida": com(ATENDIMENTO_GATEWAY_URL=f"https://gw.invalid:99999/{MARCA}"),
    "url_com_espaco": com(ATENDIMENTO_GATEWAY_URL=f"https://gw.invalid/a b{MARCA}"),
    "url_com_controle": com(ATENDIMENTO_GATEWAY_URL=f"https://gw.invalid/a\x07b{MARCA}"),
    "chave_nao_base64": com(ATENDIMENTO_GATEWAY_CHAVE=f"{MARCA}!!"),
    "chave_31_bytes": com(ATENDIMENTO_GATEWAY_CHAVE=base64.b64encode(b"\x01" * 31).decode()),
    "chave_33_bytes": com(ATENDIMENTO_GATEWAY_CHAVE=base64.b64encode(b"\x01" * 33).decode()),
    "chave_urlsafe": com(ATENDIMENTO_GATEWAY_CHAVE=base64.urlsafe_b64encode(b"\xfb" * 32).decode()),
    "token_curto": com(ATENDIMENTO_GATEWAY_RETORNO_TOKEN=f"{MARCA}x"),
    "token_caractere": com(ATENDIMENTO_GATEWAY_RETORNO_TOKEN=f"{MARCA}/{'x' * 40}"),
    "token_igual_webhook": com(ATENDIMENTO_GATEWAY_RETORNO_TOKEN=f"{MARCA}{'w' * 30}", WEBHOOK_SECRET=f"{MARCA}{'w' * 30}"),
    "token_igual_secret": com(ATENDIMENTO_GATEWAY_RETORNO_TOKEN=f"{MARCA}{'s' * 30}", ATENDIMENTO_GATEWAY_CLIENT_SECRET=f"{MARCA}{'s' * 30}"),
    "publica_com_caminho": com(ATENDIMENTO_URL_PUBLICA=f"https://atendimento.invalid/{MARCA}"),
    "publica_http": com(ATENDIMENTO_URL_PUBLICA=f"http://{MARCA}.invalid"),
}
def resumo(c):
    return {"modo": c.modo, "url": c.url, "client_id": c.client_id, "client_secret": c.client_secret, "chave_hex": c.chave.hex(), "retorno_token": c.retorno_token,
            "url_publica": c.url_publica}
SAIDA["ler_config_invalidas"] = {n: {"ambiente": a, **tentar(gateway.ler_config, a)} for n, a in INV.items()}
VAL = {"barras": com(ATENDIMENTO_GATEWAY_URL="https://gw.empresa.invalid/base/", ATENDIMENTO_URL_PUBLICA="https://atendimento.exemplo.invalid/"),
       "vazio": {}, "sincrono_com_espacos": {"ATENDIMENTO_LLM_MODO": " sincrono "}, "sincrono_com_url_v1": {"ATENDIMENTO_LLM_URL": "https://ia.invalid"},
       "gateway_modo_com_espacos": com(ATENDIMENTO_LLM_MODO=" gateway "), "sincrono_gateway_so_espaco": {"ATENDIMENTO_GATEWAY_CHAVE": "   "}}
SAIDA["ler_config_validas"] = {n: {"ambiente": a, **({"ok": resumo(r["ok"])} if "ok" in (r := tentar(gateway.ler_config, a)) else r)} for n, a in VAL.items()}

# --- Base64 estrito e recusas da cifra (CA13.8) ---
chave = bytes(range(32))
bom = gateway.cifrar({"a": 1, "b": "\u00e1"}, chave)
def _decifrar(s):
    return tentar(gateway.decifrar, s, chave)
ESTRITO = ["AAAA", "AAA=", "AA==", "A===", "AAAAA", "AAAAAA", "AAAAAAA", "AAAAAAAA", "AA", "AAA", "====", "AA==AA==", "AAAA AAAA", "AAAA\nAAAA", " AAAA",
           "AAAA ", "AAAA\r\n", "AA-_", "AA+/", "AAA\u00e1", "\u00e9\u00e9\u00e9\u00e9", "", "A", "=", "AA=A", "AAA=AAAA", "@@@n\u00e3o \u00e9 base64@@@", "AAAA====",
           base64.b64encode(b"\x00" * 27).decode(), base64.b64encode(b"\x00" * 28).decode(), base64.b64encode(b"\x00" * 100).decode(),
           base64.urlsafe_b64encode(b"\xfb\xff" * 20).decode(), base64.b64encode(b"\xfb\xff" * 20).decode(), bom, bom.rstrip("="), bom + "=", bom + "==", bom[:-4] + "!!!!",
           "\n" + bom, bom + "\n", bom[:10] + " " + bom[10:], bom.replace("+", "-").replace("/", "_")]
SAIDA["base64_estrito"] = [[s, _decifrar(s)] for s in ESTRITO]
SAIDA["base64_estrito"].append([None, _decifrar(None)])

# --- vetor do contrato e claro (CA13.8) ---
VETOR_CHAVE = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="
VETOR_PAYLOAD = ("AAECAwQFBgcICQoLPCC/f5WApnLpLrWxk9lIXbPmtwTAVm9MCFfIsS1ZMJ85IJ7MgvEiqESUT924txgI33tMrzezzale8E90UYfX1NJZ"
                 "vh++oUoOPniIHZvuep1LqPNAMy0FIby535MxsZvw+0mQP9HxgBw4RV2rBhaajA==")
SAIDA["vetor"] = {"chave": VETOR_CHAVE, "payload": VETOR_PAYLOAD,
                  "claro": gateway.decifrar(VETOR_PAYLOAD, base64.b64decode(VETOR_CHAVE))}
SAIDA["claros"] = [[d, json.dumps(d, ensure_ascii=False, separators=(",", ":"))] for d in (
    {"idPedido": "x", "texto": "a\u00e7\u00e3o \U0001F600 \n ok", "n": [1, 2.5, None, True], "v": {"k": ""}}, {}, {"a": "\u2028\u0000\"\\/"},
    {"b": 1, "a": 2, "c": {"z": 1, "y": 2}})]

# --- envelope (CA13.9) ---
def pedido_v1(**mud):
    p = {"versao": 1, "pedido_id": "00000000-0000-4000-8000-000000000009", "modo": "real", "enviado_em": "2026-10-16T14:30:00-03:00",
         "conversa": {"id": "c-77", "canal": "whatsapp"}, "atendente": {"numero_id": "n-1", "nome": "Jo\u00e3o", "telefone": "554291111000"},
         "cliente": {"telefone": "554299990001", "nome_whatsapp": "Maria"}, "contexto": {"dentro_do_horario": True, "fuso": "America/Sao_Paulo"},
         "mensagens": [{"id": "m-1", "autor": "cliente", "tipo": "texto", "texto": "Bom dia", "enviada_em": "2026-10-16T14:20:00-03:00"},
                       {"id": "m-2", "autor": "assistente", "tipo": "texto", "texto": "Ol\u00e1!", "enviada_em": "2026-10-16T14:21:00-03:00"},
                       {"id": "m-3", "autor": "atendente", "tipo": "texto", "texto": "Sou o Z\u00e9", "enviada_em": "2026-10-16T14:22:00-03:00"},
                       {"id": "m-4", "autor": "cliente", "tipo": "texto", "texto": "quero o pedido", "enviada_em": "2026-10-16T14:23:00-03:00"},
                       {"id": "m-5", "autor": "cliente", "tipo": "audio", "texto": "", "enviada_em": "2026-10-16T14:24:00-03:00"},
                       {"id": "m-6", "autor": "cliente", "tipo": "texto", "texto": "\U0001F600 acentua\u00e7\u00e3o", "enviada_em": "2026-10-16T14:25:00-03:00"}],
         "novas_a_partir_de": "m-4"}
    for k, v in mud.items():
        if v is None:
            p.pop(k, None)
        else:
            p[k] = v
    return p
ENV = {"completo": pedido_v1(), "sem_telefone_atendente": pedido_v1(atendente={"numero_id": "n-1", "nome": "Jo\u00e3o"}),
       "sem_nome_atendente": pedido_v1(atendente={"numero_id": "n-1", "telefone": "554291111000"}),
       "sem_nome_cliente": pedido_v1(cliente={"telefone": "5542999990001"}),
       "novas_desconhecida": pedido_v1(novas_a_partir_de="m-99"), "novas_a_primeira": pedido_v1(novas_a_partir_de="m-1"),
       "telefones_12": pedido_v1(cliente={"telefone": "554299990001", "nome_whatsapp": "M"}, atendente={"nome": "x", "telefone": "554299998888"}),
       "fora_do_horario": pedido_v1(contexto={"dentro_do_horario": False, "fuso": "America/Sao_Paulo"}),
       "sombra": pedido_v1(modo="sombra")}
SAIDA["envelope"] = [{"nome": n, "pedido": p, "envelope": gateway.montar_envelope(p)} for n, p in ENV.items()]

# --- corpo do pedido v1 (CA13.3, D11): json.dumps(pedido, ensure_ascii=False) com os separadores padrao ", " e ": " ---
PEDIDOS_V1 = [pedido_v1(), pedido_v1(modo="sombra"),
              pedido_v1(cliente={"telefone": "5542999990001", "nome_whatsapp": "Mar\u00eda \U0001F600 \u2028 \"aspas\" \\ / \t"}),
              {"pedido_id": "x", "n": [1, 2.5, None, True, False, 1e22, 0.1, -0.0, 10**20], "vazio": {}, "lista": [],
               "texto": "\u00e1\u00e9\u00ed\u00f3\u00fa \u20ac \U0001F600", "controle": "\u0000\u001f\u007f\u0080",
               "chave com espaco": {"b": 1, "a": 2}}]
SAIDA["corpo_v1"] = [[p, json.dumps(p, ensure_ascii=False)] for p in PEDIDOS_V1]

print(json.dumps(SAIDA, ensure_ascii=True, indent=1))
