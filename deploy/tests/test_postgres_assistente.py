"""Spec F1a, CAF1a.9: postgres-assistente.sh cria os bancos e os usuarios do Assistente no Postgres, sem servidor.

docker e psql FALSOS: o docker falso guarda os usuarios e bancos "existentes" em arquivos (FAKE_DIR/pg_roles, pg_dbs), responde as
consultas e le o SQL do stdin. Nada de rede, de servidor nem de .env real; as senhas dos testes sao sinteticas.
"""
import os
import re
import shutil
import unittest

from falsos import Ambiente, TesteComBash, _escrever, jobs_do_workflow, ler, WORKFLOW

SENHAS = {
    "PG_PESSOAL_DONO_SENHA": "sinteticapessoaldonoaaaa1111",
    "PG_PESSOAL_APP_SENHA": "sinteticapessoalappbbbb2222",
    "PG_ATENDIMENTO_DONO_SENHA": "sinteticaatenddonocccc3333",
    "PG_ATENDIMENTO_APP_SENHA": "sinteticaatendappdddd4444",
}

FAKE_DOCKER_PG = r'''#!/usr/bin/env bash
# docker falso so para `compose ... exec -T postgres psql ...`: estado em $FAKE_DIR/pg_roles e pg_dbs
echo "docker $*" >> "$FAKE_LOG"
[[ "$*" == *" exec "* && "$*" == *" psql "* ]] || exit 0
[[ -z "${FAKE_PG_FORA:-}" ]] || { echo "Error response from daemon: container postgres is not running" >&2; exit 1; }
touch "$FAKE_DIR/pg_roles" "$FAKE_DIR/pg_dbs"
consulta=""; arquivo=""; prev=""; banco="postgres"
for a in "$@"; do
  [[ $prev == -c ]] && consulta="$a"
  [[ $prev == -f ]] && arquivo="$a"
  [[ $prev == -d ]] && banco="$a"
  prev="$a"
done
if [[ -n $consulta ]]; then
  if [[ $consulta == "SELECT 1" ]]; then echo 1
  elif [[ $consulta == *rolcanlogin* && -n "${FAKE_RESOLVEDOR_RUIM:-}" ]]; then :
  elif [[ $consulta == *pg_auth_members* && $consulta =~ r\.rolname\ =\ \'([a-z_]+)\'\ AND\ u\.rolname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}:${BASH_REMATCH[2]}" "$FAKE_DIR/pg_membros" 2>/dev/null && echo 1
  elif [[ $consulta =~ rolname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}" "$FAKE_DIR/pg_roles" && echo 1
  elif [[ $consulta =~ extname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}" "$FAKE_DIR/pg_ext_$banco" 2>/dev/null && echo 1
  elif [[ $consulta == *datcollate* && $consulta =~ datname\ =\ \'([a-z_]+)\' ]]; then cat "$FAKE_DIR/pg_collate_${BASH_REMATCH[1]}" 2>/dev/null || echo C
  elif [[ $consulta =~ datname\ =\ \'([a-z_]+)\' ]]; then grep -qx "${BASH_REMATCH[1]}" "$FAKE_DIR/pg_dbs" && echo 1
  fi
  exit 0
fi
if [[ $arquivo == - ]]; then
  sql=$(cat)
  printf '%s\n---\n' "$sql" >> "$FAKE_DIR/sql.log"
  if [[ -n "${FAKE_PSQL_FALHA:-}" ]]; then
    # um psql de verdade cita o comando (com a senha) no erro
    echo "ERROR:  syntax error at or near \"x\"" >&2; echo "LINE 1: $sql" >&2; exit 1
  fi
  while IFS= read -r linha; do
    if [[ $linha =~ ^CREATE\ ROLE\ ([a-z_]+)\  ]]; then echo "${BASH_REMATCH[1]}" >> "$FAKE_DIR/pg_roles"; fi
if [[ $linha =~ ^GRANT\ ([a-z_]+)\ TO\ ([a-z_]+)\; ]]; then echo "${BASH_REMATCH[1]}:${BASH_REMATCH[2]}" >> "$FAKE_DIR/pg_membros"; fi
    if [[ $linha =~ ^CREATE\ EXTENSION\ IF\ NOT\ EXISTS\ ([a-z_]+) ]]; then echo "${BASH_REMATCH[1]}" >> "$FAKE_DIR/pg_ext_$banco"; fi
    if [[ $linha =~ ^CREATE\ DATABASE\ ([a-z_]+)\  ]]; then
      nome="${BASH_REMATCH[1]}"; echo "$nome" >> "$FAKE_DIR/pg_dbs"
      if [[ $linha =~ LC_COLLATE\ \'([A-Za-z_.0-9-]+)\' ]]; then echo "${BASH_REMATCH[1]}" > "$FAKE_DIR/pg_collate_$nome"; else echo en_US.utf8 > "$FAKE_DIR/pg_collate_$nome"; fi
    fi
  done <<< "$sql"
fi
exit 0
'''


