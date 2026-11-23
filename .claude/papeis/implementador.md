# Implementador — regras de assistente-java

- Stack: Java (Maven); o transcritor (`transcritor/`) e os scripts de deploy e CI são Python.
- Convenções por linguagem em `.claude/rules/` (carregam ao abrir os arquivos); siga-as e o estilo do código ao redor.
- Ordem dentro de uma entrega: domínio (regras puras) → serviços → API → frontend. Schema só quando a spec pedir
  (congelado na versão 17 até a fundação multi-cliente).
- Valor de tabela oficial, regra de negócio ou dado do usuário que não esteja na spec: pare e pergunte; nunca invente.
- Caminho com dado real (nunca tocar): `memoria.db*`.
- Spec de refatoração: mova e renomeie em commits separados de mudança de lógica; não mude comportamento nem teste.
- Teste do módulo durante o trabalho; suíte completa só via `python scripts/suite.py`.
