// Spec 13, CA13.11: com 'ver', nenhuma tela mostra controles de edição (botões, salvar, menus ⋯ de
// ação, interruptores, campos editáveis), e a dica "Você pode ver, mas não alterar" aparece; com
// 'nenhum', a função some do menu e a rota redireciona. Rotas reais (app.routes), API simulada,
// usuário só de leitura posto direto no EuService. Um teste por tela, nos dois perfis.
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from './core/auth.service';
import { Eu, PerfilInstalacao, Permissoes, Status } from './core/api';
import { EuService } from './core/eu.service';
import { StatusService } from './core/status.service';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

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
const SERVICO = { id: 1, nome: 'Crm', webhook_url: 'https://crm.invalid/hook', headers: { 'X-Token': '••••••' }, ativo: true, criado_em: AGORA };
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
const PENDENTE = { ...CONVERSA, id: 8, jid: '5511977776666@s.whatsapp.net', apelido: null, tipo_jid: 'individual', autorizada: false };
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
  por_conversa: [],
  por_agente: [],
  por_modelo: [],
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
  modo: 'sombra',
  agente_id: null,
  limite_diario_usd: null,
  agrupamento_s: 8,
  carencia_s: 120,
  retorno_ia_min: 30,
  horario_json: '{"seg": [["08:00", "18:00"]]}',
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

let escritas: string[];
let pedidos: string[];
let desconhecidas: string[];

function responder(r: TestRequest): void {
  const u = r.request.url;
  const m = r.request.method;
  const ok = (corpo: unknown) => r.flush(corpo as Qualquer);
  pedidos.push(`${m} ${u}`);
  if (m !== 'GET') {
    escritas.push(`${m} ${u}`);
    return r.flush({ detail: 'sem permissão' }, { status: 403, statusText: 'Forbidden' });
  }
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
  if (u === '/api/conversas') return ok([CONVERSA, PENDENTE]);
  if (u === '/api/conversas/7') return ok(CONVERSA);
  if (u === '/api/conversas/8') return ok(PENDENTE);
  if (/^\/api\/conversas\/\d+\/mensagens$/.test(u)) return ok({ mensagens: [], proximo: null });
  if (/^\/api\/conversas\/\d+\/fatos$/.test(u))
    return ok([{ id: 1, jid: CONVERSA.jid, texto: 'Gosta de café', origem: 'auto', criado_em: AGORA }]);
  if (/^\/api\/conversas\/\d+\/perfil$/.test(u)) return ok({ conteudo_md: '# Perfil\n\nGosta de café.', atualizado_em: AGORA });
  if (/^\/api\/conversas\/\d+\/resumo$/.test(u)) return ok({ resumo: 'Conversaram sobre café.', atualizado_em: AGORA });
  if (/^\/api\/conversas\/\d+\/custos$/.test(u)) return ok({ hoje: 0, mes: 0, por_dia: [] });
  if (u === '/api/numeros') return ok(NUMEROS);
  if (/^\/api\/numeros\/\d+\/status$/.test(u)) return ok({ status: 'conectado', telefone: null, status_em: AGORA });
  if (u === '/api/custos') return ok(CUSTOS);
  if (u === '/api/docs') return ok('# Guia\n\n## Seção\n\nTexto.\n');
  if (u === '/api/atendimento/conversas') return ok([CONVERSA_ATENDIMENTO]);
  if (u === '/api/atendimento/conversas/7') return ok(DETALHE);
  if (u === '/api/atendimento/numeros/resumo')
    return ok([
      {
        numero_id: 1,
        modo: 'desligado',
        papel: 'atendimento',
        horario: 'sem_horario',
        grupo_configurado: false,
        aguardando: 0,
        sugestoes_sem_avaliacao: 0,
        ia_responde: false,
        motivo: 'desligado',
      },
    ]);
  if (u === '/api/atendimento/numeros/1/config') return ok(CONFIG);
  if (u === '/api/atendimento/numeros/1/grupos') return ok([{ jid: '120363000000000000@g.us', nome: 'Equipe' }]);
  if (u === '/api/atendimento/numeros/1/bloqueios')
    return ok([{ numero_id: 1, jid: '5511955554444@s.whatsapp.net', motivo: 'spam', criado_em: AGORA }]);
  if (u === '/api/atendimento/aguardando') return ok(AGUARDANDO);
  if (u === '/api/atendimento/sugestoes') return ok([SUGESTAO]);
  if (u === '/api/atendimento/sugestoes/resumo') return ok(RESUMO_SOMBRA);
  desconhecidas.push(`${m} ${u}`);
  r.flush({ detail: 'rota desconhecida no teste' }, { status: 404, statusText: 'x' });
}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;

