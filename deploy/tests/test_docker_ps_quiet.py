"""Regressao achada pela homologacao da 19b (restaurar.sh): `docker ps -q --format ...` imprime so os IDs (o -q vence o --format), entao
o laco que le o projeto compose de cada container comparava um ID com "assistente-java" e recusava sempre que o proprio servico estava
de pe. Nenhum script da VPS pode misturar as duas opcoes."""
import re
import unittest
from pathlib import Path

VPS = Path(__file__).resolve().parents[2] / "deploy" / "vps"


class DockerPsQuieto(unittest.TestCase):
    def test_nenhum_docker_ps_mistura_q_com_format(self):
        ruins = []
        for arq in sorted(VPS.glob("*.sh")):
            for n, linha in enumerate(arq.read_text(encoding="utf-8").splitlines(), 1):
                if linha.lstrip().startswith("#"):
                    continue
                if re.search(r"\bdocker ps\b", linha) and re.search(r"\s-[a-z]*q\b|--quiet", linha) and "--format" in linha:
                    ruins.append(f"{arq.name}:{n}: {linha.strip()}")
        self.assertEqual(ruins, [])


if __name__ == "__main__":
    unittest.main()
