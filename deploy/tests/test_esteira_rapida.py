"""Spec 18f, CA18.70 a CA18.76: filtro por tipo de mudanca, shards do Maven e job `python` do workflow.

So stdlib. O filtro do `dorny/paths-filter` (predicate-quantifier: every) e emulado aqui: o arquivo dispara o job se casa
todos os padroes da lista, ou seja, '**' e nenhuma exclusao.
"""
import contextlib
import importlib.util
import io
import re
import tempfile
import unittest
from unittest import mock
from pathlib import Path

from falsos import RAIZ, WORKFLOW, jobs_do_workflow, ler

TEXTO = ler(WORKFLOW)
JOBS = jobs_do_workflow(TEXTO)

_spec = importlib.util.spec_from_file_location("ci_shards", RAIZ / "scripts" / "ci_shards.py")
shards = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(shards)


def padroes(nome):
    """Padroes do filtro `nome` (backend ou python) lidos do workflow."""
    m = re.search(r"^            %s:\n((?:              - '.*'\n)+)" % nome, TEXTO, re.M)
    assert m, nome
    return re.findall(r"- '(.*)'", m.group(1))


def _regex(p):
    out, i = "", 0
    while i < len(p):
        if p.startswith("**", i):
            out += ".*"
            i += 2
        elif p[i] == "*":
            out += "[^/]*"
            i += 1
        else:
            out += re.escape(p[i])
            i += 1
    return re.compile("^" + out + "$")


def dispara(nome, caminho):
    for p in padroes(nome):
        negativo = p.startswith("!")
        casa = bool(_regex(p[1:] if negativo else p).match(caminho))
        if casa == negativo:
            return False
    return True


def dispara_algum(nome, caminho):
    """Filtros `imagem` e `painel` usam o quantificador padrao (some): basta casar um padrao."""
    return any(_regex(p).match(caminho) for p in padroes(nome))


class CA20b_5_FiltroDoPainel(unittest.TestCase):
    def test_CA20b_5_frontend_dispara_painel_e_imagem_e_nao_o_maven(self):
        for c in ("frontend/src/app/app.ts", "frontend/package.json", "frontend/README.md"):
            self.assertTrue(dispara_algum("painel", c), c)
            self.assertTrue(dispara_algum("imagem", c), c)
            self.assertFalse(dispara("backend", c), c)
        self.assertTrue(dispara_algum("painel", ".github/workflows/deploy.yml"))
        self.assertFalse(dispara_algum("painel", "src/main/java/X.java"))

    def test_CA20b_5_guias_disparam_a_imagem_e_o_painel_e_nao_o_maven(self):
        # o painel testa as ancoras dos guias (spec11-ajuda.spec.ts le docs/guias/): guia mudado roda o painel
        for c in ("docs/guias/guia.md", "docs/guias/guia-atendimento.md", "docs/guias/contrato-gateway-empresa.md"):
            self.assertTrue(dispara_algum("imagem", c), c)
            self.assertFalse(dispara("backend", c), c)
            self.assertTrue(dispara_algum("painel", c), c)

    def test_CA20b_5_workflow_expoe_a_saida_painel(self):
        self.assertRegex(JOBS["mudancas"], r"painel: \$\{\{ github\.event_name == 'workflow_dispatch' && 'true' \|\| steps\.filtro\.outputs\.painel")
        self.assertIn("needs.mudancas.outputs.painel == 'true'", JOBS["painel"])
        self.assertIn("needs.conferir.outputs.testado != 'true'", JOBS["painel"])


class CA20c_7_DocsHistoricosNaoDisparam(unittest.TestCase):
    """Spec 20c, D8: specs, auditoria, ADRs e a reestruturacao nao disparam o Maven nem o job python."""

    def test_CA20c_7_nem_o_backend_nem_o_python(self):
        for c in ("docs/specs/20c-x.md", "docs/auditoria/a.md", "docs/adr/0001-x.md", "docs/reestruturacao/progresso.md"):
            self.assertFalse(dispara("backend", c), c)
            self.assertFalse(dispara("python", c), c)

    def test_CA20c_7_contrato_continua_disparando_o_backend(self):
        self.assertTrue(dispara("backend", "docs/contrato/openapi-pessoal.json"))
        self.assertTrue(dispara("python", "docs/contrato/openapi-pessoal.json"))
        self.assertTrue(dispara_algum("imagem", "docs/guias/guia.md"))
        self.assertFalse(dispara("backend", "docs/guias/guia.md"))

    def test_CA20c_7_misturado_com_codigo_dispara(self):
        self.assertTrue(dispara("backend", "src/main/java/X.java"))


