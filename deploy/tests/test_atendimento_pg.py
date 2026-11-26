"""Spec F1d (atendimento.sh no PostgreSQL), CAF1d.3 a CAF1d.11, com docker, age, curl e git falsos (falsos_f1d.py; nunca a VPS nem rede).

A recusa do estado impossivel (CAF1d.2) e o comportamento no SQLite (CAF1d.1) estao em test_atendimento.py.
"""
import re
import tarfile

from falsos import VPS, ler
from falsos19 import CABECALHO_AGE, ENV_ATEND, RECIPIENTE, SERVICO
from falsos_f1d import SENHAS_PG, TesteF1d

CADDY = VPS / "caddy"
SUBS_SO_LEITURA = {"inspect", "image inspect", "compose ps", "compose exec"}


class Base(TesteF1d):
    def ligar(self, a, *args, **env):
        return a.atend("ligar", *args, env=env)

    def conferir(self, a, **env):
        return a.atend("conferir", env=env)

    def abrir(self, a, **env):
        return a.atend("abrir", env=env)

    def desligar(self, a, **env):
        return a.atend("desligar", env=env)

    def psqls(self, a):
        return [l for l in a.chamadas("docker") if " postgres psql " in l]

    def sem_senhas(self, a, r):
        texto = "\n".join(a.chamadas()) + "\n" + self.saida(r)
        for nome, valor in SENHAS_PG.items():
            self.assertNotIn(valor, texto, nome)
        self.sem_segredos(r)

    def nunca_o_proibido(self, a):
        log = "\n".join(a.chamadas())
        self.assertNotRegex(log, r"compose[^\n]*\bdown\b")
        self.assertNotIn("volume rm", log)
        self.assertNotIn("prune", log)
        self.assertNotIn("--remove-orphans", log)
        for l in self.psqls(a):
            self.assertNotRegex(l, r"(?i)\b(insert|update|delete|drop|alter|truncate|create)\b", l)
        for sub, linha in a.comandos_docker():
            if sub in ("compose up", "compose stop", "compose rm"):
                self.assertIn(SERVICO, linha, linha)
                self.assertNotRegex(linha, r"\b(postgres|evolution|caddy|redis|transcritor)\b", linha)

    def recusa(self, a, r, motivo):
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn(motivo, self.saida(r))
        self.assertNotIn("compose up", a.subcomandos(), "a recusa vem antes de qualquer up")
        self.assertEqual([l for l in a.chamadas() if l.startswith("age ") and "--version" not in l], [], "sem backup")
        self.assertEqual(a.gravados_em(a.destino), [])
        self.assertIsNone(a.estado_do_marcador())
        self.sem_senhas(a, r)
        self.nunca_o_proibido(a)


class CAF1d_3_LigarLeOPostgres(Base):
    def test_CAF1d_3_1_ligar_le_o_postgres_na_ordem_e_nunca_o_sqlite(self):
        a = self.preparar()
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        log = a.chamadas()
        psqls = self.psqls(a)
        self.assertTrue(psqls)
        for l in psqls:
            self.assertIn("-d assistente_atendimento", l)
            self.assertIn("-U evolution", l)
            self.assertIn("default_transaction_read_only=on", l)
            self.assertIn("exec -T", l)
        texto = "\n".join(log)
        self.assertNotIn("sqlite3", texto)
        self.assertNotIn("schema_migracao", texto)
        self.assertIn("flyway_schema_history", texto)

        def primeiro(padrao):
            return next(i for i, l in enumerate(log) if re.search(padrao, l))
        self.assertLess(primeiro(r"docker image inspect"), primeiro(r" postgres psql "))
        self.assertLess(primeiro(r" postgres psql "), primeiro(r"^age -r "))
        self.assertLess(primeiro(r"^age -r "), primeiro(r"compose .*up -d --no-deps " + SERVICO))
        self.assertLess(primeiro(r"compose .*up -d --no-deps " + SERVICO), primeiro(r"/webhook/find/atend-a"))
        self.assertEqual(a.estado_do_marcador(), "ligado")
        self.assertEqual(a.caddy_atual(), "fechado")
        self.assertRegex(self.saida(r), r"sombra\D+1")
        self.sem_senhas(a, r)
        self.nunca_o_proibido(a)

    def test_CAF1d_3_2_com_a_linha_no_banco_pg_nao_a_duplica(self):
        a = self.preparar()
        self.assertEqual(self.ligar(a).returncode, 0)
        self.assertEqual(len(a.linhas_pg()), 1)

    def test_CAF1d_3_3_webhook_de_numero_lido_do_pg_fora_da_url_desfaz(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_WEBHOOK_POR="atend-a=http://assistente:8000/x")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("webhook", self.saida(r))
        self.assertIsNone(a.estado_do_marcador())

    def test_CAF1d_3_4_modo_com_ia_no_pg_exige_confirmo_modos(self):
        a = self.preparar()
        import sqlite3
        c = sqlite3.connect(a.dados / "memoria.db")
        c.execute("UPDATE atendimento_config SET modo = 'ia_primeiro' WHERE numero_id = (SELECT id FROM numero WHERE instancia = 'atend-a')")
        c.commit()
        c.close()
        self.recusa(a, self.ligar(a), "ia_primeiro")
        a2 = self.preparar()
        c = sqlite3.connect(a2.dados / "memoria.db")
        c.execute("UPDATE atendimento_config SET modo = 'ia_primeiro'")
        c.commit()
        c.close()
        self.assertEqual(self.ligar(a2, "--confirmo-modos").returncode, 0)


