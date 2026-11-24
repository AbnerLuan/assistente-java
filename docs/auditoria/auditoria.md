# auditoria

O leitor da auditoria do painel (`GET /api/auditoria`, só o dono): filtros por usuário e por dia e paginação por `antes_de`. A gravação das linhas mora em `nucleo/Auditoria`.
1 arquivo, 137 linhas. Nenhum módulo importa `auditoria`.
Estado: pequeno, mas é controller, consulta e montagem num arquivo só, com a query lida à moda pydantic e o módulo partido entre `auditoria` e `nucleo`.

Caminhos relativos a `src/main/java/br/com/confirmia/assistente/`. Painel = `frontend/` do commit `2615734` do repo Python.

**O que o painel observa aqui:** `auditoria/auditoria.service.ts` manda `desde` e `ate` de um campo de data (`AAAA-MM-DD`), `usuario` e `antes_de`; a tela pagina por `proximo` (`auditoria.page.ts:223`, `:256`, `:305`) e mostra o `alvo` como objeto (`alvoDaAuditoria`).

| # | Achado | Arquivo:linha | Tipo | Evidência | Risco de mexer | Esforço | Proposta |
|---|---|---|---|---|---|---|---|
| 1 | SQL, filtro e montagem da resposta no controller, em `LinkedHashMap` com cast `(Map<String, Object>)`; `listar` tem 60 linhas | auditoria/AuditoriaController.java:42-101 | 3 | Sem repositório nem record | baixo | P | Repositório na `infra/` e records `ItemDeAuditoria` e `PaginaDeAuditoria` |
| 2 | Query lida pelo `Pydantic.texto`/`inteiro` sobre nós JSON fabricados (`comoTexto`), com o padrão `^(master\|[1-9][0-9]{0,17})$` e "o último valor vale, como no FastAPI" | auditoria/AuditoriaController.java:31, :103-123 | 1 | O 422 aparece na tela de Auditoria como "usuario: String should match pattern ..." (`shared/erro.ts:13-17`) | baixo | P | `@RequestParam` + tradutor único do 422 em `compat/` (mesmo achado de `conversas` #2) |
| 3 | `desde`/`ate` lidos pelo `IsoDoPython.data` (o `date.fromisoformat` do Python 3.13) e `PythonTexto.strip` | auditoria/AuditoriaController.java:125-136 | 2 | O painel manda só `AAAA-MM-DD` (`auditoria.service.ts:21`). O `detail` "deve ser uma data AAAA-MM-DD" é tipo 1 e fica | baixo | P | `LocalDate.parse`, mantendo a mensagem |
| 4 | `alvo` lido com `JSON.readTree` sem tratamento: uma linha com `alvo` que não é JSON derruba a página inteira com 500 | auditoria/AuditoriaController.java:90-91 | 3 | `readTree` lança `JacksonException`, que nada trata | baixo | P | Alvo ilegível sai como texto ou `null`, com aviso no log |
| 5 | Módulo partido: a gravação está em `nucleo/Auditoria.java` (INSERT em `painel_auditoria`) e o teste do leitor está em `sessao` | auditoria/AuditoriaController.java:24-29 | DEP | `nucleo/Auditoria.java` é o único que grava; `src/test/java/br/com/confirmia/assistente/sessao/AuditoriaLeitorTest.java` | médio | M | Gravação e leitura no módulo `auditoria`, com a API de gravação pública (todos os módulos auditam escritas) |
| 6 | Filtro de dia por comparação de texto (`criado_em >= '2026-01-01'`) e o caso especial de 9999-12-31 | auditoria/AuditoriaController.java:61-71 | BANCO | `criado_em` é texto ISO | baixo | P | `timestamptz` na fundação |

## Dependências

**Usa:** `nucleo` (`CatalogoDePermissoes`, `ErroHttp`, `Erros`, `ExigePermissao`, `IsoDoPython`, `PythonTexto`, `Pydantic`).

**Usado por:** nenhum módulo. A escrita da auditoria (`nucleo/Auditoria`) é usada por quase todos os controllers, por meio do interceptor e de `logs/LogsController`.

## Dúvidas para o dono

Nenhuma.
