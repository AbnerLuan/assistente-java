"""Spec 18e, CA18.51 (conferir.py recusa cada caso da D17) e as pecas estaticas da homologacao: gerar-caddyfile, overrides."""
import importlib.util
import tempfile
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
HOMOLOG = RAIZ / "deploy" / "homologacao"


def carregar(nome):
    spec = importlib.util.spec_from_file_location(nome.replace("-", "_"), HOMOLOG / f"{nome}.py")
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


conferir = carregar("conferir")
gerar = carregar("gerar-caddyfile")


class ConferirRecusa(unittest.TestCase):
    def pasta(self, env="A=http://falsos:9100\n", compose="services: {}\n"):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        p = Path(t.name)
        (p / "homolog.env").write_text(env)
        (p / "vps-falsa.yml").write_text(compose)
        return p

    def test_a_pasta_real_da_homologacao_passa(self):
        self.assertEqual(conferir.conferir(HOMOLOG, [], []), [])

    def test_url_fora_da_rede_e_recusada(self):
        p = self.pasta("ANTHROPIC_BASE_URL=https://api.anthropic.com\n")
        self.assertTrue(any("fora da rede" in f for f in conferir.urls_fora_da_rede(p)))

    def test_url_interna_e_aceita(self):
        self.assertEqual(conferir.urls_fora_da_rede(self.pasta("X=http://painel.homolog\nY=http://127.0.0.1:1\n")), [])

    def test_memoria_db_de_um_dos_repos_e_recusado(self):
        p = self.pasta()
        (p / "memoria.db-wal").write_text("x")
        self.assertTrue(conferir.bancos_de_verdade([p]))

    def test_env_real_e_recusado(self):
        p = self.pasta()
        (p / ".env").write_text("SEGREDO=1\n")
        self.assertTrue(conferir.envs_reais([p]))

    def test_volumes_do_pc_so_recusam_com_o_socket_montado(self):
        sem = self.pasta(compose="volumes:\n  - dind:/var/lib/docker\n")
        com = self.pasta(compose="volumes:\n  - /var/run/docker.sock:/var/run/docker.sock\n")
        vols = ["assistente_dados"]
        self.assertEqual(conferir.volumes_do_pc_em_risco(sem, vols), [])
        self.assertTrue(conferir.volumes_do_pc_em_risco(com, vols))
        self.assertEqual(conferir.volumes_do_pc_em_risco(com, []), [])

    def test_a_vps_falsa_nao_monta_o_socket_do_docker_do_pc(self):
        linhas = [l for l in (HOMOLOG / "vps-falsa.yml").read_text().splitlines() if not l.lstrip().startswith("#")]
        self.assertFalse(any("docker.sock" in l for l in linhas))


class GerarCaddyfile(unittest.TestCase):
    def test_tira_o_tls_e_mantem_o_resto(self):
        for origem in (RAIZ / "deploy/vps/caddy", RAIZ / "deploy/vps/referencia"):
            arq = origem / ("Caddyfile" if origem.name == "caddy" else "Caddyfile.python")
            texto = arq.read_text(encoding="utf-8")
            saida = gerar.sem_tls(texto)
            self.assertIn("tls {", texto)
            self.assertNotIn("tls {", saida)
            self.assertNotIn("issuer acme", saida)
            self.assertIn("reverse_proxy assistente:8000", saida)
            self.assertIn("-Server", saida)
            self.assertIn("import /etc/caddy/sites/*.caddy", saida)

    def test_chaves_balanceadas(self):
        saida = gerar.sem_tls((RAIZ / "deploy/vps/caddy/Caddyfile").read_text(encoding="utf-8"))
        self.assertEqual(saida.count("{") - saida.count("}"), 0)


class Overrides(unittest.TestCase):
    def test_redes_internas_e_publica_unica(self):
        for nome in ("override-python.yml", "override-java.yml"):
            t = (HOMOLOG / nome).read_text()
            self.assertIn("default:\n    internal: true", t)
            self.assertIn("homolog_publica", t)
            self.assertNotIn("ghcr.io", t)

    def test_publica_so_na_porta_local(self):
        t = (HOMOLOG / "vps-falsa.yml").read_text()
        self.assertIn("127.0.0.1:19880", t)
        self.assertIn("127.0.0.1:19881", t)
        self.assertNotIn('- "19880', t)

    def test_env_de_homologacao_so_tem_valores_sinteticos(self):
        t = (HOMOLOG / "homolog.env").read_text()
        for chave in ("JWT_SECRET", "WEBHOOK_SECRET", "ADMIN_PASSWORD", "ANTHROPIC_API_KEY"):
            self.assertRegex(t, rf"(?m)^{chave}=\S*(homolog|sk-ant-homolog)")


if __name__ == "__main__":
    unittest.main()
