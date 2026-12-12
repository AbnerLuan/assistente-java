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
ANTERIOR_V6 = "ghcr.io/abnerluan/assistente-java:antes-fw6"
ANTERIOR_V7 = "ghcr.io/abnerluan/assistente-java:antes-fw7"
ANTERIOR_V8 = "ghcr.io/abnerluan/assistente-java:antes-fw8"
ANTERIOR_V9 = "ghcr.io/abnerluan/assistente-java:antes-fw9"
ANTERIOR_V10 = "ghcr.io/abnerluan/assistente-java:antes-fw10"
SENHA_DO_ENV = "senha-sintetica-do-dono-no-env-0001"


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

    def test_banco_na_v52_ou_alem_continua_sem_volta_e_nao_sobe_a_anterior(self):
        a = self.cenario(ANTERIOR_V5, FAKE_FLYWAY_APLICADA="52")
        envp = a.pasta / ".env"
        envp.write_text(envp.read_text(encoding="utf-8") + "ADMIN_PASSWORD=senha-sintetica-do-env\n", encoding="utf-8", newline="\n")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("não há script de volta", r.stdout)
        self.assertNotIn(f"UP assistente-java {ANTERIOR_V5}", self.eventos(a))
        self.assertNotIn("Rollback ok", r.stdout)


    # --- C1 (spec C): a V14 so acrescenta (aceite, equipe.ativacao, funcoes do cliente) e vale como a V13 ---

    def test_banco_na_v14_e_anterior_na_v10_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V10, FAKE_FLYWAY_APLICADA="14", FAKE_FLYWAY_ROTULO_NOVA="14")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Schema de pessoal na versão 14", r.stdout)
        self.assertIn("compatível com a 13", r.stdout)
        self.assertIn("compatível com a 10", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V10)

    def test_banco_na_v14_e_anterior_na_v9_atravessa_a_v10_e_exige_a_senha_do_dono_no_env(self):
        a = self.cenario(ANTERIOR_V9, FAKE_FLYWAY_APLICADA="14", FAKE_FLYWAY_ROTULO_NOVA="14")
        envp = a.pasta / ".env"
        envp.write_text(envp.read_text(encoding="utf-8") + f"ADMIN_PASSWORD={SENHA_DO_ENV}" + chr(10), encoding="utf-8", newline=chr(10))
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("compatível com a 10", r.stdout)
        self.assertIn("compatível com a 9", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V9)

    def test_banco_na_v14_e_anterior_na_v7_chega_a_v7_pela_cadeia(self):
        a = self.cenario(ANTERIOR_V7, FAKE_FLYWAY_APLICADA="14", FAKE_FLYWAY_ROTULO_NOVA="14")
        envp = a.pasta / ".env"
        envp.write_text(envp.read_text(encoding="utf-8") + f"ADMIN_PASSWORD={SENHA_DO_ENV}" + chr(10), encoding="utf-8", newline=chr(10))
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V7)

    # --- F3a: a V7 so acrescenta as funcoes do percurso (clientes_do_percurso, instancias_do_webhook); cadeia de compatibilidade 7 -> 6 -> 5 ---

    def test_banco_na_v7_e_anterior_na_v6_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V6, FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Schema de pessoal na versão 7", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V6)

    def test_banco_na_v7_e_anterior_na_v5_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V5, FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V5)

    def test_banco_na_v7_e_anterior_na_v3_leva_ao_voltar_f2a_pela_cadeia(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertIn("VOLTA_F2A assistente_pessoal", self.eventos(a), r.stdout)
        self.assertIn("voltar-f2a.sql aplicado em pessoal", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V3)

    # --- F3b: a V8 so acrescenta as tabelas de limite (limite_do_cliente, aviso_de_limite); cadeia 8 -> 7 -> 6 -> 5 ---

    def test_banco_na_v8_e_anterior_na_v7_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V7, FAKE_FLYWAY_APLICADA="8")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Schema de pessoal na versão 8", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V7)

    def test_banco_na_v8_e_anterior_na_v5_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V5, FAKE_FLYWAY_APLICADA="8")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)

    def test_banco_na_v8_e_anterior_na_v3_leva_ao_voltar_f2a_pela_cadeia(self):
        a = self.cenario(ANTERIOR_V3, FAKE_FLYWAY_APLICADA="8")
        r = self.deploy(a)
        self.assertIn("VOLTA_F2A assistente_pessoal", self.eventos(a), r.stdout)
        self.assertIn("voltar-f2a.sql aplicado em pessoal", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V3)

    # --- F3c: a V9 so acrescenta colunas com DEFAULT e indices em webhook_evento e mensagem; a imagem anterior (V8) roda igual sobre ela ---

    def test_banco_na_v9_e_anterior_na_v8_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V8, FAKE_FLYWAY_APLICADA="9")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Schema de pessoal na versão 9", r.stdout)
        self.assertIn("compatível com a 8", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V8)

    def test_banco_na_v9_e_anterior_na_v7_nao_mexe_no_schema(self):
        a = self.cenario(ANTERIOR_V7, FAKE_FLYWAY_APLICADA="9")
        r = self.deploy(a)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Schema de pessoal na versão 9", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V7)


