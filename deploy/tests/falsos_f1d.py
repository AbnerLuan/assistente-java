"""Infra dos testes da spec F1d (atendimento.sh no PostgreSQL): estende a da 19a (falsos19.py).

O docker falso da 19a ganha o PostgreSQL falso: `compose exec -T postgres psql ... -c <SQL>` responde pelas mesmas tabelas sinteticas do SQLite de teste
(`numero`, `atendimento_config`, `log_servidor`; o SQL do PG que o SQLite entende passa direto) e por variaveis de roteiro para o resto; `pg_dump`
devolve um dump sintetico; `run --entrypoint test -f /dados/memoria.db` diz se o SQLite do volume existe (o `$FAKE_DADOS/memoria.db`).
Variaveis de roteiro (todas opcionais), alem das da 19a: FAKE_BANCO (use pg1), FAKE_PG_FORA (o psql falha), FAKE_FLYWAY_EXISTE (0/1, padrao 1),
FAKE_FLYWAY_VERSAO (padrao 3), FAKE_FLYWAY_FALHAS (padrao 0), FAKE_PGDUMP_FALHA, FAKE_PG_ERROS (linhas ERROR no log_servidor do PG, padrao as do SQLite de teste).
O .env tem as senhas PG_* sinteticas (SENHAS_PG): nenhuma pode aparecer em argumento nem na saida.
"""
import sqlite3

from falsos import _escrever, posix  # noqa: F401
from falsos19 import FAKE_DOCKER19, Ambiente19, TesteAtendimento, VOLUME  # noqa: F401

SENHAS_PG = {
    "PG_PESSOAL_DONO_SENHA": "sinteticapessoaldonoaaaa1111",
    "PG_PESSOAL_APP_SENHA": "sinteticapessoalappbbbb2222",
    "PG_ATENDIMENTO_DONO_SENHA": "sinteticaatenddonocccc3333",
    "PG_ATENDIMENTO_APP_SENHA": "sinteticaatendappdddd4444",
}

_TESTE_ARQUIVO = r'''    if [[ "$*" == *"--entrypoint test"* ]]; then [[ -f "$FAKE_DADOS/memoria.db" ]]; exit $?; fi
    if [[ "$*" == *--entrypoint\ sqlite3* ]]; then'''

_EXEC_PG = r'''      exec)
        args="$*"
        if [[ "$args" == *"postgres pg_dump"* ]]; then
          [[ -z "${FAKE_PGDUMP_FALHA:-}" ]] || { echo "pg_dump: erro sintetico" >&2; exit 1; }
          echo "-- dump sintetico do atendimento"; exit 0
        fi
        if [[ "$args" == *"postgres psql"* ]]; then
          [[ -z "${FAKE_PG_FORA:-}" ]] || { echo "psql: could not connect" >&2; exit 1; }
          consulta="${@: -1}"
          case "$consulta" in
            *query_to_xml*) printf 'conversa 3\nmensagem 12\nlog_servidor 40\n' ;;
            *information_schema.tables*) echo "${FAKE_FLYWAY_EXISTE:-1}" ;;
            *"NOT success"*) echo "${FAKE_FLYWAY_FALHAS:-0}" ;;
            *equipe.membro*) echo "${FAKE_DONO_NO_BANCO:-0}" ;;
            *"max(version"*) echo "${FAKE_FLYWAY_VERSAO:-3}" ;;
            *"FROM log_servidor"*)
              if [[ -n "${FAKE_PG_ERROS:-}" ]]; then echo "$FAKE_PG_ERROS"; else sql "${consulta//::timestamptz/}"; fi ;;
            *) sql "$consulta" ;;
          esac
          exit $?
        fi
        if [[ "$args" == *"assistente-java-atendimento sh -c"* ]]; then echo 2; exit 0; fi'''

FAKE_DOCKER_F1D = FAKE_DOCKER19.replace(r'''    if [[ "$*" == *--entrypoint\ sqlite3* ]]; then''', _TESTE_ARQUIVO, 1).replace(
    '''      exec)
        args="$*"''', _EXEC_PG, 1)
assert FAKE_DOCKER_F1D != FAKE_DOCKER19 and "postgres pg_dump" in FAKE_DOCKER_F1D and "--entrypoint test" in FAKE_DOCKER_F1D

MIGRACOES = ("V1__schema.sql", "V2__permissoes.sql", "V3__ajustes_da_troca.sql")
LINHA_PG = "atendimento 2026-11-24T10:00:00 abc pre-pg-x.db\n"


class AmbienteF1d(Ambiente19):
    """O ambiente da 19a com a imagem do PostgreSQL (FAKE_BANCO=pg1), as migracoes do Flyway no checkout e as senhas PG_* no .env."""

    def __init__(self):
        super().__init__()
        _escrever(self.bin / "docker", FAKE_DOCKER_F1D)

    def preparar(self, no_pg=True, **kw):
        super().preparar(**kw)
        env = self.pasta / ".env"
        env.write_text(env.read_text(encoding="utf-8") + "".join(f"{k}={v}\n" for k, v in SENHAS_PG.items()), encoding="utf-8", newline="\n")
        mig = self.pasta / "src" / "main" / "resources" / "db" / "migration"
        mig.mkdir(parents=True, exist_ok=True)
        for nome in MIGRACOES:
            (mig / nome).write_text("-- sintetica\n", encoding="utf-8", newline="\n")
        if no_pg:
            self.linha_pg()

    def linha_pg(self, texto=LINHA_PG):
        (self.pasta / ".banco-pg").write_text(texto, encoding="utf-8", newline="\n")

    def linhas_pg(self):
        arq = self.pasta / ".banco-pg"
        return arq.read_text(encoding="utf-8").splitlines() if arq.exists() else []

    def esvaziar_sqlite(self):
        """O SQLite do volume sem nenhuma conversa, mensagem nem numero atend-*."""
        c = sqlite3.connect(self.dados / "memoria.db")
        for t in ("conversa", "mensagem"):
            c.execute(f"DELETE FROM {t}")
        c.execute("DELETE FROM atendimento_config")
        c.execute("DELETE FROM numero WHERE instancia LIKE 'atend-%'")
        c.commit()
        c.close()

    def rodar(self, script, *args, env=None, **kw):
        e = {"FAKE_BANCO": "pg1"}
        e.update(env or {})
        return super().rodar(script, *args, env=e, **kw)


class TesteF1d(TesteAtendimento):
    def preparar(self, **kw) -> AmbienteF1d:
        a = AmbienteF1d()
        self.addCleanup(a.limpar)
        a.preparar(**kw)
        return a
