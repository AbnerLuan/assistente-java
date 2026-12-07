"""Spec F1c, CAF1c.4 e CAF1c.5 (D8, D9): atualizar-java.sh troca o SQLite pelo PostgreSQL e voltar-para-sqlite.sh volta.

docker, git e flock FALSOS (falsos_f1c.py: o docker falso tem estado: imagens, servicos rodando, volumes com um SQLite sintetico e um
PostgreSQL falso com usuarios, bancos e "banco com dados"). Cada passo da troca falha uma vez; em todas as falhas a imagem anterior volta, o
SQLite fica intacto (mesmo hash, nenhum DROP) e o deploy reprova.
"""
import re
import unittest

from falsos import SHA
from falsos_f1c import ANTIGA, JAVA_SHA, SENHAS, TR_SHA, Troca

ATEND = "assistente-java-atendimento"


def indice(eventos, prefixo, depois=0):
    for i, e in enumerate(eventos):
        if i >= depois and e.startswith(prefixo):
            return i
    return -1


class CAF1c_4_Troca(Troca):
    def test_troca_do_pessoal_na_ordem_certa(self):
        a = self.preparar()
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=trocado", r.stdout)
        ev = self.eventos(a)
        parou = indice(ev, "STOP assistente-java")
        copiou = indice(ev, "COPIA assistente-java pre-pg-")
        migrou = indice(ev, "MIGROU assistente-java assistente_pessoal")
        subiu = indice(ev, "UP assistente-java ghcr")
        self.assertTrue(0 <= parou < copiou < migrou < subiu, ev)
        # a imagem nova no ar, a antiga guardada para a volta, o marcador escrito so no fim
        self.assertEqual(self.rodando(a), JAVA_SHA)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        self.assertEqual(a.identidade("assistente-java:pre-pg"), ANTIGA)
        marca = self.marcador(a)
        self.assertEqual(len(marca), 1)
        self.assertRegex(marca[0], rf"^pessoal \d{{4}}-\d\d-\d\dT[\d:]+ {SHA} pre-pg-\d{{8}}-\d{{6}}\.db$")
        # a conferencia aparece no log do deploy
        self.assertIn("Migrado e conferido: 30 tabelas", r.stdout)
        self.assertIn("OK", r.stdout)
        self.sqlite_intacto(a)
        self.sem_senha(a, r)

    def test_banco_usuarios_e_unaccent_antes_de_parar(self):
        a = self.preparar()
        self.assertEqual(self.deploy(a).returncode, 0)
        sql = self.sql(a)
        # os quatro usuários e, desde a F2b, o papel assistente_resolvedor (NOLOGIN BYPASSRLS, dono das funções de resolução do cliente da V6)
        self.assertEqual(len(re.findall(r"CREATE ROLE", sql)), 5)
        self.assertIn("CREATE ROLE assistente_resolvedor NOLOGIN", sql)
        self.assertEqual(len(re.findall(r"CREATE DATABASE", sql)), 2)
        # a extensao da busca sem acento, nos dois bancos, como superusuario (-U evolution)
        self.assertEqual(sql.count("CREATE EXTENSION IF NOT EXISTS unaccent"), 2)
        self.assertEqual((a.dir / "pg_ext_assistente_pessoal").read_text().split(), ["unaccent"])
        self.assertEqual((a.dir / "pg_ext_assistente_atendimento").read_text().split(), ["unaccent"])
        psql = [l for l in a.chamadas("docker") if " psql " in l]
        self.assertTrue(psql and all("-U evolution" in l for l in psql), psql)
        # tudo isso antes de parar a aplicacao (a janela so comeca depois)
        log = a.log.read_text(encoding="utf-8").splitlines()
        i_psql = next(i for i, l in enumerate(log) if " psql " in l)
        i_stop = next(i for i, l in enumerate(log) if " stop assistente-java" in l)
        self.assertLess(i_psql, i_stop)

    def test_migrador_pela_imagem_nova_sem_subir_a_aplicacao_e_com_a_senha_so_no_ambiente(self):
        a = self.preparar()
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        run = [l for l in a.chamadas("docker") if " run " in l and "--entrypoint java" in l]
        self.assertEqual(len(run), 1, run)
        cmd = run[0]
        for parte in ("--rm", "--no-deps", "-T", "-e PG_MIGRADOR_SENHA ", "assistente-java -cp /app/assistente.jar",
                      "-Dloader.main=br.com.confirmia.assistente.base.banco.migracao.MigradorCli",
                      "org.springframework.boot.loader.launch.PropertiesLauncher", "--sqlite /dados/pre-pg-",
                      "--url jdbc:postgresql://postgres:5432/assistente_pessoal", "--usuario assistente_pessoal_dono",
                      "--fuso UTC", "--aplicar-schema", "--usuario-app assistente_pessoal_app"):
            self.assertIn(parte, cmd)
        # -e sem "=": o valor vem do ambiente do processo, nunca da linha de comando
        self.assertNotRegex(cmd, r"PG_MIGRADOR_SENHA=")
        self.assertIn("MIGRADOR_SENHA_NO_AMBIENTE=sim", self.eventos(a))
        # a copia do SQLite e a que o migrador le (o original nunca)
        self.assertNotIn("/dados/memoria.db", cmd)

    def test_nenhuma_senha_em_argumento_nem_na_saida(self):
        a = self.preparar(atendimento=True)
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.sem_senha(a, r)

    def test_pessoal_primeiro_depois_o_atendimento_com_o_fuso_de_cada_um(self):
        a = self.preparar(atendimento=True)
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        ev = self.eventos(a)
        p = indice(ev, "MIGROU assistente-java assistente_pessoal")
        t = indice(ev, f"MIGROU {ATEND} assistente_atendimento")
        self.assertTrue(0 <= p < t, ev)
        # as duas aplicacoes param antes de qualquer copia
        self.assertLess(max(indice(ev, "STOP assistente-java "), indice(ev, f"STOP {ATEND}")), indice(ev, "COPIA"))
        runs = [l for l in a.chamadas("docker") if " run " in l and "--entrypoint java" in l]
        self.assertEqual(len(runs), 2)
        self.assertIn("--fuso UTC", runs[0])
        self.assertIn("--fuso America/Sao_Paulo", runs[1])
        self.assertIn("--url jdbc:postgresql://postgres:5432/assistente_atendimento", runs[1])
        self.assertIn("--usuario assistente_atendimento_dono", runs[1])
        self.assertIn("--usuario-app assistente_atendimento_app", runs[1])
        self.assertIn(f"--profile atendimento-java", runs[1])
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal", "atendimento"])
        self.assertEqual(self.rodando(a, ATEND), JAVA_SHA)
        self.sqlite_intacto(a)

    def test_atendimento_desligado_nao_e_migrado(self):
        a = self.preparar(atendimento=False)
        self.assertEqual(self.deploy(a).returncode, 0)
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal"])
        self.assertEqual(self.com_dados(a), ["assistente_pessoal"])
        self.assertFalse([l for l in a.chamadas("docker") if ATEND in l and " run " in l])

    def test_instalacao_sem_sqlite_so_cria_o_schema_e_marca(self):
        a = self.preparar(sqlite=False)
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("não tem SQLite", r.stdout)
        self.assertEqual(indice(self.eventos(a), "MIGROU"), -1)
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal"])
        self.assertEqual(self.rodando(a), JAVA_SHA)

    # --- idempotencia ---
    def test_ja_no_postgres_nao_migra_de_novo(self):
        a = self.preparar(atendimento=True)
        self.assertEqual(self.deploy(a).returncode, 0)
        marca = self.marcador(a)
        a.log.write_text("", encoding="utf-8")
        (a.dir / "eventos").write_text("", encoding="utf-8")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=trocado", r.stdout)
        # o pre-voo (spec X3) roda a imagem nova por `compose run`, sem parar nada nem trocar tag: so ele pode ser `run` aqui
        chamadas = chr(10).join(l for l in a.chamadas("docker") if "PreVooCli" not in l)
        for proibido in (" run ", " stop "):
            self.assertNotIn(proibido, chamadas)
        # nenhum psql de troca (criar banco, migrar); so a leitura da versao do Flyway que o deploy faz antes de trocar a tag (F4a: a volta abaixo da V10 pede a ADMIN_PASSWORD)
        for linha in (l for l in chamadas.splitlines() if " psql " in l):
            self.assertIn("SELECT coalesce(max(version::int), 0) FROM flyway_schema_history", linha)
            self.assertNotRegex(linha, r"(?i)\b(insert|update|delete|drop|alter|create|truncate)\b")
        self.assertEqual([e for e in self.eventos(a) if e.startswith(("COPIA", "MIGROU", "STOP"))], [])
        self.assertEqual(self.marcador(a), marca)
        # o :pre-pg continua sendo a imagem do SQLite, nao a pg1 (o segundo deploy nao o sobrescreve)
        self.assertEqual(a.identidade("assistente-java:pre-pg"), ANTIGA)

    def test_imagem_sem_o_label_pg1_e_instalacao_no_sqlite_segue_o_deploy_de_sempre(self):
        a = self.preparar(banco="")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=trocado", r.stdout)
        self.assertEqual(self.marcador(a), [])
        self.assertEqual([e for e in self.eventos(a) if e.startswith(("COPIA", "MIGROU", "STOP"))], [])

    def test_imagem_do_sqlite_nunca_sobe_sobre_instalacao_no_postgres(self):
        a = self.preparar()
        self.assertEqual(self.deploy(a).returncode, 0)
        r = self.deploy(a, FAKE_BANCO="")
        self.assertEqual(r.returncode, 1)
        self.assertIn("SQLite", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)

    def test_imagem_sem_nenhum_dos_dois_labels_e_recusada(self):
        a = self.preparar(banco="")
        r = self.deploy(a, FAKE_SCHEMA="")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.eventos(a), [])