# Migracoes reservadas a uma frente que ainda nao entrou na main.
# 52 e 53: a V52 (acompanhado_ate, lote 3) e a V53 (anual no cartão, lote 4) são de outros PRs; os elos 54 -> 53 e 53 -> 52 só fecham quando elas entrarem na main (saem desta lista no merge).
MIGRACOES_RESERVADAS: set[int] = {52, 53}


class TabelaDeCompatibilidade(unittest.TestCase):
    """A tabela versao_compativel_com do atualizar-java.sh confere com db/migration: cada elo aponta para a migracao anterior e so existe para
    migracao que o script conhece (aditiva); a maior versao do Flyway e a do rotulo do Dockerfile."""

    def tabela(self):
        script = (RAIZ / "deploy/vps/atualizar-java.sh").read_text(encoding="utf-8")
        corpo = re.search(r"versao_compativel_com\(\) \{\s+case \$1 in(.*?)esac", script, re.S)
        self.assertIsNotNone(corpo, "o atualizar-java.sh precisa da tabela versao_compativel_com")
        return {int(m.group(1)): int(m.group(2)) for m in re.finditer(r"^\s+(\d+)\) echo (\d+) ;;", corpo.group(1), re.M)}

    def test_cada_elo_aponta_para_a_migracao_anterior_e_a_cadeia_chega_a_f2a(self):
        versoes = {int(m.group(1)) for f in (RAIZ / "src/main/resources/db/migration").glob("V*__*.sql") if (m := re.match(r"V(\d+)__", f.name))}
        tabela = self.tabela()
        self.assertTrue(tabela, "tabela vazia")
        for versao, anterior in tabela.items():
            self.assertIn(versao, versoes, f"V{versao} nao existe em db/migration")
            self.assertEqual(anterior, versao - 1)
            self.assertTrue(anterior in versoes or anterior in MIGRACOES_RESERVADAS or anterior == 5, f"o elo {versao} -> {anterior} aponta para uma migracao que nao existe em db/migration")
        self.assertEqual(min(tabela.values()), 5, "a cadeia termina na F2a (V5)")
        self.assertEqual(max(tabela), max(versoes), "a maior migracao precisa estar na tabela (ou ser tratada de outro jeito)")


    def test_a_cadeia_37_38_39_40_vale_cada_uma_como_a_anterior(self):
        # V37 (M, memoria do contato), V38 (I2c), V39 (O5, funcoes do cliente) e V40 (O6, cliente de cada registro do log): so acrescentam
        self.assertEqual([self.tabela()[v] for v in (37, 38, 39, 40)], [36, 37, 38, 39])

    def test_a_v15_do_modelo_de_nicho_so_acrescenta_e_vale_como_a_v14(self):
        self.assertEqual(self.tabela()[15], 14)

    def test_a_v18_e_a_v19_do_suporte_so_acrescentam_e_valem_como_a_anterior(self):
        self.assertEqual(self.tabela()[19], 18)
        self.assertEqual(self.tabela()[18], 17)

    def test_a_v25_do_alerta_da_equipe_so_acrescenta_e_vale_como_a_v24(self):
        self.assertEqual(self.tabela()[25], 24)

    def test_a_v17_do_cadastro_por_email_so_acrescenta_e_vale_como_a_v16(self):
        self.assertEqual(self.tabela()[17], 16)

    def test_a_v22_do_formulario_de_ativacao_so_acrescenta_e_vale_como_a_v21(self):
        # Na integração (V18 a V21 entram antes) o elo 22 -> 21 já é o certo; nesta branch a V21 ainda não existe
        self.assertEqual(self.tabela()[22], 21)

    def test_a_v16_do_vp_so_acrescenta_e_vale_como_a_v15(self):
        self.assertEqual(self.tabela()[16], 15)
        self.assertEqual(self.tabela()[13], 12)

    def test_a_v10_da_equipe_so_acrescenta_e_vale_como_a_v9(self):
        self.assertEqual(self.tabela()[10], 9)

    def test_a_v11_e_a_v12_da_f4b_so_acrescentam_e_a_cadeia_e_12_11_10(self):
        tabela = self.tabela()
        self.assertEqual(tabela[12], 11)
        self.assertEqual(tabela[11], 10)
        self.assertEqual(tabela[10], 9)

    def test_a_v14_da_conta_so_acrescenta_e_vale_como_a_v13(self):
        # C1 (spec C): so acrescenta (tabela de negocio com tenant_id, coluna anulavel, funcoes) e alarga um CHECK
        self.assertEqual(self.tabela()[14], 13)


