"""Conferência do push na main (spec 36, D2): o PR que gerou este merge já foi testado?

Uso (no workflow): GITHUB_TOKEN=... python scripts/ci_conferir.py <owner/repo> <sha_do_merge>
Escreve `testado=true|false` no arquivo de $GITHUB_OUTPUT (e na saída padrão, sem segredos).
Qualquer erro, ausência ou resposta inesperada vira `testado=false`: nunca há deploy sem teste.

Só stdlib. A ancestralidade é conferida pela API (`compare`), sem depender de fetch-depth do checkout.
"""
import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone

API = "https://api.github.com"
TIMEOUT = 20


class ErroConferencia(Exception):
    pass


def cliente_http(token: str):
    """Devolve get(caminho) -> objeto JSON; levanta ErroConferencia em qualquer falha."""

    def get(caminho: str):
        req = urllib.request.Request(
            API + caminho,
            headers={
                "Authorization": f"Bearer {token}",
                "Accept": "application/vnd.github+json",
                "X-GitHub-Api-Version": "2022-11-28",
                "User-Agent": "ci-conferir",
            },
        )
        try:
            with urllib.request.urlopen(req, timeout=TIMEOUT) as resp:
                return json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as e:
            raise ErroConferencia(f"HTTP {e.code} em {caminho}") from None
        except (urllib.error.URLError, TimeoutError, OSError, ValueError) as e:
            raise ErroConferencia(f"{type(e).__name__} em {caminho}") from None

    return get


def _instante(valor, o_que: str) -> datetime:
    """ISO 8601 com fuso, normalizado para UTC; ausente, não-string, inválido ou sem fuso é erro."""
    if not isinstance(valor, str) or not valor:
        raise ErroConferencia(f"{o_que} ausente no check pronto")
    try:
        dt = datetime.fromisoformat(valor)
    except ValueError:
        raise ErroConferencia(f"{o_que} inválido no check pronto") from None
    if dt.tzinfo is None:
        raise ErroConferencia(f"{o_que} sem fuso no check pronto")
    return dt.astimezone(timezone.utc)


def _chave_recencia(r: dict) -> tuple:
    inicio = _instante(r.get("started_at"), "started_at")
    if r.get("status") == "completed" or r.get("completed_at") is not None:
        fim = _instante(r.get("completed_at"), "completed_at")
    else:
        fim = datetime.min.replace(tzinfo=timezone.utc)
    id_ = r.get("id")
    return (inicio, fim, id_ if isinstance(id_, int) else 0)


def _dict(obj, o_que: str) -> dict:
    if not isinstance(obj, dict):
        raise ErroConferencia(f"{o_que}: resposta inesperada")
    return obj


def conferir(repo: str, sha: str, get) -> tuple[bool, str]:
    """(testado, motivo). `get(caminho)` devolve o JSON já decodificado ou levanta."""
    try:
        return _conferir(repo, sha, get)
    except ErroConferencia as e:
        return False, str(e)
    except Exception as e:  # nada escapa: erro inesperado também é "não testado"
        return False, f"erro inesperado: {type(e).__name__}"


def _conferir(repo: str, sha: str, get) -> tuple[bool, str]:
    prs = get(f"/repos/{repo}/commits/{sha}/pulls")
    if not isinstance(prs, list):
        raise ErroConferencia("lista de PRs: resposta inesperada")
    # O PR que gerou este merge: mergeado, com este commit como merge_commit_sha, na main.
    candidatos = [
        p for p in prs
        if isinstance(p, dict) and p.get("merged_at") and p.get("merge_commit_sha") == sha
        and (p.get("base") or {}).get("ref") == "main"
    ]
    if not candidatos:
        return False, "commit sem PR mergeado correspondente"
    pr = candidatos[0]
    head = ((pr.get("head") or {}).get("sha")) or ""
    if not head:
        return False, "PR sem head"

    # Vale só o check `pronto` mais recente do head, do GitHub Actions, concluído com success (um em
    # andamento ou de outro app não libera o deploy direto). Não dá para exigir o número do PR: a API só
    # preenche `pull_requests` do check enquanto o PR está aberto. O `pronto` só roda em PR para a main
    # (`branches: [main]` no gatilho).
    checks = _dict(get(f"/repos/{repo}/commits/{head}/check-runs?check_name=pronto"), "check-runs")
    runs = checks.get("check_runs")
    if not isinstance(runs, list):
        raise ErroConferencia("check-runs: resposta inesperada")
    prontos = [
        r for r in runs
        if isinstance(r, dict) and r.get("name") == "pronto"
        and isinstance(r.get("app"), dict) and r["app"].get("slug") == "github-actions"
    ]
    if not prontos:
        return False, "check pronto ausente no head do PR"
    recente = max(prontos, key=_chave_recencia)  # data ruim em qualquer um levanta: testado=false
    if recente.get("status") != "completed" or recente.get("conclusion") != "success":
        return False, "o check pronto mais recente não está verde"

    # O merge precisa ser exatamente o PR testado: pais = [main anterior, head do PR].
    commit = _dict(get(f"/repos/{repo}/commits/{sha}"), "commit")
    pais = [p.get("sha") for p in commit.get("parents") or [] if isinstance(p, dict)]
    if len(pais) != 2 or pais[1] != head:
        return False, "o merge não é o head testado do PR"

    # O PR estava atualizado: o primeiro pai (main antes do merge) é ancestral do head.
    cmp = _dict(get(f"/repos/{repo}/compare/{pais[0]}...{head}"), "compare")
    if cmp.get("status") not in ("ahead", "identical"):
        return False, "PR desatualizado em relação à main"
    return True, "PR verde e atualizado"


def main(argv: list[str]) -> int:
    if len(argv) != 3:
        print("uso: ci_conferir.py <owner/repo> <sha>", file=sys.stderr)
        return 2
    repo, sha = argv[1], argv[2]
    token = os.environ.get("GITHUB_TOKEN", "")
    if not token:
        testado, motivo = False, "GITHUB_TOKEN ausente"
    else:
        testado, motivo = conferir(repo, sha, cliente_http(token))
    linha = f"testado={'true' if testado else 'false'}"
    print(f"{linha} ({motivo})")
    destino = os.environ.get("GITHUB_OUTPUT")
    if destino:
        with open(destino, "a", encoding="utf-8") as f:
            f.write(linha + "\n")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
