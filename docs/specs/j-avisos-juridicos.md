# J — Avisos jurídicos: e-mail antes do fim do teste, confirmação do aceite e guarda dos registros de acesso

## Objetivo

Fazer o sistema cumprir o que os termos da Deu Retorno dizem (itens 1 a 4 da pendência de 2026-11-26, revisão jurídica, riscos A3, M5 e M8 do
relatório `deuretorno-termos-revisao/00-relatorio.md`): (1) avisar o responsável da clínica por e-mail 3 dias antes do fim do teste; (2) confirmar por
e-mail cada aceite de termos, com a versão e o link do texto aceito; (3) guardar por 6 meses, e não mais, o registro de acesso ao painel (IP, data e
hora); (4) conferir que a retenção das conversas é a de 180 dias que os termos dizem. A renovação anual 30 dias antes não entra (D3).

Pronto quando: com a chave `assistente.avisos-juridicos.ativo` ligada, a clínica em teste recebe o e-mail no dia certo uma vez só, quem aceita os
termos (cadastro, painel ou aceite manual) recebe a confirmação com os documentos e os links, o login do painel deixa o registro de acesso por 6
meses e o expurgo o apaga depois; com a chave desligada nada disto muda para ninguém, a não ser o registro de acesso (D8, que não depende da chave).

Base: `origin/spec-r1-relatorios` (C2, S1/S2, P2 e R, migrações V17 a V21). A ordem de merge termina em C3 V22, P3 V23, P4 V24, S3/S4 V25 e R3 V26;
esta entrega entra depois delas, com a migração **V27**.

## Levantamento do que o código faz hoje (D4, "registros de acesso" e "retenção das conversas")

Lido em `origin/spec-r1-relatorios`, 2026-11-27.

| Dado | O que grava | Prazo de expurgo hoje | Serve ao Marco Civil, art. 15? |
|---|---|---|---|
| `painel_auditoria` (por cliente) | uma linha por escrita autenticada (POST/PUT/PATCH/DELETE), leitura sensível e abertura/encerramento de acesso da equipe: usuário, login, método, rota, alvo, status, `criado_em` em hora local sem fuso. **Sem IP.** | **nenhum** (nada a apaga; `Auditoria`/`RepositorioDeAuditoria` só leem e inserem) | não: sem IP, e login não é escrita autenticada |
| `equipe.acesso` | quem da equipe entrou em qual cliente, modo, motivo, `aberto_em`, `expira_em`, `encerrado_em` (timestamptz). **Sem IP.** | nenhum (histórico, a aplicação não apaga) | não: sem IP |
| `log_servidor` (global) | linhas do log da aplicação (nível, mensagem, hora local sem fuso), tokens e segredos mascarados | **7 dias** (`RepositorioDeLogs.DIAS_RETENCAO`, expurgo diário, lotes de 5000) | não: é log técnico, e o `getRemoteAddr` do login nunca vai para ele (a linha é "Sessão aberta pelo usuário N") |
| login (`SessaoController`) | só `painel_usuario.ultimo_login_em` / `equipe.membro.ultimo_login_em`, **sobrescrito a cada login**; o IP só vai ao `BloqueioDeLogin`, em memória, para a trava de força bruta | o bloqueio esquece em minutos | **não: não há registro de acesso nenhum** |
| `aceite` | documento, versão, sha256, `aceito_em`, **IP**, agente, origem | nenhum (5 anos nos termos; a aplicação só insere) | é registro de aceite, não de acesso |
| `equipe.tentativa` | contagem por IP/e-mail (hash HMAC) do cadastro | 24 h | não |
| Caddy | o site do painel **não tem a diretiva `log`** (sem access log) | — | não |

Conclusão: **nada apagava antes de 6 meses, porque nada guardava registro de acesso.** O que o código guarda com IP (aceite) é de outra finalidade, e
o que tem data de acesso (`painel_auditoria`, `equipe.acesso`) não tem IP. A promessa da Política ("registros de acesso ao painel, 6 meses") não tinha
lastro. Esta entrega cria o registro (D8) e o expurgo de 6 meses dele; `painel_auditoria`, `equipe.acesso` e `log_servidor` ficam como estão.

