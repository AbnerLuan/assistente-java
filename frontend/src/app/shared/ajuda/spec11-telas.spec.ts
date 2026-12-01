// Spec 11: a ajuda em cada tela de verdade (rotas reais do app.routes dentro do Shell, API simulada).
// Ataque: CA11.7 (cada tela da tabela de cobertura tem as ajudas listadas, com os ajustes da spec),
// CA11.1 em execução (somando as telas, toda chave do catálogo aparece em alguma), CA11.4 (apoio e
// erro juntos no aria-describedby, nenhuma referência quebrada, ids sem repetir), CA11.9 (no
// ATENDIMENTO nada de Agentes/Serviços/Custos nem das ajudas do PESSOAL; antes do perfil chegar,
// nada marcado com perfil), leitor de tela (o ícone de ajuda não fica dentro do que dá nome a outro
// elemento: label, legend, cabeçalho de tabela), o texto oculto da dica nunca aparece na tela.
import { ApplicationRef, Component, signal } from '@angular/core';
import { HlmInput } from '@spartan-ng/helm/input';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from '../../app.routes';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { PerfilInstalacao, Status } from '../../core/api';
import { StatusService } from '../../core/status.service';
import { TEXTOS, EntradaAjuda, textoDe } from './textos';
// Importados estaticamente para os loadComponent das rotas resolverem rápido.
import { Shell } from '../../layout/shell';
import { AgenteEditorPage } from '../../agentes/agente-editor.page';
import { AgentesListaPage } from '../../agentes/agentes-lista.page';
import { ConversaPage } from '../../conversas/conversa.page';
import { ConversasListaPage } from '../../conversas/conversas-lista.page';
import { MemoriaPage } from '../../conversas/memoria/memoria.page';
import { MensagensTab } from '../../conversas/memoria/mensagens.tab';
import { ServicoEditorPage } from '../../servicos/servico-editor.page';
import { ServicosListaPage } from '../../servicos/servicos-lista.page';
import { NumerosPage } from '../../numeros/numeros.page';
import { CustosPage } from '../../custos/custos.page';
import { ConfigNumeroPage } from '../../test/harness-config-numero';
import { AtendimentoListaPage } from '../../atendimento/atendimento-lista.page';
import { AtendimentoConversaPage } from '../../atendimento/atendimento-conversa.page';
import { SombraPage } from '../../atendimento/sombra.page';
import { AguardandoPage } from '../../atendimento/aguardando.page';
// Spec 14: a Visão geral entra no varrimento (as 7 chaves novas aparecem nela e em Usuários)
import { IndicadoresPage } from '../../atendimento/indicadores/indicadores.page';
import { DocsPage } from '../../docs/docs.page';
// Spec 13: as telas novas entram no varrimento do CA11.1 (as 21 chaves novas aparecem nelas)
import { Eu, FuncaoDoCatalogo } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { LoginPage } from '../../login/login.page';
import { SenhaPage } from '../../senha/senha.page';
import { UsuariosPage } from '../../usuarios/usuarios.page';
import { AuditoriaPage } from '../../auditoria/auditoria.page';
// Spec 30: a tela Logs entra no varrimento (logs.comoFunciona e usuarios.funcao.logs)
import { LogsPage } from '../../logs/logs.page';

void [
  LogsPage,
  LoginPage,
  SenhaPage,
  UsuariosPage,
  AuditoriaPage,
  Shell,
  AgenteEditorPage,
  AgentesListaPage,
  ConversaPage,
  ConversasListaPage,
  MemoriaPage,
  MensagensTab,
  ServicoEditorPage,
  ServicosListaPage,
  NumerosPage,
  CustosPage,
  ConfigNumeroPage,
  AtendimentoListaPage,
  AtendimentoConversaPage,
  SombraPage,
  AguardandoPage,
  IndicadoresPage,
  DocsPage,
];

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const ENTRADAS = TEXTOS as unknown as Record<string, EntradaAjuda>;
const TODAS = Object.keys(TEXTOS);

// ------------------------------------------------------------------------------------------
// Dados da API simulada

const AGORA = '2026-10-17T10:00:00';

const AGENTE = {
  id: 1,
  nome: 'Assistente pessoal',
  system_prompt: 'Você é útil.',
  modelo: 'claude-sonnet-5',
  ferramentas: ['lembretes'],
  ativo: true,
  criado_em: AGORA,
  atualizado_em: AGORA,
};
const SERVICO = { id: 1, nome: 'Crm', webhook_url: 'https://crm.invalid/hook', headers: { 'X-Token': 'abc' }, ativo: true, criado_em: AGORA };
const CONVERSA = {
  id: 7,
  numero_id: 1,
  numero_apelido: 'Principal',
  jid: '5511999990000-1600000000@g.us',
  apelido: 'Família',
  tipo_jid: 'grupo',
  destino_tipo: 'AGENTE',
  destino_id: 1,
  destino_nome: 'Assistente pessoal',
  autorizada: true,
  responder_sempre: false,
  criada_em: AGORA,
  ultima_mensagem_em: AGORA,
  limite_diario_usd: 1.5,
  custo_hoje: 0.01,
  custo_mes: 0.2,
};
const NUMEROS = [
  {
    id: 1,
    instancia: 'teste',
    apelido: 'Principal',
    telefone: '5511999990000',
    status: 'conectado',
    status_em: AGORA,
    principal: true,
    ativo: true,
    destino_padrao: null,
    conversas: 3,
  },
  {
    id: 2,
    instancia: 'vendas',
    apelido: 'Vendas',
    telefone: null,
    status: 'desconectado',
    status_em: null,
    principal: false,
    ativo: false,
    destino_padrao: null,
    conversas: 0,
  },
];
const CUSTOS = {
  hoje: 0.1,
  ultimos_7_dias: 1,
  mes_atual: 2,
  periodo: { de: '2026-10-01', ate: '2026-10-17', total: 2 },
  por_dia: [{ dia: '2026-10-17', custo: 0.1 }],
  por_conversa: [
    { conversa_id: 7, jid: CONVERSA.jid, apelido: 'Família', apagada: false, hoje: 0.1, mes: 2, periodo: 2, limite_diario_usd: null },
  ],
  por_agente: [{ agente_id: 1, nome: 'Assistente pessoal', periodo: 2 }],
  por_modelo: [
    {
      modelo: 'claude-sonnet-5',
      periodo: 2,
      tokens_entrada: 1000,
      tokens_saida: 200,
      tokens_cache_lido: 10,
      tokens_cache_gravado: 5,
      buscas_web: 1,
    },
  ],
};
const CONVERSA_ATENDIMENTO = {
  conversa_id: 7,
  numero_id: 1,
  numero_apelido: 'Principal',
  jid: '5511988887777@s.whatsapp.net',
  nome: 'Cliente',
  estado: 'humano',
  ultimo_cliente_em: AGORA,
  ultimo_humano_em: null,
  ultima_mensagem_em: AGORA,
  bloqueado: false,
  ultima_mensagem: 'Oi',
};
const DETALHE = {
  ...CONVERSA_ATENDIMENTO,
  mensagens: [{ id: 1, papel: 'user', tipo: 'texto', texto: 'Oi', autor_nome: null, criado_em: AGORA }],
  eventos: [],
  pedidos: [],
  aguardando_humano_desde: AGORA,
  motivo_transferencia: 'pediu atendente',
};
const CONFIG = {
  numero_id: 1,
  modo: 'desligado',
  agente_id: null,
  limite_diario_usd: null,
  agrupamento_s: 8,
  carencia_s: 120,
  retorno_ia_min: 30,
  horario_json: '{}',
  fuso: 'America/Sao_Paulo',
  max_respostas_hora: 30,
  max_turnos_ia: 12,
  grupo_interno_jid: null,
  alerta_sem_resposta_min: 10,
  mensagem_transferencia: 'Vou chamar um atendente.',
  atualizado_em: AGORA,
  endpoint_configurado: false,
};
const AGUARDANDO = [
  {
    conversa_id: 7,
    numero_id: 1,
    numero_apelido: 'Principal',
    nome: 'Cliente',
    telefone: '5511988887777',
    motivo: 'pediu atendente',
    desde: AGORA,
    alertas_enviados: 1,
    ultima_mensagem: 'Oi',
  },
];
const SUGESTAO = {
  id: 3,
  conversa_id: 7,
  numero_id: 1,
  numero_apelido: 'Principal',
  nome_cliente: 'Cliente',
  telefone: '5511988887777',
  mensagens_cliente: ['Oi'],
  acao: 'responder',
  mensagens: ['Olá'],
  motivo: null,
  mensagem_cliente: null,
  erro: null,
  http_status: 200,
  duracao_ms: 900,
  iniciado_em: AGORA,
  concluido_em: AGORA,
  resposta_atendente: 'Oi, tudo bem?',
  respondida_em: AGORA,
  avaliacao: null,
  avaliacao_nota: null,
};
const RESUMO_SOMBRA = {
  total: 1,
  responder: 1,
  nao_responder: 0,
  transferir: 0,
  falhas: 0,
  avaliadas: 0,
  boa: 0,
  aceitavel: 0,
  ruim: 0,
  duracao_media_ms: 900,
};