class CA18_70_FiltroDoBackend(unittest.TestCase):
    def test_CA18_70_1_so_deploy_scripts_de_python_transcritor_e_docs_nao_disparam_o_maven(self):
        for c in ("deploy/vps/docker-compose.yml", "deploy/tests/test_x.py", "transcritor/app.py", "transcritor/Dockerfile",
                  "scripts/tests/test_ci_conferir.py", "scripts/ci_conferir.py", "scripts/ci_shards.py", "scripts/ci_afeta_producao.py", "scripts/suite.py",
                  "Dockerfile", ".dockerignore", "docker-compose.yml", "docs/specs/18f-esteira-rapida.md",
                  "deploy/vps/caddy/Caddyfile", "deploy/vps/caddy/atendimento-aberto.caddy", "deploy/vps/caddy/site/index.html",
                  "deploy/vps/caddy/estado/atendimento.caddy",
                  "docs/pendencias.md", ".claude/guarda.json", "README.md", "CLAUDE.md"):
            self.assertFalse(dispara("backend", c), c)

    def test_CA18_70_2_o_que_os_testes_java_leem_e_o_codigo_continuam_disparando(self):
        for c in ("src/main/java/X.java", "src/test/java/XTest.java", "src/test/resources/banco/schema.sql", "pom.xml",
                  "mvnw", ".mvn/wrapper/maven-wrapper.properties", "scripts/outro/x.py", "docs/contrato/openapi-pessoal.json",
                  ".github/workflows/deploy.yml", "docs/outro-doc.md", "scripts/novo_script.py",
                  "deploy/vps/caddy/manutencao/manutencao.html"):
            self.assertTrue(dispara("backend", c), c)

    def test_CA18_70_3_todo_arquivo_fora_de_src_que_um_teste_java_cita_dispara_o_maven(self):
        """Trava a lista: se um teste Java passar a ler algo hoje excluido do filtro, este teste reprova."""
        achados = set()
        for arq in (RAIZ / "src" / "test" / "java").rglob("*.java"):
            texto = arq.read_text(encoding="utf-8")
            achados.update(re.findall(
                r'"((?:scripts|deploy|transcritor|docs|\.github|\.claude)/[^"\n]*|CLAUDE\.md|README\.md|Dockerfile|\.dockerignore'
                r'|docker-compose[^"\n]*)"', texto))
        self.assertIn("docs/contrato/openapi-atendimento.json", achados)  # sanidade: a varredura enxerga os literais
        self.assertNotIn("CLAUDE.md", achados)  # spec 20: nenhum teste Java le o CLAUDE.md (ele saiu dos filtros)
        for c in sorted(achados):
            self.assertTrue(dispara("backend", c), "um teste Java le %r, mas o filtro nao dispara o Maven" % c)

    def test_CA18_70_4_o_filtro_python_dispara_em_tudo_menos_docs_e_claude(self):
        for c in ("deploy/vps/x.sh", "transcritor/app.py", "scripts/tests/t.py", "src/main/java/X.java", "pom.xml"):
            self.assertTrue(dispara("python", c), c)
        for c in ("docs/specs/x.md", ".claude/guarda.json", "README.md", "docs/pendencias.md", "CLAUDE.md"):
            self.assertFalse(dispara("python", c), c)

    def test_CA18_70_5_mudancas_expoe_backend_e_python_e_o_disparo_manual_testa_tudo(self):
        m = JOBS["mudancas"]
        self.assertRegex(m, r"backend: \$\{\{ github\.event_name == 'workflow_dispatch' && 'true' \|\| steps\.filtro_backend\.outputs\.backend")
        self.assertRegex(m, r"python: \$\{\{ github\.event_name == 'workflow_dispatch' && 'true' \|\| steps\.filtro_python\.outputs\.python")


