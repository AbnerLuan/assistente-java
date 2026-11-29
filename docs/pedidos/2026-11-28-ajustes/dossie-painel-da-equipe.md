# Deu Retorno — dossiê do painel da equipe (29/11/2026, 9h10)

Vistoria do dono no Chrome, logado como Administrador, em 1920×945. Telas vistas: Clientes, ficha do cliente, ficha do cadastro, cobrança do cliente, Planos e preços, Prévia da régua, Novo cliente, Registrar aceite, Cadastros, Cores do painel, Visão geral e uma conversa do Atendimento; "Ver como" do cliente de teste. Só leitura.

Não visto: o clique em "Aprovar", "Criar assinatura", "Desligar o plano" e "Passar a editar"; Números, Sugestões da IA, Envio em massa, Logs, Usuários e Auditoria; o painel da equipe no celular.

Régua: a clínica não vê estas telas. O que pesa é (1) o que o painel da equipe faz o cliente sentir do outro lado e (2) quanto ele ajuda a Ju a ativar e acompanhar uma clínica sem errar.

## 1. Veredito
O painel da equipe tem o essencial e está na marca. As telas de cobrança e de preços são as mais cruas: campos sem rótulo, valor em centavos, cliente chamado por número. Três coisas chegam ao cliente: aprovado sem assinatura, nome gravado como o nome da pessoa, respostas do formulário escondidas de quem vai configurar a IA.

## 2. O que chega ao cliente
| # | Onde | O que acontece | Como deve ficar |
|---|---|---|---|
| G1 ⛔ | Clientes e ficha | Aprovado "Sem assinatura", "Dia do teste 0"; o Plano do cliente não mostra teste, data nem valor | Aprovar já cria a assinatura em teste (branch `spec-b-plano-na-aprovacao`) |
| G2 ⛔ | Clientes, ficha, "Ver como" | O cliente se chama "abner santos"; o nome da clínica só existe na ficha do cadastro | Item A1 da spec Q: nome do cliente = nome da clínica. A ficha mostra os dois: clínica no título, responsável embaixo |
| G3 | Ficha do cadastro | Depois da aprovação, as respostas só se alcançam digitando `/equipe/cadastros/3`; a fila mostra só os que esperam; a ficha do cliente não tem link | Link "Respostas do cadastro" na ficha do cliente; lista "Aprovados" em Cadastros |
| G4 | Ficha do cadastro → Configurar a IA | O Início do cliente promete "Já deixamos um modelo pronto"; nada na tela lembra a Ju de aplicar o modelo e colar os serviços | Depois de aprovar, mostrar o próximo passo da equipe: "Aplicar o modelo de estética e colar os serviços", com botão |
| G5 | Visão geral | O número pessoal ("abner-teste") continua no ambiente | Tirar o número pessoal antes da primeira clínica (operação do dono, não código) |

## 3. O dia a dia da Ju
### Clientes (lista)
- Situação em 11 px como texto solto: etiqueta colorida (ativo, pendente, suspenso) ao lado do nome.
- "Dia do teste: 0 / 1 / —": "Dia 1 de 30"; nos últimos cinco dias, em destaque.
- Custo de IA em dólar ("US$ 0,9899"): em reais, duas casas.
- Coluna "Atenção" vazia e sem explicação: se nada pede atenção, some; se pede, vem primeiro.
- Sem busca nem ordenação.
- "Ficha" e "Ver como" colados; a primeira coluna com fundo diferente.
- Falta o contato: cidade e WhatsApp do responsável.
### Ficha do cliente
- Sem o nome da clínica e sem o contato do responsável (nome e WhatsApp, com botão para abrir a conversa).
- Dados crus: documento sem máscara, nicho `estetica`, origem `autocadastro` → formatar e traduzir ("Estética", "Cadastro pelo site").
- O e-mail quebra no meio.
- Cobrança: o link de uma frase inteira vira botão "Abrir cobrança".
- "Pior status" e "Fotografia de ..." → "Situação da conexão" e "Atualizado às 09:00".
- "Custo de IA do mês: US$ 0,00 de US$ 20,00" → em reais.
- O registro de suporte está bom.
### Ficha do cadastro
- Datas em formato de máquina ("2026-11-29T08:15:22") → "29/11/2026 08:15".
- WhatsApp `5542987654321` → formatado e clicável.
- "Voltar para a fila" como texto → link ou botão.
- Não diz quem aprovou nem quando.
- O aviso de critério está bom.
### Cadastros (fila)
- "2 aprovado(s) nos últimos 7 dias" sem link para ver quais.
- O item "Cadastros" do menu não tem contador; não se sabe se a equipe recebe aviso por e-mail ou WhatsApp quando chega um cadastro — se não recebe, o prazo de 24 h prometido ao cliente depende de alguém lembrar de olhar.
### "Ver como"
- Bem resolvido. Detalhe: a saudação vira "Olá, Administrador."; deveria mostrar a saudação do cliente.

## 4. Onde dá para errar
| # | Tela | Risco | Correção |
|---|---|---|---|
| R1 | Planos e preços | Campo "Valor em centavos" | Campo em reais com máscara e confirmação "Novo preço mensal: R$ 297,00, para assinaturas novas, a partir de DD/MM" |
| R2 | Planos e preços | "Motivo (3 a 500 caracteres)" solto no topo | Pedir o motivo dentro de cada ação, na hora de confirmar |
| R3 | Planos e preços | "Desligar o plano" com o mesmo peso de qualquer botão | Confirmação com o nome do plano e quantas assinaturas ele tem |
| R4 | Cobrança do cliente | Título "Cobrança do cliente 3" e três campos sem rótulo (plano em texto livre, periodicidade, data) | Nome do cliente no título; rótulos "Plano", "Periodicidade", "Início do teste"; plano como lista |
| R5 | Registrar aceite | Pede o "Número do cliente" | Escolher o cliente pelo nome |
| R6 | Cobrança e Planos | Campos com mais de 1.500 px de largura | A mesma largura máxima do painel do cliente |

Conferência de negócio: cada plano tem um preço anual (25% de desconto); o plano de negócio prevê dois (20% no cartão e 25% à vista). Se for intencional, ignorar.

## 5. Acabamento
- Menu com 16 itens: subir o bloco "Deu Retorno" (Clientes, Cadastros, Planos, Régua) para o topo.
- "Cores do painel" em Administração, no fim; "Termos" e "Sair" são dois links pequenos sob o nome.
- Cores do painel da equipe tem "Salvar cores"; a do cliente salva ao clicar: um comportamento só.
- Conversa do Atendimento: bolhas do cliente à direita e da equipe à esquerda, o inverso do WhatsApp.
- Vocabulário: "Aguardando colaborador", "Conversas (técnico)", "régua", "fotografia".
- Texto de 11 px na lista de clientes.

## 6. Ordem
1. G1 e G2 (spec B e Q1). 2. G3 e G4. 3. R1 e R4. 4. Contador em Cadastros e aviso à equipe quando chega um cadastro. 5. Formatação (datas, documento, telefone, reais) e o restante. 6. G5 é operação do dono.