**Retenção das conversas.** `Retencao` (ATENDIMENTO, 04:00) apaga as mensagens com mais de `RETENCAO_MENSAGENS_DIAS`; a variável vem vazia no
`application.properties` (`${RETENCAO_MENSAGENS_DIAS:}`) e `Retencao.lerDias` devolve o **padrão `MENSAGENS_DIAS_PADRAO = 180`**. Os termos
(`tratamento-de-dados` 9.1 e `privacidade` §6) dizem 180 dias como padrão do sistema. **Bate: nenhum código muda.** Fica registrado para o dono: o
`.env` da produção precisa continuar sem `RETENCAO_MENSAGENS_DIAS` (ou com 180); um valor maior contradiz os termos. O `RetencaoTest` já prova a
fronteira (180 ficam, 181 saem, sem variável).

## Decisões

- **D1 (decisão da sessão): e-mail ao responsável 3 dias antes do fim do teste.** Fim do teste = `teste_ate` da assinatura viva quando existir (assinatura **só cancelada** não vale: `InicioDoTeste` devolve o fim nulo e vale o padrão, sem mudar o início);
  senão início + 29 dias (o dia 30 é o último, como `PeriodoDoMes.fimDoTeste`). O início e o fim vêm do `InicioDoTeste`. O e-mail sai **uma vez só**, às 09:00
  do fuso da instalação (o do `Clock`), no dia em que faltam 3 dias (dia do fim menos 3); se a volta só roda depois das 09:00 desse mesmo dia, sai
  nesse dia; em outro dia, nunca (o texto diria "3 dias" e seria falso). O texto diz quando o teste termina, o que acontece depois (do
  `termo-do-teste` §3: a assinatura começa no dia seguinte ao fim, com a primeira cobrança do plano contratado; 7 dias para desistir depois da
  primeira cobrança; como cancelar antes) e dá o link do painel e o do termo. Sem valores em reais no e-mail (dependem do plano e da proposta).
- **D1.1 (decisão da sessão): idempotência na camada do cliente.** Tabela `aviso_juridico` (com `tenant_id` e a política padrão), não no schema
  `equipe`. Motivo: o aviso é um fato do cliente (some com ele), a tarefa trabalha no contexto de cada cliente pelo `PercursoDosClientes` e a camada da
  equipe não se abre dentro de uma sessão de cliente; ler o responsável (`painel_usuario`) e reservar o aviso ficam na mesma conexão. A chave é
  `(tenant_id, chave)`, com `chave = 'fim-do-teste'`. A volta **reserva** (INSERT ... ON CONFLICT DO NOTHING; só quem insere envia), envia e, se o envio
  falha, **solta a reserva** (DELETE) para a volta seguinte do mesmo dia tentar de novo. Duas instâncias ou duas voltas enviam uma vez; a
  `Idempotency-Key` `fim-do-teste:<cliente>` vai no envio como segunda barreira (queda entre reservar e enviar perde o e-mail, nunca o duplica).
- **D1.2 (decisão da sessão): quem recebe.** O **responsável**, pela mesma regra do painel (`PainelDoCliente.responsavel`): o usuário **ativo** de menor id
  cujas permissões efetivas têm `atendimento_exclusao` em `editar`. A regra mora em `Permissoes.ehResponsavel` e `Permissoes.usuarioResponsavel`, usadas pelo painel e
  pelos avisos (sem duplicar). O login dele é o e-mail (spec C, D3). Sem nenhum responsável, ou com login que não tem forma de e-mail: nada sai nem se reserva, um
  `WARN` com o id do cliente (sem o login). Vale também para o aceite manual (D2).
- **D1.3 (decisão da sessão): quem não recebe.** Percurso `ATIVOS` (cliente suspenso, encerrado ou pendente não recebe) e nunca o cliente da instalação.
  Cliente sem início de teste (sem aprovação nem assinatura) não recebe.
