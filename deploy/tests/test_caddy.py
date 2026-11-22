"""Spec 18c, CA18.23: Caddyfile do Java (so o bloco do ATENDIMENTO_ENDERECO muda) e o site da spec 44."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from falsos import VPS, ler, posix, sha256

CADDYFILE = VPS / "caddy" / "Caddyfile"
REF = VPS / "referencia" / "Caddyfile.python"
SITE = VPS / "caddy" / "site" / "index.html"
# SHA-256 dos arquivos do commit 2615734 do Python (py:deploy/Caddyfile e py:deploy/site/index.html)
SHA_CADDYFILE_PY = "0dbbd800a91d6c4e3e61c697de29c3be2f8c530b0bd4ba628cfc21dcf272cc20"
SHA_SITE_PY = "39ccd0e22f95f044b61b534f7f10430741ed18aca78c7f81c88112da062fbe05"


def sem_bloco_do_atendimento(texto: str) -> str:
    """Tira o bloco `{$ATENDIMENTO_ENDERECO...} { ... }` e os comentarios."""
    linhas, saida, dentro = texto.splitlines(), [], False
    for l in linhas:
        if not dentro and re.match(r"^\{\$ATENDIMENTO_ENDERECO[^}]*\}\s*\{\s*$", l):
            dentro = True
            continue
        if dentro:
            if l.rstrip() == "}":
                dentro = False
            continue
        if l.lstrip().startswith("#"):
            continue
        saida.append(l.rstrip())
    return "\n".join(x for x in saida if x.strip())


def bloco_do_atendimento(texto: str) -> str:
    m = re.search(r"(?ms)^\{\$ATENDIMENTO_ENDERECO[^}]*\}\s*\{\s*$.*?^\}", texto)
    return m.group(0) if m else ""


class CA18_23_Caddy(unittest.TestCase):
    def setUp(self):
        self.assertTrue(CADDYFILE.exists(), "deploy/vps/caddy/Caddyfile ainda nao existe (spec 18c, D6)")
        self.assertTrue(REF.exists(), "deploy/vps/referencia/Caddyfile.python ainda nao existe")

    def test_CA18_23_1_referencia_e_o_caddyfile_do_python_2615734(self):
        self.assertEqual(sha256(REF), SHA_CADDYFILE_PY)

    def test_CA18_23_2_difere_da_referencia_so_no_bloco_do_atendimento(self):
        self.assertEqual(sem_bloco_do_atendimento(ler(CADDYFILE)), sem_bloco_do_atendimento(ler(REF)))
        self.assertTrue(bloco_do_atendimento(ler(CADDYFILE)), "o bloco do ATENDIMENTO_ENDERECO sumiu")

    def test_CA18_23_3_bloco_do_atendimento_responde_503_sem_proxy(self):
        b = bloco_do_atendimento(ler(CADDYFILE))
        self.assertRegex(b, r"respond\s+(\"[^\"]+\"\s+)?503|respond\s+503")
        self.assertNotIn("reverse_proxy", b)
        self.assertNotIn("atendimento:8000", b)
        self.assertNotIn("/gateway/retorno", ler(CADDYFILE))

    def test_CA18_23_4_pecas_que_continuam(self):
        t = ler(CADDYFILE)
        self.assertIn("import /etc/caddy/sites/*.caddy", t)
        self.assertIn("default_sni {$IP_PUBLICO:localhost}", t)
        self.assertIn("{$PAINEL_ENDERECO} {", t)
        self.assertIn("profile shortlived", t)
        self.assertIn("@painel path / /admin /admin/* /api/*", t)
        self.assertIn("reverse_proxy assistente:8000", t)
        self.assertIn("root * /etc/caddy/deploy/site", t)
        self.assertIn("{$SITE_ENDERECO:http://site.localhost}", t)
        self.assertIn("-Server", t)

    def test_CA18_23_5_site_e_copia_do_index_do_python(self):
        self.assertTrue(SITE.exists(), "deploy/vps/caddy/site/index.html ainda nao existe")
        self.assertEqual(sha256(SITE), SHA_SITE_PY)

    def test_CA18_23_6_caddy_validate_com_docker(self):
        try:
            tem = subprocess.run(["docker", "image", "inspect", "caddy:2-alpine"], capture_output=True, timeout=30)
        except (FileNotFoundError, subprocess.TimeoutExpired):
            self.skipTest("sem docker")
        if tem.returncode != 0:
            self.skipTest("imagem caddy:2-alpine ausente (sem rede nos testes: nao baixa)")
        tmp = Path(tempfile.mkdtemp(prefix="t18c-caddy-"))
        self.addCleanup(shutil.rmtree, tmp, True)
        shutil.copytree(VPS / "caddy", tmp / "deploy")
        (tmp / "sites").mkdir()
        # docker create + docker cp em vez de bind mount: no runner do PC (18g) o daemon é o do host e não enxerga
        # os caminhos de dentro do container do runner; o cp funciona nos dois (GitHub e PC)
        c = subprocess.run(
            ["docker", "create", "--network", "none", "-e", "PAINEL_ENDERECO=painel.example.com",
             "-e", "IP_PUBLICO=203.0.113.10", "-e", "ATENDIMENTO_ENDERECO=atendimento.example.com",
             "-e", "SITE_ENDERECO=site.example.com", "caddy:2-alpine", "caddy", "validate", "--config",
             "/etc/caddy/deploy/Caddyfile", "--adapter", "caddyfile"], capture_output=True, text=True, timeout=60)
        self.assertEqual(c.returncode, 0, c.stderr)
        cid = c.stdout.strip()
        self.addCleanup(subprocess.run, ["docker", "rm", "-f", cid], capture_output=True, timeout=60)
        for origem, destino in ((tmp / "deploy", "/etc/caddy/deploy"), (tmp / "sites", "/etc/caddy/sites")):
            cp = subprocess.run(["docker", "cp", f"{origem}/.", f"{cid}:{destino}"], capture_output=True, text=True,
                                timeout=60)
            self.assertEqual(cp.returncode, 0, cp.stderr)
        r = subprocess.run(["docker", "start", "-a", cid], capture_output=True, text=True, timeout=120)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == "__main__":
    unittest.main()
