"""Spec 19a, CA19.9 a CA19.13: os scripts da 18c/18d cobrem o atendimento SO com o marcador `.atendimento`.

CA19.9: sem o marcador, o registro de docker/git/curl/crontab de cada script e IGUAL ao de antes da 19a. O "antes" e um
registro dourado (deploy/tests/golden19/), gerado com os scripts da 18c/18d (GERAR_GOLDEN19=1) e normalizado (a pasta
temporaria vira <TMP>). O backup.sh fica de fora: a regra dele (dump da Evolution cifrado, CA19.12) espera a correcao do
backup da Evolution em outra branch.
"""
import gzip
import json
import os
import re
import sqlite3
import tarfile
import unittest
from pathlib import Path

from falsos import SHA, Ambiente, VPS, ler, posix
from falsos18d import Ambiente18d, HC_MONITOR, TesteComBash
from falsos19 import (CABECALHO_AGE, FAKE_CURL19, ENDERECOS, ENV_JAVA, SERVICO, VOLUME, Ambiente19, TesteAtendimento,
                      _escrever, marcar)
from test_operacao import contagem_do_python, criar_banco

GOLDEN = Path(__file__).resolve().parent / "golden19"
ATENDIMENTO_VOLUME = "assistente_dados_atendimento"


def normalizado(a) -> str:
    texto = "\n".join(a.chamadas()) + "\n"
    for base in {posix(a.tmp), str(a.tmp), str(a.tmp).replace("\\", "/")}:
        texto = texto.replace(base, "<TMP>")
    # o cwd dos scripts que nao dao cd e o do processo de teste: depende de onde o repo esta
    for base in {posix(os.getcwd()), os.getcwd(), os.getcwd().replace("\\", "/")}:
        texto = texto.replace(base, "<CWD>")
    # nomes de mktemp (sufixo aleatorio)
    texto = re.sub(r"(\.trocar\.|/tmp/tmp\.)[A-Za-z0-9]+", r"\g<1><X>", texto)
    return texto


class CA19_9_SemMarcadorNadaMuda(TesteComBash):
    def conferir(self, nome, a):
        texto = normalizado(a)
        arq = GOLDEN / f"{nome}.txt"
        if os.environ.get("GERAR_GOLDEN19"):
            GOLDEN.mkdir(exist_ok=True)
            arq.write_text(texto, encoding="utf-8", newline="\n")
            return
        self.assertTrue(arq.exists(), f"registro dourado {arq.name} ausente (GERAR_GOLDEN19=1 com os scripts da 18c/18d)")
        self.assertEqual(texto, arq.read_text(encoding="utf-8"), f"o registro de {nome} mudou sem o marcador (CA19.9)")

    def deploy(self, marcador, **env):
        a = Ambiente()
        self.addCleanup(a.limpar)
        a.instalar_scripts()
        (a.pasta / ".env").write_text("JWT_SECRET=x\n", encoding="utf-8")
        if marcador:
            (a.pasta / ".trocado").write_text("2026-11-21 deadbeef\n", encoding="utf-8")
        for n, i in (("assistente-java:atual", "JAVA-ATUAL-ANTIGA"), ("assistente-transcritor:atual", "TR-ATUAL-ANTIGA"),
                     ("assistente-java:anterior", "JAVA-ANTERIOR"), ("assistente-transcritor:anterior", "TR-ANTERIOR")):
            a.imagem(n, i)
        a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", env={"SSH_ORIGINAL_COMMAND": f"deploy {SHA}", **env})
        return a

    def test_CA19_9_1_atualizar_java_antes_da_troca(self):
        self.conferir("atualizar_preparado", self.deploy(False))

    def test_CA19_9_2_atualizar_java_trocado_saudavel(self):
        self.conferir("atualizar_trocado", self.deploy(True))

    def test_CA19_9_3_atualizar_java_trocado_com_rollback(self):
        self.conferir("atualizar_rollback", self.deploy(True, FAKE_SAUDE_ANTES_DO_RECREATE="unhealthy"))

    def monitor(self, **env):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        a.rodar(a.vps("monitorar.sh"), env=env)
        return a

    def test_CA19_9_4_monitorar_tudo_ok(self):
        self.conferir("monitorar_ok", self.monitor())

    def test_CA19_9_5_monitorar_com_problemas(self):
        self.conferir("monitorar_problemas", self.monitor(FAKE_UNHEALTHY="assistente-java/redis", FAKE_CONEXAO="close"))

    def test_CA19_9_6_trocar_ida_e_volta(self):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        a.rodar(a.vps("trocar.sh"), "ida")
        marca = len(a.chamadas())
        a.rodar(a.vps("trocar.sh"), "volta")
        self.conferir("trocar_ida_volta", a)
        self.assertGreater(len(a.chamadas()), marca)

    def test_CA19_9_7_trocar_ida_recusada(self):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca(marcador=True)
        a.rodar(a.vps("trocar.sh"), "ida")
        self.conferir("trocar_ida_recusada", a)