def sem_admin_password():
    return "\n".join(l for l in ENV_ATEND.splitlines() if not l.startswith("ADMIN_PASSWORD")) + "\n"


class CAF4a_AdminPasswordComODonoNoBanco(Base):
    """Spec F4a (D5): com o dono da equipe já no banco a ADMIN_PASSWORD deixa de ser exigida (só avisa); sem dono (banco novo) ela cria o dono e segue exigida."""

    def test_sem_admin_password_e_com_dono_no_banco_liga_e_avisa(self):
        a = self.preparar(env_atend=sem_admin_password())
        r = self.ligar(a, FAKE_DONO_NO_BANCO="1")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertIn("AVISO: ADMIN_PASSWORD ausente", self.saida(r))
        self.assertIn("segue sem ela", self.saida(r))

    def test_sem_admin_password_e_sem_dono_no_banco_recusa(self):
        a = self.preparar(env_atend=sem_admin_password())
        self.recusa(a, self.ligar(a, FAKE_DONO_NO_BANCO="0"), "ADMIN_PASSWORD: ausente")

    def test_com_admin_password_nao_avisa_nada_dela(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_DONO_NO_BANCO="1")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertNotIn("ADMIN_PASSWORD ausente", self.saida(r))

    def test_so_a_admin_password_some_a_evolution_key_continua_exigida(self):
        env = "\n".join(l for l in sem_admin_password().splitlines() if not l.startswith("EVOLUTION_KEY")) + "\n"
        a = self.preparar(env_atend=env)
        self.recusa(a, self.ligar(a, FAKE_DONO_NO_BANCO="1"), "EVOLUTION_KEY: ausente")


class CAF1d_4_VersaoDoFlyway(Base):
    def test_CAF1d_4_1_versao_igual_a_maior_migracao_passa(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_FLYWAY_VERSAO="3")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertNotIn("AVISO", self.saida(r))

    def test_CAF1d_4_2_versao_maior_recusa(self):
        a = self.preparar()
        self.recusa(a, self.ligar(a, FAKE_FLYWAY_VERSAO="4"), "mais nova que a esperada 3")

    def test_CAF1d_4_3_versao_menor_so_avisa(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_FLYWAY_VERSAO="2")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertIn("AVISO: schema do atendimento", self.saida(r))
        self.assertIn("aplica o que falta", self.saida(r))

    def test_CAF1d_4_4_migracao_com_falha_recusa(self):
        a = self.preparar()
        self.recusa(a, self.ligar(a, FAKE_FLYWAY_FALHAS="1"), "migração(ões) com falha")

    def test_CAF1d_4_5_banco_ilegivel_recusa(self):
        a = self.preparar()
        self.recusa(a, self.ligar(a, FAKE_PG_FORA="1"), "não consegui ler o banco assistente_atendimento")

    def test_CAF1d_4_6_a_versao_esperada_vem_da_maior_migracao_do_checkout(self):
        a = self.preparar()
        (a.pasta / "src" / "main" / "resources" / "db" / "migration" / "V10__nova.sql").write_text("--\n", encoding="utf-8", newline="\n")
        self.recusa(a, self.ligar(a, FAKE_FLYWAY_VERSAO="11"), "mais nova que a esperada 10")
        a2 = self.preparar()
        (a2.pasta / "src" / "main" / "resources" / "db" / "migration" / "V10__nova.sql").write_text("--\n", encoding="utf-8", newline="\n")
        r = self.ligar(a2, FAKE_FLYWAY_VERSAO="10")
        self.assertEqual(r.returncode, 0, self.saida(r))

    def test_CAF1d_4_7_sem_migracoes_no_checkout_recusa(self):
        a = self.preparar()
        for f in (a.pasta / "src" / "main" / "resources" / "db" / "migration").glob("V*.sql"):
            f.unlink()
        self.recusa(a, self.ligar(a), "não achei as migrações do Flyway")

    def test_CAF1d_4_8_instalacao_nova_sem_historico_e_sem_sqlite_com_dados_liga(self):
        a = self.preparar(no_pg=False)
        a.esvaziar_sqlite()
        r = self.ligar(a, FAKE_FLYWAY_EXISTE="0")
        self.assertEqual(r.returncode, 0, self.saida(r))

    def test_CAF1d_4_9_linha_no_banco_pg_mas_sem_historico_recusa(self):
        a = self.preparar()
        self.recusa(a, self.ligar(a, FAKE_FLYWAY_EXISTE="0"), "não tem o histórico do Flyway")