// Spec 13: o catálogo de funções que o /api/eu do administrador traz, por perfil (permissoes.py)
const FUNCOES: Record<PerfilInstalacao, FuncaoDoCatalogo[]> = {
  PESSOAL: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'conversas', rotulo: 'Conversas', niveis: ['ver', 'editar'] },
    { funcao: 'agentes', rotulo: 'Agentes', niveis: ['ver', 'editar'] },
    { funcao: 'servicos', rotulo: 'Serviços', niveis: ['ver', 'editar'] },
    { funcao: 'custos', rotulo: 'Custos', niveis: ['ver'] },
    { funcao: 'admins_whatsapp', rotulo: 'Admins do WhatsApp', niveis: ['ver', 'editar'] },
    // Spec 30
    { funcao: 'logs', rotulo: 'Logs', niveis: ['ver'] },
  ],
  ATENDIMENTO: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    // Spec 29: a mesma função do PESSOAL, com o rótulo do ATENDIMENTO
    { funcao: 'conversas', rotulo: 'Conversas (técnico)', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_indicadores', rotulo: 'Visão geral do atendimento', niveis: ['ver'] },
    { funcao: 'atendimento_conversas', rotulo: 'Conversas do atendimento', niveis: ['ver', 'editar'] },
    // Spec 25
    { funcao: 'atendimento_envio', rotulo: 'Enviar mensagem ao cliente', niveis: ['editar'] },
    // Spec 26
    { funcao: 'atendimento_envio_massa', rotulo: 'Envio em massa', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_fila', rotulo: 'Aguardando atendente', niveis: ['ver'] },
    { funcao: 'atendimento_sombra', rotulo: 'Modo sombra', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_config', rotulo: 'Configuração do número', niveis: ['ver', 'editar'] },
    // Spec P, P2: o que o cliente configura sozinho
    { funcao: 'cliente_config', rotulo: 'Configurar a IA', niveis: ['ver', 'editar'] },
    // Spec P, P4: a equipe da clínica
    { funcao: 'cliente_equipe', rotulo: 'Equipe do cliente', niveis: ['ver', 'editar'] },
    // Spec AG3: o calendário da agenda
    { funcao: 'agenda', rotulo: 'Agenda', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_bloqueios', rotulo: 'Bloqueios', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_exclusao', rotulo: 'Exclusão de dados (LGPD)', niveis: ['editar'] },
    // Spec 17
    { funcao: 'atendimento_integracao', rotulo: 'Integração técnica', niveis: ['ver', 'editar'] },
    // Spec 42
    { funcao: 'atendimento_assistente', rotulo: 'Assistente técnica', niveis: ['ver'] },
    // Spec 30
    { funcao: 'logs', rotulo: 'Logs', niveis: ['ver'] },
  ],
};
const USUARIO = {
  id: 4,
  login: 'gestor',
  nome: 'Gestor',
  ativo: true,
  trocar_senha: false,
  criado_em: AGORA,
  atualizado_em: AGORA,
  ultimo_login_em: AGORA,
  permissoes: { numeros: 'ver' },
};
const LINHA_AUDITORIA = {
  id: 1,
  usuario_id: 4,
  login: 'gestor',
  metodo: 'PUT',
  rota: '/api/atendimento/numeros/{numero_id}/config',
  alvo: { numero_id: 1 },
  status: 403,
  criado_em: AGORA,
};

// Spec 14: a Visão geral (GET /api/atendimento/indicadores e /sem-resposta)
const TEMPOS = { mediana_s: 90, p90_s: 300, amostras: 4 };
const TOTAIS = {
  volume: { conversas_atendidas: 4, contatos_novos: 2, mensagens_recebidas: 9 },
  ia: { ligada: true, conversas: 4, resolvidas: 1, taxa: 0.25 },
  tempos: {
    rodadas: 5,
    respondidas_ia: 3,
    respondidas_colaborador: 1,
    sem_resposta: 1,
    primeira_resposta: TEMPOS,
    primeira_resposta_ia: TEMPOS,
    primeira_resposta_colaborador: TEMPOS,
    espera_transferencia: TEMPOS,
  },
  transferencias: { total: 1, por_motivo: [{ motivo: 'ia', rotulo: 'pedida pela empresa', total: 1 }], sem_resposta: 0, com_realerta: 0 },
  fora_do_horario: { rodadas: 1, respondidas: 0 },
};
const INDICADORES = {
  ...TOTAIS,
  periodo: { desde: '2026-10-11', ate: '2026-10-17', dias: 7 },
  numero_id: null,
  numeros: [{ numero_id: 1, apelido: 'Principal' }],
  por_numero: [
    {
      numero_id: 1,
      apelido: 'Principal',
      conversas: 4,
      respondidas_ia: 3,
      transferencias_recebidas: 1,
      primeira_resposta_colaborador: TEMPOS,
      espera_transferencia: TEMPOS,
      sem_resposta: 1,
    },
  ],
  por_dia: [{ dia: '2026-10-17', conversas: 4, respondidas_ia: 3, respondidas_colaborador: 1 }],
  mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 1)),
  saude: {
    numeros: { conectados: 1, ativos: 1, lista: [{ numero_id: 1, apelido: 'Principal', status: 'conectado', status_em: AGORA }] },
    pedidos: 3,
    falhas: { total: 0, por_codigo: {} },
    duracao_ms: { mediana: 1200, p90: 3000, amostras: 3 },
    descartadas: { total: 0, por_motivo: {} },
  },
  sombra: { avaliadas: 0, boa: 0, taxa_boa: null },
  anterior: { ...TOTAIS, desde: '2026-10-04', ate: '2026-10-10' },
  sem_resposta_min: 15,
};
const SEM_RESPOSTA = { total: 0, sem_resposta_min: 15, conversas: [] };

// Spec 17: a aba Integração da Documentação (GET /api/atendimento/integracao e /api/docs/integracao)
const SITUACAO_INTEGRACAO = {
  provedor: 'empresa',
  configurado: true,
  url: 'https://ia.empresa.invalid/v1/responder',
  cabecalho_auth: 'Authorization',
  auth_definida: true,
  timeout_s: 300,
  concorrencia: 4,
  versao_contrato: 1,
  erros: [],
};

let config: Record<string, unknown>;
let desconhecidas: string[];
let perfilAtual: PerfilInstalacao | null = null;

function euMaster(): Eu {
  const perfil = perfilAtual ?? 'PESSOAL';
  return {
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil,
    permissoes: {},
    funcoes: FUNCOES[perfil],
  };
}

// Sessão de um usuário do painel (spec 13), posta direto no EuService
function comoUsuario(permissoes: Eu['permissoes'], trocar_senha = false): void {
  TestBed.inject(EuService).eu.set({
    tipo: 'usuario',
    id: 4,
    login: 'gestor',
    nome: 'Gestor',
    trocar_senha,
    perfil: perfilAtual ?? 'PESSOAL',
    permissoes,
  });
}

function responder(r: TestRequest): void {
  const u = r.request.url;
  const m = r.request.method;
  const ok = (corpo: unknown) => r.flush(corpo as Qualquer);
  if (m === 'POST' && u === '/api/usuarios') {
    const corpo = r.request.body as Record<string, unknown>;
    return ok({
      ...USUARIO,
      id: 5,
      login: corpo['login'],
      nome: corpo['nome'],
      permissoes: {},
      senha_provisoria: 'Provisoria-Abc123',
    });
  }
  if (m !== 'GET') return ok({});
  if (u === '/api/eu') return ok(euMaster());
  if (u === '/api/usuarios') return ok([USUARIO]);
  if (u === '/api/auditoria') return ok({ itens: [LINHA_AUDITORIA], proximo: null });
  if (u === '/api/logs') return ok({ itens: [], proximo: null });
  if (u === '/api/logs/origens') return ok({ itens: [] });
  if (u === '/api/opcoes')
    return ok({
      modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
      ferramentas: ['web_search', 'lembretes', 'historico', 'central'],
      tipos_destino: ['AGENTE', 'SERVICO'],
    });
  if (u === '/api/agentes') return ok([AGENTE]);
  if (u === '/api/agentes/1') return ok(AGENTE);
  if (u === '/api/agentes/1/conversas') return ok([]);
  if (u === '/api/servicos') return ok([SERVICO]);
  if (u === '/api/servicos/1') return ok(SERVICO);
  if (u === '/api/conversas') return ok([CONVERSA]);
  if (u === '/api/conversas/7') return ok(CONVERSA);
  if (u === '/api/conversas/7/mensagens') return ok({ mensagens: [], proximo: null });
  if (u === '/api/conversas/7/fatos') return ok([]);
  if (u === '/api/conversas/7/perfil') return ok({ conteudo_md: '', atualizado_em: null });
  if (u === '/api/conversas/7/resumo') return ok({ resumo: '', atualizado_em: null });
  if (u === '/api/numeros') return ok(NUMEROS);
  if (/^\/api\/numeros\/\d+\/status$/.test(u)) return ok({ status: 'conectado', telefone: null, status_em: AGORA });
  if (u === '/api/custos') return ok(CUSTOS);
  if (u === '/api/docs/integracao') return ok('# Contrato do endpoint');
  if (u === '/api/atendimento/integracao') return ok(SITUACAO_INTEGRACAO);
  // Spec 42: a aba Pergunte à IA
  if (u === '/api/atendimento/assistente')
    return ok({
      configurada: true,
      modelo: 'modelo-exemplo',
      tokens_do_mes: { entrada: 10, saida: 5, total: 15 },
      limites: { por_hora: 20, por_dia: 100, pergunta_max: 4000, rodadas: 6, prazo_s: 90 },
    });
  if (u === '/api/atendimento/assistente/fios') return ok([]);
  if (u === '/api/docs') return ok('# Guia\n\n## Seção\n\nTexto.\n');
  if (u === '/api/atendimento/conversas') return ok([CONVERSA_ATENDIMENTO]);
  if (u === '/api/atendimento/conversas/7') return ok(DETALHE);
  // Spec 38: o resumo de cada número (quem responde agora, contagens)
  if (u === '/api/atendimento/numeros/resumo')
    return ok(
      NUMEROS.map((n) => ({
        numero_id: n.id,
        modo: 'desligado',
        papel: 'atendimento',
        horario: 'sem_horario',
        grupo_configurado: false,
        aguardando: 0,
        sugestoes_sem_avaliacao: 0,
        ia_responde: false,
        motivo: 'desligado',
      })),
    );
  if (u === '/api/atendimento/numeros/1/config') return ok(config);
  // Spec 27: o número 1 é o de comandos (a tag em Números)
  if (u === '/api/atendimento/comandos') return ok({ numero_id: 1, gateway_ativo: true });
  if (u === '/api/atendimento/numeros/1/grupos') return ok([]);
  // Spec 12: o gasto da IA na nuvem (só com o provedor nuvem)
  if (u === '/api/atendimento/numeros/1/custos')
    return ok({ provedor: 'nuvem', hoje: 0.3, ultimos_30_dias: 12.5, desde: '2026-09-17' });
  if (u === '/api/atendimento/numeros/1/bloqueios') return ok([]);
  // Spec I2b: Configurações da IA da equipe (as três abas)
  if (u === '/api/equipe/ia/regras-fixas')
    return ok({ publicada: { versao: 1, texto: 'R', publicado_em: AGORA, publicado_por: null, motivo: 'carga' }, rascunho: null, pode_publicar: true, texto_max: 20000 });
  if (u === '/api/equipe/ia/regras-fixas/versoes') return ok([]);
  if (u === '/api/equipe/ia/segmentos') return ok([]);
  if (u === '/api/equipe/ia/ajustes-padrao')
    return ok({ publicada: null, valores: {}, campos: [], modelos: [], historico: [], pode_publicar: true });
  if (u === '/api/atendimento/aguardando') return ok(AGUARDANDO);
  if (u === '/api/atendimento/sugestoes') return ok([SUGESTAO]);
  if (u === '/api/atendimento/sugestoes/resumo') return ok(RESUMO_SOMBRA);
  if (u === '/api/atendimento/indicadores') return ok(INDICADORES);
  if (u === '/api/atendimento/indicadores/sem-resposta') return ok(SEM_RESPOSTA);
  desconhecidas.push(`${m} ${u}`);
  r.flush({ detail: 'rota desconhecida no teste' }, { status: 404, statusText: 'x' });
}

