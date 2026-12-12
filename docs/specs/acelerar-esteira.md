# Acelerar a esteira (build da imagem sem download repetido)

## Objetivo
O build da imagem baixava o Maven (`./mvnw`) do Maven Central a cada execução na CI do GitHub e levou HTTP 429 três vezes. Eliminar o download, evitar conflito de merge em `docs/pendencias.md` e derivar o rótulo de migração da imagem. Sem mudar comportamento do app.

## Decisões
- Imagem de build `maven:3.10.0-eclipse-temurin-25` (existe; Maven igual ao do wrapper, Java 25); `mvn` no lugar de `./mvnw`. Não precisou do cache `gha` (os jobs já o usam, mas ele não cobre o `--mount` de `~/.m2`).
- `setup-java` com `cache: maven` já existe nos jobs `backend` e `avisos`; os demais jobs não usam Maven.
- `docs/pendencias.md merge=union`. `novidades.md` fica de fora: a ordem por data (mais recente em cima) e o `conferir_novidade.py` não toleram o intercalar do union.
- Rótulo do Flyway: build-arg `FLYWAY_ROTULO` (calculado por `scripts/ci_rotulo_flyway.py` nos 3 builds do Java), com conferência no estágio `build` contra o maior `V*__*.sql`. O contrato do deploy (`docker image inspect` do label) não muda.

## Escopo
- Dockerfile, `.github/workflows/deploy.yml`, `.gitattributes`, `scripts/ci_rotulo_flyway.py`, testes Python de deploy, pendências.

## Fora do escopo
- Testes Java de migração (branch #136, `UltimaMigracao`).

## Arquivos e interfaces
- `Dockerfile`, `.github/workflows/deploy.yml`, `.gitattributes`, `scripts/ci_rotulo_flyway.py` (novo), `deploy/tests/test_imagem.py`, `deploy/tests/test_flyway_no_rollback.py`.

## Critérios de aceite
- **CAAE.1** O estágio build usa o Maven da imagem, na versão do `maven-wrapper.properties`, sem chamar `./mvnw`; o jar gerado é idêntico ao anterior.
- **CAAE.2** Duas branches que acrescentam linhas a `docs/pendencias.md` mergeiam sem conflito e sem duplicar linhas.
- **CAAE.3** O label `br.com.confirmia.flyway` é derivado da maior migração; build com valor ausente ou diferente falha.
- **CAAE.4** O Maven tenta de novo (5x, com espera) em 429/503 do Central (`.mvn/maven.config`, valendo local, CI e imagem) e o `spotless:check` da CI usa as coordenadas completas do plugin, sem resolver o prefixo.

## Testes exigidos
- CAAE.1 → `test_imagem.py` (versão do Maven = wrapper, sem `./mvnw`) e `docker build` com SHA-256 do jar igual ao da imagem antiga.
- CAAE.2 → `test_imagem.py` (atributo) e merge em repositório temporário.
- CAAE.4 → `test_imagem.py` e `test_esteira_rapida.py`; `./mvnw -q -B spotless:check` local.
- CAAE.3 → `test_imagem.py`, `test_flyway_no_rollback.py` e o `docker build` (label 53).

## Verificação ponta a ponta
`python -I -m unittest discover -s deploy/tests`; `docker build --build-arg FLYWAY_ROTULO=$(python scripts/ci_rotulo_flyway.py) .` e `docker inspect` do label.
