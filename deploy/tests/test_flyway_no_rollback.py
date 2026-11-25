"""Spec F2a (achado da revisão): o rollback do atualizar-java.sh não sobe a :anterior sobre um schema que ela não entende.

A imagem nova aplicou a V4 e a V5 e não ficou saudável; a :anterior (F1c, V3) só pode subir depois do voltar-f2a.sql. docker, git e flock FALSOS
(falsos_f1c.py). O label br.com.confirmia.flyway da imagem é o do Dockerfile (conferido contra db/migration aqui).
"""
import re
import unittest
from pathlib import Path

from falsos import SHA, Ambiente, _escrever  # noqa: F401
from falsos_f1c import ANTIGA, JAVA_SHA, Troca

RAIZ = Path(__file__).resolve().parents[2]
ANTERIOR_V3 = "ghcr.io/abnerluan/assistente-java:antes-fw3"
ANTERIOR_V5 = "ghcr.io/abnerluan/assistente-java:antes-fw5"


class Label(unittest.TestCase):
    def test_o_label_do_dockerfile_e_a_maior_migracao_do_flyway(self):
        maior = max(int(m.group(1)) for f in (RAIZ / "src/main/resources/db/migration").glob("V*__*.sql")
                    if (m := re.match(r"V(\d+)__", f.name)))
        rotulo = re.search(r'^LABEL br\.com\.confirmia\.flyway="(\d+)"', (RAIZ / "Dockerfile").read_text(encoding="utf-8"), re.M)
        self.assertIsNotNone(rotulo, "o Dockerfile precisa do label br.com.confirmia.flyway")
        self.assertEqual(int(rotulo.group(1)), maior)


class RollbackComSchemaAFrente(Troca):
    def cenario(self, anterior, **env):
        """PESSOAL já no PostgreSQL com a imagem `anterior`; o deploy traz a imagem nova, que não fica saudável."""
        a = self.preparar(sqlite=False, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_SAUDE_NOVA="unhealthy", FAKE_SAUDE_ANTIGA="healthy", **env)
        a.imagem("assistente-java:atual", anterior)
        a.imagem("assistente-java:anterior", "JAVA-MAIS-ANTIGA")
        (a.dir / "rodando" / "assistente-java").write_text(anterior, encoding="utf-8")
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        return a

    def ups(self, a):
        return [e for e in self.eventos(a) if e.startswith("UP assistente-java ")]

    def test_banco_na_v5_e_anterior_na_v3_roda_a_volta_antes_de_subir_a_anterior(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="5")
        r = self.deploy(a)
        ev = self.eventos(a)
        self.assertIn("VOLTA_F2A assistente_pessoal", ev, r.stdout)
        volta = ev.index("VOLTA_F2A assistente_pessoal")
        self.assertEqual(ev[volta + 1:].count(f"UP assistente-java {ANTERIOR_V3}"), 1, ev)
        self.assertLess(volta, ev.index(f"UP assistente-java {ANTERIOR_V3}", len([e for e in ev[:volta] if e.startswith("UP")])), ev)
        self.assertIn("voltar-f2a.sql aplicado em pessoal", r.stdout)
        self.assertIn("devolve tenant_id nos SELECT *", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V3)

    def test_anterior_que_ja_traz_a_v5_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V5, FAKE_FLYWAY_APLICADA="5")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)

    def test_diferenca_sem_script_de_volta_falha_alto_e_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="4")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertEqual(self.ups(a), [e for e in self.ups(a) if JAVA_SHA in e], "a anterior não pode subir")
        self.assertIn("não há script de volta", r.stdout)
        self.assertIn("Restaure o backup anterior à migração", r.stdout)
        self.assertNotIn("Rollback ok", r.stdout)

    def test_banco_ilegivel_falha_alto_e_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_LEITURA_FALHA="1")
        r = self.deploy(a)
        self.assertIn("não consegui ler a versão do schema", r.stdout)
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V3}", self.eventos(a))
        self.assertNotIn("Rollback ok", r.stdout)

    def test_volta_que_falha_nao_sobe_a_anterior_e_manda_restaurar_o_backup(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="5", FAKE_VOLTA_FALHA="1")
        r = self.deploy(a)
        self.assertIn("o voltar-f2a.sql falhou", r.stdout)
        self.assertIn("restaure o backup", r.stdout.lower().replace("restaure", "restaure"))
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V3}", self.eventos(a))
        self.assertNotIn("Rollback ok", r.stdout)

    # --- F2b: a V6 so acrescenta as funcoes de resolucao do cliente (e um papel); a imagem da F2a (V5) roda igual sobre ela ---

    def test_banco_na_v6_e_anterior_na_v5_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V5, FAKE_FLYWAY_APLICADA="6")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Schema de pessoal na versão 6", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V5)

    def test_banco_na_v6_e_anterior_na_v3_roda_a_volta_da_f2a_antes_de_subir_a_anterior(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="6")
        r = self.deploy(a)
        ev = self.eventos(a)
        self.assertIn("VOLTA_F2A assistente_pessoal", ev, r.stdout)
        self.assertIn("voltar-f2a.sql aplicado em pessoal", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V3)

    def test_banco_na_v7_ou_alem_continua_sem_volta_e_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V5, FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("não há script de volta", r.stdout)
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V5}", self.eventos(a))
        self.assertNotIn("Rollback ok", r.stdout)


class PapelDoResolvedorAntesDeSubir(Troca):
    """Spec F2b: a imagem com a V6 precisa do papel assistente_resolvedor; sem a troca do banco, o atualizar-java.sh o garante ANTES de trocar qualquer tag."""

    def cenario(self, **env):
        a = self.preparar(sqlite=False, **env)
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        return a

    def test_imagem_com_a_v6_cria_o_papel_antes_de_subir(self):
        a = self.cenario(FAKE_FLYWAY_ROTULO="6")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout)
        self.assertIn("papel assistente_resolvedor", r.stdout)
        self.assertIn("CREATE ROLE assistente_resolvedor NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS;", self.sql(a))
        self.assertIn("GRANT assistente_resolvedor TO assistente_pessoal_dono;", self.sql(a))
        # antes de subir a imagem nova
        chamadas = a.chamadas()
        psql = next(i for i, c in enumerate(chamadas) if " psql " in c)
        subida = next(i for i, c in enumerate(chamadas) if " up " in c and "assistente-java" in c)
        self.assertLess(psql, subida)

    def test_imagem_sem_a_v6_nao_mexe_no_papel(self):
        a = self.cenario(FAKE_FLYWAY_ROTULO="5")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout)
        self.assertNotIn("assistente_resolvedor", self.sql(a))
        self.assertNotIn("papel assistente_resolvedor", r.stdout)

    def test_falha_ao_criar_o_papel_recusa_o_deploy_sem_trocar_nenhuma_tag(self):
        a = self.cenario(FAKE_FLYWAY_ROTULO="6", FAKE_PG_FORA="1")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("postgres-assistente.sh falhou", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA, "nenhuma tag foi trocada")
        self.assertNotIn(f"UP assistente-java {JAVA_SHA}", self.eventos(a))


if __name__ == "__main__":
    unittest.main()
