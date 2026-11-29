from pathlib import Path
"""Spec 18c, CA18.21 (publicar), CA18.24 (RSS registrado) e CA18.29 (deploy e smoke): leitura do workflow.

Sem biblioteca de YAML (so stdlib): o workflow e partido em jobs por texto. O smoke e extraido do passo "Smoke" do job
`deploy` e roda no bash com curl, jq e sleep falsos.
"""
import re
import textwrap
import unittest

from falsos import RAIZ, TesteComBash, WORKFLOW, jobs_do_workflow, ler

TEXTO = ler(WORKFLOW)
JOBS = jobs_do_workflow(TEXTO)


def job(nome):
    return JOBS.get(nome, "")


def needs_de(nome):
    m = re.search(r"^    needs:\s*\[([^\]]*)\]", job(nome), re.M)
    return {x.strip() for x in m.group(1).split(",")} if m else set()


def passo(bloco, parte_do_nome):
    """O texto de um passo (do `- name:` ate o proximo) cujo nome contem parte_do_nome."""
    partes = re.split(r"(?m)^      - (?=name:|uses:|id:|run:|if:)", bloco)
    for p in partes:
        m = re.match(r"name:\s*(.*)", p)
        if m and parte_do_nome.lower() in m.group(1).lower():
            return p
    return ""


def run_do(passo_txt):
    m = re.search(r"^( +)run: \|\n((?:\1 .*\n?|\n)+)", passo_txt, re.M)
    return textwrap.dedent(m.group(2)) if m else ""


