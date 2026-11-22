"""Spec 18c, CA18.20 (imagem), CA18.24 (memoria na imagem) e a parte de arquivo do CA18.25 (imagem do transcritor).

O que exige construir a imagem (`command -v javac`, `id -u app`, SHA-256 dos guias, label no `docker inspect`) so se prova
no runner (job `publicar`) ou na homologacao (18e): aqui o Dockerfile e lido como texto.
"""
import re
import subprocess
import unittest

from falsos import RAIZ, ler

DOCKERFILE = RAIZ / "Dockerfile"
TRANSCRITOR = RAIZ / "transcritor" / "Dockerfile"
JTO = ("-Xmx320m -Xss512k -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m "
       "-XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError")
SHA_2615734 = "26157342ff46bd475838e74de09f4c277ab735e8"


def final(texto):
    return re.split(r"(?m)^FROM ", texto)[-1]


class CA18_20_Dockerfile(unittest.TestCase):
    def setUp(self):
        self.assertTrue(DOCKERFILE.exists(), "Dockerfile ainda nao existe (spec 18c, D2)")
        self.t = ler(DOCKERFILE)
        self.f = final(self.t)

    def test_CA18_20_1_tres_estagios_com_as_bases_da_spec(self):
        self.assertRegex(self.t, r"(?m)^FROM node:24-slim AS \w+")
        self.assertRegex(self.t, r"(?m)^FROM eclipse-temurin:25-jdk AS build")
        self.assertRegex(self.t, r"(?m)^FROM eclipse-temurin:25-jre")
        self.assertEqual(len(re.findall(r"(?m)^FROM ", self.t)), 3)

    def test_CA18_20_2_estagio_do_painel(self):
        self.assertIn("npm ci --no-audit --no-fund", self.t)
        self.assertIn("npx ng build", self.t)
        self.assertRegex(self.t, r"painel")

    def test_CA18_20_3_estagio_build_so_empacota_sem_testes(self):
        self.assertIn("./mvnw -q -B package -DskipTests", self.t)
        self.assertRegex(self.t, r"--mount=type=cache,target=[^ ]*\.m2")

    def test_CA18_20_4_usuario_app_uid_1000_removendo_o_ubuntu(self):
        self.assertRegex(self.f, r"userdel[^\n]*ubuntu")
        self.assertRegex(self.f, r"useradd[^\n]*(-u|--uid)[ =]1000[^\n]*app|useradd[^\n]*app[^\n]*(-u|--uid)[ =]1000")
        self.assertLess(self.f.index("userdel"), self.f.index("useradd"))
        self.assertRegex(self.f, r"(?m)^USER app\s*$")

    def test_CA18_20_5_pacotes_curl_e_sqlite3_sem_recommends(self):
        self.assertRegex(self.f, r"apt-get install[^\n]*--no-install-recommends[^\n]*(curl[^\n]*sqlite3|sqlite3[^\n]*curl)")
        for proibido in ("maven", "nodejs", "python3", "openjdk", "-jdk"):
            self.assertNotIn(proibido, self.f)

    def test_CA18_20_6_conteudo_painel_e_guias(self):
        self.assertIn("/app/static", self.f)
        self.assertIn("/app/docs", self.f)
        for guia in ("guia.md", "guia-atendimento.md", "contrato-gateway-empresa.md"):
            self.assertIn(guia, self.t)
        self.assertIn("guias", self.t)
        self.assertRegex(self.f, r"COPY --from=build[^\n]*/app/assistente\.jar")

    def test_CA18_20_7_ambiente(self):
        for par in ("MEMORIA_DB=/dados/memoria.db", "DOCS_DIR=/app/docs", "PAINEL_DIR=/app/static", "SERVER_PORT=8000"):
            self.assertIn(par, self.f)
        self.assertRegex(self.f, r"JAVA_TOOL_OPTIONS[= ]\"?" + re.escape(JTO))

    def test_CA18_20_8_healthcheck(self):
        self.assertRegex(self.f, r"HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 "
                                  r"CMD curl -fsS -m 4 http://127\.0\.0\.1:8000/")

    def test_CA18_20_9_entrypoint_em_forma_exec_com_java_pid_1(self):
        self.assertIn('ENTRYPOINT ["java", "-jar", "/app/assistente.jar"]', self.f)
        self.assertNotRegex(self.f, r"(?m)^(CMD|ENTRYPOINT) (?!\[)")
        self.assertNotRegex(self.f, r"ENTRYPOINT \[\"(sh|bash)\"")

    def test_CA18_20_10_labels(self):
        self.assertIn("org.opencontainers.image.revision", self.f)
        self.assertIn("br.com.confirmia.painel-ref", self.f)
        self.assertRegex(self.f, r"br\.com\.confirmia\.schema[= \"]+17")

    def test_CA18_20_11_sem_segredo_na_imagem(self):
        self.assertNotRegex(self.t, r"(?im)^(ENV|ARG)\s+\w*(SECRET|TOKEN|PASSWORD|API_KEY|SENHA)\w*=")
        self.assertNotRegex(self.t, r"COPY[^\n]*\.env")


