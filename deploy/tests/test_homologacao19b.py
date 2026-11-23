"""Spec 19b: as pecas estaticas da homologacao do ATENDIMENTO (sem Docker): os .env sinteticos, os overrides, os falsos da Evolution
(webhook/set, webhook/find, getBase64FromMediaMessage), o preparo do Caddy e a ordem e os auxiliares do verificar.py. O roteiro de
verdade, com o Docker, e o `verificar.py` dentro da vps-falsa (CA19.20 a CA19.29)."""
import base64
import importlib.util
import json
import os
import re
import tempfile
import threading
import unittest
import urllib.error
import urllib.request
from http.server import ThreadingHTTPServer
from pathlib import Path

RAIZ = Path(__file__).resolve().parents[2]
HOMOLOG = RAIZ / "deploy" / "homologacao"


def carregar(nome, arquivo=None):
    spec = importlib.util.spec_from_file_location(nome, HOMOLOG / (arquivo or f"{nome}.py"))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


conferir = carregar("conferir")
gerar = carregar("gerar_caddyfile", "gerar-caddyfile.py")
verificar = carregar("verificar")
falsos = carregar("falsos", "falsos/falsos.py")


def env(nome):
    return verificar.env_do_texto((HOMOLOG / nome).read_text(encoding="utf-8"))


class EnvsSinteticos(unittest.TestCase):
    def test_variantes_so_trazem_os_dois_marcadores_do_pessoal(self):
        for nome in ("atendimento.env", "atendimento-gateway.env"):
            marcadores = set(re.findall(r"__[A-Z_]+__", (HOMOLOG / nome).read_text()))
            self.assertEqual(marcadores, {"__EVOLUTION_KEY__", "__PAINEL_MASTER_SECRET__"}, nome)

    def test_nenhuma_variavel_do_pessoal(self):
        for nome in ("atendimento.env", "atendimento-gateway.env"):
            for proibida in ("MEU_NUMERO", "EVOLUTION_INSTANCE", "BOT_LID", "BOT_URL_INTERNA"):
                self.assertNotIn(proibida, env(nome), f"{nome}: {proibida}")
            self.assertFalse([k for k in env(nome) if k.startswith("CENTRAL_")], nome)

    def test_segredos_do_atendimento_tem_32_bytes_e_diferem_dos_do_pessoal(self):
        pessoal = env("homolog.env")
        for nome in ("atendimento.env", "atendimento-gateway.env"):
            e = env(nome)
            for k in ("WEBHOOK_SECRET", "JWT_SECRET"):
                self.assertGreaterEqual(len(e[k].encode()), 32, f"{nome}: {k}")
                self.assertNotEqual(e[k], pessoal[k], f"{nome}: {k} igual ao do PESSOAL")
            self.assertNotEqual(e["ADMIN_PASSWORD"], pessoal["ADMIN_PASSWORD"])
            self.assertNotEqual(e["JWT_SECRET"], e["WEBHOOK_SECRET"])
            self.assertEqual(e["PAINEL_OUTRO_URL"], "http://painel.homolog")

    def test_as_duas_variantes_dividem_o_que_nao_e_do_provedor(self):
        a, b = env("atendimento.env"), env("atendimento-gateway.env")
        for k in ("WEBHOOK_SECRET", "JWT_SECRET", "ADMIN_PASSWORD", "HC_NUMEROS_URL", "PAINEL_OUTRO_URL"):
            self.assertEqual(a[k], b[k], k)

    def test_variante_nuvem(self):
        e = env("atendimento.env")
        self.assertEqual(e["ATENDIMENTO_PROVEDOR"], "nuvem")
        self.assertTrue(e["ANTHROPIC_API_KEY"].startswith("sk-ant-"))
        self.assertTrue(e["ATENDIMENTO_LLM_AUTH_VALOR"])
        self.assertFalse([k for k in e if k.startswith("ATENDIMENTO_GATEWAY_") or k == "ATENDIMENTO_LLM_MODO"])

    def test_variante_gateway_segue_o_contrato(self):
        e = env("atendimento-gateway.env")
        self.assertEqual((e["ATENDIMENTO_PROVEDOR"], e["ATENDIMENTO_LLM_MODO"]), ("empresa", "gateway"))
        self.assertNotIn("ATENDIMENTO_LLM_URL", e)
        self.assertNotIn("ATENDIMENTO_LLM_AUTH_VALOR", e)
        self.assertTrue(e["ATENDIMENTO_GATEWAY_URL"].startswith("https://"))
        self.assertEqual(len(base64.b64decode(e["ATENDIMENTO_GATEWAY_CHAVE"], validate=True)), 32)
        token = e["ATENDIMENTO_GATEWAY_RETORNO_TOKEN"]
        self.assertRegex(token, r"^[A-Za-z0-9_-]{32,}$")
        self.assertNotIn(token, (e["WEBHOOK_SECRET"], e["ATENDIMENTO_GATEWAY_CLIENT_SECRET"]))

    def test_nenhum_valor_parece_real(self):
        for nome in ("atendimento.env", "atendimento-gateway.env"):
            texto = (HOMOLOG / nome).read_text()
            self.assertNotRegex(texto, r"https://api\.anthropic\.com")
            for url in re.findall(r"https?://[^\s]+", texto):
                self.assertRegex(url, r"^https?://(falsos|painel\.homolog|atendimento\.homolog|gateway-falso\.homolog)", url)

    def test_conferir_olha_os_dois_arquivos_e_aceita_a_pasta_real(self):
        self.assertIn("atendimento.env", conferir.ARQUIVOS_COM_URL)
        self.assertIn("atendimento-gateway.env", conferir.ARQUIVOS_COM_URL)
        self.assertEqual(conferir.conferir(HOMOLOG, [], []), [])

    def test_conferir_recusa_url_externa_na_variante_gateway(self):
        with tempfile.TemporaryDirectory() as t:
            p = Path(t)
            (p / "atendimento-gateway.env").write_text("ATENDIMENTO_GATEWAY_URL=https://gateway.da-empresa.com.br\n")
            self.assertTrue(any("fora da rede" in f for f in conferir.urls_fora_da_rede(p)))

    def test_o_pessoal_do_python_liga_o_atendimento_como_a_vps(self):
        self.assertEqual(env("homolog.env")["COMPOSE_PROFILES"], "vps,atendimento")


