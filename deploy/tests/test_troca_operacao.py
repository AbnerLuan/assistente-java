"""Spec F1c, D10 (CAF1c.4/5, escopo 7): backup.sh (pg_dump dos dois bancos novos), restaurar.sh (dump do PostgreSQL) e contar.sh (todas as tabelas)
com o marcador .banco-pg; sem ele, o comportamento de sempre (SQLite). docker, age e psql FALSOS; nenhum dado real.

Tambem confere o compose da troca: as variaveis do datasource (os nomes que a aplicacao le), o postgres healthy antes e a soma dos mem_limit.
"""
import gzip
import tarfile
import tempfile
import unittest
from pathlib import Path

from falsos import VPS, _escrever, ler
from falsos18d import Ambiente18d, TesteComBash
from falsos19 import marcar
from falsos_f1c import SENHAS, Troca
from test_compose import ENV_ATEND_SINTETICO, ENV_SINTETICO, MB, compose_config
from test_operacao import FAKE_AGE, criar_banco

SERVICO_ATEND = "assistente-java-atendimento"


def marcar_pg(pasta, *instalacoes):
    linhas = "".join(f"{i} 2026-11-25T10:00:00 abc pre-pg-20261125-100000.db\n" for i in instalacoes)
    (Path(pasta) / ".banco-pg").write_text(linhas, encoding="utf-8", newline="\n")


class BaseBackup(TesteComBash):
    def preparar(self, pg=("pessoal",), atendimento=False, recipiente=True):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        criar_banco(a.dados / "memoria.db")
        (a.dados / "memoria").mkdir()
        (a.dados / "memoria" / "nota.txt").write_text("n", encoding="utf-8")
        env = (a.pasta / ".env").read_text(encoding="utf-8") + ("BACKUP_AGE_RECIPIENT=age1xxxx\n" if recipiente else "")
        a.escrever_env(env)
        _escrever(a.bin / "age", FAKE_AGE)
        if atendimento:
            marcar(a.pasta, "ligado")
        if pg:
            marcar_pg(a.pasta, *pg)
        return a

    def backup(self, a, **env):
        return a.rodar(a.vps("backup.sh"), env=env)


class CAF1c_Backup(BaseBackup):
    def test_pessoal_no_postgres_gera_o_dump_cifrado_e_o_tar_so_da_memoria(self):
        a = self.preparar()
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        dumps = list(a.destino.glob("assistente-pg-*.sql.gz.age"))
        self.assertEqual(len(dumps), 1, list(a.destino.glob("*")))
        self.assertRegex(dumps[0].name, r"^assistente-pg-\d{8}-\d{6}\.sql\.gz\.age$")
        self.assertTrue(dumps[0].read_bytes().startswith(b"FAKE-AGE\n"))
        aberto = a.tmp / "dump.sql.gz"
        aberto.write_bytes(dumps[0].read_bytes().split(b"\n", 1)[1])
        self.assertIn(b"-- dump sintetico", gzip.decompress(aberto.read_bytes()))
        # o dump sai pelo superusuario do container, so do banco novo, sem senha em argumento
        pg = [l for l in a.chamadas("docker") if "pg_dump" in l]
        self.assertEqual(len([l for l in pg if "assistente_pessoal" in l]), 1, pg)
        self.assertTrue(all("-U evolution" in l and "--clean --if-exists" in l for l in pg))
        for senha in SENHAS.values():
            self.assertNotIn(senha, "\n".join(a.chamadas()))
        # o tar leva a pasta memoria/ e NAO o SQLite parado do volume
        tars = list(a.destino.glob("assistente-*.tar.gz"))
        self.assertEqual(len(tars), 1)
        with tarfile.open(tars[0]) as t:
            nomes = t.getnames()
        self.assertNotIn("./memoria.db", nomes)
        self.assertIn("./memoria/nota.txt", nomes)

    def test_sem_a_chave_o_dump_sai_aberto_com_aviso_como_o_da_evolution(self):
        a = self.preparar(recipiente=False)
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(list(a.destino.glob("assistente-pg-*.sql.gz"))), 1)
        self.assertIn("WARNING", r.stderr)
        self.assertIn("pessoal", r.stderr)

    def test_com_o_atendimento_ligado_os_dois_dumps_saem_cifrados(self):
        a = self.preparar(pg=("pessoal", "atendimento"), atendimento=True)
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(list(a.destino.glob("assistente-pg-*.sql.gz.age"))), 1)
        self.assertEqual(len(list(a.destino.glob("atendimento-pg-*.sql.gz.age"))), 1)
        self.assertEqual(list(a.destino.glob("atendimento-pg-*.sql.gz")), [])
        pg = [l for l in a.chamadas("docker") if "pg_dump" in l]
        self.assertEqual(sorted(l.rsplit(" ", 1)[1] for l in pg if "assistente_" in l), ["assistente_atendimento", "assistente_pessoal"])

    def test_atendimento_ligado_sem_a_chave_nao_grava_nada_aberto(self):
        a = self.preparar(pg=("pessoal", "atendimento"), atendimento=True, recipiente=False)
        r = self.backup(a)
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertEqual(list(a.destino.glob("*pg*")), [])

    def test_dump_que_falha_nao_deixa_parcial_e_pinga_o_fail(self):
        a = self.preparar()
        r = self.backup(a, FAKE_DUMP_FALHA="1")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertEqual(list(a.destino.glob("*.parcial")), [])
        self.assertEqual(list(a.destino.glob("assistente-pg-*")), [])

    def test_instalacao_ainda_no_sqlite_segue_com_o_backup_de_sempre(self):
        a = self.preparar(pg=())
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(list(a.destino.glob("*-pg-*")), [])
        with tarfile.open(next(a.destino.glob("assistente-*.tar.gz"))) as t:
            self.assertIn("./memoria.db", t.getnames())
        self.assertFalse([l for l in a.chamadas("docker") if "pg_dump" in l and "assistente_" in l])

    def test_limpeza_de_14_dias_cobre_os_dumps_novos(self):
        import os
        import time
        a = self.preparar()
        a.destino.mkdir()
        velho = a.destino / "assistente-pg-20260101-030000.sql.gz.age"
        velho2 = a.destino / "atendimento-pg-20260101-030000.sql.gz.age"
        for f in (velho, velho2):
            f.write_bytes(b"x")
            passado = time.time() - 20 * 86400
            os.utime(f, (passado, passado))
        self.assertEqual(self.backup(a).returncode, 0)
        self.assertFalse(velho.exists() or velho2.exists())