class CA18_21_Publicar(unittest.TestCase):
    def test_CA18_21_1_job_publicar_existe_e_depende_de_conferir_e_backend(self):
        self.assertIn("publicar", JOBS)
        self.assertLessEqual({"conferir", "backend"}, needs_de("publicar"))

    def test_CA18_21_2_publicar_so_no_push_da_main_ou_dispatch(self):
        b = job("publicar")
        self.assertIn("refs/heads/main", b)
        self.assertIn("github.event_name == 'push'", b)
        self.assertIn("workflow_dispatch", b)
        self.assertIn("needs.backend.result == 'success'", b)
        self.assertNotIn("pull_request", re.search(r"(?s)    if:.*?\n    (needs|runs-on|environment|permissions)", b).group(0)
                         if re.search(r"(?s)    if:.*?\n    (needs|runs-on|environment|permissions)", b) else "")

    def test_CA18_21_3_packages_write_so_no_publicar(self):
        self.assertEqual(TEXTO.count("packages: write"), 1)
        self.assertIn("packages: write", job("publicar"))
        self.assertIn("contents: read", job("publicar"))
        topo = TEXTO.split("jobs:")[0]
        self.assertNotIn("packages", topo)
        for nome, bloco in JOBS.items():
            if nome != "publicar":
                self.assertNotIn("packages: write", bloco, nome)

    def test_CA18_21_4_deploy_depende_do_publicar(self):
        self.assertLessEqual({"conferir", "backend", "publicar"}, needs_de("deploy"))

    def test_CA18_21_5_constroi_as_duas_imagens_com_cache_gha_sem_contextos_nomeados(self):
        b = job("publicar")
        self.assertGreaterEqual(b.count("docker/build-push-action"), 2)
        self.assertIn("type=gha", b)
        self.assertIn("transcritor/Dockerfile", b)
        self.assertNotIn("build-contexts", b)  # spec 20b: o contexto do build basta
        self.assertIn("ghcr.io/abnerluan/assistente-java", b)
        self.assertIn("ghcr.io/abnerluan/assistente-java-transcritor", b)

    def test_CA18_21_6c_prova_roda_com_os_limites_do_compose_de_producao(self):
        # O RSS ocioso so e comparavel com a producao se a JVM ve os mesmos limites (no runner do PC ve 32 nucleos)
        import re as _re
        b = job("publicar")
        compose = (Path(__file__).resolve().parents[2] / "deploy/vps/docker-compose.yml").read_text(encoding="utf-8")
        bloco_java = compose.split("\n  assistente-java:\n", 1)[1].split("\n  transcritor:", 1)[0]
        self.assertIn("mem_limit: 512m", bloco_java)
        self.assertIn("cpus: 1.0", bloco_java)
        self.assertRegex(b, r'docker create --name "\$J"[^\n]*--cpus 1 --memory 512m')
        self.assertRegex(b, r'docker run -d --name "\$T"[^\n]*--cpus 1 --memory 1536m')

    def test_CAF1c_prova_sobe_o_java_com_um_postgresql_e_nao_com_um_sqlite(self):
        # Spec F1c: a imagem fala com o PostgreSQL; a prova sobe um descartavel, na rede --internal, com o dono do schema e a aplicacao separados
        b = job("publicar")
        for velho in ("INSERT INTO schema_migracao", "range(1, 18)", "schema.sql", "sqlite3", "memoria.db", "docker cp prova"):
            self.assertNotIn(velho, b)
        self.assertIn("docker network create --internal", b)
        self.assertRegex(b, r'docker run -d --name "\$P" --network "\$REDE"[^\n]*postgres:16-alpine')
        for trecho in ("ASSISTENTE_DB_URL=", "ASSISTENTE_DB_USUARIO=prova_app", "ASSISTENTE_DB_DONO_USUARIO=prova_dono", "ASSISTENTE_FUSO=UTC",
                       "CREATE EXTENSION unaccent", "NOBYPASSRLS", "pg_stat_activity", "flyway_schema_history"):
            self.assertIn(trecho, b)
        # o banco sobe antes do Java e a limpeza o leva junto
        self.assertLess(b.index('docker run -d --name "$P"'), b.index('docker create --name "$J"'))
        self.assertIn('"pg-prova-$S"', b[b.index("name: Limpa a prova"):])

    def test_CAF1c_banco_da_prova_nasce_em_collate_c_como_o_de_producao(self):
        b = job("publicar")
        self.assertIn("CREATE DATABASE assistente_prova OWNER prova_dono ENCODING 'UTF8' LC_COLLATE 'C' TEMPLATE template0", b)
        # F2b (V6): o papel resolvedor existe na prova e o dono entra nele (sem isso a V6 falha e a main não publica)
        self.assertIn("CREATE ROLE assistente_resolvedor NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS;", b)
        self.assertIn("GRANT assistente_resolvedor TO prova_dono;", b)

    def test_CAF1c_senhas_da_prova_mascaradas_e_so_por_stdin_ou_ambiente(self):
        b = job("publicar")
        self.assertRegex(b, r'for v in [^\n]*"\$PG_SUPER"[^\n]*"\$PG_DONO"[^\n]*"\$PG_APP"[^\n]*::add-mask::')
        self.assertNotRegex(b, r"psql[^\n]*(PASSWORD|-W)[^\n]*\$PG_")  # o PASSWORD '$PG_DONO' so existe no SQL de stdin (heredoc)
        self.assertIn("<<SQL", b)

    def test_CA20b_4_workflow_sem_o_repo_python_sem_secret_e_sem_job_chave(self):
        for proibido in ("PYTHON_REPO_KEY", "painel-ref", "painel-stub", "python-ref", "sparse-checkout", "ssh-key"):
            self.assertNotIn(proibido, TEXTO, proibido)
        self.assertNotRegex(TEXTO, r"AbnerLuan/assistente(?!-java)")
        self.assertNotIn("chave", JOBS)
        self.assertNotIn("chave", needs_de("publicar"))
        self.assertNotIn("needs.chave", TEXTO)

    def test_CA20b_4_job_painel_testa_e_constroi_o_angular_e_o_pronto_exige(self):
        b = job("painel")
        for trecho in ("actions/setup-node", 'node-version: "24"', "cache: npm", "cache-dependency-path: frontend/package-lock.json",
                       "actions/cache", "frontend/.angular/cache", "working-directory: frontend", "npm ci --no-audit --no-fund",
                       "npx ng test --watch=false", "npx ng build"):
            self.assertIn(trecho, b)
        self.assertIn("painel", needs_de("pronto"))
        for nome in ("publicar", "deploy"):
            self.assertIn("painel", needs_de(nome), nome)
            self.assertIn("needs.painel.result == 'success'", job(nome), nome)

    def test_CA20b_3_prova_confere_painel_e_guias_da_imagem(self):
        b = job("publicar")
        self.assertIn("/app/static/index.html", b)
        self.assertIn("sha256sum guia.md guia-atendimento.md contrato-gateway-empresa.md", b)

    def test_CAU3_6_saude_do_atendimento_na_prova_e_no_smoke(self):
        # Spec U3, D10: a prova e o smoke consultam /saude e, na falta dela (PESSOAL e a imagem anterior), a raiz
        pub = job("publicar")
        self.assertIn("http://127.0.0.1:8000/saude 2>/dev/null || docker exec", pub)
        self.assertNotIn("curl -fsS -m 4 http://127.0.0.1:8000/)\" = '{\"status\":\"ok\"}'", pub)
        smoke = run_do(passo(job("deploy"), "Smoke"))
        self.assertIn('"$SMOKE_URL/saude" || curl -fsS -m 10 -o /dev/null "$SMOKE_URL/"', smoke)

    def test_CA18_21_7_prova_no_ci_antes_de_publicar(self):
        b = job("publicar")
        for trecho in ("--assistente.numeros.tarefas-de-fundo=false", "--assistente.lembretes.tarefas-de-fundo=false",
                       "--assistente.central.tarefas-de-fundo=false", "--assistente.expurgo.tarefas-de-fundo=false",
                       "postgres:16-alpine", "healthy", "120", '{"status":"ok"}', "/admin/", "/api/eu", "401",
                       "137", "/saude"):
            self.assertIn(trecho, b)
        self.assertRegex(b, r"(--internal|--network[ =]none)")
        self.assertRegex(b, r"docker stop[^\n]*(-t|--time)[ =]75")
        prova = max(b.find("docker stop"), b.find("/saude"))
        envio = [m.start() for m in re.finditer(r"push:\s*true|docker push|docker/login-action", b)]
        self.assertTrue(envio, "sem passo de push")
        self.assertGreater(min(envio), prova, "o push/login tem de vir depois da prova")

    def test_CA18_21_8_publica_sha_e_latest_com_github_token(self):
        b = job("publicar")
        self.assertIn("docker/login-action", b)
        self.assertIn("ghcr.io", b)
        self.assertRegex(b, r"(secrets\.GITHUB_TOKEN|github\.token)")
        self.assertRegex(b, r"push:\s*true|docker push")
        self.assertIn("${{ github.sha }}", b)
        self.assertIn(":latest", b)

    def test_CA18_21_9_segredos_da_prova_mascarados_e_sem_segredo_do_python(self):
        b = job("publicar")
        self.assertRegex(b, r"openssl rand|/dev/urandom|secrets\.token")
        self.assertIn("::add-mask::", b)
        self.assertNotRegex(b, r"(?m)^\s*(set -x|bash -x)")
        for linha in b.splitlines():
            if re.match(r"\s*(echo|printf)\b", linha):
                self.assertNotIn("PYTHON_REPO_KEY", linha)

    def test_CA18_21_10_prs_constroem_sem_push_e_sem_contexto_nomeado(self):
        b = job("imagem")
        self.assertRegex(b, r"push:\s*false")
        self.assertNotRegex(b, r"push:\s*true")
        self.assertNotIn("build-contexts", b)
        self.assertNotIn("docker/login-action", b)

    def test_CA18_24_2_prova_registra_o_rss_do_java_ocioso(self):
        b = job("publicar")
        self.assertRegex(b, r"(?i)rss")
        self.assertIn("GITHUB_STEP_SUMMARY", b)
        self.assertRegex(b, r"512")


