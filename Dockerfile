# Imagem do Assistente em Java (spec 18c, D2). Construída só no GitHub Actions (job `publicar`); a VPS nunca constrói.
# Spec 20b: o painel (frontend/) e os guias (docs/guias/) moram neste repo; o build usa só o contexto, sem contexto nomeado.

# --- 1. Painel: o build do Angular sai em /app/static (outputPath "../static") ---
FROM node:24-slim AS angular
WORKDIR /app/frontend
COPY frontend/ ./
RUN npm ci --no-audit --no-fund && npx ng build

# --- 2. Build do Java: os testes já rodaram no job `backend` ---
# Spec acelerar-esteira: imagem oficial com o Maven da MESMA versão do wrapper (.mvn/wrapper/maven-wrapper.properties) e Java 25; o
# o wrapper (mvnw) baixava o Maven do Maven Central a cada build (HTTP 429 na CI). O test_imagem.py confere que as versões andam juntas.
FROM maven:3.10.0-eclipse-temurin-25 AS build
# O rótulo do Flyway vem do CI (scripts/ci_rotulo_flyway.py); aqui só se confere que é a maior migração do db/migration
ARG FLYWAY_ROTULO
WORKDIR /src
COPY .mvn/ .mvn/
COPY pom.xml ./
# Dependências numa camada própria (repo local /deps, fora do cache mount): o cache do buildx no GitHub (type=gha, mode=max) guarda
# esta camada enquanto o pom.xml não muda, e o build deixa de baixar tudo do Maven Central a cada deploy (HTTP 429 na CI)
RUN mvn -q -B -Dmaven.repo.local=/deps dependency:go-offline
COPY src/ src/
RUN maior=$(ls src/main/resources/db/migration | sed -n 's/^V\([0-9][0-9]*\)__.*\.sql$/\1/p' | sort -n | tail -1) \
    && [ -n "$maior" ] && [ "$FLYWAY_ROTULO" = "$maior" ] \
    || { echo "ERRO: --build-arg FLYWAY_ROTULO=${FLYWAY_ROTULO:-<vazio>} não é a maior migração (${maior:-?}); use \$(python scripts/ci_rotulo_flyway.py)"; exit 1; }
RUN mvn -q -B -Dmaven.repo.local=/deps package -DskipTests \
    && mkdir /app \
    && cp target/assistente-*.jar /app/assistente.jar

# --- 3. Final: só JRE, usuário não-root (uid 1000, o mesmo do Python: o volume assistente_dados serve sem chown) ---
FROM eclipse-temurin:25-jre
ARG REVISION=desconhecida
ENV DOCS_DIR=/app/docs
ENV PAINEL_DIR=/app/static
ENV SERVER_PORT=8000
ENV JAVA_TOOL_OPTIONS="-Xmx320m -Xss512k -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=48m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:+ExitOnOutOfMemoryError"
# A base Ubuntu 24.04 já traz o usuário "ubuntu" com uid 1000: sai antes de criar o app
RUN userdel -r ubuntu
RUN useradd --uid 1000 --create-home --shell /usr/sbin/nologin app
RUN apt-get update && apt-get install -y --no-install-recommends curl sqlite3 && rm -rf /var/lib/apt/lists/*
RUN mkdir -p /dados /app/docs /app/static && chown app:app /dados
WORKDIR /app
COPY --from=build /app/assistente.jar /app/assistente.jar
COPY --from=angular /app/static/ /app/static/
COPY docs/guias/guia.md docs/guias/guia-atendimento.md docs/guias/contrato-gateway-empresa.md /app/docs/
LABEL org.opencontainers.image.revision=$REVISION
# Spec F1c, D8: a imagem fala com o PostgreSQL (o SQLite só existe no migrador). O atualizar-java.sh migra a instalação que ainda
# está no SQLite quando vê este label; a imagem anterior (sem ele) segue sendo a da volta
LABEL br.com.confirmia.banco="pg1"
# Spec F2a: a maior versão do Flyway que a imagem traz (db/migration). O rollback do atualizar-java.sh compara com a do banco; sem o label, conta como 3
# (a F1c). Spec acelerar-esteira: vem do build-arg (derivado do maior V*__*.sql pelo CI); ninguém atualiza à mão
ARG FLYWAY_ROTULO
LABEL br.com.confirmia.flyway=$FLYWAY_ROTULO
USER app
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 CMD curl -fsS -m 4 http://127.0.0.1:8000/saude || curl -fsS -m 4 http://127.0.0.1:8000/
ENTRYPOINT ["java", "-jar", "/app/assistente.jar"]
