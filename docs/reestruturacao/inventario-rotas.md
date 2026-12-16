# Inventário das rotas do painel (spec U3, CAU3.4)

Todas as rotas de `frontend/src/app/app.routes.ts`, onde cada uma aparece e o que a libera. Um teste (`frontend/src/app/layout/specu3-inventario.spec.ts`)
confere que nenhuma rota do arquivo fica fora desta tabela; rota nova entra aqui no mesmo PR. O app vive em `/admin/` (os caminhos abaixo são relativos a ele).

Legenda da coluna **Menu**:

- **equipe**: menu lateral (trilho) do painel da operação. No ATENDIMENTO, o grupo "Deu Retorno" (só `master`) e o grupo "Administração".
- **cliente**: menu do painel do cliente (lateral a partir de 1024 px; barra de baixo com "Mais" abaixo disso).
- **conta**: topo da barra larga (Termos, Trocar senha) ou menu "Conta" da tela estreita (abaixo de 48 rem).
- **nenhum**: sem item de menu, com o motivo escrito (link de e-mail, botão de outra tela, redirecionamento, detalhe de lista).

"Função" é a função do catálogo de permissões que `permissaoGuard` (operação) ou `data.funcao` (cliente) exige; `master` é só o administrador da instalação
(a equipe). "Chave" é a configuração do servidor que, desligada, faz a API responder 404; o menu só mostra o item com a chave ligada.

## Entrada, ativação e conta (fora dos cascos)

| Rota | Menu | Chave | Função / guard | Motivo de não ter item |
|---|---|---|---|---|
| `/login` | nenhum | — | pública | Porta de entrada: destino de sessão vencida, da raiz do domínio (`/login` na raiz redireciona para cá) e dos e-mails. |
| `/entrar` | nenhum | — | pública | Troca o passe do outro painel (seletor de perfil do topo) por uma sessão; abre por navegação do seletor. |
| `/acesso` | nenhum | acesso da equipe ao cliente (F4) | pública (o acesso vem no fragmento) | A aba do "ver como" abre pelo botão da ficha do cliente (`/equipe/clientes/:id`). |
| `/cadastro` | nenhum | `assistente.conta.cadastro-aberto` | pública | Link "Criar conta" do login (só com a chave ligada, lida em `/api/conta/config`); na raiz do domínio, `/cadastro` redireciona para cá. |
| `/termos/:documento` | nenhum | — | pública | Leitura pública da versão vigente (U1): link do cadastro, do passo "Termos" da ativação e da raiz do domínio (`/termos/**` redireciona para cá). |
| `/termos/:documento/:versao` | nenhum | — | pública | Versão guardada de um documento (U1), aberta pelos mesmos links. |
| `/conta/verificar` | nenhum | `cadastro-aberto` | pública | Link do e-mail de confirmação (`#t=`). |
| `/conta/google` | nenhum | login com Google | pública | Retorno do Google (`#c=`), nunca aberto à mão. |
| `/conta/convite` | nenhum | — | pública | Link do e-mail de convite da Equipe (`#t=`): a pessoa escolhe a senha e entra (spec E). |
| `/conta/senha` | nenhum | — | pública | "Esqueci a senha" do login e links dos e-mails de convite e redefinição. |
| `/conta/aguardando` | nenhum | — | `authGuard` | Destino automático do cliente pendente (o `pendenteGuard` leva para cá em vez de "Sem acesso"). |
| `/conta/ativacao` | nenhum | — | `authGuard` | Botão da tela "Aguardando ativação". |
| `/senha` | conta | — | `authGuard` (usuário do painel; com `trocar_senha` é a única tela) | — (link "Trocar senha" do topo e do menu Conta). |
| `/sem-acesso` | nenhum | — | `authGuard`, `pendenteGuard` | Destino automático de quem não tem nenhuma função. |

## Painel do cliente (`/cliente`, modo cliente, chave `assistente.painel-cliente.ativo`)

