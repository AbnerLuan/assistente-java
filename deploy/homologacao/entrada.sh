#!/bin/bash
# Entrada da vps-falsa: sobe o dockerd interno, fecha a saida para fora (nada de rede externa), carrega as imagens e
# espalha as pastas que o preparar.py deixou em /estado. Depois fica de pe, esperando o `docker exec ... verificar.py`.
set -eu
# cgroup v2 em dind: tira os processos da raiz e liga os controladores (o que o entrypoint do docker:dind faz)
if [[ -f /sys/fs/cgroup/cgroup.controllers ]]; then
    mkdir -p /sys/fs/cgroup/init
    xargs -rn1 < /sys/fs/cgroup/cgroup.procs > /sys/fs/cgroup/init/cgroup.procs || true
    sed -e 's/ / +/g' -e 's/^/+/' < /sys/fs/cgroup/cgroup.controllers > /sys/fs/cgroup/cgroup.subtree_control || true
fi
dockerd --host=unix:///var/run/docker.sock --storage-driver=overlay2 >/var/log/dockerd.log 2>&1 &
for _ in $(seq 1 60); do docker info >/dev/null 2>&1 && break; sleep 1; done
docker info >/dev/null 2>&1 || { cat /var/log/dockerd.log; exit 1; }
# Nada sai para fora: so conexao nova pelo eth0 e barrada (as respostas das portas publicadas passam)
iptables -I DOCKER-USER -o eth0 -m conntrack --ctstate NEW -j DROP
if [[ ! -f /var/lib/homolog-pronta ]]; then
    for t in /estado/imagens-*.tar; do docker load -i "$t"; done
    docker tag homolog/assistente-py:2615734 assistente:latest
    install -d -o deploy -g deploy /opt/assistente /opt/caddy-sites /var/backups/assistente /homolog-estado
    tar -x -C /opt/assistente -f /estado/python.tar
    chmod +x /opt/assistente/deploy/*.sh
    # A "origin" do Java: um bare local; o /opt/assistente-java e um clone dele, como na VPS
    git init -q --bare -b main /srv/origem-java.git
    mkdir /tmp/java && tar -x -C /tmp/java -f /estado/java.tar
    G="git -C /tmp/java -c user.name=homolog -c user.email=h@homolog"
    $G init -q -b main && $G add -A && $G commit -q -m homologacao
    SHA=$(git -C /tmp/java rev-parse HEAD)
    git -C /tmp/java send-pack /srv/origem-java.git --all
    rm -rf /tmp/java
    echo "$SHA" > /homolog-estado/sha
    # O "pull" do GHCR e falso: as imagens ja entram com o nome do registro e o sha (ver bin/docker)
    docker tag homolog/assistente-java:local "ghcr.io/abnerluan/assistente-java:$SHA"
    docker tag homolog/assistente-transcritor:local "ghcr.io/abnerluan/assistente-java-transcritor:$SHA"
    git clone -q /srv/origem-java.git /opt/assistente-java
    chown -R deploy:deploy /opt/assistente /opt/assistente-java /homolog-estado /srv/origem-java.git
    touch /var/lib/homolog-pronta
fi
echo "vps-falsa pronta"
exec sleep infinity
