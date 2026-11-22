#!/usr/bin/env python3
"""Roteiro da homologacao (spec 18e, D17), dentro da vps-falsa: docker exec vps-falsa python3 /homolog/verificar.py [--so CA18.44,...]
Roda os CA18.40 a CA18.53 NESTA ORDEM (cada um depende do estado deixado pelo anterior, na ordem de execucao abaixo) e
imprime a matriz com o tempo de cada um. Sai com 0 so se todos passarem. Nada fala com a rede de fora; nada de WhatsApp real.
Os scripts da VPS rodam como o usuario `deploy`, sem mudanca (ver bin/docker: pull falso e override de homologacao)."""
import base64
import hashlib
import hmac
import json
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo

HOMOLOG = Path("/homolog")
PY = "/opt/assistente"
JAVA = "/opt/assistente-java"
PATH_DEPLOY = "/homolog/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
EVO = "http://127.0.0.1:8080"
EVIDENCIAS = Path("/evidencias")
SEGREDOS = {}  # nome -> valor sintetico, lidos da homolog.env
SAIDAS: list[str] = []  # tudo que os scripts imprimiram (CA18.47)
RESULTADOS: list[tuple[str, str, float, str]] = []
MEDIDAS: dict[str, object] = {}
SHA = ""


# ---------- infraestrutura ----------
def env_do_arquivo(caminho) -> dict:
    out = {}
    for linha in Path(caminho).read_text().splitlines():
        if linha and not linha.startswith("#") and "=" in linha:
            k, v = linha.split("=", 1)
            out[k] = v
    return out


def sh(cmd: str, extra_env: dict | None = None, user: str = "deploy", timeout: int = 900, guardar: bool = True):
    """Roda `cmd` no bash como deploy (ou root); devolve (rc, saida). A saida entra na varredura de segredos."""
    env = ["env", f"PATH={PATH_DEPLOY}", "HOME=/home/deploy", "LC_ALL=C.UTF-8"] + [f"{k}={v}" for k, v in (extra_env or {}).items()]
    argv = (["runuser", "-u", user, "--"] if user != "root" else []) + env + ["bash", "-c", cmd]
    try:
        p = subprocess.run(argv, capture_output=True, text=True, timeout=timeout)
        rc, saida = p.returncode, (p.stdout or "") + (p.stderr or "")
    except subprocess.TimeoutExpired as e:
        rc, saida = 124, f"TIMEOUT {timeout}s\n{(e.stdout or b'').decode() if isinstance(e.stdout, bytes) else (e.stdout or '')}"
    if guardar:
        SAIDAS.append(saida)
    return rc, saida


def d(cmd: str, **kw):
    return sh("docker " + cmd, **kw)


def cj(args: str, **kw):
    return sh(f"cd {JAVA} && docker compose --project-directory {JAVA} --file {JAVA}/deploy/vps/docker-compose.yml {args}", **kw)


def cpy(args: str, **kw):
    return sh(f"cd {PY} && docker compose {args}", **kw)


def cid(compose, servico: str) -> str:
    rc, o = (cj if compose == "java" else cpy)(f"ps -q {servico}", guardar=False)
    return o.strip().splitlines()[0] if o.strip() else ""


def exigir(cond, msg):
    if not cond:
        raise AssertionError(msg)


def http(metodo, url, corpo=None, host=None, token=None, headers=None, timeout=15):
    h = {"Content-Type": "application/json", **(headers or {})}
    if host:
        h["Host"] = host
    if token:
        h["Authorization"] = "Bearer " + token
    dados = json.dumps(corpo).encode() if corpo is not None else None
    req = urllib.request.Request(url, data=dados, headers=h, method=metodo)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode(errors="replace"), dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode(errors="replace"), dict(e.headers)
    except Exception as e:  # conexao recusada etc.
        return 0, f"{type(e).__name__}", {}


PAINEL = "painel.homolog"


def pelo_caddy(metodo, caminho, corpo=None, host=PAINEL, token=None, headers=None):
    return http(metodo, "http://127.0.0.1" + caminho, corpo, host, token, headers)


def login(senha=None):
    s, b, _ = pelo_caddy("POST", "/api/auth/login", {"senha": senha or SEGREDOS["ADMIN_PASSWORD"]})
    exigir(s == 200, f"login: {s}")
    return json.loads(b)["token"]


