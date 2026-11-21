"""Testes de scripts/ci_conferir.py com a API do GitHub simulada (so stdlib: unittest).

Origem: porte de tests/ci/test_spec36_conferir.py (spec 36, D2) do repo Python (origin/main), de pytest para
unittest. Spec 18a (D3), CA18.64. Todos os casos e asserções do original foram mantidos; cada parametrize
virou um loop com subTest.
"""
import contextlib
import hashlib
import importlib.util
import io
import json
import os
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest import mock

_CAMINHO = Path(__file__).resolve().parents[1] / "ci_conferir.py"
_spec = importlib.util.spec_from_file_location("ci_conferir", _CAMINHO)
cc = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(cc)

REPO = "example/repo"
SHA = "a" * 40
HEAD = "b" * 40
BASE = "c" * 40
TOKEN = "tok_falso_123"
NUM = 7


def pr(**kw):
    d = {"number": NUM, "merged_at": "2026-11-01T10:00:00Z", "merge_commit_sha": SHA,
         "base": {"ref": "main"}, "head": {"sha": HEAD}}
    d.update(kw)
    return d


def check(nome="pronto", conclusao="success", status="completed", prs=None, inicio="2026-11-01T10:00:00Z",
          fim="2026-11-01T10:10:00Z", id_=1):
    return {"name": nome, "conclusion": conclusao, "status": status, "id": id_,
            "started_at": inicio, "completed_at": fim,
            "pull_requests": [{"number": NUM}] if prs is None else prs,
            "app": {"slug": "github-actions"}}


def rota(qual):
    return {
        "pulls": f"/repos/{REPO}/commits/{SHA}/pulls",
        "runs": f"/repos/{REPO}/commits/{HEAD}/check-runs?check_name=pronto",
        "commit": f"/repos/{REPO}/commits/{SHA}",
        "compare": f"/repos/{REPO}/compare/{BASE}...{HEAD}",
    }[qual]


class Api:
    """Cliente falso: mapeia caminho -> resposta (ou exceção a levantar)."""

    def __init__(self, prs=None, runs=None, pais=None, status="ahead", troca=None):
        self.rotas = {
            rota("pulls"): [pr()] if prs is None else prs,
            rota("runs"): {"check_runs": [check()] if runs is None else runs},
            rota("commit"): {"parents": [{"sha": BASE}, {"sha": HEAD}] if pais is None else pais},
            rota("compare"): {"status": status},
        }
        self.rotas.update(troca or {})

    def __call__(self, caminho):
        r = self.rotas[caminho]
        if isinstance(r, BaseException):
            raise r
        return r


class ApiQualquer:
    def __init__(self, resposta):
        self.resposta = resposta

    def __call__(self, caminho):
        return self.resposta


class RespFalsa:
    def __init__(self, corpo):
        self.corpo = corpo if isinstance(corpo, bytes) else json.dumps(corpo).encode()

    def read(self):
        return self.corpo

    def __enter__(self):
        return self

    def __exit__(self, *a):
        return False


def _http(code):
    return urllib.error.HTTPError("https://api.github.com/x", code, "erro", {}, io.BytesIO(b"{}"))


ERROS = [_http(403), _http(404), _http(500), _http(401), urllib.error.URLError("sem rede"),
         TimeoutError("timeout"), OSError("falha"), cc.ErroConferencia("falha"),
         ValueError("json"), RuntimeError("inesperado"), KeyError("k")]
IDS_ERROS = [f"{type(e).__name__}{getattr(e, 'code', '')}" for e in ERROS]


class ConferirBase(unittest.TestCase):
    def ok(self, api, repo=REPO, sha=SHA):
        return cc.conferir(repo, sha, api)[0]


