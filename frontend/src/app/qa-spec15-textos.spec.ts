// QA da spec 15: nenhum texto que o usuário lê cita o fornecedor da conexão com o WhatsApp.
// Ataque: CA15.1 (catálogo TEXTOS inteiro, com as funções avaliadas; telas reais dos dois perfis
// dentro do Shell; topo em cada estado; Números com lista, vazia e cada erro; diálogos reais de
// Conectar novo, QR, Excluir e Desconectar e os erros de cada um; configuração do número do
// atendimento com erro ao buscar os grupos), varrendo texto (inclusive o oculto das dicas), title,
// aria-label, placeholder e alt atrás de /evolution|manager/i; os avisos (toasts) também.
// Cada código do mapa de numeros.service.ts mostra a mensagem nova, inclusive
// instancia_inexistente_na_evolution. API sempre simulada (HttpTestingController).
import { ApplicationRef, Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { HttpErrorResponse, HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from './core/auth.service';
import { Eu, FuncaoDoCatalogo, Numero, PerfilInstalacao, Status } from './core/api';
import { StatusService } from './core/status.service';
import { Avisos } from './shared/avisos';
import { TEXTOS } from './shared/ajuda/textos';
import { NumerosPage } from './numeros/numeros.page';
import { mensagemNumeros } from './numeros/numeros.service';
import { ContextoQr, INTERVALO_QR_MS, QrDialog } from './numeros/qr.dialog';
import { CONTEXTO_JANELA, JanelaRef } from './atendimento/dialogo/janela-modal';
// Importados estaticamente para os loadComponent das rotas resolverem rápido.
import { Shell } from './layout/shell';
import { AgenteEditorPage } from './agentes/agente-editor.page';
import { AgentesListaPage } from './agentes/agentes-lista.page';
import { ConversaPage } from './conversas/conversa.page';
import { ConversasListaPage } from './conversas/conversas-lista.page';
import { MemoriaPage } from './conversas/memoria/memoria.page';
import { MensagensTab } from './conversas/memoria/mensagens.tab';
import { ServicoEditorPage } from './servicos/servico-editor.page';
import { ServicosListaPage } from './servicos/servicos-lista.page';
import { CustosPage } from './custos/custos.page';
import { ConfigNumeroPage } from './test/harness-config-numero';
import { AtendimentoListaPage } from './atendimento/atendimento-lista.page';
import { AtendimentoConversaPage } from './atendimento/atendimento-conversa.page';
import { SombraPage } from './atendimento/sombra.page';
import { AguardandoPage } from './atendimento/aguardando.page';
import { DocsPage } from './docs/docs.page';
import { LoginPage } from './login/login.page';
import { SenhaPage } from './senha/senha.page';
import { UsuariosPage } from './usuarios/usuarios.page';
import { AuditoriaPage } from './auditoria/auditoria.page';

void [
  Shell,
  AgenteEditorPage,
  AgentesListaPage,
  ConversaPage,
  ConversasListaPage,
  MemoriaPage,
  MensagensTab,
  ServicoEditorPage,
  ServicosListaPage,
  CustosPage,
  ConfigNumeroPage,
  AtendimentoListaPage,
  AtendimentoConversaPage,
  SombraPage,
  AguardandoPage,
  DocsPage,
  LoginPage,
  SenhaPage,
  UsuariosPage,
  AuditoriaPage,
];

@Component({ template: '' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const FORNECEDOR = /evolution|manager/i;
const ATRIBUTOS = ['title', 'aria-label', 'aria-description', 'aria-placeholder', 'aria-valuetext', 'placeholder', 'alt'];

// As mensagens novas do mapa de numeros.service.ts (vocabulário da spec)
const MENSAGENS: Record<string, string> = {
  evolution_licenca: 'O serviço de conexão com o WhatsApp está sem licença ativa. Fale com o suporte.',
  evolution_indisponivel: 'O serviço de conexão com o WhatsApp não respondeu. Tente de novo em instantes.',
  instancia_inexistente_na_evolution:
    'Esta conexão não existe mais no serviço de WhatsApp. Exclua o número aqui ou crie a conexão de novo.',
};
const CODIGOS = Object.keys(MENSAGENS);

// O que cita o fornecedor no texto e nos atributos lidos pelo usuário (e pelo leitor de tela).
function vazamentos(raiz: Element = document.body): string[] {
  const ruins: string[] = [];
  const texto = (raiz.textContent ?? '').replace(/\s+/g, ' ');
  const re = new RegExp(FORNECEDOR.source, 'gi');
  for (const m of texto.matchAll(re)) {
    ruins.push(`texto: …${texto.slice(Math.max(0, m.index! - 50), m.index! + 50)}…`);
  }
  for (const el of [raiz, ...Array.from(raiz.querySelectorAll('*'))]) {
    for (const a of ATRIBUTOS) {
      const v = el.getAttribute(a);
      if (v && FORNECEDOR.test(v)) ruins.push(`<${el.tagName.toLowerCase()} ${a}="${v}">`);
    }
  }
  return ruins;
}

function avisosVazados(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => a.mensagem)
    .filter((m) => FORNECEDOR.test(m));
}

function semFornecedor(contexto: string, raiz: Element = document.body): void {
  expect(vazamentos(raiz), contexto).toEqual([]);
  expect(avisosVazados(), `${contexto} (avisos)`).toEqual([]);
}

describe('Spec 15: a varredura acha o fornecedor quando ele aparece', () => {
  it('texto (inclusive oculto), title, aria-label, placeholder e alt', () => {
    const raiz = document.createElement('div');
    raiz.innerHTML =
      '<p>ok</p><span hidden>via Evolution API</span><button title="Abrir o Manager">x</button>' +
      '<i aria-label="evolution"></i><input placeholder="EVOLUTION_INSTANCE"><img alt="QR da Evolution">';
    const achados = vazamentos(raiz);
    expect(achados.length).toBe(5); // 1 no texto + 4 atributos
    expect(vazamentos(document.createElement('div'))).toEqual([]);
  });
});

// ==========================================================================================
// CA15.1: o catálogo de ajuda inteiro (todas as chaves, todos os campos, funções avaliadas)

function textosDoValor(v: unknown, caminho: string, saida: [string, string][]): void {
  if (typeof v === 'string') saida.push([caminho, v]);
  else if (typeof v === 'function') saida.push([caminho, String((v as () => unknown)())]);
  else if (Array.isArray(v)) v.forEach((x, i) => textosDoValor(x, `${caminho}[${i}]`, saida));
  else if (v && typeof v === 'object') for (const [k, x] of Object.entries(v)) textosDoValor(x, `${caminho}.${k}`, saida);
}

describe('Spec 15: CA15.1 catálogo TEXTOS', () => {
  const todos: [string, string][] = [];
  textosDoValor(TEXTOS, 'TEXTOS', todos);

  it('a varredura vê o catálogo inteiro (todas as chaves, com texto)', () => {
    expect(Object.keys(TEXTOS).length).toBeGreaterThan(50);
    for (const chave of Object.keys(TEXTOS)) {
      expect(todos.some(([c]) => c.startsWith(`TEXTOS.${chave}.`)), chave).toBe(true);
    }
  });

  it('nenhum rótulo, texto, frase, título, tabela ou seção de docs cita Evolution ou Manager', () => {
    const ruins = todos.filter(([, t]) => FORNECEDOR.test(t)).map(([c, t]) => `${c}: ${t}`);
    expect(ruins).toEqual([]);
  });

  it('as dicas de conexão usam o vocabulário novo (WhatsApp/conexão)', () => {
    const t = Object.fromEntries(todos);
    expect(t['TEXTOS.topo.whatsapp.texto']).toContain('Conexão do número principal com o WhatsApp');
    expect(t['TEXTOS.numeros.conectarNovo.texto']).toContain('Cria a conexão');
    expect(t['TEXTOS.numeros.status.texto']).toContain('Conexão do celular com o WhatsApp');
    expect(t['TEXTOS.numeros.acoes.texto']).toContain('Excluir apaga a conexão');
  });
});

// ==========================================================================================
// Cada código do mapa de numeros.service.ts mostra a mensagem nova

describe('Spec 15: mapa de erros de numeros.service.ts', () => {
  const e502 = (corpo: unknown) => new HttpErrorResponse({ status: 502, error: corpo });

  for (const codigo of CODIGOS) {
    it(`${codigo}: mensagem nova, exata, sem o fornecedor`, () => {
      const m = mensagemNumeros(e502({ ok: false, erro: codigo }), 'padrão');
      expect(m).toBe(MENSAGENS[codigo]);
      expect(m).not.toMatch(FORNECEDOR);
    });
  }

  it('instancia_inexistente_na_evolution: o significado continua (exclua aqui ou crie de novo)', () => {
    const m = mensagemNumeros(e502({ ok: false, erro: 'instancia_inexistente_na_evolution' }), 'padrão');
    expect(m).toContain('não existe mais');
    expect(m).toContain('Exclua o número aqui');
  });

  it('código com o prefixo, mas desconhecido, cai no padrão (não mostra o código interno)', () => {
    for (const codigo of ['evolution_outro', 'EVOLUTION_LICENCA', 'evolution_licenca ', 'manager']) {
      const m = mensagemNumeros(e502({ ok: false, erro: codigo }), 'Padrão');
      expect(m, codigo).toContain('Padrão');
      expect(m, codigo).not.toMatch(FORNECEDOR);
    }
  });

  it('o mesmo código fora do 502 não é traduzido nem vaza', () => {
    const m = mensagemNumeros(new HttpErrorResponse({ status: 500, error: { erro: 'evolution_licenca' } }), 'Padrão');
    expect(m).not.toMatch(FORNECEDOR);
  });
});

// ==========================================================================================
// Harness das telas reais (rotas do app.routes dentro do Shell, API simulada)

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
function numero(id: number, extra: Partial<Numero> = {}): Numero {
  return {
    id,
    instancia: `num-${id}`,
    apelido: `Número ${id}`,
    telefone: null,
    status: 'conectado',
    status_em: AGORA,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
    ...extra,
  };
}
const NUMEROS: Numero[] = [
  numero(1, { instancia: 'teste', apelido: 'Principal', telefone: '5511999990000', principal: true, conversas: 3 }),
  numero(2, { instancia: 'vendas', apelido: 'Vendas', status: 'desconectado', status_em: null, ativo: false }),
  numero(3, { instancia: 'suporte', apelido: 'Suporte', status: 'conectando', conversas: 2 }),
  numero(4, { instancia: 'novo', apelido: 'Novo', status: 'desconhecido', status_em: null }),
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
  endpoint_configurado: true,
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
const FUNCOES: Record<PerfilInstalacao, FuncaoDoCatalogo[]> = {
  PESSOAL: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'conversas', rotulo: 'Conversas', niveis: ['ver', 'editar'] },
    { funcao: 'agentes', rotulo: 'Agentes', niveis: ['ver', 'editar'] },
    { funcao: 'servicos', rotulo: 'Serviços', niveis: ['ver', 'editar'] },
    { funcao: 'custos', rotulo: 'Custos', niveis: ['ver'] },
    { funcao: 'admins_whatsapp', rotulo: 'Admins do WhatsApp', niveis: ['ver', 'editar'] },
  ],
  ATENDIMENTO: [
    { funcao: 'numeros', rotulo: 'Números', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_conversas', rotulo: 'Conversas do atendimento', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_fila', rotulo: 'Aguardando atendente', niveis: ['ver'] },
    { funcao: 'atendimento_sombra', rotulo: 'Modo sombra', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_config', rotulo: 'Configuração do número', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_bloqueios', rotulo: 'Bloqueios', niveis: ['ver', 'editar'] },
    { funcao: 'atendimento_exclusao', rotulo: 'Exclusão de dados (LGPD)', niveis: ['editar'] },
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
const QR = { base64: 'data:image/png;base64,AAAAqrQa15', expira_em: '2026-10-17T10:00:40' };

let perfilAtual: PerfilInstalacao = 'PESSOAL';
let numerosAtuais: Numero[] = NUMEROS;
// Respostas trocadas por teste (erro de uma rota): devolve true se já respondeu
let sobrescrita: ((r: TestRequest) => boolean) | null = null;

function euMaster(): Eu {
  return {
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil: perfilAtual,
    permissoes: {},
    funcoes: FUNCOES[perfilAtual],
  };
}

function falhar(r: TestRequest, corpo: unknown, status: number): void {
  if (status === 0) r.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else r.flush(corpo as Qualquer, { status, statusText: 'x' });
}

function responder(r: TestRequest): void {
  if (sobrescrita?.(r)) return;
  const u = r.request.url;
  const m = r.request.method;
  const ok = (corpo: unknown) => r.flush(corpo as Qualquer);
  if (m === 'POST' && /^\/api\/numeros\/\d+\/reconectar$/.test(u)) return ok({ status: 'conectando', qr: QR });
  if (m === 'POST' && /^\/api\/numeros\/\d+\/desconectar$/.test(u)) return ok({ ok: true });
  if (m === 'DELETE' && /^\/api\/numeros\/\d+$/.test(u)) return ok({ ok: true });
  if (m !== 'GET') return ok({});
  if (u === '/api/eu') return ok(euMaster());
  if (u === '/api/usuarios') return ok([USUARIO]);
  if (u === '/api/auditoria') return ok({ itens: [LINHA_AUDITORIA], proximo: null });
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
  if (u === '/api/numeros') return ok(numerosAtuais);
  if (/^\/api\/numeros\/\d+\/status$/.test(u)) return ok({ status: 'conectado', telefone: null, status_em: AGORA });
  if (/^\/api\/numeros\/\d+\/qr$/.test(u)) return ok({ status: 'conectando', qr: QR });
  if (u === '/api/custos') return ok(CUSTOS);
  if (u === '/api/docs') return ok('# Guia\n\n## Seção\n\nTexto.\n');
  if (u === '/api/atendimento/conversas') return ok([CONVERSA_ATENDIMENTO]);
  if (u === '/api/atendimento/conversas/7') return ok(DETALHE);
  // Spec 38: o resumo de cada número (a lista de Números e a página do número)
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
  if (u === '/api/atendimento/numeros/1/config') return ok({ ...CONFIG });
  if (u === '/api/atendimento/numeros/1/grupos') return ok([{ jid: '120363000000000000@g.us', nome: 'Equipe' }]);
  if (u === '/api/atendimento/numeros/1/bloqueios') return ok([]);
  if (u === '/api/atendimento/aguardando') return ok(AGUARDANDO);
  if (u === '/api/atendimento/sugestoes') return ok([SUGESTAO]);
  if (u === '/api/atendimento/sugestoes/resumo') return ok(RESUMO_SOMBRA);
  r.flush({ detail: 'rota desconhecida no teste' }, { status: 404, statusText: 'x' });
}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

function status(perfil: PerfilInstalacao, estado = 'open'): Status {
  return {
    evolution: { estado: estado as Qualquer },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: AGORA,
    outro_painel: true,
    perfil,
  };
}

let http: HttpTestingController;
let falso: StatusFalso;

function configurar(perfil: PerfilInstalacao): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  perfilAtual = perfil;
  numerosAtuais = NUMEROS;
  sobrescrita = null;
  falso = new StatusFalso();
  falso.status.set(status(perfil));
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

function limparOverlay(): void {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  // Spec 21: os diálogos de Números (JanelaModal e Confirmacao) ficam no body
  document.querySelectorAll('app-janela-modal, app-dialogo-confirmacao').forEach((h) => h.remove());
}

// Spec 21: os diálogos de Números são <dialog> nativos e o jsdom não implementa showModal/close; os
// métodos são substituídos no protótipo e restaurados depois de cada teste.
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

afterEach(() => {
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete (HTMLDialogElement.prototype as unknown as Record<string, unknown>)['close'];
});

function botaoPorTexto(rotulo: string, raiz: ParentNode = document): HTMLButtonElement | undefined {
  return Array.from(raiz.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => (b.textContent ?? '').replace(/\s+/g, ' ').trim() === rotulo,
  );
}

function paginaNumeros(h: RouterTestingHarness): Qualquer {
  const de = h.fixture.debugElement.query(By.directive(NumerosPage));
  expect(de, 'NumerosPage na tela').not.toBeNull();
  return de.componentInstance;
}

function dialogo(): HTMLElement {
  const d = document.querySelector<HTMLElement>('[role="dialog"], [role="alertdialog"]');
  expect(d, 'diálogo aberto').not.toBeNull();
  return d!;
}

function digitar(sel: string, valor: string): void {
  const c = document.querySelector<HTMLInputElement>(sel)!;
  expect(c, sel).not.toBeNull();
  c.value = valor;
  c.dispatchEvent(new Event('input'));
  c.dispatchEvent(new Event('blur'));
}

afterEach(() => {
  localStorage.clear();
  sessionStorage.clear();
  sobrescrita = null;
  limparOverlay();
});

// ==========================================================================================
// CA15.1: todas as telas reais, nos dois perfis

const TELAS: Record<PerfilInstalacao, string[]> = {
  PESSOAL: [
    '/agentes',
    '/agentes/novo',
    '/agentes/1',
    '/conversas',
    '/conversas/7',
    '/conversas/7/memoria/mensagens',
    '/conversas/7/memoria/fatos',
    '/conversas/7/memoria/perfil',
    '/conversas/7/memoria/resumo',
    '/servicos',
    '/servicos/novo',
    '/servicos/1',
    '/numeros',
    '/custos',
    '/usuarios',
    '/auditoria',
    '/docs',
  ],
  ATENDIMENTO: [
    '/atendimento',
    '/atendimento/7',
    // Spec 38: a rota antiga /atendimento/numeros/1 redireciona; a página do número tem uma URL por aba
    '/numeros/1',
    '/numeros/1/conexao',
    '/numeros/1/quem-responde',
    '/numeros/1/limites',
    '/numeros/1/horario',
    '/numeros/1/equipe',
    '/numeros/1/contatos',
    '/atendimento/sombra',
    '/atendimento/aguardando',
    '/numeros',
    '/usuarios',
    '/auditoria',
    '/docs',
  ],
};

describe('Spec 15: CA15.1 telas renderizadas nos dois perfis', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as const) {
    it(`${perfil}: nenhuma tela cita o fornecedor em texto, title, aria-label, placeholder ou alt`, async () => {
      configurar(perfil);
      const h = await abrir(TELAS[perfil][0]);
      const vistas: string[] = [];
      for (const url of TELAS[perfil]) {
        await ir(h, url);
        vistas.push(TestBed.inject(Router).url);
        semFornecedor(`${perfil} ${url}`);
      }
      // Sanidade: as telas abriram de fato (nada redirecionou para outra)
      expect(vistas).toEqual(TELAS[perfil]);
    });

    it(`${perfil}: login, troca de senha e sem acesso`, async () => {
      configurar(perfil);
      localStorage.removeItem('assistente.token');
      localStorage.removeItem('assistente.expira_em');
      const h = await abrir('/login');
      semFornecedor(`${perfil} /login`);
      await ir(h, '/sem-acesso');
      semFornecedor(`${perfil} /sem-acesso`);
    });

    it(`${perfil}: topo em cada estado da conexão, com erro e carregando`, async () => {
      configurar(perfil);
      const h = await abrir('/docs');
      const header = () => document.querySelector('header')!;
      for (const estado of ['open', 'connecting', 'close', 'indisponivel', 'qrcode']) {
        falso.status.set(status(perfil, estado));
        await bombear(h, 2);
        semFornecedor(`${perfil} topo ${estado}`);
      }
      falso.status.set(status(perfil, 'indisponivel'));
      await bombear(h, 2);
      expect(header().textContent).toContain('WhatsApp: serviço de conexão indisponível');
      falso.erro.set(true);
      await bombear(h, 2);
      semFornecedor(`${perfil} topo erro`);
      falso.erro.set(false);
      falso.status.set(null);
      await bombear(h, 2);
      semFornecedor(`${perfil} topo carregando`);
    });
  }

  it('ATENDIMENTO: a linha de apoio de cada modo da configuração', async () => {
    configurar('ATENDIMENTO');
    const h = await abrir('/numeros/1/quem-responde');
    const select = document.querySelector<HTMLSelectElement>('#config-modo')!;
    expect(select).not.toBeNull();
    for (const modo of ['desligado', 'sombra', 'ia_primeiro', 'humano_primeiro', 'so_fora_do_horario']) {
      select.value = modo;
      select.dispatchEvent(new Event('change'));
      await bombear(h, 3);
      semFornecedor(`modo ${modo}`);
    }
  });
});

// ==========================================================================================
// CA15.1: Números (lista, vazia, erros) nos dois perfis

describe('Spec 15: CA15.1 Números e os estados de erro', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as const) {
    it(`${perfil}: lista com cada status, inativo e principal`, async () => {
      configurar(perfil);
      await abrir('/numeros');
      // Spec 38 (D10): "celular" virou "número"; no ATENDIMENTO a lista diz também se a IA responde
      expect(document.body.textContent).toContain(
        perfil === 'ATENDIMENTO' ? 'Cada número e se a IA está respondendo nele agora' : 'Os números conectados a esta instalação',
      );
      expect(document.querySelectorAll('tr[data-numero]').length).toBe(NUMEROS.length);
      semFornecedor(`${perfil} lista`);
    });

    it(`${perfil}: lista vazia`, async () => {
      configurar(perfil);
      numerosAtuais = [];
      await abrir('/numeros');
      expect(document.body.textContent).toContain('Nenhum número cadastrado');
      semFornecedor(`${perfil} vazia`);
    });

    for (const [nome, corpo, st] of [
      ...CODIGOS.map((c) => [`502 ${c}`, { ok: false, erro: c }, 502] as const),
      ['500 sem detail', 'boom', 500] as const,
      ['sem conexão', null, 0] as const,
    ]) {
      it(`${perfil}: carga da lista com ${nome}`, async () => {
        configurar(perfil);
        sobrescrita = (r) => {
          if (r.request.method === 'GET' && r.request.url === '/api/numeros') {
            falhar(r, corpo, st);
            return true;
          }
          return false;
        };
        await abrir('/numeros');
        const alerta = document.querySelector('[role="alert"]');
        expect(alerta, 'erro na tela').not.toBeNull();
        semFornecedor(`${perfil} ${nome}`);
      });
    }
  }
});

