import { soNoVerComoGuard } from './cliente/so-no-ver-como.guard';
import { Routes } from '@angular/router';
import { authGuard, cascoDaOperacaoGuard } from './core/auth.guard';
import { soAtendimentoGuard, soPessoalGuard, telaInicialGuard } from './core/perfil.guard';
import { ExigenciaDaRota, permissaoGuard } from './core/permissao.guard';
import { soSemSessaoGuard } from './core/so-sem-sessao.guard';
import { alteracoesPendentesGuard } from './shared/alteracoes-pendentes.guard';
import { soNoModoClienteGuard } from './cliente/modo.guard';
import { pendenteGuard } from './conta/pendente.guard';
import { ABAS_DO_NUMERO } from './numeros/numero/rotas-do-numero';
import { RAIZ_DO_NUMERO } from './numeros/numero/numero-contexto';
import { CONTEXTO_DOS_ENVIOS } from './atendimento/envios/contexto-dos-envios';

// Spec 13: o que cada tela pede (core/permissao.guard.ts); o servidor confere de novo na API.
function exige(exigencia: ExigenciaDaRota): ExigenciaDaRota {
  return exigencia;
}

export const routes: Routes = [
  {
    path: 'login',
    title: 'Entrar',
    loadComponent: () => import('./login/login.page').then((m) => m.LoginPage),
  },
  {
    // Spec 09: pública, como o login; troca o passe vindo do outro painel por uma sessão daqui.
    path: 'entrar',
    title: 'Entrar',
    loadComponent: () => import('./entrar/entrar.page').then((m) => m.EntrarPage),
  },
  {
    // Spec Suporte, S3: a aba do "ver como"; pública como o /entrar (o acesso vem no fragmento e vale só em memória, sem sessão guardada)
    path: 'acesso',
    title: 'Ver como',
    loadComponent: () => import('./acesso/acesso.page').then((m) => m.AcessoPage),
  },
  {
    // Spec C, C2: o cadastro por e-mail e a senha esquecida; públicas (só valem com a chave cadastro-aberto ligada: sem ela a API responde 404 e a tela mostra o erro)
    path: 'cadastro',
    title: 'Criar conta',
    canActivate: [soSemSessaoGuard],
    loadComponent: () => import('./conta/cadastro.page').then((m) => m.CadastroPage),
  },
  {
    // Spec U, U1: a leitura pública dos termos (sem login): a versão vigente ou uma versão guardada
    path: 'termos/:documento',
    title: 'Termos',
    loadComponent: () => import('./termos/termo-publico.page').then((m) => m.TermoPublicoPage),
  },
  {
    path: 'termos/:documento/:versao',
    title: 'Termos',
    loadComponent: () => import('./termos/termo-publico.page').then((m) => m.TermoPublicoPage),
  },
  {
    path: 'conta/verificar',
    title: 'Confirmar e-mail',
    loadComponent: () => import('./conta/verificar.page').then((m) => m.VerificarPage),
  },
  {
    // Spec E: o link do convite da Equipe (e-mail) cai aqui com o token no fragmento; público (o aceite é que abre a sessão), fora do casco
    path: 'conta/convite',
    title: 'Convite',
    loadComponent: () => import('./conta/convite.page').then((m) => m.ConvitePage),
  },
  {
    // Spec C, C4: o retorno do Google cai aqui com o código de troca no fragmento; público (a troca é que abre a sessão)
    path: 'conta/google',
    title: 'Entrar com Google',
    loadComponent: () => import('./conta/google.page').then((m) => m.GooglePage),
  },
  {
    path: 'conta/senha',
    title: 'Senha',
    loadComponent: () => import('./conta/senha-da-conta.page').then((m) => m.SenhaDaContaPage),
  },
  {
    path: 'conta/aguardando',
    title: 'Aguardando ativação',
    canActivate: [authGuard],
    loadComponent: () => import('./conta/aguardando.page').then((m) => m.AguardandoPage),
  },
  {
    // Spec C, C3: o formulário de ativação em passos, fora do casco (o cliente pendente não tem o painel); o servidor só deixa o responsável de um cliente pendente salvar
    path: 'conta/ativacao',
    title: 'Ativar a conta',
    canActivate: [authGuard],
    loadComponent: () => import('./conta/ativacao.page').then((m) => m.AtivacaoPage),
  },
  {
    // Spec 13: fora do Shell, como o login. Com trocar_senha, é a única tela que abre.
    path: 'senha',
    title: 'Trocar senha',
    canActivate: [authGuard, permissaoGuard],
    loadComponent: () => import('./senha/senha.page').then((m) => m.SenhaPage),
  },
  {
    // Spec 13: usuário sem nenhuma função.
    path: 'sem-acesso',
    title: 'Sem acesso',
    // Spec C, C3: o usuário de um cliente pendente vai para "Aguardando ativação" em vez de "Sem acesso"
    canActivate: [authGuard, permissaoGuard, pendenteGuard],
    loadComponent: () => import('./senha/sem-acesso.page').then((m) => m.SemAcessoPage),
  },
  {
    // Spec P (painel do cliente): outro casco do mesmo app, só no modo "cliente" (GET /api/cliente/painel). Antes do casco da operação, que tem o '**'.
    path: 'cliente',
    loadComponent: () => import('./cliente/shell-do-cliente').then((m) => m.ShellDoCliente),
    canActivate: [authGuard],
    canActivateChild: [authGuard, soNoModoClienteGuard],
    children: [
      {
        path: '',
        pathMatch: 'full',
        title: 'Início',
        data: { funcao: 'atendimento_indicadores' },
        loadComponent: () => import('./cliente/inicio.page').then((m) => m.InicioPage),
      },
      {
        // Spec O, O4 (CAO4.2): os indicadores do cliente (fora do menu; abre pelo Início)
        path: 'indicadores',
        title: 'Indicadores',
        data: { funcao: 'atendimento_indicadores' },
        loadComponent: () =>
          import('./cliente/indicadores/indicadores-do-cliente.page').then((m) => m.IndicadoresDoClientePage),
      },
      {
        path: 'conversas',
        title: 'Conversas',
        data: { funcao: 'atendimento_conversas' },
        loadComponent: () => import('./cliente/conversas.page').then((m) => m.ConversasPage),
      },
      {
        path: 'conversas/:id',
        title: 'Conversa',
        data: { funcao: 'atendimento_conversas' },
        loadComponent: () => import('./cliente/conversa.page').then((m) => m.ConversaPage),
      },
      {
        path: 'esperando',
        title: 'Esperando você',
        data: { funcao: 'atendimento_fila' },
        loadComponent: () => import('./cliente/esperando.page').then((m) => m.EsperandoPage),
      },
      {
        path: 'relatorios',
        title: 'Relatórios',
        data: { funcao: 'cliente_relatorio' },
        loadComponent: () =>
          import('./cliente/relatorios/relatorios.page').then((m) => m.RelatoriosPage),
      },
      {
        path: 'relatorios/:id',
        title: 'Relatório',
        data: { funcao: 'cliente_relatorio' },
        loadComponent: () =>
          import('./cliente/relatorios/relatorio.page').then((m) => m.RelatorioPage),
      },
      {
        path: 'configurar',
        title: 'Configurar a IA',
        data: { funcao: 'cliente_config' },
        loadComponent: () => import('./cliente/configurar.page').then((m) => m.ConfigurarPage),
        canDeactivate: [alteracoesPendentesGuard],
      },
      {
        // Spec AG3: o calendário da agenda (a função `agenda`; o servidor dá 404 com a chave geral desligada)
        path: 'agenda',
        title: 'Agenda',
        data: { funcao: 'agenda' },
        loadComponent: () => import('./cliente/agenda/agenda.page').then((m) => m.AgendaPage),
      },
      {
        // Spec AG5: o relatório de faltas (a função `agenda`)
        path: 'agenda/faltas',
        title: 'Faltas',
        data: { funcao: 'agenda' },
        loadComponent: () => import('./cliente/agenda/faltas.page').then((m) => m.FaltasDaAgendaPage),
      },
      {
        // Spec AG6: a lista de espera (a função `agenda`)
        path: 'agenda/espera',
        title: 'Lista de espera',
        data: { funcao: 'agenda' },
        loadComponent: () => import('./cliente/agenda/espera.page').then((m) => m.EsperaDaAgendaPage),
      },
      {
        path: 'agenda/configurar',
        title: 'Agenda',
        data: { funcao: 'cliente_config' },
        loadComponent: () => import('./cliente/agenda/configurar-agenda.page').then((m) => m.ConfigurarAgendaPage),
        canDeactivate: [alteracoesPendentesGuard],
      },
      {
        path: 'ia-avancada',
        title: 'IA (avançado)',
        canActivate: [soNoVerComoGuard],
        data: { funcao: 'cliente_config' },
        loadComponent: () => import('./cliente/ia-avancada.page').then((m) => m.IaAvancadaPage),
      },
      {
        // Spec O, O5: o envio em massa do cliente (só com a função liberada pela equipe: o servidor tira o item do menu e a rota dá 403), com as mesmas telas da operação
        path: 'envio-em-massa',
        data: { funcao: 'atendimento_envio_massa' },
        providers: [{ provide: CONTEXTO_DOS_ENVIOS, useValue: { base: '/cliente/envio-em-massa', conversas: '/cliente/conversas', listaNoCelular: true } }],
        children: [
          {
            path: '',
            pathMatch: 'full',
            title: 'Envio em massa',
            loadComponent: () => import('./atendimento/envios/envios-lista.page').then((m) => m.EnviosListaPage),
          },
          {
            path: 'novo',
            title: 'Novo envio em massa',
            data: { funcao: 'atendimento_envio_massa', nivel: 'editar' },
            canDeactivate: [alteracoesPendentesGuard],
            loadComponent: () => import('./atendimento/envios/envio-novo.page').then((m) => m.EnvioNovoPage),
          },
          {
            path: ':id',
            title: 'Envio em massa',
            loadComponent: () => import('./atendimento/envios/envio-detalhe.page').then((m) => m.EnvioDetalhePage),
          },
        ],
      },
      {
        path: 'numeros-ignorados',
        title: 'Números ignorados',
        data: { funcao: 'atendimento_bloqueios' },
        loadComponent: () =>
          import('./cliente/numeros-ignorados.page').then((m) => m.NumerosIgnoradosPage),
      },
      {
        // Spec O, O3: Meu WhatsApp é a aba Conexão do cliente; a equipe, no "ver como" (ficha › WhatsApp e IA), abre a mesma página do número com todas as abas
        path: 'whatsapp',
        data: { funcao: 'numeros' },
        children: [
          {
            path: '',
            pathMatch: 'full',
            title: 'Meu WhatsApp',
            loadComponent: () => import('./cliente/whatsapp.page').then((m) => m.WhatsappPage),
          },
          {
            path: 'numero/:numeroId',
            title: 'WhatsApp e IA',
            canActivate: [soNoVerComoGuard],
            providers: [{ provide: RAIZ_DO_NUMERO, useValue: '/cliente/whatsapp/numero' }],
            loadComponent: () => import('./numeros/numero/numero.page').then((m) => m.NumeroPage),
            children: ABAS_DO_NUMERO,
          },
        ],
      },
      {
        path: 'equipe',
        title: 'Equipe',
        data: { funcao: 'cliente_equipe' },
        loadComponent: () => import('./cliente/equipe.page').then((m) => m.EquipePage),
      },
      {
        path: 'plano',
        title: 'Plano e pagamento',
        loadComponent: () => import('./cliente/plano.page').then((m) => m.PlanoPage),
      },
      {
        path: 'ajuda',
        title: 'Ajuda',
        loadComponent: () => import('./cliente/ajuda.page').then((m) => m.AjudaPage),
      },
      {
        path: 'conta',
        title: 'Minha conta',
        loadComponent: () => import('./cliente/conta.page').then((m) => m.ContaPage),
      },
      // Spec U3, D11: endereço que não existe no painel do cliente mostra "Página não encontrada", com o botão para o Início dele
      {
        path: '**',
        title: 'Página não encontrada',
        data: { inicio: '/cliente' },
        loadComponent: () => import('./layout/nao-encontrada.page').then((m) => m.NaoEncontradaPage),
      },
    ],
  },
  {
    path: '',
    loadComponent: () => import('./layout/shell').then((m) => m.Shell),
    canMatch: [cascoDaOperacaoGuard],
    canActivate: [authGuard],
    canActivateChild: [authGuard, permissaoGuard],
    children: [
      // Spec 10: no ATENDIMENTO vai para /atendimento (spec 14: /atendimento/indicadores, para quem pode
      // ver), no PESSOAL para /agentes (o guard redireciona).
      { path: '', pathMatch: 'full', canActivate: [telaInicialGuard], children: [] },
      {
        path: 'agentes',
        title: 'Agentes',
        canActivate: [soPessoalGuard],
        data: exige({ funcoes: ['agentes'] }),
        loadComponent: () => import('./agentes/agentes-lista.page').then((m) => m.AgentesListaPage),
        // Detalhe na coluna da direita; as URLs continuam /agentes/novo e /agentes/:id.
        children: [
          {
            path: 'novo',
            title: 'Novo agente',
            data: exige({ funcoes: ['agentes'], editar: true }),
            canDeactivate: [alteracoesPendentesGuard],
            loadComponent: () =>
              import('./agentes/agente-editor.page').then((m) => m.AgenteEditorPage),
          },
          {
            path: ':id',
            title: 'Agente',
            canDeactivate: [alteracoesPendentesGuard],
            loadComponent: () =>
              import('./agentes/agente-editor.page').then((m) => m.AgenteEditorPage),
          },
        ],
      },
      {
        path: 'conversas',
        title: 'Conversas',
        data: exige({ funcoes: ['conversas'] }),
        loadComponent: () =>
          import('./conversas/conversas-lista.page').then((m) => m.ConversasListaPage),
        // Detalhe e Memória na coluna da direita; as URLs são /conversas/:id(/memoria/...), pelo conversa.id.
        children: [
          {
            path: ':id',
            title: 'Conversa',
            canDeactivate: [alteracoesPendentesGuard],
            loadComponent: () => import('./conversas/conversa.page').then((m) => m.ConversaPage),
          },
          {
            path: ':id/memoria',
            title: 'Memória',
            loadComponent: () =>
              import('./conversas/memoria/memoria.page').then((m) => m.MemoriaPage),
            children: [
              { path: '', pathMatch: 'full', redirectTo: 'mensagens' },
              {
                path: 'mensagens',
                loadComponent: () =>
                  import('./conversas/memoria/mensagens.tab').then((m) => m.MensagensTab),
              },
              {
                path: 'fatos',
                canDeactivate: [alteracoesPendentesGuard],
                loadComponent: () =>
                  import('./conversas/memoria/fatos.tab').then((m) => m.FatosTab),
              },
              {
                path: 'perfil',
                canDeactivate: [alteracoesPendentesGuard],
                loadComponent: () =>
                  import('./conversas/memoria/perfil.tab').then((m) => m.PerfilTab),
              },
              {
                path: 'resumo',
                canDeactivate: [alteracoesPendentesGuard],
                loadComponent: () =>
                  import('./conversas/memoria/resumo.tab').then((m) => m.ResumoTab),
              },
            ],
          },
        ],
      },
      {
        // Spec 14; antes de 'atendimento', pelo mesmo motivo de 'atendimento/sombra'.
        path: 'atendimento/indicadores',
        title: 'Visão geral',
        data: exige({ funcoes: ['atendimento_indicadores'] }),
        loadComponent: () =>
          import('./atendimento/indicadores/indicadores.page').then((m) => m.IndicadoresPage),
      },
      {
        // Antes de 'atendimento': senão "sombra" casaria como o :id de uma conversa.
        path: 'atendimento/sombra',
        title: 'Sugestões da IA',
        canDeactivate: [alteracoesPendentesGuard],
        data: exige({ funcoes: ['atendimento_sombra'] }),
        loadComponent: () => import('./atendimento/sombra.page').then((m) => m.SombraPage),
      },
      {
        // Spec 26; antes de 'atendimento' (senão "envios" casaria como o :id de uma conversa). Só no ATENDIMENTO:
        // no PESSOAL a função não existe, e o guard barra.
        path: 'atendimento/envios',
        title: 'Envio em massa',
        data: exige({ funcoes: ['atendimento_envio_massa'] }),
        loadComponent: () =>
          import('./atendimento/envios/envios-lista.page').then((m) => m.EnviosListaPage),
      },
      {
        path: 'atendimento/envios/novo',
        title: 'Novo envio em massa',
        data: exige({ funcoes: ['atendimento_envio_massa'], editar: true }),
        canDeactivate: [alteracoesPendentesGuard],
        loadComponent: () =>
          import('./atendimento/envios/envio-novo.page').then((m) => m.EnvioNovoPage),
      },
      {
        path: 'atendimento/envios/:id',
        title: 'Envio em massa',
        data: exige({ funcoes: ['atendimento_envio_massa'] }),
        loadComponent: () =>
          import('./atendimento/envios/envio-detalhe.page').then((m) => m.EnvioDetalhePage),
      },
      {
        // Spec 07; também antes de 'atendimento', pelo mesmo motivo.
        path: 'atendimento/aguardando',
        title: 'Esperando a equipe',
        data: exige({ funcoes: ['atendimento_fila'] }),
        loadComponent: () => import('./atendimento/aguardando.page').then((m) => m.AguardandoPage),
      },
      {
        // Spec 38: a configuração do número saiu da lista de Atendimento; o endereço antigo leva à aba de antes.
        path: 'atendimento/numeros/:numeroId',
        redirectTo: '/numeros/:numeroId/quem-responde',
      },
      {
        // Só no perfil ATENDIMENTO (o menu some no PESSOAL, e lá a API responde 404).
        path: 'atendimento',
        title: 'Atendimento',
        data: exige({ funcoes: ['atendimento_conversas'] }),
        loadComponent: () =>
          import('./atendimento/atendimento-lista.page').then((m) => m.AtendimentoListaPage),
        children: [
          {
            path: ':id',
            title: 'Atendimento',
            loadComponent: () =>
              import('./atendimento/atendimento-conversa.page').then(
                (m) => m.AtendimentoConversaPage,
              ),
          },
        ],
      },
      {
        // Spec 30: nos dois perfis; o dono sempre passa
        path: 'logs',
        title: 'Logs',
        data: exige({ funcoes: ['logs'] }),
        loadComponent: () => import('./logs/logs.page').then((m) => m.LogsPage),
      },
      {
        path: 'servicos',
        title: 'Serviços',
        canActivate: [soPessoalGuard],
        data: exige({ funcoes: ['servicos'] }),
        loadComponent: () =>
          import('./servicos/servicos-lista.page').then((m) => m.ServicosListaPage),
        // Detalhe na coluna da direita, como em Agentes; as URLs continuam /servicos/novo e /servicos/:id.
        children: [
          {
            path: 'novo',
            title: 'Novo serviço',
            data: exige({ funcoes: ['servicos'], editar: true }),
            canDeactivate: [alteracoesPendentesGuard],
            loadComponent: () =>
              import('./servicos/servico-editor.page').then((m) => m.ServicoEditorPage),
          },
          {
            path: ':id',
            title: 'Serviço',
            canDeactivate: [alteracoesPendentesGuard],
            loadComponent: () =>
              import('./servicos/servico-editor.page').then((m) => m.ServicoEditorPage),
          },
        ],
      },
      {
        path: 'numeros',
        title: 'Números',
        // Sem exigência aqui: o permissaoGuard confere cada rota do caminho, e a página do número abre com
        // o acesso antigo à configuração mesmo sem a função Números. Cada filha diz o que pede.
        children: [
          {
            path: '',
            pathMatch: 'full',
            data: exige({ funcoes: ['numeros'] }),
            loadComponent: () => import('./numeros/numeros.page').then((m) => m.NumerosPage),
          },
          {
            // Spec 38: a página do número (só no ATENDIMENTO); cada aba tem a URL dela e o aviso de
            // alterações não salvas vale ao trocar de aba e de número.
            path: ':numeroId',
            title: 'Número',
            // Abre com Números ou com o acesso de antes à configuração do número; cada aba pede a sua função
            data: exige({ funcoes: ['numeros', 'atendimento_config', 'atendimento_bloqueios'] }),
            canActivate: [soAtendimentoGuard],
            loadComponent: () => import('./numeros/numero/numero.page').then((m) => m.NumeroPage),
            children: ABAS_DO_NUMERO,
          },
        ],
      },
      {
        path: 'custos',
        title: 'Custos',
        canActivate: [soPessoalGuard],
        data: exige({ funcoes: ['custos'] }),
        loadComponent: () => import('./custos/custos.page').then((m) => m.CustosPage),
      },
      {
        // Spec 13: só o administrador.
        path: 'usuarios',
        title: 'Usuários',
        canDeactivate: [alteracoesPendentesGuard],
        data: exige({ master: true }),
        loadComponent: () => import('./usuarios/usuarios.page').then((m) => m.UsuariosPage),
      },
      {
        path: 'auditoria',
        title: 'Auditoria',
        data: exige({ master: true }),
        loadComponent: () => import('./auditoria/auditoria.page').then((m) => m.AuditoriaPage),
      },
      {
        // Spec Suporte, S1: a lista de clientes da equipe; o servidor responde 403 "master" aos demais e 404 com o suporte desligado.
        path: 'equipe/clientes',
        title: 'Clientes',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/clientes.page').then((m) => m.ClientesPage),
      },
      {
        // Spec A (cobrança): a tela "Cobrança" do cliente, "Planos e preços" e a prévia da régua (só a equipe; o servidor responde 403 "master" aos demais)
        path: 'equipe/clientes/:id/cobranca',
        title: 'Cobrança do cliente',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/cobranca-do-cliente.page').then((m) => m.CobrancaDoClientePage),
      },
      {
        path: 'equipe/planos',
        title: 'Planos e preços',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/planos.page').then((m) => m.PlanosPage),
      },
      {
        path: 'equipe/cobranca/previa',
        title: 'Prévia dos avisos de cobrança',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/previa-da-regua.page').then((m) => m.PreviaDaReguaPage),
      },
      {
        // Spec H: o que mudou no sistema (só a equipe; o servidor responde 403 "master" aos demais)
        path: 'equipe/atualizacoes',
        title: 'Atualizações',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/atualizacoes.page').then((m) => m.AtualizacoesPage),
      },
      {
        // Spec T2: a paleta do painel da equipe (só a equipe; o servidor responde 403 "master" aos demais)
        path: 'equipe/cores',
        title: 'Cores do painel',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/cores-da-equipe.page').then((m) => m.CoresDaEquipePage),
      },
      {
        // Spec U5, U24: Pessoas (a equipe do Deu Retorno e os usuários da conta da instalação); o servidor responde 403 "administrador" a quem não é o dono
        path: 'equipe/pessoas',
        title: 'Pessoas',
        canDeactivate: [alteracoesPendentesGuard],
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/pessoas.page').then((m) => m.PessoasPage),
      },
      {
        // Spec I2, CAI2.5: quem da equipe pode publicar a IA (só a equipe; o servidor responde 403 "administrador" a quem não é o dono)
        path: 'equipe/membros',
        title: 'Membros da equipe',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/membros-da-equipe.page').then((m) => m.MembrosDaEquipePage),
      },
      {
        // Spec I2: Configurações › IA (só a equipe; o servidor responde 403 "master" aos demais e 403 "administrador" a quem não publica)
        path: 'equipe/ia',
        title: 'Configurações da IA',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/configuracoes-da-ia.page').then((m) => m.ConfiguracoesDaIaPage),
      },
      {
        // Spec C1: só o administrador (a equipe); o servidor responde 403 "master" aos demais.
        path: 'equipe/clientes/novo',
        title: 'Novo cliente',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/novo-cliente.page').then((m) => m.NovoClientePage),
      },
      {
        // Spec C3: a fila de aprovação e a ficha do cadastro (só a equipe; o servidor responde 403 "master" aos demais)
        path: 'equipe/cadastros',
        title: 'Cadastros',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/fila-de-cadastros.page').then((m) => m.FilaDeCadastrosPage),
      },
      {
        // Spec LD, LD4: os leads do site (só a equipe; o servidor responde 403 "master" aos demais)
        path: 'equipe/leads',
        title: 'Leads do site',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/leads/leads.page').then((m) => m.LeadsPage),
      },
      {
        path: 'equipe/cadastros/:id',
        title: 'Ficha do cadastro',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/ficha-do-cadastro.page').then((m) => m.FichaDoCadastroPage),
      },
      {
        path: 'equipe/clientes/aceite',
        title: 'Registrar aceite',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/aceite-manual.page').then((m) => m.AceiteManualPage),
      },
      {
        // Spec O, O4 (CAO4.1): a fila única "Esperando a equipe (todos os clientes)"; só a equipe (o servidor responde 403 "master" aos demais)
        path: 'equipe/esperando',
        title: 'Esperando a equipe (todos os clientes)',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/esperando-geral.page').then((m) => m.EsperandoGeralPage),
      },
      {
        // Spec O, O5: Administração > Acessos do cliente (a equipe libera as funções extras de cada cliente, com motivo)
        path: 'equipe/acessos',
        title: 'Acessos do cliente',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/acessos-do-cliente/acessos-do-cliente.page').then((m) => m.AcessosDoClientePage),
      },
      {
        path: 'equipe/acessos/:id',
        title: 'Acessos do cliente',
        data: exige({ master: true }),
        loadComponent: () => import('./equipe/acessos-do-cliente/acessos-do-cliente.page').then((m) => m.AcessosDoClientePage),
      },
      {
        // Spec U5 lote 3, U7: o pai de todas as rotas da ficha de UM cliente (a ficha e as abas). Ele provê o acesso da equipe (um por visita, não por aba) e o encerra ao sair da ficha;
        // as filhas mantêm o caminho completo de sempre (esta rota não tem caminho próprio). Vem depois das rotas fixas 'novo' e 'aceite'
        path: '',
        loadComponent: () => import('./equipe/ficha-do-cliente-raiz').then((m) => m.FichaDoClienteRaiz),
        children: [
          {
            // Spec O, O2: a aba Qualidade da IA da ficha (as Sugestões da IA daquele cliente, pelo acesso da equipe da F4)
            path: 'equipe/clientes/:id/qualidade-da-ia',
            title: 'Qualidade da IA',
            canDeactivate: [alteracoesPendentesGuard],
            data: exige({ master: true }),
            loadComponent: () => import('./equipe/qualidade-da-ia/qualidade-da-ia.page').then((m) => m.QualidadeDaIaPage),
          },
          {
            // Spec O, O4: a aba Conversas da ficha (a tela de Atendimento no contexto do cliente, pelo acesso de ver da equipe); a conversa abre na rota filha, dentro da lista
            path: 'equipe/clientes/:id/conversas',
            title: 'Conversas do cliente',
            canDeactivate: [alteracoesPendentesGuard],
            data: exige({ master: true }),
            loadComponent: () =>
              import('./equipe/operacao-na-ficha/conversas-do-cliente.page').then((m) => m.ConversasDoClientePage),
            children: [
              {
                path: ':id',
                title: 'Conversa do cliente',
                loadComponent: () =>
                  import('./atendimento/atendimento-conversa.page').then((m) => m.AtendimentoConversaPage),
              },
            ],
          },
          {
            // Spec O, O5: a aba Envio em massa da ficha (a equipe opera o envio em massa do cliente pelo acesso da F4, mesmo com a função desligada para ele); as telas são as rotas filhas
            path: 'equipe/clientes/:id/envio-em-massa',
            data: exige({ master: true }),
            loadComponent: () => import('./equipe/envio-em-massa/envio-em-massa.page').then((m) => m.EnvioEmMassaPage),
            children: [
              {
                path: '',
                pathMatch: 'full',
                title: 'Envio em massa',
                loadComponent: () => import('./atendimento/envios/envios-lista.page').then((m) => m.EnviosListaPage),
              },
              {
                path: 'novo',
                title: 'Novo envio em massa',
                canDeactivate: [alteracoesPendentesGuard],
                loadComponent: () => import('./atendimento/envios/envio-novo.page').then((m) => m.EnvioNovoPage),
              },
              {
                path: ':id',
                title: 'Envio em massa',
                loadComponent: () => import('./atendimento/envios/envio-detalhe.page').then((m) => m.EnvioDetalhePage),
              },
            ],
          },
          {
            // Spec O, O6: a aba Técnico da ficha (Conversas (técnico) e Logs só do cliente, pelo acesso de ver da equipe)
            path: 'equipe/clientes/:id/tecnico',
            title: 'Técnico do cliente',
            canDeactivate: [alteracoesPendentesGuard],
            data: exige({ master: true }),
            loadComponent: () => import('./equipe/tecnico/tecnico-do-cliente.page').then((m) => m.TecnicoDoClientePage),
          },
          {
            // Spec O, O4: a aba Indicadores da ficha (a Visão geral no contexto do cliente, com a "Saúde do sistema", pelo acesso de ver da equipe)
            path: 'equipe/clientes/:id/indicadores',
            title: 'Indicadores do cliente',
            canDeactivate: [alteracoesPendentesGuard],
            data: exige({ master: true }),
            loadComponent: () =>
              import('./equipe/operacao-na-ficha/indicadores-do-cliente.page').then((m) => m.IndicadoresDoClientePage),
          },
          {
            // Spec AG8: a aba Agenda da ficha (situação, indicadores e o atalho para a agenda do cliente), pelo acesso da equipe
            path: 'equipe/clientes/:id/agenda',
            title: 'Agenda do cliente',
            canDeactivate: [alteracoesPendentesGuard],
            data: exige({ master: true }),
            loadComponent: () => import('./equipe/operacao-na-ficha/agenda-do-cliente.page').then((m) => m.AgendaDoClientePage),
          },
          {
            // Spec O, O3 (lote D): a aba WhatsApp e IA da ficha (abre a página do número pelo "ver como" da equipe)
            path: 'equipe/clientes/:id/whatsapp-e-ia',
            title: 'WhatsApp e IA do cliente',
            canDeactivate: [alteracoesPendentesGuard],
            data: exige({ master: true }),
            loadComponent: () =>
              import('./equipe/operacao-na-ficha/whatsapp-e-ia-do-cliente.page').then((m) => m.WhatsappEIaDoClientePage),
          },
          {
            // Spec Suporte, S2: a ficha do cliente (depois de 'novo' e 'aceite', que são rotas fixas)
            path: 'equipe/clientes/:id',
            title: 'Ficha do cliente',
            data: exige({ master: true }),
            loadComponent: () => import('./equipe/ficha-cliente.page').then((m) => m.FichaClientePage),
          },
        ],
      },
      {
        // Spec C1: qualquer usuário vê os termos e os aceites; só o responsável aceita (o servidor confere).
        path: 'conta/termos',
        title: 'Termos',
        loadComponent: () => import('./conta/termos.page').then((m) => m.TermosPage),
      },
      {
        path: 'docs',
        title: 'Documentação',
        loadComponent: () => import('./docs/docs.page').then((m) => m.DocsPage),
      },
      // Spec U3, D11: endereço que não existe mostra "Página não encontrada" (a tela inicial por perfil continua em '', acima)
      {
        path: '**',
        title: 'Página não encontrada',
        loadComponent: () => import('./layout/nao-encontrada.page').then((m) => m.NaoEncontradaPage),
      },
    ],
  },
  {
    // Spec Z, E14: endereço que não existe, para quem está sem sessão (o casco da operação só casa com o que é dele): "Página não encontrada" em vez do login em silêncio
    path: '**',
    title: 'Página não encontrada',
    loadComponent: () => import('./layout/nao-encontrada-publica.page').then((m) => m.NaoEncontradaPublicaPage),
  },
];