function configurar(perfil: PerfilInstalacao, permissoes: Permissoes): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  escritas = [];
  pedidos = [];
  desconhecidas = [];
  const falso = new StatusFalso();
  falso.status.set({
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 1 },
    ultima_mensagem_em: AGORA,
    outro_painel: false,
    perfil,
  });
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
  const eu: Eu = {
    tipo: 'usuario',
    id: 4,
    login: 'leitor',
    nome: 'Leitor',
    trocar_senha: false,
    perfil,
    permissoes,
  };
  TestBed.inject(EuService).eu.set(eu);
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

afterEach(() => {
  localStorage.clear();
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
});

// ------------------------------------------------------------------------------------------
// O que conta como controle de edição

// Botões que só leem, navegam ou mostram ajuda: podem ficar com 'ver'.
const PERMITIDOS = [
  /^Tentar de novo$/i,
  /^Atualizar/i,
  /^Mostrar mais/i,
  /^Carregar mais/i,
  /^(Ver|Abrir)\b/i,
  /^Fechar$/i,
  /^Voltar/i,
  /^Filtrar$/i,
  /^Copiar/i,
  /^Mensagens$|^Fatos$|^Perfil$|^Resumo$/i,
  /^Ajuda:/i,
  /^(Mostrar|Esconder|Ocultar)\b/i,
  /^Como funciona/i,
  // Filtros e busca das listas
  /^(Todas|Todos|Autorizadas|Pendentes|IA|Atendente|Colaborador|Silenciada|Silenciadas|Buscar|Limpar busca)$/i,
  // Spec 21: os filtros "Mostrar só" do Modo sombra viraram chips (button com aria-pressed)
  /^(Sem avaliação|Com erro)$/i,
  // Spec 39: filtro "Aguardando" da lista, botão "Detalhes" (abre as abas) e seletor de período das Sugestões: só navegação
  /^(Aguardando|Detalhes|Tudo|Hoje|7 dias|30 dias|90 dias)$/i, // Spec 40, D8: período dos Custos (7, 30 ou 90 dias) só filtra a leitura
];

function visivel(el: Element): boolean {
  return !el.closest('[hidden]') && !el.closest('[aria-hidden="true"]');
}

function habilitado(el: Element): boolean {
  return !el.matches(':disabled') && el.getAttribute('aria-disabled') !== 'true' && el.getAttribute('data-disabled') === null;
}

function nomeDe(el: Element): string {
  return ((el.getAttribute('aria-label') ?? '') || (el.textContent ?? '')).replace(/\s+/g, ' ').trim();
}

// Botões, interruptores e itens de menu habilitados na tela (fora do topo, do menu lateral, das
// ajudas e das abas), menos os permitidos.
function controlesDeEdicao(): string[] {
  const raiz = document.querySelector('main') ?? document.body;
  const candidatos = [
    ...Array.from(raiz.querySelectorAll('button, [role=switch], [role=menuitem], [role=radio], [role=checkbox]')),
    ...Array.from(document.querySelectorAll('.cdk-overlay-container button, .cdk-overlay-container [role=menuitem]')),
  ];
  return candidatos
    .filter(visivel)
    .filter(habilitado)
    .filter((el) => !el.closest('app-ajuda, app-como-funciona, nav, [role=tablist]'))
    .filter((el) => el.getAttribute('role') !== 'tab')
    .map(nomeDe)
    .filter((nome) => !PERMITIDOS.some((p) => p.test(nome)))
    .filter((n, i, todos) => todos.indexOf(n) === i);
}

// Campos que dá para digitar ou escolher dentro de formulários da tela (a busca e os filtros da
// lista ficam fora de <form> ou são do tipo search).
function camposEditaveis(): string[] {
  const raiz = document.querySelector('main') ?? document.body;
  return Array.from(raiz.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>('input, textarea, select'))
    .filter(visivel)
    .filter((c) => !c.matches(':disabled') && !(c as HTMLInputElement).readOnly)
    .filter((c) => (c as HTMLInputElement).type !== 'search' && (c as HTMLInputElement).type !== 'hidden')
    .filter((c) => !!c.closest('form'))
    .map((c) => `${c.tagName.toLowerCase()}#${c.id || c.getAttribute('name') || '?'}`);
}