class TestConferir(ConferirBase):
    # ---------- caminho feliz ----------

    def test_ca36_4_pr_verde_e_atualizado_testado(self):
        for status in ["ahead", "identical"]:
            with self.subTest(status=status):
                ok, motivo = cc.conferir(REPO, SHA, Api(status=status))
                assert ok is True and motivo

    # ---------- check pronto ----------

    def test_ca36_5_check_pronto_nao_verde(self):
        for conclusao in ["failure", "cancelled", "skipped", "neutral", "timed_out", None, "", "SUCCESS"]:
            with self.subTest(conclusao=conclusao):
                assert self.ok(Api(runs=[check(conclusao=conclusao)])) is False

    def test_ca36_5_check_pronto_em_andamento_sem_conclusao(self):
        runs = [check(conclusao=None, status="in_progress")]
        assert self.ok(Api(runs=runs)) is False

    def test_ca36_5_check_pronto_ausente(self):
        assert self.ok(Api(runs=[])) is False

    def test_ca36_5_check_com_nome_parecido_nao_vale(self):
        for nome in ["backend", "pronto-2", "Pronto", " pronto", "pronto ", "prontos", "x-pronto", ""]:
            with self.subTest(nome=nome):
                assert self.ok(Api(runs=[check(nome=nome)])) is False

    def test_ca36_5_varios_checks_so_outros_verdes(self):
        runs = [check("backend"), check("painel"), check("imagem"), check("pronto", "failure")]
        assert self.ok(Api(runs=runs)) is False

    def test_ca36_4_varios_checks_pronto_entre_outros_verde(self):
        runs = [check("backend", "failure"), check("pronto-x", "failure"), check("pronto", "success")]
        assert self.ok(Api(runs=runs)) is True

    def test_ca36_5_check_success_mas_status_nao_completed(self):
        for status in ["in_progress", "queued", "", None, "COMPLETED"]:
            with self.subTest(status=status):
                assert self.ok(Api(runs=[check(status=status)])) is False

    # ---------- pronto mais recente ----------

    def test_ca36_5_mais_recente_vermelho_com_antigo_verde(self):
        runs = [check(inicio="2026-11-01T09:00:00Z", id_=1),
                check(conclusao="failure", inicio="2026-11-01T11:00:00Z", id_=2)]
        assert self.ok(Api(runs=runs)) is False
        assert self.ok(Api(runs=runs[::-1])) is False

    def test_ca36_4_mais_recente_verde_com_antigo_vermelho(self):
        runs = [check(conclusao="failure", inicio="2026-11-01T09:00:00Z", id_=1),
                check(inicio="2026-11-01T11:00:00Z", id_=2)]
        assert self.ok(Api(runs=runs)) is True
        assert self.ok(Api(runs=runs[::-1])) is True

    def test_ca36_5_mais_recente_em_andamento_com_antigo_verde(self):
        runs = [check(inicio="2026-11-01T09:00:00Z", id_=1),
                check(conclusao=None, status="in_progress", inicio="2026-11-01T11:00:00Z", fim=None, id_=2)]
        assert self.ok(Api(runs=runs)) is False
        assert self.ok(Api(runs=runs[::-1])) is False

    def test_ca36_5_empate_de_datas_desempata_por_id(self):
        verde_antigo = check(id_=1)
        vermelho_novo = check(conclusao="failure", id_=2)
        assert self.ok(Api(runs=[verde_antigo, vermelho_novo])) is False
        assert self.ok(Api(runs=[vermelho_novo, verde_antigo])) is False
        assert self.ok(Api(runs=[vermelho_novo, check(id_=3)])) is True

    def test_ca36_5_empate_de_inicio_desempata_por_completed_at(self):
        a = check(conclusao="failure", fim="2026-11-01T10:20:00Z", id_=1)
        b = check(fim="2026-11-01T10:05:00Z", id_=2)
        assert self.ok(Api(runs=[a, b])) is False

    def test_ca36_5_vermelho_com_started_at_invalido_nao_e_ignorado(self):
        # Um vermelho sem data confiavel nao pode perder para um verde antigo (aceitaria deploy sem teste).
        for inicio in [None, "", "lixo", 12345]:
            with self.subTest(inicio=inicio):
                runs = [check(inicio="2026-01-01T00:00:00Z", id_=1),
                        check(conclusao="failure", inicio=inicio, id_=2)]
                assert self.ok(Api(runs=runs)) is False

    def test_ca36_5_started_at_invalido_em_check_unico_nao_estoura(self):
        for inicio in [None, "", "lixo", 12345]:
            with self.subTest(inicio=inicio):
                ok, _ = cc.conferir(REPO, SHA, Api(runs=[check(inicio=inicio, fim=inicio)]))
                assert isinstance(ok, bool)

    def test_ca36_5_datas_com_formato_diferente_vermelho_posterior(self):
        runs = [check(inicio="2026-11-01T09:00:00Z", id_=1),
                check(conclusao="failure", inicio="2026-11-02T00:00:00+00:00", id_=2)]
        assert self.ok(Api(runs=runs)) is False

    def test_ca36_5_datas_com_offset_vermelho_realmente_posterior(self):
        # vermelho 10:00+02:00 = 08:00Z e MAIS ANTIGO que o verde 09:30Z, mas como texto "10:00" > "09:30".
        runs = [check(inicio="2026-11-01T09:30:00Z", id_=1),
                check(conclusao="failure", inicio="2026-11-01T10:00:00+02:00", id_=2)]
        assert self.ok(Api(runs=runs)) is True

    def test_ca36_5_id_estranho_no_empate_nao_estoura(self):
        for id_ in [None, "abc", 1.5, "2"]:
            with self.subTest(id_=id_):
                runs = [check(id_=1), check(conclusao="failure", id_=id_)]
                ok, _ = cc.conferir(REPO, SHA, Api(runs=runs))
                assert isinstance(ok, bool)

    # ---------- vinculo com o PR ----------

    def test_ca36_4_pull_requests_do_check_nao_impede_o_caminho_verde(self):
        # Pos-merge a API devolve pull_requests vazio; o vinculo nao e exigido.
        casos = {
            "vazio": [], "outro_pr": [{"number": 8}], "numero_string": [{"number": "7"}],
            "numero_none": [{"number": None}], "sem_numero": [{}], "itens_nao_dict": [None, 7, "7"],
            "string": "7", "dict": {"number": 7}, "int": 7, "lista_aninhada": [[{"number": 7}]],
        }
        for nome, prs in casos.items():
            with self.subTest(caso=nome):
                assert self.ok(Api(runs=[check(prs=prs)])) is True

    def test_ca36_4_check_sem_campo_pull_requests_ou_nulo(self):
        run = check()
        del run["pull_requests"]
        assert self.ok(Api(runs=[run])) is True
        run["pull_requests"] = None
        assert self.ok(Api(runs=[run])) is True

    def test_ca36_4_formato_real_do_pr_77_fechado_e_mergeado(self):
        run = check(prs=[])
        run["app"] = {"slug": "github-actions", "name": "GitHub Actions"}
        assert self.ok(Api(runs=[run])) is True

    def test_ca36_4_pr_sem_numero_ou_diferente_nao_importa(self):
        for numero in [None, "7", 8, "ausente"]:
            with self.subTest(numero=numero):
                p = pr()
                if numero == "ausente":
                    del p["number"]
                else:
                    p["number"] = numero
                assert self.ok(Api(prs=[p])) is True

    # ---------- app do check ----------

    def test_ca36_5_app_invalido_ignora_o_check(self):
        apps = [None, "github-actions", ["github-actions"], {}, {"slug": None},
                {"slug": "outro-app"}, {"slug": "GitHub-Actions"}, {"slug": "github-actions "},
                {"slug": ["github-actions"]}, {"name": "GitHub Actions"}, 1]
        for app in apps:
            with self.subTest(app=app):
                run = check()
                run["app"] = app
                assert self.ok(Api(runs=[run])) is False

    def test_ca36_5_check_sem_campo_app(self):
        run = check()
        del run["app"]
        assert self.ok(Api(runs=[run])) is False

    def test_ca36_5_verde_de_outro_app_mais_recente_que_vermelho_do_actions(self):
        vermelho = check(conclusao="failure", inicio="2026-11-01T09:00:00Z", id_=1)
        falso = check(inicio="2026-11-01T11:00:00Z", id_=2)
        falso["app"] = {"slug": "outro-app"}
        assert self.ok(Api(runs=[vermelho, falso])) is False
        assert self.ok(Api(runs=[falso, vermelho])) is False

    def test_ca36_4_vermelho_de_outro_app_mais_recente_que_verde_do_actions(self):
        verde = check(inicio="2026-11-01T09:00:00Z", id_=1)
        outro = check(conclusao="failure", inicio="2026-11-01T11:00:00Z", id_=2)
        outro["app"] = {"slug": "outro-app"}
        assert self.ok(Api(runs=[verde, outro])) is True
        assert self.ok(Api(runs=[outro, verde])) is True

    def test_ca36_5_em_andamento_de_outro_app_nao_conta_e_verde_do_actions_vale(self):
        verde = check(id_=1)
        outro = check(conclusao=None, status="in_progress", inicio="2026-11-02T00:00:00Z", id_=2)
        outro["app"] = {"slug": "x"}
        assert self.ok(Api(runs=[verde, outro])) is True

    # ---------- atualização ----------

    def test_ca36_5_pr_desatualizado_ou_status_estranho(self):
        for status in ["behind", "diverged", "", None, "AHEAD", 1, ["ahead"]]:
            with self.subTest(status=status):
                assert self.ok(Api(status=status)) is False

    # ---------- PR e merge ----------

    def test_ca36_5_commit_sem_pr_lista_vazia(self):
        assert self.ok(Api(prs=[])) is False

    def test_ca36_5_pr_nao_mergeado(self):
        for valor in [None, "", False]:
            with self.subTest(valor=valor):
                assert self.ok(Api(prs=[pr(merged_at=valor)])) is False

    def test_ca36_5_merge_commit_sha_diferente(self):
        for valor in ["d" * 40, None, ""]:
            with self.subTest(valor=valor):
                assert self.ok(Api(prs=[pr(merge_commit_sha=valor)])) is False

    def test_ca36_5_base_diferente_de_main(self):
        for base in ["develop", "Main", "refs/heads/main", "", None]:
            with self.subTest(base=base):
                assert self.ok(Api(prs=[pr(base={"ref": base})])) is False

    def test_ca36_5_pr_sem_base_ou_sem_head(self):
        for extra in [{"base": None}, {"head": None}, {"head": {"sha": ""}}]:
            with self.subTest(extra=extra):
                assert self.ok(Api(prs=[pr(**extra)])) is False

    def test_ca36_5_um_pr_ruim_e_outro_bom_usa_o_bom(self):
        ruim = pr(merge_commit_sha="d" * 40)
        assert self.ok(Api(prs=[ruim, pr()])) is True

    def test_ca36_5_merge_nao_e_o_head_testado(self):
        casos = [
            [{"sha": BASE}],                                    # squash/rebase
            [],
            [{"sha": BASE}, {"sha": HEAD}, {"sha": "e" * 40}],  # 3 pais
            [{"sha": BASE}, {"sha": "f" * 40}],                 # segundo pai != head
            [{"sha": HEAD}, {"sha": BASE}],                     # ordem trocada
            [{"sha": BASE}, {}],
            [{"sha": BASE}, "x"],
            [{"sha": BASE}, {"sha": None}],
        ]
        for pais in casos:
            with self.subTest(pais=pais):
                assert self.ok(Api(pais=pais)) is False

    def test_ca36_5_parents_nulo_ou_faltando(self):
        for commit in [{"parents": None}, {}]:
            with self.subTest(commit=commit):
                assert self.ok(Api(troca={rota("commit"): commit})) is False

    # ---------- erros de API ----------

    def test_ca36_5_erro_da_api_em_qualquer_etapa_nao_testa(self):
        for qual in ["pulls", "runs", "commit", "compare"]:
            for erro, id_erro in zip(ERROS, IDS_ERROS):
                with self.subTest(qual=qual, erro=id_erro):
                    ok, motivo = cc.conferir(REPO, SHA, Api(troca={rota(qual): erro}))
                    assert ok is False and isinstance(motivo, str)

    def test_ca36_5_formato_inesperado_nao_testa(self):
        casos = [
            ("pulls", {}), ("pulls", None), ("pulls", "x"), ("pulls", [None, 1, "x", []]),
            ("runs", []), ("runs", None), ("runs", {}), ("runs", {"check_runs": None}),
            ("runs", {"check_runs": {"name": "pronto"}}), ("runs", {"check_runs": [None, 1, "pronto"]}),
            ("runs", {"check_runs": "pronto"}),
            ("commit", []), ("commit", None), ("commit", {"parents": "ab"}), ("commit", {"parents": 3}),
            ("compare", []), ("compare", None), ("compare", "ahead"), ("compare", {}),
        ]
        for qual, valor in casos:
            with self.subTest(qual=qual, valor=valor):
                assert self.ok(Api(troca={rota(qual): valor})) is False

    # ---------- entradas estranhas ----------

    def test_ca36_5_entradas_malformadas_nao_testam_nem_estouram(self):
        casos = {
            "vazios": ("", ""), "sem_barra": ("semBarra", "x"), "path_traversal": ("a/b/c", "../../x"),
            "acentos": ("exemplo/repó-ñ", "çãõ" * 20), "emoji": ("example/repo", "😀" * 10),
            "controle": ("example/repo", "a b\n\x00"), "gigante": ("x" * 100000, "y" * 100000),
        }
        for nome, (repo, sha) in casos.items():
            with self.subTest(caso=nome):
                assert cc.conferir(repo, sha, ApiQualquer([]))[0] is False
                assert cc.conferir(repo, sha, ApiQualquer({}))[0] is False

    def test_ca36_5_sha_vazio_nao_casa_com_merge_commit_sha_vazio(self):
        ok, _ = cc.conferir(REPO, "", ApiQualquer([pr(merge_commit_sha="")]))
        assert ok is False

    def test_ca36_5_resposta_enorme(self):
        prs = [pr(merge_commit_sha=f"{i:040d}") for i in range(50000)]
        assert self.ok(Api(prs=prs)) is False
        runs = [check(f"job{i}", "failure") for i in range(50000)]
        assert self.ok(Api(runs=runs)) is False


