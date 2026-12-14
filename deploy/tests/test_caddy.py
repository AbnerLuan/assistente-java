"""Spec 18c, CA18.23: Caddyfile do Java (so o bloco do ATENDIMENTO_ENDERECO muda) e o site da spec 44."""
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from falsos import VPS, ler, posix, sha256

CADDYFILE = VPS / "caddy" / "Caddyfile"
SITE = VPS / "caddy" / "site" / "index.html"
# SHA-256 do site (copia do index.html do commit 2615734 do Python)
SHA_SITE_PY = "39ccd0e22f95f044b61b534f7f10430741ed18aca78c7f81c88112da062fbe05"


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

    def test_CA18_23_3_bloco_do_atendimento_so_importa_o_estado(self):
        # 19a (D4): o 503 de manutencao mora em atendimento-fechado.caddy; o Caddyfile so importa o estado
        b = bloco_do_atendimento(ler(CADDYFILE))
        self.assertTrue(b, "o bloco do ATENDIMENTO_ENDERECO sumiu")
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
        # o PESSOAL nao ganha /saude (spec U3: so o ATENDIMENTO)
        self.assertIn("@painel path / /admin /admin/* /api/*\n", t)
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


MANUTENCAO = VPS / "caddy" / "manutencao" / "manutencao.html"


def bloco_do_painel(texto: str) -> str:
    m = re.search(r"(?ms)^\{\$PAINEL_ENDERECO\} \{$.*?^\}", texto)
    return m.group(0) if m else ""


def snippet(texto: str, nome: str) -> str:
    m = re.search(rf"(?ms)^\({nome}\) \{{$.*?^\}}", texto)
    return m.group(0) if m else ""


class CAX4_1_PaginaDeManutencao(unittest.TestCase):
    """Spec vistoria X4 (DX4.3): app parado (502, 503, 504 do proxy) -> pagina na marca com 503 e Retry-After; /api/* -> 503 com {"detail"}."""

    def test_o_painel_e_o_atendimento_importam_o_snippet(self):
        t = ler(CADDYFILE)
        self.assertIn("import manutencao", bloco_do_painel(t))
        self.assertIn("import manutencao", bloco_do_atendimento(t))
        # o site estatico nao fala com o app: nao tem pagina de manutencao
        self.assertNotIn("import manutencao", t[t.index("{$SITE_ENDERECO"):])

    def test_o_snippet_trata_502_503_504_com_pagina_e_json(self):
        s = snippet(ler(CADDYFILE), "manutencao")
        self.assertTrue(s, "falta o snippet (manutencao) no Caddyfile")
        self.assertIn("handle_errors", s)
        for codigo in ("502", "503", "504"):
            self.assertIn(codigo, s)
        # a API responde JSON com `detail` (o painel ja trata) e 503
        self.assertIn("@api path /api/*", s)
        self.assertIn('respond `{"detail": "Voltamos em instantes."}` 503', s)
        self.assertIn("application/json", s)
        # a pagina: arquivo da pasta montada, com `templates` (o numero do suporte vem do ambiente), status 503 e Retry-After
        self.assertIn("/etc/caddy/deploy/manutencao", s)
        self.assertIn("manutencao.html", s)
        self.assertIn("templates", s)
        self.assertRegex(s, r"status 503")
        self.assertIn("header Retry-After", s)  # o cabecalho vale para a pagina e para o JSON

    def test_o_numero_do_suporte_vem_do_ambiente_do_caddy_sem_numero_no_repositorio(self):
        c = ler(VPS / "docker-compose.yml")
        caddy = c[c.index("\n  caddy:"):]
        self.assertIn("SUPORTE_WHATSAPP=${SUPORTE_WHATSAPP:-}", caddy)
        self.assertNotRegex(ler(MANUTENCAO), r"wa\.me/\d")
        self.assertNotRegex(ler(CADDYFILE), r"wa\.me")

    def test_a_pagina_e_na_marca_autocontida_e_com_o_link_do_suporte(self):
        self.assertTrue(MANUTENCAO.exists(), "falta deploy/vps/caddy/manutencao/manutencao.html")
        h = ler(MANUTENCAO)
        self.assertIn('lang="pt-BR"', h)
        self.assertIn("Deu Retorno", h)
        self.assertIn("Voltamos em instantes", h)
        self.assertIn("#ff5a36", h.lower())  # coral da marca
        self.assertIn("#0f2a30", h.lower())  # petroleo da marca
        # o link do WhatsApp so existe com o numero configurado
        self.assertIn('https://wa.me/{{env "SUPORTE_WHATSAPP"}}', h)
        self.assertRegex(h, r'\{\{-? ?if env "SUPORTE_WHATSAPP"')
        # nada de recurso externo: CSS inline, sem script, fonte, imagem ou folha de estilo de fora
        self.assertNotRegex(h, r"(?i)<script")
        self.assertNotRegex(h, r"(?i)<link\b")
        self.assertNotRegex(h, r"(?i)@import")
        self.assertNotRegex(h, r"(?i)url\(\s*['\"]?https?:")
        self.assertNotRegex(h, r"(?i)<img[^>]+src=['\"]https?:")
        self.assertIn("<style>", h)
        # Spec CN, CN2: a identificacao da empresa, texto fixo (a pagina nao chama a API)
        self.assertIn("Deu Retorno Ltda · CNPJ 70.626.908/0001-90 · Av. Sete de Setembro, 5388, cj. 903, Batel, Curitiba/PR", h)
        externos = set(re.findall(r"https?://[^\s\"'<>)]+", h))
        self.assertLessEqual({u.split("/")[2] for u in externos}, {"wa.me"})

    def test_caddy_validate_com_a_pagina_de_manutencao_com_docker(self):
        try:
            tem = subprocess.run(["docker", "image", "inspect", "caddy:2-alpine"], capture_output=True, timeout=30)
        except (FileNotFoundError, subprocess.TimeoutExpired):
            self.skipTest("sem docker")
        if tem.returncode != 0:
            self.skipTest("imagem caddy:2-alpine ausente (sem rede nos testes: nao baixa)")
        tmp = Path(tempfile.mkdtemp(prefix="tx4-caddy-"))
        self.addCleanup(shutil.rmtree, tmp, True)
        shutil.copytree(VPS / "caddy", tmp / "deploy")
        (tmp / "sites").mkdir()
        (tmp / "deploy" / "estado").mkdir()
        shutil.copy(VPS / "caddy" / "atendimento-aberto.caddy", tmp / "deploy" / "estado" / "atendimento.caddy")
        r = caddy_validate(self, tmp)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == "__main__":
    unittest.main()