- **D1.4 (decisão da sessão): estrutura.** `SmartLifecycle` com volta a cada 5 minutos, percurso por cliente com falha isolada, no padrão da F3a e de
  `MarcosDoRelatorio`; a lista (cliente, início, fim) é lida uma vez por volta na camada da equipe, e o resto roda no contexto de cada cliente. O envio é fora de qualquer contexto (a cota do e-mail é da camada da equipe) e qualquer `RuntimeException` de um cliente solta a reserva dele e deixa os outros seguirem; como o `EnvioDeEmail` só lança antes de entregar (a contagem da cota depois da entrega nunca lança), a reserva de quem já recebeu fica. Sem versão vigente do `termo-do-teste` o link não é inventado: nada sai nem se reserva. Classe de
  cota do e-mail: `OPERACAO` (a reserva existe para o que a operação não pode perder). Atrás da chave `assistente.avisos-juridicos.ativo`, desligada:
  sem ela nenhum bean da tarefa sobe.
- **D2 (decisão da sessão): confirmação do aceite por e-mail.** Sai depois de cada aceite gravado: na verificação do e-mail da C2 (`origem cadastro`), no
  painel (`POST /api/conta/aceites`, `origem painel`) e no aceite manual da equipe da C1 (`origem manual`). Um e-mail por ação, com todos os
  documentos que ela gravou: título, versão e o link da versão aceita. Vai para o e-mail do usuário que aceitou (o login dele); no aceite manual, que
  não tem usuário, para o do responsável do cliente (que é quem aceitou por escrito no WhatsApp). Só sai se a ação gravou linha nova (reaceitar o
  que já foi aceito é idempotente e não manda nada). Mesma chave da D1.
- **D2.1 (decisão da sessão): o link.** Já existe a rota pública `GET /api/conta/termos/{documento}/{versao}` (spec C, D8; `TermosController`, sem
  sessão, devolve o markdown da versão com o sha256 do manifesto): o e-mail usa **ela**, em `assistente.conta.endereco-publico`. Nenhuma rota nova, o
  contrato fica idêntico. (Limite conhecido: o navegador pode baixar o `.md` em vez de exibir; uma página renderizada fica para a C3 ou a spec do site.)
- **D2.2 (decisão da sessão): envio em segundo plano e idempotência.** A leitura dos documentos e do destinatário roda no contexto do cliente de quem aceitou; o envio vai
  para o **executor próprio** da `ConfirmacaoDoAceite` (2 threads daemon, sem contexto: a cota do e-mail fica na camada da equipe), e não para o
  `EnvioDeEmail.enviarEmSegundoPlano`. Uma falha (carteiro falhando, desligado ou sem cota) só loga e **não desfaz o aceite** nem muda a resposta. `Idempotency-Key` =
  `aceite:<id>`, com o id da primeira linha que a ação gravou. Sem tabela própria: a linha do aceite é a prova de que a ação aconteceu e só ela dispara o e-mail. Classe
  de cota `CADASTRO`.
- **D3 (decisão da sessão): renovação anual 30 dias antes: fora do escopo.** Depende da assinatura e da cobrança do Asaas (spec A), que não estão nesta
  base. Registrado em `docs/pendencias.md`; a Política e o Contrato continuam com a promessa marcada [A CONFIRMAR] até a A.
- **D4 (decisão da sessão): registro de acesso ao painel por 6 meses (Marco Civil, art. 15).** Hoje não há registro (levantamento acima). Cria-se,
  **sem chave** (é dever legal, e guardar só IP, usuário e hora não muda comportamento), um registro de cada **sessão aberta por uma porta de entrada**: o login (usuário do cliente e membro), o `POST /api/conta/verificar` (que emite `u:<id>`) e o `POST /api/auth/passe/trocar` (que emite `e:<dono>`). `renovar` e a troca da própria senha só continuam uma sessão que já foi registrada ao abrir; os outros usos de `ServicoDeToken.emitir` são esses cinco. Um registro de cada **login bem-sucedido**: no cliente
  (`registro_de_acesso`: usuário, login, IP, `momento timestamptz`, UTC no banco) e na equipe (`equipe.registro_de_acesso_do_membro`: membro, IP, momento). O
  expurgo diário apaga o que tem **mais de 6 meses de calendário** (`momento < agora - 6 meses`): nunca antes de 6 meses, e não guarda mais do que isso
  (art. 16). Falha ao gravar o registro **não derruba o login** (um `WARN` com o tipo do erro, sem IP). Não grava tentativas erradas (a trava de força
  bruta é outra coisa) nem cada requisição: o registro é o do início da sessão; o "ver como" da equipe continua no `equipe.acesso`.
