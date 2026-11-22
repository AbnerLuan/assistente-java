# Imagem do Assistente em Java (spec 18c, D2). Construída só no GitHub Actions (job `publicar`); a VPS nunca constrói.
# Contextos nomeados (docker buildx --build-context):
#   painel = a pasta frontend/ do repo Python no commit de deploy/painel-ref
#   guias  = a pasta docs/ do mesmo commit (guia.md, guia-atendimento.md, contrato-gateway-empresa.md)

# --- 1. Painel: o build do Angular sai em /app/static (outputPath "../static") ---
FROM node:24-slim AS angular
WORKDIR /app/frontend
# O contexto `painel` é o frontend/ do repo Python (ou o stub sintético dos PRs sem o secret: só index.html)
COPY --from=painel . ./
RUN if [ -f package.json ]; then npm ci --no-audit --no-fund && npx ng build; \
    else mkdir -p /app/static && cp index.html /app/static/; fi

# --- 2. Build do Java: os testes já rodaram no job `backend` ---
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY src/ src/
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -q -B package -DskipTests \
    && mkdir /app \
    && cp target/assistente-*.jar /app/assistente.jar

# --- 3. Final: só JRE, usuário não-root (uid 1000, o mesmo do Python: o volume assistente_dados serve sem chown) ---
FROM eclipse-temurin:25-jre
ARG REVISION=desconhecida
ARG PAINEL_REF=desconhecido
ENV MEMORIA_DB=/dados/memoria.db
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
COPY --from=guias guia.md guia-atendimento.md contrato-gateway-empresa.md /app/docs/
LABEL org.opencontainers.image.revision=$REVISION
LABEL br.com.confirmia.painel-ref=$PAINEL_REF
LABEL br.com.confirmia.schema="17"
USER app
EXPOSE 8000
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 CMD curl -fsS -m 4 http://127.0.0.1:8000/
ENTRYPOINT ["java", "-jar", "/app/assistente.jar"]
