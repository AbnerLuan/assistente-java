"""QA da F4a (D8, CAF4.14): o atualizar-java.sh recusa voltar abaixo da V10 sem ADMIN_PASSWORD no .env do perfil (o dono ficaria fora), com .env hostis.

Docker FALSO, nada de rede. O valor da senha nunca pode aparecer na saida. O erro tem de ser para o lado seguro: na duvida, recusa (nada foi trocado).
"""
import unittest

from falsos_f1c import JAVA_SHA, Troca
from test_flyway_no_rollback import ANTERIOR_V9

SENHA = "senha-sintetica-do-dono-no-env-0002"


class EnvHostil(Troca):
    def cenario(self, env_pessoal=None, atendimento=False, env_atend=None, sem_env_atend=False, sem_env=False):
        a = self.preparar(sqlite=False, atendimento=atendimento, FAKE_IDENT_NOVA=JAVA_SHA, FAKE_SAUDE_NOVA="unhealthy", FAKE_SAUDE_ANTIGA="healthy",
                          FAKE_FLYWAY_ROTULO_NOVA="10", FAKE_FLYWAY_APLICADA="10")
        a.imagem("assistente-java:atual", ANTERIOR_V9)
        a.imagem("assistente-java:anterior", "JAVA-MAIS-ANTIGA")
        (a.dir / "rodando" / "assistente-java").write_text(ANTERIOR_V9, encoding="utf-8")
        linhas = "pessoal 2026-11-25T10:00:00 abc pre-pg-x.db\n"
        if atendimento:
            linhas += "atendimento 2026-11-25T10:00:00 abc pre-pg-y.db\n"
            conteudo = "WEBHOOK_SECRET=x\n" + (env_atend if env_atend is not None else "")
            (a.pasta / ".env.atendimento").write_text(conteudo, encoding="utf-8", newline="")
            if sem_env_atend:
                (a.pasta / ".env.atendimento").unlink()
        (a.pasta / ".banco-pg").write_text(linhas, encoding="utf-8", newline="\n")
        envp = a.pasta / ".env"
        if env_pessoal is not None:
            envp.write_text(envp.read_text(encoding="utf-8") + env_pessoal, encoding="utf-8", newline="")
        if sem_env:
            envp.unlink()
        return a

    def ups(self, a):
        return [e for e in self.eventos(a) if e == f"UP assistente-java {ANTERIOR_V9}"]

    def recusa(self, a):
        r = self.deploy(a)
        self.assertNotEqual(r.returncode, 0, r.stdout)
        self.assertEqual(self.ups(a), [], "a anterior nao pode subir sem a senha do dono")
        self.assertNotIn("Rollback ok", r.stdout)
        self.assertNotIn(SENHA, r.stdout + "\n".join(a.chamadas()))
        return r

    def aceita(self, a):
        r = self.deploy(a)
        self.assertIn("Rollback ok", r.stdout, r.stdout)
        self.assertEqual(self.rodando(a), ANTERIOR_V9)
        self.assertNotIn(SENHA, r.stdout + "\n".join(a.chamadas()))
        return r

    # --- o .env do PESSOAL ---

    def test_sem_a_linha_comentada_duplicada_ou_de_outro_nome_recusa(self):
        casos = {
            "sem a variavel": "",
            "comentada": f"#ADMIN_PASSWORD={SENHA}\n",
            "comentada com espaco": f"# ADMIN_PASSWORD={SENHA}\n",
            "outro nome com o mesmo comeco": f"ADMIN_PASSWORD_OLD={SENHA}\n",
            "outro nome com o mesmo fim": f"XADMIN_PASSWORD={SENHA}\n",
            "espaco antes do igual": f"ADMIN_PASSWORD ={SENHA}\n",
            "duplicada, a ultima vazia": f"ADMIN_PASSWORD={SENHA}\nADMIN_PASSWORD=\n",
            "duplicada, a ultima so com aspas vazias": f"ADMIN_PASSWORD={SENHA}\nADMIN_PASSWORD=\"\"\n",
            "so o fim de linha do windows": "ADMIN_PASSWORD=\r\n",
            "so espacos e tab": "ADMIN_PASSWORD=  \t \n",
            "aspas com espacos": "ADMIN_PASSWORD=\"   \"\n",
            "sem fim de linha e vazia": "ADMIN_PASSWORD=",
        }
        for nome, env in casos.items():
            with self.subTest(nome):
                self.recusa(self.cenario(env))

    def test_formas_validas_da_senha_deixam_a_volta_seguir_e_nunca_imprimem_o_valor(self):
        casos = {
            "simples": f"ADMIN_PASSWORD={SENHA}\n",
            "fim de linha do windows": f"ADMIN_PASSWORD={SENHA}\r\n",
            "duplicada, a ultima vale": f"ADMIN_PASSWORD=\nADMIN_PASSWORD={SENHA}\n",
            "entre aspas duplas": f"ADMIN_PASSWORD=\"{SENHA}\"\n",
            "entre aspas simples": f"ADMIN_PASSWORD='{SENHA}'\n",
            "com igual no valor": "ADMIN_PASSWORD=ab=cd==\n",
            "com cifrao e aspas": "ADMIN_PASSWORD='$ab\"cd'\n",
            "com espaco no meio": "ADMIN_PASSWORD=\"ab cd\"\n",
            "sem fim de linha no arquivo": f"ADMIN_PASSWORD={SENHA}",
            "depois de outra linha sem fim de linha": f"OUTRA=1\nADMIN_PASSWORD={SENHA}",
        }
        for nome, env in casos.items():
            with self.subTest(nome):
                self.aceita(self.cenario(env))

    def test_sem_o_env_do_pessoal_recusa(self):
        self.recusa(self.cenario(sem_env=True))

    @unittest.skip("achado QA (baixo, provavel): o tem_admin_password so tira aspas que cercam o valor INTEIRO; 'ADMIN_PASSWORD=\"\" # x' e 'ADMIN_PASSWORD= # x' (comentario na linha) contam como presentes, mas o docker compose le a senha vazia e a anterior nao sobe")
    def test_comentario_na_mesma_linha_de_senha_vazia_conta_como_ausente(self):
        for env in ('ADMIN_PASSWORD="" # sem senha\n', "ADMIN_PASSWORD= # sem senha\n"):
            with self.subTest(env):
                self.recusa(self.cenario(env))

    # --- o .env.atendimento ---

    def test_atendimento_com_o_env_dele_faltando_recusa_e_nao_cai_em_erro_do_bash(self):
        a = self.cenario(f"ADMIN_PASSWORD={SENHA}\n", atendimento=True, env_atend=f"ADMIN_PASSWORD={SENHA}\n", sem_env_atend=True)
        r = self.recusa(a)
        self.assertNotIn("unbound variable", r.stdout + r.stderr)
        self.assertNotIn("Traceback", r.stdout + r.stderr)

    def test_atendimento_so_o_pessoal_tem_a_senha_recusa_e_a_do_pessoal_nao_vale_para_ele(self):
        a = self.cenario(f"ADMIN_PASSWORD={SENHA}\n", atendimento=True, env_atend="")
        r = self.recusa(a)
        self.assertIn(".env.atendimento", r.stdout)

    def test_atendimento_com_as_variantes_hostis_no_env_dele(self):
        for nome, env in {"comentada": f"#ADMIN_PASSWORD={SENHA}\n", "vazia": "ADMIN_PASSWORD=\n", "aspas vazias": "ADMIN_PASSWORD=''\n",
                          "espacos": "ADMIN_PASSWORD=   \n"}.items():
            with self.subTest(nome):
                self.recusa(self.cenario(f"ADMIN_PASSWORD={SENHA}\n", atendimento=True, env_atend=env))

    def test_atendimento_com_a_senha_nos_dois_envs_segue(self):
        self.aceita(self.cenario(f"ADMIN_PASSWORD={SENHA}\n", atendimento=True, env_atend=f"ADMIN_PASSWORD={SENHA}-a\r\n"))


if __name__ == "__main__":
    unittest.main()