- **D4.1 (decisão da sessão, avisar o dono): `painel_auditoria`, `equipe.acesso` e `log_servidor` não mudam.** Não são registro de acesso (sem IP) e o
  prazo deles é outro assunto: a auditoria e o acesso da equipe nunca expiram hoje (é uma pergunta de LGPD para depois, art. 16 vale para dado
  pessoal), e o log do servidor é de 7 dias por desenho.
- **D4.2 (decisão da sessão): a retenção das conversas já bate com os termos (180 dias).** Nada muda no código (levantamento). Os termos não são
  alterados.

## Escopo

- Spec, migração `V27__aviso_juridico.sql` com `aviso_juridico`, `registro_de_acesso` e `equipe.registro_de_acesso_do_membro`, Dockerfile com o label `27` e o elo
  `27 -> 26` no `atualizar-java.sh`.
- `AvisoDoFimDoTeste` (D1) e `ConfirmacaoDoAceite` (D2), em `base/avisos`, com os modelos de e-mail.
- Os três pontos de aceite chamam a confirmação: `ContaDoCliente.aceitar`, `Verificacao.verificar`, `AceiteManualDaEquipe.registrar`.
- `RegistroDeAceites` devolve o id da linha nova (sem mudar o que já faz).
- Registro de acesso no login (`SessaoController`) e os dois expurgos de 6 meses (`ParteDoExpurgo`).
- A chave `assistente.avisos-juridicos.ativo=false` e `assistente.avisos-juridicos.tarefas-de-fundo=true` no `application.properties`.
- Testes dos CAJ abaixo e a atualização dos testes do catálogo (tabelas de negócio e grants) e da cadeia de migrações.

## Fora do escopo

- Renovação anual 30 dias antes (D3); qualquer aviso de cobrança, que é do Asaas (spec A); WhatsApp (nada sobre cobrança nem aceite vai por WhatsApp).
- Alterar os termos (`src/main/resources/termos/`) ou o manifesto; página renderizada dos termos; assinatura do e-mail pela API da Resend além do que o
  `EnvioDeEmail` já faz.
- Registro de acesso de cada requisição, de tentativa errada de login e do acesso por token da Central ou do webhook; expurgo de `painel_auditoria`,
  `equipe.acesso` e `log_servidor`; IP no `equipe.acesso`.
- Exportação e exclusão de dados pelo painel; salt por cliente no hash da lista de supressão; instalar access log no Caddy.

## Arquivos e interfaces

Novos (pacote `br.com.confirmia.assistente.base.avisos`, `@NullMarked`, não depende de módulo de negócio):
- `AvisoDoFimDoTeste` (`SmartLifecycle`, `@NoPerfilAtendimento`, `@ConditionalOnProperty assistente.avisos-juridicos.ativo`): `volta()` devolve o
  `PercursoDosClientes.Resultado`; laço de 5 min pelo `Monotonico`.
- `RepositorioDeAvisos` (JDBC): `responsavel()` (login do usuário de menor id), `reservar(chave)`, `soltar(chave)`.
- `ConfirmacaoDoAceite`: `confirmar(List<Long> idsDosAceites)` no contexto do cliente; monta e dispara em segundo plano.
- `ModelosDeAvisoJuridico`: `fimDoTeste(...)` e `confirmacaoDoAceite(...)`, `Email` em HTML e texto, no estilo de `ModelosDeEmail`.
- `base/seguranca/RegistroDeAcessos` (cliente) e `base/equipe/RegistroDeAcessosDaEquipe` (equipe), cada um com a sua `ParteDoExpurgo`.

Alterados: `RegistroDeAceites` (`gravar` devolve o id novo; `registrar` continua igual), `ContaDoCliente`, `Verificacao`, `AceiteManualDaEquipe`,
`SessaoController` + `RepositorioDaEquipe.registrarLogin(id, ip)`, `PropriedadesDaConta` (só leitura do endereço público), `application.properties`,
`Dockerfile`, `deploy/vps/atualizar-java.sh`, `docs/adr/014-isolamento-por-cliente.md` (tabelas novas), `docs/pendencias.md`.

