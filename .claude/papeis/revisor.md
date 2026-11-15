# Revisor — checklist de assistente-java

- [ ] Cada CA da spec implementado e com teste; nada do "Fora do escopo" feito.
- [ ] Nenhum dado real em teste/fixture; nenhum segredo em código, log, resposta ou mensagem.
- [ ] Toda chamada externa com timeout e erro tratado; testes sem rede.
- [ ] Schema só por migration nova; nenhuma migration existente alterada.
- [ ] Tempo vindo da fonte injetável (`Clock`/relógio), não do relógio direto.
- [ ] Contratos públicos (API, DTOs, eventos) mudaram só como a spec manda, com o espelho atualizado (frontend/cliente).

## Garantias do Assistente (as mesmas do Python)
- [ ] Contrato idêntico ao Python (`docs/contrato/openapi-python-*.json`): rotas, parâmetros, limites, status, corpo, `{"detail": ...}` dos erros.
- [ ] O Java não cria nem altera tabela: mesmo SQLite e schema do Python (migração nasce no repo Python).
- [ ] Isolamento por conversa (`conversa_id`; por número, `numero_id`): nenhuma query filtra só por `jid`.
- [ ] Webhook autenticado sempre responde `200 {"ok": true}` para a Evolution.
- [ ] `JWT_SECRET`, `WEBHOOK_SECRET`, tokens de webhook, token da Central e `ATENDIMENTO_LLM_AUTH_VALOR` nunca em log, resposta, prompt, mensagem ou banco.
- [ ] Só ferramentas habilitadas executam (agente ∩ módulo ∩ perfil/número).
- [ ] Idempotência pelo `wa_msg_id` em escritas externas e efeitos no WhatsApp.
- [ ] Perfis PESSOAL e ATENDIMENTO separados.
- [ ] Envio sob o lock da conversa, com `mensagem_enviada` gravada antes de soltar.