class CA18_24_Memoria(unittest.TestCase):
    def test_CA18_24_1_java_tool_options_da_imagem(self):
        self.assertTrue(DOCKERFILE.exists(), "Dockerfile ainda nao existe")
        t = ler(DOCKERFILE)
        for opcao in ("-Xmx320m", "-XX:+UseSerialGC", "-XX:+ExitOnOutOfMemoryError"):
            self.assertIn(opcao, t)


class CA18_25_ImagemDoTranscritor(unittest.TestCase):
    def setUp(self):
        self.assertTrue(TRANSCRITOR.exists(), "transcritor/Dockerfile ainda nao existe (spec 18c, D8)")
        self.t = ler(TRANSCRITOR)

    def test_CA18_25_10_base_ambiente_uid_porta_e_healthcheck(self):
        self.assertRegex(self.t, r"(?m)^FROM python:3\.13-slim")
        self.assertIn("HF_HOME=/modelos", self.t)
        self.assertRegex(self.t, r"EXPOSE 9000")
        self.assertRegex(self.t, r"(useradd|adduser)[^\n]*1000")
        self.assertRegex(self.t, r"(?m)^USER (?!root)\S+")
        self.assertRegex(self.t, r"HEALTHCHECK[^\n]*\n?[^\n]*/saude")

    def test_CA18_25_11_versoes_fixadas_e_servidor_copiado_sem_os_testes(self):
        self.assertIn("requirements.txt", self.t)
        self.assertRegex(self.t, r"pip install[^\n]*(-r|--requirement)[ =]\S*requirements\.txt")
        self.assertIn("servidor.py", self.t)
        self.assertNotIn("test_servidor", self.t)

    def test_CA18_25_12_imagem_nao_baixa_modelo_para_ficar_healthy(self):
        self.assertNotRegex(self.t, r"WhisperModel|snapshot_download|huggingface-cli|hf_hub_download|large-v3")

    def test_CA18_25_13_requirements_todos_fixados(self):
        for l in ler(RAIZ / "transcritor" / "requirements.txt").splitlines():
            if l.strip() and not l.startswith("#"):
                self.assertIn("==", l)


class ArquivosDaImagem(unittest.TestCase):
    def test_painel_ref_e_o_sha_completo_do_2615734(self):
        f = RAIZ / "deploy" / "painel-ref"
        self.assertTrue(f.exists(), "deploy/painel-ref ainda nao existe (D3)")
        self.assertRegex(ler(f), r"^[0-9a-f]{40}\s*$")
        self.assertEqual(ler(f).strip(), SHA_2615734)

    def test_stub_sintetico_do_painel_para_prs_sem_o_secret(self):
        base = RAIZ / "deploy" / "ci" / "painel-stub"
        self.assertTrue(base.exists(), "deploy/ci/painel-stub/ ainda nao existe (D3)")
        arquivos = {p.name for p in base.rglob("*") if p.is_file()}
        self.assertLessEqual({"index.html", "guia.md", "guia-atendimento.md", "contrato-gateway-empresa.md"}, arquivos)

    def test_dockerignore_deixa_de_fora_git_target_e_env(self):
        f = RAIZ / ".dockerignore"
        self.assertTrue(f.exists(), ".dockerignore ainda nao existe (D2)")
        linhas = {l.strip().rstrip("/") for l in ler(f).splitlines()}
        for item in (".git", "target", ".env"):
            self.assertIn(item, linhas)


if __name__ == "__main__":
    unittest.main()