class CA18_71_Shards(unittest.TestCase):
    def test_CA18_71_1_os_shards_do_repo_sao_uma_particao_exata_das_classes(self):
        classes = shards.descobrir()
        self.assertGreater(len(classes), 300)
        for n in (1, 2, 3, 4, 5, 8):
            partes = shards.repartir(classes, n)
            todas = [c for p in partes for c in p]
            self.assertEqual(len(todas), len(set(todas)), "classe repetida (n=%d)" % n)
            self.assertEqual(sorted(todas), sorted(c[0] for c in classes), "n=%d" % n)
            self.assertEqual(sum(shards.conferir_particao(classes, n)), len(classes))

    def test_CA18_71_2_a_descoberta_cobre_o_que_o_surefire_executa(self):
        base = RAIZ / "src" / "test" / "java"
        previstos = set()
        for arq in base.rglob("*.java"):
            n = arq.name
            if n.startswith("Test") or n.endswith(("Test.java", "Tests.java", "TestCase.java")):
                if not re.search(r"\babstract\s+(?:\w+\s+)*class\s+" + re.escape(arq.stem) + r"\b", arq.read_text(encoding="utf-8")):
                    previstos.add(".".join(arq.relative_to(base).with_suffix("").parts))
        self.assertEqual({c[0] for c in shards.descobrir()}, previstos)

    def test_CA18_71_3_particao_estavel_e_equilibrada(self):
        classes = shards.descobrir()
        self.assertEqual(shards.repartir(classes, 4), shards.repartir(list(reversed(classes)), 4))
        pesos = {c[0]: c[1] for c in classes}
        soma = [sum(pesos[c] for c in p) for p in shards.repartir(classes, 4)]
        self.assertLessEqual((max(soma) - min(soma)) / max(soma), 0.20)

    def test_CA18_71_5_classe_nova_sem_tempo_entra_com_a_mediana(self):
        import json, statistics
        tempos = json.loads((RAIZ / "scripts" / "ci_tempos.json").read_text(encoding="utf-8"))
        classes = shards.descobrir() + [("a.b.NovaTest", statistics.median(tempos.values()))]
        todas = [c for p in shards.repartir(classes, 4) for c in p]
        self.assertIn("a.b.NovaTest", todas)
        self.assertEqual(len(todas), len(classes))
        with tempfile.TemporaryDirectory() as t:
            base = Path(t) / "src" / "test" / "java"
            base.mkdir(parents=True)
            (base / "XTest.java").write_text("class XTest {}", encoding="utf-8")
            self.assertEqual(shards.descobrir(t), [("XTest", 1.0)])
        pesos = dict(shards.descobrir())
        sem_tempo = [n for n in pesos if n not in tempos]
        for n in sem_tempo:
            self.assertEqual(pesos[n], statistics.median(tempos.values()))

    def test_CA18_71_4_abstratas_e_nomes_fora_do_padrao_ficam_de_fora_e_o_resto_entra(self):
        with tempfile.TemporaryDirectory() as t:
            pasta = Path(t) / "src" / "test" / "java" / "a" / "b"
            pasta.mkdir(parents=True)
            (pasta / "UmTest.java").write_text("class UmTest {}", encoding="utf-8")
            (pasta / "TestDois.java").write_text("class TestDois {}", encoding="utf-8")
            (pasta / "TresTests.java").write_text("class TresTests {}", encoding="utf-8")
            (pasta / "BaseTest.java").write_text("public abstract class BaseTest {}", encoding="utf-8")
            (pasta / "Auxiliar.java").write_text("class Auxiliar {}", encoding="utf-8")
            nomes = sorted(c[0] for c in shards.descobrir(t))
        self.assertEqual(nomes, ["a.b.TestDois", "a.b.TresTests", "a.b.UmTest"])

    def test_CA18_71_5_conferir_acusa_classe_sem_relatorio(self):
        classes = shards.descobrir()
        prevista = shards.do_shard(classes, 4, 2)
        with tempfile.TemporaryDirectory() as t:
            for c in prevista[:-1]:
                (Path(t) / ("TEST-%s.xml" % c)).write_text("<testsuite/>", encoding="utf-8")
            (Path(t) / ("TEST-%s$Interna.xml" % prevista[-1])).write_text("<testsuite/>", encoding="utf-8")
            self.assertEqual(shards.conferir_relatorios(classes, 4, 2, t), [])
            (Path(t) / ("TEST-%s$Interna.xml" % prevista[-1])).unlink()
            self.assertEqual(shards.conferir_relatorios(classes, 4, 2, t), [prevista[-1]])

    def test_CA18_71_6_particao_vazia_reprova(self):
        with self.assertRaises(AssertionError):
            shards.conferir_particao([], 4)