// ==========================================================================================
// CA15.1: diálogos reais (Conectar novo, QR, Excluir, Desconectar) e os erros de cada um

describe('Spec 15: CA15.1 diálogos de Números', () => {
  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as const) {
    it(`${perfil}: Conectar novo, aberto e com cada erro do envio`, async () => {
      configurar(perfil);
      const h = await abrir('/numeros');
      botaoPorTexto('Conectar novo')!.click();
      await bombear(h, 6);
      const d = dialogo();
      expect(d.textContent).toContain('Cria a conexão e mostra o QR');
      expect(d.textContent).toContain('Identificador da conexão');
      semFornecedor(`${perfil} novo número aberto`);
      digitar('#novo-numero-instancia', perfil === 'ATENDIMENTO' ? 'atend-joao' : 'joao');
      digitar('#novo-numero-apelido', 'João');
      await bombear(h, 2);
      semFornecedor(`${perfil} novo número preenchido`);

      const casos: [string, unknown, number, string][] = [
        [
          '409',
          { detail: 'Conexão já existe no assistente ou no serviço de WhatsApp' },
          409,
          'Já existe uma conexão com esse identificador, nesta instalação ou no serviço de WhatsApp. Escolha outro.',
        ],
        ...CODIGOS.map((c) => [`502 ${c}`, { ok: false, erro: c }, 502, MENSAGENS[c]] as [string, unknown, number, string]),
        ['422', { detail: 'instância inválida' }, 422, 'instância inválida'],
        ['500', 'boom', 500, 'Não foi possível criar o número'],
        ['rede', null, 0, ''],
      ];
      for (const [nome, corpo, st, esperado] of casos) {
        sobrescrita = (r) => {
          if (r.request.method === 'POST' && r.request.url === '/api/numeros/conectar-novo') {
            falhar(r, corpo, st);
            return true;
          }
          return false;
        };
        const form = dialogo().querySelector('form')!;
        form.dispatchEvent(new Event('submit'));
        await bombear(h, 4);
        const alerta = dialogo().querySelector('[role="alert"]');
        expect(alerta, nome).not.toBeNull();
        if (esperado) expect(alerta!.textContent, nome).toContain(esperado);
        semFornecedor(`${perfil} novo número ${nome}`);
      }
    });

    it(`${perfil}: QR aberto pelo Reconectar e Reconectar com cada erro (aviso)`, async () => {
      configurar(perfil);
      const h = await abrir('/numeros');
      const pagina = paginaNumeros(h);
      const n = NUMEROS[1];
      for (const c of CODIGOS) {
        sobrescrita = (r) => {
          if (r.request.method === 'POST' && r.request.url === `/api/numeros/${n.id}/reconectar`) {
            falhar(r, { ok: false, erro: c }, 502);
            return true;
          }
          return false;
        };
        pagina.acoes.reconectar(n, false); // Spec 38: as ações vão pelo AcoesNumero
        await bombear(h, 4);
        const avisos = TestBed.inject(Avisos).lista().map((a) => a.mensagem);
        expect(avisos.some((a) => a.includes(MENSAGENS[c])), `${c}: ${avisos.join(' | ')}`).toBe(true);
        semFornecedor(`${perfil} reconectar ${c}`);
      }
      sobrescrita = null;
      pagina.acoes.reconectar(n, false);
      await bombear(h, 6);
      const d = dialogo();
      expect(d.querySelector('img[data-qr]')).not.toBeNull();
      semFornecedor(`${perfil} QR aberto`);
    });

    it(`${perfil}: confirmação de Excluir e cada erro do DELETE (aviso)`, async () => {
      configurar(perfil);
      const h = await abrir('/numeros');
      const pagina = paginaNumeros(h);
      const n = NUMEROS[1];
      for (const c of CODIGOS) {
        pagina.acoes.excluir(n);
        await bombear(h, 4);
        const d = dialogo();
        expect(d.textContent).toContain(`A conexão ${n.instancia} é excluída do serviço de WhatsApp`);
        semFornecedor(`${perfil} confirmar excluir`);
        sobrescrita = (r) => {
          if (r.request.method === 'DELETE' && r.request.url === `/api/numeros/${n.id}`) {
            falhar(r, { ok: false, erro: c }, 502);
            return true;
          }
          return false;
        };
        botaoPorTexto('Excluir', d)!.click();
        await bombear(h, 6);
        const avisos = TestBed.inject(Avisos).lista().map((a) => a.mensagem);
        expect(avisos.some((a) => a.includes(MENSAGENS[c])), `${c}: ${avisos.join(' | ')}`).toBe(true);
        semFornecedor(`${perfil} excluir ${c}`);
        sobrescrita = null;
      }
    });

    it(`${perfil}: confirmação de Desconectar e cada erro (aviso)`, async () => {
      configurar(perfil);
      const h = await abrir('/numeros');
      const pagina = paginaNumeros(h);
      const n = NUMEROS[0];
      for (const c of CODIGOS) {
        pagina.acoes.desconectar(n);
        await bombear(h, 4);
        const d = dialogo();
        semFornecedor(`${perfil} confirmar desconectar`);
        sobrescrita = (r) => {
          if (r.request.method === 'POST' && r.request.url === `/api/numeros/${n.id}/desconectar`) {
            falhar(r, { ok: false, erro: c }, 502);
            return true;
          }
          return false;
        };
        botaoPorTexto('Desconectar', d)!.click();
        await bombear(h, 6);
        const avisos = TestBed.inject(Avisos).lista().map((a) => a.mensagem);
        expect(avisos.some((a) => a.includes(MENSAGENS[c])), `${c}: ${avisos.join(' | ')}`).toBe(true);
        semFornecedor(`${perfil} desconectar ${c}`);
        sobrescrita = null;
      }
    });
  }
});