Migração **V27** (aditiva, compatível com a imagem anterior: só tabelas novas):
- `aviso_juridico (tenant_id, id, chave text, reservado_em timestamptz)`, único `(tenant_id, chave)`; RLS por cliente (padrão da V21); a aplicação:
  `SELECT, INSERT, DELETE`.
- `registro_de_acesso (tenant_id, id, usuario_id bigint SEM FK, login text, ip text, momento timestamptz)`, índice `(tenant_id, momento)`; RLS por cliente;
  a aplicação: `SELECT, INSERT, DELETE` (o DELETE é do expurgo; não há UPDATE).
- `equipe.registro_de_acesso_do_membro (id, membro_id bigint SEM FK, ip text, momento timestamptz)`, índice `(momento)`; RLS `camada_da_equipe`; `SELECT, INSERT,
  DELETE`. Sem FK: o registro sobrevive ao usuário e ao membro, como a auditoria.

Contrato da API: **nenhuma rota nova nem alterada** (`ContratoDasRotas*Test` verdes sem mudar `docs/contrato/`).

## Critérios de aceite

D1, fim do teste:
- **CAJ.1** Dado a chave desligada (padrão), quando a aplicação sobe e o relógio passa pelo dia D-3 às 09:00, então nenhum bean da tarefa existe e nenhum
  e-mail sai.
- **CAJ.2** Dado um cliente ativo com `teste_ate` em D, quando a volta roda no dia D-3 às 09:00 ou depois, então sai um e-mail ao login do responsável,
  com a data do fim, o que acontece depois, o link do painel e o do termo do teste, e a `Idempotency-Key` `fim-do-teste:<cliente>`.
- **CAJ.3** Dado um cliente sem `teste_ate`, quando o teste começou no dia I, então o aviso sai no dia I+26 (fim = I+29).
- **CAJ.4** Antes das 09:00 do dia D-3, e em D-4, D-2 e depois do fim, nada sai.
- **CAJ.5** Duas voltas seguidas, ou duas instâncias, enviam um e-mail só; a linha de `aviso_juridico` fica.
- **CAJ.6** O cliente da instalação, um suspenso, um encerrado, um pendente e um sem início de teste não recebem.
- **CAJ.7** Quando o envio de um cliente falha (provedor ou banco), o outro cliente é atendido, a reserva do que falhou é solta e a volta seguinte envia.
- **CAJ.8** Com o carteiro desligado, sem cota ou sem responsável, nada fica reservado e nenhuma exceção sobe; ao ligar, a volta do mesmo dia envia.
- **CAJ.9** O log da tarefa não traz e-mail nem login; login que não é e-mail não gera envio.

D2, confirmação do aceite:
- **CAJ.10** Dado o cadastro por e-mail da C2, quando o link é verificado e os aceites gravados, então sai um e-mail ao e-mail da conta com os dois
  documentos, a versão de cada um, o link da versão e a chave `aceite:<id>`.
- **CAJ.11** Dado o aceite pelo painel (`POST /api/conta/aceites`), então o e-mail vai ao responsável que aceitou, com os documentos pedidos.
- **CAJ.12** Dado o aceite manual da equipe, então o e-mail vai ao responsável do cliente, não à equipe.
- **CAJ.13** Aceitar de novo o que já foi aceito (nenhuma linha nova) não envia nada.
- **CAJ.14** Se o envio falha (carteiro falhando, desligado ou sem cota), o aceite continua gravado e a resposta da rota é a mesma de sempre.
- **CAJ.15** Com a chave desligada nenhum e-mail de aceite sai, em nenhum dos três caminhos.
- **CAJ.16** O link do e-mail aponta para `/api/conta/termos/{documento}/{versao}` e, aberto sem sessão, devolve o texto cujo sha256 é o do manifesto.

D4, registros de acesso e retenção:
- **CAJ.17** Um login bem-sucedido de usuário do cliente grava uma linha em `registro_de_acesso` com o usuário, o login, o IP e o momento com fuso; um login
  recusado não grava.