class TestClienteHttp(unittest.TestCase):
    def test_ca36_7_cliente_http_timeout_e_token_so_no_cabecalho(self):
        vistos = {}

        def fake(req, timeout=None):
            vistos["req"], vistos["timeout"] = req, timeout
            return RespFalsa({"ok": 1})

        with mock.patch.object(cc.urllib.request, "urlopen", fake):
            assert cc.cliente_http(TOKEN)("/repos/example/repo/commits/abc/pulls") == {"ok": 1}
        assert vistos["timeout"] == cc.TIMEOUT and cc.TIMEOUT > 0
        req = vistos["req"]
        assert req.full_url == cc.API + "/repos/example/repo/commits/abc/pulls"
        assert req.get_header("Authorization") == f"Bearer {TOKEN}"
        assert TOKEN not in req.full_url
        assert req.data is None
        for k, v in req.header_items():
            if k.lower() != "authorization":
                assert TOKEN not in v

    def test_ca36_5_cliente_http_converte_erros(self):
        erros = [_http(403), _http(404), _http(500), urllib.error.URLError("x"), TimeoutError(), OSError("x")]
        for erro in erros:
            with self.subTest(erro=type(erro).__name__ + str(getattr(erro, "code", ""))):
                def fake(req, timeout=None, erro=erro):
                    raise erro

                with mock.patch.object(cc.urllib.request, "urlopen", fake):
                    with self.assertRaises(cc.ErroConferencia) as e:
                        cc.cliente_http(TOKEN)("/x")
                assert TOKEN not in str(e.exception)

    def test_ca36_5_cliente_http_json_invalido(self):
        for corpo in [b"nao e json", b"", b"{", b"\xff\xfe\x00", b"<html>"]:
            with self.subTest(corpo=corpo):
                with mock.patch.object(cc.urllib.request, "urlopen",
                                       lambda req, timeout=None, corpo=corpo: RespFalsa(corpo)):
                    with self.assertRaises(cc.ErroConferencia):
                        cc.cliente_http(TOKEN)("/x")

    def test_ca36_7_erro_com_token_no_corpo_nao_vaza_na_excecao(self):
        def fake(req, timeout=None):
            raise urllib.error.HTTPError(req.full_url, 401, f"Bad {TOKEN}", {}, io.BytesIO(f"token {TOKEN}".encode()))

        with mock.patch.object(cc.urllib.request, "urlopen", fake):
            with self.assertRaises(cc.ErroConferencia) as e:
                cc.cliente_http(TOKEN)("/x")
        assert TOKEN not in str(e.exception) and TOKEN not in repr(e.exception)


