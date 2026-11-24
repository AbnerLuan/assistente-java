# Revisor — checklist de assistente-java

- [ ] Cada CA da spec implementado e com teste; nada do "Fora do escopo" feito.
- [ ] Nenhum dado real em teste ou fixture; nenhum segredo em código, log, resposta ou mensagem.
- [ ] Toda chamada externa com timeout e erro tratado; testes sem rede.
- [ ] Tempo vindo do `Clock` injetado.
- [ ] Contrato da API (`docs/contrato/openapi-<perfil>.json`) mudou só como a spec manda, com o painel atualizado
      junto; `ContratoDasRotas*Test` verde.
- [ ] Em spec de refatoração: comportamento idêntico, nenhum teste alterado para passar, linha de base de
      violações não cresceu.
- [ ] Linha de base não cresceu: `src/test/resources/archunit_store/**` e `config/linha-de-base/error-prone.txt` só perdem linhas
      (confira o diff; linha nova ali é reprovação, salvo spec que mande congelar). Em spec que mexe num módulo, o PR mostra o
      antes e o depois dos totais dele.
- [ ] Código novo sem `Python` no nome e sem imitação do Python fora do pacote de compatibilidade.
- [ ] Schema: só por migração do Flyway (V3 é a última da F1c); nenhuma mudança de tabela fora de uma spec que a
      peça (migração nova do Flyway em `src/main/resources/db/migration`, o migrador e a referência `src/test/resources/migracao/schema.sql` junto).

## Garantias do Assistente
- [ ] Isolamento por conversa (`conversa_id`; por número, `numero_id`): nenhuma query filtra só por `jid`.
- [ ] Webhook autenticado sempre responde `200 {"ok": true}` para a Evolution.
- [ ] Segredos (`JWT_SECRET`, `WEBHOOK_SECRET`, tokens de webhook, token da Central,
      `ATENDIMENTO_LLM_AUTH_VALOR`) nunca em log, resposta, prompt, mensagem ou banco.
- [ ] Só ferramentas habilitadas executam (agente ∩ módulo ∩ perfil/número).
- [ ] Idempotência pelo `wa_msg_id` em escritas externas e efeitos no WhatsApp.
- [ ] Perfis PESSOAL e ATENDIMENTO separados.
- [ ] Envio sob o lock da conversa, com `mensagem_enviada` gravada antes de soltar.
