# Specs

Uma entrega = uma spec = uma branch = um PR. Crie com `/abner:spec <pedido>`; implemente com `/abner:entrega <arquivo>`.

Nome: `NN-nome-curto.md` (NN sequencial). Seções obrigatórias:

```markdown
# NN — <título>

## Objetivo
Uma ou duas frases: o problema e o resultado esperado.

## Decisões
- Decisão tomada (quem decidiu, data).

## Escopo
- O que entra, em itens verificáveis.

## Fora do escopo
- O que NÃO se faz nesta entrega (nem "aproveitando").

## Arquivos e interfaces
- Arquivos a criar/alterar; endpoints, DTOs, tabelas/migrations (número reservado), eventos.

## Critérios de aceite
- **CANN.1** Dado <estado>, quando <ação>, então <resultado observável>.

## Testes exigidos
- CANN.1 → tipo de teste e o que ele prova; casos de quebra relevantes.

## Verificação ponta a ponta
- Comando da suíte, chamada/tela do smoke, o que conferir depois do deploy.
```
