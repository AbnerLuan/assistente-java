"""Spec 18d, CA18.34: deploy/vps/monitorar.sh do Java com docker e curl falsos.

Interface: le $ASSISTENTE_JAVA_PASTA/.env (HC_MONITOR_URL, AUTHENTICATION_API_KEY, EVOLUTION_INSTANCE, IP_PUBLICO),
usa comum.sh (`compose`), LIMITE_440, INTERVALO_RESTART_SEGUNDOS e MARCA_RESTART como o do Python.
"""
import time
import unittest

from falsos import VPS
from falsos18d import CHAVE_EVOLUTION, HC_MONITOR, TOKEN_WEBHOOK, Ambiente18d, TesteComBash

SCRIPT = VPS / "monitorar.sh"


class Base(TesteComBash):
    def preparar(self, env=None):
        self.assertTrue(SCRIPT.exists(), "deploy/vps/monitorar.sh ainda nao existe (spec 18d, D15)")
        a = Ambiente18d()
        self.addCleanup(a.limpar)
        a.preparar_troca()
        return a

    def rodar(self, a, **env):
        return a.rodar(a.vps("monitorar.sh"), env=env)

    def pings(self, a):
        return [l for l in a.chamadas() if l.startswith("curl ") and HC_MONITOR in l]

    def reportou(self, a, r, texto):
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        fail = [l for l in self.pings(a) if f"{HC_MONITOR}/fail" in l]
        self.assertTrue(fail, a.chamadas())
        self.assertIn(texto, fail[0])
        self.assertNotIn(TOKEN_WEBHOOK, fail[0])
        self.assertNotIn(CHAVE_EVOLUTION, fail[0])
        self.assertNotIn(TOKEN_WEBHOOK, r.stdout + r.stderr)

    def reinicios(self, a):
        return [l for l in a.chamadas("docker") if " restart evolution" in l]


class CA18_34_Saude(Base):
    def test_CA18_34_1_tudo_saudavel_pinga_e_sai_0(self):
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        pings = self.pings(a)
        self.assertEqual(len(pings), 1, pings)
        self.assertNotIn("/fail", pings[0])

    def test_CA18_34_2_cada_servico_unhealthy_ou_parado_e_reportado(self):
        for servico in ("assistente-java", "transcritor", "evolution", "postgres", "redis"):
            for var in ("FAKE_UNHEALTHY", "FAKE_PARADO"):
                with self.subTest(servico=servico, var=var):
                    a = self.preparar()
                    r = self.rodar(a, **{var: f"assistente-java/{servico}"})
                    self.reportou(a, r, servico)

    def test_CA18_34_3_whatsapp_close_e_reportado(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_CONEXAO="close")
        self.reportou(a, r, "whatsapp: close")

    def test_CA18_34_4_webhook_fora_da_url_nova_sem_o_token_no_log(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_WEBHOOK_URL=f"http://assistente:8000/webhook/{TOKEN_WEBHOOK}")
        self.reportou(a, r, "webhook")

    def test_CA18_34_5_webhook_na_url_nova_nao_reporta(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)

    def test_CA18_34_6_painel_502_e_reportado(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_PAINEL_CODIGO="502")
        self.reportou(a, r, "painel https://203.0.113.10/: HTTP 502")

    def test_CAU3_6_saude_nos_dois_sentidos_da_troca_de_imagem(self):
        # imagem antiga (sem /saude, a raiz é o ping 200) com o script novo, e imagem nova do ATENDIMENTO (/saude 200, a raiz redireciona)
        for var in ("FAKE_SEM_SAUDE", "FAKE_RAIZ_302"):
            with self.subTest(var):
                a = self.preparar()
                r = self.rodar(a, **{var: "1"})
                self.assertEqual(r.returncode, 0, r.stdout + r.stderr)

    def test_CA18_34_7_sem_hc_monitor_url_nao_chama_o_ping(self):
        a = self.preparar()
        a.escrever_env("\n".join(l for l in (a.pasta / ".env").read_text(encoding="utf-8").splitlines()
                                 if not l.startswith("HC_MONITOR_URL")) + "\n")
        r = self.rodar(a, FAKE_UNHEALTHY="assistente-java/redis")
        self.assertEqual(r.returncode, 1)
        self.assertIn("redis", r.stdout)
        self.assertFalse([l for l in a.chamadas() if "--retry" in l or "hc.example" in l])

    def test_CA18_34_8_nao_ha_conferencia_do_atendimento(self):
        a = self.preparar()
        a.escrever_env((a.pasta / ".env").read_text(encoding="utf-8")
                       + "COMPOSE_PROFILES=atendimento\nATENDIMENTO_ENDERECO=atendimento.exemplo.com.br\n")
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertFalse([l for l in a.chamadas() if "atendimento" in l.replace("ATENDIMENTO", "")])

    def test_CA18_34_9_servicos_e_pasta_padrao_do_java(self):
        self.preparar()
        texto = SCRIPT.read_text(encoding="utf-8")
        self.assertIn("servicos=(assistente-java transcritor evolution postgres redis)", texto)
        self.assertIn("/opt/assistente-java", texto)


class CA18_34_Laco440(Base):
    def test_CA18_34_10_49_erros_nao_reiniciam(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_440="49")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.reinicios(a), [])

    def test_CA18_34_11_50_erros_reiniciam_e_gravam_a_marca(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_440="50")
        self.reportou(a, r, "conflito de sessão: 50 erros 440")
        self.assertEqual(len(self.reinicios(a)), 1)
        self.assertGreater(int(a.marca.read_text().strip()), time.time() - 60)

    def test_CA18_34_12_segundo_disparo_em_10_min_nao_reinicia(self):
        a = self.preparar()
        a.marca.write_text(str(int(time.time()) - 600), encoding="utf-8")
        r = self.rodar(a, FAKE_440="60")
        self.reportou(a, r, "sem novo restart")
        self.assertEqual(self.reinicios(a), [])

    def test_CA18_34_13_em_31_min_reinicia(self):
        a = self.preparar()
        a.marca.write_text(str(int(time.time()) - 1860), encoding="utf-8")
        r = self.rodar(a, FAKE_440="60")
        self.reportou(a, r, "Evolution reiniciada")
        self.assertEqual(len(self.reinicios(a)), 1)

    def test_CA18_34_14_marca_no_futuro_e_ignorada(self):
        a = self.preparar()
        a.marca.write_text(str(int(time.time()) + 100000), encoding="utf-8")
        self.rodar(a, FAKE_440="60")
        self.assertEqual(len(self.reinicios(a)), 1)

    def test_CA18_34_15_restart_que_falha_e_reportado(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_440="60", FAKE_RESTART_FALHA="1")
        self.reportou(a, r, "o restart da Evolution falhou")
        self.assertFalse(a.marca.exists())


if __name__ == "__main__":
    unittest.main()
