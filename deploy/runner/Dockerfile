# Spec 18g: runner self-hosted do GitHub Actions (Linux) com as ferramentas que a esteira usa nos jobs hospedados.
# Versão do runner fixa; o runner se atualiza sozinho quando o GitHub exigir.
FROM ghcr.io/actions/actions-runner:2.329.0

USER root
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        git curl jq openssh-client python3 python3-venv openssl unzip ca-certificates tar gzip \
    && ln -sf /usr/bin/python3 /usr/local/bin/python \
    && rm -rf /var/lib/apt/lists/*

# Bibliotecas do sistema que o Chromium do Playwright pede (job `painel`: npm run e2e). O job não é root e o runner não tem sudo, então
# `playwright install --with-deps` não funciona aqui: elas entram na imagem (a lista do `playwright install-deps chromium`; os nomes sem
# sufixo t64 servem às duas versões do Ubuntu). O navegador em si o job baixa e guarda em cache.
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        fonts-liberation libnss3 libnspr4 libatk1.0-0 libatk-bridge2.0-0 libcups2 libdrm2 libdbus-1-3 libxkbcommon0 libatspi2.0-0 \
        libxcomposite1 libxdamage1 libxfixes3 libxrandr2 libgbm1 libpango-1.0-0 libcairo2 libasound2 libx11-6 libxcb1 libxext6 \
    && rm -rf /var/lib/apt/lists/*

# Docker CLI e buildx copiados da imagem oficial (o daemon é o do host, via docker.sock)
COPY --from=docker:27-cli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=docker:27-cli /usr/local/libexec/docker/cli-plugins/docker-buildx /usr/local/lib/docker/cli-plugins/docker-buildx

COPY --chmod=755 entrypoint.sh /entrypoint.sh
USER runner
ENTRYPOINT ["/entrypoint.sh"]
