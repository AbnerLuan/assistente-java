# Levantamentos da rodada 5: U14 (o que a IA sabe) e U24 (Usuários x Membros da equipe)

Feito em 30/11/2026 sobre a main 7b9501d3, só lendo o código. Nada foi implementado: os dois esperam a resposta do Abner.

## U14. Onde se escreve o que a IA sabe

### 1. Onde cada campo é gravado e quem lê

Tudo fica numa linha por número na tabela `atendimento_config` (RLS do cliente), em duas colunas: `ia_instrucoes` e
`ia_base`. **A base é um texto só.** As "seções" que o cliente vê são títulos `## Nome` dentro desse texto
(`base/texto/SecoesDaBase.java`; espelho no front em `cliente/base-da-ia.ts`).

| Quem escreve | Por onde | Limites de verdade |
|---|---|---|
| Configurar a IA (cliente) | `PUT /api/cliente/atendimento/{numero_id}` (`instrucoes` -> `ia_instrucoes`, `informacoes` -> `ia_base`) | servidor: 4.000 e 30.000. As 5 seções de 5.000 existem **só no front** |
| Quem responde (equipe) | `PUT /api/atendimento/numeros/{id}/config` | 4.000 e 30.000 |
| IA (avançado), na ficha | o mesmo PUT da equipe, mais agente, modelo e contexto | 4.000 e 30.000 |
| Modelo do segmento | `AplicacaoDoModelo` a partir de `resources/nichos/estetica/{base,instrucoes}.md` | — |
| Respostas do cadastro | só sugeridas na leitura (nunca gravadas), quando a base é nula | 4.000 cada |

Quem lê:
- **O prompt da IA** recebe instruções e base inteiras (`IaNaNuvem.java`).
- **A trava antes do prompt** (`PreparacaoDoPedido.java:177-181`) descarta a mensagem quando a base não tem a seção
  "Serviços e preços": a IA nem é chamada.
- Checklist do Início, aprovação do cadastro e "diferença do modelo" também leem a base.

### 2. Por que a base da equipe aparece inteira em "Outras informações" e a IA não responde

A leitura das seções começa em "Outras informações" e só troca de seção numa linha que seja **exatamente**
`## <título conhecido>` (aceita dois apelidos: "Serviços e preços (a partir de)" e "Endereço e horário"). Uma base
escrita em Quem responde com "Serviços:", `### Serviços` ou `**Serviços**` cai inteira em "Outras informações". Aí
"Serviços e preços" fica vazio, a trava descarta o pedido (log "base sem Serviços e preços") e **a IA não responde,
mesmo com os serviços escritos no texto que iria para ela**.

### 3. Contas com a base antiga num bloco só

- Configurar a IA mostra tudo em "Outras informações"; acima de 5.000 caracteres o contador mostra, por exemplo,
  "12000/5000" (o texto não é cortado, só não se digita mais).
- Salvar ali regrava como `## Outras informações` + o bloco: nada se perde, mas "Serviços e preços" continua vazio e
  a IA continua sem responder.
- Essas contas não recebem as sugestões do cadastro (a base não é nula).
- Esvaziar a base: a equipe grava nulo (o cliente volta a ver as sugestões do cadastro); o cliente grava " ".

### 4. Proposta (para o Abner decidir)

1. **As seções do cliente são a fonte.** Em Quem responde a equipe vê o resultado montado, só leitura, com
   "Editar em Configurar a IA". IA (avançado) fica com o que é só da equipe: modelo do segmento, versão, prévia.
2. **Limites iguais nos dois lados:** o servidor passa a conferir 5.000 por seção (hoje só o front confere).
3. **A trava fica mais tolerante na leitura:** reconhecer também `### Serviços`, `Serviços:` e `**Serviços**` como
   início de seção, para que bases antigas não silenciem a IA. Isso pode sair antes do resto, como correção, porque
   hoje a IA pode estar calada sem ninguém perceber.
4. **Aviso na ficha** para contas com a base num bloco só: "Base em bloco único: distribuir nas seções", com a
   contagem de contas afetadas na Visão geral da equipe.
5. Sem migração de dados automática: a distribuição nas seções é manual, guiada pelo aviso.

## U24. Juntar "Usuários" e "Membros da equipe"

| | Usuários | Membros da equipe |
|---|---|---|
| Tabelas | `public.painel_usuario` e `painel_permissao`, por cliente, com RLS (V1, V5, V24) | `equipe.membro` (V10, papel dono/equipe, sem tenant) e `equipe.membro_permissao` (V38, hoje só `publicar_ia`) |
| API | `/api/usuarios` (só master; também no contrato do PESSOAL) | só `GET /api/equipe/membros` e `PUT .../publicar-ia` |
| Tela | `/usuarios` | `/equipe/membros` |
| Quem usa | no ATENDIMENTO, logins com grade de funções dentro de um cliente (na prática a conta da instalação/demonstração); a mesma tabela serve a equipe da clínica (`/api/cliente/usuarios`); no PESSOAL é o cadastro principal | a equipe do Deu Retorno, que vale para todos os clientes |
| Criação | pela tela | **não há tela**: só pela linha de comando (`EquipeCli criar-membro`) |

O login já é único entre as duas tabelas (gatilhos da V10).

Caminhos:
- **(a) Barato (M):** uma tela "Pessoas" com duas seções; criar, desativar e redefinir senha de membro pela tela
  (rotas novas em `/api/equipe/membros`, no contrato). "Usuários" sai do menu da equipe no ATENDIMENTO e continua no
  PESSOAL e na equipe de cada clínica.
- **(b) Fusão real (G):** migrar os `painel_usuario` da conta da instalação para `equipe.membro`. A regra é outra
  (membro vale para todos os clientes; usuário tem grade dentro de um cliente) e mexe em sessões (`versao_sessao`),
  `painel_auditoria.usuario_id` e no PESSOAL, que não pode mudar.

Recomendação: (a).