class CA18_72_Workflow(unittest.TestCase):
    def test_CA18_72_1_backend_e_uma_matriz_de_8_shards_sem_fail_fast(self):
        b = JOBS["backend"]
        self.assertRegex(b, r"strategy:\s+fail-fast: false\s+(#[^\n]*\n\s+)*matrix:\s+shard: \[1, 2, 3, 4, 5, 6, 7, 8\]")
        self.assertIn("scripts/ci_shards.py particao 8", b)
        self.assertRegex(b, r'\./mvnw -q -B test -Dtest="\$\(python3 scripts/ci_shards\.py classes 8 \$\{\{ matrix\.shard \}\}\)"')
        self.assertIn("scripts/ci_shards.py conferir 8 ${{ matrix.shard }}", b)
        self.assertNotRegex(b, r"(?m)run: \./mvnw -q -B test\s*$")

    def test_CA22a_4_spotless_check_roda_no_backend_antes_dos_testes(self):
        b = JOBS["backend"]
        self.assertIn("./mvnw -q -B com.diffplug.spotless:spotless-maven-plugin:3.12.0:check", b)
        self.assertLess(b.index("spotless-maven-plugin:3.12.0:check"), b.index("name: Testes do shard"))
        self.assertNotRegex(b, r"spotless:check.*(continue-on-error|[|][|] true)")

    def test_CA18_72_2_nenhum_passo_pula_ou_silencia_testes(self):
        b = JOBS["backend"]
        for proibido in ("-DskipTests", "-Dmaven.test.skip", "continue-on-error", "-T ", "forkCount", "|| true"):
            self.assertNotIn(proibido, b)

    def test_CA18_72_3_testes_python_ficam_no_job_python_e_nao_no_backend(self):
        b, p = JOBS["backend"], JOBS["python"]
        self.assertNotIn("unittest discover", b)
        for d in ("scripts/tests", "deploy/tests", "transcritor"):
            self.assertIn("python -I -m unittest discover -s " + d, p)
        self.assertIn("needs.mudancas.outputs.python == 'true'", p)
        self.assertIn("needs.conferir.outputs.testado != 'true'", p)

    def test_CA18_72_4_pronto_exige_backend_python_e_imagem(self):
        m = re.search(r"^    needs:\s*\[([^\]]*)\]", JOBS["pronto"], re.M)
        self.assertLessEqual({"mudancas", "backend", "python", "painel", "imagem"}, {x.strip() for x in m.group(1).split(",")})

    def test_CA18_72_5_publicar_e_deploy_so_com_backend_e_python_verdes(self):
        for nome in ("publicar", "deploy"):
            b = JOBS[nome]
            m = re.search(r"^    needs:\s*\[([^\]]*)\]", b, re.M)
            self.assertIn("python", {x.strip() for x in m.group(1).split(",")}, nome)
            self.assertIn("needs.python.result == 'success'", b, nome)

    def test_CA18_72_6_push_na_main_continua_sem_retestar_merge_de_pr_verde(self):
        for nome in ("backend", "python"):
            b = JOBS[nome]
            self.assertIn("needs.conferir.outputs.testado != 'true'", b)
            self.assertIn("github.event_name == 'push' && needs.conferir.result == 'success'", b)
        self.assertIn("python3 scripts/ci_conferir.py", JOBS["conferir"])

    def test_CA18_72_7_cache_do_maven_mantido_e_sem_paralelismo_extra_no_job(self):
        self.assertIn("cache: maven", JOBS["backend"])