class CAF1c_Restaurar(BaseBackup):
    def restaurar(self, a, arquivo, **env):
        env.setdefault("AGE_IDENTIDADE", str(a.tmp / "chave.txt"))
        (a.tmp / "chave.txt").write_text("AGE-SECRET-KEY-SINTETICA\n", encoding="utf-8")
        from falsos import posix
        return a.rodar(a.vps("restaurar.sh"), posix(arquivo), env=env)

    def dump(self, a, nome, texto=b"select 1;\n"):
        f = a.tmp / nome
        f.write_bytes(gzip.compress(texto))
        return f

    def test_restaura_o_dump_do_pessoal_no_banco_novo(self):
        a = self.preparar()
        r = self.restaurar(a, self.dump(a, "assistente-pg-20261125-030000.sql.gz"))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        docker = "\n".join(a.chamadas("docker"))
        self.assertIn(" stop assistente-java", docker)
        psql = [l for l in a.chamadas("docker") if " psql " in l]
        self.assertTrue(any("-d assistente_pessoal" in l and "-f -" in l and "-U evolution" in l for l in psql), psql)
        self.assertIn(" up -d --no-deps assistente-java", docker)
        # nao mexeu no SQLite do volume
        self.assertTrue((a.dados / "memoria.db").exists())
        self.assertFalse(list(a.dados.glob("anterior-*")))

    def test_restaura_o_dump_cifrado_do_atendimento(self):
        a = self.preparar(pg=("pessoal", "atendimento"), atendimento=True)
        cifrado = a.tmp / "atendimento-pg-20261125-030000.sql.gz.age"
        cifrado.write_bytes(b"FAKE-AGE\n" + gzip.compress(b"select 1;\n"))
        r = self.restaurar(a, cifrado)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        docker = "\n".join(a.chamadas("docker"))
        self.assertIn(f"stop {SERVICO_ATEND}", docker)
        self.assertTrue(any("-d assistente_atendimento" in l and "-f -" in l for l in a.chamadas("docker")))

    def test_dump_de_instalacao_que_nao_esta_no_postgres_e_recusado(self):
        a = self.preparar(pg=())
        r = self.restaurar(a, self.dump(a, "assistente-pg-20261125-030000.sql.gz"))
        self.assertEqual(r.returncode, 1)
        self.assertIn("não está no PostgreSQL", r.stdout + r.stderr)
        self.assertFalse([l for l in a.chamadas("docker") if " stop " in l])

    def test_dump_que_nao_e_gzip_e_recusado_sem_parar_nada(self):
        a = self.preparar()
        ruim = a.tmp / "assistente-pg-ruim.sql.gz"
        ruim.write_bytes(b"isto nao e gzip")
        r = self.restaurar(a, ruim)
        self.assertEqual(r.returncode, 1)
        self.assertFalse([l for l in a.chamadas("docker") if " stop " in l])

    def test_tar_de_instalacao_no_postgres_restaura_so_a_memoria(self):
        a = self.preparar()
        origem = a.tmp / "origem"
        (origem / "memoria").mkdir(parents=True)
        (origem / "memoria" / "outra.txt").write_text("o", encoding="utf-8")
        arq = a.tmp / "assistente-20261125-030000.tar.gz"
        with tarfile.open(arq, "w:gz") as t:
            t.add(origem / "memoria", arcname="./memoria")
        r = self.restaurar(a, arq)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        # o SQLite parado do volume nao foi mexido e a memoria anterior foi guardada
        self.assertTrue((a.dados / "memoria.db").exists())
        self.assertTrue((a.dados / "memoria" / "outra.txt").exists())
        anteriores = list(a.dados.glob("anterior-*"))
        self.assertEqual(len(anteriores), 1)
        self.assertFalse((anteriores[0] / "memoria.db").exists())
        self.assertTrue((anteriores[0] / "memoria" / "nota.txt").exists())


