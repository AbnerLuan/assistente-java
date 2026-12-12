"""Spec 18c, CA18.20 (imagem), CA18.24 (memoria na imagem) e a parte de arquivo do CA18.25 (imagem do transcritor).

O que exige construir a imagem (`command -v javac`, `id -u app`, SHA-256 dos guias, label no `docker inspect`) so se prova
no runner (job `publicar`): aqui o Dockerfile e lido como texto.
"""
import re
import subprocess
import sys
import unittest

from falsos import RAIZ, ler

DOCKERFILE = RAIZ / "Dockerfile"
TRANSCRITOR = RAIZ / "transcritor" / "Dockerfile"
JTO = ("-Xmx320m -Xss512k -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m "
       "-XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError")


def final(texto):
    return re.split(r"(?m)^FROM ", texto)[-1]


class CA18_20_Dockerfile(unittest.TestCase):
    def setUp(self):
        self.assertTrue(DOCKERFILE.exists(), "Dockerfile ainda nao existe (spec 18c, D2)")
        self.t = ler(DOCKERFILE)
        self.f = final(self.t)

    def test_CA18_20_1_tres_estagios_com_as_bases_da_spec(self):
        self.assertRegex(self.t, r"(?m)^FROM node:24-slim AS \w+")
        self.assertRegex(self.t, r"(?m)^FROM maven:3\.10\.0-eclipse-temurin-25 AS build")
        self.assertRegex(self.t, r"(?m)^FROM eclipse-temurin:25-jre")
        self.assertEqual(len(re.findall(r"(?m)^FROM ", self.t)), 3)

    def test_CA18_20_2_estagio_do_painel(self):
        self.assertIn("npm ci --no-audit --no-fund", self.t)
        self.assertIn("npx ng build", self.t)
        self.assertRegex(self.t, r"(?m)^COPY frontend/ \./")  # spec 20b, CA20b.3: o painel vem do contexto deste repo

    def test_CA18_20_3_estagio_build_so_empacota_sem_testes(self):
        self.assertIn("mvn -q -B -Dmaven.repo.local=/deps package -DskipTests", self.t)
        self.assertNotIn("./mvnw", self.t)  # acelerar-esteira: o wrapper baixava o Maven a cada build (HTTP 429)
        # fix-imagem-camada-de-dependencias: o cache mount não persiste no runner hospedado (o type=gha só guarda camadas);
        # as dependências vão numa camada própria, só com o pom.xml, antes do código, e o build usa o mesmo repo local
        self.assertNotIn("--mount=type=cache", self.t)
        deps = self.t.index("mvn -q -B -Dmaven.repo.local=/deps dependency:go-offline")
        self.assertLess(self.t.index("COPY pom.xml"), deps)
        self.assertLess(deps, self.t.index("COPY src/"))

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
        self.assertRegex(self.t, r"COPY docs/guias/guia\.md [^\n]*/app/docs/")  # CA20b.3
        self.assertNotRegex(self.t, r"--from=(painel|guias)")  # sem contexto nomeado
        self.assertNotIn("PAINEL_REF", self.t)
        self.assertRegex(self.f, r"COPY --from=build[^\n]*/app/assistente\.jar")

    def test_CA18_20_7_ambiente(self):
        for par in ("DOCS_DIR=/app/docs", "PAINEL_DIR=/app/static", "SERVER_PORT=8000"):
            self.assertIn(par, self.f)
        self.assertRegex(self.f, r"JAVA_TOOL_OPTIONS[= ]\"?" + re.escape(JTO))

    def test_CA18_20_8_healthcheck(self):
        # Spec U3, D10: /saude (ATENDIMENTO) e, na falta dela, a raiz (PESSOAL e a imagem anterior); a própria imagem decide, sem depender do script
        self.assertRegex(self.f, r"(?m)^HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 "
                                  r"CMD curl -fsS -m 4 http://127\.0\.0\.1:8000/saude "
                                  r"\|\| curl -fsS -m 4 http://127\.0\.0\.1:8000/$")

    def test_CA18_20_9_entrypoint_em_forma_exec_com_java_pid_1(self):
        self.assertIn('ENTRYPOINT ["java", "-jar", "/app/assistente.jar"]', self.f)
        self.assertNotRegex(self.f, r"(?m)^(CMD|ENTRYPOINT) (?!\[)")
        self.assertNotRegex(self.f, r"ENTRYPOINT \[\"(sh|bash)\"")

    def test_CA18_20_10_labels(self):
        self.assertIn("org.opencontainers.image.revision", self.f)
        self.assertNotIn("painel-ref", self.f)  # spec 20b, D5: a revisao da imagem ja identifica o painel
        # Spec F1c: a imagem fala com o PostgreSQL; o label que o atualizar-java.sh procura e banco=pg1 (o schema=17 era do SQLite)
        self.assertRegex(self.f, r"br\.com\.confirmia\.banco[= \"]+pg1")
        self.assertNotIn("br.com.confirmia.schema", self.f)
        self.assertNotIn("MEMORIA_DB", self.f)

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
    def test_CA20b_1_painel_e_guias_moram_neste_repo_e_o_painel_ref_e_o_stub_sairam(self):
        self.assertTrue((RAIZ / "frontend" / "package.json").exists())
        for guia in ("guia.md", "guia-atendimento.md", "contrato-gateway-empresa.md"):
            self.assertTrue((RAIZ / "docs" / "guias" / guia).exists(), guia)
        self.assertFalse((RAIZ / "deploy" / "painel-ref").exists())
        self.assertFalse((RAIZ / "deploy" / "ci" / "painel-stub").exists())

    def test_CA20b_3_dockerignore_deixa_entrar_frontend_e_guias_menos_o_lixo_do_npm(self):
        linhas = {l.strip().rstrip("/") for l in ler(RAIZ / ".dockerignore").splitlines()}
        self.assertNotIn("frontend", linhas)
        self.assertNotIn("docs", linhas)
        self.assertNotIn("python-ref", linhas)
        for item in ("frontend/node_modules", "frontend/.angular", "frontend/dist"):
            self.assertIn(item, linhas)

    def test_CA20b_1_arquivos_do_painel_sem_conversao_de_final_de_linha(self):
        attr = ler(RAIZ / ".gitattributes")
        self.assertIn("frontend/** -text", attr)
        self.assertIn("docs/guias/* -text", attr)

    def test_dockerignore_deixa_de_fora_git_target_e_env(self):
        f = RAIZ / ".dockerignore"
        self.assertTrue(f.exists(), ".dockerignore ainda nao existe (D2)")
        linhas = {l.strip().rstrip("/") for l in ler(f).splitlines()}
        for item in (".git", "target", ".env"):
            self.assertIn(item, linhas)


