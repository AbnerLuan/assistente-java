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
import threading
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


def sha_logico(volume: str = "assistente_dados") -> str:
    """SHA-256 do CONTEUDO do banco, sem o log_servidor (as duas pilhas gravam nele ao subir) (dump SQL de uma copia com o WAL; o original nunca e aberto de escrita)."""
    codigo = ("import sqlite3,hashlib,shutil,glob,os;os.makedirs('/t');"
              "[shutil.copy(f,'/t') for f in glob.glob('/dados/memoria.db*')];"
              "c=sqlite3.connect('/t/memoria.db');h=hashlib.sha256();"
              "[h.update(l.encode()) for l in c.iterdump() if 'log_servidor' not in l[:40] and 'atendimento_vivo_em' not in l];print(h.hexdigest())")
    rc, o = d(f"run --rm -v {volume}:/dados:ro python:3.13-slim python -c \"{codigo}\"", guardar=False)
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
    # spec 19b: a chave PUBLICA do age no .env do PESSOAL (o backup cifrado); a privada fica so na pasta da homologacao
    sh(f"test -f {IDENTIDADE_AGE} || age-keygen -o {IDENTIDADE_AGE} >/dev/null 2>&1")
    recipiente = re.search(r"public key: (age1\w+)", Path(IDENTIDADE_AGE).read_text()).group(1)
    sh(f"printf 'BACKUP_AGE_RECIPIENT=%s\n' {recipiente} >> /opt/assistente/.env")
    # o .env.atendimento do atendimento do PYTHON (a variante nuvem); o do Java so entra no CA19.20, como o dono o copiaria
    SEG_ATEND.update(env_do_texto(texto_env_atendimento("nuvem")))
    instalar_env_atendimento("/opt/assistente/.env.atendimento", "nuvem")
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
    # o ponto de montagem do estado do Caddy (spec 19b, override-java.yml): a pasta existe antes do primeiro `up`, e e do deploy
    sh(f"install -d {JAVA}/deploy/vps/caddy/estado")
    # (o .env.atendimento do Java so e copiado no CA19.20)
    # (a Evolution falsa roda conectada; o volume do atendimento nasce do atendimento do Python, com banco de verdade)
    # crontab e authorized_keys sinteticos (o trocar.sh os edita, D14)
    sh("install -d -m 700 ~/.ssh && printf '%s\\n' "
       "'command=\"/opt/assistente/deploy/atualizar.sh\",no-pty ssh-ed25519 AAAAhomologpython ci-python' "
       "'command=\"/opt/assistente-java/deploy/vps/atualizar-java.sh\",no-pty ssh-ed25519 AAAAhomologjava ci-java' "
       "> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys")
    sh("printf '%s\\n' '*/5 * * * * /opt/assistente/deploy/monitorar.sh >> /var/backups/assistente/monitor.log 2>&1' "
       "'30 3 * * * /opt/assistente/deploy/backup.sh' | crontab -")
    rc, o = cpy("up -d")
    exigir(rc == 0, "up do Python: " + o[-400:])
    esperar(lambda: all(saude(cid("python", s)) == "healthy" for s in ("assistente", "atendimento", "evolution", "postgres", "redis")), 150, 3,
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
    # o atendimento do Python esta de pe (o backup da ida o exige): o arquivo muda no `down` dele (checkpoint do WAL). Antes da ida
    # vale o CONTEUDO logico do banco; o SHA-256 do arquivo parado e fixado logo depois da ida e conferido de novo no CA19.20
    atend_antes = conteudo_volume("assistente_dados_atendimento")
    exigir("memoria.db" in atend_antes, "volume do atendimento sem conteudo")
    logico_atend_antes = sha_logico("assistente_dados_atendimento")
    PY_ATEND["conversas"] = len(json.loads(atend("GET", "/api/atendimento/conversas", token=login_atend())[1]))  # o que o Java deve listar (CA19.20)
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
    exigir(sha_logico("assistente_dados_atendimento") == logico_atend_antes, "o conteudo do banco do atendimento mudou na ida")
    MEDIDAS["_atend_antes_ida"] = conteudo_volume("assistente_dados_atendimento")
    Path("/homolog-estado/atend_antes_ida.txt").write_text(MEDIDAS["_atend_antes_ida"])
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
    exigir(bruto == esperado.replace(b"\r\n", b"\n"), "o guia nao e o texto de docs/guias/guia.md (Python 2615734)")
    exigir(pelo_caddy("GET", "/api/docs/integracao", token=t)[0] == 404, "/api/docs/integracao deveria dar 404")
    return f"/api/docs = guia.md de 2615734 ({len(bruto)} bytes), LF, sem BOM; /api/docs/integracao 404"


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
    # o "java" com o profile do atendimento: sem ele o compose nao lista o assistente-java-atendimento (spec 19b, CA19.27)
    for nome, comp in (("python", cpy), ("java", cj), ("java-atendimento", cja)):
        rc, o = comp("logs --no-color", guardar=False)
        SAIDAS.append(f"[{rotulo} compose logs {nome}]\n{o}")
    if d(f"volume ls -q --filter name={VOL_ATEND}", guardar=False)[1].strip() and not cid_atend_rodando():
        # com o atendimento parado a copia e segura; ligado, a leitura vem do proprio container
        SAIDAS.append(f"[{rotulo} log_servidor do atendimento]\n" + sql_volume(VOL_ATEND, "select * from log_servidor"))
    elif cid_atend():
        SAIDAS.append(f"[{rotulo} log_servidor do atendimento]\n" + sql_atend_vivo("select * from log_servidor"))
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


def ca27():
    """Logs sem segredo (spec 19b): nem o compose logs (com o profile do atendimento), nem o log_servidor dos dois bancos, nem a saida dos
    scripts trazem os valores sinteticos do .env.atendimento (as duas variantes) nem os tokens dos webhooks atend-*."""
    coletar_logs("final 19b")
    segredos = {}
    for variante, valores in (("nuvem", SEG_ATEND), ("gateway", SEG_ATEND_GATEWAY)):
        for k in ("WEBHOOK_SECRET", "JWT_SECRET", "ADMIN_PASSWORD", "PAINEL_MASTER_SECRET", "ATENDIMENTO_LLM_AUTH_VALOR",
                  "ATENDIMENTO_GATEWAY_CLIENT_ID", "ATENDIMENTO_GATEWAY_CLIENT_SECRET", "ATENDIMENTO_GATEWAY_CHAVE",
                  "ATENDIMENTO_GATEWAY_RETORNO_TOKEN", "HC_NUMEROS_URL", "ANTHROPIC_API_KEY", "EVOLUTION_KEY"):
            if valores.get(k):
                segredos[f"{variante}:{k}"] = valores[k]
    for inst in ("atend-a", "atend-b"):
        segredos[f"token-webhook-{inst}"] = token_atend(inst)
    texto = "\n".join(SAIDAS)
    exigir("compose logs java-atendimento" in texto and "log_servidor do atendimento" in texto, "faltam os logs do atendimento na varredura")
    exigir(texto.count("Webhook da instância atend-") > 0 or "atend-" in texto, "os logs do atendimento nao tem nenhuma linha do roteiro")
    achados = [k for k, v in segredos.items() if v and v in texto]
    exigir(len(texto) > 20000, "pouco texto para varrer: " + str(len(texto)))
    exigir(not achados, "SEGREDO VAZADO: " + ", ".join(achados))
    return f"{len(segredos)} valores do .env.atendimento e tokens atend-* procurados em {len(texto)} bytes (scripts, compose logs, log_servidor): nenhum achado"


def ca40_rss():
    j = cid("java", "assistente-java")
    MEDIDAS["rss_java_roteiro_mb"] = rss_kb(j) // 1024
    MEDIDAS["rss_transcritor_final_mb"] = rss_kb(cid("java", "transcritor")) // 1024


# ---------- spec 19b: o ATENDIMENTO do Java ----------
ATEND_HOST = "atendimento.homolog"
VOL_ATEND = "assistente_dados_atendimento"
SERVICO_ATEND = "assistente-java-atendimento"
ATEND_SH = f"{JAVA}/deploy/vps/atendimento.sh"
ATEND_ENV = f"{JAVA}/.env.atendimento"
IDENTIDADE_AGE = "/homolog-estado/age-identidade.txt"
BACKUPS = Path("/var/backups/assistente")
JID_CLIENTE_A = "5500000000101@s.whatsapp.net"
JID_CLIENTE_B = "5500000000102@s.whatsapp.net"
SEG_ATEND: dict = {}  # os valores sinteticos do .env.atendimento (variante nuvem), para a varredura do CA19.27
SEG_ATEND_GATEWAY: dict = {}  # os da variante gateway
PY_ATEND: dict = {}  # o que o atendimento do PYTHON respondeu antes da ida: a referencia dos CA19.21 e CA19.22
RSS19: dict = {}
RODADA = str(int(time.time()))  # ids e textos novos a cada execucao: o dedupe do webhook nao esconde uma repeticao


def env_do_texto(texto: str) -> dict:
    return {k: v for k, v in (l.split("=", 1) for l in texto.splitlines() if l and not l.startswith("#") and "=" in l)}


def texto_env_atendimento(variante: str) -> str:
    """A variante "nuvem" (atendimento.env) ou "gateway" (atendimento-gateway.env), com os dois valores do PESSOAL que o dono
    copiaria (EVOLUTION_KEY e PAINEL_MASTER_SECRET) no lugar dos marcadores."""
    texto = (HOMOLOG / ("atendimento.env" if variante == "nuvem" else "atendimento-gateway.env")).read_text()
    for marcador, nome in (("__EVOLUTION_KEY__", "EVOLUTION_KEY"), ("__PAINEL_MASTER_SECRET__", "PAINEL_MASTER_SECRET")):
        texto = texto.replace(marcador, SEGREDOS[nome])
    return texto


def instalar_env_atendimento(destino: str, variante: str):
    """O `install -m 600` do runbook (CA19.14): o dono copia o arquivo; nenhum script o cria."""
    tmp = Path(f"/homolog-estado/.atend-{variante}.env")
    tmp.write_text(texto_env_atendimento(variante))
    tmp.chmod(0o644)
    rc, o = sh(f"install -m 600 {tmp} {destino}")
    tmp.unlink()
    exigir(rc == 0, "install do .env.atendimento: " + o)


def cja(args: str, **kw):
    """O compose do Java com o profile do atendimento (o .env do PESSOAL nao o liga: so o marcador e o atendimento.sh)."""
    return cj("--profile atendimento-java " + args, **kw)


def cid_atend() -> str:
    rc, o = cja(f"ps -q {SERVICO_ATEND}", guardar=False)
    return o.strip().splitlines()[0] if o.strip() else ""


def atendimento(sub: str, extra_env: dict | None = None, timeout: int = 900):
    return sh(f"{ATEND_SH} {sub}", {"DEPLOY_INTERVALO": "2", **(extra_env or {})}, timeout=timeout)


def marcador_atend() -> str:
    arq = Path(JAVA, ".atendimento")
    return arq.read_text().split()[0] if arq.exists() else "desligado"


def estado_caddy_atend() -> str:
    atual = Path(JAVA, "deploy/vps/caddy/estado/atendimento.caddy")
    if not atual.exists():
        return "ausente"
    for nome in ("fechado", "aberto"):
        if atual.read_bytes() == Path(JAVA, f"deploy/vps/caddy/atendimento-{nome}.caddy").read_bytes():
            return nome
    return "desconhecido"


def token_atend(instancia: str) -> str:
    dig = hmac.new(SEG_ATEND["WEBHOOK_SECRET"].encode(), instancia.encode(), hashlib.sha256).digest()
    return base64.urlsafe_b64encode(dig).rstrip(b"=").decode()


def payload_atend(instancia, jid, msg_id, texto="oi", audio=False):
    msg = {"audioMessage": {"seconds": 3, "mimetype": "audio/ogg"}} if audio else {"conversation": texto}
    return {"event": "messages.upsert", "instance": instancia,
            "data": {"key": {"remoteJid": jid, "fromMe": False, "id": msg_id}, "pushName": "Cliente", "message": msg,
                     "messageType": "audioMessage" if audio else "conversation", "messageTimestamp": int(time.time())}}


def postar_webhook(instancia: str, token: str, payload: dict):
    """A Evolution falsa posta no alias interno http://atendimento:8000/... (o mesmo do Python e do Java). Devolve (status, corpo)."""
    s, b, _ = http("POST", EVO + "/_homolog/postar",
                   {"url": f"http://atendimento:8000/webhook/evolution/{instancia}/{token}", "corpo": payload})
    exigir(s == 200, f"a Evolution falsa nao postou: {s} {b}")
    r = json.loads(b)
    return r["status"], r["corpo"]


def atend(metodo, caminho, corpo=None, token=None, headers=None):
    """O painel do atendimento pelo Caddy (o dominio atendimento.homolog)."""
    return http(metodo, "http://127.0.0.1" + caminho, corpo, ATEND_HOST, token, headers)


def login_atend() -> str:
    s, b, _ = atend("POST", "/api/auth/login", {"senha": SEG_ATEND["ADMIN_PASSWORD"]})
    exigir(s == 200, f"login do atendimento: {s} {b[:200]}")
    return json.loads(b)["token"]


def api_direta(metodo, caminho, corpo=None, token=None):
    """O painel do atendimento por DENTRO do container (o dominio ainda esta em 503): curl no 127.0.0.1:8000."""
    cmd = ["docker", "exec", cid_atend(), "curl", "-s", "-m", "20", "-w", "\n%{http_code}", "-X", metodo,
           "-H", "Content-Type: application/json"]
    if token:
        cmd += ["-H", "Authorization: Bearer " + token]
    if corpo is not None:
        cmd += ["-d", json.dumps(corpo)]
    p = subprocess.run(cmd + ["http://127.0.0.1:8000" + caminho], capture_output=True, text=True, timeout=40)
    corpo_resp, _, status = p.stdout.rpartition("\n")
    return int(status or 0), corpo_resp


def login_direto() -> str:
    s, b = api_direta("POST", "/api/auth/login", {"senha": SEG_ATEND["ADMIN_PASSWORD"]})
    exigir(s == 200, f"login direto no atendimento: {s} {b[:200]}")
    return json.loads(b)["token"]


def conversa_id_de(lista_json: str, numero: str):
    try:
        itens = json.loads(lista_json)
    except ValueError:
        return None
    for item in itens:
        if numero in json.dumps(item):
            return item.get("conversa_id") or item.get("id")
    return None


def sql_volume(volume: str, sql: str) -> str:
    """Le um volume de banco (com o WAL, se houver) numa COPIA: o original so e aberto de leitura. Devolve as linhas, como texto. O SQL
    vai em base64: qualquer aspa dele passa sem quebrar o `python -c`."""
    sql64 = base64.b64encode(sql.encode()).decode()
    codigo = ("import sqlite3,shutil,glob,os,base64;os.makedirs('/t');"
              "[shutil.copy(f,'/t') for f in glob.glob('/dados/memoria.db*')];"
              "c=sqlite3.connect('/t/memoria.db');"
              f"print(chr(10).join('|'.join(str(x) for x in r) for r in c.execute(base64.b64decode('{sql64}').decode())))")
    rc, o = d(f"run --rm --network none -v {volume}:/dados:ro python:3.13-slim python -c \"{codigo}\"", guardar=False)
    exigir(rc == 0, f"sql_volume: {o[-300:]}")
    return o.strip()


def sql_atend_vivo(sql: str) -> str:
    rc, o = cja(f"exec -T {SERVICO_ATEND} sqlite3 -readonly /dados/memoria.db \"{sql}\"", guardar=False)
    return o.strip()


def contagem_json(saida: str) -> dict:
    for linha in reversed(saida.splitlines()):
        if linha.startswith("{") and linha.rstrip().endswith("}"):
            return json.loads(linha)
    raise AssertionError("sem o JSON do contar.sh em: " + saida[-300:])


def contagem_atend_viva() -> dict:
    rc, o = sh(f"{JAVA}/deploy/vps/contar.sh {SERVICO_ATEND}", guardar=False)
    exigir(rc == 0, "contar.sh do atendimento: " + o[-300:])
    return contagem_json(o)


class Sonda(threading.Thread):
    """GET no host do painel (o PESSOAL) a cada 200 ms, guardando (instante, ok)."""

    def __init__(self):
        super().__init__(daemon=True)
        self.amostras: list[tuple[float, bool]] = []
        self._parar = threading.Event()

    def run(self):
        while not self._parar.is_set():
            t = time.time()
            s, b, _ = http("GET", "http://127.0.0.1/", host=PAINEL, timeout=2)
            self.amostras.append((t, s == 200 and "ok" in b))
            time.sleep(max(0, 0.2 - (time.time() - t)))

    def parar(self):
        self._parar.set()
        self.join(5)

    def falhas(self, de=0.0, ate=1e18) -> list[float]:
        return [t for t, ok in self.amostras if not ok and de <= t <= ate]

    def total(self, de=0.0, ate=1e18) -> int:
        return sum(1 for t, _ in self.amostras if de <= t <= ate)


SONDA: Sonda | None = None


def semear_atendimento_python():
    """Antes da ida: o atendimento do PYTHON (o do COMPOSE_PROFILES do .env) ganha dois numeros e grava uma conversa em atend-a; guarda
    o que responde a um token errado e a raiz do dominio (a referencia dos CA19.21 e CA19.22)."""
    SEG_ATEND.update(env_do_texto(texto_env_atendimento("nuvem")))
    SEG_ATEND_GATEWAY.update(env_do_texto(texto_env_atendimento("gateway")))
    t = login_atend()
    for inst, apelido in (("atend-a", "Empresa A"), ("atend-b", "Empresa B")):
        s, b, _ = atend("POST", "/api/numeros", {"instancia": inst, "apelido": apelido}, token=t)
        exigir(s in (201, 409), f"cadastrar {inst}: {s} {b[:200]}")
    ids = {n["instancia"]: n["id"] for n in json.loads(atend("GET", "/api/numeros", token=t)[1])}
    for inst, cfg in (("atend-a", {"modo": "sombra"}), ("atend-b", {"modo": "ia_primeiro", "agrupamento_s": 2})):
        s, b, _ = atend("PUT", f"/api/atendimento/numeros/{ids[inst]}/config", cfg, token=t)
        exigir(s == 200, f"config de {inst}: {s} {b[:200]}")
    st, corpo = postar_webhook("atend-a", token_atend("atend-a"),
                               payload_atend("atend-a", JID_CLIENTE_A, "HOMOLOG-ATEND-1", "oi, sou cliente da empresa A"))
    exigir(st == 200 and '"ok":true' in corpo.replace(" ", ""), f"webhook no atendimento do Python: {st} {corpo}")
    esperar(lambda: "5500000000101" in atend("GET", "/api/atendimento/conversas", token=t)[1], 30, 2, "conversa no atendimento do Python")
    PY_ATEND["token_errado"] = postar_webhook("atend-a", token_webhook("atend-a"), payload_atend("atend-a", JID_CLIENTE_A, "HOMOLOG-ATEND-X"))
    s, b, h = atend("GET", "/")
    exigir(s == 200, f"/ no atendimento do Python: {s}")
    PY_ATEND["cabecalhos"] = {k.lower(): v for k, v in h.items() if k.lower() in (
        "strict-transport-security", "x-content-type-options", "referrer-policy", "content-type")}
    PY_ATEND["sem_server"] = "server" not in {k.lower() for k in h}
    PY_ATEND["raiz"] = b
    PY_ATEND["conversas"] = len(json.loads(atend("GET", "/api/atendimento/conversas", token=t)[1]))
    Path("/homolog-estado/py_atend.json").write_text(json.dumps(PY_ATEND))


SQL_MODOS_ATEND = ("SELECT coalesce(c.modo, 'desligado'), count(*) FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id "
                   "WHERE n.instancia LIKE 'atend-%' AND n.ativo = 1 GROUP BY 1 ORDER BY 1")


def sonda_wal_do_ligar() -> dict:
    """NAO e um CA: mede se a leitura fria do `atendimento.sh` (sqlite3 `immutable=1`, que ignora o -wal) enxerga o que uma queda do
    atendimento do Python deixa so no -wal. Num volume de TESTE (copia do banco, nunca o real): os dois numeros ficam em `sombra` no
    arquivo e um deles vai a `ia_primeiro` so no -wal (o processo sai sem fechar a conexao)."""
    d("volume rm -f homolog_wal_probe", guardar=False)
    d("volume create homolog_wal_probe", guardar=False)
    codigo = ("import sqlite3,shutil,os;shutil.copy('/orig/memoria.db','/dados/memoria.db');c=sqlite3.connect('/dados/memoria.db');"
              "c.execute(\\\"update atendimento_config set modo='sombra'\\\");c.commit();c.execute('pragma journal_mode=wal');"
              "c.execute('pragma wal_autocheckpoint=0');c.execute(\\\"update atendimento_config set modo='ia_primeiro' where numero_id=1\\\");"
              "c.commit();os._exit(0)")
    rc, o = d(f"run --rm -v {VOL_ATEND}:/orig:ro -v homolog_wal_probe:/dados python:3.13-slim python -c \"{codigo}\"", guardar=False)
    exigir(rc == 0, "preparo da sonda do WAL: " + o[-300:])
    arquivos = d("run --rm -v homolog_wal_probe:/dados:ro python:3.13-slim ls /dados", guardar=False)[1].split()
    fria = d(f"run --rm --network none -v homolog_wal_probe:/dados:ro --entrypoint sqlite3 assistente-java:atual "
             f"'file:/dados/memoria.db?immutable=1' \"{SQL_MODOS_ATEND}\"", guardar=False)[1].split()
    verdade = sql_volume("homolog_wal_probe", SQL_MODOS_ATEND).split()
    d("volume rm -f homolog_wal_probe", guardar=False)
    return {"arquivos_do_volume": arquivos, "consulta_fria_immutable": fria, "com_o_wal": verdade, "divergem": fria != verdade}


def ca20():
    """Volume reaproveitado: 503 e o mesmo conteudo depois da ida; as recusas; o ligar; a conversa do Python listada pelo Java."""
    global SONDA
    SONDA = Sonda()
    SONDA.start()
    try:
        MEDIDAS["achado_wal_immutable"] = sonda_wal_do_ligar()
    except Exception as e:  # e so uma medida: nao derruba o CA
        MEDIDAS["achado_wal_immutable"] = f"sonda falhou: {type(e).__name__}: {str(e)[:200]}"
    s, b, _ = pelo_caddy("GET", "/", host=ATEND_HOST)
    exigir(s == 503 and "manuten" in b.lower(), f"atendimento depois da ida: {s} {b}")
    exigir(conteudo_volume(VOL_ATEND) == MEDIDAS["_atend_antes_ida"], "o volume do atendimento mudou entre a parada do Python e a ida")
    sha = hashlib.sha256(MEDIDAS["_atend_antes_ida"].encode()).hexdigest()[:12]
    # recusa 1: sem o .env.atendimento (o dono ainda nao o copiou; numa repeticao do roteiro o da rodada anterior sai)
    sh(f"rm -f {ATEND_ENV}")
    rc, o = atendimento("ligar")
    exigir(rc == 1 and "RECUSADO" in o and ".env.atendimento ausente" in o, f"ligar sem o .env.atendimento: rc={rc} {o[-500:]}")
    exigir(marcador_atend() == "desligado" and not cid_atend(), "o ligar recusado deixou marcador ou container")
    # recusa 2: com o env, mas com o atend-b em ia_primeiro e sem --confirmo-modos
    instalar_env_atendimento(ATEND_ENV, "nuvem")
    antes = sorted(p.name for p in BACKUPS.glob("atendimento-pre-ligar-*"))
    rc, o = atendimento("ligar")
    exigir(rc == 1 and "RECUSADO" in o and "ia_primeiro" in o and "--confirmo-modos" in o, f"ligar sem --confirmo-modos: rc={rc} {o[-500:]}")
    exigir(marcador_atend() == "desligado" and not cid_atend(), "a recusa dos modos deixou marcador ou container")
    exigir(sorted(p.name for p in BACKUPS.glob("atendimento-pre-ligar-*")) == antes, "a recusa gerou backup (devia vir antes dele)")
    # o ligar de verdade
    t0 = time.time()
    Path("/homolog-estado/t_ligar.txt").write_text(str(t0))
    rc, o = atendimento("ligar --confirmo-modos")
    MEDIDAS["ligar_s"] = round(time.time() - t0)
    exigir(rc == 0 and "ESTADO=ligado" in o, f"ligar rc={rc}:\n{o[-1500:]}")
    exigir(marcador_atend() == "ligado" and estado_caddy_atend() == "fechado", f"marcador {marcador_atend()}, caddy {estado_caddy_atend()}")
    novos = sorted(set(p.name for p in BACKUPS.glob("atendimento-pre-ligar-*")) - set(antes))
    exigir(len(novos) == 1, f"backup frio: {novos}")
    exigir(pelo_caddy("GET", "/", host=ATEND_HOST)[0] == 503, "o dominio abriu com o ligar")
    RSS19["parado"] = {"atendimento": rss_kb(cid_atend()) // 1024, "assistente-java": rss_kb(cid("java", "assistente-java")) // 1024,
                       "transcritor": rss_kb(cid("java", "transcritor")) // 1024}
    t = login_direto()
    s, b = api_direta("GET", "/api/atendimento/conversas", token=t)
    exigir(s == 200 and "5500000000101" in b, f"o Java do atendimento nao lista a conversa do Python: {s} {b[:300]}")
    cvs = len(json.loads(b))
    exigir(cvs == PY_ATEND["conversas"], f"conversas: Java {cvs}, Python {PY_ATEND['conversas']}")
    return (f"depois da ida: 503 e volume igual (sha {sha}); recusas (sem .env.atendimento; sem --confirmo-modos, antes do backup); "
            f"ligar em {MEDIDAS['ligar_s']} s, backup {novos[0]}; o Java lista a conversa do Python ({cvs})")


def ca21():
    """Sem trafego publico ate abrir: 503 no dominio, webhook com o token de antes dando 200 {ok:true}, token do PESSOAL como no Python."""
    exigir(pelo_caddy("GET", "/", host=ATEND_HOST)[0] == 503, "dominio com ligado deveria dar 503")
    st, corpo = postar_webhook("atend-a", token_atend("atend-a"),
                               payload_atend("atend-a", JID_CLIENTE_A, f"HOMOLOG-ATEND-2-{RODADA}", f"segunda mensagem {RODADA}, agora pelo Java"))
    exigir(st == 200 and corpo.replace(" ", "") == '{"ok":true}', f"webhook do atend-a: {st} {corpo}")
    st2, corpo2 = postar_webhook("atend-a", token_webhook("atend-a"), payload_atend("atend-a", JID_CLIENTE_A, "HOMOLOG-ATEND-Y"))
    exigir((st2, corpo2) == tuple(PY_ATEND["token_errado"]), f"token do PESSOAL: Java ({st2}, {corpo2}), Python {PY_ATEND['token_errado']}")
    t = login_direto()

    def apareceu():
        cid_ = conversa_id_de(api_direta("GET", "/api/atendimento/conversas", token=t)[1], "5500000000101")
        return f"segunda mensagem {RODADA}, agora pelo Java" in api_direta("GET", f"/api/atendimento/conversas/{cid_}/mensagens", token=t)[1]
    esperar(apareceu, 40, 2, "a mensagem no Java do atendimento")
    return (f"dominio 503; webhook atend-a (token de antes) {st} {corpo}; token do PESSOAL igual ao Python: {st2} {corpo2}; "
            f"a mensagem aparece no painel")


def ca22():
    """Abrir: pelo Caddy, no dominio do atendimento, e o PESSOAL nao pisca no reload."""
    t0 = time.time()
    rc, o = atendimento("abrir")
    t1 = time.time()
    exigir(rc == 0 and "ESTADO=aberto" in o, f"abrir rc={rc}:\n{o[-1500:]}")
    exigir(marcador_atend() == "aberto" and estado_caddy_atend() == "aberto", f"marcador {marcador_atend()}, caddy {estado_caddy_atend()}")
    s, b, h = atend("GET", "/")
    exigir(s == 200 and b == PY_ATEND["raiz"], f"/ : {s} {b}")
    hl = {k.lower(): v for k, v in h.items()}
    exigir("server" not in hl and PY_ATEND["sem_server"], "Server presente")
    for k, v in PY_ATEND["cabecalhos"].items():
        exigir(hl.get(k) == v, f"cabecalho {k}: Java {hl.get(k)!r}, Python {v!r}")
    s, b, _ = atend("GET", "/admin/")
    exigir(s == 200 and "<html" in b.lower(), f"/admin/: {s}")
    exigir(atend("GET", "/api/status")[0] == 401, "/api/status sem token")
    exigir(atend("POST", "/webhook/evolution/atend-a/" + token_atend("atend-a"), {})[0] == 404, "/webhook pelo Caddy deveria dar 404")
    exigir(atend("GET", "/docs")[0] == 404, "/docs")
    s, b, _ = atend("POST", "/gateway/retorno", {})
    exigir(s == 404 and "Not Found" in b, f"/gateway/retorno sem token (modo sincrono, a resposta do Java): {s} {b}")
    grande = subprocess.run(["curl", "-s", "-o", "/dev/null", "-w", "%{http_code}", "-m", "15", "-X", "POST", "-H", f"Host: {ATEND_HOST}",
                             "-H", "Content-Type: application/octet-stream", "--data-binary", "@-", "http://127.0.0.1/gateway/retorno"],
                            input=b"x" * 65 * 1024, capture_output=True, timeout=30).stdout.decode()
    exigir(grande == "413", f"corpo de 65 KB: {grande}")
    falhas = SONDA.falhas(t0 - 0.5, t1 + 0.5)
    amostras = SONDA.total(t0 - 0.5, t1 + 0.5)
    exigir(amostras >= max(3, int((t1 - t0) / 0.5)), f"a sonda quase nao amostrou: {amostras} em {t1 - t0:.1f} s")
    exigir(not falhas, f"o PESSOAL piscou durante o abrir: {len(falhas)} falha(s) em {amostras}")
    glob = _glob_sem_arquivo()
    return_extra = f"; glob sem o arquivo de estado: {glob}"
    return (f"abrir em {t1 - t0:.0f} s; / 200 igual ao do Python, cabecalhos do Python, /admin/ HTML, /api/status 401, /webhook e /docs 404, "
            f"/gateway/retorno sem token {s} (sincrono), 65 KB barrado (413); sonda do PESSOAL: {amostras} amostras, 0 falhas" + return_extra)


def _glob_sem_arquivo() -> str:
    """O `import` do estado e um glob: sem o arquivo (um container antigo relendo o Caddyfile) o validate e o reload passam, o painel e os
    sites dos outros projetos seguem de pe, e o arquivo de volta reabre o dominio. Tira e repoe o arquivo como o git reset nunca o faria."""
    alvo = Path(JAVA, "deploy/vps/caddy/estado/atendimento.caddy")
    guardado = alvo.read_bytes()
    caddy = ["--config", "/etc/caddy/deploy/Caddyfile", "--adapter", "caddyfile"]
    try:
        alvo.unlink()
        rc, o = cj("exec -T caddy caddy validate " + " ".join(caddy), guardar=False)
        exigir(rc == 0, "validate sem o arquivo de estado: " + o[-300:])
        rc, o = cj("exec -T caddy caddy reload " + " ".join(caddy), guardar=False)
        exigir(rc == 0, "reload sem o arquivo de estado: " + o[-300:])
        exigir(http("GET", "http://127.0.0.1/", host=PAINEL)[1] == '{"status":"ok"}', "o painel do PESSOAL caiu sem o arquivo de estado")
        esperar(lambda: "outro-projeto-ok" in http("GET", "http://127.0.0.1/", host="outro.homolog")[1], 20, 2, "o site de outro projeto sem o arquivo")
        s, b, _ = atend("GET", "/")
        exigir(s == 200 and b == "", f"o dominio sem o arquivo deveria ser um site vazio: {s} {b[:80]!r}")
    finally:
        alvo.write_bytes(guardado)
        alvo.chmod(0o644)
        os.chown(alvo, *(lambda p: (p.st_uid, p.st_gid))(alvo.parent.stat()))
        rc, o = cj("exec -T caddy caddy reload " + " ".join(caddy), guardar=False)
    exigir(rc == 0 and atend("GET", "/")[0] == 200 and atend("GET", "/")[1] != "", "o arquivo de volta nao reabriu o dominio")
    return "validate e reload passam, painel e outro.homolog de pe, dominio vazio; arquivo de volta reabre"


def _passe(de_host: str, token: str, para_host: str):
    s, b, _ = http("POST", "http://127.0.0.1/api/auth/passe", None, de_host, token)
    exigir(s == 200 and "#passe=" in b, f"emitir o passe em {de_host}: {s} {b[:120]}")
    passe = json.loads(b)["url"].split("#passe=", 1)[1]
    s, b, _ = http("POST", "http://127.0.0.1/api/auth/passe/trocar", {"passe": passe}, para_host)
    exigir(s == 200, f"trocar o passe em {para_host}: {s} {b[:120]}")
    sessao = json.loads(b)["token"]
    exigir(http("GET", "http://127.0.0.1/api/eu", None, para_host, sessao)[0] == 200, f"a sessao do passe nao vale em {para_host}")


def ca23():
    """Separacao: sessoes, passe nos dois sentidos e a sincronizacao dos webhooks."""
    tp, ta = login(), login_atend()
    exigir(http("GET", "http://127.0.0.1/api/eu", None, PAINEL, ta)[0] == 401, "o token do atendimento valeu no PESSOAL")
    exigir(http("GET", "http://127.0.0.1/api/eu", None, ATEND_HOST, tp)[0] == 401, "o token do PESSOAL valeu no atendimento")
    exigir(http("GET", "http://127.0.0.1/api/eu", None, PAINEL, tp)[0] == 200 and http("GET", "http://127.0.0.1/api/eu", None, ATEND_HOST, ta)[0] == 200,
           "cada token deveria valer no seu painel")
    _passe(PAINEL, tp, ATEND_HOST)
    _passe(ATEND_HOST, ta, PAINEL)
    sets = json.loads(http("GET", EVO + "/_homolog/webhook_sets")[1])
    do_atend = [x for x in sets if x["instancia"].startswith("atend-")]
    do_principal = [x for x in sets if not x["instancia"].startswith("atend-")]
    exigir(do_atend and all(x["base"] == "http://atendimento:8000/webhook/evolution/" + x["instancia"] for x in do_atend),
           f"webhook de atend-* fora do atendimento: {do_atend}")
    exigir(do_principal and all(x["base"] == "http://assistente:8000/webhook/evolution/" + x["instancia"] for x in do_principal),
           f"webhook do principal fora do PESSOAL: {do_principal}")
    ligou = float(Path("/homolog-estado/t_ligar.txt").read_text())  # o instante do primeiro ligar (CA19.20)
    exigir([x for x in do_atend if x["t"] > ligou], "o atendimento do Java nao sincronizou nenhum webhook atend-* no ligar")
    exigir(not [x for x in do_principal if x["t"] > ligou], "o atendimento sincronizou o webhook do principal")
    return (f"tokens trocados dao 401; passe PESSOAL->atendimento e atendimento->PESSOAL abrem sessao; {len(sets)} webhook/set: "
            f"atend-* so em atendimento:8000 ({len(do_atend)}), principal so em assistente:8000 ({len(do_principal)}), nenhum do principal depois do ligar")


def ca24():
    """Desligar e religar (agora com a variante gateway do .env.atendimento)."""
    coletar_logs("atendimento antes do desligar")
    antes = contagem_atend_viva()
    t0 = time.time()
    rc, o = atendimento("desligar", timeout=240)
    t1 = time.time()
    exigir(rc == 0 and "ESTADO=desligado" in o, f"desligar rc={rc}:\n{o[-1000:]}")
    exigir(marcador_atend() == "desligado" and estado_caddy_atend() == "fechado", f"marcador {marcador_atend()}, caddy {estado_caddy_atend()}")
    exigir(not cid_atend(), "o container do atendimento sobrou")
    exigir(pelo_caddy("GET", "/", host=ATEND_HOST)[0] == 503, "dominio depois do desligar deveria dar 503")
    exigir(saude(cid("java", "assistente-java")) == "healthy", "o PESSOAL nao esta healthy")
    exigir(pelo_caddy("GET", "/api/conversas", token=login())[0] == 200, "o PESSOAL nao respondeu")
    rc, o = sh(f"docker run --rm -i --network none -v {VOL_ATEND}:/dados --entrypoint sh assistente-java:atual -s -- /dados/memoria.db < {JAVA}/deploy/vps/contar.sh",
               guardar=False)
    depois = contagem_json(o)
    exigir(depois == antes, f"o volume mudou no desligar: {antes} -> {depois}")
    instalar_env_atendimento(ATEND_ENV, "gateway")
    rc, o = atendimento("ligar --confirmo-modos")
    exigir(rc == 0 and "ESTADO=ligado" in o, f"religar rc={rc}:\n{o[-1500:]}")
    rc, o = atendimento("abrir")
    exigir(rc == 0 and "ESTADO=aberto" in o, f"reabrir rc={rc}:\n{o[-1500:]}")
    exigir(atend("GET", "/")[0] == 200, "/ depois de religar e abrir")
    s, b, _ = atend("POST", "/gateway/retorno", {})
    exigir(s == 401 and b.replace(" ", "") == '{"ok":false}', f"/gateway/retorno sem token (modo gateway): {s} {b}")
    exigir(not SONDA.falhas(t0 - 0.5, t1 + 0.5), "o PESSOAL piscou no desligar")
    todas = SONDA.falhas()
    exigir(not todas, f"o PESSOAL falhou {len(todas)} vez(es) desde o ligar ({SONDA.total()} amostras)")
    return (f"desligar em {t1 - t0:.0f} s: 503, volume com as mesmas contagens, PESSOAL healthy; religado com a variante gateway e aberto "
            f"(/ 200, /gateway/retorno sem token 401 {{ok:false}}); sonda do PESSOAL desde o ligar: {SONDA.total()} amostras, 0 falhas")


def ca28():
    """Memoria (parado, depois do roteiro, depois da descarga ociosa) e o audio de um numero atend-* transcrito pelo transcritor."""
    t = login_atend()
    st, corpo = postar_webhook("atend-a", token_atend("atend-a"), payload_atend("atend-a", JID_CLIENTE_A, f"AUDIO-ATEND-1-{RODADA}", audio=True))
    exigir(st == 200 and corpo.replace(" ", "") == '{"ok":true}', f"webhook do audio: {st} {corpo}")

    def achou():
        cid_ = conversa_id_de(atend("GET", "/api/atendimento/conversas", token=t)[1], "5500000000101")
        return f"transcricao de AUDIO-ATEND-1-{RODADA}" in atend("GET", f"/api/atendimento/conversas/{cid_}/mensagens", token=t)[1]
    esperar(achou, 60, 2, "a transcricao do audio no painel do atendimento")
    tr = cid("java", "transcritor")
    RSS19["roteiro"] = {"atendimento": rss_kb(cid_atend()) // 1024, "assistente-java": rss_kb(cid("java", "assistente-java")) // 1024,
                        "transcritor": rss_kb(tr) // 1024}
    esperar(lambda: re.search(r'"carregado":\s*false', d(f"exec {cid('java', 'assistente-java')} curl -s -m 4 http://transcritor:9000/saude", guardar=False)[1]),
            150, 5, "descarga ociosa (WHISPER_OCIOSO_S=60)")
    RSS19["ocioso"] = {"atendimento": rss_kb(cid_atend()) // 1024, "assistente-java": rss_kb(cid("java", "assistente-java")) // 1024,
                       "transcritor": rss_kb(tr) // 1024}
    limite = int(512 * 0.8)
    for fase, v in RSS19.items():
        exigir(v["atendimento"] < limite, f"RSS do atendimento {fase}: {v['atendimento']} MB (limite {limite} MB)")
    MEDIDAS["rss_19"] = RSS19
    return (f"audio de atend-a transcrito ('transcricao de AUDIO-ATEND-1'); RSS (MB) parado {RSS19['parado']}, roteiro {RSS19['roteiro']}, "
            f"ocioso {RSS19['ocioso']}; atendimento abaixo de {limite} MB (80% de 512m)")


def saude_atend() -> str:
    return saude(cid_atend()) if cid_atend() else ""


def ca29():
    """Backup cifrado ponta a ponta, e o restaurar com as mesmas contagens."""
    antes = {p.name for p in BACKUPS.iterdir()}
    rc, o = sh(f"{JAVA}/deploy/vps/backup.sh")
    exigir(rc == 0, f"backup.sh rc={rc}: {o[-500:]}")
    novos = {p.name for p in BACKUPS.iterdir()} - antes
    atend_age = sorted(n for n in novos if n.startswith("atendimento-") and n.endswith(".tar.gz.age"))
    evo_age = sorted(n for n in novos if n.startswith("evolution-") and n.endswith(".sql.gz.age"))
    exigir(len(atend_age) == 1 and len(evo_age) == 1, f"arquivos novos: {sorted(novos)}")
    exigir(not [n for n in novos if n.endswith((".parcial", ".sql.gz")) or (n.startswith("atendimento-") and n.endswith(".tar.gz"))],
           f"sobrou arquivo aberto ou parcial: {sorted(novos)}")
    for n in atend_age + evo_age:
        exigir((BACKUPS / n).read_bytes().startswith(b"age-encryption.org/"), f"{n} nao e um arquivo do age")
        exigir((BACKUPS / n).stat().st_mode & 0o777 == 0o600, f"modo do {n}")
    arq = BACKUPS / atend_age[0]
    rc, o = sh(f"rm -rf /tmp/bk19 && install -d -m 700 /tmp/bk19 && age -d -i {IDENTIDADE_AGE} {arq} | tar -xz -C /tmp/bk19 ./memoria.db "
               f"&& sqlite3 /tmp/bk19/memoria.db 'pragma integrity_check' && sh {JAVA}/deploy/vps/contar.sh /tmp/bk19/memoria.db")
    exigir(rc == 0 and o.splitlines()[0].strip() == "ok", f"abrir o .age do atendimento: rc={rc} {o[-500:]}")
    do_backup = contagem_json(o)
    sh("rm -rf /tmp/bk19")
    antes_vivo = contagem_atend_viva()
    exigir(do_backup == antes_vivo, f"contagens: backup {do_backup}, banco vivo {antes_vivo}")
    rc, o = sh(f"AGE_IDENTIDADE={IDENTIDADE_AGE} {JAVA}/deploy/vps/restaurar.sh {arq}", timeout=300)
    exigir(rc == 0 and "anterior guardado em /dados/anterior-" in o, f"restaurar rc={rc}:\n{o[-800:]}")
    restaurado = contagem_json(o)
    exigir(restaurado == do_backup, f"contagens depois de restaurar: {restaurado}, esperado {do_backup}")
    esperar(lambda: saude_atend() == "healthy", 90, 2, "o atendimento de volta depois do restaurar")
    return (f"backup.sh: {atend_age[0]} e {evo_age[0]} (cifrados, 600, sem aberto); o .age abre com a identidade sintetica, integrity_check ok, "
            f"contagens iguais ao banco vivo; restaurar.sh devolve as mesmas contagens, anterior guardado")


def ca25():
    """Volta total com o atendimento aberto, e uma nova ida."""
    rc, o = atendimento("conferir")
    exigir(rc == 0, "conferir antes da volta: " + o[-500:])
    st, corpo = postar_webhook("atend-a", token_atend("atend-a"),
                               payload_atend("atend-a", JID_CLIENTE_A, f"HOMOLOG-ATEND-3-{RODADA}", f"mensagem gravada pelo Java do atendimento antes da volta {RODADA}"))
    exigir(st == 200, f"webhook: {st} {corpo}")
    t = login_atend()

    def gravada():
        cid_ = conversa_id_de(atend("GET", "/api/atendimento/conversas", token=t)[1], "5500000000101")
        return f"antes da volta {RODADA}" in atend("GET", f"/api/atendimento/conversas/{cid_}/mensagens", token=t)[1]
    esperar(gravada, 40, 2, "a mensagem no Java do atendimento")
    coletar_logs("atendimento antes da volta total")
    SONDA.parar()
    t0 = time.time()
    rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh volta", {"DEPLOY_INTERVALO": "3"}, timeout=1200)
    MEDIDAS["volta_total_s"] = round(time.time() - t0)
    exigir(rc == 0 and "ESTADO=python" in o, f"volta rc={rc}:\n{o[-1500:]}")
    exigir(marcador_atend() == "desligado", ".atendimento ficou depois da volta")
    exigir(estado_caddy_atend() == "fechado", f"o Caddy ficou '{estado_caddy_atend()}' depois da volta")
    esperar(lambda: saude(cid("python", "atendimento")) == "healthy", 120, 3, "atendimento do Python healthy")
    logs = cpy("logs atendimento", guardar=False)[1]
    exigir("mais novo" not in logs.lower(), "o atendimento do Python reclamou de banco mais novo")
    ta = login_atend()
    cid_ = conversa_id_de(atend("GET", "/api/atendimento/conversas", token=ta)[1], "5500000000101")
    exigir(f"antes da volta {RODADA}" in atend("GET", f"/api/atendimento/conversas/{cid_}/mensagens", token=ta)[1],
           "a mensagem do Java nao aparece no atendimento do Python")
    exigir(atend("GET", "/")[0] == 200, "o dominio do atendimento nao voltou ao Python")
    rc, o = sh(f"{JAVA}/deploy/vps/trocar.sh ida", {"DEPLOY_INTERVALO": "3"}, timeout=1200)
    exigir(rc == 0 and "ESTADO=trocado" in o, f"nova ida rc={rc}:\n{o[-800:]}")
    exigir(pelo_caddy("GET", "/", host=ATEND_HOST)[0] == 503, "depois da nova ida o atendimento deveria dar 503")
    exigir(marcador_atend() == "desligado" and not cid_atend(), "a nova ida subiu o atendimento")
    return (f"volta em {MEDIDAS['volta_total_s']} s: a mensagem do Java aparece no atendimento do Python, sem 'banco mais novo', Caddy no "
            f"fechado, marcador removido; nova ida: atendimento desligado (503)")


def ca26():
    """Desligamento real: um envio do agendador em curso (sendText atrasado em 10 s) e o stop do atendimento."""
    instalar_env_atendimento(ATEND_ENV, "nuvem")
    rc, o = atendimento("ligar --confirmo-modos")
    exigir(rc == 0 and "ESTADO=ligado" in o, f"ligar rc={rc}:\n{o[-1200:]}")
    cont = cid_atend()
    http("POST", EVO + "/_homolog/atraso", {"segundos": 10})
    try:
        n0 = json.loads(http("GET", EVO + "/_homolog/em_curso")[1])["n"]
        st, corpo = postar_webhook("atend-b", token_atend("atend-b"),
                                   payload_atend("atend-b", JID_CLIENTE_B, f"HOMOLOG-ATEND-4-{RODADA}", f"preciso de ajuda com o meu pedido {RODADA}"))
        exigir(st == 200, f"webhook: {st} {corpo}")
        esperar(lambda: json.loads(http("GET", EVO + "/_homolog/em_curso")[1])["n"] > n0, 90, 1, "o agendador entrar em envio (sendText)")
        t_stop = datetime.now(ZoneInfo("America/Sao_Paulo")).replace(tzinfo=None, microsecond=0)
        t0 = time.time()
        rc, o = d(f"stop {cont}", timeout=150)
        dur = round(time.time() - t0, 1)
    finally:
        http("POST", EVO + "/_homolog/atraso", {"segundos": 0})
    codigo = d(f"inspect -f '{{{{.State.ExitCode}}}}' {cont}", guardar=False)[1].strip()
    exigir(dur < 100, f"o stop demorou {dur} s (limite 100 s)")
    exigir(codigo != "137", "saiu com 137 (SIGKILL)")
    pedidos = sql_volume(VOL_ATEND, "select p.id,p.modo,p.enviadas,coalesce(p.erro,''),coalesce(p.descartada_motivo,''),coalesce(p.concluido_em,'') "
                                    "from atendimento_pedido p join conversa c on c.id=p.conversa_id where c.jid like '5500000000102%' order by p.id")
    exigir(pedidos, "nenhum pedido do cliente B")
    ultimo = pedidos.splitlines()[-1].split("|")
    enviado = int(ultimo[2]) >= 1
    interrompido = "interrompido" in (ultimo[3] + ultimo[4])
    exigir(enviado or interrompido, f"o pedido nao terminou enviado nem interrompido: {ultimo}")
    envios = [e for e in json.loads(http("GET", EVO + "/_homolog/envios")[1]) if e.get("instancia") == "atend-b"]
    textos = [(e["numero"], e["texto"]) for e in envios]
    exigir(len(textos) == len(set(textos)), f"sendText repetido: {textos}")
    vivo = sql_volume(VOL_ATEND, "select valor from meta where chave='atendimento_vivo_em'")
    exigir(vivo and datetime.fromisoformat(vivo) >= t_stop, f"batimento nao gravado no stop: {vivo!r} (stop em {t_stop})")
    coletar_logs("atendimento depois do stop real")
    rc, o = atendimento("desligar", timeout=240)
    exigir(rc == 0 and "ESTADO=desligado" in o, f"desligar depois do stop: rc={rc} {o[-600:]}")
    return (f"stop em {dur} s, saida {codigo} (limite 100 s; PIOR_CASO_ATENDIMENTO 85 s); pedido {ultimo[0]}: "
            f"{'enviado' if enviado else 'interrompido'}; {len(textos)} sendText sem repeticao; batimento {vivo}")


def cid_atend_rodando() -> bool:
    c = cid_atend()
    return bool(c) and d(f"inspect -f '{{{{.State.Running}}}}' {c}", guardar=False)[1].strip() == "true"


ORDEM = [
    ("CA18.52", ca52), ("CA18.53", ca53), ("CA18.44", ca44), ("CA18.40", ca40), ("CA18.41", ca41), ("CA18.42", ca42),
    ("CA18.43", ca43), ("CA18.48", ca48), ("CA18.49", ca49_api), ("CA18.50", ca50), ("CA18.51", ca51),
    # spec 19b: o atendimento ligado, aberto, desligado e religado; a memoria e o backup com ele de pe; a volta total; o stop real
    ("CA19.20", ca20), ("CA19.21", ca21), ("CA19.22", ca22), ("CA19.23", ca23), ("CA19.24", ca24), ("CA19.28", ca28),
    ("CA19.29", ca29), ("CA19.25", ca25), ("CA19.26", ca26),
    ("CA18.46", ca46), ("CA18.45", ca45), ("CA18.53b", ca53_forcada), ("CA18.47", ca47), ("CA19.27", ca27),
]


# Quem precisa do Java no ar (ida feita) ou do estado deixado por outro CA
DEPENDE = {"CA19.20": "CA18.44", "CA19.21": "CA19.20", "CA19.22": "CA19.21", "CA19.23": "CA19.22", "CA19.24": "CA19.23",
           "CA19.28": "CA19.24", "CA19.29": "CA19.24", "CA19.25": "CA19.24", "CA19.26": "CA19.25",
           "CA19.27": "CA19.20","CA18.40": "CA18.44", "CA18.41": "CA18.44", "CA18.42": "CA18.44", "CA18.43": "CA18.44", "CA18.48": "CA18.44",
           "CA18.49": "CA18.44", "CA18.50": "CA18.44", "CA18.51": "CA18.44", "CA18.46": "CA18.44", "CA18.45": "CA18.44",
           "CA18.53b": "CA18.45", "CA18.44": "CA18.52"}


def main(argv):
    so = set(argv[argv.index("--so") + 1].split(",")) if "--so" in argv else None
    if "--ate-semear" not in argv:
        pass
    t0 = time.time()
    try:
        if "--sem-preparo" in argv:
            # para repetir CAs sobre o estado que a execucao anterior deixou (so desenvolvimento): le o que o preparo guardou
            global SHA
            SHA = Path("/homolog-estado/sha").read_text().strip()
            SEGREDOS.update(env_do_arquivo(HOMOLOG / "homolog.env"))
            SEG_ATEND.update(env_do_texto(texto_env_atendimento("nuvem")))
            SEG_ATEND_GATEWAY.update(env_do_texto(texto_env_atendimento("gateway")))
            PY_ATEND.update(json.loads(Path("/homolog-estado/py_atend.json").read_text()))
            if Path("/homolog-estado/atend_antes_ida.txt").exists():
                MEDIDAS["_atend_antes_ida"] = Path("/homolog-estado/atend_antes_ida.txt").read_text()
        else:
            preparar_vps()
            semear_python()
            semear_atendimento_python()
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
    print("\nMEDIDAS", json.dumps({k: v for k, v in MEDIDAS.items() if not k.startswith("_")}, ensure_ascii=False))
    print(f"total {time.time() - t0:.0f} s")
    return 0 if all(r[1] == "PASSOU" for r in RESULTADOS) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
