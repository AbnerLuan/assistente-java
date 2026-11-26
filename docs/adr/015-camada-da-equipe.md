# ADR-015 — Camada da equipe Deu Retorno: schema próprio, chave separada e caminho explícito

- **Status:** Proposta (sessão, spec F4, 2026-11-25); a F4a muda onde a senha do dono é conferida e espera o ok do dono antes do merge.
- **Decide:** onde moram os dados da equipe Deu Retorno (acima dos clientes), como o cliente nunca os vê, como a equipe entra num cliente e o que fica na
  auditoria dele.

## Contexto

A decisão 3 de `docs/fundacao/README.md` põe o dono como membro da equipe guardado no banco, e o cofre exige que a equipe viva **fora do RLS do cliente** e que o
cliente nunca veja essa camada. O RLS da ADR-014 isola por `tenant_id`; uma tabela da equipe não tem cliente. Pôr a equipe dentro de um cliente (um
`painel_usuario` do cliente 1 com uma marca) misturaria a operação do Deu Retorno com a equipe; um papel com `BYPASSRLS` para a equipe tiraria o RLS de tudo o que
ela faz, e o acesso a um cliente precisa justamente valer o RLS dele.

## Decisão

1. **Schema `equipe`, fora de `public`.** Toda tabela da camada (`equipe.membro` na F4a; `acesso`, `conta`, `plano`, `assinatura` e `pagamento` na F4b) tem RLS
   ligada e **forçada** e **uma política só**, `camada_da_equipe`, por uma chave separada, `app.camada`:
   `USING` e `WITH CHECK` por `equipe.app_camada_atual() = 'equipe'` (`nullif(current_setting('app.camada', true), '')`; qualquer outro valor, inclusive `'EQUIPE'`,
   `' equipe'` e `'equipe '`, fecha). Nenhuma tabela da camada tem `tenant_id`. `public` não muda: a `ConferenciaDoIsolamento` da imagem anterior só olha
   `public`, então a volta da F4 continua sem script.
2. **O "nunca vê" fica no banco.** Toda conexão de cliente sai do pool com `app.camada` vazio e lê zero linhas da camada. `ClienteNaConexao` põe **as duas** chaves
   (`app.tenant_id` e `app.camada`) em toda retirada e zera as duas na devolução (a retirada sempre sobrescreve, como na ADR-014).
3. **O contexto ganha a equipe** (`ContextoDoCliente`): três formas e só elas: cliente (`app.tenant_id = <id>`), camada da equipe (`app.camada = 'equipe'`, sem
   cliente) e global. `naCamadaDaEquipe` só roda sem contexto, de dentro de uma sessão da equipe sem acesso ou no lugar do cliente provisório que o filtro ligou do
   token numa rota sem sessão (o login); `entrarNoCliente` só roda dentro da camada, e é o **único** aninhamento de cliente permitido. Transação aberta proíbe as
   duas. Só `base/equipe/` e `base/cliente/` os chamam (ArchUnit), e o SQL que cita o schema `equipe` só existe em `base/equipe/` (busca no fonte).
4. **O dono é o membro `dono`.** `equipe.membro` (login único, scrypt, papel `dono` ou `equipe`, `versao_sessao`); um dono por instalação (índice único parcial). A
   `ADMIN_PASSWORD` só **cria** o dono na primeira subida (`SementeDoDono`); depois ela não redefine nada. O token do membro é `e:<id>` com `v`; o `admin` de antes
   vale até o `exp` como sessão do dono. Logins únicos entre `equipe.membro` e `painel_usuario` por gatilhos (`SQLSTATE 23505`).
5. **Auditoria.** A linha de escrita do membro leva `usuario_id NULL` e `login 'equipe:<login>'` (o filtro "Administrador" continua achando). Na F4b, o acesso a um
   cliente grava a abertura, cada escrita e o encerramento na `painel_auditoria` **do cliente acessado** (leituras não viram linha uma a uma), e nenhum acesso existe
   sem a linha de abertura.
6. **Recuperação.** `EquipeCli` (dentro da jar, `deploy/vps/equipe.sh`), como o dono do schema, com a senha pela entrada padrão; sobe a `versao_sessao`.

## Risco aceito

Como na ADR-014: a aplicação pode mudar `app.camada` com `set_config` (precisa dele para o `ClienteNaConexao`), então só uma **injeção de SQL** a faria abrir a
camada; todo SQL é parametrizado. A regra de código (`naCamadaDaEquipe` só do caminho certo) é a trava de quem escreve o código; o banco é a trava de quem só
consegue uma conexão de cliente.

## Consequências

- Tabela nova da equipe vai no schema `equipe`, com `ENABLE` + `FORCE` e a política `camada_da_equipe`, sem `tenant_id`. Tabela de negócio nova segue a ADR-014.
  A `ConferenciaDoIsolamento` confere as duas famílias na subida e o `CatalogoDoIsolamentoTest` lê o catálogo e reprova o que faltar.
- `contar.sh` conta também as tabelas do schema `equipe`; backup e restauração (`pg_dump` do banco todo) já a levam.
- A volta da F4a (V10 para V9) só acrescenta; a imagem anterior volta a conferir a senha do dono pela `ADMIN_PASSWORD` do `.env`, que por isso **precisa** estar
  lá (o `atualizar-java.sh` recusa a volta sem ela).
- O que isto não faz: telas da equipe, rotas para criar membros, conta/cobrança (a F4b traz o acesso entre clientes, a situação do cliente e o modelo comercial).
