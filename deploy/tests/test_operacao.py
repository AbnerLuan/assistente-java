"""Spec 18d, CA18.35 e CA18.36: backup.sh, restaurar.sh, contar.sh e o runbook (deploy/vps/README.md).

Interface: backup.sh (BACKUP_DESTINO, BACKUP_DIAS, ASSISTENTE_JAVA_PASTA; HC_BACKUP_URL do .env) roda dentro do
assistente-java `sh -euc` com sqlite3 `.backup`; restaurar.sh <tar.gz> [evolution.sql.gz]; contar.sh <memoria.db>
(sqlite3 na PATH; sh puro, tambem serve por `docker compose exec -T ... sh -s -- /dados/memoria.db < contar.sh`).
"""
import gzip
import json
import os
import sqlite3
import tarfile
import time
import unittest
from pathlib import Path

from falsos import RAIZ, VPS, ler
from falsos18d import HC_BACKUP, Ambiente18d, TesteComBash, posix


def criar_banco(caminho: Path, linhas=3):
    c = sqlite3.connect(caminho)
    c.execute("CREATE TABLE conversa (id INTEGER PRIMARY KEY, jid TEXT)")
    c.execute("CREATE TABLE mensagem (id INTEGER PRIMARY KEY, texto TEXT)")
    for t in ("fato", "perfil", "lembrete", "agente", "servico", "admin"):
        c.execute(f"CREATE TABLE {t} (id INTEGER PRIMARY KEY)")
    c.execute("CREATE TABLE atendimento_pedido (id INTEGER PRIMARY KEY)")
    for i in range(linhas):
        c.execute("INSERT INTO conversa(jid) VALUES (?)", (f"jid-{i}",))
        c.execute("INSERT INTO mensagem(texto) VALUES ('x')")
    c.execute("INSERT INTO fato DEFAULT VALUES")
    c.commit()
    c.close()


def contagem_do_python(banco: Path) -> str:
    """O mesmo calculo do py:deploy/contar.py (commit 2615734), para comparar a saida byte a byte."""
    conn = sqlite3.connect(f"file:{banco.as_posix()}?mode=ro", uri=True)
    existentes = {l[0] for l in conn.execute("SELECT name FROM sqlite_master WHERE type = 'table'")}
    tabelas = ("conversa", "mensagem", "fato", "perfil", "lembrete", "agente", "servico", "admin",
               "atendimento_conversa", "atendimento_evento", "atendimento_pedido", "bloqueio_contato")
    contagem = {t: conn.execute(f"SELECT count(*) FROM {t}").fetchone()[0] for t in tabelas
                if t in existentes or not t.startswith(("atendimento_", "bloqueio_"))}
    pasta = banco.with_name("memoria")
    contagem["arquivos_em_memoria/"] = sum(1 for p in pasta.rglob("*") if p.is_file()) if pasta.is_dir() else 0
    conn.close()
    return json.dumps(contagem, sort_keys=True)


class Base(TesteComBash):
    def preparar(self, script):
        self.assertTrue((VPS / script).exists(), f"deploy/vps/{script} ainda nao existe (spec 18d, D15)")
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        criar_banco(a.dados / "memoria.db")
        (a.dados / "memoria").mkdir()
        (a.dados / "memoria" / "nota.txt").write_text("n", encoding="utf-8")
        return a


