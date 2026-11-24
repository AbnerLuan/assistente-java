"""Testes de scripts/ci_avisos.py com saidas de compilacao sinteticas (spec 22b, CA22b.4; so stdlib: unittest)."""
import contextlib
import importlib.util
import io
import tempfile
import unittest
from pathlib import Path

_CAMINHO = Path(__file__).resolve().parents[1] / "ci_avisos.py"
_spec = importlib.util.spec_from_file_location("ci_avisos", _CAMINHO)
ca = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ca)

A1 = "[WARNING] /home/runner/work/x/src/main/java/br/com/confirmia/assistente/admins/AdminsController.java:[65,111] [NullAway] passing @Nullable parameter 'null' where @NonNull is required"
A2 = "[WARNING] /home/runner/work/x/src/main/java/br/com/confirmia/assistente/nucleo/Relogio.java:[10,5] [ReferenceEquality] Comparison using reference equality instead of value equality"
A3 = r"[WARNING] C:\w\src\main\java\br\com\confirmia\assistente\canal\Canais.java:[7,9] SMART_LIFECYCLE_PHASE in X has been deprecated and marked for removal"
RUIDO = [
    "[INFO] Compiling 531 source files",
    "                                  ^",
    "    (see https://errorprone.info/bugpattern/NullAway)",
    "[WARNING] bootstrap class path not set",
]
FIM = "[INFO] BUILD SUCCESS"


def log(*avisos, fim=FIM):
    return "\n".join([RUIDO[0], *avisos, *RUIDO[1:], fim]) + "\n"


class Extracao(unittest.TestCase):
    def test_uma_linha_por_aviso_sem_linha_nem_coluna_e_ordenada(self):
        linhas = ca.extrair(log(A2, A1))
        self.assertEqual(linhas, [
            "admins/AdminsController.java | NullAway | passing @Nullable parameter 'null' where @NonNull is required",
            "nucleo/Relogio.java | ReferenceEquality | Comparison using reference equality instead of value equality",
        ])

    def test_javac_sem_verificacao_e_caminho_do_windows(self):
        self.assertEqual(ca.extrair(log(A3)), ["canal/Canais.java | javac | SMART_LIFECYCLE_PHASE in X has been deprecated and marked for removal"])

    def test_ruido_nao_vira_aviso(self):
        self.assertEqual(ca.extrair(log()), [])

    def test_mover_o_aviso_de_linha_nao_muda_a_linha_da_base(self):
        movido = A1.replace("[65,111]", "[200,3]")
        self.assertEqual(ca.extrair(log(A1)), ca.extrair(log(movido)))

    def test_repeticao_conta(self):
        self.assertEqual(len(ca.extrair(log(A1, A1))), 2)


class Comparacao(unittest.TestCase):
    def test_igual_nao_tem_novo_nem_sumido(self):
        base = ca.extrair(log(A1, A2))
        self.assertEqual(ca.comparar(ca.extrair(log(A2, A1)), base), ([], []))

    def test_aviso_a_mais_e_novo(self):
        base = ca.extrair(log(A1))
        novos, sumiram = ca.comparar(ca.extrair(log(A1, A2)), base)
        self.assertEqual((len(novos), sumiram), (1, []))
        self.assertIn("Relogio.java", novos[0])

    def test_repeticao_a_mais_do_mesmo_aviso_e_novo(self):
        base = ca.extrair(log(A1))
        novos, _ = ca.comparar(ca.extrair(log(A1, A1)), base)
        self.assertEqual(len(novos), 1)

    def test_aviso_a_menos_e_sumido(self):
        base = ca.extrair(log(A1, A2))
        novos, sumiram = ca.comparar(ca.extrair(log(A1)), base)
        self.assertEqual((novos, len(sumiram)), ([], 1))


class Principal(unittest.TestCase):
    def _rodar(self, texto_log, base_linhas, *extra):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            (d / "mvn.log").write_text(texto_log, encoding="utf-8")
            base = d / "base" / "error-prone.txt"
            if base_linhas is not None:
                ca.gravar_base(base, base_linhas)
            saida = io.StringIO()
            with contextlib.redirect_stdout(saida):
                codigo = ca.main([str(d / "mvn.log"), "--base", str(base), *extra])
            conteudo = base.read_text(encoding="utf-8") if base.exists() else None
            return codigo, saida.getvalue(), conteudo

    def test_ca22b_4_avisos_exatamente_os_da_base_passa(self):
        base = ca.extrair(log(A1, A2))
        codigo, saida, _ = self._rodar(log(A1, A2), base)
        self.assertEqual(codigo, 0)
        self.assertIn("novos: 0", saida)

    def test_ca22b_4_aviso_a_mais_reprova_citando_o_aviso(self):
        base = ca.extrair(log(A1))
        codigo, saida, _ = self._rodar(log(A1, A2), base)
        self.assertEqual(codigo, 1)
        self.assertIn("aviso novo", saida)
        self.assertIn("nucleo/Relogio.java | ReferenceEquality", saida)

    def test_ca22b_4_aviso_a_menos_passa_e_pede_para_atualizar(self):
        base = ca.extrair(log(A1, A2))
        codigo, saida, _ = self._rodar(log(A1), base)
        self.assertEqual(codigo, 0)
        self.assertIn("encolha a base", saida)
        self.assertIn("--atualizar", saida)

    def test_atualizar_regrava_a_base_ordenada(self):
        codigo, _, conteudo = self._rodar(log(A2, A1), [], "--atualizar")
        self.assertEqual(codigo, 0)
        self.assertEqual(conteudo.splitlines(), ca.extrair(log(A1, A2)))
        self.assertNotIn("\r", conteudo)

    def test_compilacao_sem_build_success_reprova(self):
        codigo, saida, _ = self._rodar(log(A1, fim="[ERROR] BUILD FAILURE"), ca.extrair(log(A1)))
        self.assertEqual(codigo, 1)
        self.assertIn("BUILD SUCCESS", saida)

    def test_error_prone_desligado_em_silencio_nao_passa_como_aviso_a_menos(self):
        # base com avisos de verificacao, log sem nenhum: o -Pavisos nao rodou
        codigo, saida, _ = self._rodar(log(), ca.extrair(log(A1, A2)))
        self.assertEqual(codigo, 1)
        self.assertIn("-Pavisos", saida)

    def test_base_inexistente_com_avisos_reprova_todos_como_novos(self):
        codigo, saida, _ = self._rodar(log(A1), None)
        self.assertEqual(codigo, 1)
        self.assertIn("aviso novo", saida)

    def test_a_base_do_repo_esta_ordenada_sem_numero_de_linha(self):
        linhas = ca.ler_base(ca.BASE_PADRAO)
        self.assertEqual(linhas, sorted(linhas))
        for l in linhas:
            self.assertEqual(len(l.split(" | ", 2)), 3, l)
            self.assertNotRegex(l.split(" | ")[0], r":\d+")


if __name__ == "__main__":
    unittest.main()
