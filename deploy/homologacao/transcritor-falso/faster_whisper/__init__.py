"""WhisperModel falso (spec 18e): carregar ocupa HOMOLOG_MB de memoria de verdade (paginas tocadas), para exercitar o limite
de 1536m e a descarga por ociosidade; transcrever devolve o texto roteirizado pelo nome interno do audio (os 4 primeiros
bytes do arquivo sao ignorados; o texto e 'transcricao de <nome>' quando o audio comeca por 'NOME:<nome>\\n')."""
import os


class _Seg:
    def __init__(self, texto):
        self.text = texto


class WhisperModel:
    def __init__(self, modelo, device="cpu", compute_type="int8"):
        mb = int(os.environ.get("HOMOLOG_MB", "1100"))
        self._lastro = bytearray(mb * 1024 * 1024)
        for i in range(0, len(self._lastro), 4096):
            self._lastro[i] = 1

    def transcribe(self, arquivo, language=None, vad_filter=False):
        bruto = arquivo.read()
        nome = bruto.split(b"\n", 1)[0].decode("utf-8", "replace").removeprefix("NOME:").strip() or "audio"
        return [_Seg(" transcricao de " + nome + " ")], None