class AcelerarEsteira(unittest.TestCase):
    """Spec acelerar-esteira: Maven da imagem = o do wrapper; rotulo do Flyway derivado; workflow passa o build-arg."""

    def test_CAAE_1_maven_da_imagem_e_o_do_wrapper(self):
        props = (RAIZ / ".mvn/wrapper/maven-wrapper.properties").read_text(encoding="utf-8")
        versao = re.search(r"apache-maven/([\d.]+)/", props).group(1)
        self.assertIn(f"FROM maven:{versao}-eclipse-temurin-25 AS build", DOCKERFILE.read_text(encoding="utf-8"))

    def test_CAAE_3_rotulo_do_flyway_vem_do_build_arg_em_todos_os_builds_do_java(self):
        d = DOCKERFILE.read_text(encoding="utf-8")
        self.assertRegex(d, r"(?m)^LABEL br\.com\.confirmia\.flyway=\$FLYWAY_ROTULO\s*$")
        w = (RAIZ / ".github/workflows/deploy.yml").read_text(encoding="utf-8")
        builds = re.findall(r"(?s)context: \.\n(.*?)push:", w)
        self.assertEqual(len(builds), 3)  # job imagem, prova e publicacao
        for b in builds:
            self.assertIn("FLYWAY_ROTULO=${{ steps.flyway.outputs.rotulo }}", b)

    def test_CAAE_3_script_imprime_a_maior_migracao(self):
        saida = subprocess.run([sys.executable, "-I", str(RAIZ / "scripts/ci_rotulo_flyway.py")], capture_output=True, text=True, check=True).stdout
        maior = max(int(m.group(1)) for f in (RAIZ / "src/main/resources/db/migration").glob("V*__*.sql") if (m := re.match(r"V(\d+)__", f.name)))
        self.assertEqual(saida.strip(), str(maior))

    def test_CAAE_4_retry_do_resolver_para_429_e_503_e_spotless_com_coordenadas(self):
        cfg = (RAIZ / ".mvn/maven.config").read_text(encoding="utf-8")
        self.assertIn("-Daether.transport.http.retryHandler.serviceUnavailable=429,503", cfg)
        self.assertRegex(cfg, r"retryHandler\.count=[1-9]")
        self.assertRegex(DOCKERFILE.read_text(encoding="utf-8"), r"(?m)^COPY \.mvn/ \.mvn/")  # o maven.config precisa chegar ao build da imagem
        w = (RAIZ / ".github/workflows/deploy.yml").read_text(encoding="utf-8")
        self.assertNotRegex(w, r"(?m)run: .*\bspotless:check")  # prefixo exige consultar o Central

    def test_CAAE_2_pendencias_em_union(self):
        self.assertIn("docs/pendencias.md merge=union", (RAIZ / ".gitattributes").read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
