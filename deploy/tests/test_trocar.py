"""Spec 18d, CA18.30 a CA18.33: deploy/vps/trocar.sh (ida e volta) com docker, crontab, ss, curl e flock falsos.

Interface exigida do script:
- `trocar.sh ida|volta`; ASSISTENTE_JAVA_PASTA (Java), ASSISTENTE_PASTA (Python, /opt/assistente), AUTHORIZED_KEYS
  (padrao ~/.ssh/authorized_keys), DEPLOY_TENTATIVAS e DEPLOY_INTERVALO; marcador $JAVA/.trocado;
- os comandos do Python sao `docker compose --project-directory $ASSISTENTE_PASTA ...`; o backup e
  `$ASSISTENTE_PASTA/deploy/backup.sh`; o schema vem de `compose exec` com `schema_migracao`;
- na chave e no cron, o que e desligado ganha o prefixo `# trocar.sh ` e o que e acrescentado termina em ` # trocar.sh`;
- saida: 0 ok, 1 recusa/falha (a ida desfeita imprime "troca desfeita"), 2 Python que nao sobe na volta.
"""
import re
import unittest

from falsos import VPS
from falsos18d import (CHAVE_EVOLUTION, ENV_JAVA, SEGREDO_JWT, SEGREDO_WEBHOOK, SENHA_ADMIN, VOLUMES, Ambiente18d,
                       TesteComBash)

SCRIPT = VPS / "trocar.sh"


class Base(TesteComBash):
    def preparar(self, marcador=False) -> Ambiente18d:
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca(marcador=marcador)
        return a

    def exige_script(self):
        self.assertTrue(SCRIPT.exists(), "deploy/vps/trocar.sh ainda nao existe (spec 18d, D13)")

    def ida(self, a, **env):
        self.exige_script()
        return a.rodar(a.vps("trocar.sh"), "ida", env=env)

    def volta(self, a, **env):
        self.exige_script()
        return a.rodar(a.vps("trocar.sh"), "volta", env=env)

    def saida(self, r):
        return r.stdout + r.stderr

    def sem_segredos(self, r):
        s = self.saida(r)
        for segredo in (SEGREDO_JWT, SEGREDO_WEBHOOK, SENHA_ADMIN, CHAVE_EVOLUTION):
            self.assertNotIn(segredo, s)

    def log_sem_destrutivos(self, a):
        log = "\n".join(a.chamadas())
        self.assertIsNone(re.search(r"\bdown\b.*(\s-v\b|--volumes)", log), log)
        self.assertNotIn("volume rm", log)
        self.assertNotIn("volume prune", log)

    def sequencia(self, a):
        """Os eventos do registro, na ordem: backup, down/up por projeto, estado."""
        eventos = []
        for l in a.chamadas():
            if "backup-python" in l:
                eventos.append("backup")
            m = re.match(r"SNAP (\S+)", l)
            if m:
                eventos.append(m.group(1))
        return eventos


