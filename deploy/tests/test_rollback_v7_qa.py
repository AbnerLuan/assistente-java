"""QA da F3a: banco na V7 com a :anterior de qualquer label (6, 5, 3, sem label, lixo, injecao) e bancos sem elo na tabela de compatibilidade."""
import unittest

from falsos import Ambiente  # noqa: F401
from falsos_f1c import JAVA_SHA, Troca

BASE = "ghcr.io/abnerluan/assistente-java:"


class RollbackDoBancoNaV7(Troca):
    def cenario(self, anterior, **env):
        a = self.preparar(sqlite=False, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_SAUDE_NOVA="unhealthy", FAKE_SAUDE_ANTIGA="healthy", **env)
        a.imagem("assistente-java:atual", anterior)
        a.imagem("assistente-java:anterior", "JAVA-MAIS-ANTIGA")
        (a.dir / "rodando" / "assistente-java").write_text(anterior, encoding="utf-8")
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        return a

    def test_ca_f3_rollback_v7_anterior_sem_label_vale_3_e_roda_a_volta_da_f2a(self):
        a = self.cenario(BASE + "antes-f1c", FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertIn("VOLTA_F2A assistente_pessoal", self.eventos(a), r.stdout)
        self.assertIn("conta como 6", r.stdout)
        self.assertIn("conta como 5", r.stdout)

    def test_ca_f3_rollback_v7_label_lixo_vale_3_e_nao_executa_o_texto(self):
        for lixo in ("abc", "6; touch /tmp/pwn_qa", "$(touch /tmp/pwn_qa)", "6 7", "-1", "0x10"):
            with self.subTest(lixo=lixo):
                a = self.cenario(BASE + "antes-fw6", FAKE_FLYWAY_APLICADA="7", FAKE_FLYWAY_ROTULO=lixo)
                r = self.deploy(a)
                self.assertIn("VOLTA_F2A assistente_pessoal", self.eventos(a), r.stdout)
                self.assertNotIn("pwn_qa", " ".join(self.eventos(a)))

    def test_ca_f3_rollback_v7_label_com_zeros_a_esquerda_6_vale_6(self):
        a = self.cenario(BASE + "antes-fw6", FAKE_FLYWAY_APLICADA="007", FAKE_FLYWAY_ROTULO="06")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a), r.stdout)
        self.assertIn("Rollback ok", r.stdout)

    def test_ca_f3_rollback_v7_anterior_tambem_na_7_nada_a_desfazer(self):
        a = self.cenario(BASE + "antes-fw7", FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)

    def test_ca_f3_rollback_banco_na_6_e_anterior_na_7_nada_a_desfazer(self):
        a = self.cenario(BASE + "antes-fw7", FAKE_FLYWAY_APLICADA="6")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Rollback ok", r.stdout)

    def test_ca_f3_rollback_banco_na_40_sem_elo_recusa_mesmo_com_anterior_6(self):
        a = self.cenario(BASE + "antes-fw6", FAKE_FLYWAY_APLICADA="40")
        envp = a.pasta / ".env"
        envp.write_text(envp.read_text(encoding="utf-8") + "ADMIN_PASSWORD=senha-sintetica-do-env\n", encoding="utf-8", newline="\n")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("não há script de volta", r.stdout)
        self.assertNotIn(f"UP assistente-java {BASE}antes-fw6", self.eventos(a))

    def test_ca_f3_rollback_leitura_da_versao_do_banco_lixo_recusa(self):
        a = self.cenario(BASE + "antes-fw6", FAKE_FLYWAY_APLICADA="7; echo x")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertNotIn(f"UP assistente-java {BASE}antes-fw6", self.eventos(a))


if __name__ == "__main__":
    unittest.main()
