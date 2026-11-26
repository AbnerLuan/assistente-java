"""QA da F4a (D8, CAF4.13): o equipe.sh com senhas hostis, sem docker nem rede reais (docker FALSO de test_equipe.py).

A senha vem so pela entrada padrao e chega inteira ao EquipeCli (espacos, aspas, cifrao, barra, 200 caracteres, unicode composto e decomposto); nunca vai para argumento,
saida, log nem arquivo. O login (unico argumento) so aceita o formato do banco.
"""
import re
import unicodedata
import unittest

from falsos import Ambiente, TesteComBash, _escrever
from test_equipe import FAKE_DOCKER_EQUIPE, SEGREDO_ENV

CAFE = "Caf\u00e9-Senha-Composta-01"
SENHAS = [CAFE, unicodedata.normalize("NFD", CAFE), "\U0001f510emoji-\U0001f600-01", "  espacos nas pontas  ", "aspas\"duplas'simples`crase`x",
          "$HOME$(id)${X}-fim\\z", "x" * 200, "senha com \\ barra e = igual", "n\u00e3o-ascii-\u4e2d\u6587-0001", "-leading-dash-0001", "--nome"]


class EquipeShHostil(TesteComBash):
    def preparar(self):
        a = Ambiente(falsos=("flock", "git"))
        self.addCleanup(a.limpar)
        _escrever(a.bin / "docker", FAKE_DOCKER_EQUIPE)
        a.instalar_scripts()
        (a.pasta / ".env").write_text(f"JWT_SECRET={SEGREDO_ENV}\nADMIN_PASSWORD={SEGREDO_ENV}\n", encoding="utf-8", newline="\n")
        return a

    def rodar(self, a, *args, stdin=None, **env):
        return a.rodar(a.pasta / "deploy" / "vps" / "equipe.sh", *args, stdin=stdin, env=env)

    def test_senha_hostil_chega_inteira_pela_entrada_padrao_e_nunca_aparece_em_outro_lugar(self):
        for senha in SENHAS:
            with self.subTest(senha=senha[:20]):
                a = self.preparar()
                r = self.rodar(a, "pessoal", "redefinir-senha", "dono", stdin=senha + "\n")
                self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
                recebido = (a.dir / "stdin").read_bytes().replace(b"\r\n", b"\n")
                self.assertEqual(recebido, (senha + "\n").encode("utf-8"), "a senha tem de chegar byte a byte")
                self.assertEqual(r.stdout.strip(), "senha redefinida para dono")
                tudo = r.stdout + r.stderr + "\n".join(a.chamadas())
                if len(senha) >= 10:
                    self.assertNotIn(senha, tudo)
                for arquivo in a.pasta.rglob("*"):
                    if arquivo.is_file() and arquivo.name != ".env" and len(senha) >= 10:
                        self.assertNotIn(senha, arquivo.read_text(encoding="utf-8", errors="replace"), str(arquivo))

    def test_senha_hostil_em_criar_membro_tambem_so_pela_entrada_padrao_e_o_nome_hostil_nao_e_avaliado(self):
        a = self.preparar()
        senha = "$(touch PWNED)`touch PWNED2`;touch PWNED3"
        r = self.rodar(a, "pessoal", "criar-membro", "bia.equipe", "--nome", "$(touch PWNED4); x", stdin=senha + "\n")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual((a.dir / "stdin").read_bytes().replace(b"\r\n", b"\n"), (senha + "\n").encode("utf-8"))
        self.assertNotIn(senha, "\n".join(a.chamadas()))
        achados = [p.name for p in a.pasta.rglob("PWNED*")] + [p.name for p in a.dir.rglob("PWNED*")]
        self.assertEqual(achados, [], "nada foi avaliado pelo shell")

    def test_login_hostil_e_recusado_antes_do_docker(self):
        for login in ["", "ab", "a" * 61, "dono\nx", "dono x", "d\u00f4no", "dono;id", "$(id)", "dono`id`", "dono/../x", "dono\t"]:
            with self.subTest(login=login):
                a = self.preparar()
                r = self.rodar(a, "pessoal", "redefinir-senha", login, stdin="Senha-Boa-Do-Dono-01\n")
                self.assertEqual(r.returncode, 2, r.stdout + r.stderr)
                self.assertEqual([l for l in a.chamadas("docker") if "EquipeCli" in l], [])

    def test_a_cli_que_falha_nao_deixa_a_senha_na_saida_do_script(self):
        a = self.preparar()
        senha = "Senha-Que-Nao-Pode-Vazar-0001"
        r = self.rodar(a, "pessoal", "redefinir-senha", "ninguem", stdin=senha + "\n", FAKE_CLI_SAIDA="1")
        self.assertEqual(r.returncode, 1)
        self.assertNotIn(senha, r.stdout + r.stderr + "\n".join(a.chamadas()))

    def test_o_script_nunca_le_o_env(self):
        fonte = (a_pasta() / "deploy" / "vps" / "equipe.sh").read_text(encoding="utf-8")
        codigo = "\n".join(l for l in fonte.splitlines() if not l.lstrip().startswith("#"))
        self.assertNotRegex(codigo, r"(source|cat|grep|sed|awk|head|tail)\s+[^\n]*\.env")

    # Achado do QA ja corrigido pelo revisor (commit 0345848): sem IFS= o read tira os espacos das pontas da senha digitada e o hash deixa de ser o do texto digitado
    def test_ramo_interativo_preserva_espacos_das_pontas_da_senha(self):
        fonte = (a_pasta() / "deploy" / "vps" / "equipe.sh").read_text(encoding="utf-8")
        linha = next(l for l in fonte.splitlines() if re.search(r"\bread\b.*-s", l) and not l.lstrip().startswith("#"))
        self.assertRegex(linha, r"IFS=\s*read", "sem IFS= o read tira os espacos das pontas")


def a_pasta():
    from pathlib import Path
    return Path(__file__).resolve().parents[2]


if __name__ == "__main__":
    unittest.main()