def env_com(senhas):
    linhas = ["JWT_SECRET=nao-e-segredo-so-teste", "POSTGRES_PASSWORD=outra-senha-sintetica-0000"]
    linhas += [f"{k}={v}" for k, v in senhas.items()]
    return "\n".join(linhas) + "\n"


class Base(TesteComBash):
    def preparar(self, senhas=None, env=None):
        a = Ambiente(falsos=())
        self.addCleanup(a.limpar)
        _escrever(a.bin / "docker", FAKE_DOCKER_PG)
        _escrever(a.bin / "flock", "#!/usr/bin/env bash\nexit 0\n")
        a.instalar_scripts()
        texto = env if env is not None else env_com(SENHAS if senhas is None else senhas)
        (a.pasta / ".env").write_text(texto, encoding="utf-8", newline="\n")
        return a

    def rodar(self, a, **env):
        return a.rodar(a.pasta / "deploy" / "vps" / "postgres-assistente.sh", env=env)

    def estado(self, a):
        def arq(nome):
            f = a.dir / nome
            return f.read_text(encoding="utf-8").split() if f.exists() else []
        return arq("pg_roles"), arq("pg_dbs")

    def sql(self, a):
        f = a.dir / "sql.log"
        return f.read_text(encoding="utf-8") if f.exists() else ""

    def sem_senha(self, texto, senhas=SENHAS):
        for nome, valor in senhas.items():
            self.assertNotIn(valor, texto, f"a senha de {nome} apareceu")