// ------------------------------------------------------------------------------------------
// Harness

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

function status(perfil: PerfilInstalacao | null): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: AGORA,
    outro_painel: true,
    // Spec 33: o backend novo sempre manda `numeros`; o topo do ATENDIMENTO o usa
    numeros: { conectados: 1, ativos: 1 },
    ...(perfil ? { perfil } : {}),
  };
}

let http: HttpTestingController;
let falso: StatusFalso;

function configurar(perfil: PerfilInstalacao | null): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  perfilAtual = perfil;
  falso = new StatusFalso();
  falso.status.set(status(perfil));
  config = { ...CONFIG };
  desconhecidas = [];
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes, withComponentInputBinding(), withRouterConfig({ paramsInheritanceStrategy: 'always' })),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function servir(): void {
  for (const r of http.match((x: HttpRequest<unknown>) => !!x)) {
    if (!r.cancelled) responder(r);
  }
}

async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    servir();
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
  app.tick();
}

async function abrir(url: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  const router = TestBed.inject(Router);
  void router.navigateByUrl(url);
  const limite = Date.now() + 15_000;
  while ((router.currentNavigation() || !router.navigated) && Date.now() < limite) await bombear(h, 1);
  await bombear(h, 8);
  return h;
}

async function ir(h: RouterTestingHarness, url: string): Promise<void> {
  const router = TestBed.inject(Router);
  void router.navigateByUrl(url);
  const limite = Date.now() + 15_000;
  await bombear(h, 1);
  while (router.currentNavigation() && Date.now() < limite) await bombear(h, 1);
  await bombear(h, 8);
}

// As ajudas que aparecem de fato (em todo o documento: diálogos ficam no overlay).
function visiveis(): string[] {
  const raiz = document.body;
  const dicas = Array.from(raiz.querySelectorAll('app-ajuda'))
    .filter((a) => a.querySelector('button'))
    .map((a) => a.getAttribute('data-ajuda')!);
  const apoios = Array.from(raiz.querySelectorAll<HTMLElement>('app-apoio'))
    .filter((a) => !a.hidden && (a.textContent ?? '').trim())
    .map((a) => a.getAttribute('data-apoio')!);
  const blocos = Array.from(raiz.querySelectorAll<HTMLElement>('app-como-funciona'))
    .filter((a) => !a.hidden && a.querySelector('button[aria-expanded]'))
    .map((a) => a.getAttribute('data-como-funciona')!);
  return [...new Set([...dicas, ...apoios, ...blocos])].sort();
}

function semPrefixo(chaves: string[], ...prefixos: string[]): string[] {
  return chaves.filter((c) => !prefixos.some((p) => c.startsWith(p)));
}

// Todo id citado em aria-describedby / aria-labelledby / aria-controls existe, e nenhum id repete.
function referenciasQuebradas(): string[] {
  const ruins: string[] = [];
  for (const el of Array.from(document.body.querySelectorAll('[aria-describedby], [aria-labelledby], [aria-controls]'))) {
    for (const attr of ['aria-describedby', 'aria-labelledby', 'aria-controls']) {
      const v = el.getAttribute(attr);
      if (!v) continue;
      for (const id of v.split(/\s+/).filter(Boolean)) {
        // O brain põe aria-describedby no invólucro só com o tooltip aberto (nenhum aqui)
        if (!document.getElementById(id)) ruins.push(`${el.tagName.toLowerCase()}#${el.id || '?'} ${attr} -> ${id}`);
      }
    }
  }
  // Ids repetidos entre os que a ajuda usa ou que alguém cita (o "null-label" do switch do spartan,
  // anterior à spec 11, fica de fora)
  const citados = new Set(
    Array.from(document.body.querySelectorAll('[aria-describedby], [aria-labelledby], [aria-controls]')).flatMap((e) =>
      ['aria-describedby', 'aria-labelledby', 'aria-controls'].flatMap((a) => (e.getAttribute(a) ?? '').split(/\s+/)),
    ),
  );
  const ids = Array.from(document.body.querySelectorAll('[id]'))
    .filter((e) => citados.has(e.id) || e.closest('app-apoio, app-ajuda, app-como-funciona'))
    .map((e) => e.id);
  const repetidos = ids.filter((id, i) => id && id !== 'null-label' && ids.indexOf(id) !== i);
  return [...ruins, ...[...new Set(repetidos)].map((id) => `id repetido: ${id}`)];
}

const QUEM_DA_NOME = 'label, legend, th, caption, h1, h2, h3, h4, h5, h6, summary, button, a';

// O ícone de ajuda dentro do que dá nome a outro elemento faz o leitor de tela ler "Status, Ajuda:
// Status" como nome da coluna (ou do grupo) em cada célula: lido duas vezes.
function ajudaDentroDeRotulo(): string[] {
  return Array.from(document.body.querySelectorAll('app-ajuda'))
    .filter((a) => a.querySelector('button'))
    .filter((a) => a.closest(QUEM_DA_NOME))
    .map((a) => `${a.getAttribute('data-ajuda')} dentro de <${a.closest(QUEM_DA_NOME)!.tagName.toLowerCase()}>`);
}

// O texto oculto da dica nunca aparece na tela.
function textosDeDicaVisiveis(): string[] {
  return Array.from(document.body.querySelectorAll<HTMLElement>('app-ajuda span[id]'))
    .filter((s) => !s.hidden)
    .map((s) => s.id);
}

// Spec 21: o diálogo Conectar novo de Números é um <dialog> nativo (JanelaModal) e o jsdom não
// implementa showModal/close; os métodos são substituídos no protótipo e restaurados depois.
let originalShowModal: PropertyDescriptor | undefined;
let originalClose: PropertyDescriptor | undefined;