class VoltaDaCamadaDaEquipe(Troca):
    """Spec F4a (D8, CAF4.14): a V10 so acrescenta, mas a imagem anterior a ela (rotulo do Flyway abaixo de 10) confere a senha do dono pela ADMIN_PASSWORD do .env do
    perfil e nao sobe sem ela: o atualizar-java.sh RECUSA a volta (e o deploy de imagem antiga) se o .env do perfil nao tem a senha. Nunca imprime o valor dela."""

    def cenario(self, anterior, admin=SENHA_DO_ENV, atendimento=False, admin_atend=None, **env):
        padrao = {"FAKE_IDENT_NOVA": JAVA_SHA, "FAKE_SAUDE_NOVA": "unhealthy", "FAKE_SAUDE_ANTIGA": "healthy", "FAKE_FLYWAY_ROTULO_NOVA": "10"}
        padrao.update(env)
        a = self.preparar(sqlite=False, atendimento=atendimento, **padrao)
        a.imagem("assistente-java:atual", anterior)
        a.imagem("assistente-java:anterior", "JAVA-MAIS-ANTIGA")
        (a.dir / "rodando" / "assistente-java").write_text(anterior, encoding="utf-8")
        linhas = "pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n"
        if atendimento:
            linhas += "atendimento 2026-11-25T10:00:00 abc pre-pg-y.db\n"
            envat = (a.pasta / ".env.atendimento")
            envat.write_text("WEBHOOK_SECRET=x\n" + (f"ADMIN_PASSWORD={admin_atend}\n" if admin_atend is not None else ""), encoding="utf-8", newline="\n")
        (a.pasta / ".banco-pg").write_text(linhas, encoding="utf-8", newline="\n")
        if admin is not None:
            envp = a.pasta / ".env"
            envp.write_text(envp.read_text(encoding="utf-8") + f"ADMIN_PASSWORD={admin}\n", encoding="utf-8", newline="\n")
        return a

    def ups(self, a, imagem):
        return [e for e in self.eventos(a) if e == f"UP assistente-java {imagem}"]

    def test_volta_para_imagem_anterior_a_v10_sem_admin_password_recusa_antes_de_subir_a_anterior(self):
        a = self.cenario(ANTERIOR_V9, admin=None, FAKE_FLYWAY_APLICADA="10")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("ADMIN_PASSWORD", r.stdout)
        self.assertIn("o dono ficaria fora", r.stdout)
        self.assertIn("spec X", r.stdout)
        self.assertIn("A imagem anterior NÃO foi subida", r.stdout)
        self.assertEqual(self.ups(a, ANTERIOR_V9), [])
        self.assertNotIn("Rollback ok", r.stdout)

    def test_volta_com_admin_password_no_env_sobe_a_anterior_e_nunca_mostra_a_senha(self):
        a = self.cenario(ANTERIOR_V9, FAKE_FLYWAY_APLICADA="10")
        r = self.deploy(a)
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V9)
        self.assertNotIn(SENHA_DO_ENV, r.stdout + "\n".join(a.chamadas()))

    def test_admin_password_vazia_so_com_espacos_ou_com_aspas_vazias_conta_como_ausente(self):
        for valor in ("", "   ", '""', "''", " \t "):
            with self.subTest(valor=valor):
                a = self.cenario(ANTERIOR_V9, admin=valor, FAKE_FLYWAY_APLICADA="10")
                r = self.deploy(a)
                self.assertNotEqual(r.returncode, 0, r.stdout)
                self.assertEqual(self.ups(a, ANTERIOR_V9), [])
                self.assertNotIn("Rollback ok", r.stdout)

    def test_admin_password_entre_aspas_vale(self):
        a = self.cenario(ANTERIOR_V9, admin=f'"{SENHA_DO_ENV}"', FAKE_FLYWAY_APLICADA="10")
        self.assertIn("Rollback ok", self.deploy(a).stdout)

    def test_anterior_que_ja_traz_a_v10_nao_exige_a_senha(self):
        a = self.cenario(ANTERIOR_V10, admin=None, FAKE_FLYWAY_APLICADA="10")
        r = self.deploy(a)
        self.assertIn("Rollback ok", r.stdout)
        self.assertNotIn("ADMIN_PASSWORD", r.stdout)

    def test_banco_abaixo_da_v10_nao_exige_a_senha(self):
        a = self.cenario(ANTERIOR_V9, admin=None, FAKE_FLYWAY_APLICADA="7")
        r = self.deploy(a)
        self.assertNotIn("o dono ficaria fora", r.stdout)

    def test_atendimento_confere_o_env_dele_e_nao_o_do_pessoal(self):
        a = self.cenario(ANTERIOR_V9, atendimento=True, admin_atend=None, FAKE_FLYWAY_APLICADA="10")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn(".env.atendimento", r.stdout)
        self.assertEqual(self.ups(a, ANTERIOR_V9), [])
        # com a senha nos dois, a volta segue
        b = self.cenario(ANTERIOR_V9, atendimento=True, admin_atend=SENHA_DO_ENV + "-atend", FAKE_FLYWAY_APLICADA="10")
        self.assertIn("Rollback ok", self.deploy(b).stdout)

    def test_deploy_de_imagem_antiga_sobre_o_banco_na_v10_sem_senha_recusa_sem_trocar_tag(self):
        a = self.cenario(ANTIGA, admin=None, FAKE_FLYWAY_APLICADA="10", FAKE_FLYWAY_ROTULO_NOVA="9")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("o dono ficaria fora", r.stdout)
        self.assertIn("Nada foi trocado", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), ANTIGA, "nenhuma tag foi trocada")
        self.assertNotIn(f"UP assistente-java {JAVA_SHA}", self.eventos(a))

    def test_deploy_de_imagem_antiga_com_a_senha_no_env_segue(self):
        a = self.cenario(ANTIGA, FAKE_FLYWAY_APLICADA="10", FAKE_FLYWAY_ROTULO_NOVA="9", FAKE_SAUDE_NOVA="healthy")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout)

    def test_deploy_normal_da_v10_nao_pede_a_senha(self):
        a = self.cenario(ANTIGA, admin=None, FAKE_FLYWAY_APLICADA="10", FAKE_FLYWAY_ROTULO_NOVA="10", FAKE_SAUDE_NOVA="healthy")
        r = self.deploy(a)
        self.assertEqual(r.returncode, 0, r.stdout)
        self.assertNotIn("o dono ficaria fora", r.stdout)