class CA18_30_Ida(Base):
    def recusa(self, a, r, motivo):
        antes = a.snapshot()
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn(motivo, self.saida(r))
        self.assertFalse(any(" down" in l for l in a.chamadas("docker")), "nada pode ser desligado")
        self.assertFalse(any("backup-python" in l for l in a.chamadas()), "recusa nao roda backup")
        self.assertEqual(a.snapshot(), antes)
        self.sem_segredos(r)

    def test_CA18_30_1_marcador_presente(self):
        a = self.preparar(marcador=True)
        antes = a.snapshot()
        self.recusa(a, self.ida(a), "marcador")
        self.assertEqual(a.snapshot(), antes)

    def test_CA18_30_2_imagem_ausente(self):
        a = self.preparar()
        (a.dir / "imagens" / "assistente-java_atual").unlink()
        self.recusa(a, self.ida(a), "assistente-java:atual")

    def test_CA18_30_3_env_ausente(self):
        a = self.preparar()
        (a.pasta / ".env").unlink()
        self.recusa(a, self.ida(a), ".env")

    def test_CA18_30_4_env_com_outro_modo(self):
        a = self.preparar()
        a.escrever_env(modo=0o644)
        self.recusa(a, self.ida(a), "600")

    def test_CA18_30_5_admin_password_ausente(self):
        a = self.preparar()
        a.escrever_env("\n".join(l for l in ENV_JAVA.splitlines() if not l.startswith("ADMIN_PASSWORD")) + "\n")
        r = self.ida(a)
        self.recusa(a, r, "ADMIN_PASSWORD: ausente")

    def test_CA18_30_6_webhook_secret_curto(self):
        a = self.preparar()
        a.escrever_env(ENV_JAVA.replace(SEGREDO_WEBHOOK, "curto"))
        r = self.ida(a)
        self.recusa(a, r, "WEBHOOK_SECRET: curto")

    def test_CA18_30_7_cada_volume_ausente_aparece_na_mensagem(self):
        for volume in VOLUMES:
            with self.subTest(volume=volume):
                a = self.preparar()
                self.recusa(a, self.ida(a, FAKE_VOLUME_AUSENTE=volume), volume)

    def test_CA18_30_8_rede_proxy_ausente(self):
        a = self.preparar()
        self.recusa(a, self.ida(a, FAKE_REDE_AUSENTE="1"), "proxy")

    def test_CA18_30_9_compose_invalido(self):
        a = self.preparar()
        self.recusa(a, self.ida(a, FAKE_COMPOSE_CONFIG_FALHA="1"), "compose")

    def test_CA18_30_10_schema_diferente_de_17(self):
        a = self.preparar()
        self.recusa(a, self.ida(a, FAKE_SCHEMA_BANCO="16"), "schema")

    def test_CA18_30_11_caminho_feliz_na_ordem_e_sem_segredos(self):
        a = self.preparar()
        r = self.ida(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(self.sequencia(a), ["backup", "down:assistente", "up:assistente-java", "estado"])
        down = next(l for l in a.chamadas() if l.startswith("SNAP down:assistente"))
        self.assertIn("ak_off=1", down)      # a chave do CI do Python ja estava comentada
        self.assertIn("cron_java=2", down)   # e o cron ja era o do Java
        estado = next(l for l in a.chamadas() if l.startswith("SNAP estado"))
        self.assertIn("marcador=0", estado)  # o marcador so depois de tudo
        self.assertTrue((a.pasta / ".trocado").exists())
        self.assertTrue(any(f"--project-directory {a.py} " in l and " down" in l for l in a.chamadas("docker")))
        self.assertTrue(any(f"--project-directory {a.java} " in l and " up -d" in l for l in a.chamadas("docker")))
        self.sem_segredos(r)
        self.log_sem_destrutivos(a)

    def test_CA18_30_12_a_ida_confere_volumes_e_portas_antes_do_up(self):
        a = self.preparar()
        self.assertEqual(self.ida(a).returncode, 0)
        log = a.chamadas()
        for volume in VOLUMES:
            self.assertTrue(any(f"volume={volume}" in l for l in log), volume)
        self.assertTrue(any(l.startswith("ss ") for l in log))


class CA18_31_Volta(Base):
    def test_CA18_31_1_volta_desfaz_tudo_byte_a_byte(self):
        a = self.preparar()
        antes = a.snapshot()
        self.assertEqual(self.ida(a).returncode, 0)
        self.assertNotEqual(a.ak.read_bytes(), antes["authorized_keys"])
        self.assertNotEqual(a.cron.read_bytes(), antes["crontab.txt"])
        r = self.volta(a)
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.snapshot(), antes)
        self.assertFalse((a.pasta / ".trocado").exists())
        log = a.chamadas("docker")
        i_down = max(i for i, l in enumerate(log) if f"--project-directory {a.java} " in l and " down" in l)
        i_up = max(i for i, l in enumerate(log) if f"--project-directory {a.py} " in l and " up -d" in l)
        self.assertLess(i_down, i_up)
        self.log_sem_destrutivos(a)

    def test_CA18_31_2_volta_so_com_o_marcador_presente_nao_exigida_mas_idempotente(self):
        a = self.preparar()
        antes = a.snapshot()
        r = self.volta(a)  # sem ida antes: nada a desfazer, mas nunca danifica os arquivos
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(a.snapshot(), antes)

    def test_CA18_31_3_java_que_nao_fica_healthy_volta_sozinho(self):
        a = self.preparar()
        antes = a.snapshot()
        r = self.ida(a, FAKE_UNHEALTHY="assistente-java/assistente-java")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("troca desfeita", self.saida(r))
        self.assertEqual(a.snapshot(), antes)
        self.assertFalse((a.pasta / ".trocado").exists())
        self.assertTrue(any(f"--project-directory {a.py} " in l and " up -d" in l for l in a.chamadas("docker")))
        self.log_sem_destrutivos(a)

    def test_CA18_31_4_evolution_que_nao_chega_a_open_volta_sozinho(self):
        a = self.preparar()
        antes = a.snapshot()
        r = self.ida(a, FAKE_CONEXAO="close")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("troca desfeita", self.saida(r))
        self.assertEqual(a.snapshot(), antes)
        self.assertFalse((a.pasta / ".trocado").exists())
        self.sem_segredos(r)

    def test_CA18_31_5_caddy_parado_volta_sozinho(self):
        a = self.preparar()
        r = self.ida(a, FAKE_PARADO="assistente-java/caddy")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("troca desfeita", self.saida(r))
        self.assertFalse((a.pasta / ".trocado").exists())

    def test_CA18_31_6_up_do_java_que_falha_volta_sozinho(self):
        a = self.preparar()
        antes = a.snapshot()
        r = self.ida(a, FAKE_UP_FALHA="assistente-java")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("troca desfeita", self.saida(r))
        self.assertEqual(a.snapshot(), antes)

    def test_CA18_31_7_python_que_nao_sobe_na_volta_sai_com_2_sem_religar_o_java(self):
        a = self.preparar()
        self.assertEqual(self.ida(a).returncode, 0)
        n_antes = len([l for l in a.chamadas("docker") if f"--project-directory {a.java} " in l and " up" in l])
        r = self.volta(a, FAKE_UNHEALTHY="assistente/assistente")
        self.assertEqual(r.returncode, 2, self.saida(r))
        self.assertIn("banco danificado", self.saida(r))
        n_depois = len([l for l in a.chamadas("docker") if f"--project-directory {a.java} " in l and " up" in l])
        self.assertEqual(n_antes, n_depois)