beforeEach(() => {
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value: function (this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value: function (this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
});

function limparDialogos(): void {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  document.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((h) => h.remove());
}

afterEach(() => {
  localStorage.clear();
  limparDialogos();
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
});

// ==========================================================================================
// CA11.7: cobertura por tela (tabela da spec, com os "Ajustes ao código real")

interface Tela {
  nome: string;
  perfil: PerfilInstalacao;
  url: string;
  esperadas: string[];
  antes?: () => void;
  depois?: (h: RouterTestingHarness) => Promise<void>;
}

const TOPO = ['topo.whatsapp', 'topo.perfil'];
// Spec 33: no ATENDIMENTO (status com `numeros`) a tag do WhatsApp dá lugar a "X de Y números conectados"
const TOPO_ATENDIMENTO = ['topo.numeros', 'topo.perfil'];

// Spec 13: cria um usuário pela tela (a resposta traz a senha provisória e abre o cadastro dele,
// com Ativo e Redefinir a senha)
async function criarUsuarioPelaTela(h: RouterTestingHarness): Promise<void> {
  const novo = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
    (x) => x.textContent?.trim() === 'Novo usuário',
  );
  expect(novo, 'botão Novo usuário').toBeDefined();
  novo!.click();
  await bombear(h, 3);
  for (const [sel, valor] of [
    ['#usuario-login', 'novo.usuario'],
    ['#usuario-nome', 'Novo Usuário'],
  ]) {
    const i = document.querySelector<HTMLInputElement>(sel)!;
    expect(i, sel).not.toBeNull();
    i.value = valor;
    i.dispatchEvent(new Event('input'));
  }
  await bombear(h, 2);
  // Spec 37 (D15): sem nenhuma função o Salvar pede confirmação; escolhe uma antes
  document.querySelector<HTMLButtonElement>('[role="group"][data-funcao="numeros"] button[data-nivel="ver"]')!.click();
  await bombear(h, 2);
  const salvar = Array.from(document.querySelectorAll<HTMLButtonElement>('button[type=submit]')).find(
    (x) => x.textContent?.trim() === 'Salvar',
  );
  expect(salvar, 'botão Salvar').toBeDefined();
  salvar!.click();
  await bombear(h, 8);
}

const TELAS: Tela[] = [
  {
    nome: 'Topo (PESSOAL)',
    perfil: 'PESSOAL',
    url: '/docs',
    esperadas: TOPO,
  },
  {
    nome: 'Topo (ATENDIMENTO)',
    perfil: 'ATENDIMENTO',
    url: '/docs',
    esperadas: TOPO_ATENDIMENTO,
  },
  {
    nome: 'Configurações da IA (regras)',
    perfil: 'ATENDIMENTO',
    url: '/equipe/ia',
    esperadas: ['ia.camada.regras'],
    depois: async (h) => {
      (document.querySelector('[data-aba="regras"]') as HTMLElement).click();
      await bombear(h, 6);
    },
  },
  {
    nome: 'Configurações da IA (segmentos)',
    perfil: 'ATENDIMENTO',
    url: '/equipe/ia',
    esperadas: ['ia.camada.segmento.regras', 'ia.camada.segmento.textos', 'ia.camada.cliente'],
    depois: async (h) => {
      (document.querySelector('[data-aba="segmentos"]') as HTMLElement).click();
      await bombear(h, 6);
    },
  },
  {
    nome: 'Configurações da IA (ajustes)',
    perfil: 'ATENDIMENTO',
    url: '/equipe/ia',
    esperadas: ['ia.camada.ajustes'],
    depois: async (h) => {
      (document.querySelector('[data-aba="ajustes"]') as HTMLElement).click();
      await bombear(h, 6);
    },
  },
  {
    nome: 'Agentes',
    perfil: 'PESSOAL',
    url: '/agentes/1',
    esperadas: [
      'agentes.modelo',
      'agentes.ferramenta.lembretes',
      'agentes.ferramenta.web_search',
      'agentes.ferramenta.historico',
      'agentes.ferramenta.central',
      'agentes.duplicar',
      'agentes.ativo',
      'agentes.systemPrompt',
      'agentes.comoFunciona',
    ],
  },
  {
    nome: 'Conversas (detalhe)',
    perfil: 'PESSOAL',
    url: '/conversas/7',
    esperadas: [
      'conversas.autorizada',
      'conversas.apelido',
      'conversas.destino',
      'conversas.responderSempre',
      'conversas.limparApagar',
      'conversas.limite',
      'conversas.usoLimite',
    ],
  },
  {
    nome: 'Conversas (memória)',
    perfil: 'PESSOAL',
    url: '/conversas/7/memoria/mensagens',
    esperadas: ['conversas.memoria'],
  },
  {
    nome: 'Serviços',
    perfil: 'PESSOAL',
    url: '/servicos/1',
    esperadas: ['servicos.url', 'servicos.headers', 'servicos.testar', 'servicos.comoFunciona'],
  },
  {
    // Spec 38 (D6): no ATENDIMENTO as ações saíram da lista (vão para a aba Conexão); "numeros.acoes" fica no PESSOAL
    nome: 'Números',
    perfil: 'ATENDIMENTO',
    url: '/numeros',
    esperadas: ['numeros.principal', 'numeros.ativo', 'numeros.status', 'numeros.conectarNovo', 'numeros.pareamento'],
  },
  {
    nome: 'Números (PESSOAL)',
    perfil: 'PESSOAL',
    url: '/numeros',
    esperadas: ['numeros.principal', 'numeros.ativo', 'numeros.status', 'numeros.conectarNovo', 'numeros.acoes', 'numeros.pareamento'],
  },
  {
    nome: 'Números (diálogo Conectar novo)',
    perfil: 'ATENDIMENTO',
    url: '/numeros',
    esperadas: ['numeros.apelido'],
    depois: async (h) => {
      const b = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
        (x) => x.textContent?.trim() === 'Conectar novo',
      );
      expect(b, 'botão Conectar novo').toBeDefined();
      b!.click();
      await bombear(h, 10);
    },
  },
  {
    nome: 'Custos',
    perfil: 'PESSOAL',
    url: '/custos',
    esperadas: ['custos.hoje', 'custos.semana', 'custos.mes', 'custos.porModelo', 'custos.cache', 'custos.comoFunciona'],
  },
  {
    // Spec 38: a configuração virou uma aba por assunto, cada uma com as ajudas dela
    nome: 'Atendimento: configuração do número (aba Quem responde)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/quem-responde',
    esperadas: [
      'atendimento.config.modos',
      'atendimento.config.modo',
      'atendimento.config.endpoint',
      'atendimento.modo.desligado',
    ],
  },
  {
    nome: 'Atendimento: configuração do número (aba Limites e passagem)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/limites',
    esperadas: [
      'atendimento.config.paraEVolta',
      'atendimento.config.agrupamento',
      'atendimento.config.carencia',
      'atendimento.config.retorno',
      'atendimento.config.maxHora',
      'atendimento.config.maxTurnos',
      'atendimento.config.mensagemTransferencia',
    ],
  },
  {
    nome: 'Atendimento: configuração do número (aba Horário)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/horario',
    esperadas: ['atendimento.config.horario', 'atendimento.config.fuso'],
  },
  {
    nome: 'Atendimento: configuração do número (aba Equipe)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/equipe',
    esperadas: ['atendimento.config.grupo', 'atendimento.config.alerta'],
  },
  // Spec 12: com o provedor nuvem, a seção "IA na nuvem" e os custos (as 7 chaves novas)
  {
    nome: 'Atendimento: configuração do número (IA na nuvem)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/quem-responde',
    esperadas: [
      'atendimento.config.provedor',
      'atendimento.nuvem.comoFunciona',
      'atendimento.nuvem.dados',
      'atendimento.nuvem.instrucoes',
      'atendimento.nuvem.base',
      'atendimento.nuvem.modelo',
      'atendimento.nuvem.custos',
    ],
    antes: () => {
      config = { ...CONFIG, provedor: 'nuvem', provedor_configurado: true, endpoint_configurado: true };
    },
  },
  // Spec 27: o número de comandos (papel 'comandos', sem gateway e com um telefone na lista) e a tag em Números
  {
    nome: 'Atendimento: configuração do número de comandos (aba Comandos)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/comandos',
    esperadas: [
      'atendimento.comandos.explicacao',
      'atendimento.comandos.autorizados',
      'atendimento.comandos.comoFunciona',
    ],
    antes: () => {
      config = { ...CONFIG, papel: 'comandos', comandos_autorizados: ['5500000000011'], gateway_ativo: false };
    },
  },
  {
    nome: 'Atendimento: configuração do número de comandos (aba Quem responde)',
    perfil: 'ATENDIMENTO',
    url: '/numeros/1/quem-responde',
    esperadas: ['atendimento.config.papel'],
    antes: () => {
      config = { ...CONFIG, papel: 'comandos', comandos_autorizados: ['5500000000011'], gateway_ativo: false };
    },
  },
  {
    nome: 'Números (ATENDIMENTO, com o número de comandos)',
    perfil: 'ATENDIMENTO',
    url: '/numeros',
    esperadas: ['numeros.comandos'],
  },
  {
    nome: 'Atendimento: lista e conversa',
    perfil: 'ATENDIMENTO',
    url: '/atendimento/7',
    esperadas: [
      'atendimento.estado.ia',
      'atendimento.estado.humano',
      'atendimento.estado.silenciada',
      // Spec 39 (D10): 'atendimento.devolver' saiu da tela (virou texto visível abaixo do botão)
      'atendimento.silenciar',
      'atendimento.bloquear',
    ],
  },
  // Spec 20: os dois "Como funciona" da lista só aparecem sem conversa aberta
  {
    nome: 'Atendimento: lista sem conversa aberta',
    perfil: 'ATENDIMENTO',
    url: '/atendimento',
    esperadas: [
      'atendimento.estado.ia',
      'atendimento.estado.humano',
      'atendimento.estado.silenciada',
      'atendimento.estados',
      'atendimento.transferencia',
    ],
  },
  {
    nome: 'Atendimento: sombra',
    perfil: 'ATENDIMENTO',
    url: '/atendimento/sombra',
    esperadas: ['sombra.avaliacao', 'sombra.comoFunciona'],
  },
  // Spec 14
  {
    nome: 'Atendimento: visão geral',
    perfil: 'ATENDIMENTO',
    url: '/atendimento/indicadores',
    esperadas: [
      'indicadores.comoFunciona',
      'indicadores.conversas',
      'indicadores.resolvidas',
      'indicadores.primeiraResposta',
      'indicadores.esperaTransferencia',
      'indicadores.semResposta',
    ],
  },
  // Spec 26: o novo envio em massa (o apoio do ritmo e o "como funciona")
  {
    nome: 'Envio em massa: novo envio',
    perfil: 'ATENDIMENTO',
    url: '/atendimento/envios/novo',
    esperadas: ['envios.ritmo.apoio', 'envios.comoFunciona'],
  },
  {
    nome: 'Aguardando atendente',
    perfil: 'ATENDIMENTO',
    url: '/atendimento/aguardando',
    esperadas: ['aguardando.tempo', 'aguardando.realerta', 'aguardando.comoFunciona'],
  },
  // Spec 13
  {
    nome: 'Login',
    perfil: 'PESSOAL',
    url: '/login',
    esperadas: ['login.usuario'],
    // Sem sessão: com ela, o login leva direto para o painel
    antes: () => {
      localStorage.removeItem('assistente.token');
      localStorage.removeItem('assistente.expira_em');
    },
  },
  {
    nome: 'Trocar senha (usuário com a provisória)',
    perfil: 'ATENDIMENTO',
    url: '/senha',
    esperadas: ['senha.regras'],
    antes: () => comoUsuario({}, true),
  },
  {
    nome: 'Números só de leitura (usuário com ver)',
    perfil: 'ATENDIMENTO',
    url: '/numeros',
    esperadas: ['acesso.soLeitura'],
    antes: () => comoUsuario({ numeros: 'ver' }),
  },
  {
    nome: 'Usuários (PESSOAL, cadastro criado)',
    perfil: 'PESSOAL',
    url: '/usuarios',
    esperadas: [
      'usuarios.comoFunciona',
      'usuarios.grade',
      'usuarios.ativo',
      'usuarios.redefinir',
      'usuarios.senhaProvisoria',
      'usuarios.funcao.numeros',
      'usuarios.funcao.conversas',
      'usuarios.funcao.agentes',
      'usuarios.funcao.servicos',
      'usuarios.funcao.custos',
      'usuarios.funcao.admins_whatsapp',
      'usuarios.funcao.logs',
    ],
    depois: criarUsuarioPelaTela,
  },
  {
    nome: 'Usuários (ATENDIMENTO, cadastro criado)',
    perfil: 'ATENDIMENTO',
    url: '/usuarios',
    esperadas: [
      'usuarios.comoFunciona',
      'usuarios.grade',
      'usuarios.senhaProvisoria',
      'usuarios.funcao.numeros',
      'usuarios.funcao.conversas_tecnico',
      'usuarios.funcao.atendimento_indicadores',
      'usuarios.funcao.atendimento_conversas',
      'usuarios.funcao.atendimento_envio',
      'usuarios.funcao.atendimento_envio_massa',
      'usuarios.funcao.atendimento_fila',
      'usuarios.funcao.atendimento_sombra',
      'usuarios.funcao.atendimento_config',
      'usuarios.funcao.cliente_config',
      'usuarios.funcao.cliente_equipe',
      'usuarios.funcao.agenda',
      'usuarios.funcao.atendimento_bloqueios',
      'usuarios.funcao.atendimento_exclusao',
      'usuarios.funcao.atendimento_integracao',
      'usuarios.funcao.atendimento_assistente',
      'usuarios.funcao.logs',
    ],
    depois: criarUsuarioPelaTela,
  },
  // Spec 17: a aba Integração, com o endpoint da empresa configurado e o administrador (pode testar)
  {
    nome: 'Documentação: aba Integração',
    perfil: 'ATENDIMENTO',
    url: '/docs?aba=integracao',
    esperadas: ['docs.integracao.comoFunciona', 'docs.integracao.teste'],
    // A aba depende do /api/eu (perfil e permissão), que o app carrega na subida (app.config.ts);
    // aqui não há a subida, e ele entra direto no EuService
    antes: () => TestBed.inject(EuService).eu.set(euMaster()),
  },
  // Spec 42: a aba Pergunte à IA
  {
    nome: 'Documentação: aba Pergunte à IA',
    perfil: 'ATENDIMENTO',
    url: '/docs?aba=assistente',
    esperadas: ['docs.assistente.comoFunciona'],
    antes: () => TestBed.inject(EuService).eu.set(euMaster()),
  },
  {
    nome: 'Auditoria',
    perfil: 'ATENDIMENTO',
    url: '/auditoria',
    esperadas: ['auditoria.comoFunciona'],
  },
  // Spec 30: a tela Logs, nos dois perfis
  {
    nome: 'Logs (ATENDIMENTO)',
    perfil: 'ATENDIMENTO',
    url: '/logs',
    esperadas: ['logs.comoFunciona'],
  },
  {
    nome: 'Logs (PESSOAL)',
    perfil: 'PESSOAL',
    url: '/logs',
    esperadas: ['logs.comoFunciona'],
  },
];