function temDicaSoLeitura(): boolean {
  return !!document.querySelector('app-ajuda[data-ajuda="acesso.soLeitura"]');
}

// ------------------------------------------------------------------------------------------
// Telas

const TUDO_VER_PESSOAL: Permissoes = {
  numeros: 'ver',
  conversas: 'ver',
  agentes: 'ver',
  servicos: 'ver',
  custos: 'ver',
  admins_whatsapp: 'ver',
};
const TUDO_VER_ATENDIMENTO: Permissoes = {
  numeros: 'ver',
  atendimento_conversas: 'ver',
  atendimento_fila: 'ver',
  atendimento_sombra: 'ver',
  atendimento_config: 'ver',
  atendimento_bloqueios: 'ver',
};

interface TelaSoLeitura {
  nome: string;
  perfil: PerfilInstalacao;
  url: string;
  // A tela tem algo editável para um editor: com 'ver' mostra a dica de só leitura
  dica: boolean;
}

const TELAS: TelaSoLeitura[] = [
  { nome: 'Agentes (lista)', perfil: 'PESSOAL', url: '/agentes', dica: false },
  { nome: 'Agentes (detalhe)', perfil: 'PESSOAL', url: '/agentes/1', dica: true },
  { nome: 'Conversas (lista, com pendente)', perfil: 'PESSOAL', url: '/conversas', dica: false },
  { nome: 'Conversas (detalhe)', perfil: 'PESSOAL', url: '/conversas/7', dica: true },
  { nome: 'Conversas (pendente)', perfil: 'PESSOAL', url: '/conversas/8', dica: true },
  { nome: 'Memória: mensagens', perfil: 'PESSOAL', url: '/conversas/7/memoria/mensagens', dica: false },
  { nome: 'Memória: fatos', perfil: 'PESSOAL', url: '/conversas/7/memoria/fatos', dica: true },
  { nome: 'Memória: perfil', perfil: 'PESSOAL', url: '/conversas/7/memoria/perfil', dica: true },
  { nome: 'Memória: resumo', perfil: 'PESSOAL', url: '/conversas/7/memoria/resumo', dica: true },
  { nome: 'Serviços (lista)', perfil: 'PESSOAL', url: '/servicos', dica: false },
  { nome: 'Serviços (detalhe)', perfil: 'PESSOAL', url: '/servicos/1', dica: true },
  { nome: 'Números (PESSOAL)', perfil: 'PESSOAL', url: '/numeros', dica: true },
  { nome: 'Custos', perfil: 'PESSOAL', url: '/custos', dica: false },
  { nome: 'Atendimento (lista)', perfil: 'ATENDIMENTO', url: '/atendimento', dica: false },
  { nome: 'Atendimento (conversa)', perfil: 'ATENDIMENTO', url: '/atendimento/7', dica: true },
  // Spec 38: a configuração do número virou uma página com uma aba por assunto
  { nome: 'Atendimento (número: Resumo)', perfil: 'ATENDIMENTO', url: '/numeros/1', dica: false },
  { nome: 'Atendimento (número: Conexão)', perfil: 'ATENDIMENTO', url: '/numeros/1/conexao', dica: true },
  { nome: 'Atendimento (número: Quem responde)', perfil: 'ATENDIMENTO', url: '/numeros/1/quem-responde', dica: true },
  { nome: 'Atendimento (número: Limites e passagem)', perfil: 'ATENDIMENTO', url: '/numeros/1/limites', dica: true },
  { nome: 'Atendimento (número: Horário)', perfil: 'ATENDIMENTO', url: '/numeros/1/horario', dica: true },
  { nome: 'Atendimento (número: Equipe)', perfil: 'ATENDIMENTO', url: '/numeros/1/equipe', dica: true },
  { nome: 'Atendimento (número: Contatos)', perfil: 'ATENDIMENTO', url: '/numeros/1/contatos', dica: false },
  { nome: 'Modo sombra', perfil: 'ATENDIMENTO', url: '/atendimento/sombra', dica: true },
  { nome: 'Aguardando atendente', perfil: 'ATENDIMENTO', url: '/atendimento/aguardando', dica: false },
  { nome: 'Números (ATENDIMENTO)', perfil: 'ATENDIMENTO', url: '/numeros', dica: true },
];

