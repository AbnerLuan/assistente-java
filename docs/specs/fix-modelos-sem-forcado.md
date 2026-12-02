# fix-modelos-sem-forcado — modelos que recusam ferramenta forçada fora do atendimento

## Objetivo
Pela documentação da Anthropic (Forcing tool use), Claude Sonnet 5.5, Opus 5.5, Fable 5.1/5.2 e Mythos 5.1/5.2 devolvem HTTP 400 para
`tool_choice` `any`/`tool` (e os 5.5 também para `thinking: {"type":"disabled"}`). O atendimento sempre força `decidir` com thinking
desligado, então escolher um desses no painel faz toda mensagem falhar. O painel deixa de oferecê-los e de gravá-los, e uma config já gravada
com um deles não derruba o atendimento.

## Decisões
- Uma regra única, `painel/ModeloComFerramentaForcada`, recusa por prefixo de id: `claude-sonnet-5-5`, `claude-opus-5-5`, `claude-fable-5-1`,
  `claude-fable-5-2`, `claude-mythos-5-1`, `claude-mythos-5-2`; o id casa se for igual ao prefixo ou continuar com `-` (variante com data).
  `claude-opus-5` e `claude-sonnet-5-50` não casam (2026-12-01, implementador).
- O filtro vale só no ATENDIMENTO (o PESSOAL não força ferramenta e segue com a lista inteira, inclusive no `GET /api/opcoes`).
- Config já gravada com modelo recusado: o pedido usa `claude-sonnet-5` (padrão) e registra um WARN com o id do modelo e o padrão (sem segredo);
  a linha do banco não é reescrita.
- O contrato `docs/contrato/` não muda (o formato de `GET /api/opcoes` e dos 422 é o mesmo; só o conteúdo da lista).

## Escopo
- Regra única e função de filtro de lista.
- Lista de modelos do atendimento (API e reserva) sem os recusados: `GET /api/opcoes` no perfil ATENDIMENTO e `modelos` da config de IA da camada.
- `PUT` da config do número com modelo recusado: 422 `modelo de IA desconhecido: escolha um da lista` (o formato atual).
- `IaNaNuvem.parametros`: modelo gravado recusado vira o padrão, com aviso.

## Fora do escopo
- Mudar o formato do pedido à API para os modelos aceitos (golden e contrato iguais).
- PESSOAL, `MODELOS_RESERVA` em si, tabela de preços, assistente técnico (`AssistenteTecnica`, não força ferramenta).
- Migrar dados já gravados.

## Arquivos e interfaces
- `painel/ModeloComFerramentaForcada` (novo): `aceita(String)`, `filtrar(List<Modelo>)`.
- `painel/OpcoesController`, `atendimento/camadas/ConfiguracoesDaIa.modelosAceitos`, `atendimento/painel/GravacaoDaConfig.modelosAceitos`,
  `atendimento/IaNaNuvem.ouModelo/parametros`.
- Golden `golden/atendimento/get-api-opcoes.json` (a reserva sem Opus 5.5 e Fable 5.1).

## Critérios de aceite
- **CAF1.1** Dado um id, `aceita` é falso para os seis prefixos e suas variantes com sufixo de data, e verdadeiro para os demais.
- **CAF1.2** `filtrar` tira só os recusados e mantém a ordem.
- **CAF2.1** `GET /api/opcoes` no ATENDIMENTO (reserva ou API) não traz os recusados; no PESSOAL a lista fica como estava.
- **CAF2.2** A lista `modelos` da config de IA da camada não traz os recusados.
- **CAF3.1** `PUT` da config com modelo recusado responde 422 `modelo de IA desconhecido: escolha um da lista`, com a nuvem ativa (lista da API)
  e sem ela (reserva); um modelo aceito segue gravando.
- **CAF4.1** Config gravada com modelo recusado: o pedido sai com `claude-sonnet-5` e um WARN sem segredo.
- **CAF4.2** Modelo aceito, vazio ou nulo: pedido igual ao de antes (golden/oráculo inalterados), sem WARN.

## Testes exigidos
- CAF1.x: `painel/ModeloComFerramentaForcadaTest`.
- CAF2.1: `OpcoesDoAtendimentoTest` (reserva ajustada em `OpcoesBase`) e `GoldenAtendimentoTest`; `OpcoesDoPessoalTest` inalterado.
- CAF3.1: `ModeloSemForcadoNaConfigTest` (reserva) e `ModeloSemForcadoNaConfigNuvemTest` (Anthropic falsa).
- CAF4.x: `ModeloSemForcadoNoPedidoTest`; `IaNaNuvemUnidadeTest` (oráculo byte a byte) e `CorpoDoPedidoGoldenTest` seguem verdes.
- Nenhum teste fala com a rede.

## Verificação ponta a ponta
- `python scripts/suite.py backend` verde; conferir que `ContratoDasRotas*Test` segue verde sem mexer em `docs/contrato/`.
