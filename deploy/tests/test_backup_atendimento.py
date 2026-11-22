"""Spec 19a, CA19.12 (backup) e CA19.9 (sem marcador, o backup e o da main): backup.sh com o marcador .atendimento.

Com o marcador: atendimento-<data>.tar.gz.age (sqlite3 .backup dentro do assistente-java-atendimento) e evolution-<data>.sql.gz.age,
sempre cifrados; sem a chave ou sem o age, falha e pinga /fail sem gravar nada aberto do atendimento nem da Evolution.
"""
import os
import shutil
import tarfile
import time
import unittest

from falsos import _escrever
from falsos18d import HC_BACKUP, Ambiente18d, TesteComBash
from falsos19 import marcar
from test_operacao import FAKE_AGE, criar_banco

SERVICO = "assistente-java-atendimento"


class Base(TesteComBash):
    def preparar(self, marcador=True, recipiente=True, age=True):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        criar_banco(a.dados / "memoria.db")
        env = (a.pasta / ".env").read_text(encoding="utf-8") + ("BACKUP_AGE_RECIPIENT=age1xxxx\n" if recipiente else "")
        a.escrever_env(env)
        if age:
            _escrever(a.bin / "age", FAKE_AGE)
        if marcador:
            marcar(a.pasta, "ligado")
        return a

    def backup(self, a, **env):
        return a.rodar(a.vps("backup.sh"), env=env)

    def fail(self, a):
        return [l for l in a.chamadas() if f"{HC_BACKUP}/fail" in l]

    def nada_aberto(self, a):
        for f in a.destino.glob("*"):
            self.assertTrue(f.name.startswith("assistente-") and f.suffix == ".gz" or f.suffix == ".age", f.name)
        self.assertEqual(list(a.destino.glob("evolution-*.sql.gz")), [])
        self.assertEqual(list(a.destino.glob("atendimento-*.tar.gz")), [])
        self.assertEqual(list(a.destino.glob("*.parcial")), [])


class CA19_12_BackupComOMarcador(Base):
    def test_gera_os_dois_age_e_o_do_pessoal(self):
        a = self.preparar()
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        atend = list(a.destino.glob("atendimento-*.tar.gz.age"))
        evo = list(a.destino.glob("evolution-*.sql.gz.age"))
        self.assertEqual((len(atend), len(evo), len(list(a.destino.glob("assistente-*.tar.gz")))), (1, 1, 1))
        self.assertRegex(atend[0].name, r"^atendimento-\d{8}-\d{6}\.tar\.gz\.age$")
        self.assertTrue(atend[0].read_bytes().startswith(b"FAKE-AGE\n"))
        self.nada_aberto(a)
        # o conteudo cifrado e o tar do banco do atendimento
        aberto = a.tmp / "aberto.tar.gz"
        aberto.write_bytes(atend[0].read_bytes().split(b"\n", 1)[1])
        with tarfile.open(aberto) as t:
            self.assertIn("./memoria.db", t.getnames())
        self.assertEqual(len([l for l in a.chamadas("age") if l == "age -r age1xxxx"]), 2)

    def test_o_banco_do_atendimento_sai_do_container_do_atendimento(self):
        a = self.preparar()
        self.assertEqual(self.backup(a).returncode, 0)
        execs = [l for l in a.chamadas("docker") if " exec " in l and "sh -euc" in l]
        self.assertEqual(len(execs), 2, execs)
        self.assertTrue(any(f"{SERVICO} sh -euc" in l and "--profile atendimento-java" in l for l in execs))
        self.assertTrue(any("assistente-java sh -euc" in l for l in execs))

    def test_sem_a_chave_falha_e_nao_grava_nada_aberto(self):
        a = self.preparar(recipiente=False)
        r = self.backup(a)
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertTrue(self.fail(a))
        self.assertEqual(list(a.destino.glob("evolution-*")), [])
        self.assertEqual(list(a.destino.glob("atendimento-*")), [])
        self.nada_aberto(a)

    def test_sem_o_age_falha_e_nao_grava_nada_aberto(self):
        if shutil.which("age"):
            self.skipTest("a maquina tem um age real no PATH")
        a = self.preparar(age=False)
        r = self.backup(a)
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertTrue(self.fail(a))
        self.assertEqual(list(a.destino.glob("evolution-*")), [])
        self.assertEqual(list(a.destino.glob("atendimento-*")), [])

    def test_age_que_falha_no_meio_nao_deixa_parcial(self):
        a = self.preparar()
        r = self.backup(a, FAKE_AGE_FALHA="1")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertTrue(self.fail(a))
        self.assertEqual(list(a.destino.glob("*.parcial")), [])
        self.assertEqual(list(a.destino.glob("atendimento-*")), [])

    def test_limpeza_de_14_dias_cobre_o_atendimento(self):
        a = self.preparar()
        a.destino.mkdir()
        velho = a.destino / "atendimento-20260101-030000.tar.gz.age"
        novo = a.destino / "atendimento-20261120-030000.tar.gz.age"
        pre = a.destino / "atendimento-pre-ligar-20261120-030000.tar.gz.age"
        for f in (velho, novo, pre):
            f.write_bytes(b"x")
        passado = time.time() - 20 * 86400
        os.utime(velho, (passado, passado))
        self.assertEqual(self.backup(a).returncode, 0)
        self.assertFalse(velho.exists())
        self.assertTrue(novo.exists() and pre.exists())

    def test_marcador_aberto_tambem_faz_backup_do_atendimento(self):
        a = self.preparar()
        marcar(a.pasta, "aberto")
        self.assertEqual(self.backup(a).returncode, 0)
        self.assertEqual(len(list(a.destino.glob("atendimento-*.tar.gz.age"))), 1)


class CA19_9_BackupSemMarcador(Base):
    def test_sem_marcador_so_o_pessoal_e_a_evolution_cifrada(self):
        a = self.preparar(marcador=False)
        r = self.backup(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(list(a.destino.glob("atendimento-*")), [])
        self.assertEqual(len(list(a.destino.glob("evolution-*.sql.gz.age"))), 1)
        self.assertEqual(len([l for l in a.chamadas("age") if l.startswith("age -r")]), 1)
        self.assertFalse([l for l in a.chamadas("docker") if "atendimento" in l])

    def test_sem_marcador_o_comando_do_docker_e_o_da_main(self):
        a = self.preparar(marcador=False)
        self.backup(a)
        execs = [l.split(" docker ", 1)[1] for l in a.chamadas("docker") if " exec " in l]
        self.assertTrue(all("--profile" not in l for l in execs), execs)


if __name__ == "__main__":
    unittest.main()
