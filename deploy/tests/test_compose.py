"""Spec 18c, CA18.22 (compose da pilha) e CA18.24 (soma dos mem_limit): `docker compose config --format json`.

O `config` nao precisa do daemon; sem a CLI do compose o teste e pulado com aviso. Interface exigida: o arquivo
deploy/vps/docker-compose.yml e usado com `--project-directory <raiz do repo>` (o `.env` e os caminhos relativos
resolvem na raiz, que na VPS e /opt/assistente-java): o Caddy monta `./deploy/vps/caddy` em /etc/caddy/deploy.
"""
import json
import os
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from falsos import VPS, ler, sha256

COMPOSE = VPS / "docker-compose.yml"
REF = VPS / "referencia" / "docker-compose.python.yml"
SHA_COMPOSE_PY = "aee610586fbd2c4f76e4020d8c42a8afd50e2544e42555f94ebdfe0e5cc3ad3b"  # py:docker-compose.yml @ 2615734
SERVICOS = {"evolution", "postgres", "redis", "caddy", "assistente-java", "transcritor"}
VOLUMES = {"dados": "assistente_dados", "evolution_data": "assistente_evolution_data",
           "evolution_store": "assistente_evolution_store", "postgres_data": "assistente_postgres_data",
           "redis_data": "assistente_redis_data", "modelos": "assistente_modelos",
           "caddy_data": "assistente_caddy_data", "caddy_config": "assistente_caddy_config"}
MB = 1024 * 1024
ENV_SINTETICO = ("AUTHENTICATION_API_KEY=chave-sintetica-evolution-0000000000\nPOSTGRES_PASSWORD=senha-sintetica-pg\n"
                 "JWT_SECRET=jwt-sintetico-nao-vaza\nWEBHOOK_SECRET=webhook-sintetico-nao-vaza-0000000000\n"
                 "ADMIN_PASSWORD=admin-sintetica\nPAINEL_ENDERECO=painel.example.com\nIP_PUBLICO=203.0.113.10\n"
                 "ATENDIMENTO_ENDERECO=atendimento.example.com\nSITE_ENDERECO=site.example.com\n")


ENV_ATEND_SINTETICO = "SO_DO_ATENDIMENTO=atend-sintetico-so-dele\nWEBHOOK_SECRET=webhook-atend-sintetico-0000000000000\n"


def duracao_s(txt: str) -> float:
    total = 0.0
    for n, u in re.findall(r"(\d+(?:\.\d+)?)(h|m|s)", txt):
        total += float(n) * {"h": 3600, "m": 60, "s": 1}[u]
    return total


def compose_config(arquivo: Path, projeto: Path, extra_env=None, perfis=()):
    try:
        v = subprocess.run(["docker", "compose", "version"], capture_output=True, timeout=30)
    except (FileNotFoundError, subprocess.TimeoutExpired):
        raise unittest.SkipTest("sem docker compose (aviso: CA18.22 nao verificado aqui)")
    if v.returncode != 0:
        raise unittest.SkipTest("sem docker compose (aviso: CA18.22 nao verificado aqui)")
    env = {k: val for k, val in os.environ.items() if not re.match(r"(?i)^(COMPOSE_|WHISPER_|EVOLUTION_PORTA|POSTGRES_|AUTHENTICATION_)", k)}
    env.update(extra_env or {})
    cmd = ["docker", "compose", "--project-directory", str(projeto), "-f", str(arquivo), "--env-file",
           str(projeto / ".env")]
    for p in perfis:
        cmd += ["--profile", p]
    r = subprocess.run(cmd + ["config", "--format", "json"], capture_output=True, text=True, env=env, timeout=60,
                       encoding="utf-8")
    if r.returncode != 0:
        raise AssertionError("docker compose config falhou:\n" + r.stderr)
    return json.loads(r.stdout)