describe('Spec 11: CA11.7 cada tela tem as ajudas da tabela de cobertura', () => {
  for (const t of TELAS) {
    it(`CA11.7 ${t.nome}`, async () => {
      configurar(t.perfil);
      t.antes?.();
      const h = await abrir(t.url);
      expect(TestBed.inject(Router).url).toBe(t.url);
      await t.depois?.(h);
      const vistas = visiveis();
      const faltando = t.esperadas.filter((c) => !vistas.includes(c));
      expect(faltando, `visíveis: ${vistas.join(', ')}`).toEqual([]);
      // E toda chave que aparece existe no catálogo
      for (const c of vistas) expect(TODAS, c).toContain(c);
    });
  }

  it('CA11.7 configuração: a linha de apoio do modo acompanha o modo escolhido (cada modo tem o seu)', async () => {
    configurar('ATENDIMENTO');
    config = { ...CONFIG, endpoint_configurado: true };
    const h = await abrir('/numeros/1/quem-responde');
    const select = document.querySelector<HTMLSelectElement>('#config-modo')!;
    expect(select.getAttribute('aria-describedby')).toBe('config-modo-descricao');
    for (const modo of ['desligado', 'sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']) {
      select.value = modo;
      select.dispatchEvent(new Event('change'));
      await bombear(h, 3);
      const apoios = Array.from(document.querySelectorAll('#config-modo-descricao'));
      expect(apoios.length, modo).toBe(1);
      expect(apoios[0].getAttribute('data-apoio')).toBe(`atendimento.modo.${modo}`);
      expect((apoios[0].textContent ?? '').trim()).not.toBe('');
    }
    // Com o endpoint configurado, a dica de endpoint ausente some (e nada aponta para ela)
    expect(visiveis()).not.toContain('atendimento.config.endpoint');
  });

  it('CA11.1 somando as telas (e os modos), toda chave do catálogo aparece em alguma', async () => {
    const vistas = new Set<string>();
    for (const t of TELAS) {
      TestBed.resetTestingModule();
      configurar(t.perfil);
      t.antes?.();
      const h = await abrir(t.url);
      await t.depois?.(h);
      visiveis().forEach((c) => vistas.add(c));
      h.fixture.destroy();
      limparDialogos();
    }
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO');
    config = { ...CONFIG, endpoint_configurado: true };
    const h = await abrir('/numeros/1/quem-responde');
    const select = document.querySelector<HTMLSelectElement>('#config-modo')!;
    for (const modo of ['sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']) {
      select.value = modo;
      select.dispatchEvent(new Event('change'));
      await bombear(h, 3);
      visiveis().forEach((c) => vistas.add(c));
    }
    expect(TODAS.filter((c) => !vistas.has(c))).toEqual([]);
    // Abre todas as telas em sequência: passa dos 5 s padrão nesta máquina (spec 17 somou mais uma)
  }, 60_000);
});

