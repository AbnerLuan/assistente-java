"""Testes do transcritor com um WhisperModel FALSO: nada de modelo baixado, nada de áudio real (spec 10, CA10.16).

Provam quatro coisas: o modelo é carregado uma vez só (mesmo com pedidos simultâneos), a transcrição usa ``language="pt"`` e
``vad_filter=True``, os segmentos saem com ``strip()`` e juntados por espaço, e o corpo vazio não derruba o servidor.
"""
import json
import sys
import threading
import time
import types
import unittest
import urllib.error
import urllib.request

import servidor


class WhisperFalso:
    """Substitui faster_whisper.WhisperModel: conta as cargas e as chamadas, registra os argumentos."""

    cargas = 0
    chamadas: list = []
    segmentos = ["  olá ", "mundo\n", "  "]
    trava = threading.Lock()

    def __init__(self, modelo, device=None, compute_type=None):
        time.sleep(0.15)  # a carga demora: pedidos simultâneos tentariam carregar de novo sem o lock
        with WhisperFalso.trava:
            WhisperFalso.cargas += 1
        self.argumentos = (modelo, device, compute_type)

    def transcribe(self, audio, **kwargs):
        with WhisperFalso.trava:
            WhisperFalso.chamadas.append({"bytes": audio.read(), **kwargs})
        return iter([types.SimpleNamespace(text=t) for t in WhisperFalso.segmentos]), object()


def instalar_falso():
    modulo = types.ModuleType("faster_whisper")
    modulo.WhisperModel = WhisperFalso
    sys.modules["faster_whisper"] = modulo
    servidor._modelo = None
    WhisperFalso.cargas = 0
    WhisperFalso.chamadas = []
    WhisperFalso.segmentos = ["  olá ", "mundo\n", "  "]


def postar(porta: int, corpo: bytes, caminho: str = "/transcrever"):
    pedido = urllib.request.Request(f"http://127.0.0.1:{porta}{caminho}", data=corpo, method="POST",
                                    headers={"Content-Type": "application/octet-stream"})
    try:
        with urllib.request.urlopen(pedido, timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read())


class TestesDoTranscritor(unittest.TestCase):
    def setUp(self):
        instalar_falso()
        self.servidor = servidor.criar_servidor("127.0.0.1", 0)
        self.porta = self.servidor.server_address[1]
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()

    def tearDown(self):
        self.servidor.shutdown()
        self.servidor.server_close()
        sys.modules.pop("faster_whisper", None)

    def test_o_modelo_e_carregado_uma_vez_so_mesmo_com_pedidos_simultaneos(self):
        resultados = []
        threads = [threading.Thread(target=lambda: resultados.append(postar(self.porta, b"audio"))) for _ in range(8)]
        for t in threads:
            t.start()
        for t in threads:
            t.join()
        self.assertEqual(WhisperFalso.cargas, 1)
        self.assertEqual(len(WhisperFalso.chamadas), 8)
        self.assertTrue(all(status == 200 for status, _ in resultados))
        # e um pedido depois continua sem recarregar
        postar(self.porta, b"audio")
        self.assertEqual(WhisperFalso.cargas, 1)

    def test_a_carga_usa_as_variaveis_whisper_e_o_modelo_so_carrega_no_primeiro_pedido(self):
        self.assertEqual(WhisperFalso.cargas, 0)  # o boot não carrega nada
        postar(self.porta, b"audio")
        self.assertEqual(servidor._modelo.argumentos, (servidor.WHISPER_MODELO, servidor.WHISPER_DEVICE, servidor.WHISPER_COMPUTE))
        self.assertEqual(servidor.WHISPER_MODELO, "large-v3-turbo")
        self.assertEqual((servidor.WHISPER_DEVICE, servidor.WHISPER_COMPUTE), ("cpu", "int8"))

    def test_transcreve_em_portugues_com_vad_filter(self):
        postar(self.porta, b"\x00\x01bytes-do-audio\xff")
        self.assertEqual(len(WhisperFalso.chamadas), 1)
        chamada = WhisperFalso.chamadas[0]
        self.assertEqual(chamada["bytes"], b"\x00\x01bytes-do-audio\xff")
        self.assertEqual(chamada["language"], "pt")
        self.assertIs(chamada["vad_filter"], True)

    def test_segmentos_com_strip_juntados_por_espaco(self):
        status, corpo = postar(self.porta, b"audio")
        self.assertEqual(status, 200)
        # "  olá " + "mundo\n" + "  " -> "olá mundo " (o último segmento só tem espaço) -> strip final
        self.assertEqual(corpo, {"texto": "olá mundo"})
        WhisperFalso.segmentos = ["a", " b ", "c"]
        self.assertEqual(postar(self.porta, b"audio")[1], {"texto": "a b c"})
        WhisperFalso.segmentos = []
        self.assertEqual(postar(self.porta, b"audio")[1], {"texto": ""})

    def test_corpo_vazio_nao_derruba_o_servidor_nem_carrega_o_modelo(self):
        status, corpo = postar(self.porta, b"")
        self.assertEqual((status, corpo), (200, {"texto": ""}))
        self.assertEqual(WhisperFalso.cargas, 0)
        self.assertEqual(postar(self.porta, b"audio")[0], 200)

    def test_falha_do_modelo_vira_500_e_o_servidor_segue(self):
        def explode(self, audio, **kwargs):
            raise RuntimeError("falha sintética")

        original = WhisperFalso.transcribe
        WhisperFalso.transcribe = explode
        try:
            with self.assertLogs("transcritor", level="ERROR"):
                self.assertEqual(postar(self.porta, b"audio")[0], 500)
        finally:
            WhisperFalso.transcribe = original
        self.assertEqual(postar(self.porta, b"audio")[0], 200)

    def test_content_length_negativo_vira_400_sem_ler_o_corpo(self):
        import http.client
        conexao = http.client.HTTPConnection("127.0.0.1", self.porta, timeout=5)
        conexao.putrequest("POST", "/transcrever")
        conexao.putheader("Content-Length", "-1")
        conexao.endheaders()
        conexao.send(b"audio")
        resposta = conexao.getresponse()
        self.assertEqual((resposta.status, json.loads(resposta.read())), (400, {"erro": "Content-Length inválido"}))
        conexao.close()
        self.assertEqual(WhisperFalso.cargas, 0)
        self.assertEqual(postar(self.porta, b"audio")[0], 200)

    def test_saude_e_rota_desconhecida(self):
        with urllib.request.urlopen(f"http://127.0.0.1:{self.porta}/saude", timeout=5) as r:
            self.assertEqual(json.loads(r.read()), {"ok": True})
        self.assertEqual(postar(self.porta, b"x", "/outra")[0], 404)


if __name__ == "__main__":
    unittest.main()