class Base(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        assert COMPOSE.exists(), "deploy/vps/docker-compose.yml ainda nao existe (spec 18c, D5)"
        assert REF.exists(), "deploy/vps/referencia/docker-compose.python.yml ainda nao existe (spec 18c, D5)"
        cls.tmp = Path(tempfile.mkdtemp(prefix="t18c-compose-"))
        cls.projeto = cls.tmp / "assistente-java"
        (cls.projeto / "deploy").mkdir(parents=True)
        shutil.copytree(VPS, cls.projeto / "deploy" / "vps", ignore=shutil.ignore_patterns("*.sh"))
        (cls.projeto / ".env").write_text(ENV_SINTETICO, encoding="utf-8")
        (cls.projeto / ".env.atendimento").write_text(ENV_ATEND_SINTETICO, encoding="utf-8")
        cls.ref_dir = cls.tmp / "python"
        cls.ref_dir.mkdir()
        shutil.copy(REF, cls.ref_dir / "docker-compose.yml")
        (cls.ref_dir / ".env").write_text(ENV_SINTETICO, encoding="utf-8")
        cls.cfg = compose_config(cls.projeto / "deploy" / "vps" / "docker-compose.yml", cls.projeto)
        cls.ref = compose_config(cls.ref_dir / "docker-compose.yml", cls.ref_dir)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(getattr(cls, "tmp", "."), ignore_errors=True)

    @property
    def s(self):
        return self.cfg["services"]


class CA18_22_Compose(Base):
    def test_CA18_22_1_servicos_exatos(self):
        self.assertEqual(set(self.s), SERVICOS)
        self.assertEqual(self.cfg["name"], "assistente-java")

    def test_CA18_22_2_referencia_e_o_compose_do_python_2615734(self):
        self.assertEqual(sha256(REF), SHA_COMPOSE_PY)

    def test_CA18_22_3_infra_igual_a_referencia_menos_os_volumes(self):
        for nome in ("evolution", "postgres", "redis"):
            a, b = dict(self.s[nome]), dict(self.ref["services"][nome])
            for d in (a, b):
                d.pop("volumes", None)
            self.assertEqual(a, b, nome)

    def test_CA18_22_4_volumes_dos_servicos_da_infra_apontam_para_os_mesmos_destinos(self):
        for nome in ("evolution", "postgres", "redis"):
            alvo = lambda cfg: sorted((v["source"], v["target"]) for v in cfg["services"][nome]["volumes"])
            self.assertEqual(alvo(self.cfg), alvo(self.ref), nome)

    def test_CA18_22_5_oito_volumes_external_com_os_nomes_reais(self):
        vols = self.cfg["volumes"]
        self.assertEqual({k: v.get("name") for k, v in vols.items()}, VOLUMES)
        for k, v in vols.items():
            self.assertTrue(v.get("external"), k)
        self.assertNotIn("dados_atendimento", vols)
        self.assertNotIn("dados_atendimento", json.dumps(self.cfg))

    def test_CA18_22_6_rede_proxy_external(self):
        p = self.cfg["networks"]["proxy"]
        self.assertTrue(p.get("external"))
        self.assertEqual(p.get("name"), "proxy")

    def test_CA18_22_7_so_caddy_e_evolution_publicam_porta(self):
        for nome, svc in self.s.items():
            if nome not in ("caddy", "evolution"):
                self.assertFalse(svc.get("ports"), nome)
        pubs = sorted((str(p["published"]), p["target"], p.get("protocol", "tcp")) for p in self.s["caddy"]["ports"])
        self.assertEqual(pubs, [("443", 443, "tcp"), ("443", 443, "udp"), ("80", 80, "tcp")])
        evo = self.s["evolution"]["ports"]
        self.assertEqual([(str(p["published"]), p["target"]) for p in evo], [("8080", 8080)])
        self.assertIn('"${EVOLUTION_PORTA:-8080}:8080"', ler(COMPOSE))

    def test_CA18_22_8_assistente_java_rede_imagem_e_ambiente(self):
        j = self.s["assistente-java"]
        self.assertIn("assistente", j["networks"]["default"]["aliases"])
        self.assertEqual(j["environment"]["BOT_URL_INTERNA"], "http://assistente:8000")
        self.assertEqual(j["environment"]["EVOLUTION_URL"], "http://evolution:8080")
        self.assertEqual(j["environment"]["TRANSCRITOR_URL"], "http://transcritor:9000")
        self.assertEqual(j["image"], "assistente-java:atual")
        self.assertEqual(j["pull_policy"], "never")
        self.assertEqual(j["environment"]["WEBHOOK_SECRET"], "webhook-sintetico-nao-vaza-0000000000")  # veio do .env
        self.assertFalse(j.get("ports"))
        self.assertEqual(set(j.get("depends_on") or {}), {"evolution", "transcritor"})

    def test_CA18_22_9_assistente_java_desligamento_memoria_e_log(self):
        j = self.s["assistente-java"]
        self.assertEqual(duracao_s(j["stop_grace_period"]), 75)
        self.assertEqual(int(j["mem_limit"]), 512 * MB)
        self.assertEqual(j["logging"]["driver"], "json-file")
        self.assertEqual(j["logging"]["options"], {"max-size": "10m", "max-file": "5"})
        self.assertIn("-Xmx320m", j["environment"].get("JAVA_TOOL_OPTIONS", ""))
        self.assertIn("-XX:+UseSerialGC", j["environment"]["JAVA_TOOL_OPTIONS"])
        self.assertTrue(j.get("restart") == "unless-stopped")

    def test_CA18_22_10_stop_grace_cobre_o_pior_caso_da_18b_mais_10_s(self):
        # PIOR_CASO (18b) = soma das tres fases em PrazosDoDesligamento; le as parcelas e soma.
        fonte = (Path(__file__).resolve().parents[2] / "src" / "main" / "java" / "br" / "com" / "confirmia"
                 / "assistente" / "nucleo" / "PrazosDoDesligamento.java").read_text(encoding="utf-8")
        prazos = {n: int(v) for n, v in re.findall(r"Duration\s+(PRAZO_\w+)\s*=\s*Duration\.ofSeconds\((\d+)\)", fonte)}
        soma = re.search(r"PIOR_CASO\s*=\s*([\w.()]+);", fonte).group(1)
        parcelas = re.findall(r"PRAZO_\w+", soma)
        self.assertEqual(set(parcelas), {"PRAZO_HTTP_E_WEBHOOK", "PRAZO_LEMBRETES", "PRAZO_LOGS"})
        pior = sum(prazos[n] for n in parcelas)
        self.assertEqual(pior, 60)
        self.assertGreaterEqual(duracao_s(self.s["assistente-java"]["stop_grace_period"]), pior + 10)

    def test_CA18_22_11_assistente_java_so_monta_o_volume_dados(self):
        vols = self.s["assistente-java"].get("volumes") or []
        self.assertEqual([(v["source"], v["target"]) for v in vols], [("dados", "/dados")])

    def test_CA18_22_12_transcritor(self):
        t = self.s["transcritor"]
        self.assertEqual(int(t["mem_limit"]), 1536 * MB)
        self.assertFalse(t.get("ports"))
        self.assertEqual(list((t.get("networks") or {"default": {}})), ["default"])
        env = t.get("environment") or {}
        self.assertEqual(env["WHISPER_MODELO"], "large-v3-turbo")
        self.assertEqual(env["WHISPER_OCIOSO_S"], "600")
        for k in env:
            self.assertNotRegex(k, r"(?i)SECRET|TOKEN|PASSWORD|SENHA|KEY|ADMIN|JWT|WEBHOOK|CENTRAL", k)
        self.assertNotIn("nao-vaza", json.dumps(t))
        self.assertNotIn("env_file", t)
        self.assertNotIn("proxy", t.get("networks") or {})

    def test_CA18_22_13_transcritor_le_as_variaveis_whisper_do_ambiente_por_interpolacao(self):
        extra = {"WHISPER_MODELO": "small", "WHISPER_OCIOSO_S": "90", "WHISPER_DEVICE": "cpu", "WHISPER_COMPUTE": "int8"}
        cfg = compose_config(self.projeto / "deploy" / "vps" / "docker-compose.yml", self.projeto, extra)
        env = cfg["services"]["transcritor"]["environment"]
        self.assertEqual((env["WHISPER_MODELO"], env["WHISPER_OCIOSO_S"]), ("small", "90"))

    def test_CA18_22_14_caddy(self):
        c = self.s["caddy"]
        self.assertEqual(c["image"], "caddy:2-alpine")
        self.assertEqual(int(c["mem_limit"]), 128 * MB)
        self.assertEqual(c["command"], ["caddy", "run", "--config", "/etc/caddy/deploy/Caddyfile", "--adapter", "caddyfile"])
        self.assertLessEqual({"PAINEL_ENDERECO", "IP_PUBLICO", "ATENDIMENTO_ENDERECO", "SITE_ENDERECO"}, set(c["environment"]))
        self.assertEqual(set(c["networks"]), {"default", "proxy"})
        self.assertEqual(set(c["depends_on"]), {"assistente-java"})
        montagens = {v["target"]: v for v in c["volumes"]}
        self.assertEqual(set(montagens), {"/etc/caddy/deploy", "/etc/caddy/sites", "/etc/caddy/estado", "/data", "/config"})  # 19a: o estado
        self.assertTrue(montagens["/etc/caddy/deploy"]["source"].replace("\\", "/").endswith("assistente-java/deploy/vps/caddy"))
        self.assertTrue(montagens["/etc/caddy/deploy"].get("read_only"))
        self.assertEqual(montagens["/etc/caddy/sites"]["source"], "/opt/caddy-sites")
        self.assertTrue(montagens["/etc/caddy/sites"].get("read_only"))
        self.assertEqual((montagens["/data"]["source"], montagens["/config"]["source"]), ("caddy_data", "caddy_config"))

    def test_CA18_22_15_sem_atendimento_migrador_nem_servico_python(self):
        texto = ler(COMPOSE)
        # o profile atendimento-java e o .env.atendimento entram na 19a (CA19.1); o resto segue proibido
        for proibido in ("migrador", "build:", "COMPOSE_PROFILES", "assistente:latest"):
            self.assertNotIn(proibido, texto)
        self.assertNotIn("atendimento", set(self.s))

    def test_CA18_22_16_todo_servico_tem_limite_de_memoria(self):
        for nome, svc in self.s.items():
            self.assertTrue(svc.get("mem_limit"), nome)


def esta_no_ambiente(svc, nome):
    return nome in (svc.get("environment") or {})


class CA19_1_ComposeDoAtendimento(Base):
    """Spec 19a, CA19.1 (D2, D7): o servico assistente-java-atendimento, no profile atendimento-java."""

    @classmethod
    def setUpClass(cls):
        super().setUpClass()
        cls.com = compose_config(cls.projeto / "deploy" / "vps" / "docker-compose.yml", cls.projeto,
                                 perfis=("atendimento-java",))

    @property
    def a(self):
        return self.com["services"]["assistente-java-atendimento"]

    def test_CA19_1_1_sem_o_profile_sao_os_seis_e_com_ele_sao_sete(self):
        self.assertEqual(set(self.s), SERVICOS)
        self.assertEqual(set(self.com["services"]), SERVICOS | {"assistente-java-atendimento"})

    def test_CA19_1_2_ambiente_rede_imagem_e_memoria(self):
        a = self.a
        env = a["environment"]
        self.assertEqual(env["PERFIL"], "ATENDIMENTO")
        self.assertEqual(env["BOT_URL_INTERNA"], "http://atendimento:8000")
        self.assertEqual(env["EVOLUTION_URL"], "http://evolution:8080")
        self.assertEqual(env["TRANSCRITOR_URL"], "http://transcritor:9000")
        self.assertEqual(env["TZ"], "America/Sao_Paulo")
        self.assertIn("-Xmx320m", env["JAVA_TOOL_OPTIONS"])
        self.assertIn("-XX:+UseSerialGC", env["JAVA_TOOL_OPTIONS"])
        self.assertIn("atendimento", a["networks"]["default"]["aliases"])
        self.assertEqual(a["image"], "assistente-java:atual")
        self.assertEqual(a["pull_policy"], "never")
        self.assertEqual(int(a["mem_limit"]), 512 * MB)
        self.assertEqual(a["restart"], "unless-stopped")
        self.assertEqual(a["logging"]["options"], {"max-size": "10m", "max-file": "5"})
        self.assertEqual(set(a.get("depends_on") or {}), {"evolution", "transcritor"})

    def test_CA19_1_3_env_file_so_o_do_atendimento_e_o_do_pessoal_nao_vaza(self):
        a, j = self.a, self.com["services"]["assistente-java"]
        self.assertEqual(a["environment"]["SO_DO_ATENDIMENTO"], "atend-sintetico-so-dele")
        self.assertFalse(esta_no_ambiente(j, "SO_DO_ATENDIMENTO"))
        # o .env do PESSOAL nunca entra no atendimento (garantia 8): so o WEBHOOK_SECRET do .env.atendimento
        self.assertEqual(a["environment"]["WEBHOOK_SECRET"], "webhook-atend-sintetico-0000000000000")
        for var in ("JWT_SECRET", "ADMIN_PASSWORD", "AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD"):
            self.assertFalse(esta_no_ambiente(a, var), var)
        texto = ler(COMPOSE)
        self.assertEqual(len(re.findall(r"env_file:\s*\.env\.atendimento", texto)), 1)

    def test_CA19_1_4_monta_so_o_volume_do_atendimento_sem_porta_e_fora_da_proxy(self):
        a = self.a
        self.assertEqual([(v["source"], v["target"]) for v in a["volumes"]], [("dados_atendimento", "/dados")])
        self.assertEqual(self.com["volumes"]["dados_atendimento"]["name"], "assistente_dados_atendimento")
        self.assertTrue(self.com["volumes"]["dados_atendimento"]["external"])
        self.assertFalse(a.get("ports"))
        self.assertNotIn("proxy", a["networks"])

    def test_CA19_1_5_stop_grace_cobre_o_pior_caso_do_atendimento_mais_10_s(self):
        fonte = (Path(__file__).resolve().parents[2] / "src" / "main" / "java" / "br" / "com" / "confirmia"
                 / "assistente" / "nucleo" / "PrazosDoDesligamento.java").read_text(encoding="utf-8")
        prazos = {n: int(v) for n, v in re.findall(r"Duration\s+(PRAZO_\w+)\s*=\s*Duration\.ofSeconds\((\d+)\)", fonte)}
        soma = re.search(r"PIOR_CASO_ATENDIMENTO\s*=\s*([\w.()\s]+);", fonte).group(1)
        pior = sum(prazos[n] for n in re.findall(r"PRAZO_\w+", soma))
        self.assertEqual(pior, 85)
        grace = duracao_s(self.a["stop_grace_period"])
        self.assertEqual(grace, 100)
        self.assertGreaterEqual(grace, pior + 10)
        # o do PESSOAL segue em 75 s
        self.assertEqual(duracao_s(self.com["services"]["assistente-java"]["stop_grace_period"]), 75)

    def test_CA19_1_6_caddy_nao_depende_do_atendimento_e_monta_o_estado(self):
        c = self.com["services"]["caddy"]
        self.assertEqual(set(c["depends_on"]), {"assistente-java"})
        montagens = {v["target"]: v for v in c["volumes"]}
        self.assertIn("/etc/caddy/estado", montagens)
        self.assertTrue(montagens["/etc/caddy/estado"].get("read_only"))
        self.assertTrue(montagens["/etc/caddy/estado"]["source"].replace("\\", "/").endswith("assistente-java/caddy-estado"))

    def test_CA19_1_7_soma_dos_mem_limit_com_o_profile_e_4992m(self):
        self.assertEqual(sum(int(s["mem_limit"]) for s in self.com["services"].values()), 4992 * MB)

    def test_CA19_1_8_o_profile_nao_se_chama_atendimento(self):
        # o .env do Java traz COMPOSE_PROFILES=vps,atendimento: um profile `atendimento` ligaria o servico no primeiro up
        self.assertEqual(self.a["profiles"], ["atendimento-java"])
        texto = ler(COMPOSE)
        self.assertNotRegex(texto, r"profiles:\s*\[\s*atendimento\s*\]")


class CA18_24_SomaDosLimites(Base):
    def test_CA18_24_3_soma_dos_mem_limit_e_4480m_e_nao_passa_da_de_hoje(self):
        soma = sum(int(s["mem_limit"]) for s in self.s.values())
        self.assertEqual(soma, 4480 * MB)
        hoje = sum(int(s["mem_limit"]) for s in self.ref["services"].values())  # so os servicos sem perfil (infra)
        self.assertLessEqual(soma, 6528 * MB)
        self.assertEqual(hoje + 2048 * MB + 2048 * MB + 128 * MB, 6528 * MB)


if __name__ == "__main__":
    unittest.main()