class Compose(unittest.TestCase):
    def test_caddy_do_java_enxerga_o_estado_do_atendimento(self):
        t = (HOMOLOG / "override-java.yml").read_text()
        self.assertIn("/opt/assistente-java/deploy/vps/caddy/estado:/etc/caddy/deploy/estado:ro", t)

    def test_atendimento_java_nas_redes_dos_falsos_com_o_alias(self):
        t = (HOMOLOG / "override-java.yml").read_text()
        bloco = t.split("  assistente-java-atendimento:")[1].split("  caddy:")[0]
        self.assertIn("- atendimento", bloco)
        self.assertIn("falsos: {}", bloco)

    def test_atendimento_python_alcanca_os_falsos(self):
        t = (HOMOLOG / "override-python.yml").read_text()
        self.assertIn("  atendimento:\n    networks: [default, falsos]", t)

    def test_vps_falsa_tem_o_age(self):
        self.assertRegex((HOMOLOG / "Dockerfile.vps-falsa").read_text(), r"apt-get install[^\n]*(\\\n[^\n]*)*\bage\b")

    def test_gerar_caddyfile_cria_o_ponto_de_montagem_do_estado(self):
        with tempfile.TemporaryDirectory() as t:
            destino = Path(t) / "saida"
            gerar.gerar(RAIZ / "deploy/vps/caddy", destino)
            self.assertTrue((destino / "estado").is_dir())
            self.assertEqual(list((destino / "estado").iterdir()), [])
            self.assertIn("import /etc/caddy/deploy/estado/atendimento*.caddy", (destino / "Caddyfile").read_text())


