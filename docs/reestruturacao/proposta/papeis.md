# Papéis (rascunho para `.claude/papeis/`)

## revisor.md

- [ ] Cada CA da spec implementado e com teste; nada do "Fora do escopo" feito.
- [ ] Nenhum dado real em teste ou fixture; nenhum segredo em código, log, resposta ou mensagem.
- [ ] Toda chamada externa com timeout e erro tratado; testes sem rede.
- [ ] Tempo vindo do `Clock` injetado.
- [ ] Contrato da API (`docs/contrato/`) mudou só como a spec manda, com o painel atualizado junto.
- [ ] Em spec de refatoração: comportamento idêntico, nenhum teste alterado para passar, linha de base de
      violações não cresceu.
- [ ] Código novo sem `Python` no nome e sem imitação do Python fora do pacote de compatibilidade.
- [ ] Schema: **CONFERIR** quem é o dono até a fundação multi-cliente e escrever a regra aqui.

### Garantias do Assistente
- [ ] Isolamento por conversa (`conversa_id`; por número, `numero_id`): nenhuma query filtra só por `jid`.
- [ ] Webhook autenticado sempre responde `200 {"ok": true}` para a Evolution.
- [ ] Segredos (`JWT_SECRET`, `WEBHOOK_SECRET`, tokens de webhook, token da Central,
      `ATENDIMENTO_LLM_AUTH_VALOR`) nunca em log, resposta, prompt, mensagem ou banco.
- [ ] Só ferramentas habilitadas executam (agente ∩ módulo ∩ perfil/número).
- [ ] Idempotência pelo `wa_msg_id` em escritas externas e efeitos no WhatsApp.
- [ ] Perfis PESSOAL e ATENDIMENTO separados.
- [ ] Envio sob o lock da conversa, com `mensagem_enviada` gravada antes de soltar.

Saem do checklist antigo: "Contrato idêntico ao Python" e "O Java não cria nem altera tabela".

## implementador.md — o que muda
- Tirar a referência ao schema do Python como caminho intocável, se o inventário da spec 20 confirmar.
- Acrescentar: "Spec de refatoração: mova e renomeie em commits separados de mudança de lógica."

## qa.md — o que muda
- Sai "Casos a portar: `assistente-py\tests`" e a extração do commit `2615734`.
- Banco de teste: manter o SQLite temporário até a fundação multi-cliente; depois, PostgreSQL com Testcontainers.
- Acrescentar: "Refatoração: rode a suíte antes e depois; diferença em qualquer resposta da API é defeito."