class CA18_35_Backup(Base):
    def backup(self, a, **env):
        return a.rodar(a.vps("backup.sh"), env=env)

    def test_CA18_35_1_gera_o_tar_com_banco_integro_e_o_dump(self):
        a = self.preparar("backup.sh")
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        tars = list(a.destino.glob("assistente-*.tar.gz"))
        dumps = list(a.destino.glob("evolution-*.sql.gz"))
        self.assertEqual((len(tars), len(dumps)), (1, 1))
        self.assertRegex(tars[0].name, r"^assistente-\d{8}-\d{6}\.tar\.gz$")
        extra = a.tmp / "extraido"
        with tarfile.open(tars[0]) as t:
            self.assertIn("./memoria.db", t.getnames())
            t.extractall(extra, filter="data")
        c = sqlite3.connect(extra / "memoria.db")
        self.assertEqual(c.execute("PRAGMA integrity_check").fetchone()[0], "ok")
        self.assertEqual(c.execute("SELECT count(*) FROM conversa").fetchone()[0], 3)
        c.close()
        self.assertTrue((extra / "memoria" / "nota.txt").exists())
        self.assertIn("-- dump", gzip.open(dumps[0], "rt").read())
        self.assertEqual(list(a.destino.glob("*.parcial")), [])

    def test_CA18_35_2_sucesso_pinga_o_hc_backup(self):
        a = self.preparar("backup.sh")
        self.backup(a)
        pings = [l for l in a.chamadas() if l.startswith("curl ") and HC_BACKUP in l]
        self.assertEqual(len(pings), 1, pings)
        self.assertNotIn("/fail", pings[0])

    def test_CA18_35_3_falha_no_meio_remove_o_parcial_e_pinga_fail(self):
        a = self.preparar("backup.sh")
        r = self.backup(a, FAKE_DUMP_FALHA="1")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertEqual(list(a.destino.glob("*.parcial")), [])
        self.assertFalse(list(a.destino.glob("evolution-*")))
        self.assertTrue([l for l in a.chamadas() if l.startswith("curl ") and f"{HC_BACKUP}/fail" in l])

    def test_CA18_35_4_falha_do_banco_tambem_pinga_fail(self):
        a = self.preparar("backup.sh")
        r = self.backup(a, FAKE_BACKUP_FALHA="1")
        self.assertEqual(r.returncode, 1)
        self.assertEqual(list(a.destino.glob("*.parcial")), [])
        self.assertTrue([l for l in a.chamadas() if f"{HC_BACKUP}/fail" in l])

    def test_CA18_35_5_guarda_14_dias(self):
        a = self.preparar("backup.sh")
        a.destino.mkdir()
        velho = a.destino / "assistente-20260101-030000.tar.gz"
        novo = a.destino / "assistente-20261120-030000.tar.gz"
        for f in (velho, novo):
            f.write_bytes(b"x")
        passado = time.time() - 20 * 86400
        os.utime(velho, (passado, passado))
        self.assertEqual(self.backup(a).returncode, 0)
        self.assertFalse(velho.exists())
        self.assertTrue(novo.exists())

    def test_CA18_35_6_so_o_pessoal_sem_age_nem_atendimento(self):
        a = self.preparar("backup.sh")
        a.escrever_env((a.pasta / ".env").read_text(encoding="utf-8")
                       + "COMPOSE_PROFILES=atendimento\nBACKUP_AGE_RECIPIENT=age1xxxx\n")
        self.assertEqual(self.backup(a).returncode, 0)
        self.assertFalse(list(a.destino.glob("*.age")) or list(a.destino.glob("atendimento-*")))
        self.assertFalse([l for l in a.chamadas("docker") if "atendimento" in l])
        texto = ler(VPS / "backup.sh")
        self.assertIn("sqlite3 /dados/memoria.db", texto)
        self.assertNotIn("age -r", texto)