O menu vem de `PainelDoCliente.menu(funcoes)` (Java); Plano e pagamento, Ajuda e Minha conta o casco do cliente põe sempre.

| Rota | Menu | Chave | Função | Motivo de não ter item |
|---|---|---|---|---|
| `/cliente` | cliente: Início | painel-cliente | `atendimento_indicadores` | — |
| `/cliente/conversas` | cliente: Conversas | painel-cliente | `atendimento_conversas` | — |
| `/cliente/conversas/:id` | nenhum | painel-cliente | `atendimento_conversas` | Detalhe aberto pela lista de Conversas e por "Esperando você". |
| `/cliente/esperando` | cliente: Esperando você (contador) | painel-cliente | `atendimento_fila` | — |
| `/cliente/indicadores` | nenhum | painel-cliente | `atendimento_indicadores` | Link "Ver todos os indicadores" do Início (spec O4: mapa por dia e hora, conversas por dia, % resolvida pela IA, motivos, espera; por atendente só do responsável). |
| `/cliente/relatorios` | cliente: Relatórios | `assistente.relatorios.ativo` | `cliente_relatorio` | — |
| `/cliente/relatorios/:id` | nenhum | `relatorios.ativo` | `cliente_relatorio` | Detalhe aberto pela lista. |
| `/cliente/configurar` | cliente: Configurar a IA | painel-cliente | `cliente_config` | — |
| `/cliente/agenda` | cliente: Agenda | `assistente.agenda.ativo` e função extra `agenda` | `agenda` (ver; editar para marcar, mover, cancelar e bloquear) | Spec AG3: calendário (Dia, Semana e Lista); 404 ("Página não encontrada") sem a chave ou a função. |
| `/cliente/agenda/configurar` | cliente: Agenda | `assistente.agenda.ativo` e função extra `agenda` | `cliente_config` | Spec AG2: assistente da primeira vez e abas; 404 ("Página não encontrada") sem a chave ou a função. |
| `/cliente/agenda/faltas` | cliente: Agenda | `assistente.agenda.ativo` e função extra `agenda` | `agenda` (ver) | Spec AG5: relatório Agenda › Faltas (período, total, faltas, taxa, sem registro e por serviço); 404 ("Página não encontrada") sem a chave ou a função. |
| `/cliente/agenda/espera` | cliente: Agenda | `assistente.agenda.ativo` e função extra `agenda` | `agenda` (ver; incluir e tirar pedem editar) | Spec AG6: Agenda › Lista de espera (entradas ativas e ofertadas por serviço, incluir por nome e telefone, tirar da lista, horários recuperados); 404 ("Página não encontrada") sem a chave ou a função. |
| `/cliente/ia-avancada` | nenhum | painel-cliente | `cliente_config`, só no "Ver como" da equipe (spec I3) | Aberta pelo bloco "IA (avançado)" da ficha do cliente; fora do "Ver como" não abre. |
| `/cliente/numeros-ignorados` | nenhum | painel-cliente | `atendimento_bloqueios` | Link direto (spec G3); a mesma lista é a etapa "Números ignorados" de Configurar a IA, fora do modo guiado. |
| `/cliente/whatsapp` | cliente: Meu WhatsApp | painel-cliente | `numeros` | — |
| `/cliente/whatsapp/numero/:numeroId` | nenhum | painel-cliente | `numeros`; só em acesso da equipe | Página do número (spec O, O3), só na aba do "ver como" da equipe: o atalho está em Meu WhatsApp e na ficha do cliente (WhatsApp e IA). |
| `/cliente/whatsapp/numero/:numeroId/conexao` | nenhum | painel-cliente | `numeros`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/whatsapp/numero/:numeroId/quem-responde` | nenhum | painel-cliente | `atendimento_config`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/whatsapp/numero/:numeroId/limites` | nenhum | painel-cliente | `atendimento_config`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/whatsapp/numero/:numeroId/horario` | nenhum | painel-cliente | `atendimento_config`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/whatsapp/numero/:numeroId/equipe` | nenhum | painel-cliente | `atendimento_config`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/whatsapp/numero/:numeroId/contatos` | nenhum | painel-cliente | `atendimento_bloqueios` ou `atendimento_config`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/whatsapp/numero/:numeroId/comandos` | nenhum | painel-cliente | `atendimento_config`; só em acesso da equipe | Aba da página do número, na ficha do cliente (ver como). |
| `/cliente/envio-em-massa` | cliente: Envio em massa (só com a função liberada pela equipe, spec O5) | painel-cliente | `atendimento_envio_massa` | — |
| `/cliente/envio-em-massa/novo` | nenhum | painel-cliente | `atendimento_envio_massa` (editar) | Botão da lista de Envio em massa. |
| `/cliente/envio-em-massa/:id` | nenhum | painel-cliente | `atendimento_envio_massa` | Linha da lista de Envio em massa. |
| `/cliente/numeros-ignorados` | cliente: Números ignorados (a IA não responde; spec G3) | painel-cliente | `atendimento_bloqueios` | — |
| `/cliente/equipe` | cliente: Equipe | painel-cliente | `cliente_equipe` | — |
| `/cliente/plano` | cliente: Plano e pagamento | painel-cliente | qualquer usuário do cliente | — |
| `/cliente/ajuda` | cliente: Ajuda | painel-cliente | qualquer usuário do cliente | — |
| `/cliente/conta` | cliente: Minha conta | painel-cliente | qualquer usuário do cliente | — |
| `/cliente/**` | nenhum | — | — | Rota inexistente: "Página não encontrada", com botão para o Início do cliente (CAU3.7). |