def token_webhook(instancia="assistente") -> str:
    dig = hmac.new(SEGREDOS["WEBHOOK_SECRET"].encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(dig).rstrip(b"=").decode()


def postar_mensagem(texto: str, msg_id: str, jid="5500000000001@s.whatsapp.net"):
    """A Evolution falsa posta no alias interno http://assistente:8000/webhook/... (como a Evolution de verdade)."""
    payload = {"event": "messages.upsert", "instance": "assistente",
               "data": {"key": {"remoteJid": jid, "fromMe": False, "id": msg_id}, "pushName": "Dono",
                        "message": {"conversation": texto}, "messageType": "conversation", "messageTimestamp": int(time.time())}}
    return http("POST", EVO + "/_homolog/postar",
                {"url": "http://assistente:8000/webhook/evolution/assistente/" + token_webhook(), "corpo": payload})


def esperar(cond, prazo, intervalo=2, msg="condicao"):
    t0 = time.time()
    while time.time() - t0 < prazo:
        v = cond()
        if v:
            return v
        time.sleep(intervalo)
    raise AssertionError(f"{msg}: nao ocorreu em {prazo}s")


def saude(container: str) -> str:
    return d(f"inspect -f '{{{{.State.Health.Status}}}}' {container}", guardar=False)[1].strip()


def db_py(sql: str, compose="python") -> str:
    """Le o banco do PESSOAL, so leitura, pelo container que o tem montado (Python ou Java)."""
    if compose == "python":
        rc, o = cpy(f"exec -T assistente python -c \"import sqlite3;c=sqlite3.connect('file:/dados/memoria.db?mode=ro',uri=True);print(c.execute('''{sql}''').fetchall())\"", guardar=False)
    else:
        rc, o = cj(f"exec -T assistente-java sqlite3 -readonly /dados/memoria.db \"{sql}\"", guardar=False)
    return o.strip()


def sha_do_banco() -> str:
    """SHA-256 do memoria.db no volume (so leitura, por um container descartavel)."""
    rc, o = d("run --rm -v assistente_dados:/dados:ro python:3.13-slim python -c "
              "\"import hashlib;print(hashlib.sha256(open('/dados/memoria.db','rb').read()).hexdigest())\"", guardar=False)
    return o.strip().splitlines()[-1] if o.strip() else ""


def sha_logico() -> str:
    """SHA-256 do CONTEUDO do banco, sem o log_servidor (as duas pilhas gravam nele ao subir) (dump SQL de uma copia com o WAL; o original nunca e aberto de escrita)."""
    codigo = ("import sqlite3,hashlib,shutil,glob,os;os.makedirs('/t');"
              "[shutil.copy(f,'/t') for f in glob.glob('/dados/memoria.db*')];"
              "c=sqlite3.connect('/t/memoria.db');h=hashlib.sha256();"
              "[h.update(l.encode()) for l in c.iterdump() if '\"log_servidor\"' not in l and 'log_servidor' not in l[:40]];print(h.hexdigest())")
    rc, o = d(f"run --rm -v assistente_dados:/dados:ro python:3.13-slim python -c \"{codigo}\"", guardar=False)
    return o.strip().splitlines()[-1] if o.strip() else ""


def conteudo_volume(nome: str) -> str:
    rc, o = d(f"run --rm -v {nome}:/v:ro python:3.13-slim python -c \"import hashlib,os;"
              "[print(os.path.join(r,f),hashlib.sha256(open(os.path.join(r,f),'rb').read()).hexdigest()) "
              "for r,_,fs in sorted(os.walk('/v')) for f in sorted(fs)]\"", guardar=False)
    return o.strip()


def rss_kb(container: str) -> int:
    rc, o = d(f"exec {container} sh -c \"grep VmRSS /proc/1/status\"", guardar=False)
    m = re.search(r"(\d+)\s*kB", o)
    return int(m.group(1)) if m else -1


# ---------- preparo ----------
def preparar_vps():
    global SHA
    SHA = Path("/homolog-estado/sha").read_text().strip()
    SEGREDOS.update(env_do_arquivo(HOMOLOG / "homolog.env"))
    sh("install -m 600 /homolog/homolog.env /opt/assistente/.env")
    # a copia da D12 (o runbook): o dono copia o .env do Python
    sh(f"install -m 600 {PY}/.env {JAVA}/.env")
    sh("docker network inspect proxy >/dev/null 2>&1 || docker network create --internal proxy >/dev/null", user="root")
    sh("docker network inspect homolog_falsos >/dev/null 2>&1 || docker network create --internal homolog_falsos >/dev/null", user="root")
    if "falsos" not in d("ps --format '{{.Names}}'", guardar=False)[1].split():
        d("rm -f falsos", guardar=False)
        sh("docker run -d --name falsos --network homolog_falsos --network-alias falsos --restart unless-stopped "
           "homolog-falsos:latest sh -c 'python /falsos/falsos.py anthropic & python /falsos/falsos.py central & "
           "python /falsos/falsos.py hc & wait'", user="root")
    sh(f"python3 /homolog/gerar-caddyfile.py {PY}/deploy /homolog-estado/caddy-python && "
       f"python3 /homolog/gerar-caddyfile.py {JAVA}/deploy/vps/caddy /homolog-estado/caddy-java", user="root")
    # a Evolution falsa roda conectada, e um volume do atendimento parado, com conteudo, como na VPS
    d("volume create assistente_dados_atendimento", guardar=False)
    d("run --rm -v assistente_dados_atendimento:/v python:3.13-slim sh -c \"echo atendimento-parado-intacto > /v/memoria.db\"", guardar=False)
    # crontab e authorized_keys sinteticos (o trocar.sh os edita, D14)
    sh("install -d -m 700 ~/.ssh && printf '%s\\n' "
       "'command=\"/opt/assistente/deploy/atualizar.sh\",no-pty ssh-ed25519 AAAAhomologpython ci-python' "
       "'command=\"/opt/assistente-java/deploy/vps/atualizar-java.sh\",no-pty ssh-ed25519 AAAAhomologjava ci-java' "
       "> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
    sh("printf '%s\\n' '*/5 * * * * /opt/assistente/deploy/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1' "
       "'30 3 * * * /opt/assistente/deploy/backup.sh' | crontab -")
    rc, o = cpy("up -d")
    exigir(rc == 0, "up do Python: " + o[-400:])
    esperar(lambda: all(saude(cid("python", s)) == "healthy" for s in ("assistente", "evolution", "postgres", "redis")), 150, 3,
            "pilha Python healthy")
    http("POST", EVO + "/_homolog/estado", {"state": "open"})
    http("POST", EVO + "/_homolog/atraso", {"segundos": 0})


def semear_python():
    """Antes da ida: uma conversa, uma linha no Postgres e o 'conectado' da Evolution (CA18.44)."""
    s, b, _ = postar_mensagem("oi, homologacao", "HOMOLOG-PY-1")
    exigir(s == 200 and '\\"ok\\":true' in b.replace(" ", ""), f"webhook no Python: {s} {b}")
    t = login()
    esperar(lambda: "5500000000001" in pelo_caddy("GET", "/api/conversas", token=t)[1], 30, 2, "conversa no Python")
    rc, o = cpy("exec -T postgres psql -U evolution -d evolution -c \"create table if not exists homolog_marca(v text); "
                "insert into homolog_marca values ('marca-antes-da-ida');\"")
    exigir(rc == 0, o)


def retorno_de_ids():
    rc, o = d("ps -a --filter label=com.docker.compose.project=assistente --format '{{.ID}} {{.Image}} {{.Names}}' | sort", guardar=False)
    rc2, o2 = d("ps -a -q --filter label=com.docker.compose.project=assistente | xargs docker inspect -f '{{.Id}} {{.Image}}' | sort", guardar=False)
    return o + "\n" + o2


# ---------- CAs ----------
def ca52():
    antes = retorno_de_ids()
    exigir(antes.count("assistente-") >= 5, "pilha Python incompleta: " + antes)
    rc, o = sh(f"{JAVA}/deploy/vps/atualizar-java.sh", {"SSH_ORIGINAL_COMMAND": f"deploy {SHA}", "DEPLOY_INTERVALO": "2"})
    exigir(rc == 0 and "ESTADO=preparado" in o, f"atualizar-java rc={rc}: {o[-600:]}")
    depois = retorno_de_ids()
    exigir(antes == depois, f"containers mudaram:\n{antes}\n---\n{depois}")
    exigir(not Path(JAVA, ".trocado").exists(), "marcador criado antes da hora")
    return "ESTADO=preparado; ids e imagens dos 5 containers do projeto assistente iguais"


def _editar_schema(sql: str):
    """Edita schema_migracao com o Python de pe (so o teste faz isso; o Java nunca escreve nele)."""
    codigo = "import sqlite3,sys;c=sqlite3.connect('/dados/memoria.db');c.execute(sys.argv[1]);c.commit()"
    return sh(f"cd {PY} && docker compose exec -T assistente python -c \"{codigo}\" \"{sql}\"")


def ca53():
    """Banco na 16 e na 18: a ida recusa na pre-condicao (e nao muda nada)."""
    feitos = []
    for versao, ida, volta in ((16, "delete from schema_migracao where versao=17",
                                "insert into schema_migracao(versao,nome,aplicada_em) values (17,'assistente_tecnica','2026-11-22T00:00:00')"),
                               (18, "insert into schema_migracao(versao,nome,aplicada_em) values (18,'futura','2026-11-22T00:00:00')",
                                "delete from schema_migracao where versao=18")):
        rc, o = _editar_schema(ida)
        exigir(rc == 0, "nao consegui editar o schema: " + o[-300:])
        try:
            rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh ida")
            exigir(rc == 1 and "RECUSADO" in o and f"é '{versao}'" in o, f"v{versao}: rc={rc} {o[-500:]}")
            exigir(not Path(JAVA, ".trocado").exists(), "marcador criado")
            exigir(saude(cid("python", "assistente")) == "healthy", "o Python parou numa recusa")
        finally:
            _editar_schema(volta)
        feitos.append(versao)
    return f"ida recusada na pre-condicao com o banco na {feitos[0]} e na {feitos[1]}; Python seguiu de pe"


def ca44():
    antes_pg = d(f"exec {cid('python', 'postgres')} psql -U evolution -d evolution -tc 'select v from homolog_marca'", guardar=False)[1].strip()
    exigir("marca-antes-da-ida" in antes_pg, "marca do postgres ausente antes")
    caddy_antes = conteudo_volume("assistente_caddy_data")
    atend_antes = conteudo_volume("assistente_dados_atendimento")
    exigir("memoria.db" in atend_antes, "volume do atendimento sem conteudo")
    # a sonda, na rede dos falsos (que os dois lados compartilham), a cada 200 ms
    d("rm -f sonda", guardar=False)
    sh("docker run -d --name sonda --network homolog_falsos python:3.13-slim python -u -c \""
       "import urllib.request,time\n"
       "while True:\n"
       "    t=time.time()\n"
       "    try:\n"
       "        r=urllib.request.urlopen('http://assistente:8000/',timeout=1)\n"
       "        print('java' if 'uvicorn' not in (r.headers.get('server') or '') else 'python',flush=True)\n"
       "    except Exception:\n"
       "        print('falha',flush=True)\n"
       "    time.sleep(max(0,0.2-(time.time()-t)))\"", user="root")
    time.sleep(2)
    t0 = time.time()
    rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh ida", {"DEPLOY_INTERVALO": "3"})
    MEDIDAS["ida_s"] = round(time.time() - t0)
    exigir(rc == 0 and "ESTADO=trocado" in o, f"ida rc={rc}:\n{o[-1500:]}")
    time.sleep(3)
    linhas = d("logs sonda", guardar=False)[1].split()
    d("rm -f sonda", guardar=False)
    # so python, depois falhas, depois so java, sem intercalar
    fases = [linhas[0]]
    for x in linhas[1:]:
        if x != fases[-1]:
            fases.append(x)
    exigir(fases in (["python", "falha", "java"], ["python", "java"]), f"sonda intercalou: {fases}")
    MEDIDAS["sonda"] = " -> ".join(fases)
    exigir("5500000000001" in pelo_caddy("GET", "/api/conversas", token=login())[1], "o Java nao lista a conversa")
    pg = d(f"exec {cid('java', 'postgres')} psql -U evolution -d evolution -tc 'select v from homolog_marca'", guardar=False)[1]
    exigir("marca-antes-da-ida" in pg, "linha do Postgres sumiu")
    s, b, _ = http("GET", EVO + "/instance/connectionState/assistente")
    exigir('"state":"open"' in b, "Evolution falsa nao esta conectada: " + b)
    exigir(http("GET", "http://127.0.0.1/", host=PAINEL)[1] == '{"status":"ok"}', "Caddy nao serve")
    nomes = lambda x: {l.split()[0] for l in x.splitlines() if l.strip()}
    exigir(nomes(caddy_antes) <= nomes(conteudo_volume("assistente_caddy_data")), "o caddy_data perdeu arquivos")
    exigir(conteudo_volume("assistente_dados_atendimento") == atend_antes, "assistente_dados_atendimento mudou")
    exigir(Path(JAVA, ".trocado").exists(), "sem marcador")
    ak = Path("/home/deploy/.ssh/authorized_keys").read_text()
    exigir("# trocar.sh command=\"/opt/assistente/deploy/atualizar.sh\"" in ak, "chave do Python nao foi comentada")
    return f"ida em {MEDIDAS['ida_s']} s; sonda: {MEDIDAS['sonda']}; conversa, Postgres, Evolution e atendimento intactos"


def ca40():
    j = cid("java", "assistente-java")
    exigir(saude(j) == "healthy", "nao esta healthy")
    MEDIDAS["rss_java_parado_mb"] = rss_kb(j) // 1024
    MEDIDAS["rss_transcritor_parado_mb"] = rss_kb(cid("java", "transcritor")) // 1024
    t0 = time.time()
    # `kill -STOP 1` entregue de fora do container: de dentro, o PID 1 ignora o SIGSTOP
    d(f"kill --signal=STOP {j}")
    esperar(lambda: saude(j) == "unhealthy", 3 * 30 + 5 + 20, 3, "unhealthy")
    unh = round(time.time() - t0)
    exigir(unh <= 3 * 30 + 5 + 10, f"unhealthy so em {unh}s")
    d(f"kill --signal=CONT {j}")
    esperar(lambda: saude(j) == "healthy", 90, 3, "volta a healthy")
    MEDIDAS["unhealthy_s"] = unh
    # healthy em ate 90 s depois de um up do zero (so o java)
    cj("stop assistente-java")
    t1 = time.time()
    cj("up -d --no-deps assistente-java")
    esperar(lambda: saude(cid("java", "assistente-java")) == "healthy", 90, 2, "healthy em 90 s")
    MEDIDAS["healthy_s"] = round(time.time() - t1)
    MEDIDAS["logconfig_java"] = d(f"inspect -f '{{{{json .HostConfig.LogConfig}}}}' {cid('java', 'assistente-java')}", guardar=False)[1]
    return f"healthy em {MEDIDAS['healthy_s']} s; STOP -> unhealthy em {unh} s (limite 95 s)"


def ca41():
    s, b, h = pelo_caddy("GET", "/")
    exigir(s == 200 and b == '{"status":"ok"}', f"/: {s} {b}")
    hl = {k.lower(): v for k, v in h.items()}
    exigir("server" not in hl, "Server presente")
    for k, v in (("strict-transport-security", "max-age=31536000"), ("x-content-type-options", "nosniff"), ("referrer-policy", "no-referrer")):
        exigir(hl.get(k) == v, f"cabecalho {k}: {hl.get(k)}")
    s, b, _ = pelo_caddy("GET", "/admin/")
    exigir(s == 200 and "<html" in b.lower(), f"/admin/: {s}")
    exigir(pelo_caddy("GET", "/api/status")[0] == 401, "/api/status sem token")
    for c in ("/webhook/evolution/x/y", "/docs", "/openapi.json"):
        exigir(pelo_caddy("GET", c)[0] == 404, f"{c} deveria dar 404")
    s, b, _ = pelo_caddy("GET", "/", host="atendimento.homolog")
    exigir(s == 503 and "manuten" in b.lower(), f"atendimento: {s} {b}")
    s, b, _ = pelo_caddy("GET", "/", host="site.homolog")
    exigir(s == 200 and "<" in b, f"site: {s}")
    # um site de outro projeto: .caddy sintetico em /opt/caddy-sites e um container na rede proxy
    sh("docker rm -f outro-site >/dev/null 2>&1; docker run -d --name outro-site --network proxy --network-alias outro-site "
       "python:3.13-slim sh -c 'mkdir /w && echo outro-projeto-ok > /w/index.html && cd /w && python -m http.server 8088'", user="root")
    Path("/opt/caddy-sites/outro.caddy").write_text("http://outro.homolog {\n\treverse_proxy outro-site:8088\n}\n")
    cj("exec -T caddy caddy validate --config /etc/caddy/deploy/Caddyfile --adapter caddyfile")
    rc, o = cj("exec -T caddy caddy reload --config /etc/caddy/deploy/Caddyfile --adapter caddyfile")
    exigir(rc == 0, "reload: " + o[-300:])
    esperar(lambda: "outro-projeto-ok" in http("GET", "http://127.0.0.1/", host="outro.homolog")[1], 30, 2, "site de outro projeto")
    return "/, /admin/, /api/status(401), 404s, cabecalhos sem Server, 503 do atendimento, site e .caddy externo"


CODIGO_LOGIN = ("import urllib.request,json,sys\n"
                "res=[]\n"
                "for i in range(int(sys.argv[2])):\n"
                "    r=urllib.request.Request('http://caddy/api/auth/login',data=json.dumps({'senha':sys.argv[1]}).encode(),"
                "headers={'Content-Type':'application/json','Host':'painel.homolog'})\n"
                "    try:\n"
                "        res.append(urllib.request.urlopen(r,timeout=10).status)\n"
                "    except urllib.error.HTTPError as e:\n"
                "        res.append(e.code)\n"
                "print(res)")


def _cliente(nome: str, senhas: int, senha: str) -> str:
    rc, o = d(f"exec {nome} python -c \"{CODIGO_LOGIN}\" '{senha}' {senhas}", guardar=False)
    return o.strip().splitlines()[-1] if o.strip() else o


def ca42():
    # dois containers VIVOS ao mesmo tempo na rede publica: cada um com seu IP (um --rm reaproveitaria o mesmo)
    for nome in ("cliente-a", "cliente-b"):
        d(f"rm -f {nome}", guardar=False)
        sh(f"docker run -d --name {nome} --network homolog_publica python:3.13-slim sleep 600", user="root")
    try:
        ips = [d(f"inspect -f '{{{{(index .NetworkSettings.Networks \"homolog_publica\").IPAddress}}}}' {n}", guardar=False)[1].strip()
               for n in ("cliente-a", "cliente-b")]
        exigir(ips[0] != ips[1] and all(ips), f"IPs iguais: {ips}")
        a = _cliente("cliente-a", 5, "errada-sintetica")
        a2 = _cliente("cliente-a", 1, SEGREDOS["ADMIN_PASSWORD"])
        exigir(a2 == "[429]", f"cliente-a nao foi bloqueado: erradas {a}, certa {a2}")
        b = _cliente("cliente-b", 1, SEGREDOS["ADMIN_PASSWORD"])
        exigir(b == "[200]", f"cliente-b deveria logar: {b}")
    finally:
        d("rm -f cliente-a cliente-b", guardar=False)
    return f"cliente-a ({ips[0]}) 5 erradas {a}, depois a certa {a2}; cliente-b ({ips[1]}): {b}"


def ca43():
    s, b, _ = postar_mensagem("segunda mensagem, agora pelo Java", "HOMOLOG-JAVA-1")
    exigir(s == 200 and '{\\"ok\\":true}' in b, f"webhook interno: {s} {b}")
    t = login()
    esperar(lambda: "segunda mensagem" in pelo_caddy("GET", "/api/conversas/1/mensagens", token=t)[1], 40, 2, "mensagem no painel")
    s2, _, _ = pelo_caddy("POST", f"/webhook/evolution/assistente/{token_webhook()}", {})
    exigir(s2 == 404, f"o mesmo caminho pelo Caddy deveria dar 404: {s2}")
    return "webhook interno 200 {ok:true}; mensagem aparece pelo Caddy; pelo Caddy o caminho da 404"


def ca48():
    j = cid("java", "assistente-java")

    def transcrever(nome):
        rc, o = d(f"exec {j} sh -c \"printf 'NOME:{nome}\\nxxxx' | curl -s -m 60 -X POST -H 'Content-Type: application/octet-stream' "
                  f"--data-binary @- http://transcritor:9000/transcrever\"")
        return o
    o1 = transcrever("audio-um")
    exigir("transcricao de audio-um" in o1, o1)
    t = cid("java", "transcritor")
    MEDIDAS["rss_transcritor_carregado_mb"] = rss_kb(t) // 1024
    esperar(lambda: re.search(r'"carregado":\s*false', d(f"exec {j} curl -s -m 4 http://transcritor:9000/saude", guardar=False)[1]), 150, 5,
            "descarga ociosa (WHISPER_OCIOSO_S=60)")
    MEDIDAS["rss_transcritor_ocioso_mb"] = rss_kb(t) // 1024
    MEDIDAS["rss_java_depois_do_roteiro_mb"] = rss_kb(j) // 1024
    o2 = transcrever("audio-dois")
    exigir("transcricao de audio-dois" in o2, o2)
    exigir(pelo_caddy("POST", "/transcrever", {})[0] == 404 and pelo_caddy("GET", "/saude")[0] == 404, "transcritor visivel pelo Caddy")
    portas = d(f"port {t}", guardar=False)[1].strip()
    exigir(portas == "", f"transcritor com porta publicada: {portas}")
    redes = d(f"inspect -f '{{{{json .NetworkSettings.Networks}}}}' {t}", guardar=False)[1]
    exigir("proxy" not in redes and "publica" not in redes, "transcritor em rede do Caddy")
    return (f"audio-um e audio-dois transcritos pelo nome interno; RSS carregado {MEDIDAS['rss_transcritor_carregado_mb']} MB, "
            f"depois da descarga {MEDIDAS['rss_transcritor_ocioso_mb']} MB; 404 pelo Caddy, sem porta")


def ca50():
    t = login()
    esperado = Path(PY, "docs", "guia.md").read_bytes()
    s, corpo, _ = pelo_caddy("GET", "/api/docs", token=t)
    exigir(s == 200, f"/api/docs {s}")
    bruto = corpo.encode("utf-8")
    exigir(b"\r" not in bruto and not bruto.startswith(b"\xef\xbb\xbf"), "CR ou BOM no guia")
    exigir(bruto == esperado.replace(b"\r\n", b"\n"), "o guia nao e o texto do painel-ref (guia.md)")
    exigir(pelo_caddy("GET", "/api/docs/integracao", token=t)[0] == 404, "/api/docs/integracao deveria dar 404")
    return f"/api/docs = guia.md do painel-ref ({len(bruto)} bytes), LF, sem BOM; /api/docs/integracao 404"


def ca49_api():
    """A parte sem navegador do smoke: login e as listas pelo Caddy, e o /admin/logs com linhas do Java."""
    t = login()
    for rota in ("/api/conversas", "/api/numeros", "/api/agentes", "/api/logs"):
        s, b, _ = pelo_caddy("GET", rota, token=t)
        exigir(s == 200, f"{rota}: {s}")
    s, b, _ = pelo_caddy("GET", "/api/logs?limite=50", token=t)
    exigir(b.count("{") > 1, "sem linhas de log do Java")
    exigir(pelo_caddy("GET", "/admin/entrar")[0] == 200, "/admin/entrar")
    return "login, conversas, numeros, agentes e logs 200 pelo Caddy; /admin/entrar 200 (navegador: smoke_painel.py, no PC)"


def ca51():
    j = cid("java", "assistente-java")
    rc, o = d(f"exec {j} curl -sS -m 5 https://1.1.1.1", guardar=False)
    exigir(rc != 0, "o Java alcancou 1.1.1.1")
    rc, o = d("run --rm --network homolog_publica python:3.13-slim python -c \"import urllib.request;urllib.request.urlopen('http://1.1.1.1',timeout=5)\"", guardar=False)
    exigir(rc != 0, "a rede publica alcancou 1.1.1.1")
    internas = {}
    for n in d("network ls --format '{{.Name}}'", guardar=False)[1].split():
        if n in ("bridge", "host", "none"):
            continue
        internas[n] = d(f"network inspect -f '{{{{.Internal}}}}' {n}", guardar=False)[1].strip()
    fora = [n for n, v in internas.items() if v != "true" and n != "homolog_publica"]
    exigir(not fora, f"redes nao internas: {fora}")
    exigir(internas.get("homolog_publica") == "false", "a rede publica deveria ser a unica externa")
    pub = d("ps --format '{{.Names}} {{.Ports}}'", guardar=False)[1]
    return f"curl 1.1.1.1 falha; redes internas {sorted(internas)}; so {', '.join(n for n, v in internas.items() if v != 'true')} nao e internal"


def ca45():
    cp = Path("/homolog-estado")
    envios_antes = json.loads(http("GET", EVO + "/_homolog/envios")[1])
    s, b, _ = postar_mensagem("mensagem gravada pelo Java antes da volta", "HOMOLOG-JAVA-2")
    exigir(s == 200, "webhook")
    t = login()
    esperar(lambda: "antes da volta" in pelo_caddy("GET", "/api/conversas/1/mensagens", token=t)[1], 40, 2, "mensagem no Java")
    coletar_logs("java antes da volta")
    t0 = time.time()
    rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh volta", {"DEPLOY_INTERVALO": "3"})
    MEDIDAS["volta_s"] = round(time.time() - t0)
    exigir(rc == 0 and "ESTADO=python" in o, f"volta rc={rc}:\n{o[-1500:]}")
    logs = cpy("logs assistente", guardar=False)[1]
    exigir("mais novo" not in logs.lower(), "Python reclamou de banco mais novo")
    exigir(saude(cid("python", "assistente")) == "healthy", "Python nao healthy")
    t = login()
    exigir("antes da volta" in pelo_caddy("GET", "/api/conversas/1/mensagens", token=t)[1], "mensagem do Java sumiu no Python")
    envios = json.loads(http("GET", EVO + "/_homolog/envios")[1])
    textos = [(e["numero"], e["texto"]) for e in envios]
    exigir(len(textos) == len(set(textos)), f"sendText repetido: {textos}")
    exigir(not Path(JAVA, ".trocado").exists(), "marcador ficou")
    ak = Path("/home/deploy/.ssh/authorized_keys").read_text()
    exigir("# trocar.sh" not in ak, "chave do CI do Python nao religou")
    rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh ida", {"DEPLOY_INTERVALO": "3"})
    exigir(rc == 0 and "ESTADO=trocado" in o, f"nova ida rc={rc}:\n{o[-800:]}")
    return f"volta em {MEDIDAS['volta_s']} s; Python healthy, sem 'banco mais novo', mensagem do Java visivel; {len(envios)} sendText sem repeticao; nova ida ok"


def ca46():
    http("POST", EVO + "/_homolog/atraso", {"segundos": 10})
    n0 = json.loads(http("GET", EVO + "/_homolog/em_curso")[1])["n"]
    agora = datetime.now(ZoneInfo("America/Sao_Paulo")).strftime("%Y-%m-%dT%H:%M:%S")
    sh(f"cd {JAVA} && docker compose --project-directory {JAVA} --file {JAVA}/deploy/vps/docker-compose.yml exec -T assistente-java "
       f"sqlite3 /dados/memoria.db \"insert into lembrete(conversa_id,jid,texto,disparar_em) select id,jid,'lembrete-homolog','{agora}' from conversa limit 1\"")
    esperar(lambda: json.loads(http("GET", EVO + "/_homolog/em_curso")[1])["n"] > n0, 75, 1, "o lembrete entrar em disparo")
    j = cid("java", "assistente-java")
    t0 = time.time()
    rc, o = d(f"stop {j}", timeout=120)
    dur = round(time.time() - t0, 1)
    codigo = d(f"inspect -f '{{{{.State.ExitCode}}}}' {j}", guardar=False)[1].strip()
    exigir(dur < 75, f"stop demorou {dur}s")
    exigir(codigo != "137", "saiu com 137 (SIGKILL)")
    cj("up -d --no-deps assistente-java")
    esperar(lambda: saude(cid("java", "assistente-java")) == "healthy", 90, 2, "Java de volta")
    marcado = db_py("select disparado_em from lembrete where texto='lembrete-homolog'", compose="java")
    exigir(marcado and marcado != "|", f"lembrete nao marcado: {marcado!r}")
    t = login()
    s, b, _ = pelo_caddy("GET", "/api/logs?limite=300&busca=desligamento", token=t)
    s2, b2, _ = pelo_caddy("GET", "/api/logs?limite=300", token=t)
    exigir("esligamento" in b2 or "esligando" in b2 or "hutdown" in b2, "sem linhas do desligamento no log_servidor")
    http("POST", EVO + "/_homolog/atraso", {"segundos": 0})
    return f"stop em {dur} s, saida {codigo}, lembrete marcado ({marcado}), linhas do desligamento no log_servidor"


def ca53_forcada():
    """Forcando a pre-condicao com o banco na 18: o Java nao fica saudavel e a volta automatica corre. (O Python recusa
    um banco mais novo, entao a volta automatica nao consegue religa-lo: sai com 2 e o teste conserta.)"""
    coletar_logs("java antes do 53b")
    if Path(JAVA, ".trocado").exists():
        rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh volta", {"DEPLOY_INTERVALO": "3"})
        exigir(rc == 0, "volta para preparar o 53b: " + o[-400:])
    rc, o = _editar_schema("insert into schema_migracao(versao,nome,aplicada_em) values (18,'futura','2026-11-22T00:00:00')")
    exigir(rc == 0, o[-300:])
    h18 = sha_do_banco()
    l18 = sha_logico()
    rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh ida", {"DEPLOY_INTERVALO": "2", "DEPLOY_TENTATIVAS": "15", "HOMOLOG_FORCAR_SCHEMA": "17"})
    MEDIDAS["ca53_rc"] = rc
    exigir(rc in (1, 2), f"rc={rc}\n{o[-800:]}")
    exigir("troca desfeita" in o or "a volta falhou" in o, "sem a volta automatica: " + o[-600:])
    exigir(not Path(JAVA, ".trocado").exists(), "marcador criado")
    h_fim = sha_do_banco()
    l_fim = sha_logico()
    # conserta (so o teste): tira a versao 18 por um container descartavel, com a pilha parada, e religa o Python
    cpy("down")  # o Python reinicia em loop contra o banco mais novo: para antes de consertar
    d("run --rm -v assistente_dados:/dados python:3.13-slim python -c "
      "\"import sqlite3;c=sqlite3.connect('/dados/memoria.db');c.execute('delete from schema_migracao where versao=18');c.commit()\"")
    rc2, o2 = sh(f"{JAVA}/deploy/vps/trocar.sh volta", {"DEPLOY_INTERVALO": "3"})
    exigir(rc2 == 0, "volta de recuperacao: " + o2[-500:])
    exigir(l_fim == l18, "o conteudo do banco mudou na ida desfeita")
    return (f"schema 18 forcado: Java nao ficou saudavel e a volta automatica correu (rc={rc}); SHA-256 do CONTEUDO do banco "
            f"IGUAL antes e depois da ida desfeita (o do arquivo {'e igual' if h_fim == h18 else 'muda: o desligamento do Python faz o checkpoint do WAL'}); volta manual religou o Python")


def coletar_logs(rotulo: str):
    """Guarda os logs das pilhas (que sao apagados no `down`) e o log_servidor do banco, para o CA18.47."""
    for nome, comp in (("python", cpy), ("java", cj)):
        rc, o = comp("logs --no-color", guardar=False)
        SAIDAS.append(f"[{rotulo} compose logs {nome}]\n{o}")
    rc, o = d("run --rm -v assistente_dados:/dados:ro python:3.13-slim python -c "
              "\"import sqlite3;c=sqlite3.connect('file:/dados/memoria.db?mode=ro',uri=True);"
              "print('\\n'.join(str(r) for r in c.execute('select * from log_servidor')))\"", guardar=False)
    SAIDAS.append(f"[{rotulo} log_servidor]\n{o}")


def ca47():
    """Sem segredos nos logs do compose, no log_servidor e na saida dos scripts."""
    coletar_logs("final")
    segredos = {k: SEGREDOS[k] for k in ("JWT_SECRET", "WEBHOOK_SECRET", "ADMIN_PASSWORD", "PAINEL_MASTER_SECRET", "CENTRAL_TOKEN",
                                         "ANTHROPIC_API_KEY", "HC_NUMEROS_URL", "AUTHENTICATION_API_KEY", "POSTGRES_PASSWORD")}
    segredos["token-webhook"] = token_webhook()
    texto = "\n".join(SAIDAS)
    achados = [k for k, v in segredos.items() if v and v in texto]
    exigir(len(texto) > 5000, "pouco texto para varrer: " + str(len(texto)))
    exigir(not achados, "SEGREDO VAZADO: " + ", ".join(achados))
    insp = MEDIDAS.get("logconfig_java", "")
    exigir('"max-size":"10m"' in insp and '"max-file":"5"' in insp, "rotacao dos logs: " + insp)
    return (f"{len(segredos)} valores procurados em {len(texto)} bytes (saida dos scripts, compose logs das duas pilhas, "
            f"log_servidor), nenhum achado; json-file max-size 10m x 5")


def ca40_rss():
    j = cid("java", "assistente-java")
    MEDIDAS["rss_java_roteiro_mb"] = rss_kb(j) // 1024
    MEDIDAS["rss_transcritor_final_mb"] = rss_kb(cid("java", "transcritor")) // 1024


ORDEM = [
    ("CA18.52", ca52), ("CA18.53", ca53), ("CA18.44", ca44), ("CA18.40", ca40), ("CA18.41", ca41), ("CA18.42", ca42),
    ("CA18.43", ca43), ("CA18.48", ca48), ("CA18.49", ca49_api), ("CA18.50", ca50), ("CA18.51", ca51),
    ("CA18.46", ca46), ("CA18.45", ca45), ("CA18.53b", ca53_forcada), ("CA18.47", ca47),
]


# Quem precisa do Java no ar (ida feita) ou do estado deixado por outro CA
DEPENDE = {"CA18.40": "CA18.44", "CA18.41": "CA18.44", "CA18.42": "CA18.44", "CA18.43": "CA18.44", "CA18.48": "CA18.44",
           "CA18.49": "CA18.44", "CA18.50": "CA18.44", "CA18.51": "CA18.44", "CA18.46": "CA18.44", "CA18.45": "CA18.44",
           "CA18.53b": "CA18.45", "CA18.44": "CA18.52"}


def main(argv):
    so = set(argv[argv.index("--so") + 1].split(",")) if "--so" in argv else None
    if "--ate-semear" not in argv:
        pass
    t0 = time.time()
    try:
        preparar_vps()
        semear_python()
        MEDIDAS["rss_java_parado_mb"] = None
    except Exception as e:
        print("FALHA NO PREPARO:", type(e).__name__, e)
        return 2
    falhou = set()
    for nome, fn in ORDEM:
        if so and nome not in so:
            continue
        t = time.time()
        if DEPENDE.get(nome) in falhou:
            RESULTADOS.append((nome, "PULADO", 0.0, f"depende do {DEPENDE[nome]}, que falhou"))
            falhou.add(nome)
            print(f"{nome:10} PULADO", flush=True)
            continue
        try:
            det = fn()
            RESULTADOS.append((nome, "PASSOU", time.time() - t, det or ""))
        except Exception as e:  # um CA que falha nao impede os outros de rodarem
            RESULTADOS.append((nome, "FALHOU", time.time() - t, f"{type(e).__name__}: {e}"[:900]))
            falhou.add(nome)
        print(f"{RESULTADOS[-1][0]:10} {RESULTADOS[-1][1]:7} {RESULTADOS[-1][2]:6.1f}s  {RESULTADOS[-1][3][:200]}", flush=True)
    print("\nMATRIZ")
    for nome, res, seg, det in RESULTADOS:
        print(f"| {nome} | {res} | {seg:.0f} s | {det[:160]} |")
    print("\nMEDIDAS", json.dumps(MEDIDAS, ensure_ascii=False))
    print(f"total {time.time() - t0:.0f} s")
    return 0 if all(r[1] == "PASSOU" for r in RESULTADOS) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