class CA18_35_ContarERestaurar(Base):
    def test_CA18_35_7_contar_da_a_mesma_saida_do_python(self):
        a = self.preparar("contar.sh")
        r = a.rodar(a.vps("contar.sh"), posix(a.dados / "memoria.db"))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        esperado = contagem_do_python(a.dados / "memoria.db")
        self.assertEqual(r.stdout.strip(), esperado)
        self.assertIn('"arquivos_em_memoria/": 1', esperado)

    def test_CA18_35_8_contar_sem_a_pasta_memoria(self):
        a = self.preparar("contar.sh")
        (a.dados / "memoria" / "nota.txt").unlink()
        (a.dados / "memoria").rmdir()
        r = a.rodar(a.vps("contar.sh"), posix(a.dados / "memoria.db"))
        self.assertEqual(r.stdout.strip(), contagem_do_python(a.dados / "memoria.db"))

    def test_CA18_35_9_restaurar_guarda_o_anterior(self):
        a = self.preparar("restaurar.sh")
        # o backup de um banco "do passado" (2 conversas); o atual tem 3
        origem = a.tmp / "origem"
        origem.mkdir()
        criar_banco(origem / "memoria.db", linhas=2)
        arq = a.tmp / "assistente-20261101-030000.tar.gz"
        with tarfile.open(arq, "w:gz") as t:
            t.add(origem / "memoria.db", arcname="./memoria.db")
        r = a.rodar(a.vps("restaurar.sh"), posix(arq))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        c = sqlite3.connect(a.dados / "memoria.db")
        self.assertEqual(c.execute("SELECT count(*) FROM conversa").fetchone()[0], 2)
        c.close()
        anteriores = list(a.dados.glob("anterior-*"))
        self.assertEqual(len(anteriores), 1)
        c = sqlite3.connect(anteriores[0] / "memoria.db")
        self.assertEqual(c.execute("SELECT count(*) FROM conversa").fetchone()[0], 3)
        c.close()
        self.assertTrue((anteriores[0] / "memoria" / "nota.txt").exists())
        log = "\n".join(a.chamadas("docker"))
        self.assertIn(" stop assistente-java", log)
        self.assertIn(" up -d assistente-java", log)

    def test_CA18_35_10_restaurar_recusa_arquivo_sem_banco(self):
        a = self.preparar("restaurar.sh")
        arq = a.tmp / "ruim.tar.gz"
        with tarfile.open(arq, "w:gz") as t:
            t.add(a.dados / "memoria" / "nota.txt", arcname="./outra.txt")
        r = a.rodar(a.vps("restaurar.sh"), posix(arq))
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("memoria.db", r.stdout + r.stderr)
        self.assertFalse(list(a.dados.glob("anterior-*")))
        self.assertFalse([l for l in a.chamadas("docker") if " stop " in l])

    def test_CA18_35_11_restaurar_com_a_evolution(self):
        a = self.preparar("restaurar.sh")
        origem = a.tmp / "origem"
        origem.mkdir()
        criar_banco(origem / "memoria.db", linhas=1)
        arq = a.tmp / "assistente-x.tar.gz"
        with tarfile.open(arq, "w:gz") as t:
            t.add(origem / "memoria.db", arcname="./memoria.db")
        dump = a.tmp / "evolution-x.sql.gz"
        dump.write_bytes(gzip.compress(b"select 1;"))
        r = a.rodar(a.vps("restaurar.sh"), posix(arq), posix(dump))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        log = "\n".join(a.chamadas("docker"))
        self.assertIn(" stop evolution", log)
        self.assertIn("psql", log)
        self.assertIn(" start evolution", log)


    def test_CA18_35_12_restaurar_recusa_com_container_de_outra_pilha_rodando(self):
        a = self.preparar("restaurar.sh")
        arq = a.tmp / "assistente-y.tar.gz"
        with tarfile.open(arq, "w:gz") as t:
            t.add(a.dados / "memoria.db", arcname="./memoria.db")
        r = a.rodar(a.vps("restaurar.sh"), posix(arq), env={"FAKE_RODANDO_PROJ": "assistente"})
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("assistente", r.stdout + r.stderr)
        self.assertFalse([l for l in a.chamadas("docker") if " stop " in l or " run " in l])
        self.assertFalse(list(a.dados.glob("anterior-*")))


class CA18_36_Runbook(unittest.TestCase):
    def test_CA18_36_1_runbook_tem_os_itens_minimos(self):
        readme = VPS / "README.md"
        self.assertTrue(readme.exists(), "deploy/vps/README.md ainda nao existe (spec 18d)")
        t = readme.read_text(encoding="utf-8")
        obrigatorios = [
            "trocar.sh ida", "trocar.sh volta",                                  # a ida e a volta
            "down -v", "volume rm", "volume prune",                              # a proibicao
            "install -m 600", "/opt/assistente/.env",                           # a copia do .env
            'command="/opt/assistente-java/deploy/vps/atualizar-java.sh"',      # a linha do authorized_keys
            "docker login ghcr.io", "read:packages",
            "id_ed25519_java", "github-assistente-java", "git clone",
            "docker volume ls --filter name=assistente_", "docker network ls",
            "VPS_HOST", "VPS_USER", "VPS_SSH_KEY", "VPS_KNOWN_HOSTS", "SMOKE_USUARIO", "SMOKE_SENHA",
            "PYTHON_REPO_KEY", "SMOKE_URL",                                      # os secrets
            "ESTADO=preparado", "baixar-backup.ps1", "docker stats",
            "restaurar.sh", "monitorar.sh", "backup.sh", "contar.sh",
            "systemctl disable assistente", "systemctl enable assistente", "pilha",
        ]
        faltando = [o for o in obrigatorios if o not in t]
        self.assertEqual(faltando, [])
        self.assertGreaterEqual(t.count("- [ ]"), 7, "o checklist pre-troca tem 7 itens")


if __name__ == "__main__":
    unittest.main()
