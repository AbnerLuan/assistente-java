"""Spec F4a (D8, CAF4.13): o equipe.sh recupera o dono (redefinir a senha, reativar, criar membro) pelo EquipeCli da imagem atual, com docker FALSO (nada de rede, ssh nem VPS).

A senha vem so pela entrada padrao: nunca em argumento do docker, na saida, no log nem em arquivo. O .env nunca e lido nem impresso.
"""
import unittest

from falsos import Ambiente, TesteComBash, _escrever

SENHA = "Senha-Nova-Sintetica-2026"
SEGREDO_ENV = "segredo-sintetico-do-env-nao-pode-vazar"
CLASSE = "br.com.confirmia.assistente.base.equipe.EquipeCli"

FAKE_DOCKER_EQUIPE = r'''#!/usr/bin/env bash
echo "docker $*" >> "$FAKE_LOG"
case "$1" in
  image)
    if [[ "$2" == inspect ]]; then
      if [[ "$*" == *br.com.confirmia.flyway* ]]; then echo "${FAKE_FLYWAY_ROTULO-10}"; fi
      [[ -z "${FAKE_SEM_IMAGEM:-}" ]] || exit 1
    fi
    exit 0 ;;
  compose)
    if [[ "$*" == *EquipeCli* ]]; then
      # o EquipeCli de mentira: guarda o que veio pela entrada padrao (so para o teste conferir) e imprime o que o de verdade imprime
      if [[ ! -t 0 ]]; then cat > "$FAKE_DIR/stdin"; fi
      args=("$@"); n=${#args[@]}
      for ((i = 0; i < n; i++)); do [[ ${args[i]} == org.springframework.boot.loader.launch.PropertiesLauncher ]] && base=$i; done
      cmd=${args[base+1]}; login=${args[base+2]}
      case $cmd in
        redefinir-senha) echo "senha redefinida para $login" ;;
        reativar) echo "membro $login reativado" ;;
        criar-membro) echo "membro $login criado (troca a senha no primeiro acesso)" ;;
      esac
      exit "${FAKE_CLI_SAIDA:-0}"
    fi
    exit 0 ;;
esac
exit 0
'''