describe('Spec 13: CA13.11 telas com ver não mostram controles de edição', () => {
  for (const t of TELAS) {
    it(`CA13.11 ${t.nome}`, async () => {
      configurar(t.perfil, t.perfil === 'PESSOAL' ? TUDO_VER_PESSOAL : TUDO_VER_ATENDIMENTO);
      await abrir(t.url);
      expect(TestBed.inject(Router).url).toBe(t.url);
      expect(controlesDeEdicao(), 'botões de edição habilitados').toEqual([]);
      expect(camposEditaveis(), 'campos editáveis em formulário').toEqual([]);
      if (t.dica) expect(temDicaSoLeitura(), 'dica "Você pode ver, mas não alterar"').toBe(true);
      // Nada foi gravado só por abrir a tela
      expect(escritas).toEqual([]);
    });
  }

  // Contraprova: com editar, as mesmas telas têm controles de edição (o detector enxerga) e
  // não mostram a dica de só leitura
  for (const t of TELAS.filter((x) => x.dica)) {
    it(`contraprova: ${t.nome} com editar tem controles de edição e nenhuma dica de só leitura`, async () => {
      const editar = Object.fromEntries(
        Object.keys(t.perfil === 'PESSOAL' ? TUDO_VER_PESSOAL : TUDO_VER_ATENDIMENTO).map((f) => [f, 'editar']),
      ) as Permissoes;
      configurar(t.perfil, { ...editar, ...(t.perfil === 'ATENDIMENTO' ? { atendimento_exclusao: 'editar' } : {}) });
      await abrir(t.url);
      expect([...controlesDeEdicao(), ...camposEditaveis()].length).toBeGreaterThan(0);
      expect(temDicaSoLeitura()).toBe(false);
    });
  }

  it('CA13.11 a dica de só leitura tem o texto da spec', async () => {
    configurar('ATENDIMENTO', TUDO_VER_ATENDIMENTO);
    await abrir('/numeros/1/quem-responde');
    const dica = document.querySelector('app-ajuda[data-ajuda="acesso.soLeitura"]');
    expect(dica).not.toBeNull();
    expect(document.body.textContent).toContain('Você pode ver, mas não alterar. Fale com o administrador.');
  });

  it('ver em atendimento_config: a configuração do número abre sem o botão Salvar', async () => {
    configurar('ATENDIMENTO', { atendimento_config: 'ver', atendimento_conversas: 'ver' });
    await abrir('/atendimento/numeros/1');
    const nomes = Array.from(document.querySelectorAll('button')).map(nomeDe);
    expect(nomes.filter((n) => /salvar/i.test(n))).toEqual([]);
    const form = document.querySelector('main form');
    // Enviar o formulário à força (Enter num campo) também não grava
    form?.dispatchEvent(new Event('submit', { cancelable: true }));
    await new Promise((r) => setTimeout(r, 0));
    servir();
    expect(escritas).toEqual([]);
  });

  it('editar em atendimento_config e ver no resto: o Salvar volta (o critério não esconde demais)', async () => {
    configurar('ATENDIMENTO', { ...TUDO_VER_ATENDIMENTO, atendimento_config: 'editar' });
    await abrir('/atendimento/numeros/1');
    const nomes = Array.from(document.querySelectorAll('main button')).map(nomeDe);
    expect(nomes.some((n) => /salvar/i.test(n))).toBe(true);
  });
});