class CA22b_5_ArquiteturaEAvisos(unittest.TestCase):
    """Spec 22b, CA22b.5: ArchUnit roda nos shards do backend; a conferencia de avisos e um job proprio e o `pronto` depende dele."""

    def test_CA22b_5_1_os_testes_do_archunit_estao_nos_shards_do_backend(self):
        classes = {c[0] for c in shards.descobrir()}
        regras = {c for c in classes if c.startswith("br.com.confirmia.assistente.arquitetura.Regra")}
        self.assertEqual(len(regras), 7, regras)
        nos_shards = {c for p in shards.repartir(shards.descobrir(), 4) for c in p}
        self.assertLessEqual(regras, nos_shards)

    def test_CA22b_5_2_avisos_compila_com_o_perfil_e_roda_o_script_sem_silenciar(self):
        a = JOBS["avisos"]
        self.assertIn("./mvnw -B compile -Pavisos", a)
        self.assertIn("python3 scripts/ci_avisos.py avisos.log", a)
        self.assertLess(a.index("-Pavisos"), a.index("ci_avisos.py"))
        for proibido in ("continue-on-error", "|| true", "-DskipTests", "--atualizar"):
            self.assertNotIn(proibido, a)

    def test_CA22b_5_3_avisos_tem_as_mesmas_condicoes_do_backend(self):
        a, b = JOBS["avisos"], JOBS["backend"]
        self.assertIn("needs.mudancas.outputs.backend == 'true'", a)
        self.assertIn("github.event_name == 'push' && needs.conferir.result == 'success' && needs.conferir.outputs.testado != 'true'", a)
        self.assertEqual(re.search(r"runs-on: .*", a).group(0), re.search(r"runs-on: .*", b).group(0))

    def test_CA22b_5_4_o_error_prone_nao_roda_nos_shards(self):
        self.assertNotIn("-Pavisos", JOBS["backend"])
        self.assertNotIn("ci_avisos", JOBS["backend"])

    def test_CA22b_5_5_pronto_publicar_e_deploy_dependem_dos_avisos(self):
        for nome in ("pronto", "publicar", "deploy"):
            m = re.search(r"^    needs:\s*\[([^\]]*)\]", JOBS[nome], re.M)
            self.assertIn("avisos", {x.strip() for x in m.group(1).split(",")}, nome)
        for nome in ("publicar", "deploy"):
            self.assertIn("needs.avisos.result == 'success'", JOBS[nome], nome)

    def test_CA22b_5_6_linha_de_base_e_pom_disparam_os_avisos_e_so_o_script_nao(self):
        for c in ("config/linha-de-base/error-prone.txt", "pom.xml", ".mvn/jvm.config", "src/main/java/X.java"):
            self.assertTrue(dispara("backend", c), c)
        # o script e o teste dele rodam no job `python`; nao reabrem o Maven
        for c in ("scripts/ci_avisos.py", "scripts/tests/test_ci_avisos.py"):
            self.assertFalse(dispara("backend", c), c)
            self.assertTrue(dispara("python", c), c)


_spec2 = importlib.util.spec_from_file_location("ci_afeta", RAIZ / "scripts" / "ci_afeta_producao.py")
afeta = importlib.util.module_from_spec(_spec2)
_spec2.loader.exec_module(afeta)


class CA18_75_AfetaProducao(unittest.TestCase):
    def test_CA18_75_1_so_docs_e_testes_nao_afetam(self):
        for arqs in (["docs/specs/x.md"], ["CLAUDE.md", "README.md"], [".claude/guarda.json"], ["deploy/tests/t.py", "scripts/tests/t.py"],
                     ["docs/contrato/a.json"], ["src/main/resources/LEIAME.md"]):
            self.assertFalse(afeta.afeta(arqs), arqs)

    def test_CA18_75_2_qualquer_outro_arquivo_afeta(self):
        for arqs in (["docs/a.md", "src/main/java/X.java"], ["deploy/vps/x"], ["Dockerfile"], ["pom.xml"], ["scripts/outro/x.py"],
                     ["deploy/vps/atualizar-java.sh"], ["docs/a.md", "deploy/vps/atualizar-java.sh"],
                     ["frontend/src/app/app.ts"], ["frontend/README.md"], ["docs/guias/guia.md"], ["docs/guias/contrato-gateway-empresa.md", "docs/specs/x.md"]):
            self.assertTrue(afeta.afeta(arqs), arqs)

    def test_CA18_75_3_diff_vazio_afeta_e_erro_vira_true(self):
        self.assertTrue(afeta.afeta([]))
        self.assertTrue(afeta.afeta(["", "  "]))
        with tempfile.TemporaryDirectory() as t, mock.patch.dict("os.environ", {"GITHUB_OUTPUT": str(Path(t) / "o")}), \
                mock.patch.object(afeta.subprocess, "run", side_effect=OSError("sem git")), contextlib.redirect_stdout(io.StringIO()):
            afeta.main()
            self.assertEqual((Path(t) / "o").read_text(), "afeta_producao=true\n")

    def test_CA18_75_4_workflow_conferir_e_publicar_deploy(self):
        c = JOBS["conferir"]
        self.assertIn("fetch-depth: 2", c)
        self.assertIn("python3 scripts/ci_afeta_producao.py", c)
        self.assertIn("afeta_producao: ${{ steps.afeta.outputs.afeta_producao }}", c)
        for nome in ("publicar", "deploy"):
            b = JOBS[nome]
            self.assertIn("github.event_name == 'push' && needs.conferir.result == 'success' && needs.conferir.outputs.afeta_producao == 'true'", b)
            self.assertIn("workflow_dispatch", b)
            self.assertEqual(b.count("afeta_producao"), 1, nome)  # dispatch nao depende dele


if __name__ == "__main__":
    unittest.main()