// ==========================================================================================
// CA15.1: configuração do número do atendimento com erro ao buscar os grupos

describe('Spec 15: CA15.1 configuração do número (ATENDIMENTO), erro dos grupos', () => {
  const PADRAO_GRUPOS = 'Não foi possível buscar os grupos: o serviço de conexão com o WhatsApp não respondeu.';
  for (const [nome, corpo, st, esperado] of [
    [
      '502 evolution_licenca',
      { ok: false, erro: 'evolution_licenca' },
      502,
      'Não foi possível buscar os grupos: o serviço de conexão com o WhatsApp está sem licença ativa. Fale com o suporte.',
    ] as const,
    [
      '502 instancia_inexistente_na_evolution',
      { ok: false, erro: 'instancia_inexistente_na_evolution' },
      502,
      'Não foi possível buscar os grupos: esta conexão não existe mais no serviço de WhatsApp. ' +
        'Exclua o número aqui ou crie a conexão de novo.',
    ] as const,
    [
      '502 evolution_indisponivel',
      { ok: false, erro: 'evolution_indisponivel' },
      502,
      'Não foi possível buscar os grupos: o serviço de conexão com o WhatsApp não respondeu. Tente de novo em instantes.',
    ] as const,
    // Código desconhecido (ou sem código): o texto padrão, como antes
    ['502 código desconhecido', { ok: false, erro: 'evolution_outro' }, 502, `${PADRAO_GRUPOS} (HTTP 502)`] as const,
    ['502 sem código', { ok: false }, 502, `${PADRAO_GRUPOS} (HTTP 502)`] as const,
    ['500', 'boom', 500, `${PADRAO_GRUPOS} (HTTP 500)`] as const,
    ['409 do outro perfil', { detail: 'A conexão deste número é do outro perfil: esta instalação não a opera' }, 409, 'A conexão deste número'] as const,
    ['sem conexão', null, 0, 'Sem conexão com o servidor.'] as const,
  ]) {
    it(`Buscar grupos com ${nome}: mensagem na tela, sem o fornecedor`, async () => {
      configurar('ATENDIMENTO');
      const h = await abrir('/numeros/1/equipe');
      sobrescrita = (r) => {
        if (r.request.method === 'GET' && r.request.url === '/api/atendimento/numeros/1/grupos') {
          falhar(r, corpo, st);
          return true;
        }
        return false;
      };
      const b = document.querySelector<HTMLButtonElement>('#config-buscar-grupos');
      expect(b, 'botão Buscar grupos').not.toBeNull();
      b!.click();
      await bombear(h, 4);
      const erro = document.querySelector('#config-grupo-erro');
      expect(erro, 'erro dos grupos').not.toBeNull();
      expect((erro!.textContent ?? '').replace(/\s+/g, ' ').trim()).toContain(esperado);
      semFornecedor(`grupos ${nome}`);
    });
  }

  it('Buscar grupos com sucesso: lista sem o fornecedor', async () => {
    configurar('ATENDIMENTO');
    const h = await abrir('/numeros/1/equipe');
    document.querySelector<HTMLButtonElement>('#config-buscar-grupos')!.click();
    await bombear(h, 4);
    expect(document.body.textContent).toContain('grupo encontrado');
    semFornecedor('grupos ok');
  });
});