class CAF1a_9_CriaOQueFalta(Base):
    def test_cria_os_quatro_usuarios_e_os_dois_bancos(self):
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        usuarios, bancos = self.estado(a)
        self.assertCountEqual(usuarios, ["assistente_pessoal_dono", "assistente_pessoal_app", "assistente_atendimento_dono",
                                         "assistente_atendimento_app", "assistente_resolvedor"])
        self.assertCountEqual(bancos, ["assistente_pessoal", "assistente_atendimento"])
        sql = self.sql(a)
        # o dono e dono do banco; ninguem e superusuario nem passa por cima de RLS
        self.assertRegex(sql, r"CREATE DATABASE assistente_pessoal OWNER assistente_pessoal_dono ENCODING 'UTF8' LC_COLLATE 'C' TEMPLATE template0")
        self.assertRegex(sql, r"CREATE DATABASE assistente_atendimento OWNER assistente_atendimento_dono ")
        self.assertEqual(len(re.findall(r"CREATE ROLE \w+ LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD '", sql)), 4)
        # so o dono e a aplicacao conectam em cada banco
        self.assertIn("REVOKE ALL ON DATABASE assistente_pessoal FROM PUBLIC", sql)
        self.assertIn("GRANT CONNECT ON DATABASE assistente_pessoal TO assistente_pessoal_dono, assistente_pessoal_app", sql)
        self.assertIn("GRANT CONNECT ON DATABASE assistente_atendimento TO assistente_atendimento_dono, assistente_atendimento_app", sql)

    def test_cada_usuario_recebe_a_senha_da_sua_variavel(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        sql = self.sql(a)
        for papel, variavel in (("assistente_pessoal_dono", "PG_PESSOAL_DONO_SENHA"), ("assistente_pessoal_app", "PG_PESSOAL_APP_SENHA"),
                                ("assistente_atendimento_dono", "PG_ATENDIMENTO_DONO_SENHA"),
                                ("assistente_atendimento_app", "PG_ATENDIMENTO_APP_SENHA")):
            self.assertIn(f"CREATE ROLE {papel} LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS PASSWORD '{SENHAS[variavel]}';", sql)
        # nao toca no banco nem no usuario da Evolution
        self.assertNotRegex(sql, r"evolution")

    def test_o_servidor_nao_loga_o_comando_com_a_senha_se_o_create_falhar(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertIn("SET log_min_error_statement = 'panic';", self.sql(a))
        self.assertIn("SET log_statement = 'none';", self.sql(a))

    def test_a_senha_nunca_vai_para_a_saida_nem_para_os_argumentos_do_docker(self):
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.sem_senha(r.stdout + r.stderr)
        self.sem_senha("\n".join(a.chamadas()))
        # nem a do POSTGRES_PASSWORD da Evolution, que o script nem le
        self.assertNotIn("outra-senha-sintetica-0000", r.stdout + r.stderr + "\n".join(a.chamadas()))

    def test_valor_do_env_entre_aspas_vale_sem_elas(self):
        env = env_com({k: f'"{v}"' if i % 2 else f"'{v}'" for i, (k, v) in enumerate(SENHAS.items())})
        a = self.preparar(env=env)
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertIn(f"PASSWORD '{SENHAS['PG_PESSOAL_DONO_SENHA']}';", self.sql(a))
        self.assertIn(f"PASSWORD '{SENHAS['PG_PESSOAL_APP_SENHA']}';", self.sql(a))

    def test_crlf_no_env_nao_entra_na_senha(self):
        a = self.preparar(env=env_com(SENHAS).replace("\n", "\r\n"))
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertIn(f"PASSWORD '{SENHAS['PG_ATENDIMENTO_APP_SENHA']}';", self.sql(a))


class CAF1c_Collate(Base):
    """Achado do revisor da F1c: o banco nasce em LC_COLLATE 'C' (a ordenacao do SQLite, que o Java assume); um banco que ja existe em outra e recusado."""

    def test_o_banco_nasce_com_collate_c(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        sql = self.sql(a)
        self.assertEqual(len(re.findall(r"ENCODING 'UTF8' LC_COLLATE 'C' TEMPLATE template0", sql)), 2, sql)
        self.assertNotIn("LC_CTYPE", sql)

    def test_banco_existente_em_outro_collate_e_recusado_antes_de_criar_qualquer_coisa(self):
        a = self.preparar()
        (a.dir / "pg_dbs").write_text("assistente_atendimento\n", encoding="utf-8")
        (a.dir / "pg_collate_assistente_atendimento").write_text("en_US.utf8\n", encoding="utf-8")
        r = self.rodar(a)
        saida = r.stdout + r.stderr
        self.assertEqual(r.returncode, 1, saida)
        self.assertIn("assistente_atendimento", saida)
        self.assertIn("en_US.utf8", saida)
        self.assertEqual(self.sql(a), "", "nao criou nada antes de recusar")

    def test_banco_existente_em_c_segue_como_esta(self):
        a = self.preparar()
        (a.dir / "pg_dbs").write_text("assistente_pessoal\n", encoding="utf-8")
        (a.dir / "pg_collate_assistente_pessoal").write_text("C\n", encoding="utf-8")
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertNotIn("CREATE DATABASE assistente_pessoal ", self.sql(a))


class CAF1c_SenhaSoAlfanumerica(Base):
    """Achado do revisor da F1c: as senhas PG_* so com letras e digitos (a URL do JDBC e o SQL nao precisam de escape); recusa antes de criar roles."""

    def test_senha_com_caractere_fora_de_letras_e_digitos_e_recusada_antes_de_criar(self):
        for ruim in ("sintetica-com-hifen-1234567", "sintetica com espaco 12345", "sintetica'aspa'1234567890", "sintetica@arroba1234567",
                     "sintetica%2Fpercent12345"):
            with self.subTest(ruim):
                a = self.preparar(dict(SENHAS, PG_ATENDIMENTO_APP_SENHA=ruim))
                r = self.rodar(a)
                saida = r.stdout + r.stderr
                self.assertEqual(r.returncode, 1, saida)
                self.assertIn("PG_ATENDIMENTO_APP_SENHA", saida)
                self.assertIn("letras e dígitos", saida)
                self.assertEqual(self.sql(a), "")
                self.assertEqual([l for l in a.chamadas() if " psql " in l], [])
                self.assertNotIn(ruim, saida)

    def test_senha_so_com_letras_e_digitos_vale(self):
        a = self.preparar({k: "A1b2C3d4" * 4 for k in SENHAS})
        self.assertEqual(self.rodar(a).returncode, 0)


class CAF1a_9_Idempotente(Base):
    def test_a_segunda_vez_nao_cria_nem_muda_nada(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        estado = self.estado(a)
        sql_antes = self.sql(a)
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertEqual(self.estado(a), estado)
        self.assertEqual(self.sql(a), sql_antes, "a segunda vez nao mandou SQL nenhum")
        # 2 usuários, o banco e a extensão de cada instalação (8), o papel resolvedor e a entrada de cada dono nele (F2b: 3)
        self.assertEqual(r.stdout.count("já existe"), 11)
        self.assertNotIn("criado:", r.stdout)
        self.sem_senha(r.stdout + r.stderr)

    def test_com_parte_do_que_existe_cria_so_o_que_falta(self):
        a = self.preparar()
        (a.dir / "pg_roles").write_text("assistente_pessoal_dono\nassistente_pessoal_app\nassistente_resolvedor\n", encoding="utf-8")
        (a.dir / "pg_membros").write_text("assistente_resolvedor:assistente_pessoal_dono\n", encoding="utf-8")
        (a.dir / "pg_dbs").write_text("assistente_pessoal\n", encoding="utf-8")
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sql = self.sql(a)
        self.assertNotIn("assistente_pessoal", sql)
        self.assertIn("CREATE ROLE assistente_atendimento_dono ", sql)
        self.assertIn("GRANT assistente_resolvedor TO assistente_atendimento_dono;", sql)
        self.assertIn("CREATE DATABASE assistente_atendimento ", sql)
        self.assertEqual(len(re.findall(r"CREATE ROLE", sql)), 2)
        self.assertEqual(len(re.findall(r"CREATE DATABASE", sql)), 1)
        # as senhas do que ja existia nem foram lidas para o SQL
        self.sem_senha(sql, {k: v for k, v in SENHAS.items() if "PESSOAL" in k})


class CAF1a_9_SemSenhaParaAntesDeCriar(Base):
    def verificar(self, senhas, variavel_citada, motivo):
        a = self.preparar(senhas)
        r = self.rodar(a)
        saida = r.stdout + r.stderr
        self.assertEqual(r.returncode, 1, saida)
        self.assertIn(variavel_citada, saida)
        self.assertIn(motivo, saida)
        # antes de criar qualquer coisa: nem consulta ao servidor, nem SQL
        self.assertEqual(self.sql(a), "")
        self.assertEqual(self.estado(a), ([], []))
        self.assertEqual([l for l in a.chamadas() if " psql " in l], [], "nem falou com o Postgres")
        self.sem_senha(saida)

    def test_cada_uma_das_quatro_ausente(self):
        for variavel in SENHAS:
            with self.subTest(variavel):
                self.verificar({k: v for k, v in SENHAS.items() if k != variavel}, variavel, "ausente ou vazia")

    def test_vazia(self):
        self.verificar(dict(SENHAS, PG_ATENDIMENTO_DONO_SENHA=""), "PG_ATENDIMENTO_DONO_SENHA", "ausente ou vazia")

    def test_curta(self):
        self.verificar(dict(SENHAS, PG_PESSOAL_APP_SENHA="curta123"), "PG_PESSOAL_APP_SENHA", "curta")

    def test_varias_faltando_aparecem_todas_de_uma_vez(self):
        a = self.preparar({"PG_PESSOAL_DONO_SENHA": SENHAS["PG_PESSOAL_DONO_SENHA"]})
        r = self.rodar(a)
        self.assertEqual(r.returncode, 1)
        for variavel in ("PG_PESSOAL_APP_SENHA", "PG_ATENDIMENTO_DONO_SENHA", "PG_ATENDIMENTO_APP_SENHA"):
            self.assertIn(variavel, r.stdout)
        self.assertEqual(self.sql(a), "")

    def test_sem_o_env(self):
        a = self.preparar()
        (a.pasta / ".env").unlink()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 1)
        self.assertEqual(self.sql(a), "")


class CAF1a_9_Falhas(Base):
    def test_postgres_fora_do_ar_para_sem_criar(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_PG_FORA="1")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn("postgres", r.stdout)
        self.assertEqual(self.sql(a), "")
        self.sem_senha(r.stdout + r.stderr)

    def test_psql_que_falha_nao_vaza_a_senha_e_para(self):
        a = self.preparar()
        r = self.rodar(a, FAKE_PSQL_FALHA="1")
        saida = r.stdout + r.stderr
        self.assertEqual(r.returncode, 1, saida)
        self.assertIn("criar o usuário assistente_pessoal_dono", saida)
        self.sem_senha(saida)
        # parou no primeiro erro: nao tentou os outros
        self.assertEqual(self.sql(a).count("CREATE ROLE"), 1)


class CAF1a_10_OPostgresNaoEMexidoPeloDeploy(Base):
    """Spec F1c, D8: so o atualizar-java.sh o chama (na troca do SQLite para o PostgreSQL); o cron, o workflow e os demais scripts nao."""

    def test_nenhum_outro_script_nem_o_workflow_chama_o_postgres_assistente(self):
        raiz = os.path.dirname(os.path.dirname(os.path.dirname(__file__)))
        from pathlib import Path
        base = Path(raiz)
        candidatos = list((base / "deploy" / "vps").glob("*.sh")) + list((base / ".github" / "workflows").glob("*.yml")) + [base / "Dockerfile"]
        for arq in candidatos:
            if arq.name in ("postgres-assistente.sh", "atualizar-java.sh"):
                continue
            self.assertNotIn("postgres-assistente", ler(arq), arq.name)

    def test_o_script_nao_e_copiado_para_a_imagem(self):
        from pathlib import Path
        dockerfile = ler(Path(__file__).resolve().parents[2] / "Dockerfile")
        self.assertNotIn("deploy/", dockerfile)


class CAF1a_10_TestcontainersNosRunners(unittest.TestCase):
    """O job `backend` roda dentro do container do runner do PC: a porta do PostgreSQL de teste so e alcancavel pelo host.docker.internal."""

    def backend(self):
        return jobs_do_workflow(ler(WORKFLOW))["backend"]

    def test_o_passo_vem_antes_dos_testes_e_so_age_dentro_de_container(self):
        backend = self.backend()
        inicio = backend.index("name: Testcontainers (host do daemon")
        self.assertLess(inicio, backend.index("name: Testes do shard"))
        passo = backend[inicio:backend.index("name: Testes do shard")]
        # so quando o job roda num container (/.dockerenv) E o nome do host resolve: o runner hospedado nao muda
        self.assertIn("[ -f /.dockerenv ]", passo)
        self.assertIn("getent hosts host.docker.internal", passo)
        self.assertIn('echo "TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal" >> "$GITHUB_ENV"', passo)

    def test_nao_ha_override_fixo_nem_ryuk_desligado_em_lugar_nenhum(self):
        texto = ler(WORKFLOW)
        # uma unica ocorrencia: a do passo condicional (nada em env: do job nem do workflow)
        self.assertEqual(texto.count("TESTCONTAINERS_HOST_OVERRIDE"), 1)
        self.assertNotIn("RYUK_DISABLED", texto)

    def test_o_job_de_testes_nao_depende_de_services_do_workflow(self):
        # o Postgres de teste e do Testcontainers, nao um `services:` do job (que o runner do PC nao tem)
        self.assertNotIn("services:", self.backend())


if __name__ == "__main__":
    unittest.main()


class CAF2b_PapelResolvedor(Base):
    """Spec F2b, D9: o papel assistente_resolvedor (NOLOGIN BYPASSRLS, dono das funcoes de resolucao do cliente da V6) e criado aqui, como superusuario."""

    def test_cria_o_papel_sem_login_sem_senha_e_o_da_aos_dois_donos(self):
        a = self.preparar()
        r = self.rodar(a)
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        sql = self.sql(a)
        self.assertIn("CREATE ROLE assistente_resolvedor NOLOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE BYPASSRLS;", sql)
        self.assertNotRegex(sql, r"CREATE ROLE assistente_resolvedor[^;]*PASSWORD")
        # cada dono do schema entra no papel (a V6 passa a posse das funcoes a ele); a aplicacao NAO entra
        self.assertIn("GRANT assistente_resolvedor TO assistente_pessoal_dono;", sql)
        self.assertIn("GRANT assistente_resolvedor TO assistente_atendimento_dono;", sql)
        self.assertNotIn("TO assistente_pessoal_app", sql.replace("GRANT CONNECT ON DATABASE assistente_pessoal TO assistente_pessoal_dono, assistente_pessoal_app", ""))
        self.assertNotRegex(sql, r"GRANT assistente_resolvedor TO \w+_app")
        self.assertIn("criado: papel assistente_resolvedor (sem login)", r.stdout)

    def test_repetir_nao_cria_o_papel_de_novo_e_repete_so_o_grant(self):
        a = self.preparar()
        self.assertEqual(self.rodar(a).returncode, 0)
        self.assertEqual(self.rodar(a).returncode, 0)
        sql = self.sql(a)
        self.assertEqual(sql.count("CREATE ROLE assistente_resolvedor "), 1)
        r = self.rodar(a)
        self.assertIn("já existe: papel assistente_resolvedor", r.stdout)
        usuarios, _ = self.estado(a)
        self.assertEqual(usuarios.count("assistente_resolvedor"), 1)

    def test_papel_que_ja_existe_com_login_ou_sem_bypassrls_e_recusado_antes_de_criar_qualquer_coisa(self):
        a = self.preparar()
        (a.dir / "pg_roles").write_text("assistente_resolvedor\n", encoding="utf-8")
        r = self.rodar(a, FAKE_RESOLVEDOR_RUIM="1")
        saida = r.stdout + r.stderr
        self.assertEqual(r.returncode, 1, saida)
        self.assertIn("assistente_resolvedor", saida)
        self.assertIn("LOGIN, superusuário ou sem BYPASSRLS", saida)
        self.assertEqual(self.sql(a), "", "nao criou nada antes de recusar")

    def test_a_senha_do_env_nunca_vai_para_o_papel(self):
        a = self.preparar()
        r = self.rodar(a)
        self.sem_senha(r.stdout + r.stderr)
        trecho = [l for l in self.sql(a).splitlines() if "assistente_resolvedor" in l]
        self.assertTrue(trecho)
        for linha in trecho:
            for valor in SENHAS.values():
                self.assertNotIn(valor, linha)