// ------------------------------------------------------------------------------------------
describe('Spec 13: CA13.11 função nenhum some do menu e a rota redireciona', () => {
  function itensDoMenu(): string[] {
    return Array.from(document.querySelectorAll('nav a'))
      .map((a) => (a.textContent ?? '').replace(/\s+/g, ' ').trim())
      .filter(Boolean);
  }

  it('PESSOAL só com conversas: o menu não tem Agentes, Serviços, Números nem Custos', async () => {
    configurar('PESSOAL', { conversas: 'ver' });
    await abrir('/conversas');
    const menu = itensDoMenu().join(' | ');
    for (const fora of ['Agentes', 'Serviços', 'Números', 'Custos', 'Usuários', 'Auditoria']) {
      expect(menu).not.toContain(fora);
    }
    expect(menu).toContain('Conversas');
  });

  const REDIRECIONA: { perfil: PerfilInstalacao; permissoes: Permissoes; url: string; destino: string }[] = [
    { perfil: 'PESSOAL', permissoes: { conversas: 'ver' }, url: '/agentes', destino: '/conversas' },
    { perfil: 'PESSOAL', permissoes: { conversas: 'ver' }, url: '/agentes/1', destino: '/conversas' },
    { perfil: 'PESSOAL', permissoes: { agentes: 'ver' }, url: '/agentes/novo', destino: '/agentes' },
    { perfil: 'PESSOAL', permissoes: { servicos: 'ver' }, url: '/servicos/novo', destino: '/servicos' },
    { perfil: 'PESSOAL', permissoes: { custos: 'ver' }, url: '/conversas/7/memoria/fatos', destino: '/custos' },
    { perfil: 'PESSOAL', permissoes: { numeros: 'editar' }, url: '/usuarios', destino: '/numeros' },
    { perfil: 'PESSOAL', permissoes: { numeros: 'editar' }, url: '/auditoria', destino: '/numeros' },
    { perfil: 'ATENDIMENTO', permissoes: { numeros: 'ver' }, url: '/atendimento', destino: '/numeros' },
    { perfil: 'ATENDIMENTO', permissoes: { atendimento_fila: 'ver' }, url: '/atendimento/sombra', destino: '/atendimento/aguardando' },
    { perfil: 'ATENDIMENTO', permissoes: { atendimento_conversas: 'ver' }, url: '/atendimento/numeros/1', destino: '/atendimento' },
    { perfil: 'ATENDIMENTO', permissoes: {}, url: '/numeros', destino: '/sem-acesso' },
    { perfil: 'PESSOAL', permissoes: {}, url: '/agentes', destino: '/sem-acesso' },
    { perfil: 'PESSOAL', permissoes: {}, url: '/', destino: '/sem-acesso' },
    // Função de outro perfil que viesse no /api/eu não abre nada
    { perfil: 'ATENDIMENTO', permissoes: { agentes: 'editar' } as Permissoes, url: '/atendimento', destino: '/sem-acesso' },
  ];
  for (const caso of REDIRECIONA) {
    it(`${caso.perfil} ${JSON.stringify(caso.permissoes)}: ${caso.url} vai para ${caso.destino}`, async () => {
      configurar(caso.perfil, caso.permissoes);
      await abrir(caso.url);
      expect(TestBed.inject(Router).url).toBe(caso.destino);
      expect(escritas).toEqual([]);
    });
  }

  it('usuário sem função vê "Sem acesso" com o botão Sair, e Sair limpa a sessão', async () => {
    configurar('ATENDIMENTO', {});
    const h = await abrir('/');
    expect(TestBed.inject(Router).url).toBe('/sem-acesso');
    expect(document.body.textContent).toContain('Sem acesso');
    const sair = Array.from(document.querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Sair');
    expect(sair).toBeDefined();
    sair!.click();
    // Spec X: a saída e a ida ao login levam mais voltas do servidor falso que antes (o login sempre com usuário)
    await bombear(h, 12);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login');
  });

  it('a fila só é consultada com atendimento_fila (sem ela, o contador nem pede a API)', async () => {
    configurar('ATENDIMENTO', { atendimento_conversas: 'ver' });
    const h = await abrir('/atendimento');
    await bombear(h, 4);
    expect(pedidos.filter((p) => p.includes('/api/atendimento/aguardando'))).toEqual([]);
  });
});

// ------------------------------------------------------------------------------------------
// Volta 1: GET /api/agentes/{id}/conversas passou para conversas:ver. O editor do agente só pede
// a lista de conversas com a função Conversas.
describe('Spec 13 volta 1: editor do agente e as conversas', () => {
  const CASOS: { nome: string; permissoes: Permissoes | 'master'; pede: boolean }[] = [
    { nome: 'agentes ver, sem conversas', permissoes: { agentes: 'ver' }, pede: false },
    { nome: 'agentes editar, sem conversas', permissoes: { agentes: 'editar' }, pede: false },
    { nome: 'agentes ver e conversas ver', permissoes: { agentes: 'ver', conversas: 'ver' }, pede: true },
    { nome: 'administrador', permissoes: 'master', pede: true },
  ];
  for (const caso of CASOS) {
    it(`${caso.nome}: ${caso.pede ? 'pede' : 'não pede'} GET /api/agentes/1/conversas`, async () => {
      configurar('PESSOAL', caso.permissoes === 'master' ? {} : caso.permissoes);
      if (caso.permissoes === 'master') TestBed.inject(EuService).definirMaster();
      await abrir('/agentes/1');
      expect(TestBed.inject(Router).url).toBe('/agentes/1');
      expect(pedidos.includes('GET /api/agentes/1/conversas')).toBe(caso.pede);
      // Sem a função, nenhum link para /conversas na tela do agente
      if (!caso.pede) expect(document.querySelector('main a[href^="/conversas"]')).toBeNull();
    });
  }
});
