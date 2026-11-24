"""Spec 20b, CA20b.5: frontend/** e docs/guias/** entram na imagem, entao afetam a producao."""
import importlib.util
import unittest
from pathlib import Path

_spec = importlib.util.spec_from_file_location("ci_afeta", Path(__file__).resolve().parents[1] / "ci_afeta_producao.py")
afeta = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(afeta)


class CA20b_5_AfetaProducao(unittest.TestCase):
    def test_frontend_e_guias_afetam_a_producao(self):
        for arqs in (["frontend/src/app/app.ts"], ["frontend/README.md"], ["docs/guias/guia.md"],
                     ["docs/guias/guia-atendimento.md", "docs/specs/x.md"], ["docs/guias/contrato-gateway-empresa.md"]):
            self.assertTrue(afeta.afeta(arqs), arqs)

    def test_docs_comuns_continuam_sem_efeito(self):
        for arqs in (["docs/specs/x.md"], ["docs/reestruturacao/inventario-python.md"], ["CLAUDE.md"], ["docs/guias-antigos.md"]):
            self.assertFalse(afeta.afeta(arqs), arqs)


if __name__ == "__main__":
    unittest.main()