## Painel da operação: PESSOAL e ATENDIMENTO

| Rota | Menu | Chave | Função / guard | Motivo de não ter item |
|---|---|---|---|---|
| `/` | nenhum | — | `telaInicialGuard` | Só decide e redireciona para a tela inicial de cada perfil (Conversas no PESSOAL; Visão geral ou Atendimento no ATENDIMENTO). |
| `/agentes` | equipe (só PESSOAL): Agentes | — | `agentes`; `soPessoalGuard` | — |
| `/agentes/novo` | nenhum | — | `agentes` (editar) | Botão "Novo agente" da lista. |
| `/agentes/:id` | nenhum | — | `agentes` | Linha da lista (editor na coluna da direita). |
| `/conversas` | equipe: Conversas (PESSOAL) e "Conversas (técnico)" (ATENDIMENTO) | — | `conversas` | — |
| `/conversas/:id` | nenhum | — | `conversas` | Detalhe aberto pela lista. |
| `/conversas/:id/memoria` | nenhum | — | `conversas` | Botão "Memória" do detalhe da conversa (redireciona para `mensagens`). |
| `/conversas/:id/memoria/mensagens` | nenhum | — | `conversas` | Aba da Memória. |
| `/conversas/:id/memoria/fatos` | nenhum | — | `conversas` | Aba da Memória. |
| `/conversas/:id/memoria/perfil` | nenhum | — | `conversas` | Aba da Memória. |
| `/conversas/:id/memoria/resumo` | nenhum | — | `conversas` | Aba da Memória. |
| `/atendimento/indicadores` | equipe (ATENDIMENTO): Visão geral | — | `atendimento_indicadores` | — |
| `/atendimento/sombra` | equipe (ATENDIMENTO): Sugestões da IA | — | `atendimento_sombra` | — |
| `/atendimento/envios` | equipe (ATENDIMENTO): grupo Deu Retorno (demonstração): Envio em massa | — | `atendimento_envio_massa` | — (saiu do menu na O1 e voltou na O5) |
| `/atendimento/envios/novo` | nenhum | — | `atendimento_envio_massa` (editar) | Botão da lista de Envio em massa. |
| `/atendimento/envios/:id` | nenhum | — | `atendimento_envio_massa` | Linha da lista de Envio em massa. |
| `/atendimento/aguardando` | equipe (ATENDIMENTO): Aguardando colaborador (contador) | — | `atendimento_fila` | — |
| `/atendimento/numeros/:numeroId` | nenhum | — | — | Redirecionamento do endereço antigo (spec 38) para `/numeros/:numeroId/quem-responde`. |
| `/atendimento` | equipe (ATENDIMENTO): Atendimento | — | `atendimento_conversas` | — |
| `/atendimento/:id` | nenhum | — | `atendimento_conversas` | Conversa aberta pela lista (coluna da direita). |
| `/logs` | equipe: grupo Administração (ATENDIMENTO) ou ícone do topo (PESSOAL) | — | `logs` | — |
| `/servicos` | equipe (só PESSOAL): Serviços | — | `servicos`; `soPessoalGuard` | — |
| `/servicos/novo` | nenhum | — | `servicos` (editar) | Botão "Novo serviço" da lista. |
| `/servicos/:id` | nenhum | — | `servicos` | Linha da lista. |
| `/numeros` | equipe: Números | — | `numeros` | — |
| `/numeros/:numeroId` | nenhum | — | `numeros`, `atendimento_config` ou `atendimento_bloqueios`; só ATENDIMENTO | Linha da lista de Números e tag de números do topo. |
| `/numeros/:numeroId/conexao` | nenhum | — | `numeros` | Aba da página do número. |
| `/numeros/:numeroId/quem-responde` | nenhum | — | `atendimento_config` | Aba da página do número. |
| `/numeros/:numeroId/limites` | nenhum | — | `atendimento_config` | Aba da página do número. |
| `/numeros/:numeroId/horario` | nenhum | — | `atendimento_config` | Aba da página do número. |
| `/numeros/:numeroId/equipe` | nenhum | — | `atendimento_config` | Aba da página do número. |
| `/numeros/:numeroId/contatos` | nenhum | — | `atendimento_bloqueios` ou `atendimento_config` | Aba da página do número. |
| `/numeros/:numeroId/comandos` | nenhum | — | `atendimento_config` | Aba da página do número. |
| `/custos` | equipe (só PESSOAL): Custos | — | `custos`; `soPessoalGuard` | — |
| `/usuarios` | equipe: ícone do topo (PESSOAL); no ATENDIMENTO vive em Pessoas (U5) | — | `master` | — |
| `/auditoria` | equipe: ícone do topo (PESSOAL) ou grupo Administração (ATENDIMENTO) | — | `master` | — |
| `/conta/termos` | conta: link "Termos" do topo da barra larga (ATENDIMENTO) e menu Conta | — | qualquer usuário | — (antes só existia no menu Conta da tela estreita). |
| `/docs` | equipe: Documentação | — | qualquer usuário | — |
| `/**` | nenhum | — | — | Rota inexistente: "Página não encontrada", com botão para o início (CAU3.7); `/` continua decidindo a tela inicial por perfil. |