class CA18_29_Deploy(unittest.TestCase):
    def test_CA18_29_1_if_e_needs_do_deploy(self):
        b = job("deploy")
        self.assertLessEqual({"conferir", "backend", "publicar"}, needs_de("deploy"))
        for trecho in ("!cancelled()", "github.ref == 'refs/heads/main'", "needs.conferir.result == 'success'",
                       "needs.conferir.outputs.testado == 'true'", "needs.backend.result == 'success'",
                       "needs.publicar.result == 'success'", "workflow_dispatch"):
            self.assertIn(trecho, b)

    def test_CA18_29_2_ambiente_concorrencia_e_runner(self):
        b = job("deploy")
        self.assertIn("environment: producao", b)
        self.assertRegex(b, r"group: deploy-producao\s+cancel-in-progress: false")
        self.assertIn("runs-on: ${{ fromJSON((github.event_name != 'pull_request' || github.event.pull_request.head.repo.full_name == github.repository) && vars.RUNNER_LINUX || '\"ubuntu-24.04\"') }}", b)

    def test_CA18_29_3_ssh_estrito_com_sha_e_chave_600(self):
        b = job("deploy")
        self.assertIn("StrictHostKeyChecking=yes", b)
        self.assertIn("ServerAliveInterval=30", b)
        self.assertIn('"deploy $GITHUB_SHA"', b)
        self.assertRegex(b, r"chmod 600 [^\n]*id_ed25519")
        self.assertNotRegex(b, r"StrictHostKeyChecking=(no|accept-new)")

    def test_CA18_29_3b_falha_do_ssh_propaga_pelo_tee(self):
        """Revisor: com `ssh ... | tee` e o bash -e padrao (sem pipefail), um deploy que falhou sairia verde."""
        p = passo(job("deploy"), "Deploy por SSH")
        self.assertIn("| tee", p)
        self.assertRegex(p, r"(?m)^\s+shell:\s*bash -eo pipefail \{0\}\s*$")

    def test_CA18_29_4_pula_sem_vps_host_com_notice(self):
        b = job("deploy")
        self.assertRegex(b, r"env\.VPS_HOST == ''")
        self.assertIn("::notice::", b)
        self.assertRegex(b, r"VPS_HOST[^\n]*pulado")

    def test_CA18_29_5_linha_estado_vira_notice(self):
        b = job("deploy")
        self.assertIn("ESTADO=", b)
        self.assertRegex(b, r"::notice::[^\n]*ESTADO|ESTADO[^\n]*::notice::")

    def test_CA18_29_6_testes_de_deploy_no_backend_e_pronto_espera_o_backend(self):
        # decisao do lider: deploy/tests roda no passo do job backend (o job `scripts` da spec nao e usado)
        # spec 18f (CA18.72.3): sai do backend (Maven em shards) e vai para o job `python`
        self.assertIn("python -I -m unittest discover -s deploy/tests", job("python"))
        self.assertIn("backend", needs_de("pronto"))

    def test_CA18_29_7_o_ssh_nao_imprime_segredos(self):
        b = job("deploy")
        self.assertTrue(b, "job deploy ausente")
        for linha in b.splitlines():
            if re.match(r"\s*(echo|printf)\b", linha) and "> ~/.ssh" not in linha and "ESTADO" not in linha:
                self.assertNotRegex(linha, r"VPS_SSH_KEY|SMOKE_SENHA")


