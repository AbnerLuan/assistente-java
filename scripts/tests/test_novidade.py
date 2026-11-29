"""Spec H: CAH.4 (a conferencia da novidade no PR) e a regra de que o novidades.md vai na imagem (afeta a producao)."""
import importlib.util
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[1]


def _carregar(nome):
    spec = importlib.util.spec_from_file_location(nome, RAIZ / f"{nome}.py")
    modulo = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(modulo)
    return modulo


novidade = _carregar("conferir_novidade")
afeta = _carregar("ci_afeta_producao")
N = "src/main/resources/novidades.md"


class CAH4_ConferirNovidade(unittest.TestCase):
    def test_mudanca_no_produto_sem_entrada_falha(self):
        for arqs in (["src/main/java/x/Y.java"], ["frontend/src/app/a.ts", "docs/specs/x.md"], ["src/main/resources/db/V1__a.sql"]):
            self.assertTrue(novidade.falta_novidade(arqs), arqs)

    def test_com_entrada_passa(self):
        self.assertFalse(novidade.falta_novidade(["src/main/java/x/Y.java", N]))
        self.assertFalse(novidade.falta_novidade(["frontend/src/app/a.ts", N]))

    def test_so_docs_testes_e_esteira_nao_pedem_entrada(self):
        for arqs in (["docs/specs/x.md"], ["src/test/java/x/YTest.java"], ["frontend/src/app/a.spec.ts"], ["scripts/tests/t.py"], [".claude/x.json"], [N], []):
            self.assertFalse(novidade.falta_novidade(arqs), arqs)


class CAH1_NovidadesVaiNaImagem(unittest.TestCase):
    def test_so_o_novidades_md_afeta_a_producao_e_publica(self):
        self.assertTrue(afeta.afeta([N]))
        self.assertTrue(afeta.afeta([N, "docs/specs/h-atualizacoes.md"]))

    def test_docs_continuam_sem_efeito(self):
        self.assertFalse(afeta.afeta(["docs/specs/h-atualizacoes.md", "docs/pendencias.md"]))


if __name__ == "__main__":
    unittest.main()
