# Spec 18g: runner self-hosted do GitHub Actions (Linux) com as ferramentas que a esteira usa nos jobs hospedados.
# Versão do runner fixa; o runner se atualiza sozinho quando o GitHub exigir.
FROM ghcr.io/actions/actions-runner:2.329.0

USER root
RUN apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        git curl jq openssh-client python3 python3-venv openssl unzip ca-certificates tar gzip \
    && ln -sf /usr/bin/python3 /usr/local/bin/python \
    && rm -rf /var/lib/apt/lists/*

# Docker CLI e buildx copiados da imagem oficial (o daemon é o do host, via docker.sock)
COPY --from=docker:27-cli /usr/local/bin/docker /usr/local/bin/docker
COPY --from=docker:27-cli /usr/local/libexec/docker/cli-plugins/docker-buildx /usr/local/lib/docker/cli-plugins/docker-buildx

COPY --chmod=755 entrypoint.sh /entrypoint.sh
USER runner
ENTRYPOINT ["/entrypoint.sh"]
