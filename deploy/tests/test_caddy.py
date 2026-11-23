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



def caddy_validate(caso, tmp):
    """caddy validate num container descartavel, por docker create + docker cp (sem bind mount): no runner do PC (18g) o
    daemon e o do host e nao enxerga os caminhos de dentro do container do runner; o cp funciona nos dois lados."""
    c = subprocess.run(
        ["docker", "create", "--network", "none", "-e", "PAINEL_ENDERECO=painel.example.com",
         "-e", "IP_PUBLICO=203.0.113.10", "-e", "ATENDIMENTO_ENDERECO=atendimento.example.com",
         "-e", "SITE_ENDERECO=site.example.com", "caddy:2-alpine", "caddy", "validate", "--config",
         "/etc/caddy/deploy/Caddyfile", "--adapter", "caddyfile"], capture_output=True, text=True, timeout=60)
    caso.assertEqual(c.returncode, 0, c.stderr)
    cid = c.stdout.strip()
    try:
        for origem, destino in ((tmp / "deploy", "/etc/caddy/deploy"), (tmp / "sites", "/etc/caddy/sites")):
            cp = subprocess.run(["docker", "cp", f"{origem}/.", f"{cid}:{destino}"], capture_output=True, text=True,
                                timeout=60)
            caso.assertEqual(cp.returncode, 0, cp.stderr)
        return subprocess.run(["docker", "start", "-a", cid], capture_output=True, text=True, timeout=120)
    finally:
        subprocess.run(["docker", "rm", "-f", cid], capture_output=True, timeout=60)

class CA18_23_Caddy(unittest.TestCase):
    def setUp(self):
        self.assertTrue(CADDYFILE.exists(), "deploy/vps/caddy/Caddyfile ainda nao existe (spec 18c, D6)")
        self.assertTrue(REF.exists(), "deploy/vps/referencia/Caddyfile.python ainda nao existe")

    def test_CA18_23_1_referencia_e_o_caddyfile_do_python_2615734(self):
        self.assertEqual(sha256(REF), SHA_CADDYFILE_PY)

    def test_CA18_23_2_difere_da_referencia_so_no_bloco_do_atendimento(self):
        self.assertEqual(sem_bloco_do_atendimento(ler(CADDYFILE)), sem_bloco_do_atendimento(ler(REF)))
        self.assertTrue(bloco_do_atendimento(ler(CADDYFILE)), "o bloco do ATENDIMENTO_ENDERECO sumiu")

    def test_CA18_23_3_bloco_do_atendimento_so_importa_o_estado(self):
        # 19a (D4): o 503 de manutencao mora em atendimento-fechado.caddy; o Caddyfile so importa o estado
        b = bloco_do_atendimento(ler(CADDYFILE))
        self.assertIn("import /etc/caddy/deploy/estado/atendimento*.caddy", b)
        self.assertNotIn("reverse_proxy", b)
        self.assertNotIn("atendimento:8000", b)
        self.assertNotIn("/gateway/retorno", ler(CADDYFILE))
        self.assertRegex(ler(CADDYFILE.parent / "atendimento-fechado.caddy"), r"respond\s+\"[^\"]+\"\s+503")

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
        self.validar(tmp, "fechado")
        self.validar(tmp, "aberto")

    def validar(self, tmp, estado):
        (tmp / "deploy" / "estado").mkdir(exist_ok=True)
        shutil.copy(VPS / "caddy" / f"atendimento-{estado}.caddy", tmp / "deploy" / "estado" / "atendimento.caddy")
        r = caddy_validate(self, tmp)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


class CA19_3_ContainerAntigoRelendoOCaddyfileNovo(unittest.TestCase):
    """O deploy automatico da 19a troca o Caddyfile sem recriar o caddy: o container antigo (so com as montagens de antes) relê o
    Caddyfile novo num restart. O import nao pode quebrar quando o arquivo de estado ainda nao existe (so cairia o painel inteiro)."""

    def test_o_import_e_um_glob_dentro_da_pasta_ja_montada(self):
        t = ler(CADDYFILE)
        m = re.search(r"(?m)^\s*import (/etc/caddy/\S+)$", bloco_do_atendimento(t))
        self.assertTrue(m)
        caminho = m.group(1)
        self.assertTrue(caminho.startswith("/etc/caddy/deploy/"), "so a pasta que ja esta montada hoje")
        self.assertRegex(caminho, r"[*?\[]", "glob: sem o arquivo o Caddy segue de pe")
        # a pasta montada (./deploy/vps/caddy) nao e a do estado versionado: os dois miolos nao casam com o glob
        import fnmatch
        for f in ("atendimento-fechado.caddy", "atendimento-aberto.caddy"):
            self.assertFalse(fnmatch.fnmatch("/etc/caddy/deploy/" + f, caminho), f)
        self.assertTrue(fnmatch.fnmatch("/etc/caddy/deploy/estado/atendimento.caddy", caminho))

    def test_o_compose_nao_exige_montagem_nova_no_caddy(self):
        c = ler(VPS / "docker-compose.yml")
        self.assertNotIn("/etc/caddy/estado", c)
        self.assertNotIn("caddy-estado", c)

    def test_caddy_validate_sem_o_arquivo_de_estado_com_docker(self):
        try:
            tem = subprocess.run(["docker", "image", "inspect", "caddy:2-alpine"], capture_output=True, timeout=30)
        except (FileNotFoundError, subprocess.TimeoutExpired):
            self.skipTest("sem docker")
        if tem.returncode != 0:
            self.skipTest("imagem caddy:2-alpine ausente (sem rede nos testes: nao baixa)")
        tmp = Path(tempfile.mkdtemp(prefix="t19-caddy-"))
        self.addCleanup(shutil.rmtree, tmp, True)
        shutil.copytree(VPS / "caddy", tmp / "deploy")
        (tmp / "sites").mkdir()  # sem tmp/deploy/estado: o container antigo, antes do primeiro garantir_estado_do_caddy
        r = caddy_validate(self, tmp)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == "__main__":
    unittest.main()