class CA18_32_UmaPilhaPorVez(Base):
    def verifica_parou_antes_do_up(self, a, r):
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("troca desfeita", self.saida(r))
        self.assertNotIn("up:assistente-java", self.sequencia(a))
        self.assertIn("up:assistente", self.sequencia(a))  # a volta religou o Python
        self.assertFalse((a.pasta / ".trocado").exists())
        self.log_sem_destrutivos(a)

    def test_CA18_32_1_volume_ainda_em_uso_depois_do_down(self):
        a = self.preparar()
        r = self.ida(a, FAKE_EM_USO="assistente_postgres_data")
        self.assertIn("assistente_postgres_data", self.saida(r))
        self.verifica_parou_antes_do_up(a, r)

    def test_CA18_32_2_porta_443_ocupada(self):
        a = self.preparar()
        r = self.ida(a, FAKE_PORTA_OCUPADA="443")
        self.assertIn("443", self.saida(r))
        self.verifica_parou_antes_do_up(a, r)

    def test_CA18_32_3_o_script_nunca_tem_down_v_volume_rm_nem_prune(self):
        self.exige_script()
        texto = "\n".join(l for l in SCRIPT.read_text(encoding="utf-8").splitlines() if not l.lstrip().startswith("#"))
        self.assertNotRegex(texto, r"down[^\n]*(\s-v\b|--volumes)")
        self.assertNotIn("volume rm", texto)
        self.assertNotIn("volume prune", texto)


class CA18_33_NadaReligaOPython(Base):
    def test_CA18_33_1_chave_do_ci_do_python_comentada_e_a_do_java_ativa(self):
        a = self.preparar()
        self.assertEqual(self.ida(a).returncode, 0)
        texto = a.ak.read_text(encoding="utf-8")
        self.assertRegex(texto, rf'(?m)^# trocar\.sh command="{re.escape(a.py)}/deploy/atualizar\.sh"')
        ativas = "\n".join(a.ativas(a.ak))
        self.assertNotIn(f'command="{a.py}/deploy/atualizar.sh"', ativas)
        self.assertIn(f'command="{a.java}/deploy/vps/atualizar-java.sh"', ativas)
        self.assertIn("ssh-ed25519 AAAA-pessoal pessoal", ativas)

    def test_CA18_33_2_cron_chama_os_do_java_e_nao_os_do_python(self):
        a = self.preparar()
        self.assertEqual(self.ida(a).returncode, 0)
        ativas = "\n".join(a.ativas(a.cron))
        self.assertIn(f"{a.java}/deploy/vps/monitorar.sh", ativas)
        self.assertIn(f"{a.java}/deploy/vps/backup.sh", ativas)
        self.assertNotIn(f"{a.py}/deploy/", ativas)
        self.assertIn("/usr/local/bin/outra-coisa", ativas)
        self.assertEqual(len([l for l in a.ativas(a.cron) if l.rstrip().endswith("# trocar.sh")]), 2)

    def test_CA18_33_3_ida_repetida_recusa_e_nao_comenta_duas_vezes(self):
        a = self.preparar()
        self.assertEqual(self.ida(a).returncode, 0)
        depois = a.snapshot()
        r = self.ida(a)
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("marcador", self.saida(r))
        self.assertEqual(a.snapshot(), depois)
        self.assertEqual(a.ak.read_text(encoding="utf-8").count("# trocar.sh"), 1)

    def test_CA18_33_4_authorized_keys_mantem_o_modo_600(self):
        a = self.preparar()
        self.assertEqual(self.ida(a).returncode, 0)
        # o arquivo novo ganha o modo do antigo (600) antes do mv atomico; o chmod falso registra
        self.assertTrue([l for l in a.chamadas() if l.startswith("chmod 600 ") and "/.trocar." in l], a.chamadas())


if __name__ == "__main__":
    unittest.main()
