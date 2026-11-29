# K2 — Telas da equipe: Planos e preços, Cobrança do cliente e Registrar aceite

Parte da spec K (painel da equipe); este arquivo é só a K2. Origem: dossiê `docs/pedidos/2026-11-28-ajustes/dossie-painel-da-equipe.md`, seção 4 (R1 a R6).

## Objetivo
Tirar das três telas da equipe os pontos em que um clique ou uma digitação errada custa caro: preço em centavos, motivo solto no topo, "Desligar o plano" sem aviso, campos sem rótulo, número de cliente no lugar do nome e campos esticados por 1.500 px.

## Decisões
- O contrato da API não muda: o preço segue indo em `valor_centavos`; a conversão de reais para centavos é feita no front, sobre o texto, sem ponto flutuante (dono, dossiê, 29/11).
- O motivo é pedido na confirmação de cada ação, com um componente inline (`confirmacao-com-motivo`), não num modal.
- "Início do teste" do dossiê vira "Fim do teste": o campo da API é `teste_ate` (ver `docs/pendencias.md`, "Spec K2").
- Demais decisões e a conferência de negócio dos preços anuais: `docs/pendencias.md`, seção "Spec K2".

## Escopo
- R1: campo "Preço (em reais)" com máscara; confirmação "Novo preço mensal: R$ 297,00, para assinaturas novas, a partir de DD/MM".
- R2: motivo dentro da confirmação de cada ação (planos: criar versão, ligar, desligar; cobrança: suspender, reativar, cancelar no fim, cancelar agora, cortesia, encerrar condição, baixa manual).
- R3: "Desligar o plano" com confirmação (nome do plano, quantas assinaturas) e botão de perigo.
- R4: título com o nome do cliente; rótulos Plano (lista dos ativos), Periodicidade, Fim do teste.
- R5: Registrar aceite escolhe o cliente pelo nome (busca + lista) e envia o id.
- R6: formulários em uma coluna, campo com no máximo 26,25 rem (420 px), como no painel do cliente.
- Extra de mesmo risco: a baixa manual da Cobrança também em reais.

## Fora do escopo
- Qualquer mudança de backend, de contrato ou de `Cobranca.java` (a spec B mexe nele).
- Os demais itens do dossiê (seções 3 e 5) e as specs K1 e K3.
- Decidir entre um ou dois preços anuais por plano (conferência de negócio, do dono).

## Arquivos e interfaces
- Novos: `frontend/src/app/equipe/dinheiro.ts` (`centavosDeReais`, `reaisDeCentavos`), `frontend/src/app/equipe/confirmacao-com-motivo.ts`, `frontend/src/app/equipe/spec-k2-cobranca-e-precos.spec.ts`.
- Alterados: `planos.page.ts`, `cobranca-do-cliente.page.ts`, `aceite-manual.page.ts`, `cobranca.service.ts` (`assinaturasDoPlano`) e os specs `spec-a-cobranca.spec.ts` e `spec-c1-aceite-manual.spec.ts` (novas requisições de leitura e o fluxo do motivo).
- Rotas já existentes usadas: `GET /api/equipe/planos/{codigo}/assinaturas`, `GET /api/equipe/suporte/clientes[/{id}]`, `GET /api/equipe/planos`.

## Critérios de aceite
- **CAK2.1** Dado um valor digitado, quando a equipe cria uma versão de preço ou uma baixa, então "297", "297,5", "297,50" e "1.234,56" viram 29700, 29750, 29750 e 123456 centavos; vazio, negativo, letras, mais de 2 casas e "297.50" são recusados sem chamar a API; o campo ganha a máscara "R$ 297,50" ao sair; a confirmação diz "Novo preço mensal: R$ X, para assinaturas novas, a partir de DD/MM" (sem data, hoje).
- **CAK2.2** Dado qualquer ação das telas de planos e cobrança, então não há campo de motivo no topo; o motivo (3 a 500) é pedido na confirmação daquela ação e sem ele nada é enviado.
- **CAK2.3** Dado um plano ativo, quando a equipe clica em "Desligar o plano", então a confirmação traz o nome do plano e a contagem de assinaturas (singular e plural), o botão é de perigo e só então o PATCH sai.
- **CAK2.4** Dada a Cobrança de um cliente, então o título traz o nome (sem número), e o formulário de nova assinatura tem "Plano" (lista dos planos ativos), "Periodicidade" e "Fim do teste".
- **CAK2.5** Dado o Registrar aceite, então o cliente é escolhido pelo nome (busca filtra), o POST vai para o id escolhido e a confirmação cita o nome.
- **CAK2.6** Sem mudança de contrato: nenhuma rota nova, mesmos corpos.
- **CAK2.7** Formulários em uma coluna com campo de no máximo 420 px (medido no navegador: 420 px nas três telas).

## Testes exigidos
- CAK2.1 → `spec-k2` (conversão com casos de borda, máscara, confirmação, vigência, valores inválidos, baixa em reais).
- CAK2.2 → `spec-k2` (sem motivo no topo; cada ação; motivo não vaza entre ações) e `spec-a-cobranca`.
- CAK2.3 → `spec-k2` (contagem, singular, perigo, Voltar, ligar).
- CAK2.4, CAK2.5 → `spec-k2`; `spec-c1-aceite-manual`.
- CAK2.7 → presença da classe de coluna única no spec; largura medida nas capturas.

## Verificação ponta a ponta
- `cd frontend && npx ng test --watch=false --include='src/app/equipe/**/*.spec.ts'` e `npx ng build`.
- Capturas 1920x945 das três telas com mock local.
