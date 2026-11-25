"""Spec 18c, CA18.26 a CA18.28: deploy/vps/atualizar-java.sh (e comum.sh) com docker, git e flock falsos.

Interface exigida do script (a que estes testes assumem):
- le o SHA de $SSH_ORIGINAL_COMMAND ("deploy <40 hex>") ou, a mao, de $1; o SSH_ORIGINAL_COMMAND, quando existe, manda;
- ASSISTENTE_JAVA_PASTA (padrao /opt/assistente-java), DEPLOY_TENTATIVAS, DEPLOY_INTERVALO;
- git: `fetch`, `merge-base --is-ancestor <sha> origin/main` e `reset --hard <sha>` (nessa ordem);
- docker: `pull`, `tag`/`image tag`, `image inspect` (label br.com.confirmia.schema), `inspect -f '{{.State.Health.Status}}'`
  sobre `docker compose ps -q <servico>`, `compose config`, `compose up`, `compose logs`, `image prune`.
"""
import re
import unittest

from falsos import (IMG_JAVA, IMG_TRANSCRITOR, SHA, VPS, TesteComBash, ler, posix, sem_comentarios)

SCRIPT = VPS / "atualizar-java.sh"
COMUM = VPS / "comum.sh"
JAVA_SHA = f"{IMG_JAVA}:{SHA}"
TR_SHA = f"{IMG_TRANSCRITOR}:{SHA}"
SEGREDO = "segredo-sintetico-do-env-0123456789"


class Base(TesteComBash):
    def preparar(self, atual=True, anterior=True, **kw):
        a = self.ambiente(**kw)
        a.instalar_scripts()
        (a.pasta / ".env").write_text(f"JWT_SECRET={SEGREDO}\nWEBHOOK_SECRET={SEGREDO}\n", encoding="utf-8")
        if atual:
            a.imagem("assistente-java:atual", "JAVA-ATUAL-ANTIGA")
            a.imagem("assistente-transcritor:atual", "TR-ATUAL-ANTIGA")
        if anterior:
            a.imagem("assistente-java:anterior", "JAVA-ANTERIOR-ANTIGA")
            a.imagem("assistente-transcritor:anterior", "TR-ANTERIOR-ANTIGA")
        return a

    def rodar(self, a, sha=SHA, ssh=True, **env):
        e = dict(env)
        if ssh:
            e["SSH_ORIGINAL_COMMAND"] = f"deploy {sha}"
            return a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", env=e)
        return a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", sha, env=e)

    def disponiveis(self):
        self.assertTrue(SCRIPT.exists(), "deploy/vps/atualizar-java.sh ainda nao existe (spec 18c, D10)")


