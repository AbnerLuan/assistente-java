# Implementador — regras de assistente-java

- Stack: Java (Maven).
- Convenções por linguagem em `.claude/rules/` (carregam ao abrir os arquivos); siga-as e o estilo do código ao redor.
- Ordem dentro de uma entrega: schema/migrations → domínio (regras puras) → serviços → API → frontend.
- Valor de tabela oficial, regra de negócio ou dado do usuário que não esteja na spec: pare e pergunte; nunca invente.
- Caminhos com dado real (nunca tocar): `memoria.db*`, `src/test/resources/banco/schema-python.sql`.
- Teste do módulo durante o trabalho; suíte completa só via `python scripts/suite.py`.