- **CAJ.18** Um login de membro da equipe (só com a senha do dono, ou por login) e o passe entre painéis aceito gravam em `equipe.registro_de_acesso_do_membro` com o membro, o IP e o momento; a verificação do cadastro grava em `registro_de_acesso`.
- **CAJ.19** O expurgo apaga o registro com mais de 6 meses de calendário e mantém o de exatamente 6 meses e o mais novo, nas duas tabelas, em todos os
  clientes (inclusive suspenso e encerrado).
- **CAJ.20** O cliente B nunca vê, apaga nem altera a linha de A em `aviso_juridico` e `registro_de_acesso` (RLS); a aplicação não tem UPDATE nas três tabelas novas, e a da equipe só responde na camada (`PrivilegiosDaV27Test`).
- **CAJ.21** Se a gravação do registro falha, o login ainda abre a sessão e o log não traz o IP.
- **CAJ.22** Sem `RETENCAO_MENSAGENS_DIAS`, as mensagens com mais de 180 dias saem e as de 180 ficam (já provado por `RetencaoTest`; sem código novo).

Infra:
- **CAJ.23** A V27 aplica sobre a V21 do esquema e só acrescenta (nenhuma tabela, coluna ou política existente muda); o Dockerfile tem o label 27 e o
  `atualizar-java.sh` tem o elo `27 -> 26`.
- **CAJ.24** `ArchUnit`, `ContratoDasRotas*Test`, `SemRedeTest` e `MapaDeVariaveisTest` verdes; nenhum aviso novo em `scripts/ci_avisos.py`.

## Testes exigidos

- CAJ.1, CAJ.5 a CAJ.9: `AvisoDoFimDoTeste*Test` (PostgreSQL de teste, relógio fixo, `CarteiroFalso`, dois clientes, volta chamada direto).
- CAJ.2 a CAJ.4: o mesmo, com a hora e o dia variados (fronteiras 08:59 e 09:00; D-4, D-3, D-2).
- CAJ.10 a CAJ.16: `ConfirmacaoDoAceiteTest` sobre `BaseDoCadastro` (cadastro, painel e manual pela rota; carteiro falso; chave ligada e desligada).
- CAJ.17 a CAJ.21: `RegistroDeAcessoTest` (login por rota, expurgo com o relógio, RLS, falha injetada).
- CAJ.20 e CAJ.23: `CatalogoDoIsolamentoTest` (tabelas de negócio e grants) e `VoltaDaV27ParaV26Test` na linha da `VoltaDaV21ParaV20Test`.
- CAJ.22: `RetencaoTest` (já existe).
- Os testes de contagem de migrações e de volta que dependem de migrações que ainda não estão nesta base (V22 a V26) ficam anotados em
  `docs/pendencias.md` para a integração.

## Verificação ponta a ponta

- `./mvnw.cmd -B test -Dtest='br.com.confirmia.assistente.base.avisos.**.*Test,br.com.confirmia.assistente.conta.**.*Test,br.com.confirmia.assistente.arquitetura.*Test,br.com.confirmia.assistente.contrato.ContratoDasRotas*Test,br.com.confirmia.assistente.SemRedeTest' -Dsurefire.failIfNoSpecifiedTests=false`
  e `python scripts/suite.py backend` antes do PR.
- Depois do deploy (chave desligada): login no painel e conferir uma linha em `registro_de_acesso`; nenhum e-mail novo. Para ligar a chave: pôr
  `assistente.avisos-juridicos.ativo=true`, ter um cliente de teste com `teste_ate` daqui a 3 dias e ver o e-mail às 09:00 no próprio endereço dele.
- Conferir no `.env` da produção que `RETENCAO_MENSAGENS_DIAS` está vazia ou é 180.

## Perguntas ao dono

1. Ligar `assistente.avisos-juridicos.ativo` na produção quando? (A Política e o Termo do teste só podem prometer o aviso depois disso.)
2. Aceita o registro de acesso só do login (D4), sem cada requisição? Se o advogado exigir mais, é outra spec.
3. `painel_auditoria` e `equipe.acesso` nunca expiram: definir prazo é decisão de LGPD (D4.1).