// ==========================================================================================
describe('Spec 11: CA11.4 texto de apoio ligado ao campo, junto com o erro', () => {
  for (const t of TELAS) {
    it(`CA11.4 ${t.nome}: nenhum aria-describedby/labelledby/controls aponta para id que não existe, nem id repetido`, async () => {
      configurar(t.perfil);
      t.antes?.();
      const h = await abrir(t.url);
      await t.depois?.(h);
      expect(referenciasQuebradas()).toEqual([]);
    });
  }

  for (const t of TELAS) {
    it(`CA11.4 ${t.nome}: todo texto de apoio visível está ligado a algum campo por aria-describedby`, async () => {
      configurar(t.perfil);
      t.antes?.();
      const h = await abrir(t.url);
      await t.depois?.(h);
      const descritos = new Set(
        Array.from(document.querySelectorAll('[aria-describedby]')).flatMap((e) =>
          (e.getAttribute('aria-describedby') ?? '').split(/\s+/),
        ),
      );
      const soltos = Array.from(document.querySelectorAll<HTMLElement>('app-apoio'))
        .filter((a) => !a.hidden && (a.textContent ?? '').trim())
        .filter((a) => !a.id || !descritos.has(a.id))
        .map((a) => a.getAttribute('data-apoio'));
      expect(soltos).toEqual([]);
    });
  }

  // Spec 12: as telas acima abrem sem o `antes`; a configuração com a IA na nuvem é conferida aqui,
  // com o provedor nuvem ligado (as ajudas novas também precisam estar ligadas a um campo)
  it('CA11.4 configuração com a IA na nuvem: referências válidas e todo apoio visível ligado a um campo', async () => {
    configurar('ATENDIMENTO');
    config = { ...CONFIG, provedor: 'nuvem', provedor_configurado: true, endpoint_configurado: true };
    await abrir('/numeros/1/quem-responde');
    expect(document.querySelector('#config-ia_base')).not.toBeNull();
    expect(referenciasQuebradas()).toEqual([]);
    const descritos = new Set(
      Array.from(document.querySelectorAll('[aria-describedby]')).flatMap((e) =>
        (e.getAttribute('aria-describedby') ?? '').split(/\s+/),
      ),
    );
    const soltos = Array.from(document.querySelectorAll<HTMLElement>('app-apoio'))
      .filter((a) => !a.hidden && (a.textContent ?? '').trim())
      .filter((a) => !a.id || !descritos.has(a.id))
      .map((a) => a.getAttribute('data-apoio'));
    expect(soltos).toEqual([]);
  });

  function digitar(sel: string, valor: string): void {
    const i = document.querySelector<HTMLInputElement | HTMLTextAreaElement>(sel)!;
    i.value = valor;
    i.dispatchEvent(new Event('input'));
    i.dispatchEvent(new Event('blur'));
  }

  // Spec 38: cada campo mora numa aba; o fuso é um select (o valor ruim só vem do servidor)
  const CAMPOS_CONFIG: [string, string, string, string][] = [
    ['#config-agrupamento_s', '1', 'config-agrupamento_s', 'limites'],
    ['#config-carencia_s', '-1', 'config-carencia_s', 'limites'],
    ['#config-retorno_ia_min', '0', 'config-retorno_ia_min', 'limites'],
    ['#config-max_respostas_hora', '501', 'config-max_respostas_hora', 'limites'],
    ['#config-max_turnos_ia', '1', 'config-max_turnos_ia', 'limites'],
    ['#config-alerta_sem_resposta_min', '0', 'config-alerta_sem_resposta_min', 'equipe'],
    ['#config-mensagem_transferencia', '   ', 'config-mensagem_transferencia', 'limites'],
    ['#config-fuso', 'Nao/Existe Isso', 'config-fuso', 'horario'],
  ];
  for (const [sel, ruim, base, aba] of CAMPOS_CONFIG) {
    it(`CA11.4 configuração ${sel}: sem erro só o apoio; com erro, "erro apoio" nessa ordem, os dois existindo`, async () => {
      configurar('ATENDIMENTO');
      const ehFuso = sel === '#config-fuso';
      // O select de fuso só oferece fusos válidos: o fuso inválido vem salvo no servidor
      if (ehFuso) config = { ...CONFIG, fuso: ruim };
      const h = await abrir(`/numeros/1/${aba}`);
      const campo = document.querySelector(sel)!;
      expect(campo, sel).not.toBeNull();
      if (!ehFuso) {
        expect(campo.getAttribute('aria-describedby')).toBe(`${base}-ajuda`);
        expect(document.getElementById(`${base}-ajuda`)!.textContent!.trim()).not.toBe('');
        digitar(sel, ruim);
      }
      await bombear(h, 3);
      expect(campo.getAttribute('aria-invalid')).toBe('true');
      expect(campo.getAttribute('aria-describedby')).toBe(`${base}-erro ${base}-ajuda`);
      const erro = document.getElementById(`${base}-erro`)!;
      const apoio = document.getElementById(`${base}-ajuda`)!;
      expect(erro).not.toBeNull();
      // O erro vem antes do apoio na ordem de leitura
      expect(erro.compareDocumentPosition(apoio) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    });
  }

  it('CA11.4 causa: em <input hlmInput>, o [attr.aria-describedby] do template chega ao DOM já no primeiro desenho', async () => {
    // Regressão da volta 1: o hlmInput trazia o BrnFieldControlDescribedBy, que também escrevia
    // aria-describedby (null por padrão) e apagava o [attr.aria-describedby] do template no primeiro
    // desenho. A diretiva saiu do hlmInput; este teste garante que o atributo do template vale.
    @Component({
      selector: 'qa-host-input',
      imports: [HlmInput],
      template: `<input hlmInput id="i" [attr.aria-describedby]="ids()" /><p id="a">apoio</p><p id="e">erro</p>`,
    })
    class H {
      readonly ids = signal('a');
    }
    configurar('PESSOAL');
    const f = TestBed.createComponent(H);
    f.detectChanges();
    await f.whenStable();
    const i = (f.nativeElement as HTMLElement).querySelector('#i')!;
    expect(i.getAttribute('aria-describedby'), 'primeiro desenho').toBe('a');
    f.componentInstance.ids.set('e a');
    f.detectChanges();
    expect(i.getAttribute('aria-describedby')).toBe('e a');
  });

  it('CA11.4 agente: system prompt vazio liga "erro-prompt apoio-prompt"', async () => {
    configurar('PESSOAL');
    const h = await abrir('/agentes/1');
    const ta = document.querySelector<HTMLTextAreaElement>('#agente-prompt')!;
    expect(ta.getAttribute('aria-describedby')).toBe('apoio-prompt');
    digitar('#agente-prompt', '');
    ta.dispatchEvent(new Event('blur'));
    await bombear(h, 3);
    expect(ta.getAttribute('aria-describedby')).toBe('erro-prompt apoio-prompt');
    expect(document.getElementById('erro-prompt')).not.toBeNull();
    expect(document.getElementById('apoio-prompt')!.textContent).toContain('Diga quem o assistente é');
  });

  it('CA11.4 conversa: limite inválido liga "erro-limite apoio-limite"', async () => {
    configurar('PESSOAL');
    const h = await abrir('/conversas/7');
    const i = document.querySelector<HTMLInputElement>('#conversa-limite')!;
    expect(i.getAttribute('aria-describedby')).toBe('apoio-limite');
    digitar('#conversa-limite', 'abc');
    await bombear(h, 3);
    expect(i.getAttribute('aria-describedby')).toBe('erro-limite apoio-limite');
    expect(document.getElementById('erro-limite')).not.toBeNull();
    expect(document.getElementById('apoio-limite')!.textContent).toContain('Em dólar');
  });
});

// ==========================================================================================
describe('Spec 11: CA11.9 nenhuma ajuda do que a spec 10 escondeu', () => {
  const SO_PESSOAL = TODAS.filter((c) => ENTRADAS[c].perfil === 'PESSOAL');

  for (const url of ['/agentes', '/agentes/1', '/agentes/novo', '/servicos/1', '/custos']) {
    it(`CA11.9 ATENDIMENTO: ${url} cai no atendimento sem nenhuma ajuda de Agentes/Serviços/Custos`, async () => {
      configurar('ATENDIMENTO');
      await abrir(url);
      expect(TestBed.inject(Router).url).toBe('/atendimento');
      const vistas = visiveis();
      expect(vistas.filter((c) => /^(agentes|servicos|custos)\./.test(c))).toEqual([]);
      expect(vistas.filter((c) => SO_PESSOAL.includes(c))).toEqual([]);
    });
  }

  it('CA11.9 ATENDIMENTO: o detalhe e a memória da conversa não mostram as ajudas do PESSOAL', async () => {
    configurar('ATENDIMENTO');
    const h = await abrir('/conversas/7');
    expect(visiveis().filter((c) => SO_PESSOAL.includes(c))).toEqual([]);
    // As comuns continuam
    expect(visiveis()).toEqual(expect.arrayContaining(['conversas.apelido', 'conversas.destino', 'conversas.limparApagar']));
    await ir(h, '/conversas/7/memoria/mensagens');
    expect(visiveis().filter((c) => SO_PESSOAL.includes(c))).toEqual([]);
  });

  it('CA11.9 perfil ainda não chegou: nada marcado com perfil aparece; chegou PESSOAL: aparece', async () => {
    configurar(null);
    falso.status.set(null);
    const h = await abrir('/conversas/7');
    expect(visiveis().filter((c) => SO_PESSOAL.includes(c))).toEqual([]);
    falso.status.set(status('PESSOAL'));
    await bombear(h, 3);
    expect(visiveis()).toEqual(expect.arrayContaining(['conversas.limite', 'conversas.usoLimite']));
  });

  it('CA11.9 menu do ATENDIMENTO: nenhuma ajuda no topo cita Agentes, Serviços ou Custos', async () => {
    configurar('ATENDIMENTO');
    await abrir('/atendimento');
    const descricoes = Array.from(document.querySelectorAll('header app-ajuda span[id]')).map((s) => s.textContent ?? '');
    for (const d of descricoes) expect(d).not.toMatch(/\b(Agentes?|Serviços?|Custos?)\b/);
  });
});

// ==========================================================================================
describe('Spec 11: leitor de tela nas telas', () => {
  for (const t of TELAS) {
    it(`${t.nome}: o ícone de ajuda não fica dentro de rótulo, legenda, cabeçalho ou link (não é lido duas vezes)`, async () => {
      configurar(t.perfil);
      const h = await abrir(t.url);
      await t.depois?.(h);
      expect(ajudaDentroDeRotulo()).toEqual([]);
    });
  }

  for (const t of TELAS) {
    it(`${t.nome}: todo ícone de ajuda tem nome "Ajuda: …" e o texto da dica fica oculto`, async () => {
      configurar(t.perfil);
      const h = await abrir(t.url);
      await t.depois?.(h);
      const botoes = Array.from(document.querySelectorAll<HTMLButtonElement>('app-ajuda button'));
      for (const b of botoes) {
        expect(b.getAttribute('aria-label') ?? '').toMatch(/^Ajuda: \S/);
        expect(document.getElementById(b.getAttribute('aria-describedby') ?? '')).not.toBeNull();
      }
      expect(textosDeDicaVisiveis()).toEqual([]);
    });
  }
});

// ==========================================================================================
// Spec 21, CA21.21: as chaves que Modo sombra, Aguardando e Números mostravam continuam todas
// nelas; só os textos da seção "Textos de ajuda alterados" mudaram, e o docs deles não mudou.

describe('Spec 21: CA21.21 textos de ajuda das três telas', () => {
  const NUMEROS_ESPERADAS = [
    'numeros.principal',
    'numeros.ativo',
    'numeros.status',
    'numeros.conectarNovo',
    'numeros.acoes',
    'numeros.pareamento',
  ];

  function partes(chave: string): string[] {
    const e = ENTRADAS[chave] as unknown as { texto?: unknown; frases?: unknown[]; titulo?: string; rotulo?: string };
    const r = [e.titulo ?? '', e.rotulo ?? ''];
    if (e.texto) r.push(textoDe(e.texto as never));
    for (const f of e.frases ?? []) r.push(textoDe(f as never));
    return r.filter(Boolean);
  }

  it('test_ca21_21_tabela_de_cobertura_mantida: TELAS ainda pede as chaves das três telas', () => {
    const por = (url: string) => TELAS.filter((t) => t.url === url).flatMap((t) => t.esperadas);
    expect(por('/atendimento/sombra')).toEqual(expect.arrayContaining(['sombra.avaliacao', 'sombra.comoFunciona']));
    expect(por('/atendimento/aguardando')).toEqual(
      expect.arrayContaining(['aguardando.tempo', 'aguardando.realerta', 'aguardando.comoFunciona']),
    );
    expect(por('/numeros')).toEqual(expect.arrayContaining([...NUMEROS_ESPERADAS, 'numeros.apelido']));
  });

  it('test_ca21_21_numeros_no_pessoal: Números no PESSOAL mostra as mesmas chaves (e numeros.apelido no Conectar novo)', async () => {
    configurar('PESSOAL');
    const h = await abrir('/numeros');
    const vistas = visiveis();
    expect(NUMEROS_ESPERADAS.filter((c) => !vistas.includes(c)), vistas.join(', ')).toEqual([]);
    const b = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      (x) => x.textContent?.trim() === 'Conectar novo',
    );
    b!.click();
    await bombear(h, 10);
    expect(visiveis()).toContain('numeros.apelido');
  });

  it('test_ca21_21_textos_alterados: atendente → colaborador (U15: → equipe) e bot → sistema, só nas chaves da seção', () => {
    const ALTERADAS = [
      'sombra.comoFunciona',
      'sombra.avaliacao',
      'aguardando.comoFunciona',
      'aguardando.tempo',
      'aguardando.realerta',
      'numeros.pareamento',
      'numeros.ativo',
      'numeros.acoes',
    ];
    for (const chave of ALTERADAS) {
      for (const p of partes(chave)) {
        expect(/atendentes?/i.test(p), `${chave}: ${p}`).toBe(false);
        expect(/\bbot\b/i.test(p), `${chave}: ${p}`).toBe(false);
      }
    }
    expect(partes('sombra.comoFunciona').join(' ')).toContain('A equipe continua atendendo pelo celular');
    expect(partes('sombra.avaliacao').join(' ')).toContain('com o que a equipe respondeu');
    expect(partes('aguardando.comoFunciona').join(' ')).toContain(
      'Entra na fila o cliente que a IA ou o sistema passou para a equipe.',
    );
    expect(partes('aguardando.tempo').join(' ')).toContain('passou para a equipe');
    expect(partes('numeros.pareamento').join(' ')).toContain('chega ao sistema');
    expect(partes('numeros.pareamento').join(' ')).toContain('Por isso o sistema só responde');
    expect(partes('numeros.ativo').join(' ')).toContain('o sistema ignora o que chega por ele');
    expect(partes('numeros.acoes').join(' ')).toContain('Desconectar tira o sistema do celular');
  });

  it('test_ca21_21_docs_sem_mudanca: as âncoras da documentação continuam as de antes', () => {
    const docs = (c: string) => (ENTRADAS[c] as unknown as { docs?: unknown }).docs;
    expect(docs('sombra.comoFunciona')).toEqual({ ATENDIMENTO: 'Sugestões da IA' }); // Spec 38 (CA38.14): era "Modo sombra"
    expect(docs('aguardando.comoFunciona')).toEqual({ ATENDIMENTO: 'Aguardando atendente' });
    expect(docs('numeros.pareamento')).toEqual({ ATENDIMENTO: 'Parear um celular' });
  });

  it('test_ca21_21_vizinhas_sem_mudanca: as outras chaves das três telas ficam como estavam', () => {
    const iguais: Record<string, string> = {
      'numeros.conectarNovo': 'Cria a conexão e mostra o QR para parear mais um celular como aparelho conectado.',
      'numeros.principal':
        'O número desta instalação, definido no servidor. O estado do WhatsApp no topo é o dele, e ele não pode ser excluído.',
      'numeros.status':
        'Conexão do celular com o WhatsApp. Conectado recebe e envia; desconectado precisa de Reconectar e de ler o QR de novo.',
      'numeros.apelido':
        'Nome do celular no painel, como o nome de quem usa ou o setor. No atendimento, aparece também no aviso à equipe.',
      'acesso.soLeitura': 'Você pode ver, mas não alterar. Fale com o administrador.',
    };
    for (const [chave, valor] of Object.entries(iguais)) {
      const e = ENTRADAS[chave] as unknown as { texto: unknown };
      expect(textoDe(e.texto as never), chave).toBe(valor);
    }
    expect(textoDe((ENTRADAS['aguardando.realerta'] as unknown as { texto: unknown }).texto as never)).toMatch(
      /^Sem resposta ao cliente, o grupo interno é avisado de novo depois do tempo configurado no número e do dobro, até \d+ avisos\.$/,
    );
  });
});

