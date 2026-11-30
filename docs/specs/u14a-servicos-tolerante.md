# U14a — Títulos de seção da base reconhecidos de forma tolerante

Origem: decisão do dono, 30/11/2026. Correção urgente e pequena, separada da rodada 5 e da proposta completa da U14. Uma entrega, uma branch (`fix-u14-servicos-tolerante`), um PR.

## Objetivo
Hoje a IA pode ficar calada: sem a seção "Serviços e preços" a trava descarta o pedido (`PreparacaoDoPedido`, `SecoesDaBase.temServicos`), e a leitura das seções só reconhece a linha exata
`## <título conhecido>`. Uma base escrita pela equipe com `### Serviços`, `Serviços:`, `**Serviços e preços**`, `# Serviços` ou `SERVIÇOS E PREÇOS` cai inteira em "Outras informações" e a IA não responde, mesmo com os
serviços no texto. Passa a reconhecer essas variações.

## Decisões
- **Dono (30/11):** corrigir já, só o reconhecimento do título; a U14 completa (fonte única, "Quem responde" só leitura, aviso na ficha, limites por seção) fica para depois.
- **Regra (sessão):** o título é a **linha inteira** que, depois de tirar as marcas (1 a 4 `#` no começo; `*` e `:` nas pontas) e normalizar (sem acento, sem diferença de maiúsculas/minúsculas, espaços repetidos
  como um), é igual a um título conhecido ou apelido. Frase que só começa com a palavra ("Serviços de manutenção estão inclusos no plano.") não é título. Linha sem marca nenhuma (`SERVIÇOS E PREÇOS`) vale.
- **Apelidos:** os de antes ("Serviços e preços (a partir de)", "Endereço e horário") e os curtos "Serviços", "Perguntas", "Endereço", "Pagamento".
- **Gravação:** ao salvar no Configurar a IA a base continua sendo composta com `## Título` canônico (nada muda no formato gravado).
- **Achados do revisor (sessão):** espaço não separável (texto colado) conta como espaço nos dois lados; `* item` (lista em
  markdown) não é título. Risco aceito: uma linha sozinha igual a um título ou apelido (`Pagamento:`, `**Endereço**`) dentro
  de outra seção passa a abrir aquela seção; ao salvar no Configurar, o texto seguinte muda de caixa (nada se perde além da
  própria palavra do subtítulo). O prompt usa a base gravada, então o efeito só aparece depois de salvar pelo Configurar.

## Escopo
- `SecoesDaBase` (servidor) e `base-da-ia.ts` (espelho do front): a mesma regra e os mesmos casos de teste, para todas as seções conhecidas, na trava (`temServicos`) e na separação em seções do Configurar a IA.

## Fora do escopo
- Fonte única da base, "Quem responde" só leitura, aviso na ficha, limites por seção (U14 completa). Mudar o formato gravado. Reescrever a base já salva.

## Arquivos e interfaces
- `src/main/java/br/com/confirmia/assistente/base/texto/SecoesDaBase.java` (`tituloDe`); `frontend/src/app/cliente/base-da-ia.ts` (`secaoDoTitulo`). Sem rota, DTO ou migração.

## Critérios de aceite
- **CAU14A.1** Dado uma base com `### Serviços`, `# Serviços`, `Serviços:`, `**Serviços e preços**`, `**Serviços:**` ou `SERVIÇOS E PREÇOS` (com ou sem acento), quando se lê as seções, então o texto abaixo vai para "Serviços e preços" e `temServicos` é verdadeiro.
- **CAU14A.2** A mesma tolerância vale para Perguntas frequentes, Endereço e como chegar, Formas de pagamento e Outras informações, e para os apelidos.
- **CAU14A.3** Uma linha comum que só começa com o título ("Serviços de manutenção estão inclusos no plano."), 5 ou mais `#`, ou título seguido de texto na mesma linha não é título.
- **CAU14A.4** Dado uma base com `### Serviços` preenchido, quando o pedido é preparado, então segue para a IA (antes era descartado).
- **CAU14A.5** O front lê as seções com a mesma regra e os mesmos casos; `comporBase` segue gravando `## Título` canônico.

## Testes exigidos
- CAU14A.1 a 3 → `SecoesDaBaseTest` (cada variação e os falsos positivos). CAU14A.4 → `BaseObrigatoriaDaIaTest` (provedor falso). CAU14A.5 → `spec-u14a-base-da-ia.spec.ts`.

## Verificação ponta a ponta
- Testes do pacote `base.texto`, de `BaseObrigatoriaDaIaTest` e do spec do front; depois do deploy, uma base com `### Serviços` no Configurar a IA mostra o texto na caixa de Serviços e a IA responde.