// ==========================================================================================
// CA15.1: modal do QR em cada fase e com cada erro (relógio falso para o polling)

describe('Spec 15: CA15.1 modal do QR (fases e erros)', () => {
  const NUM: Numero = numero(4, { instancia: 'atend-joao', apelido: 'João - Vendas', status: 'conectando' });
  let ref: { fechar: ReturnType<typeof vi.fn> };
  let httpQr: HttpTestingController;

  function criar(contexto: ContextoQr = { numero: NUM, qr: QR }): ComponentFixture<QrDialog> {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    ref = { fechar: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Vazio }]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: JanelaRef, useValue: ref },
        { provide: CONTEXTO_JANELA, useValue: contexto },
      ],
    });
    httpQr = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(QrDialog);
    f.detectChanges();
    return f;
  }

  function tique(f: ComponentFixture<unknown>): void {
    vi.advanceTimersByTime(INTERVALO_QR_MS);
    f.detectChanges();
  }

  function pedidoQr(): TestRequest {
    return httpQr.expectOne((r) => r.method === 'GET' && r.url === `/api/numeros/${NUM.id}/qr`);
  }

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('com QR, gerando, esgotado e conectado', () => {
    const f = criar();
    semFornecedor('qr com imagem', f.nativeElement);
    tique(f);
    pedidoQr().flush({ status: 'conectando', qr: null });
    f.detectChanges();
    semFornecedor('qr sem imagem nova', f.nativeElement);
    tique(f);
    pedidoQr().flush({ status: 'desconectado', qr: null });
    f.detectChanges();
    expect(f.nativeElement.querySelector('[data-esgotado]')).not.toBeNull();
    semFornecedor('qr esgotado', f.nativeElement);
    f.destroy();

    TestBed.resetTestingModule();
    const g = criar({ numero: NUM, qr: null });
    semFornecedor('qr gerando', g.nativeElement);
    tique(g);
    pedidoQr().flush({ status: 'conectado', qr: null });
    g.detectChanges();
    httpQr.expectOne(`/api/numeros/${NUM.id}/status`).flush({ status: 'conectado', telefone: '5511', status_em: null });
    g.detectChanges();
    semFornecedor('qr conectado', g.nativeElement);
    g.destroy();
  });

  for (const c of CODIGOS) {
    it(`polling com 502 ${c}: mensagem nova no modal`, () => {
      const f = criar();
      tique(f);
      pedidoQr().flush({ ok: false, erro: c }, { status: 502, statusText: 'Bad Gateway' });
      f.detectChanges();
      const alerta = (f.nativeElement as HTMLElement).querySelector('[role="alert"]');
      expect(alerta?.textContent ?? '').toContain(MENSAGENS[c]);
      semFornecedor(`qr polling ${c}`, f.nativeElement);
      f.destroy();
    });

    it(`Reconectar no esgotado com 502 ${c}: mensagem nova no modal`, () => {
      const f = criar();
      tique(f);
      pedidoQr().flush({ status: 'desconectado', qr: null });
      f.detectChanges();
      botaoPorTexto('Reconectar', f.nativeElement)!.click();
      httpQr
        .expectOne(`/api/numeros/${NUM.id}/reconectar`)
        .flush({ ok: false, erro: c }, { status: 502, statusText: 'Bad Gateway' });
      f.detectChanges();
      const alerta = (f.nativeElement as HTMLElement).querySelector('[role="alert"]');
      expect(alerta?.textContent ?? '').toContain(MENSAGENS[c]);
      semFornecedor(`qr reconectar ${c}`, f.nativeElement);
      f.destroy();
    });
  }
});