class CA18_26_Preparacao(Base):
    def test_CA18_26_3_nenhum_comando_roda_na_pasta_do_python(self):
        self.disponiveis()
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        decoy = posix(a.decoy_python)
        for l in a.chamadas():
            self.assertFalse(l.startswith(f"cwd={decoy} "), l)
            self.assertNotIn(decoy + "/", l)

    def test_CA18_26_4_pull_que_falha_sai_com_1_sem_tag_nova(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_PULL_FALHA="transcritor")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertEqual([l for l in a.chamadas("docker") if re.search(r" docker (image )?tag ", l)], [])
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")
        self.assertEqual(a.identidade("assistente-transcritor:atual"), "TR-ATUAL-ANTIGA")
        self.assertNotIn("ESTADO=", r.stdout)

    def test_CA18_26_5_pull_pela_metade_nao_deixa_tag_apontando_para_o_sha_novo(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_PULL_FALHA=IMG_TRANSCRITOR)
        self.assertEqual(r.returncode, 1)
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")

    def test_CA18_26_6_label_schema_diferente_de_17_recusa_sem_tag_nova(self):
        self.disponiveis()
        for schema in ("16", "18", ""):
            with self.subTest(schema=schema):
                a = self.preparar()
                r = self.rodar(a, FAKE_SCHEMA=schema)
                self.assertEqual(r.returncode, 1, r.stdout)
                self.assertEqual([l for l in a.chamadas("docker") if re.search(r" docker (image )?tag ", l)], [])
                self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")
                self.assertNotIn("ESTADO=", r.stdout)

    def test_CA18_26_7_schema_errado_nao_sobe_nada(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_SCHEMA="18")
        self.assertEqual(r.returncode, 1)
        self.assertEqual([l for l in a.chamadas("docker") if re.search(r"compose up", l)], [])

    def test_CA18_26_8_segredos_do_env_nao_aparecem_na_saida(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a)
        self.assertNotIn(SEGREDO, r.stdout + r.stderr)
        self.assertNotIn(SEGREDO, "\n".join(a.chamadas()))

    def test_CA18_26_9_rodar_duas_vezes_e_idempotente_nas_imagens(self):
        self.disponiveis()
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)

    def test_CA18_26_10_primeiro_deploy_sem_atual_nem_anterior_funciona(self):
        self.disponiveis()
        a = self.preparar(atual=False, anterior=False)
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        self.assertIsNone(a.identidade("assistente-java:anterior"))


