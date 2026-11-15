---
paths:
  - "**/*.java"
---

# Convenções do backend (Java)

- Pacote raiz `br.com.confirmia.assistente`; um pacote por módulo, com `domain` / `application` / `api` / `infra` dentro (ou a divisão que o projeto já usa — siga a existente).
- Controllers não expõem entities: entrada em `XxxRequest` (record com Bean Validation e `@Valid`), saída em `XxxResponse` (record com `from(entity)`).
- Erros num handler central (`ProblemDetail`): regra de negócio → 422 com `codigo`, não encontrado → 404, validação → 400 com erros por campo, unicidade → 409.
- Dinheiro em `BigDecimal`, nunca `double`/`float`.
- Tudo que depende de "hoje" usa um `Clock` injetado.
- Carregue o que precisar dentro do service (`@Transactional`); nada de lazy loading na view.
- Teste de integração estende a classe base do projeto (Testcontainers + MockMvc + profile `test`). URL externa nova (`${...-url:...}`) precisa de entrada no profile de teste apontando para o loopback.
- Nome de teste cita a regra/CA: `RN45_...` ou `CA03_2_...`.