## Painel da operação: a equipe (grupo "Deu Retorno", só `master` no ATENDIMENTO)

| Rota | Menu | Chave | Função / guard | Motivo de não ter item |
|---|---|---|---|---|
| `/equipe/clientes` | equipe: Deu Retorno > Clientes | `assistente.suporte.ativo` (`/api/status` `recursos.suporte`) | `master` | — (some com a chave desligada: a lista dá 404 na API) |
| `/equipe/esperando` | equipe: Deu Retorno > Esperando a equipe (todos os clientes) | — (a rota lê cada cliente na camada da equipe) | `master` | — |
| `/equipe/cadastros` | equipe: Deu Retorno > Cadastros (contador dos que aguardam) | — (a fila responde sempre) | `master` | — |
| `/equipe/leads` | equipe: Deu Retorno > Leads do site (contador dos novos) | — (responde sempre) | `master` | Spec LD: quem deixou o contato no formulário ou no botão do site. |
| `/equipe/planos` | equipe: Deu Retorno > Planos e preços | — (só as rotas do Asaas dão 404 com `cobranca.asaas.ativo` desligada) | `master` | — |
| `/equipe/cobranca/previa` | equipe: Deu Retorno > Prévia da régua | — (leitura; a régua em `desligada` só não envia) | `master` | — |
| `/equipe/atualizacoes` | equipe: grupo Deu Retorno (ATENDIMENTO), com o selo "Novo": Atualizações | — (rota da spec H; 404 no PESSOAL) | `master` | — |
| `/equipe/cores` | equipe: grupo Deu Retorno (ATENDIMENTO) e menu Conta da tela estreita: Cores do painel | — (rota da T2; 404 no PESSOAL) | `master` | — |
| `/equipe/ia` | equipe: grupo Deu Retorno (ATENDIMENTO): Configurações da IA (regras fixas, modelos de segmento, ajustes padrão) | — (rota da I2; 404 no PESSOAL) | `master` | — |
| `/equipe/membros` | nenhum | — (rota da I2c; 404 no PESSOAL) | `master` | Botão "Quem pode publicar a IA" dentro da tela Pessoas (permissão de publicar a IA; spec U5). |
| `/equipe/pessoas` | equipe: grupo Deu Retorno (ATENDIMENTO): Pessoas (equipe do Deu Retorno e usuários da conta da instalação) | — (rota da U5; 404 no PESSOAL) | `master` | — |
| `/equipe/acessos` | equipe: grupo Deu Retorno (ATENDIMENTO): Acessos do cliente (funções extras liberadas por cliente) | — (rota da O5; 404 no PESSOAL) | `master` | — |
| `/equipe/acessos/:id` | nenhum | — | `master` | Cliente escolhido na tela Acessos do cliente (spec O5) e botão da aba Envio em massa da ficha. |
| `/equipe/clientes/novo` | nenhum | — | `master` | Botão "Novo cliente" da tela de Clientes (D12) e item do menu Conta da tela estreita. |
| `/equipe/clientes/aceite` | nenhum | — | `master` | Botão "Registrar aceite" da tela de Clientes (D12). |
| `/equipe/clientes/:id` | nenhum | `suporte.ativo` | `master` | Linha da lista de Clientes (ficha do cliente). |
| `/equipe/clientes/:id/qualidade-da-ia` | nenhum | `suporte.ativo` | `master` | Aba "Qualidade da IA" da ficha do cliente (spec O2). |
| `/equipe/clientes/:id/conversas` | nenhum | `suporte.ativo` | `master` | Aba "Conversas" da ficha do cliente (spec O4): a tela de Atendimento no contexto do cliente, pelo acesso de ver da F4; `?estado=aguardando` abre no filtro "Esperando a equipe". |
| `/equipe/clientes/:id/conversas/:id` | nenhum | `suporte.ativo` | `master` | A conversa aberta dentro da aba "Conversas" (só leitura). |
| `/equipe/clientes/:id/indicadores` | nenhum | `suporte.ativo` | `master` | Aba "Indicadores" da ficha do cliente (spec O4): a Visão geral no contexto do cliente, com a Saúde do sistema. |
| `/equipe/clientes/:id/whatsapp-e-ia` | nenhum | `suporte.ativo` | `master` | Aba "WhatsApp e IA" da ficha do cliente (spec O3): abre a página do número pelo "ver como". |
| `/equipe/clientes/:id/agenda` | nenhum | `suporte.ativo` | `master` | Aba "Agenda" da ficha do cliente (spec AG8): situação da agenda (ligada, grupo, avisos ao dono) e uso da IA na agenda, pelo acesso de ver da F4. |
| `/equipe/clientes/:id/envio-em-massa` | nenhum | `suporte.ativo` | `master` | Aba "Envio em massa" da ficha do cliente (spec O5; opera pelo acesso da F4, mesmo com a função desligada). |
| `/equipe/clientes/:id/envio-em-massa/novo` | nenhum | `suporte.ativo` | `master` | Botão "Novo envio" da aba Envio em massa da ficha. |
| `/equipe/clientes/:id/envio-em-massa/:id` | nenhum | `suporte.ativo` | `master` | Linha da lista da aba Envio em massa da ficha. |
| `/equipe/clientes/:id/tecnico` | nenhum | `suporte.ativo` | `master` | Aba "Técnico" da ficha do cliente (spec O6): Conversas (técnico) e Logs só daquele cliente, pelo acesso de ver da F4. |
| `/equipe/clientes/:id/cobranca` | nenhum | — | `master` | Link "Cobrança do cliente" da ficha do cliente. |
| `/equipe/cadastros/:id` | nenhum | — | `master` | Botão "Abrir ficha" da fila de Cadastros. |

