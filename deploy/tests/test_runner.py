from pathlib import Path
"""Spec 18g (CA18.80-84): runner proprio no PC. Leitura de texto, sem Docker nem rede."""
import re
import subprocess
import unittest

from falsos import RAIZ, WORKFLOW, jobs_do_workflow, ler

RUNNER = RAIZ / "deploy" / "runner"
FALLBACK = "runs-on: ${{ fromJSON((github.event_name != 'pull_request' || github.event.pull_request.head.repo.full_name == github.repository) && vars.RUNNER_LINUX || '\"ubuntu-24.04\"') }}"


class CA18_80_WorkflowComFallback(unittest.TestCase):
    def test_todo_job_usa_a_expressao_com_fallback(self):
        texto = ler(WORKFLOW)
        jobs = jobs_do_workflow(texto)
        self.assertGreaterEqual(len(jobs), 9)
        for nome, corpo in jobs.items():
            self.assertIn(FALLBACK, corpo, nome)
        self.assertEqual(len(re.findall(r"(?m)^\s+runs-on:", texto)), len(jobs))
        self.assertNotRegex(texto, r"(?m)^\s+runs-on:\s*ubuntu")

    def test_concorrencia_cancela_pr(self):
        self.assertRegex(ler(WORKFLOW), r"(?s)^.*concurrency:\s+group: [^\n]*github\.ref[^\n]*\n\s+cancel-in-progress: \$\{\{ github\.event_name == 'pull_request' \}\}")


class CA18_81_Compose(unittest.TestCase):
    def setUp(self):
        self.c = ler(RUNNER / "docker-compose.yml")

    def test_quatro_runners(self):
        self.assertEqual(sorted(re.findall(r"(?m)^  (runner-\d+):\s*$", self.c)[:4]), ["runner-1", "runner-2", "runner-3", "runner-4"])
        self.assertEqual(len(re.findall(r"RUNNER_NAME: pc-abner-\d", self.c)), 4)

    def test_labels_restart_socket_e_limites(self):
        self.assertIn("RUNNER_LABELS: self-hosted,linux,pc-abner", self.c)
        self.assertIn("restart: unless-stopped", self.c)
        self.assertIn("/var/run/docker.sock", self.c)
        self.assertRegex(self.c, r"cpus: \d+")
        self.assertRegex(self.c, r"mem_limit: \d+g")


class CA18_82_Imagem(unittest.TestCase):
    def test_dockerfile_versao_fixa_e_ferramentas(self):
        d = ler(RUNNER / "Dockerfile")
        self.assertRegex(d, r"FROM ghcr\.io/actions/actions-runner:\d+\.\d+\.\d+\n")
        for ferramenta in ("git", "curl", "jq", "openssh-client", "python3", "openssl", "unzip"):
            self.assertRegex(d, r"\b" + ferramenta + r"\b")
        self.assertIn("docker-buildx", d)
        self.assertRegex(d, r"(?m)^USER runner$")


class CA18_83_SemSegredo(unittest.TestCase):
    def test_nenhum_arquivo_guarda_token(self):
        for arq in RUNNER.iterdir():
            t = ler(arq)
            self.assertNotRegex(t, r"gh[pousr]_[A-Za-z0-9]{20,}", arq.name)
            self.assertNotRegex(t, r"\bA[A-Z0-9]{28,}\b", arq.name)
        self.assertRegex(ler(RUNNER / "docker-compose.yml"), r"RUNNER_TOKEN: \$\{RUNNER_TOKEN:-\}")

    def test_registrar_nao_imprime_nem_grava_o_token(self):
        r = ler(RUNNER / "registrar.ps1")
        self.assertIn("registration-token", r)
        self.assertIn("Remove-Item Env:RUNNER_TOKEN", r)
        self.assertNotRegex(r, r"Write-(Host|Output)[^\n]*RUNNER_TOKEN|Out-File|Set-Content|\becho\b[^\n]*TOKEN")
        self.assertIn("actions/runners", r)


class CA18_84_Readme(unittest.TestCase):
    def test_readme_tem_ligar_desligar_e_trocar(self):
        t = ler(RUNNER / "README.md")
        for trecho in ("registrar.ps1", "docker compose down", "gh variable set RUNNER_LINUX",
                       "gh variable delete RUNNER_LINUX"):
            self.assertIn(trecho, t)


if __name__ == "__main__":
    unittest.main()


class CA18_85_ForkNuncaNoPC(unittest.TestCase):
    def test_CA18_85_pr_de_fork_vai_para_o_github_e_nunca_para_o_runner_do_pc(self):
        wf = (Path(__file__).resolve().parents[2] / ".github/workflows/deploy.yml").read_text(encoding="utf-8")
        for linha in [l for l in wf.splitlines() if l.strip().startswith("runs-on:")]:
            self.assertIn("github.event.pull_request.head.repo.full_name == github.repository", linha)
            self.assertIn("'\"ubuntu-24.04\"'", linha)


class CA18_86_CacheDoGithubSoNoRunnerDoGithub(unittest.TestCase):
    def test_CA18_86_cache_type_gha_so_quando_o_runner_e_do_github(self):
        wf = (Path(__file__).resolve().parents[2] / ".github/workflows/deploy.yml").read_text(encoding="utf-8")
        linhas = [l for l in wf.splitlines() if "type=gha" in l]
        self.assertTrue(linhas)
        for l in linhas:
            self.assertIn("runner.environment == 'github-hosted'", l)