class CAF1c_Contar(Troca):
    def contar(self, a, *args, **env):
        return a.rodar(a.pasta / "deploy" / "vps" / "contar.sh", *args, env=env)

    def test_conta_todas_as_tabelas_do_banco_novo_e_os_arquivos_da_memoria(self):
        a = self.preparar()
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        r = self.contar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(r.stdout.strip(), '{"arquivos_em_memoria/": 2, "conversa": 3, "log_servidor": 40, "mensagem": 12}')
        psql = [l for l in a.chamadas("docker") if " psql " in l]
        self.assertEqual(len(psql), 1)
        self.assertIn("-U evolution -d assistente_pessoal", psql[0])
        # a consulta conta cada tabela do schema public e, desde a F4a, as do schema equipe, sem lista fixa de nomes (tabela nova entra sozinha)
        self.assertIn("query_to_xml", psql[0])
        self.assertIn("table_schema IN ('public', 'equipe')", psql[0])
        self.assertNotIn(" conversa", psql[0].split("-c", 1)[1].split("FROM")[0])

    def test_o_atendimento_conta_o_banco_dele_com_o_profile(self):
        a = self.preparar(atendimento=True)
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc x.db\natendimento 2026-11-25T10:00:00 abc x.db\n",
                                           encoding="utf-8", newline="\n")
        r = self.contar(a, "assistente-java-atendimento")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        psql = [l for l in a.chamadas("docker") if " psql " in l]
        self.assertIn("-d assistente_atendimento", psql[0])
        self.assertIn("--profile atendimento-java", psql[0])

    def test_sem_a_linha_da_instalacao_conta_pelo_sqlite_como_antes(self):
        a = self.preparar()
        r = self.contar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        docker = "\n".join(a.chamadas("docker"))
        self.assertIn("sh -s -- /dados/memoria.db", docker)
        self.assertNotIn(" psql ", docker)