class CAF1c_4_CadaPassoFalhando(Troca):
    """Qualquer passo que falha: a imagem anterior volta rodando, o SQLite fica intacto e o deploy reprova."""

    def verificar(self, a, r, parou=True):
        saida = self.tudo(a, r)
        self.assertEqual(r.returncode, 1, saida)
        self.assertNotIn("ESTADO=trocado", r.stdout)
        # a anterior no ar (nada novo rodando) e as tags de volta
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.rodando(a), ANTIGA)
        self.assertEqual(self.marcador(a), [])
        self.assertIn("Rollback ok", r.stdout)
        self.sqlite_intacto(a)
        self.sem_senha(a, r)

    def test_o_postgres_assistente_falha_antes_de_parar_qualquer_coisa(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_PG_FORA="1")
        self.verificar(a, r, parou=False)
        self.assertEqual(indice(self.eventos(a), "STOP"), -1)
        self.assertEqual(self.rodando(a), ANTIGA)  # nunca foi parado
        self.assertIn("postgres-assistente.sh falhou", r.stdout)

    def test_senha_ausente_no_env_nao_para_nada(self):
        a = self.preparar(senhas={k: v for k, v in SENHAS.items() if k != "PG_PESSOAL_DONO_SENHA"})
        r = self.deploy(a)
        self.verificar(a, r, parou=False)
        self.assertEqual(indice(self.eventos(a), "STOP"), -1)
        self.assertIn("PG_PESSOAL_DONO_SENHA", r.stdout)
        self.assertEqual(self.bancos(a), [])  # nada foi criado

    def test_nao_consegue_parar_a_aplicacao(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_STOP_FALHA="1")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertIn("não consegui parar", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.marcador(a), [])
        self.sqlite_intacto(a)

    def test_o_backup_do_sqlite_falha(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_BACKUP_FALHA="assistente-java")
        self.verificar(a, r)
        self.assertIn("o backup do SQLite de pessoal falhou", r.stdout)
        self.assertEqual(indice(self.eventos(a), "MIGROU"), -1)
        self.assertEqual(self.com_dados(a), [])

    def test_o_migrador_falha(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=falha")
        self.verificar(a, r)
        self.assertIn("o migrador de pessoal saiu com 1", r.stdout)
        self.assertEqual(self.com_dados(a), [])

    def test_o_migrador_nao_recebe_a_senha_e_sai_com_2(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=semsenha")
        self.verificar(a, r)

    def test_conferencia_diferente_com_saida_1(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=diverge")
        self.verificar(a, r)
        self.assertIn("DIVERGE", r.stdout)

    def test_conferencia_diferente_mesmo_com_saida_0_reprova(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=diverge0")
        self.verificar(a, r)
        self.assertIn("tabela diferente", r.stdout)
        # o banco que recebeu dados e posto de lado (renomeado, nada apagado), para a proxima tentativa recomecar vazio
        self.assertEqual(self.com_dados(a)[0].split("_descartado_")[0], "assistente_pessoal")
        self.assertEqual(len(self.com_dados(a)), 1)

    def test_migrador_sem_a_linha_de_conferencia_reprova(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=semlinha")
        self.verificar(a, r)
        self.assertIn("não confirmou a conferência", r.stdout)

    def test_a_senha_que_vazar_na_saida_do_migrador_sai_mascarada(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=vaza")
        self.verificar(a, r)
        self.assertIn("senha=***", r.stdout)

    def test_o_atendimento_falha_depois_do_pessoal_migrado_tudo_volta(self):
        a = self.preparar(atendimento=True)
        r = self.deploy(a, FAKE_MIGRADOR=f"{ATEND}=falha")
        saida = self.tudo(a, r)
        self.assertEqual(r.returncode, 1, saida)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.rodando(a), ANTIGA)
        self.assertEqual(self.rodando(a, ATEND), ANTIGA)
        self.assertEqual(self.marcador(a), [])
        # o PESSOAL ja migrado e posto de lado; o ATENDIMENTO (que falhou) tambem, vazio
        self.assertEqual([d for d in self.com_dados(a) if not d.startswith("assistente_pessoal_descartado_")], [])
        self.assertIn("posto de lado", r.stdout)
        self.assertNotRegex(self.tudo(a, r), r"(?i)\bDROP\b")
        self.sqlite_intacto(a)

    def test_a_imagem_nova_nao_sobe(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_UP_FALHA_NOVA="1")
        self.verificar(a, r)
        self.assertEqual(len([d for d in self.com_dados(a) if "_descartado_" in d]), 1)

    def test_a_imagem_nova_sobe_mas_nao_fica_saudavel(self):
        a = self.preparar(atendimento=True)
        r = self.deploy(a, FAKE_SAUDE_NOVA="unhealthy")
        saida = self.tudo(a, r)
        self.assertEqual(r.returncode, 1, saida)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.rodando(a), ANTIGA)
        self.assertEqual(self.rodando(a, ATEND), ANTIGA)
        self.assertEqual(self.marcador(a), [])
        self.assertEqual(len([d for d in self.com_dados(a) if "_descartado_" in d]), 2)
        self.assertIn("Últimos logs", r.stdout)
        self.sqlite_intacto(a)
        self.sem_senha(a, r)

    def test_depois_de_falhar_a_nova_tentativa_recomeca_num_banco_vazio_e_funciona(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_SAUDE_NOVA="unhealthy")
        self.assertEqual(r.returncode, 1)
        r2 = self.deploy(a)
        self.assertEqual(r2.returncode, 0, r2.stdout + r2.stderr)
        self.assertEqual(self.rodando(a), JAVA_SHA)
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal"])
        # o banco de tentativa fica guardado, com o nome de lado
        self.assertTrue(any("_descartado_" in b for b in self.bancos(a)), self.bancos(a))

    def test_a_anterior_tambem_nao_sobe(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_SAUDE_NOVA="unhealthy", FAKE_SAUDE_ANTIGA="unhealthy")
        self.assertEqual(r.returncode, 1)
        self.assertIn("A versão anterior também não subiu", r.stdout)
        self.sqlite_intacto(a)

    def test_sem_a_imagem_anterior_o_script_avisa_e_nao_apaga_nada(self):
        a = self.preparar()
        for nome in ("assistente-java_anterior", "assistente-transcritor_anterior", "assistente-java_atual", "assistente-transcritor_atual"):
            (a.dir / "imagens" / nome).unlink()
        r = self.deploy(a, FAKE_MIGRADOR="assistente-java=falha")
        self.assertEqual(r.returncode, 1)
        self.assertIn("Sem :anterior", r.stdout)
        self.sqlite_intacto(a)

    def test_instalacao_que_ja_migrou_nao_volta_a_imagem_se_a_outra_falha(self):
        a = self.preparar(atendimento=True)
        # o PESSOAL ja esta no PostgreSQL (deploy anterior); o ATENDIMENTO foi ligado depois e ainda e do SQLite
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        a.imagem("assistente-java:atual", JAVA_SHA)
        (a.dir / "rodando" / "assistente-java").write_text(JAVA_SHA, encoding="utf-8")
        r = self.deploy(a, FAKE_MIGRADOR=f"{ATEND}=falha")
        saida = self.tudo(a, r)
        self.assertEqual(r.returncode, 1, saida)
        # a imagem anterior (do SQLite) nunca volta sobre o PESSOAL que ja esta no PostgreSQL
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        self.assertEqual(indice(self.eventos(a), "STOP assistente-java "), -1)
        self.assertIsNone(self.rodando(a, ATEND))
        self.assertIn("Já havia instalação no PostgreSQL", r.stdout)
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal"])
        self.assertNotIn("Rollback ok", r.stdout)


class CAF1c_Achados_Revisor(Troca):
    """Achados do revisor da F1c: a volta de tags quando um perfil ja esta no PostgreSQL, o limite do postgres, a limpeza das copias antigas."""

    NOVA_PG = "ghcr.io/abnerluan/assistente-java:ANTERIOR-PG1"

    def pessoal_ja_no_pg(self, a):
        # o PESSOAL ja esta no PostgreSQL (deploy anterior, imagem pg1 de antes); o ATENDIMENTO foi ligado depois e ainda e do SQLite
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-guardada.db\n", encoding="utf-8", newline="\n")
        a.imagem("assistente-java:atual", self.NOVA_PG)
        (a.dir / "rodando" / "assistente-java").write_text(self.NOVA_PG, encoding="utf-8")

    # --- achado 2: ja no PostgreSQL, o up da imagem nova falha ---
    def test_um_perfil_ja_no_pg_e_o_up_da_imagem_nova_falha_na_saude_volta_a_anterior_nele(self):
        a = self.preparar(atendimento=True)
        self.pessoal_ja_no_pg(a)
        r = self.deploy(a, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_SAUDE_NOVA="unhealthy")
        saida = self.tudo(a, r)
        self.assertEqual(r.returncode, 1, saida)
        # a imagem anterior (pg1) volta nas tags e roda de novo no PESSOAL; o ATENDIMENTO fica parado no SQLite intacto
        self.assertEqual(a.identidade("assistente-java:atual"), self.NOVA_PG)
        self.assertEqual(self.rodando(a), self.NOVA_PG)
        self.assertEqual(a.identidade("assistente-transcritor:atual"), "TR-ANTIGA")
        self.assertIsNone(self.rodando(a, ATEND))
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal"])
        self.assertEqual(len([d for d in self.com_dados(a) if "_descartado_" in d]), 1)
        self.assertIn("Rollback ok", r.stdout)
        self.assertNotIn("assistente-java-atendimento", [e.split()[1] for e in self.eventos(a) if e.startswith("UP ") and e.split()[2] == self.NOVA_PG])
        self.sqlite_intacto(a)
        self.sem_senha(a, r)

    def test_um_perfil_ja_no_pg_e_o_up_da_imagem_nova_falha_no_compose_volta_a_anterior_nele(self):
        a = self.preparar(atendimento=True)
        self.pessoal_ja_no_pg(a)
        r = self.deploy(a, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_UP_FALHA_NOVA="1")
        self.assertEqual(r.returncode, 1, self.tudo(a, r))
        self.assertEqual(a.identidade("assistente-java:atual"), self.NOVA_PG)
        self.assertEqual(self.rodando(a), self.NOVA_PG)
        self.assertIsNone(self.rodando(a, ATEND))

    def test_a_anterior_tambem_nao_fica_saudavel_no_pg_o_script_avisa(self):
        a = self.preparar(atendimento=True)
        self.pessoal_ja_no_pg(a)
        r = self.deploy(a, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_SAUDE_NOVA="unhealthy", FAKE_SAUDE_ANTIGA="unhealthy")
        self.assertEqual(r.returncode, 1)
        self.assertIn("A versão anterior também não subiu", r.stdout)

    # --- achado 3: o limite de memoria do postgres ---
    def test_postgres_no_limite_certo_nao_e_recriado(self):
        a = self.preparar()
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, self.tudo(a, r))
        self.assertEqual(indice(self.eventos(a), "UP postgres"), -1)
        self.assertFalse([l for l in a.chamadas("docker") if " up " in l and l.rstrip().endswith(" postgres")])

    def test_postgres_com_outro_limite_e_recriado_so_ele_antes_de_migrar(self):
        a = self.preparar(atendimento=True)
        r = self.deploy(a, FAKE_PG_MEMORIA="536870912")
        self.assertEqual(r.returncode, 0, self.tudo(a, r))
        ev = self.eventos(a)
        self.assertEqual(len([e for e in ev if e == "UP postgres"]), 1)
        self.assertLess(indice(ev, "UP postgres"), indice(ev, "STOP "))
        self.assertLess(indice(ev, "UP postgres"), indice(ev, "COPIA "))
        # so o postgres, sem dependencias (a Evolution e o redis ficam como estao); antes de o script criar os bancos
        sobe = [l for l in a.chamadas("docker") if " up -d --no-deps postgres" in l]
        self.assertEqual(len(sobe), 1, sobe)
        self.assertFalse([l for l in a.chamadas("docker") if " up " in l and "evolution" in l])
        self.assertIn("Evolution", r.stdout)

    def test_postgres_recriado_que_nao_fica_saudavel_para_antes_de_parar_a_aplicacao(self):
        a = self.preparar()
        r = self.deploy(a, FAKE_PG_MEMORIA="536870912", FAKE_PG_SAUDE="unhealthy")
        self.assertEqual(r.returncode, 1, self.tudo(a, r))
        self.assertEqual(indice(self.eventos(a), "STOP "), -1)
        self.assertEqual(self.rodando(a), ANTIGA)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.sql(a), "", "nao criou banco nem usuario")
        self.assertEqual(self.marcador(a), [])
        self.sqlite_intacto(a)

    # --- achado 8: copias antigas ---
    def test_copias_de_tentativas_que_falharam_saem_so_a_de_agora_e_as_guardadas_ficam(self):
        a = self.preparar(atendimento=True)
        self.pessoal_ja_no_pg(a)
        vol = a.dir / "volumes" / ATEND
        for nome in ("pre-pg-20260101-000000.db", "pre-pg-20260102-000000.db", "pre-pg-guardada.db"):
            (vol / nome).write_bytes(b"x")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, self.tudo(a, r))
        restantes = sorted(p.name for p in vol.glob("pre-pg-*.db"))
        guardada_do_marcador = "pre-pg-guardada.db"
        self.assertIn(guardada_do_marcador, restantes)
        self.assertEqual(len(restantes), 2, restantes)  # a guardada e a desta tentativa
        self.assertEqual(len([e for e in self.eventos(a) if e.startswith("APAGOU ")]), 2)
        self.assertTrue((vol / "memoria.db").exists())
        self.sqlite_intacto(a)

    def test_a_copia_antiga_so_sai_depois_de_a_nova_existir(self):
        a = self.preparar()
        vol = a.dir / "volumes" / "assistente-java"
        (vol / "pre-pg-20260101-000000.db").write_bytes(b"x")
        r = self.deploy(a, FAKE_BACKUP_FALHA="assistente-java")
        self.assertEqual(r.returncode, 1)
        self.assertTrue((vol / "pre-pg-20260101-000000.db").exists())


class CAF1c_5_Volta(Troca):
    def depois_da_troca(self, atendimento=False):
        a = self.preparar(atendimento=atendimento)
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        a.log.write_text("", encoding="utf-8")
        (a.dir / "eventos").write_text("", encoding="utf-8")
        return a

    def test_sem_confirmo_nao_faz_nada(self):
        a = self.depois_da_troca()
        r = self.voltar(a)
        self.assertEqual(r.returncode, 2)
        self.assertIn("--confirmo", r.stdout)
        self.assertEqual(a.chamadas(), [])
        self.assertEqual(len(self.marcador(a)), 1)

    def test_a_imagem_anterior_sobe_no_sqlite_do_momento_da_troca_e_responde_saudavel(self):
        a = self.depois_da_troca(atendimento=True)
        r = self.voltar(a, "--confirmo")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=voltou", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA)
        self.assertEqual(self.rodando(a), ANTIGA)
        self.assertEqual(self.rodando(a, ATEND), ANTIGA)
        # so a imagem do Java volta: o transcritor segue na que o deploy trouxe
        self.assertEqual(a.identidade("assistente-transcritor:atual"), TR_SHA)
        # parou antes de subir; o marcador sai so depois da saude
        ev = self.eventos(a)
        self.assertLess(indice(ev, "STOP"), indice(ev, "UP assistente-java " + ANTIGA))
        self.assertFalse((a.pasta / ".banco-pg").exists())
        # a imagem pg1 fica como :anterior (a volta e reversivel pelo caminho de sempre)
        self.assertEqual(a.identidade("assistente-java:anterior"), JAVA_SHA)
        self.sqlite_intacto(a)

    def test_nunca_apaga_os_bancos_do_postgres_so_renomeia(self):
        a = self.depois_da_troca(atendimento=True)
        antes = self.com_dados(a)
        self.assertEqual(antes, ["assistente_atendimento", "assistente_pessoal"])
        r = self.voltar(a, "--confirmo")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        depois = self.com_dados(a)
        self.assertEqual(len(depois), 2)
        self.assertTrue(all("_voltou_" in d for d in depois), depois)
        self.assertNotRegex(self.tudo(a, r), r"(?i)\bDROP\b|dropdb|DELETE FROM")
        sql = self.sql(a)
        self.assertNotRegex(sql, r"(?i)\bDROP\b")

    def test_a_nova_troca_depois_da_volta_recomeca_do_sqlite_num_banco_vazio(self):
        a = self.depois_da_troca()
        self.assertEqual(self.voltar(a, "--confirmo").returncode, 0)
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.rodando(a), JAVA_SHA)
        self.assertEqual([l.split()[0] for l in self.marcador(a)], ["pessoal"])
        self.assertEqual(a.identidade("assistente-java:pre-pg"), ANTIGA)

    def test_sem_marcador_nao_ha_o_que_voltar(self):
        a = self.preparar()
        r = self.voltar(a, "--confirmo")
        self.assertEqual(r.returncode, 1)
        self.assertIn("nada a voltar", r.stdout)
        self.assertEqual([l for l in a.chamadas("docker") if " stop " in l], [])

    def test_sem_a_imagem_pre_pg_nao_para_nada(self):
        a = self.depois_da_troca()
        (a.dir / "imagens" / "assistente-java_pre-pg").unlink()
        r = self.voltar(a, "--confirmo")
        self.assertEqual(r.returncode, 1)
        self.assertIn("pre-pg", r.stdout)
        self.assertEqual(self.eventos(a), [])
        self.assertEqual(len(self.marcador(a)), 1)
        self.assertEqual(self.rodando(a), JAVA_SHA)

    def test_sem_o_sqlite_no_volume_nao_para_nada(self):
        a = self.depois_da_troca()
        r = self.voltar(a, "--confirmo", FAKE_VOLUME_SEM_SQLITE="1")
        self.assertEqual(r.returncode, 1)
        self.assertIn("nada foi parado", r.stdout)
        self.assertEqual(self.eventos(a), [])
        self.assertEqual(self.rodando(a), JAVA_SHA)

    def test_anterior_que_nao_fica_saudavel_mantem_o_marcador_e_nao_mexe_nos_bancos(self):
        a = self.depois_da_troca()
        r = self.voltar(a, "--confirmo", FAKE_SAUDE_ANTIGA="unhealthy")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertIn("não ficou saudável", r.stdout)
        self.assertEqual(len(self.marcador(a)), 1)
        self.assertEqual(self.com_dados(a), ["assistente_pessoal"])
        self.assertNotIn("ESTADO=voltou", r.stdout)

    def test_anterior_que_nao_fica_saudavel_devolve_as_tags_e_sobe_a_imagem_pg1_de_novo(self):
        a = self.depois_da_troca(atendimento=True)
        r = self.voltar(a, "--confirmo", FAKE_IDENT_NOVA=ANTIGA, FAKE_SAUDE_NOVA="unhealthy")
        saida = self.tudo(a, r)
        self.assertEqual(r.returncode, 1, saida)
        self.assertNotIn("ESTADO=voltou", r.stdout)
        # as tags voltaram e a imagem pg1 roda de novo nos dois servicos; o marcador e os bancos ficam como estavam
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        self.assertEqual(self.rodando(a), JAVA_SHA)
        self.assertEqual(self.rodando(a, ATEND), JAVA_SHA)
        self.assertEqual(len(self.marcador(a)), 2)
        self.assertEqual(self.com_dados(a), ["assistente_atendimento", "assistente_pessoal"])
        self.assertIn("imagem do PostgreSQL voltou", r.stdout)

    def test_anterior_e_pg1_nenhuma_sobe_o_script_avisa_sem_mexer_no_marcador(self):
        a = self.depois_da_troca()
        r = self.voltar(a, "--confirmo", FAKE_SAUDE_ANTIGA="unhealthy", FAKE_SAUDE_NOVA="unhealthy")
        self.assertEqual(r.returncode, 1)
        self.assertIn("também não ficou saudável", r.stdout)
        self.assertEqual(len(self.marcador(a)), 1)

    def test_nao_parar_deixa_tudo_como_estava(self):
        a = self.depois_da_troca()
        r = self.voltar(a, "--confirmo", FAKE_STOP_FALHA="1")
        self.assertEqual(r.returncode, 1)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        self.assertEqual(len(self.marcador(a)), 1)

    def test_renomear_falhando_so_avisa_e_a_volta_vale(self):
        a = self.depois_da_troca()
        r = self.voltar(a, "--confirmo", FAKE_RENAME_FALHA="1")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("AVISO", r.stdout)
        self.assertEqual(self.rodando(a), ANTIGA)
        self.assertFalse((a.pasta / ".banco-pg").exists())
        self.assertEqual(self.com_dados(a), ["assistente_pessoal"])  # nada foi apagado

    def test_nenhuma_senha_no_comando_nem_na_saida(self):
        a = self.depois_da_troca(atendimento=True)
        r = self.voltar(a, "--confirmo")
        self.sem_senha(a, r)