class Equipe(TesteComBash):
    def preparar(self):
        a = Ambiente(falsos=("flock", "git"))
        self.addCleanup(a.limpar)
        _escrever(a.bin / "docker", FAKE_DOCKER_EQUIPE)
        a.instalar_scripts()
        (a.pasta / ".env").write_text(f"JWT_SECRET={SEGREDO_ENV}\nADMIN_PASSWORD={SEGREDO_ENV}\nPG_PESSOAL_DONO_SENHA={SEGREDO_ENV}\n", encoding="utf-8", newline="\n")
        return a

    def rodar(self, a, *args, stdin=None, **env):
        return a.rodar(a.pasta / "deploy" / "vps" / "equipe.sh", *args, stdin=stdin, env=env)

    def saida(self, r):
        return r.stdout + r.stderr

    def tudo(self, a, r):
        return self.saida(r) + "\n".join(a.chamadas()) + "\n" + (a.dir / "stdin").read_text(encoding="utf-8") if (a.dir / "stdin").exists() else self.saida(r) + "\n".join(a.chamadas())

    def chamada_do_cli(self, a):
        achadas = [l for l in a.chamadas("docker") if "EquipeCli" in l]
        self.assertEqual(len(achadas), 1, achadas)
        return achadas[0]

    def test_redefinir_senha_passa_a_senha_so_pela_entrada_padrao(self):
        a = self.preparar()
        r = self.rodar(a, "pessoal", "redefinir-senha", "dono", stdin=SENHA + "\n")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(r.stdout.strip(), "senha redefinida para dono")
        chamada = self.chamada_do_cli(a)
        self.assertIn(f"run --rm --no-deps -T --entrypoint java assistente-java -cp /app/assistente.jar -Dloader.main={CLASSE} "
                      "org.springframework.boot.loader.launch.PropertiesLauncher redefinir-senha dono", chamada)
        self.assertNotIn("--profile", chamada, "o PESSOAL nao precisa do profile do atendimento")
        self.assertEqual((a.dir / "stdin").read_text(encoding="utf-8"), SENHA + "\n")
        # a senha nunca vai para argumento, log, saida nem arquivo do projeto; o .env nunca e lido nem impresso
        tudo = self.saida(r) + "\n".join(a.chamadas())
        self.assertNotIn(SENHA, tudo)
        self.assertNotIn(SEGREDO_ENV, tudo)
        for arquivo in a.pasta.rglob("*"):
            if arquivo.is_file() and arquivo.name != ".env":
                self.assertNotIn(SENHA, arquivo.read_text(encoding="utf-8", errors="replace"), str(arquivo))

    def test_atendimento_usa_o_servico_e_o_profile_dele(self):
        a = self.preparar()
        r = self.rodar(a, "atendimento", "redefinir-senha", "dono", stdin=SENHA + "\n")
        self.assertEqual(r.returncode, 0, self.saida(r))
        chamada = self.chamada_do_cli(a)
        self.assertIn("--profile atendimento-java", chamada)
        self.assertIn("--entrypoint java assistente-java-atendimento -cp", chamada)

    def test_reativar_nao_pede_nem_le_senha(self):
        a = self.preparar()
        r = self.rodar(a, "pessoal", "reativar", "dono", stdin="")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertEqual(r.stdout.strip(), "membro dono reativado")
        self.assertIn("PropertiesLauncher reativar dono", self.chamada_do_cli(a))

    def test_criar_membro_com_nome(self):
        a = self.preparar()
        r = self.rodar(a, "pessoal", "criar-membro", "bia.equipe", "--nome", "Bia da Equipe", stdin="Provisoria-Boa-2026\n")
        self.assertEqual(r.returncode, 0, self.saida(r))
        self.assertIn("PropertiesLauncher criar-membro bia.equipe --nome Bia da Equipe", self.chamada_do_cli(a))
        self.assertNotIn("Provisoria-Boa-2026", "\n".join(a.chamadas()))

    def test_a_saida_do_cli_e_o_codigo_dele_chegam_a_quem_chamou(self):
        a = self.preparar()
        r = self.rodar(a, "pessoal", "redefinir-senha", "dono", stdin=SENHA + "\n", FAKE_CLI_SAIDA="1")
        self.assertEqual(r.returncode, 1)

    def test_uso_incorreto_da_2_e_nunca_chama_o_docker_com_o_cli(self):
        casos = [(), ("pessoal",), ("pessoal", "redefinir-senha"), ("outro", "redefinir-senha", "dono"), ("pessoal", "apagar", "dono"),
                 ("pessoal", "redefinir-senha", "dono", SENHA),  # a senha como argumento: recusada, nunca repassada
                 ("pessoal", "reativar", "dono", "extra"), ("pessoal", "criar-membro", "bia.equipe", "--nome"),
                 ("pessoal", "criar-membro", "bia.equipe", "--senha", SENHA), ("pessoal", "redefinir-senha", "ab"),
                 ("pessoal", "redefinir-senha", "dono;rm -rf"), ("pessoal", "redefinir-senha", "$(id)"), ("pessoal", "redefinir-senha", "x" * 61)]
        for args in casos:
            with self.subTest(args=args):
                a = self.preparar()
                r = self.rodar(a, *args, stdin=SENHA + "\n")
                self.assertEqual(r.returncode, 2, self.saida(r))
                self.assertEqual([l for l in a.chamadas("docker") if "EquipeCli" in l], [])
                self.assertNotIn(SENHA, "\n".join(a.chamadas()))

    def test_imagem_anterior_a_camada_da_equipe_recusa(self):
        a = self.preparar()
        r = self.rodar(a, "pessoal", "redefinir-senha", "dono", stdin=SENHA + "\n", FAKE_FLYWAY_ROTULO="9")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("anterior à camada da equipe", self.saida(r))
        self.assertEqual([l for l in a.chamadas("docker") if "EquipeCli" in l], [])

    def test_sem_a_imagem_atual_recusa(self):
        a = self.preparar()
        r = self.rodar(a, "pessoal", "reativar", "dono", FAKE_SEM_IMAGEM="1")
        self.assertEqual(r.returncode, 1, self.saida(r))
        self.assertIn("imagem", self.saida(r))


if __name__ == "__main__":
    unittest.main()