// ==========================================================================================
// Spec 22, CA22.19: as telas de entrada no design system continuam com as ajudas (CA11.7) e sem
// referência quebrada nem id repetido (CA11.4) também nos estados de erro.

describe('Spec 22: CA22.19 ajuda nas telas de entrada, nos estados de erro', () => {
  async function digitarNoDoc(h: RouterTestingHarness, sel: string, valor: string): Promise<void> {
    const i = document.querySelector<HTMLInputElement>(sel)!;
    expect(i, sel).not.toBeNull();
    i.value = valor;
    i.dispatchEvent(new Event('input'));
    await bombear(h, 1);
  }

  // O POST sai na hora do submit: responde antes do bombear (que serviria {} com 200)
  function enviarEResponder(url: string, resposta: (r: TestRequest) => void): void {
    document.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    resposta(http.expectOne(url));
  }

  async function abrirLogin(): Promise<RouterTestingHarness> {
    configurar('PESSOAL');
    localStorage.removeItem('assistente.token');
    localStorage.removeItem('assistente.expira_em');
    return abrir('/login');
  }

  it('test_ca22_19_login_401: apoio do usuário e erro da senha, referências válidas', async () => {
    const h = await abrirLogin();
    await digitarNoDoc(h, '#usuario', 'ana.exemplo');
    await digitarNoDoc(h, '#senha', 'senhaexemplo1');
    enviarEResponder('/api/auth/login', (r) => r.flush({ detail: 'x' }, { status: 401, statusText: 'x' }));
    await bombear(h, 4);
    expect(document.querySelector('#senha')!.getAttribute('aria-describedby')).toBe('erro-login');
    expect(document.querySelector('#usuario')!.getAttribute('aria-describedby')).toBe('apoio-usuario');
    expect(visiveis()).toContain('login.usuario');
    expect(referenciasQuebradas()).toEqual([]);
    expect(document.querySelectorAll('#erro-login').length).toBe(1);
  });

  it('test_ca22_19_login_sem_conexao: o erro do formulário não quebra referência', async () => {
    const h = await abrirLogin();
    await digitarNoDoc(h, '#usuario', 'ana.exemplo'); // Spec 37 (D13): o usuário é obrigatório no modo comum
    await digitarNoDoc(h, '#senha', 'senhaexemplo1');
    enviarEResponder('/api/auth/login', (r) => r.error(new ProgressEvent('error'), { status: 0, statusText: 'x' }));
    await bombear(h, 4);
    expect(document.querySelector('#senha')!.hasAttribute('aria-describedby')).toBe(false);
    expect(visiveis()).toContain('login.usuario');
    expect(referenciasQuebradas()).toEqual([]);
    expect(document.querySelectorAll('#erro-login').length).toBe(1);
  });

  async function abrirSenha(): Promise<RouterTestingHarness> {
    configurar('ATENDIMENTO');
    comoUsuario({}, true);
    const h = await abrir('/senha');
    expect(TestBed.inject(Router).url).toBe('/senha');
    return h;
  }

  it('test_ca22_19_senha_confirmacao_diferente: apoio da nova e erro da confirmação', async () => {
    const h = await abrirSenha();
    await digitarNoDoc(h, '#senha-atual', 'senhaexemplo1');
    await digitarNoDoc(h, '#senha-nova', 'Senha-Nova-2026');
    await digitarNoDoc(h, '#senha-confirmacao', 'Senha-Nova-2027');
    expect(document.querySelector('#senha-nova')!.getAttribute('aria-describedby')).toBe('apoio-senha');
    expect(document.querySelector('#senha-confirmacao')!.getAttribute('aria-describedby')).toBe('erro-confirmacao');
    expect(visiveis()).toContain('senha.regras');
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca22_19_senha_erro_do_envio: apoio continua e nada quebra', async () => {
    const h = await abrirSenha();
    await digitarNoDoc(h, '#senha-atual', 'senhaexemplo1');
    await digitarNoDoc(h, '#senha-nova', 'Senha-Nova-2026');
    await digitarNoDoc(h, '#senha-confirmacao', 'Senha-Nova-2026');
    enviarEResponder('/api/auth/senha', (r) =>
      r.flush({ detail: 'A senha atual não confere' }, { status: 422, statusText: 'x' }),
    );
    await bombear(h, 4);
    expect(document.querySelector('[data-erro="senha"]')).not.toBeNull();
    expect(visiveis()).toContain('senha.regras');
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca22_19_textos_das_chaves_sem_mudanca', () => {
    expect(textoDe((ENTRADAS['login.usuario'] as unknown as { texto: unknown }).texto as never)).toBe(
      // Spec X: o botão "Entrar como administrador" saiu
      'O usuário que o administrador cadastrou para você. O dono do painel também entra com o usuário e a senha dele.',
    );
    expect(textoDe((ENTRADAS['senha.regras'] as unknown as { texto: unknown }).texto as never)).toBe(
      'De 10 a 128 caracteres, diferente do seu login e da senha atual. As outras sessões abertas com a senha antiga são encerradas.',
    );
    expect(ENTRADAS['login.usuario'].nivel).toBe('apoio');
    expect(ENTRADAS['senha.regras'].nivel).toBe('apoio');
  });
});

// ==========================================================================================
// Spec 23, CA23.26: as chaves de ajuda que Usuários, Auditoria e Documentação mostravam continuam
// todas nelas (Usuários nos dois perfis, com o cadastro aberto, a senha provisória e a grade;
// Auditoria; Documentação nas duas abas), nenhuma referência quebrada nem id repetido em nenhum
// estado (CA11.4), só as três chaves da decisão 3 mudaram de texto e o docs de nenhuma mudou.