## O responsável de um cliente recém-aprovado (CAU3.3)

Com a grade padrão de `PropriedadesDaConta` (`numeros`, `atendimento_indicadores`, `atendimento_conversas`, `atendimento_envio`, `atendimento_fila`, `cliente_config`,
`atendimento_bloqueios`, `cliente_equipe`, `atendimento_exclusao`, `cliente_relatorio`) e a chave dos relatórios ligada, o servidor monta o menu
`inicio, conversas, esperando, configurar, whatsapp, relatorios, equipe, conta` (`MenuDoResponsavelTest`) e o casco acrescenta Plano e pagamento e Ajuda.

| Item | Computador (1024 px ou mais) | Celular (abaixo de 1024 px) |
|---|---|---|
| Início, Conversas, Esperando você | menu lateral | barra de baixo |
| Configurar a IA, Meu WhatsApp, Relatórios, Equipe, Plano e pagamento, Ajuda, Minha conta, Fale com a gente, Sair | menu lateral (nada atrás do "Mais") | atrás do "Mais" (não cabem oito itens na barra de baixo) |
| Conversa aberta e relatório aberto | só abrem por link (lista) | só abrem por link (lista) |

As funções `atendimento_envio` (enviar mensagem), `atendimento_bloqueios` (bloquear contato) e `atendimento_exclusao` (apagar dados do contato) são ações dentro da
conversa: não têm tela, então não têm item de menu. Sem a chave dos relatórios, o servidor não manda `relatorios` e o item some (a API daria 404).