class CAF1d_5_BackupFrio(Base):
    def test_CAF1d_5_1_dump_cifrado_por_pipe_e_tar_so_com_memoria(self):
        a = self.preparar()
        (a.dados / "memoria").mkdir()
        (a.dados / "memoria" / "anexo.bin").write_bytes(b"ANEXO-SINTETICO")
        (a.dados / "memoria.db-wal").write_bytes(b"WAL-SINTETICO")
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        arquivos = a.gravados_em(a.destino)
        self.assertEqual(len(arquivos), 2, arquivos)
        dump = next(n for n in arquivos if n.startswith("atendimento-pg-pre-ligar-"))
        tar = next(n for n in arquivos if n.startswith("atendimento-pre-ligar-"))
        self.assertRegex(dump, r"^atendimento-pg-pre-ligar-\d{8}-\d{6}\.sql\.gz\.age$")
        self.assertRegex(tar, r"^atendimento-pre-ligar-\d{8}-\d{6}\.tar\.gz\.age$")
        bruto = (a.destino / dump).read_bytes()
        self.assertTrue(bruto.startswith(CABECALHO_AGE.encode()))
        import gzip
        self.assertIn(b"dump sintetico", gzip.decompress(bruto.split(b"\n", 1)[1]))
        aberto = a.tmp / "frio.tar.gz"
        aberto.write_bytes((a.destino / tar).read_bytes().split(b"\n", 1)[1])
        with tarfile.open(aberto) as t:
            nomes = t.getnames()
        self.assertIn("./memoria/anexo.bin", nomes)
        self.assertEqual([n for n in nomes if "memoria.db" in n], [], "o SQLite parado nao e backup")
        pg_dump = [l for l in a.chamadas("docker") if "pg_dump" in l]
        self.assertEqual(len(pg_dump), 1)
        self.assertIn("-U evolution", pg_dump[0])
        self.assertIn("--clean --if-exists assistente_atendimento", pg_dump[0])
        self.assertIn(f"age -r {RECIPIENTE}", "\n".join(a.chamadas()))
        self.sem_senhas(a, r)

    def test_CAF1d_5_2_pg_dump_que_falha_nao_sobe_nada_nem_deixa_arquivo(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_PGDUMP_FALHA="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("backup cifrado falhou", self.saida(r))
        self.assertNotIn("compose up", a.subcomandos())
        self.assertEqual(a.gravados_em(a.destino), [])
        self.assertIsNone(a.estado_do_marcador())

    def test_CAF1d_5_3_age_que_falha_nao_deixa_parcial_nem_sobe(self):
        a = self.preparar()
        r = self.ligar(a, FAKE_AGE_FALHA="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertNotIn("compose up", a.subcomandos())
        self.assertEqual(a.gravados_em(a.destino), [])
        self.assertIsNone(a.estado_do_marcador())


class CAF1d_6_LinhaDoBancoPg(Base):
    def test_CAF1d_6_1_sem_a_linha_e_sem_sqlite_com_dados_liga_e_grava_a_linha(self):
        a = self.preparar(no_pg=False)
        a.esvaziar_sqlite()
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        linhas = a.linhas_pg()
        self.assertEqual(len(linhas), 1, linhas)
        self.assertRegex(linhas[0], r"^atendimento \d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2} \S+ -$")
        self.assertEqual(a.estado_do_marcador(), "ligado")

    def test_CAF1d_6_2_sem_o_sqlite_no_volume_liga_e_grava_a_linha(self):
        a = self.preparar(no_pg=False)
        (a.dados / "memoria.db").unlink()
        r = self.ligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(len(a.linhas_pg()), 1)

    def test_CAF1d_6_3_ligar_que_desfaz_nao_grava_a_linha(self):
        a = self.preparar(no_pg=False)
        a.esvaziar_sqlite()
        r = self.ligar(a, FAKE_ATEND_SAUDE="unhealthy", DEPLOY_TENTATIVAS="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertEqual(a.linhas_pg(), [])
        self.assertIsNone(a.estado_do_marcador())


class CAF1d_7_SqliteNaoMigrado(Base):
    def test_CAF1d_7_1_sqlite_com_dados_sem_a_linha_recusa_dizendo_para_migrar_primeiro(self):
        a = self.preparar(no_pg=False)
        self.recusa(a, self.ligar(a), "migre primeiro")
        r = self.ligar(a)
        self.assertIn("banco vazio", self.saida(r))
        self.assertEqual(a.linhas_pg(), [])

    def test_CAF1d_7_2_mesmo_com_o_historico_do_flyway_no_pg_recusa(self):
        a = self.preparar(no_pg=False)
        self.recusa(a, self.ligar(a, FAKE_FLYWAY_EXISTE="1"), "migre primeiro")

    def test_CAF1d_7_3_sqlite_ilegivel_recusa(self):
        a = self.preparar(no_pg=False)
        (a.dados / "memoria.db").write_bytes(b"isto nao e um sqlite" * 50)
        self.recusa(a, self.ligar(a), "não consegui ler")

    def test_CAF1d_7_4_o_sqlite_e_lido_parado_sem_rede_e_so_leitura(self):
        a = self.preparar(no_pg=False)
        self.ligar(a)
        runs = [l for l in a.chamadas("docker") if " docker run " in l]
        self.assertTrue(runs)
        for l in runs:
            self.assertIn("--network none", l)
            self.assertIn("assistente_dados_atendimento:/dados:ro", l)

    def test_CAF1d_7_5_com_a_linha_o_sqlite_nem_e_lido(self):
        a = self.preparar()
        self.assertEqual(self.ligar(a).returncode, 0)
        self.assertEqual([l for l in a.chamadas("docker") if " docker run " in l and "--network none" in l and "sqlite3" in l], [])


class CAF1d_8_Conferir(Base):
    def verde(self):
        a = self.preparar()
        a.marcador("ligado")
        return a

    def test_CAF1d_8_1_tudo_bem_sai_0_e_so_le_o_postgres(self):
        a = self.verde()
        antes = a.snapshot_envs()
        r = self.conferir(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertIn("conferir: tudo bem", self.saida(r))
        self.assertEqual(a.snapshot_envs(), antes)
        for sub in a.subcomandos():
            self.assertIn(sub, SUBS_SO_LEITURA, sub)
        for l in self.psqls(a):
            self.assertIn("-d assistente_atendimento", l)
        texto = "\n".join(a.chamadas())
        self.assertNotIn("sqlite3", texto)
        self.assertNotIn("schema_migracao", texto)
        self.assertRegex(self.saida(r), r"sombra\D+1")
        self.assertIn("schema do Flyway no PostgreSQL: 3 (esperado 3)", self.saida(r))
        self.assertRegex(self.saida(r), r'"conversa": 3')  # o contar.sh no PostgreSQL
        self.assertRegex(self.saida(r), r"(?i)caddy\D+fechado")
        self.sem_senhas(a, r)
        self.nunca_o_proibido(a)

    def test_CAF1d_8_2_o_error_do_log_servidor_e_contado_no_pg_desde_a_subida(self):
        a = self.verde()
        r = self.conferir(a, FAKE_PG_ERROS="3")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("3 linha(s) ERROR no log_servidor", self.saida(r))
        consulta = next(l for l in self.psqls(a) if "FROM log_servidor" in l)
        self.assertIn("nivel = 'ERROR'", consulta)
        self.assertIn("2026-11-22T12:00:00.000000000Z'::timestamptz", consulta)

    def test_CAF1d_8_3_cada_problema_da_1_com_o_seu_motivo(self):
        casos = [("versão 2 do Flyway, esperada 3", {"FAKE_FLYWAY_VERSAO": "2"}),
                 ("com falha", {"FAKE_FLYWAY_FALHAS": "1"}),
                 ("não consegui ler a versão do Flyway", {"FAKE_PG_FORA": "1"}),
                 ("unhealthy", {"FAKE_ATEND_SAUDE": "unhealthy"}),
                 ("atend-a: close", {"FAKE_CONEXAO_POR": "atend-a=close"}),
                 ("webhook", {"FAKE_WEBHOOK_POR": "atend-b=http://assistente:8000/x"}),
                 ("GET /", {"FAKE_RAIZ_VAZIA": "1"})]
        for motivo, env in casos:
            with self.subTest(motivo=motivo):
                a = self.verde()
                r = self.conferir(a, **env)
                self.assertEqual(r.returncode, 1, self.saida(r))
                self.assertIn(motivo, self.saida(r))
                for sub in a.subcomandos():
                    self.assertIn(sub, SUBS_SO_LEITURA, sub)

    def test_CAF1d_8_4_no_ar_no_pg_sem_a_linha_e_problema(self):
        a = self.preparar(no_pg=False)
        a.marcador("ligado")
        r = self.conferir(a)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("sem a linha em", self.saida(r))

    def test_CAF1d_8_5_estado_do_caddy_diferente_do_marcador_e_problema(self):
        a = self.preparar()
        a.marcador("aberto")
        r = self.conferir(a)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("Caddy", self.saida(r))

    def test_CAF1d_8_6_desligado_nao_le_o_banco(self):
        a = self.preparar()
        r = self.conferir(a)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertEqual(self.psqls(a), [])


class CAF1d_9_Abrir(Base):
    def test_CAF1d_9_1_conferir_verde_abre_o_caddy(self):
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.estado_do_marcador(), "aberto")
        self.assertEqual(a.caddy_atual(), "aberto")
        self.assertIn("ESTADO=aberto", self.saida(r))
        self.sem_senhas(a, r)
        self.nunca_o_proibido(a)

    def test_CAF1d_9_2_conferir_vermelho_nao_abre_nada(self):
        a = self.preparar()
        a.marcador("ligado")
        r = self.abrir(a, FAKE_FLYWAY_VERSAO="2")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("nada foi aberto", self.saida(r))
        self.assertEqual(a.estado_do_marcador(), "ligado")
        self.assertEqual(a.caddy_atual(), "fechado")

    def test_CAF1d_9_3_abrir_sem_ligado_recusa(self):
        a = self.preparar()
        r = self.abrir(a)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("exige o atendimento ligado", self.saida(r))


class CAF1d_10_Seguranca(Base):
    def test_CAF1d_10_1_desligar_nao_le_o_banco_e_mexe_so_no_servico(self):
        a = self.preparar()
        a.marcador("aberto")
        a.abrir_caddy()
        r = self.desligar(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(self.psqls(a), [])
        self.assertIsNone(a.estado_do_marcador())
        self.sem_senhas(a, r)
        self.nunca_o_proibido(a)

    def test_CAF1d_10_2_o_script_nao_tem_o_proibido(self):
        t = ler(VPS / "atendimento.sh")
        for senha in SENHAS_PG:
            self.assertNotIn(senha, t, "o script nunca le a senha do PostgreSQL")
        self.assertNotIn("PGPASSWORD", t)
        self.assertNotRegex(t, r"(?m)^[^#\n]*psql[^\n]*\b(INSERT|UPDATE|DELETE|DROP|ALTER)\b")
        self.assertIn("default_transaction_read_only=on", t)

    def test_CAF1d_10_3_o_ligar_com_o_pg_fora_nao_toca_em_nada(self):
        a = self.preparar()
        self.recusa(a, self.ligar(a, FAKE_PG_FORA="1"), "RECUSADO")


class CAF1d_11_Runbook(Base):
    def test_CAF1d_11_1_readme_descreve_o_modo_pg(self):
        t = ler(VPS / "README.md")
        obrigatorios = ["F1d", "flyway_schema_history", "atendimento-pg-pre-ligar", "migre primeiro", "default_transaction_read_only",
                        "imagem do SQLite"]
        self.assertEqual([o for o in obrigatorios if o not in t], [])
        self.assertNotIn("ainda lê o SQLite (`schema_migracao`", t)

    def test_CAF1d_11_2_pendencias_registram_a_f1d(self):
        t = ler(VPS.parent.parent / "docs" / "pendencias.md")
        self.assertIn("spec F1d", t)
