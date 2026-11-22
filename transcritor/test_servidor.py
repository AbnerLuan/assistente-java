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
            # spec 18c, D8: o /saude diz se o modelo esta carregado, sem mudar o status
            self.assertEqual(json.loads(r.read()), {"ok": True, "carregado": False})
        self.assertEqual(postar(self.porta, b"x", "/outra")[0], 404)


class Relogio:
    """Relogio injetavel (segundos): servidor.relogio = Relogio()."""

    def __init__(self, t=1000.0):
        self.t = t

    def __call__(self):
        return self.t

    def avancar(self, s):
        self.t += s


def saude(porta):
    with urllib.request.urlopen(f"http://127.0.0.1:{porta}/saude", timeout=5) as r:
        return r.status, json.loads(r.read())


class TestesDeOciosidade(unittest.TestCase):
    """Spec 18c, CA18.25 (D8): descarga do modelo por ociosidade, com modelo falso e relogio injetavel.

    Interface exigida do servidor.py: `relogio` (callable em segundos, padrao time.monotonic, lido a cada uso),
    `WHISPER_OCIOSO_S` (int do ambiente, padrao 600, lido a cada uso; 0 desliga), `descarregar_se_ocioso()` (o que o laco
    de fundo chama: solta o modelo se passou WHISPER_OCIOSO_S sem pedido, sob o mesmo lock da carga, com `gc.collect()`
    via o modulo `gc` do proprio servidor) e `/saude` com `{"ok": true, "carregado": <bool>}`. So os pedidos a
    /transcrever (com audio) contam como atividade: o /saude do healthcheck nao pode manter o modelo na memoria.
    """

    def setUp(self):
        instalar_falso()
        self.relogio = Relogio()
        self._relogio_antigo = getattr(servidor, "relogio", None)
        self._ocioso_antigo = getattr(servidor, "WHISPER_OCIOSO_S", None)
        servidor.relogio = self.relogio
        servidor.WHISPER_OCIOSO_S = 60
        self.servidor = servidor.criar_servidor("127.0.0.1", 0)
        self.porta = self.servidor.server_address[1]
        threading.Thread(target=self.servidor.serve_forever, daemon=True).start()

    def tearDown(self):
        self.servidor.shutdown()
        self.servidor.server_close()
        sys.modules.pop("faster_whisper", None)
        if self._relogio_antigo is not None:
            servidor.relogio = self._relogio_antigo
        if self._ocioso_antigo is not None:
            servidor.WHISPER_OCIOSO_S = self._ocioso_antigo

    def test_CA18_25_1_depois_do_prazo_o_modelo_e_solto_e_saude_diz_carregado_false(self):
        self.assertEqual(saude(self.porta), (200, {"ok": True, "carregado": False}))
        self.assertEqual(postar(self.porta, b"audio")[0], 200)
        self.assertEqual(saude(self.porta), (200, {"ok": True, "carregado": True}))
        self.relogio.avancar(61)
        servidor.descarregar_se_ocioso()
        self.assertEqual(saude(self.porta), (200, {"ok": True, "carregado": False}))
        self.assertIsNone(servidor._modelo)

    def test_CA18_25_2_antes_do_prazo_o_modelo_fica(self):
        postar(self.porta, b"audio")
        self.relogio.avancar(59)
        servidor.descarregar_se_ocioso()
        self.assertEqual(saude(self.porta), (200, {"ok": True, "carregado": True}))

    def test_CA18_25_3_cada_pedido_renova_o_prazo(self):
        postar(self.porta, b"audio")
        self.relogio.avancar(50)
        postar(self.porta, b"audio")
        self.relogio.avancar(50)  # 50 s desde o ultimo pedido, 100 s desde o primeiro
        servidor.descarregar_se_ocioso()
        self.assertTrue(saude(self.porta)[1]["carregado"])
        self.relogio.avancar(11)
        servidor.descarregar_se_ocioso()
        self.assertFalse(saude(self.porta)[1]["carregado"])

    def test_CA18_25_4_o_proximo_pedido_recarrega_e_transcreve(self):
        postar(self.porta, b"audio")
        self.assertEqual(WhisperFalso.cargas, 1)
        self.relogio.avancar(120)
        servidor.descarregar_se_ocioso()
        status, corpo = postar(self.porta, b"audio-2")
        self.assertEqual((status, corpo), (200, {"texto": "olá mundo"}))
        self.assertEqual(WhisperFalso.cargas, 2)
        self.assertTrue(saude(self.porta)[1]["carregado"])

    def test_CA18_25_5_ocioso_zero_nunca_descarrega(self):
        servidor.WHISPER_OCIOSO_S = 0
        postar(self.porta, b"audio")
        self.relogio.avancar(10 ** 9)
        servidor.descarregar_se_ocioso()
        self.assertTrue(saude(self.porta)[1]["carregado"])
        self.assertEqual(WhisperFalso.cargas, 1)

    def test_CA18_25_6_pedido_durante_a_descarga_espera_e_nao_falha(self):
        postar(self.porta, b"audio")
        self.relogio.avancar(120)
        dentro, liberar = threading.Event(), threading.Event()
        coleta_original = servidor.gc.collect

        def coleta_lenta(*a, **k):
            dentro.set()
            liberar.wait(5)
            return coleta_original(*a, **k)

        servidor.gc.collect = coleta_lenta
        self.addCleanup(setattr, servidor.gc, "collect", coleta_original)
        descarga = threading.Thread(target=servidor.descarregar_se_ocioso)
        descarga.start()
        self.assertTrue(dentro.wait(5), "a descarga deve chamar gc.collect() (D8)")
        resultado = []
        pedido = threading.Thread(target=lambda: resultado.append(postar(self.porta, b"audio-3")))
        pedido.start()
        time.sleep(0.2)
        liberar.set()
        descarga.join(5)
        pedido.join(10)
        self.assertEqual(resultado, [(200, {"texto": "olá mundo"})])
        self.assertTrue(saude(self.porta)[1]["carregado"])

    def test_CA18_25_7_cargas_e_descargas_concorrentes_nunca_corrompem(self):
        resultados = []

        def pedir():
            resultados.append(postar(self.porta, b"audio"))

        def descarregar():
            for _ in range(20):
                self.relogio.avancar(100)
                servidor.descarregar_se_ocioso()

        threads = [threading.Thread(target=pedir) for _ in range(6)] + [threading.Thread(target=descarregar)]
        for t in threads:
            t.start()
        for t in threads:
            t.join(20)
        self.assertEqual([r[0] for r in resultados], [200] * 6)
        self.assertTrue(all(r[1] == {"texto": "olá mundo"} for r in resultados))

    def test_CA18_25_8_saude_nao_conta_como_atividade(self):
        postar(self.porta, b"audio")
        self.relogio.avancar(40)
        saude(self.porta)
        self.relogio.avancar(21)  # 61 s desde o pedido; o /saude no meio nao renova
        servidor.descarregar_se_ocioso()
        self.assertFalse(saude(self.porta)[1]["carregado"])

    def test_CA18_25_9_corpo_vazio_nao_carrega_nem_renova(self):
        self.assertEqual(postar(self.porta, b"")[0], 200)
        self.assertEqual(WhisperFalso.cargas, 0)
        servidor.descarregar_se_ocioso()  # nada carregado: nao falha
        self.assertFalse(saude(self.porta)[1]["carregado"])

    def test_CA18_25_14_padrao_do_ambiente_e_600_e_ler_o_env(self):
        import importlib
        import os
        antigo = os.environ.pop("WHISPER_OCIOSO_S", None)
        try:
            importlib.reload(servidor)
            self.assertEqual(servidor.WHISPER_OCIOSO_S, 600)
            os.environ["WHISPER_OCIOSO_S"] = "90"
            importlib.reload(servidor)
            self.assertEqual(servidor.WHISPER_OCIOSO_S, 90)
        finally:
            os.environ.pop("WHISPER_OCIOSO_S", None)
            if antigo is not None:
                os.environ["WHISPER_OCIOSO_S"] = antigo
            importlib.reload(servidor)


if __name__ == "__main__":
    unittest.main()