## Portas da raiz do domínio (CAU3.6, só ATENDIMENTO)

`GET /` leva a `/admin/` (302); `GET /saude` devolve `{"status":"ok"}`; `/cadastro`, `/login` e `/termos/**` na raiz levam ao mesmo caminho sob `/admin`. Os links dos e-mails
(`LinksDaConta`, `AlertasDaEquipe`, `AvisoDoFimDoTeste`, `GoogleController`) já nascem com `/admin/...`. No PESSOAL a raiz segue o ping.

## Tamanho das telas que o Início promete e não existem (D13, fora da spec)

O Início do cliente mostra "Clientes retomados" e "Próximos passos marcados" como números; não há tela para o detalhe. Só o tamanho estimado:

- **Retomadas: M.** O backend já grava (`retomada_envio`, `retomada_config`, `LacoDaRetomada`, `NumerosDasRetomadas`) e a configuração tem GET/PUT
  (`RetomadaController`), sem nenhuma tela. Falta uma rota de lista (por número e período: quem foi retomado, quando, em qual tentativa, respondeu ou não, com o
  mesmo critério de `NumerosDasRetomadas`), a tela de lista com filtros e o link para a conversa, e a tela de configuração (liga/desliga, tentativas, janela). Rota nova
  em `openapi-atendimento.json`, golden, RLS e isolamento por conversa nos testes: duas telas e uma rota nova, por isso M.
- **Próximos passos: P a M.** A tabela `proximo_passo` já tem o resumo (nome, procedimento, preferência de horário) e a situação (`pre_agendado`, `marcado`,
  `cancelado`). Uma lista só de leitura (rota nova + tela) é P. Vira M se a tela precisar marcar como "marcado": hoje nada escreve `marcado` (a situação é da VG2,
  a integração com a agenda), então o botão depende dessa decisão.