class CA20c_SemModoDaTroca(Base):
    """Spec 20c, D3: o deploy sempre sobe e confere o Java; o .trocado (se sobrar na pasta) nao tem efeito."""

    def conferir_sobe(self, a):
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=trocado", r.stdout)
        self.assertNotIn("preparado", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        ups = [l for l in a.chamadas("docker") if "compose" in l and " up " in l + " "]
        self.assertEqual(len(ups), 1, ups)

    def test_CA20c_2_sobe_e_confere_a_saude_sem_o_trocado(self):
        self.disponiveis()
        a = self.preparar()
        self.assertFalse((a.pasta / ".trocado").exists())
        self.conferir_sobe(a)

    def test_CA20c_2_com_um_trocado_antigo_na_pasta_e_igual(self):
        self.disponiveis()
        a = self.preparar()
        (a.pasta / ".trocado").write_text("2026-11-22 abc\n", encoding="utf-8")
        self.conferir_sobe(a)

    def test_CA20c_2_saude_reprovada_volta_para_o_anterior_mesmo_com_o_trocado_antigo(self):
        self.disponiveis()
        a = self.preparar()
        (a.pasta / ".trocado").write_text("2026-11-22 abc\n", encoding="utf-8")
        r = self.rodar(a, FAKE_SAUDE_ANTES_DO_RECREATE="unhealthy")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")

    def test_CA20c_3_compose_config_invalido_recusa_sem_mexer_nas_imagens(self):
        self.disponiveis()
        for trocado in (False, True):
            with self.subTest(trocado=trocado):
                a = self.preparar()
                if trocado:
                    (a.pasta / ".trocado").write_text("x\n", encoding="utf-8")
                r = self.rodar(a, FAKE_COMPOSE_CONFIG_FALHA="1")
                self.assertEqual(r.returncode, 1, r.stdout)
                self.assertIn("docker compose config", r.stdout)
                self.assertNotIn("AVISO", r.stdout)
                self.assertEqual([l for l in a.chamadas("docker") if re.search(r" docker (image )?tag ", l)], [])
                self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")
                self.assertEqual([l for l in a.chamadas("docker") if re.search(r"compose up", l)], [])

    def test_git_so_fetch_reset_e_merge_base(self):
        self.disponiveis()
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        for l in a.chamadas("git"):
            args = l.split(" git ", 1)[1].split()
            self.assertIn(args[0], {"fetch", "reset", "merge-base"}, l)
        self.assertTrue(any(f" git reset --hard {SHA}" in l for l in a.chamadas("git")))


class CA18_27_Deploy(Base):
    def test_CA18_27_1_saudavel_promove_tags_sobe_so_os_dois_servicos_e_diz_trocado(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("ESTADO=trocado", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)
        self.assertEqual(a.identidade("assistente-java:anterior"), "JAVA-ATUAL-ANTIGA")
        self.assertEqual(a.identidade("assistente-transcritor:atual"), TR_SHA)
        self.assertEqual(a.identidade("assistente-transcritor:anterior"), "TR-ATUAL-ANTIGA")
        ups = [l for l in a.chamadas("docker") if "compose" in l and " up " in l + " "]
        self.assertEqual(len(ups), 1, ups)
        self.assertIn("up -d --no-deps transcritor assistente-java", ups[0])
        self.assertNotIn("--force-recreate", ups[0])
        self.assertTrue(any("image prune" in l for l in a.chamadas("docker")))

    def test_CA18_27_2_doente_volta_o_anterior_recria_so_os_dois_e_sai_com_1(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_SAUDE_ANTES_DO_RECREATE="unhealthy")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertNotIn("ESTADO=trocado", r.stdout)
        ups = [l for l in a.chamadas("docker") if "compose" in l and " up " in l + " "]
        self.assertEqual(len(ups), 2, ups)
        self.assertRegex(ups[1], r"up -d --no-deps --force-recreate transcritor assistente-java")
        # o :anterior (a que era a :atual antes do deploy) voltou a ser a :atual
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")
        self.assertEqual(a.identidade("assistente-transcritor:atual"), "TR-ATUAL-ANTIGA")
        self.assertTrue(any("logs" in l and "--tail 80" in l for l in a.chamadas("docker")))
        self.assertFalse(any("image prune" in l for l in a.chamadas("docker")), "nao poda imagem de um deploy que falhou")

    def test_CA18_27_3_sem_anterior_sai_com_1_e_aponta_o_runbook(self):
        self.disponiveis()
        a = self.preparar(atual=False, anterior=False)
        r = self.rodar(a, FAKE_SAUDE="unhealthy")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertRegex(r.stdout + r.stderr, r"(?i)runbook|README")
        self.assertFalse(any("--force-recreate" in l for l in a.chamadas("docker")))

    def test_CA18_27_4_nunca_down_remove_orphans_nem_cita_a_infra(self):
        self.disponiveis()
        for env in ({}, {"FAKE_SAUDE_ANTES_DO_RECREATE": "unhealthy"}, {"FAKE_SAUDE": "unhealthy"}):
            with self.subTest(env=env):
                a = self.preparar()
                self.rodar(a, **env)
                for l in a.chamadas("docker"):
                    self.assertNotRegex(l, r"\bdown\b")
                    self.assertNotIn("--remove-orphans", l)
                    self.assertNotRegex(l, r"\b(evolution|postgres|redis|caddy)\b")
                    self.assertNotRegex(l, r"\s-v\b")

    def test_CA18_27_5_java_que_nunca_fica_saudavel_termina_dentro_do_prazo_e_sai_com_1(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_SAUDE="starting", timeout=30)
        self.assertEqual(r.returncode, 1)

    def test_CA18_27_6_falha_do_up_nao_deixa_promocao_sem_rollback(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_UP_FALHA="1")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertNotIn("ESTADO=trocado", r.stdout)


class CA18_28_ShaETrava(Base):
    def rodar_ssh(self, a, comando, **env):
        env["SSH_ORIGINAL_COMMAND"] = comando
        return a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", env=env)

    def assertRecusouAntesDoReset(self, a, r):
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertEqual([l for l in a.chamadas("git") if " git reset" in l], [])
        self.assertEqual([l for l in a.chamadas("docker") if " pull " in l], [])

    def test_CA18_28_1_sha_valido_baixa_exatamente_esse_sha(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout)
        docker = "\n".join(a.chamadas("docker"))
        self.assertIn(f"pull {JAVA_SHA}", docker)
        self.assertIn(f"pull {TR_SHA}", docker)
        self.assertNotIn(":latest", docker)
        git = a.chamadas("git")
        iguais = [i for i, l in enumerate(git) if "merge-base --is-ancestor" in l and SHA in l and "origin/main" in l]
        resets = [i for i, l in enumerate(git) if f"reset --hard {SHA}" in l]
        self.assertTrue(iguais and resets and iguais[0] < resets[0], git)

    def test_CA18_28_2_a_mao_com_argumento_tambem_funciona(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, ssh=False)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn(f"pull {JAVA_SHA}", "\n".join(a.chamadas("docker")))

    def test_CA18_28_3_texto_malicioso_ou_malformado_recusa_com_1_antes_do_reset(self):
        self.disponiveis()
        invalidos = [
            "", "deploy", "deploy ", "deploy; rm -rf /", f"deploy {SHA}; rm -rf /", f"deploy {SHA} extra",
            "deploy 0123456", f"deploy {SHA[:39]}", f"deploy {SHA}0", f"deploy {SHA.upper()}", f"Deploy {SHA}",
            f"deploy $(id)", f"deploy {SHA}\nrm -rf /", f"deploy `id`", f"deploy  {SHA}", f" deploy {SHA}",
            f"deploy {SHA}\n", "rm -rf /", f"deploy {'g' * 40}", f"deploy ../../{SHA[:30]}", f"deploy -{SHA[:39]}",
            f"deploy {SHA} && id", "deploy origin/main", "deploy HEAD", "latest",
        ]
        for texto in invalidos:
            with self.subTest(texto=texto):
                a = self.preparar()
                r = self.rodar_ssh(a, texto)
                self.assertRecusouAntesDoReset(a, r)

    def test_CA18_28_4_variavel_do_ssh_manda_sobre_o_argumento(self):
        self.disponiveis()
        a = self.preparar()
        r = a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", SHA, env={"SSH_ORIGINAL_COMMAND": "deploy; id"})
        self.assertRecusouAntesDoReset(a, r)

    def test_CA18_28_5_argumento_a_mao_invalido_recusa(self):
        self.disponiveis()
        for arg in ("abc123", "", "deploy " + SHA, SHA + "x"):
            with self.subTest(arg=arg):
                a = self.preparar()
                r = a.rodar(a.pasta / "deploy" / "vps" / "atualizar-java.sh", arg)
                self.assertRecusouAntesDoReset(a, r)

    def test_CA18_28_6_sha_fora_da_origin_main_recusa_antes_do_reset(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_ANCESTRAL="1")
        self.assertRecusouAntesDoReset(a, r)
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")

    def test_CA18_28_7_trava_ocupada_nao_roda_nada(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_FLOCK_OCUPADO="1")
        self.assertEqual(r.returncode, 1)
        self.assertEqual(a.chamadas("git"), [])
        self.assertEqual(a.chamadas("docker"), [])

    def test_CA18_28_8_a_trava_espera_ate_600_s_no_mesmo_arquivo_do_python(self):
        self.disponiveis()
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertTrue(any("flock -w 600 9" in l for l in a.chamadas("flock")), a.chamadas("flock"))

    def test_CA18_28_9_o_mesmo_caminho_da_trava_nos_scripts(self):
        self.disponiveis()
        fontes = ler(SCRIPT) + (ler(COMUM) if COMUM.exists() else "")
        self.assertIn("exec 9>/tmp/assistente-deploy.lock", fontes)
        self.assertRegex(fontes, r"flock -w 600 9")

    def test_CA18_28_10_reset_que_troca_o_script_no_meio_nao_injeta_nada(self):
        self.disponiveis()
        a = self.preparar()
        alvo = a.pasta / "deploy" / "vps" / "atualizar-java.sh"
        r = self.rodar(a, FAKE_GIT_RESET_TROCA_SCRIPT=posix(alvo))
        self.assertNotIn("INJETADO-PELO-RESET", r.stdout + r.stderr)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


class CAF1e_ReexecucaoDepoisDoReset(Base):
    """Spec F1e: o reset que troca atualizar-java.sh/comum.sh faz o deploy seguir com a versao nova (uma unica vez), com a mesma trava."""

    def comum(self, a):
        return posix(a.pasta / "deploy" / "vps" / "comum.sh")

    def versoes_novas(self, r):
        return re.findall(r"^VERSAO-NOVA pid=(\d+) marca=(\S*)$", r.stdout, re.M)

    def test_CAF1e_1_script_mudou_reexecuta_uma_vez_e_a_versao_nova_decide(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        novas = self.versoes_novas(r)
        # So a execucao nova leu o comum.sh novo; a marca e o proprio PID (o exec o preserva)
        self.assertEqual(len(novas), 1, r.stdout)
        self.assertEqual(novas[0][0], novas[0][1])
        self.assertEqual(r.stdout.count("ESTADO=trocado"), 1, r.stdout)
        self.assertEqual(r.stdout.count("os scripts do deploy mudaram"), 1, r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), JAVA_SHA)

    def test_CAF1e_1_o_proprio_atualizar_java_mudou_tambem_reexecuta(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=posix(a.pasta / "deploy" / "vps" / "atualizar-java.sh"))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(r.stdout.count("os scripts do deploy mudaram"), 1, r.stdout)
        self.assertEqual(r.stdout.count("ESTADO=trocado"), 1, r.stdout)

    def test_CAF1e_1_a_versao_nova_recusa_a_imagem_que_a_antiga_aceitaria(self):
        """O incidente: a regra nova do comum.sh (aqui, outro schema/banco esperado) decide, nao a que estava na memoria."""
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a), FAKE_GIT_RESET_APENDA="SCHEMA_ESPERADO=99; BANCO_ESPERADO=zz")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertIn("esperado schema 99 ou banco zz", r.stdout)
        self.assertNotIn("ESTADO=", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")

    def test_CAF1e_1_decisao_da_versao_nova_vale_no_codigo_de_saida(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a), FAKE_SCHEMA="18")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertNotIn("ESTADO=", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")
        self.assertEqual(len(self.versoes_novas(r)), 1)

    def test_CAF1e_2_script_igual_nao_reexecuta(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertNotIn("os scripts do deploy mudaram", r.stdout)
        self.assertEqual(len([l for l in a.chamadas("git") if " git reset " in l]), 1)

    def test_CAF1e_3_com_a_marca_nunca_reexecuta_mesmo_que_o_reset_troque_o_script(self):
        self.disponiveis()
        a = self.preparar()
        # Marca "de fora" (nao e o PID): pega a trava como sempre e, mesmo com o script mudando, nao re-executa
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a), ATUALIZAR_JAVA_REEXEC="1")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertNotIn("os scripts do deploy mudaram", r.stdout)
        self.assertEqual(self.versoes_novas(r), [])
        self.assertEqual(len([l for l in a.chamadas("git") if " git reset " in l]), 1)
        self.assertEqual(len(a.chamadas("flock")), 1)

    def test_CAF1e_3_sem_laco_a_execucao_nova_que_muda_o_script_de_novo_nao_reexecuta(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        # O fake muda o script a CADA reset: houve dois (um por execucao) e so um re-exec
        self.assertEqual(len([l for l in a.chamadas("git") if " git reset " in l]), 2)
        self.assertEqual(r.stdout.count("os scripts do deploy mudaram"), 1)

    def test_CAF1e_4_a_trava_e_pega_uma_unica_vez_e_herdada_pela_execucao_nova(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(a.chamadas("flock")), 1, a.chamadas("flock"))

    def test_CAF1e_4_marca_com_o_pid_de_outro_processo_nao_herda_a_trava(self):
        """Quem nao e o dono da marca (o PID e outro) pega a trava: a marca nao pode abrir a brecha de rodar sem trava."""
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, ATUALIZAR_JAVA_REEXEC="999999")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(len(a.chamadas("flock")), 1)

    def test_CAF1e_4_trava_ocupada_continua_sem_rodar_nada_com_o_script_mudando(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_FLOCK_OCUPADO="1", FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a))
        self.assertEqual(r.returncode, 1)
        self.assertEqual(a.chamadas("git"), [])
        self.assertEqual(a.chamadas("docker"), [])

    def test_CAF1e_5_a_saida_e_os_codigos_sao_os_de_hoje_com_a_reexecucao(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a), FAKE_UP_FALHA="1")
        self.assertEqual(r.returncode, 1, r.stdout)
        self.assertNotIn("ESTADO=trocado", r.stdout)
        self.assertEqual(a.identidade("assistente-java:atual"), "JAVA-ATUAL-ANTIGA")  # rollback: a :anterior e a atual de antes

    def test_CAF1e_6_pelo_argumento_a_mao_tambem_reexecuta_com_o_mesmo_sha(self):
        self.disponiveis()
        a = self.preparar()
        r = self.rodar(a, ssh=False, FAKE_GIT_RESET_MUDA_SCRIPT=self.comum(a))
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(r.stdout.count("ESTADO=trocado"), 1)
        resets = [l for l in a.chamadas("git") if " git reset " in l]
        self.assertEqual(resets, [l for l in resets if l.endswith(f"--hard {SHA}")])
        self.assertEqual(len(resets), 2)