class EvolutionFalsa(unittest.TestCase):
    """A Evolution falsa (falsos.py evolution) num servidor local de verdade, com a pasta de estado temporaria."""

    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        for nome, arq in (("ARQ_ESTADO", "estado.json"), ("ARQ_ENVIOS", "envios.jsonl"), ("ARQ_ATRASO", "atraso.json"),
                          ("ARQ_WEBHOOKS", "webhooks.json"), ("ARQ_SETS", "webhook_sets.jsonl")):
            setattr(falsos, nome, os.path.join(cls.tmp.name, arq))
        cls.servidor = ThreadingHTTPServer(("127.0.0.1", 0), falsos.Evolution)
        cls.base = f"http://127.0.0.1:{cls.servidor.server_port}"
        threading.Thread(target=cls.servidor.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.servidor.shutdown()
        cls.servidor.server_close()
        cls.tmp.cleanup()

    def chamar(self, metodo, caminho, corpo=None):
        req = urllib.request.Request(self.base + caminho, data=json.dumps(corpo).encode() if corpo is not None else None, method=metodo,
                                     headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=5) as r:
            return r.status, r.read().decode()

    def test_webhook_set_e_find_devolvem_a_url_de_cada_instancia(self):
        url = "http://atendimento:8000/webhook/evolution/atend-a/TOKEN-SINTETICO"
        self.assertEqual(self.chamar("POST", "/webhook/set/atend-a", {"webhook": {"enabled": True, "url": url}})[0], 200)
        s, b = self.chamar("GET", "/webhook/find/atend-a")
        self.assertEqual(s, 200)
        # o scripts/atendimento.sh extrai com grep -oE '"url":"[^"]*"': o JSON sai compacto
        self.assertIn(f'"url":"{url}"', b)
        self.assertEqual(self.chamar("GET", "/webhook/find/atend-sem-set"), (200, "{}"))

    def test_o_historico_dos_sets_guarda_a_url_sem_o_token(self):
        self.chamar("POST", "/webhook/set/atend-h", {"webhook": {"url": "http://assistente:8000/webhook/evolution/atend-h/SEGREDO-DO-TOKEN"}})
        s, b = self.chamar("GET", "/_homolog/webhook_sets")
        self.assertNotIn("SEGREDO-DO-TOKEN", b)
        achado = [x for x in json.loads(b) if x["instancia"] == "atend-h"]
        self.assertEqual(achado[-1]["base"], "http://assistente:8000/webhook/evolution/atend-h")

    def test_midia_devolve_o_id_da_mensagem_para_o_transcritor_roteirizado(self):
        s, b = self.chamar("POST", "/chat/getBase64FromMediaMessage/atend-a", {"message": {"key": {"id": "AUDIO-9"}}, "convertToMp4": False})
        self.assertEqual(s, 200)
        self.assertEqual(base64.b64decode(json.loads(b)["base64"]), b"NOME:AUDIO-9\nxxxx")

    def test_send_text_registra_a_instancia(self):
        self.chamar("POST", "/message/sendText/atend-b", {"number": "5500000000102", "text": "ola"})
        s, b = self.chamar("GET", "/_homolog/envios")
        self.assertEqual([x["instancia"] for x in json.loads(b)][-1], "atend-b")


class AnthropicFalsa(unittest.TestCase):
    """A Anthropic falsa: texto para o PESSOAL e a ferramenta `decidir` (contrato do atendimento na nuvem, spec 12) quando o pedido a traz."""

    @classmethod
    def setUpClass(cls):
        cls.servidor = ThreadingHTTPServer(("127.0.0.1", 0), falsos.Anthropic)
        cls.base = f"http://127.0.0.1:{cls.servidor.server_port}"
        threading.Thread(target=cls.servidor.serve_forever, daemon=True).start()

    @classmethod
    def tearDownClass(cls):
        cls.servidor.shutdown()
        cls.servidor.server_close()

    def chamar(self, corpo):
        req = urllib.request.Request(self.base + "/v1/messages", data=json.dumps(corpo).encode(), method="POST",
                                     headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=5) as r:
            return json.loads(r.read())

    def test_sem_ferramenta_devolve_texto(self):
        r = self.chamar({"messages": []})
        self.assertEqual(r["content"][0]["type"], "text")
        self.assertEqual(r["stop_reason"], "end_turn")

    def test_com_a_ferramenta_decidir_devolve_tool_use_que_responde(self):
        r = self.chamar({"tools": [{"name": "decidir"}], "tool_choice": {"type": "tool", "name": "decidir"}})
        bloco = r["content"][0]
        self.assertEqual((bloco["type"], bloco["name"]), ("tool_use", "decidir"))
        self.assertEqual(bloco["input"]["acao"], "responder")
        self.assertTrue(bloco["input"]["mensagens"][0].startswith("Resposta sintetica"))
        self.assertEqual(r["stop_reason"], "tool_use")


class Verificar(unittest.TestCase):
    def test_a_ordem_roda_os_ca_19_20_a_19_29_depois_da_ida(self):
        nomes = [n for n, _ in verificar.ORDEM]
        for n in range(20, 30):
            self.assertIn(f"CA19.{n}", nomes)
        self.assertLess(nomes.index("CA18.44"), nomes.index("CA19.20"))
        # a ordem de execucao e a da dependencia: o atendimento so liga depois do anterior
        self.assertEqual([n for n in nomes if n.startswith("CA19.")][:5], ["CA19.20", "CA19.21", "CA19.22", "CA19.23", "CA19.24"])
        self.assertLess(nomes.index("CA19.25"), nomes.index("CA19.26"))
        self.assertLess(nomes.index("CA18.47"), nomes.index("CA19.27"))  # a varredura de segredos fica por ultimo

    def test_cada_ca_depende_de_um_que_roda_antes(self):
        nomes = [n for n, _ in verificar.ORDEM]
        for ca, dep in verificar.DEPENDE.items():
            if ca in nomes and dep in nomes and ca.startswith("CA19."):
                self.assertLess(nomes.index(dep), nomes.index(ca), f"{ca} depende de {dep}")

    def test_todo_ca_19b_tem_docstring_que_explica_o_que_prova(self):
        for nome, fn in verificar.ORDEM:
            if nome.startswith("CA19."):
                self.assertTrue((fn.__doc__ or "").strip(), nome)

    def test_texto_do_env_troca_so_os_marcadores(self):
        verificar.HOMOLOG = HOMOLOG
        verificar.SEGREDOS.update({"EVOLUTION_KEY": "evo-sintetica", "PAINEL_MASTER_SECRET": "mestre-sintetico"})
        for variante in ("nuvem", "gateway"):
            texto = verificar.texto_env_atendimento(variante)
            self.assertNotRegex(texto, r"__[A-Z_]+__")
            e = verificar.env_do_texto(texto)
            self.assertEqual((e["EVOLUTION_KEY"], e["PAINEL_MASTER_SECRET"]), ("evo-sintetica", "mestre-sintetico"))

    def test_conversa_id_de_acha_pelo_numero(self):
        lista = json.dumps([{"conversa_id": 7, "jid": "5500000000102@s.whatsapp.net"}, {"conversa_id": 3, "jid": "5500000000101@s.whatsapp.net"}])
        self.assertEqual(verificar.conversa_id_de(lista, "5500000000101"), 3)
        self.assertIsNone(verificar.conversa_id_de(lista, "5599"))
        self.assertIsNone(verificar.conversa_id_de("nao e json", "5500000000101"))

    def test_contagem_json_pega_a_ultima_linha_json(self):
        self.assertEqual(verificar.contagem_json('==> x\nContagem no banco restaurado:\n{"a": 1, "b": 2}\n'), {"a": 1, "b": 2})
        with self.assertRaises(AssertionError):
            verificar.contagem_json("sem json\n")

    def test_payload_de_audio_tem_a_duracao_que_o_java_exige(self):
        p = verificar.payload_atend("atend-a", "5500000000101@s.whatsapp.net", "AUDIO-1", audio=True)
        self.assertEqual(p["data"]["messageType"], "audioMessage")
        self.assertEqual(p["data"]["message"]["audioMessage"]["seconds"], 3)
        self.assertEqual(p["data"]["key"]["id"], "AUDIO-1")

    def test_token_do_webhook_do_atendimento_e_o_hmac_do_segredo_dele(self):
        verificar.SEG_ATEND["WEBHOOK_SECRET"] = "x" * 32
        import hashlib
        import hmac
        esperado = base64.urlsafe_b64encode(hmac.new(b"x" * 32, b"atend-a", hashlib.sha256).digest()).rstrip(b"=").decode()
        self.assertEqual(verificar.token_atend("atend-a"), esperado)
        self.assertNotEqual(verificar.token_atend("atend-a"), verificar.token_atend("atend-b"))
        self.assertRegex(verificar.token_atend("atend-a"), r"^[A-Za-z0-9_-]{43}$")

    def test_sonda_conta_so_as_amostras_da_janela(self):
        s = verificar.Sonda()
        s.amostras = [(1.0, True), (2.0, False), (3.0, True), (4.0, False)]
        self.assertEqual(s.falhas(), [2.0, 4.0])
        self.assertEqual(s.falhas(1.5, 2.5), [2.0])
        self.assertEqual(s.total(2.5, 4.5), 2)


if __name__ == "__main__":
    unittest.main()