class VoltaDaF4b(Troca):
    """Spec F4b (CAF4.24): a V11 e a V12 so acrescentam (tabela de acesso, modelo comercial, duas funcoes), tudo no schema equipe: o banco na 12 conta como na 10 para a volta
    para a imagem da F4a (rotulo 10), que sobe sem script e sem exigir a ADMIN_PASSWORD (ela ja tem a camada da equipe)."""

    def cenario(self, anterior, **env):
        padrao = {"FAKE_IDENT_NOVA": JAVA_SHA, "FAKE_SAUDE_NOVA": "unhealthy", "FAKE_SAUDE_ANTIGA": "healthy", "FAKE_FLYWAY_ROTULO_NOVA": "12"}
        padrao.update(env)
        a = self.preparar(sqlite=False, **padrao)
        a.imagem("assistente-java:atual", anterior)
        a.imagem("assistente-java:anterior", "JAVA-MAIS-ANTIGA")
        (a.dir / "rodando" / "assistente-java").write_text(anterior, encoding="utf-8")
        (a.pasta / ".banco-pg").write_text("pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n", encoding="utf-8", newline="\n")
        return a

    def test_banco_na_v12_e_anterior_da_f4a_conta_como_v10_e_sobe_sem_script(self):
        a = self.cenario(ANTERIOR_V10, FAKE_FLYWAY_APLICADA="12")
        r = self.deploy(a)
        self.assertIn("Schema de pessoal na versão 12 (só acrescenta, compatível com a 11)", r.stdout)
        self.assertIn("Schema de pessoal na versão 11 (só acrescenta, compatível com a 10)", r.stdout)
        self.assertIn("nada a desfazer", r.stdout)
        self.assertNotIn("VOLTA_F2A assistente_pessoal", self.eventos(a))
        self.assertIn("Rollback ok", r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V10)

    def test_banco_na_v11_e_anterior_da_f4a_tambem_sobe(self):
        a = self.cenario(ANTERIOR_V10, FAKE_FLYWAY_APLICADA="11")
        r = self.deploy(a)
        self.assertIn("Schema de pessoal na versão 11 (só acrescenta, compatível com a 10)", r.stdout)
        self.assertIn("Rollback ok", r.stdout)

    def test_banco_na_v12_e_anterior_a_v10_ainda_exige_a_admin_password(self):
        a = self.cenario(ANTERIOR_V9, FAKE_FLYWAY_APLICADA="12")
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("o dono ficaria fora", r.stdout)
        self.assertEqual([e for e in self.eventos(a) if e == f"UP assistente-java {ANTERIOR_V9}"], [])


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