class EstruturaDoScript(Base):
    def test_tudo_dentro_de_principal_e_termina_em_exit(self):
        self.disponiveis()
        linhas = [l for l in ler(SCRIPT).splitlines() if l.strip()]
        self.assertRegex(linhas[-1], r'^principal "\$@"; exit$')
        self.assertRegex(ler(SCRIPT), r"(?m)^principal\(\) \{")
        self.assertRegex(ler(SCRIPT), r"set -euo pipefail")

    def test_nunca_faz_o_que_a_spec_proibe(self):
        self.disponiveis()
        fonte = sem_comentarios(ler(SCRIPT) + (ler(COMUM) if COMUM.exists() else ""))
        self.assertNotRegex(fonte, r"compose\s+down|\bdown\b\s")
        self.assertNotIn("--remove-orphans", fonte)
        self.assertNotRegex(fonte, r"/opt/assistente(?!-java)")
        # Spec F1c, D8: a unica leitura do .env e a da senha do DONO para o migrador (valor_do_env, que nunca imprime nem passa a senha por argumento)
        sem_a_leitura = re.sub(r"valor_do_env\(\) \{.*?\n\}\n", "", fonte, flags=re.S)
        self.assertEqual(fonte.count("valor_do_env()"), 1)
        self.assertNotRegex(sem_a_leitura, r"(cat|grep|sed|source|awk)[ \t]+[^\n]*[.]env\b")
        self.assertNotRegex(fonte, r"docker\s+compose[^\n]*\b(evolution|redis|caddy)\b")
        # ... e o postgres so recebe o psql que renomeia o banco da instalacao (nunca o da Evolution); os bancos novos nascem do postgres-assistente.sh
        # Unica outra mexida no postgres (achado do revisor da F1c): ler o limite do container (ps -q) e recriar so ele (up -d --no-deps postgres)
        permitidas = (r"compose exec -T postgres psql ", r"compose ps -q postgres 2>/dev/null", r"compose up -d --no-deps postgres( |;|$)")
        for linha in fonte.splitlines():
            if re.search(r"compose[^\n]*\bpostgres\b", linha):
                self.assertTrue(any(re.search(p, linha) for p in permitidas), linha)
        self.assertNotIn("-d evolution", fonte)


if __name__ == "__main__":
    unittest.main()