class TestMain(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.ambiente = Path(tmp.name) / "saida.txt"
        env = mock.patch.dict(os.environ, {"GITHUB_OUTPUT": str(self.ambiente), "GITHUB_TOKEN": TOKEN})
        env.start()
        self.addCleanup(env.stop)

    def api_main(self, api):
        p = mock.patch.object(cc, "cliente_http", lambda token: api)
        p.start()
        self.addCleanup(p.stop)

    def urlopen(self, fake):
        p = mock.patch.object(cc.urllib.request, "urlopen", fake)
        p.start()
        self.addCleanup(p.stop)

    def saida(self):
        return self.ambiente.read_text(encoding="utf-8")

    def rodar(self, argv):
        """Roda main capturando stdout/stderr; devolve (retorno, out, err)."""
        out, err = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
            rc = cc.main(argv)
        return rc, out.getvalue(), err.getvalue()

    def test_ca36_4_main_escreve_testado_true(self):
        self.api_main(Api())
        rc, out, _ = self.rodar(["x", REPO, SHA])
        assert rc == 0
        assert self.saida() == "testado=true\n"
        assert TOKEN not in out

    def test_ca36_5_main_escreve_testado_false(self):
        self.api_main(Api(prs=[]))
        assert self.rodar(["x", REPO, SHA])[0] == 0
        assert self.saida() == "testado=false\n"

    def test_ca36_5_main_anexa_sem_apagar_conteudo_anterior(self):
        self.ambiente.write_text("outro=1\n", encoding="utf-8")
        self.api_main(Api())
        self.rodar(["x", REPO, SHA])
        assert self.saida() == "outro=1\ntestado=true\n"

    def test_ca36_5_main_sem_token_ou_vazio_da_false(self):
        for valor in [None, ""]:
            with self.subTest(valor=valor):
                if self.ambiente.exists():
                    self.ambiente.unlink()
                with mock.patch.dict(os.environ):
                    if valor is None:
                        del os.environ["GITHUB_TOKEN"]
                    else:
                        os.environ["GITHUB_TOKEN"] = valor
                    with mock.patch.object(cc, "cliente_http",
                                           lambda t: self.fail("não deveria chamar a API")):
                        assert self.rodar(["x", REPO, SHA])[0] == 0
                assert self.saida() == "testado=false\n"

    def test_ca36_5_main_sem_github_output_nao_estoura(self):
        del os.environ["GITHUB_OUTPUT"]
        self.api_main(Api())
        rc, out, _ = self.rodar(["x", REPO, SHA])
        assert rc == 0
        assert "testado=true" in out

    def test_ca36_5_main_argumentos_errados(self):
        self.api_main(Api())
        for argv in [["x"], ["x", REPO], ["x", REPO, SHA, "extra"]]:
            with self.subTest(argv=argv):
                assert self.rodar(argv)[0] != 0
                assert not self.ambiente.exists() or "testado=true" not in self.saida()

    def test_ca36_5_main_erro_de_api_vira_false_sem_excecao(self):
        for erro, id_erro in zip(ERROS, IDS_ERROS):
            with self.subTest(erro=id_erro):
                if self.ambiente.exists():
                    self.ambiente.unlink()
                with mock.patch.object(cc, "cliente_http",
                                       lambda token, erro=erro: Api(troca={rota("pulls"): erro})):
                    assert self.rodar(["x", REPO, SHA])[0] == 0
                assert self.saida() == "testado=false\n"

    def test_ca36_7_main_token_nao_vaza_com_erro_que_contem_token(self):
        def fake(req, timeout=None):
            raise urllib.error.HTTPError(req.full_url, 500, f"x {TOKEN}", {}, io.BytesIO(f"corpo {TOKEN}".encode()))

        self.urlopen(fake)
        rc, out, err = self.rodar(["x", REPO, SHA])
        assert rc == 0
        assert TOKEN not in out and TOKEN not in err
        assert self.saida() == "testado=false\n"

    def test_ca36_7_main_token_nao_vaza_quando_a_resposta_ecoa_o_token(self):
        corpo = [pr(merge_commit_sha=TOKEN, title=TOKEN)]
        self.urlopen(lambda req, timeout=None: RespFalsa(corpo))
        _, out, err = self.rodar(["x", REPO, SHA])
        assert TOKEN not in out + err
        assert TOKEN not in self.saida()

    def test_ca36_7_main_token_nao_vaza_em_excecao_inesperada(self):
        def fake(req, timeout=None):
            raise RuntimeError(f"boom {TOKEN}")

        self.urlopen(fake)
        _, out, err = self.rodar(["x", REPO, SHA])
        assert TOKEN not in out + err
        assert self.saida() == "testado=false\n"

    def test_ca36_5_main_unicode_e_repo_malformado(self):
        self.api_main(ApiQualquer([]))
        assert self.rodar(["x", "ñ/ç😀", "ã" * 40])[0] == 0
        assert self.saida() == "testado=false\n"

    def test_ca36_5_main_sha_vazio_e_repo_vazio(self):
        self.api_main(ApiQualquer([]))
        assert self.rodar(["x", "", ""])[0] == 0
        assert self.saida() == "testado=false\n"

    def test_ca36_5_main_sha_com_quebra_de_linha_nao_injeta_no_arquivo(self):
        self.api_main(ApiQualquer([]))
        self.rodar(["x", REPO, "abc\ntestado=true"])
        assert self.saida() == "testado=false\n"

    def test_ca36_5_main_argumento_com_surrogate_solto_nao_estoura(self):
        # argv no Linux pode trazer bytes inválidos como surrogates (surrogateescape).
        self.api_main(ApiQualquer([]))
        assert self.rodar(["x", REPO, "ab\udcff"])[0] == 0
        assert self.saida() == "testado=false\n"

    def test_ca36_5_main_resposta_enorme(self):
        grande = [pr(merge_commit_sha=f"{i:040d}", title="é" * 100) for i in range(20000)]
        self.urlopen(lambda req, timeout=None: RespFalsa(grande))
        self.rodar(["x", REPO, SHA])
        assert self.saida() == "testado=false\n"


class TestIdentidadeComPython(unittest.TestCase):
    """CA18.64: scripts/ci_conferir.py é cópia exata do ci_conferir.py do repo Python."""

    def test_ca18_64_sha256_igual_ao_da_extracao_do_python(self):
        raiz = Path(os.environ.get("ASSISTENTE_PY_RAIZ") or r"C:\Temp\par11c\python")
        original = raiz / "scripts" / "ci_conferir.py"
        if not original.is_file():
            self.skipTest(f"extração do Python ausente: {raiz}")
        assert hashlib.sha256(_CAMINHO.read_bytes()).hexdigest() == hashlib.sha256(original.read_bytes()).hexdigest()


if __name__ == "__main__":
    unittest.main()
