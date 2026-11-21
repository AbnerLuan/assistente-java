r"""Gera os valores fixados dos testes da spec 04 a partir do Python (funcoes puras, sem banco, sem rede).

Uso (na raiz do repo Java):
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures.py catalogo > src/test/resources/catalogo-python.json
  C:\Git\pessoal\assistente-py\.venv\Scripts\python.exe -I src/test/resources/python/gerar_fixtures.py hashes

`db` e `perfil` entram como stubs: o permissoes.py so os usa dentro de funcoes que o catalogo nao chama.
"""
import base64, hashlib, importlib.util, json, sys, types

RAIZ = r"C:\Git\pessoal\assistente-py"


def carregar_permissoes():
    perfil = types.ModuleType("perfil")
    perfil.PESSOAL, perfil.ATENDIMENTO, perfil.PERFIL = "PESSOAL", "ATENDIMENTO", "PESSOAL"
    perfil.atendimento = lambda: False
    sys.modules["perfil"] = perfil
    sys.modules["db"] = types.ModuleType("db")
    spec = importlib.util.spec_from_file_location("permissoes", RAIZ + r"\permissoes.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def catalogo():
    p = carregar_permissoes()
    pares = lambda xs: sorted([list(x) for x in xs])
    saida = {
        "funcoes": [
            {"funcao": nome, "rotulo": f.rotulo, "perfis": list(f.perfis), "ver": [list(x) for x in f.ver],
             "editar": [list(x) for x in f.editar], "modulo": f.modulo,
             "rotulo_por_perfil": {k: v for k, v in f.rotulo_por_perfil}, "niveis": list(f.niveis)}
            for nome, f in p.CATALOGO.items()
        ],
        "livres": pares(p.LIVRES),
        "so_master": pares(p.SO_MASTER),
        "so_master_no_atendimento": pares(p.SO_MASTER_NO_ATENDIMENTO),
        "durante_troca_de_senha": pares(p.DURANTE_TROCA_DE_SENHA),
        "sem_sessao": pares(p.SEM_SESSAO),
        "catalogo_do_perfil": {
            nome_perfil: [{"funcao": n, "rotulo": p.CATALOGO[n].rotulo_no(nome_perfil), "niveis": list(p.CATALOGO[n].niveis)}
                          for n in p.funcoes_do_perfil(nome_perfil)]
            for nome_perfil in ("PESSOAL", "ATENDIMENTO")
        },
        "do_master": {
            nome_perfil: {n: p.nivel_maximo(n) for n in p.funcoes_do_perfil(nome_perfil)}
            for nome_perfil in ("PESSOAL", "ATENDIMENTO")
        },
    }
    sys.stdout.reconfigure(encoding="utf-8"); print(json.dumps(saida, ensure_ascii=False, indent=1, sort_keys=False))


def scrypt(senha, salt, n=2**14, r=8, p=1, tam=32):
    return hashlib.scrypt(senha.encode("utf-8", "surrogatepass"), salt=salt, n=n, r=r, p=p,
                          maxmem=128 * r * (n + p + 2) + 1024 * 1024, dklen=tam)


def hashes():
    casos = {
        "senha-sintetica-1": bytes(range(1, 17)),
        "Çãõ-😀-senha-sintética": bytes(range(101, 117)),
        "x" * 128: bytes(range(201, 217)),
        "": bytes(range(16)),
        "y" * 129: bytes(range(51, 67)),
        "x" * 127 + "😀": bytes(range(71, 87)),
    }
    for senha, salt in casos.items():
        h = scrypt(senha, salt)
        print(json.dumps({"senha": senha, "hash": "scrypt$16384$8$1$%s$%s" % (
            base64.b64encode(salt).decode(), base64.b64encode(h).decode())}, ensure_ascii=True))


def variantes():
    """Hashes validos do Python com parametros diferentes dos padroes (os parametros vao dentro do hash)."""
    salt = bytes(range(31, 47))
    for n, r, p, tam in ((1024, 8, 1, 32), (2**14, 1, 2, 32), (2**14, 8, 1, 16), (2**14, 8, 1, 64), (2, 1, 1, 32)):
        h = scrypt("senha-sintetica-1", salt, n, r, p, tam)
        print(json.dumps({"n": n, "r": r, "p": p, "tam": tam, "hash": "scrypt$%d$%d$%d$%s$%s" % (
            n, r, p, base64.b64encode(salt).decode(), base64.b64encode(h).decode())}))


if __name__ == "__main__":
    {"catalogo": catalogo, "hashes": hashes, "variantes": variantes}[sys.argv[1]]()
