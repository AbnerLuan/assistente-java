"""QA da F2a: tenta quebrar a leitura do label br.com.confirmia.flyway e da versao do schema no rollback do atualizar-java.sh.

Reusa o ambiente de test_flyway_no_rollback.py. FAKE_FLYWAY_ROTULO (falsos_f1c.py) devolve um texto cru como label da :anterior.
"""
import unittest

import os
import tempfile
from pathlib import Path

from falsos_f1c import JAVA_SHA, Troca
from test_flyway_no_rollback import ANTERIOR_V3


class RotuloEBancoHostis(Troca):
    def cenario(self, anterior, **env):
        """PESSOAL no PostgreSQL com a imagem `anterior`; o deploy traz a imagem nova, que nao fica saudavel (igual ao do test_flyway_no_rollback)."""
        a = self.preparar(sqlite=False, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_SAUDE_NOVA="unhealthy", FAKE_SAUDE_ANTIGA="healthy", **env)
        a.imagem("assistente-java:atual", anterior)
        a.imagem("assistente-java:anterior", "JAVA-MAIS-ANTIGA")
        (a.dir / "rodando" / "assistente-java").write_text(anterior, encoding="utf-8")
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db" + chr(10), encoding="utf-8", newline=chr(10))
        return a

    @unittest.skip("achado QA (baixo): label ilegivel ('abc') aborta o rollback com 'abc: unbound variable' (set -u + aritmetica do bash) em vez de "
                   "tratar como sem label (3); falha fechada, a :anterior nao sobe, mas a mensagem nao orienta. Nasce em rotulo_do_flyway/volta_do_schema "
                   "(deploy/vps/comum.sh, atualizar-java.sh): falta validar o label contra ^[0-9]+$")
    def test_qa_label_com_lixo_e_banco_na_v3_nao_pode_derrubar_um_rollback_valido(self):
        # banco na V3 (nada a desfazer) e label ilegivel: o certo e tratar como "sem label" (3) e subir a :anterior; o que nao pode e
        # a aritmetica do bash tratar "abc" como variavel (vale 0) e recusar um rollback sem risco nenhum
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="3", FAKE_FLYWAY_ROTULO="abc")
        r = self.deploy(a)
        self.assertIn("nada a desfazer", r.stdout + r.stderr)
        self.assertIn("Rollback ok", r.stdout)

    def test_qa_label_com_lixo_e_banco_na_v5_nao_roda_a_volta_com_base_em_lixo(self):
        # label "abc" vira 0 na aritmetica: a volta roda "por acaso" certo. O comportamento aceitavel e rodar a volta (tratado como 3) ou recusar
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="5", FAKE_FLYWAY_ROTULO="abc")
        r = self.deploy(a)
        ev = self.eventos(a)
        rodou_volta = "VOLTA_F2A assistente_pessoal" in ev
        subiu = f"UP assistente-java {ANTERIOR_V3}" in ev
        # nunca subir a anterior sem a volta
        self.assertTrue(rodou_volta or not subiu, r.stdout)

    def test_qa_label_com_expressao_aritmetica_nao_executa_comando(self):
        # ((aplicada <= alvo)) avalia o conteudo do label: x[$(cmd)] executaria cmd. O label vem da imagem, mas a leitura nao pode executa-lo
        marca = Path(tempfile.gettempdir()) / f"qa_rotulo_executado_{os.getpid()}"
        marca.unlink(missing_ok=True)
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="3", FAKE_FLYWAY_ROTULO=f"x[$(touch {marca.as_posix()})]")
        self.deploy(a)
        executou = marca.exists()
        marca.unlink(missing_ok=True)
        self.assertFalse(executou, "o label foi avaliado como expressao aritmetica do bash e executou o comando embutido")

    def test_qa_label_vazio_e_tratado_como_sem_label(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="5", FAKE_FLYWAY_ROTULO="")
        r = self.deploy(a)
        self.assertIn("VOLTA_F2A assistente_pessoal", self.eventos(a), r.stdout)

    def test_qa_label_maior_que_o_banco_nao_mexe_em_nada(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="3", FAKE_FLYWAY_ROTULO="9")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Rollback ok", r.stdout)

    def test_qa_label_com_zeros_a_esquerda_nao_vira_octal(self):
        # bash: 08 e 09 sao invalidos em aritmetica (octal): "((5 <= 08))" da erro. Label "05" = 5 em octal tambem
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="5", FAKE_FLYWAY_ROTULO="08")
        r = self.deploy(a)
        ev = self.eventos(a)
        self.assertTrue("VOLTA_F2A assistente_pessoal" in ev or f"UP assistente-java {ANTERIOR_V3}" not in ev, r.stdout + r.stderr)

    def test_qa_banco_sem_flyway_schema_history_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_LEITURA_FALHA="1")
        r = self.deploy(a)
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V3}", self.eventos(a))
        self.assertNotIn("Rollback ok", r.stdout)

    def test_qa_versao_lida_com_lixo_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V3)
        (a.dir / "flyway_assistente_pessoal").write_text("5.1\n", encoding="utf-8")
        r = self.deploy(a)
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V3}", self.eventos(a))
        self.assertNotIn("Rollback ok", r.stdout)

    def test_qa_versao_vazia_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V3)
        (a.dir / "flyway_assistente_pessoal").write_text("\n", encoding="utf-8")
        r = self.deploy(a)
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V3}", self.eventos(a))

    def test_qa_a_volta_roda_uma_vez_e_o_script_e_o_mesmo_arquivo_do_repo(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="5")
        self.deploy(a)
        self.assertEqual(self.eventos(a).count("VOLTA_F2A assistente_pessoal"), 1)


if __name__ == "__main__":
    unittest.main()