class CAF1c_Scripts(unittest.TestCase):
    """Os scripts novos e alterados seguem as regras da pasta: bash valido, lidos inteiros e sem senha escrita."""

    def test_sintaxe_do_bash(self):
        import subprocess

        from falsos import BASH, VPS, posix
        if BASH is None:
            self.skipTest("sem bash")
        for nome in ("atualizar-java.sh", "voltar-para-sqlite.sh", "backup.sh", "restaurar.sh", "contar.sh", "comum.sh",
                     "postgres-assistente.sh"):
            r = subprocess.run([BASH, "-n", posix(VPS / nome)], capture_output=True, text=True)
            self.assertEqual(r.returncode, 0, f"{nome}: {r.stderr}")

    def test_scripts_da_troca_sao_executaveis_no_git(self):
        # o modo 100644 faria o `./postgres-assistente.sh` do runbook falhar na VPS (o atualizar-java.sh o chama por `bash`, por garantia)
        import subprocess

        from falsos import RAIZ
        saida = subprocess.run(["git", "ls-files", "-s", "deploy/vps/postgres-assistente.sh", "deploy/vps/voltar-para-sqlite.sh"],
                               cwd=RAIZ, capture_output=True, text=True).stdout.splitlines()
        if len(saida) < 2:
            self.skipTest("o script novo ainda nao esta no indice do git")
        self.assertTrue(all(l.startswith("100755") for l in saida), saida)

    def test_atualizar_e_voltar_terminam_com_a_chamada_e_exit_na_mesma_linha(self):
        from falsos import VPS, ler
        self.assertTrue(ler(VPS / "atualizar-java.sh").rstrip().endswith('principal "$@"; exit'))
        self.assertTrue(ler(VPS / "voltar-para-sqlite.sh").rstrip().endswith("principal; exit"))

    def test_nenhum_script_escreve_senha_nem_a_passa_por_argumento(self):
        from falsos import VPS, ler, sem_comentarios
        for nome in ("atualizar-java.sh", "voltar-para-sqlite.sh"):
            texto = sem_comentarios(ler(VPS / nome))
            self.assertNotRegex(texto, r"PG_MIGRADOR_SENHA=[^$]")  # so recebe valor por variavel
            self.assertNotRegex(texto, r"--senha|--password|-p ?\"?\$")
        # a unica forma de passar a senha do dono: ambiente (-e sem valor)
        self.assertIn("-e PG_MIGRADOR_SENHA ", ler(VPS / "atualizar-java.sh"))


if __name__ == "__main__":
    unittest.main()