describe('Spec 23: CA23.26 ajuda nas telas de administração', () => {
  const USUARIOS_COMUNS = ['usuarios.comoFunciona', 'usuarios.grade', 'usuarios.ativo', 'usuarios.redefinir', 'usuarios.senhaProvisoria'];
  const FUNCOES_DE: Record<PerfilInstalacao, string[]> = {
    PESSOAL: ['numeros', 'conversas', 'agentes', 'servicos', 'custos', 'admins_whatsapp', 'logs'],
    ATENDIMENTO: [
      'numeros',
      // Spec 29: a grade do ATENDIMENTO descreve conversas pela chave própria
      'conversas_tecnico',
      'atendimento_indicadores',
      'atendimento_conversas',
      'atendimento_envio',
      'atendimento_envio_massa',
      'atendimento_fila',
      'atendimento_sombra',
      'atendimento_config',
      'cliente_config',
      'cliente_equipe',
      'atendimento_bloqueios',
      'atendimento_exclusao',
      'atendimento_integracao',
      'atendimento_assistente',
      'logs',
    ],
  };

  function botaoPorTexto(rotulo: string): HTMLButtonElement | undefined {
    return Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find(
      (b) => (b.textContent ?? '').replace(/\s+/g, ' ').trim() === rotulo,
    );
  }

  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    it(`test_ca23_26_usuarios_${perfil}_cadastro_senha_e_grade_com_todas_as_chaves`, async () => {
      configurar(perfil);
      const h = await abrir('/usuarios');
      // Lista sem seleção: referências válidas
      expect(referenciasQuebradas()).toEqual([]);
      await criarUsuarioPelaTela(h);
      expect(document.querySelector('[data-senha-provisoria]'), 'cartão da senha').not.toBeNull();
      const vistas = visiveis();
      const esperadas = [...USUARIOS_COMUNS, ...FUNCOES_DE[perfil].map((f) => `usuarios.funcao.${f}`)];
      expect(esperadas.filter((c) => !vistas.includes(c)), vistas.join(', ')).toEqual([]);
      expect(referenciasQuebradas()).toEqual([]);
      // "Já entreguei": o cartão sai e nada aponta para o apoio dele
      botaoPorTexto('Já entreguei')!.click();
      await bombear(h, 3);
      expect(referenciasQuebradas()).toEqual([]);
      // Novo usuário: sem Situação e sem Redefinir, ajudas do cadastro e da grade continuam
      document.querySelector<HTMLButtonElement>('#usuarios-novo')!.click();
      await bombear(h, 3);
      const novas = visiveis();
      for (const c of ['usuarios.comoFunciona', 'usuarios.grade', `usuarios.funcao.${FUNCOES_DE[perfil][0]}`]) expect(novas, c).toContain(c);
      expect(novas).not.toContain('usuarios.ativo');
      expect(novas).not.toContain('usuarios.redefinir');
      expect(referenciasQuebradas()).toEqual([]);
    });
  }

  it('test_ca23_26_usuarios_com_o_dialogo_redefinir_aberto_sem_referencia_quebrada', async () => {
    configurar('ATENDIMENTO');
    const h = await abrir('/usuarios');
    await criarUsuarioPelaTela(h);
    const b = document.querySelector<HTMLButtonElement>('button[data-acao="redefinir"]')!;
    b.focus();
    b.click();
    await bombear(h, 3);
    expect(document.querySelector('app-dialogo-confirmacao dialog[open]')).not.toBeNull();
    expect(referenciasQuebradas()).toEqual([]);
    document.querySelector<HTMLButtonElement>('app-dialogo-confirmacao [data-resposta="nao"]')!.click();
    await bombear(h, 3);
    expect(document.querySelector('app-dialogo-confirmacao')).toBeNull();
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca23_26_auditoria_com_a_ajuda_e_referencias_validas', async () => {
    configurar('PESSOAL');
    await abrir('/auditoria');
    expect(visiveis()).toContain('auditoria.comoFunciona');
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca23_26_documentacao_nas_duas_abas', async () => {
    configurar('ATENDIMENTO');
    TestBed.inject(EuService).eu.set(euMaster());
    const h = await abrir('/docs');
    expect(document.querySelector('[role="tablist"]')).not.toBeNull();
    expect(referenciasQuebradas()).toEqual([]);
    await ir(h, '/docs?aba=integracao');
    const vistas = visiveis();
    expect(vistas).toContain('docs.integracao.comoFunciona');
    expect(vistas).toContain('docs.integracao.teste');
    expect(referenciasQuebradas()).toEqual([]);
    await ir(h, '/docs');
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca23_26_so_as_tres_chaves_mudaram_e_o_docs_de_nenhuma_mudou', () => {
    const texto = (c: string) => {
      const e = ENTRADAS[c] as unknown as { texto?: unknown; frases?: unknown[] };
      return [e.texto ? textoDe(e.texto as never) : '', ...(e.frases ?? []).map((f) => textoDe(f as never))].join(' | ');
    };
    // Textos de antes da spec 23 (main), das chaves que as três telas mostram e não mudaram
    const IGUAIS: Record<string, string> = {
      'usuarios.grade':
        'Nenhum esconde a função, ver mostra sem deixar alterar e editar libera as alterações. Funções de outro painel não aparecem aqui.',
      'usuarios.ativo':
        'Desativado, o usuário não entra mais e as sessões abertas dele caem no próximo clique. O cadastro e a auditoria ficam.',
      'usuarios.redefinir':
        'Gera uma senha provisória e encerra as sessões abertas do usuário. Você nunca vê a senha que ele escolheu.',
      'usuarios.senhaProvisoria':
        'Mostrada só agora: copie e entregue ao usuário. No primeiro acesso ele cria a própria senha, e esta deixa de valer.',
      'usuarios.funcao.numeros': 'A lista e o status dos números. Editar inclui conectar pelo QR, desconectar, renomear e excluir.',
      'usuarios.funcao.conversas':
        'As conversas, com as mensagens, a memória e o gasto. Editar inclui autorizar, mudar o destino e o limite, limpar e apagar.',
      'usuarios.funcao.agentes': 'Os agentes e as instruções deles. Editar inclui criar, alterar, duplicar, desativar e apagar.',
      'usuarios.funcao.servicos':
        'Os serviços externos que recebem mensagens. Quem só vê não recebe os valores dos cabeçalhos. Editar inclui criar, alterar, testar e apagar.',
      'usuarios.funcao.custos': 'O gasto com a IA por dia, conversa, agente e modelo. Só tem o nível ver.',
      'usuarios.funcao.atendimento_indicadores':
        'A visão geral: volume, tempos, transferências, quem está sem resposta e a saúde do sistema, com a exportação em CSV. Só tem o nível ver.',
      'usuarios.funcao.atendimento_sombra': 'O que a empresa responderia no modo sombra, com o resumo. Editar inclui avaliar as sugestões.',
      'usuarios.funcao.atendimento_config':
        'O modo, o horário, os limites e o grupo interno de cada número. Editar inclui salvar a configuração.',
      'usuarios.funcao.atendimento_bloqueios': 'Os contatos bloqueados em cada número. Editar inclui bloquear e desbloquear.',
      'usuarios.funcao.atendimento_envio':
        'Escrever ao cliente pelo número da conversa, como o colaborador faria no celular. Só tem o nível editar.',
      'usuarios.funcao.atendimento_exclusao':
        'Apagar tudo o que o painel guarda de um cliente num número, a pedido dele (LGPD). Só tem o nível editar.',
      'usuarios.funcao.atendimento_integracao':
        'A aba Integração da Documentação, para quem implementa o sistema da empresa: o contrato, a configuração e os últimos erros. Editar inclui testar a integração.',
      'usuarios.comoFunciona':
        ' | Cada usuário entra com o próprio login e vê só as funções que você liberar, uma a uma. | Só o administrador cadastra usuários, vê a auditoria e passa para o outro painel. | As mudanças valem no próximo clique do usuário, sem ele precisar entrar de novo.',
      'auditoria.comoFunciona':
        ' | Cada alteração feita no painel, por você ou por um usuário, vira uma linha aqui, mesmo quando o servidor recusa. | A linha diz quem, quando, a ação, o item alterado e o resultado. | O conteúdo enviado não é guardado: nem senhas, nem textos, nem telefones de contatos.',
      'docs.integracao.comoFunciona':
        ' | O atendimento chama o sistema da empresa a cada pedido de resposta, pelo contrato desta página. | A configuração é do servidor e só aparece aqui: o valor da credencial nunca é mostrado. | Os últimos erros mostram o que falhou em cada chamada, sem nenhum dado do cliente. | O teste manda uma mensagem fictícia em modo sombra: não chega a nenhum cliente.',
    };
    for (const [chave, valor] of Object.entries(IGUAIS)) expect(texto(chave), chave).toBe(valor);
    expect(texto('docs.integracao.teste')).toContain('modo sombra');
    expect(texto('docs.integracao.teste')).toContain('30 segundos');
    // As três da decisão 3
    expect(texto('usuarios.funcao.atendimento_conversas')).toBe(
      'As conversas dos clientes, com o histórico e os eventos. Editar inclui devolver à IA, passar ao colaborador e silenciar.',
    );
    expect(texto('usuarios.funcao.atendimento_fila')).toBe('Os clientes que aguardam um colaborador, com o tempo de espera. Só tem o nível ver.');
    expect(texto('usuarios.funcao.admins_whatsapp')).toBe(
      'Quem pode usar os comandos nos grupos do WhatsApp. Por enquanto só pela API, sem tela no painel.',
    );
    // O docs: só a do comoFunciona da Integração tem, e continua o mesmo; nenhuma das outras ganhou
    const docs = (c: string) => (ENTRADAS[c] as unknown as { docs?: unknown }).docs;
    expect(docs('docs.integracao.comoFunciona')).toEqual({ ATENDIMENTO: 'Integração técnica' });
    for (const c of TODAS.filter((x) => /^(usuarios|auditoria)\./.test(x) || x === 'docs.integracao.teste')) {
      expect(docs(c), c).toBeUndefined();
    }
  });
});