class CA19_10_DeployComOAtendimentoLigado(TesteComBash):
    def preparar(self, estado="ligado"):
        a = Ambiente()
        self.addCleanup(a.limpar)
        a.instalar_scripts()
        (a.pasta / ".env").write_text("JWT_SECRET=x\n", encoding="utf-8")
        (a.pasta / ".trocado").write_text("2026-11-21 deadbeef\n", encoding="utf-8")
        marcar(a.pasta, estado)
        (a.pasta / "deploy" / "vps" / "caddy").mkdir(parents=True, exist_ok=True)
        for n, i in (("assistente-java:atual", "JAVA-ATUAL-ANTIGA"), ("assistente-transcritor:atual", "TR-ATUAL-ANTIGA"),
                     ("assistente-java:anterior", "JAVA-ANTERIOR"), ("assistente-transcritor:anterior", "TR-ANTERIOR")):
            a.imagem(n, i)
        return a

    def rodar(self, a, **env):
        return a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", env={"SSH_ORIGINAL_COMMAND": f"deploy {SHA}", **env})

    def ups(self, a):
        return [l for l in a.chamadas("docker") if "compose" in l and re.search(r" up -d", l)]

    def test_CA19_10_1_saudavel_sobe_os_tres_com_o_profile(self):
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        ups = self.ups(a)
        self.assertEqual(len(ups), 1, ups)
        self.assertIn("--profile atendimento-java", ups[0])
        self.assertIn("up -d --no-deps transcritor assistente-java assistente-java-atendimento", ups[0])
        self.assertIn("ESTADO=trocado", r.stdout)

    def test_CA19_10_2_atendimento_doente_volta_os_tres_para_o_anterior(self):
        a = self.preparar("aberto")
        r = self.rodar(a, FAKE_SAUDE_ANTES_DO_RECREATE="unhealthy")
        self.assertEqual(r.returncode, 1, r.stdout)
        ups = self.ups(a)
        self.assertEqual(len(ups), 2, ups)
        self.assertIn("up -d --no-deps --force-recreate transcritor assistente-java assistente-java-atendimento", ups[1])
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")
        self.assertEqual(a.identidade("assistente-transcritor:atual"), "TR-ATUAL-ANTIGA")

    def test_CA19_10_3_nunca_cita_o_caddy_nem_a_infra_nos_comandos_do_docker(self):
        for env in ({}, {"FAKE_SAUDE_ANTES_DO_RECREATE": "unhealthy"}):
            a = self.preparar()
            self.rodar(a, **env)
            for l in a.chamadas("docker"):
                self.assertNotRegex(l, r"\b(evolution|postgres|redis|caddy)\b")
                self.assertNotRegex(l, r"\bdown\b")

    def test_CA19_10_4_marcador_ligado_garante_o_estado_do_caddy(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertTrue((a.pasta / "deploy" / "vps" / "caddy" / "estado" / "atendimento.caddy").exists())


class CA19_11_TrocarComOAtendimento(TesteComBash):
    def preparar(self, estado="ligado", trocado=True):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca(marcador=trocado)
        if estado:
            marcar(a.pasta, estado)
        return a

    def test_CA19_11_1_ida_recusa_com_o_atendimento_presente(self):
        a = self.preparar(trocado=False)
        antes = a.snapshot()
        r = a.rodar(a.vps("trocar.sh"), "ida")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn(".atendimento", r.stdout)
        self.assertFalse(any(" down" in l for l in a.chamadas("docker")))
        self.assertEqual(a.snapshot(), antes)

    def test_CA19_11_2_volta_com_o_atendimento_ligado(self):
        a = self.preparar()
        r = a.rodar(a.vps("trocar.sh"), "volta")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        log = a.chamadas("docker")
        down = [l for l in log if f"--project-directory {a.java} " in l and re.search(r" down\b", l)]
        self.assertEqual(len(down), 1, down)
        self.assertIn("--profile atendimento-java", down[0])
        self.assertTrue(any(f"volume={ATENDIMENTO_VOLUME}" in l for l in log), "confere o volume do atendimento livre")
        self.assertFalse((a.pasta / ".atendimento").exists())
        self.assertFalse((a.pasta / ".trocado").exists())
        i_down = max(i for i, l in enumerate(log) if f"--project-directory {a.java} " in l and " down" in l)
        i_up_py = max(i for i, l in enumerate(log) if f"--project-directory {a.py} " in l and " up -d" in l)
        self.assertLess(i_down, i_up_py)
        for l in a.chamadas():
            self.assertNotRegex(l, r"\bdown\b.*(\s-v\b|--volumes)")
            self.assertNotIn("volume rm", l)

    def test_CA19_11_2b_volta_repoe_o_fechado_no_caddy(self):
        a = self.preparar("aberto")
        estado = a.pasta / "deploy" / "vps" / "caddy" / "estado"
        estado.mkdir(parents=True)
        (estado / "atendimento.caddy").write_bytes((VPS / "caddy" / "atendimento-aberto.caddy").read_bytes())
        r = a.rodar(a.vps("trocar.sh"), "volta")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual((estado / "atendimento.caddy").read_bytes(), (VPS / "caddy" / "atendimento-fechado.caddy").read_bytes())
        self.assertEqual([p.name for p in estado.iterdir()], ["atendimento.caddy"])

    def test_CA19_11_3_volume_do_atendimento_ainda_em_uso_para_antes_do_up_do_python(self):
        a = self.preparar()
        r = a.rodar(a.vps("trocar.sh"), "volta", env={"FAKE_EM_USO_SEMPRE": ATENDIMENTO_VOLUME})
        self.assertNotEqual(r.returncode, 0)
        self.assertIn(ATENDIMENTO_VOLUME, r.stdout)
        self.assertNotIn("up:assistente", [m.group(1) for l in a.chamadas() if (m := re.match(r"SNAP (\S+)", l))])
        self.assertTrue((a.pasta / ".atendimento").exists())

    def test_CA19_11_4_volta_sem_o_atendimento_nao_olha_o_volume_dele(self):
        a = self.preparar(estado=None)
        r = a.rodar(a.vps("trocar.sh"), "volta")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertFalse(any(ATENDIMENTO_VOLUME in l for l in a.chamadas()))

    def test_CA19_11_5_a_ida_garante_o_estado_do_caddy_antes_do_up(self):
        a = self.preparar(estado=None, trocado=False)
        (a.pasta / "deploy" / "vps" / "caddy").mkdir(parents=True, exist_ok=True)
        for f in (VPS / "caddy").glob("atendimento-*.caddy"):
            (a.pasta / "deploy" / "vps" / "caddy" / f.name).write_bytes(f.read_bytes())
        r = a.rodar(a.vps("trocar.sh"), "ida")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertTrue((a.pasta / "deploy" / "vps" / "caddy" / "estado" / "atendimento.caddy").exists())


class CA19_12_Monitor(TesteComBash):
    def preparar(self, estado=None, data=None, env_extra=ENDERECOS):
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        _escrever(a.bin / "curl", FAKE_CURL19)
        a.escrever_env(ENV_JAVA + (f"ATENDIMENTO_ENDERECO={env_extra}\n" if env_extra else ""))
        if estado:
            marcar(a.pasta, estado, data)
        return a

    def rodar(self, a, **env):
        return a.rodar(a.vps("monitorar.sh"), env=env)

    def fail(self, a):
        return [l for l in a.chamadas() if f"{HC_MONITOR}/fail" in l]

    def reportou(self, a, r, texto):
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertTrue(self.fail(a), a.chamadas())
        # o motivo vai em --data-raw (com quebras de linha) antes da URL /fail: o registro o parte em varias linhas
        self.assertIn(texto, "\n".join(a.chamadas()))

    def test_CA19_12_1_ligado_confere_o_servico_mas_nao_o_dominio(self):
        a = self.preparar("ligado")
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertFalse([l for l in a.chamadas("curl") if "atend1.example.com" in l])
        for estado in ("unhealthy", "parado"):
            a = self.preparar("ligado")
            r = self.rodar(a, **{("FAKE_UNHEALTHY" if estado == "unhealthy" else "FAKE_PARADO"): "assistente-java/assistente-java-atendimento"})
            self.reportou(a, r, "assistente-java-atendimento")

    def test_CA19_12_2_aberto_confere_cada_endereco_e_reporta_502(self):
        a = self.preparar("aberto")
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        curls = "\n".join(a.chamadas("curl"))
        self.assertIn("https://atend1.example.com/", curls)
        self.assertIn("https://atend2.example.com/", curls)
        a = self.preparar("aberto")
        r = self.rodar(a, FAKE_ATEND_CODIGO="502")
        self.reportou(a, r, "atend1.example.com")
        self.assertIn("HTTP 502", "\n".join(a.chamadas()))

    def test_CA19_12_3_ligado_ha_mais_de_24h_e_reportado(self):
        a = self.preparar("ligado", data="2020-01-01T00:00:00+00:00")
        r = self.rodar(a)
        self.reportou(a, r, "ligado há mais de 24 h")
        import datetime
        recente = (datetime.datetime.now().astimezone() - datetime.timedelta(hours=2)).isoformat(timespec="seconds")
        a = self.preparar("ligado", data=recente)
        self.assertEqual(self.rodar(a).returncode, 0)

    def test_CA19_12_4_marcador_invalido_vale_ligado_e_o_monitor_avisa(self):
        a = self.preparar()
        (a.pasta / ".atendimento").write_text("lixo\n", encoding="utf-8")
        r = self.rodar(a)
        self.reportou(a, r, "marcador")

    def test_CA19_12_5_sem_marcador_nao_ha_conferencia_do_atendimento(self):
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertFalse([l for l in a.chamadas() if "atend1" in l or "atendimento" in l.replace("ATENDIMENTO", "")])


class CA19_13_RestaurarEContar(TesteAtendimento):
    def preparar(self, **kw):
        a = super().preparar(**kw)
        a.criar_banco(numeros=[("atend-a", "sombra")])
        (a.dados / "memoria").mkdir(exist_ok=True)
        (a.dados / "memoria" / "nota.txt").write_text("n", encoding="utf-8")
        return a

    def arquivo_age(self, a, linhas=2, nome="atendimento-20261101-030000.tar.gz.age"):
        origem = a.tmp / "origem"
        origem.mkdir(exist_ok=True)
        (origem / "memoria.db").unlink(missing_ok=True)
        criar_banco(origem / "memoria.db", linhas=linhas)
        tar = a.tmp / "bruto.tar.gz"
        with tarfile.open(tar, "w:gz") as t:
            t.add(origem / "memoria.db", arcname="./memoria.db")
        arq = a.tmp / nome
        arq.write_bytes(CABECALHO_AGE.encode() + tar.read_bytes())
        ident = a.tmp / "identidade.txt"
        ident.write_text("AGE-SECRET-KEY-SINTETICA\n", encoding="utf-8")
        return arq, ident

    def restaurar(self, a, arq, ident=None, *extra, **env):
        e = dict(env)
        if ident is not None:
            e["AGE_IDENTIDADE"] = posix(ident)
        return a.rodar(a.vps("restaurar.sh"), posix(arq), *extra, env=e)

    def test_CA19_13_1_restaura_o_atendimento_cifrado_so_no_servico_dele(self):
        a = self.preparar()
        arq, ident = self.arquivo_age(a, linhas=2)
        r = self.restaurar(a, arq, ident)
        self.assertEqual(r.returncode, 0, self.saida(r))
        c = sqlite3.connect(a.dados / "memoria.db")
        self.assertEqual(c.execute("SELECT count(*) FROM conversa").fetchone()[0], 2)
        c.close()
        anteriores = list(a.dados.glob("anterior-*"))
        self.assertEqual(len(anteriores), 1)
        c = sqlite3.connect(anteriores[0] / "memoria.db")
        self.assertEqual(c.execute("SELECT count(*) FROM conversa").fetchone()[0], 1)
        c.close()
        self.assertTrue((anteriores[0] / "memoria" / "nota.txt").exists())
        self.assertIn('"conversa": 2', r.stdout)  # as contagens do banco restaurado
        log = "\n".join(a.chamadas("docker"))
        self.assertRegex(log, r" stop " + SERVICO + r"\n|stop " + SERVICO)
        self.assertNotRegex(log, r"stop assistente-java\s")
        self.assertNotRegex(log, r"compose[^\n]*\bdown\b")
        self.assertIn("--profile atendimento-java", log)

    def test_CA19_13_2_sem_age_identidade_recusa_sem_tocar_em_nada(self):
        a = self.preparar()
        arq, _ = self.arquivo_age(a)
        r = self.restaurar(a, arq)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("AGE_IDENTIDADE", self.saida(r))
        self.assertFalse([l for l in a.chamadas("docker") if " stop " in l or " run " in l])
        self.assertFalse(list(a.dados.glob("anterior-*")))

    def test_CA19_13_3_arquivo_sem_memoria_db_recusa(self):
        a = self.preparar()
        arq, ident = self.arquivo_age(a)
        ruim = a.tmp / "ruim.tar.gz"
        with tarfile.open(ruim, "w:gz") as t:
            t.add(a.dados / "memoria" / "nota.txt", arcname="./outra.txt")
        arq.write_bytes(CABECALHO_AGE.encode() + ruim.read_bytes())
        r = self.restaurar(a, arq, ident)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("memoria.db", self.saida(r))
        self.assertFalse(list(a.dados.glob("anterior-*")))

    def test_CA19_13_4_com_o_marcador_o_servico_volta_a_subir(self):
        a = self.preparar()
        a.marcador("ligado")
        arq, ident = self.arquivo_age(a)
        r = self.restaurar(a, arq, ident)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertTrue([l for l in a.chamadas("docker") if f"up -d --no-deps {SERVICO}" in l])

    def test_CA19_13_5_evolution_cifrada_com_identidade(self):
        a = self.preparar()
        arq, ident = self.arquivo_age(a)
        dump = a.tmp / "evolution-20261101-030000.sql.gz.age"
        dump.write_bytes(CABECALHO_AGE.encode() + gzip.compress(b"select 1;"))
        r = self.restaurar(a, arq, ident, posix(dump))
        self.assertEqual(r.returncode, 0, self.saida(r))
        log = "\n".join(a.chamadas("docker"))
        self.assertIn(" stop evolution", log)
        self.assertIn("psql", log)
        self.assertIn(" start evolution", log)

    def test_CA19_13_6_volume_do_atendimento_em_uso_por_outro_projeto_recusa(self):
        a = self.preparar()
        arq, ident = self.arquivo_age(a)
        r = self.restaurar(a, arq, ident, FAKE_VOLUME_EM_USO="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertFalse(list(a.dados.glob("anterior-*")))

    def test_CA19_13_7_contar_do_servico_do_atendimento_da_o_json_do_python(self):
        a = self.preparar()
        r = a.rodar(a.vps("contar.sh"), SERVICO)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(r.stdout.strip(), contagem_do_python(a.dados / "memoria.db"))
        self.assertTrue(any("exec" in l and SERVICO in l for l in a.chamadas("docker")))

    def test_CA19_13_9_contar_so_leva_o_profile_para_o_servico_do_atendimento(self):
        a = self.preparar()
        a.rodar(a.vps("contar.sh"))
        a.rodar(a.vps("contar.sh"), SERVICO)
        execs = [l for l in a.chamadas("docker") if " exec " in l]
        self.assertEqual(len(execs), 2)
        self.assertNotIn("--profile", execs[0])
        self.assertIn("--profile atendimento-java", execs[1])

    def test_CA19_13_8_contar_sem_argumento_usa_o_assistente_java_e_o_caminho_continua_valendo(self):
        a = self.preparar()
        r = a.rodar(a.vps("contar.sh"))
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertTrue(any(re.search(r"exec -T assistente-java sh", l) for l in a.chamadas("docker")))
        r2 = a.rodar(a.vps("contar.sh"), posix(a.dados / "memoria.db"))
        self.assertEqual(r2.returncode, 0, self.saida(r2))
        self.assertEqual(r2.stdout.strip(), contagem_do_python(a.dados / "memoria.db"))


if __name__ == "__main__":
    unittest.main()