class CAF1c_Compose(unittest.TestCase):
    """O compose da troca: o que a aplicacao recebe para falar com o PostgreSQL e o que o postgres ganha."""

    VARIAVEIS = ["ASSISTENTE_DB_URL", "ASSISTENTE_DB_USUARIO", "ASSISTENTE_DB_SENHA", "ASSISTENTE_DB_DONO_USUARIO", "ASSISTENTE_DB_DONO_SENHA",
                 "ASSISTENTE_FUSO"]

    @classmethod
    def setUpClass(cls):
        import shutil
        cls.tmp = Path(tempfile.mkdtemp(prefix="tf1c-compose-"))
        cls.projeto = cls.tmp / "assistente-java"
        (cls.projeto / "deploy").mkdir(parents=True)
        shutil.copytree(VPS, cls.projeto / "deploy" / "vps", ignore=shutil.ignore_patterns("*.sh"))
        env = ENV_SINTETICO + "".join(f"{k}={v}\n" for k, v in SENHAS.items())
        (cls.projeto / ".env").write_text(env, encoding="utf-8")
        (cls.projeto / ".env.atendimento").write_text(ENV_ATEND_SINTETICO, encoding="utf-8")
        cls.cfg = compose_config(cls.projeto / "deploy" / "vps" / "docker-compose.yml", cls.projeto, perfis=("atendimento-java",))

    @classmethod
    def tearDownClass(cls):
        import shutil
        shutil.rmtree(cls.tmp, ignore_errors=True)

    def env(self, servico):
        return self.cfg["services"][servico]["environment"]

    def test_pessoal_recebe_o_datasource_do_banco_dele_e_utc(self):
        e = self.env("assistente-java")
        for v in self.VARIAVEIS:
            self.assertIn(v, e)
        self.assertEqual(e["ASSISTENTE_DB_URL"], "jdbc:postgresql://postgres:5432/assistente_pessoal")
        self.assertEqual(e["ASSISTENTE_DB_USUARIO"], "assistente_pessoal_app")
        self.assertEqual(e["ASSISTENTE_DB_DONO_USUARIO"], "assistente_pessoal_dono")
        self.assertEqual(e["ASSISTENTE_DB_SENHA"], SENHAS["PG_PESSOAL_APP_SENHA"])
        self.assertEqual(e["ASSISTENTE_DB_DONO_SENHA"], SENHAS["PG_PESSOAL_DONO_SENHA"])
        self.assertEqual(e["ASSISTENTE_FUSO"], "UTC")

    def test_atendimento_recebe_o_datasource_do_banco_dele_e_sao_paulo(self):
        e = self.env("assistente-java-atendimento")
        self.assertEqual(e["ASSISTENTE_DB_URL"], "jdbc:postgresql://postgres:5432/assistente_atendimento")
        self.assertEqual(e["ASSISTENTE_DB_USUARIO"], "assistente_atendimento_app")
        self.assertEqual(e["ASSISTENTE_DB_DONO_USUARIO"], "assistente_atendimento_dono")
        self.assertEqual(e["ASSISTENTE_DB_SENHA"], SENHAS["PG_ATENDIMENTO_APP_SENHA"])
        self.assertEqual(e["ASSISTENTE_DB_DONO_SENHA"], SENHAS["PG_ATENDIMENTO_DONO_SENHA"])
        self.assertEqual(e["ASSISTENTE_FUSO"], "America/Sao_Paulo")
        self.assertEqual(e["TZ"], "America/Sao_Paulo")

    def test_nenhuma_instalacao_recebe_a_senha_da_outra(self):
        # O PESSOAL usa o env_file .env (com as quatro senhas): as cruas saem vazias e so as dele entram pelos ASSISTENTE_DB_*
        pessoal = " ".join(f"{k}={v}" for k, v in self.env("assistente-java").items())
        atendimento = " ".join(f"{k}={v}" for k, v in self.env("assistente-java-atendimento").items())
        for nome in ("PG_ATENDIMENTO_DONO_SENHA", "PG_ATENDIMENTO_APP_SENHA"):
            self.assertNotIn(SENHAS[nome], pessoal)
        for nome in ("PG_PESSOAL_DONO_SENHA", "PG_PESSOAL_APP_SENHA"):
            self.assertNotIn(SENHAS[nome], atendimento)
        for var in ("PG_PESSOAL_DONO_SENHA", "PG_PESSOAL_APP_SENHA", "PG_ATENDIMENTO_DONO_SENHA", "PG_ATENDIMENTO_APP_SENHA"):
            self.assertEqual(self.env("assistente-java").get(var), "", var)
            self.assertNotIn(var, self.env("assistente-java-atendimento"))

    def test_o_postgres_tem_1g_e_a_soma_dos_limites_cabe_nos_8_gb_da_vps(self):
        self.assertEqual(int(self.cfg["services"]["postgres"]["mem_limit"]), 1024 * MB)
        soma = sum(int(s["mem_limit"]) for s in self.cfg["services"].values())
        self.assertEqual(soma, 5504 * MB)  # com o atendimento; sem ele 4992m
        self.assertLess(soma, 8192 * MB - 2048 * MB, "tem de sobrar >= 2 GB para a Central e o sistema")

    def test_os_containers_seguem_montando_dados_para_a_volta(self):
        for servico, volume in (("assistente-java", "dados"), ("assistente-java-atendimento", "dados_atendimento")):
            alvos = {v["target"]: v["source"] for v in self.cfg["services"][servico]["volumes"]}
            self.assertEqual(alvos.get("/dados"), volume)

    def test_as_aplicacoes_esperam_o_postgres_saudavel(self):
        for servico in ("assistente-java", "assistente-java-atendimento"):
            dep = self.cfg["services"][servico]["depends_on"]
            self.assertEqual(dep["postgres"]["condition"], "service_healthy")
        self.assertNotIn("MEMORIA_DB", ler(VPS / "docker-compose.yml"))


if __name__ == "__main__":
    unittest.main()