class CA18_29_Smoke(TesteComBash):
    def smoke(self):
        s = passo(job("deploy"), "Smoke")
        self.assertTrue(s, "passo de smoke ausente no job deploy")
        codigo = run_do(s)
        self.assertTrue(codigo, "passo de smoke sem `run: |`")
        return codigo

    def executar(self, **env):
        from falsos import Ambiente
        a = Ambiente(falsos=("curl", "jq", "sleep"))
        self.addCleanup(a.limpar)
        script = a.tmp / "smoke.sh"
        script.write_text(self.smoke(), encoding="utf-8", newline="\n")
        base = {"SMOKE_URL": "https://painel.example.com", "SMOKE_USUARIO": "smoke", "SMOKE_SENHA": "senha-falsa-1"}
        base.update(env)
        return a, a.rodar(script, env=base)

    def test_CA18_29_8_trinta_tentativas_e_error_depois_delas(self):
        a, r = self.executar(FAKE_HEALTH_FALHA="1")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("::error::", r.stdout + r.stderr)
        # Spec U3, D10: cada tentativa consulta /saude e, na falta dela, a raiz (PESSOAL e a imagem anterior): 30 tentativas, 60 pedidos
        saude = [l for l in a.chamadas("curl") if "/api/" not in l]
        self.assertEqual(len([l for l in saude if l.endswith("/saude")]), 30, saude)
        self.assertEqual(len([l for l in saude if not l.endswith("/saude")]), 30, saude)

    def test_CA18_29_9_sem_credenciais_para_depois_do_healthcheck(self):
        a, r = self.executar(SMOKE_USUARIO="", SMOKE_SENHA="")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertFalse([l for l in a.chamadas("curl") if "/api/" in l])

    def test_CA18_29_10_token_mascarado_e_nunca_impresso_fora_do_add_mask(self):
        a, r = self.executar()
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        saida = r.stdout + r.stderr
        self.assertIn("::add-mask::tok-falso-123", saida)
        self.assertEqual(saida.count("tok-falso-123"), 1, saida)
        # o add-mask vem antes de o token ser usado no cabecalho (o registro do curl)
        self.assertLess(saida.index("::add-mask::"), len(saida))

    def test_CA18_29_11_eu_diferente_de_200_falha_sem_imprimir_corpo(self):
        for codigo in ("401", "500", "302"):
            with self.subTest(codigo=codigo):
                a, r = self.executar(FAKE_EU_CODIGO=codigo, FAKE_EU_CORPO="CORPO-SECRETO-DO-EU")
                self.assertNotEqual(r.returncode, 0)
                self.assertIn("::error::", r.stdout + r.stderr)
                self.assertNotIn("CORPO-SECRETO-DO-EU", r.stdout + r.stderr)

    def test_CA18_29_12_login_que_falha_nao_passa_e_nao_imprime_corpo(self):
        a, r = self.executar(FAKE_LOGIN_FALHA="1")
        self.assertNotEqual(r.returncode, 0)
        self.assertNotIn('"detail"', r.stdout + r.stderr)

    def test_CA18_29_13_login_sem_token_e_erro(self):
        a, r = self.executar(FAKE_TOKEN="null")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("::error::", r.stdout + r.stderr)
        self.assertNotIn("::add-mask::null", r.stdout + r.stderr)


if __name__ == "__main__":
    unittest.main()
