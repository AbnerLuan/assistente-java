// Spec 10: menu do painel por perfil (layout/shell.ts), com o StatusService e o AguardandoService
// reais e o /api/status respondido pelo HttpTestingController. Ataque: menu exato e na ordem nos
// dois perfis (CA10.1, CA10.2); só os comuns antes do status, com o status em erro e com perfil
// ausente, null ou desconhecido (CA10.5); status chegando depois do primeiro desenho sem nenhum item
// aparecer e sumir; troca de perfil na mesma aba (logout e login em outra instalação); o contador
// de "Aguardando" e o seletor da spec 09 continuam funcionando.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService, NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Status } from '../core/api';
import { StatusService, perfilDoStatus } from '../core/status.service';
import { Shell } from './shell';
import { abrirSistema } from '../test/spec40';

@Component({ template: '' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const URL_AGUARDANDO = '/api/atendimento/aguardando';

const COMUNS = ['Conversas', 'Números', 'Documentação'];
const HREF_COMUNS = ['/conversas', '/numeros', '/docs'];
// Spec 14: "Visão geral" é o primeiro item do atendimento (sessão de administrador pode tudo)
// Spec 18: "Aguardando atendente" virou "Esperando a equipe" e "Modo sombra" entra logo depois
// Spec 29: no ATENDIMENTO, o item /conversas se chama "Conversas (técnico)"
const COMUNS_NO_ATENDIMENTO = ['Conversas (técnico)', 'Números', 'Documentação'];
// Spec 26: "Envio em massa" entra logo depois de Sugestões da IA; Spec O1: saiu do menu; Spec O5: voltou (função liberada por cliente)
// Spec 38 (D2): Números vem logo depois da Visão geral; Logs, Usuários e Auditoria vão para o grupo Administração
const MENU_ATENDIMENTO_PRINCIPAL = [
  'Visão geral',
  'Números',
  'Atendimento',
  'Esperando a equipe',
  'Sugestões da IA',
  'Envio em massa',
  'Conversas (técnico)',
  'Documentação',
];
// Estas sessões não são do dono nem têm a função logs: sem o grupo Administração (CA38.4 cobre o grupo)
const MENU_ATENDIMENTO = MENU_ATENDIMENTO_PRINCIPAL;
// Spec O, O6 (D8): o administrador (a equipe) não vê mais o que tem aba na ficha; ficam Conversas (técnico) e a Documentação
const MENU_ATENDIMENTO_DO_ADMINISTRADOR = ['Conversas (técnico)', 'Documentação'];
const HREF_ATENDIMENTO = [
  '/atendimento/indicadores',
  '/numeros',
  '/atendimento',
  '/atendimento/aguardando',
  '/atendimento/sombra',
  '/atendimento/envios',
  '/conversas',
  '/docs',
];
const MENU_PESSOAL = ['Conversas', 'Agentes', 'Serviços', 'Números', 'Custos', 'Documentação'];
const HREF_PESSOAL = ['/conversas', '/agentes', '/servicos', '/numeros', '/custos', '/docs'];

function status(perfil: unknown, extra: Record<string, unknown> = {}): Record<string, unknown> {
  const s: Record<string, unknown> = {
    evolution: { estado: 'open' },
    conversas: { total: 3, autorizadas: 2, pendentes: 1 },
    ultima_mensagem_em: null,
    ...extra,
  };
  if (perfil !== undefined) s['perfil'] = perfil;
  return s;
}

let http: HttpTestingController;
let navegar: ReturnType<typeof vi.fn>;

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  navegar = vi.fn();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: NAVEGAR_PARA_FORA, useValue: navegar },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function bombear(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(): Promise<ComponentFixture<Shell>> {
  const f = TestBed.createComponent(Shell);
  await bombear(f);
  return f;
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function itens(f: ComponentFixture<unknown>): string[] {
  abrirSistema(f);
  // Spec 38 (D1): rótulo inteiro (o curto fica ao lado, escondido por CSS), mais o contador se houver
  return Array.from(el(f).querySelectorAll('aside nav a')).map((a) => {
    const longo = (a.querySelector('.shell__rotulo--longo')?.textContent ?? '').replace(/\s+/g, ' ').trim();
    const contador = (a.querySelector('[data-contador]')?.textContent ?? '').replace(/\s+/g, ' ').trim();
    return contador ? `${longo} ${contador}` : longo;
  });
}

// Rótulo sem o contador (o link do Aguardando pode ter o número no fim).
function rotulos(f: ComponentFixture<unknown>): string[] {
  abrirSistema(f);
  return Array.from(el(f).querySelectorAll('aside nav a')).map((a) =>
    (a.querySelector('.shell__rotulo--longo')?.textContent ?? '').replace(/\s+/g, ' ').trim(),
  );
}

function hrefs(f: ComponentFixture<unknown>): (string | null)[] {
  abrirSistema(f);
  return Array.from(el(f).querySelectorAll('aside nav a')).map((a) => a.getAttribute('href'));
}

function responderStatus(corpo: unknown): void {
  const reqs = http.match('/api/status').filter((r) => !r.cancelled);
  expect(reqs.length, 'pedido do /api/status').toBeGreaterThan(0);
  for (const r of reqs) r.flush(corpo as Qualquer);
}

function falharStatus(codigo: number): void {
  const reqs = http.match('/api/status').filter((r) => !r.cancelled);
  expect(reqs.length, 'pedido do /api/status').toBeGreaterThan(0);
  for (const r of reqs) {
    if (codigo === 0) r.error(new ProgressEvent('error'), { status: 0, statusText: '' });
    else r.flush('x', { status: codigo, statusText: 'x' });
  }
}

function contador(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector('[data-contador="aguardando"]');
}

afterEach(() => localStorage.clear());

// -------------------------------------------------------------------------------------------
describe('Spec 10: perfilDoStatus', () => {
  it('só os dois valores do contrato; o resto vira null', () => {
    expect(perfilDoStatus(status('PESSOAL') as Qualquer)).toBe('PESSOAL');
    expect(perfilDoStatus(status('ATENDIMENTO') as Qualquer)).toBe('ATENDIMENTO');
    for (const v of [undefined, null, '', 'atendimento', 'pessoal', ' ATENDIMENTO', 'EMPRESA', 1, {}, [], true]) {
      expect(perfilDoStatus(status(v) as Qualquer), String(v)).toBeNull();
    }
    expect(perfilDoStatus(null)).toBeNull();
    expect(perfilDoStatus(undefined)).toBeNull();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: menu por perfil', () => {
  beforeEach(() => configurar());

  it('CA10.1 ATENDIMENTO: exatamente Visão geral, Atendimento, Esperando a equipe, Modo sombra, Envio em massa, Conversas, Números e Documentação, nessa ordem', async () => {
    const f = await abrir();
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_ATENDIMENTO);
    expect(hrefs(f)).toEqual(HREF_ATENDIMENTO);
    for (const fora of ['Agentes', 'Serviços', 'Custos']) {
      expect(el(f).querySelector('aside nav')!.textContent, fora).not.toContain(fora);
    }
    expect(el(f).querySelector('aside nav a[href="/agentes"], aside nav a[href="/servicos"], aside nav a[href="/custos"]')).toBeNull();
    f.destroy();
  });

  it('CA10.2 PESSOAL: o menu de hoje (seis itens na ordem), sem os itens do atendimento', async () => {
    const f = await abrir();
    responderStatus(status('PESSOAL'));
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_PESSOAL);
    expect(hrefs(f)).toEqual(HREF_PESSOAL);
    expect(el(f).querySelector('aside nav a[href^="/atendimento"]')).toBeNull();
    // No PESSOAL a fila do atendimento nunca é consultada
    await bombear(f, 3);
    http.expectNone(URL_AGUARDANDO);
    f.destroy();
  });

  it('CA10.5 antes da resposta do status: só os comuns, e o topo diz que está consultando', async () => {
    const f = await abrir();
    expect(rotulos(f)).toEqual(COMUNS);
    expect(hrefs(f)).toEqual(HREF_COMUNS);
    expect(el(f).querySelector('header')!.textContent).toContain('Consultando status');
    f.destroy();
  });

  for (const codigo of [500, 0, 503] as const) {
    it(`CA10.5 status em erro (${codigo}): só os comuns, e o erro aparece no topo`, async () => {
      const f = await abrir();
      falharStatus(codigo);
      await bombear(f);
      expect(rotulos(f)).toEqual(COMUNS);
      expect(hrefs(f)).toEqual(HREF_COMUNS);
      expect(el(f).querySelector('header [data-estado="erro"]')?.textContent).toContain('Status indisponível');
      http.expectNone(URL_AGUARDANDO);
      f.destroy();
    });
  }

  it('CA10.5 status que não é JSON (200 com HTML de proxy): erro e só os comuns', async () => {
    const f = await abrir();
    const r = http.expectOne('/api/status');
    r.error(new ProgressEvent('error'), { status: 200, statusText: 'OK' });
    await bombear(f);
    expect(rotulos(f)).toEqual(COMUNS);
    f.destroy();
  });

  for (const [nome, corpo] of [
    ['null', null],
    ['string vazia', ''],
    ['0', 0],
    ['false', false],
    ['string', 'ok'],
    ['lista vazia', []],
    ['lista com um status dentro', [status('ATENDIMENTO')]],
  ] as const) {
    it(`status 200 com corpo ${nome}: conta como erro, o topo mostra o erro e o menu fica nos comuns`, async () => {
      const f = await abrir();
      responderStatus(corpo);
      await bombear(f);
      expect(el(f).querySelector('header [data-estado="erro"]')?.textContent).toContain('Status indisponível');
      expect(el(f).querySelector('header')!.textContent).not.toContain('Consultando status');
      expect(rotulos(f)).toEqual(COMUNS);
      http.expectNone(URL_AGUARDANDO);
      f.destroy();
    });
  }

  for (const [nome, corpo] of [
    ['ausente', status(undefined)],
    ['null', status(null)],
    ['desconhecido', status('EMPRESA')],
    ['minúsculo', status('atendimento')],
    ['com espaço', status(' ATENDIMENTO ')],
    ['número', status(1)],
    ['objeto', status({ perfil: 'ATENDIMENTO' })],
    ['HTML', status('<img src=x onerror=alert(1)>')],
  ] as const) {
    it(`perfil ${nome}: vale o conjunto comum e o resto do topo continua funcionando`, async () => {
      const f = await abrir();
      responderStatus(corpo);
      await bombear(f);
      expect(rotulos(f)).toEqual(COMUNS);
      expect(hrefs(f)).toEqual(HREF_COMUNS);
      const topo = el(f).querySelector('header')!.textContent!;
      expect(topo).toContain('WhatsApp conectado');
      expect(topo).toContain('2 autorizadas');
      expect(el(f).querySelector('img')).toBeNull();
      http.expectNone(URL_AGUARDANDO);
      f.destroy();
    });
  }
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: status chegando depois do primeiro desenho', () => {
  beforeEach(() => configurar());

  for (const [perfil, esperado, hrefsEsperados] of [
    ['ATENDIMENTO', MENU_ATENDIMENTO, HREF_ATENDIMENTO],
    ['PESSOAL', MENU_PESSOAL, HREF_PESSOAL],
  ] as const) {
    it(`${perfil}: os comuns ficam, os novos só entram, e nenhum item aparece e some`, async () => {
      const f = TestBed.createComponent(Shell);
      // Todo <a> que entrar no menu em qualquer momento
      // Spec 29: no ATENDIMENTO o rótulo de /conversas muda quando o perfil chega ("Conversas
      // (técnico)"), então "nada aparece e some" vale para os itens (o href), não para o texto
      const vistos = new Set<string>();
      const anotar = () => hrefs(f).forEach((r) => vistos.add(r ?? ''));
      f.detectChanges();
      anotar();
      const nav = el(f).querySelector('aside nav')!;
      const obs = new MutationObserver(anotar);
      obs.observe(nav, { childList: true, subtree: true, characterData: true });

      const fotos: (string | null)[][] = [hrefs(f)];
      expect(rotulos(f)).toEqual(COMUNS);
      for (let i = 0; i < 3; i++) {
        await bombear(f, 1);
        fotos.push(hrefs(f));
      }
      // Pendente: só os comuns em todas as fotos
      for (const foto of fotos) expect(foto).toEqual(HREF_COMUNS);

      responderStatus(status(perfil));
      for (let i = 0; i < 3; i++) {
        await bombear(f, 1);
        fotos.push(hrefs(f));
      }
      anotar();
      obs.disconnect();
      expect(rotulos(f)).toEqual([...esperado]);
      expect(hrefs(f)).toEqual([...hrefsEsperados]);
      // Cada foto contém a anterior (nada some)
      for (let i = 1; i < fotos.length; i++) {
        for (const item of fotos[i - 1]) expect(fotos[i], `foto ${i}`).toContain(item);
      }
      // Nada que apareceu em algum momento ficou fora do menu final
      for (const v of vistos) expect([...hrefsEsperados] as string[], v).toContain(v);
      f.destroy();
    });
  }

  it('erro primeiro e ATENDIMENTO na consulta seguinte: o menu passa ao do atendimento sem tirar os comuns', async () => {
    const f = await abrir();
    falharStatus(500);
    await bombear(f);
    expect(rotulos(f)).toEqual(COMUNS);
    TestBed.inject(StatusService).atualizar();
    await bombear(f);
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_ATENDIMENTO);
    expect(el(f).querySelector('header [data-estado="erro"]')).toBeNull();
    f.destroy();
  });

  it('nova consulta com o mesmo perfil não redesenha o menu (os mesmos nós <a>)', async () => {
    const f = await abrir();
    responderStatus(status('PESSOAL'));
    await bombear(f);
    const antes = Array.from(el(f).querySelectorAll('aside nav a'));
    TestBed.inject(StatusService).atualizar();
    await bombear(f);
    responderStatus(status('PESSOAL', { conversas: { total: 9, autorizadas: 9, pendentes: 0 } }));
    await bombear(f);
    const depois = Array.from(el(f).querySelectorAll('aside nav a'));
    expect(depois.length).toBe(antes.length);
    depois.forEach((a, i) => expect(a).toBe(antes[i]));
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: troca de perfil na mesma aba', () => {
  beforeEach(() => configurar());

  it('ATENDIMENTO, logout, login numa instalação PESSOAL: comuns enquanto carrega, depois o PESSOAL', async () => {
    const f = await abrir();
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    http.expectOne(URL_AGUARDANDO).flush([{ conversa_id: 1 }, { conversa_id: 2 }]);
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_ATENDIMENTO);
    expect(contador(f)?.textContent?.trim()).toBe('2');

    const auth = TestBed.inject(AuthService);
    auth.sair();
    await bombear(f);
    // Sem sessão: só os comuns, sem contador, e a fila para de ser consultada
    expect(rotulos(f)).toEqual(COMUNS);
    expect(contador(f)).toBeNull();
    http.expectNone(URL_AGUARDANDO);
    http.expectNone('/api/status');

    auth.login('senha').subscribe();
    http.expectOne('/api/auth/login').flush({
      token: 'tok2',
      expira_em: new Date(Date.now() + 3_600_000).toISOString(),
    });
    await bombear(f);
    // Status novo pendente: nada do ATENDIMENTO antigo pode voltar
    expect(rotulos(f)).toEqual(COMUNS);
    const novo = http.expectOne('/api/status');
    expect(novo.request.headers.get('Authorization')).toBe('Bearer tok2');
    novo.flush(status('PESSOAL'));
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_PESSOAL);
    expect(contador(f)).toBeNull();
    http.expectNone(URL_AGUARDANDO);
    f.destroy();
  });

  it('PESSOAL, logout, login numa instalação ATENDIMENTO: os itens só do PESSOAL saem e o contador liga', async () => {
    const f = await abrir();
    responderStatus(status('PESSOAL'));
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_PESSOAL);
    const auth = TestBed.inject(AuthService);
    auth.sair();
    await bombear(f);
    expect(rotulos(f)).toEqual(COMUNS);
    auth.login('senha').subscribe();
    http.expectOne('/api/auth/login').flush({
      token: 'tok2',
      expira_em: new Date(Date.now() + 3_600_000).toISOString(),
    });
    await bombear(f);
    expect(rotulos(f)).toEqual(COMUNS);
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    // Sessão do dono: o grupo "Deu Retorno" abre a barra (spec U3, D12 e K3; Clientes só com a chave do suporte; Cores do painel junto) e o grupo Administração (Spec 38, D2) fecha
    expect(rotulos(f)).toEqual(['Esperando a equipe', 'Configurações da IA', 'Cadastros', 'Leads do site', 'Planos e preços', 'Prévia dos avisos de cobrança', 'Acessos do cliente', 'Atualizações', 'Cores do painel', 'Pessoas', ...MENU_ATENDIMENTO_DO_ADMINISTRADOR, 'Logs', 'Auditoria']);
    // Spec U3, CAU3.2: a equipe no ATENDIMENTO acompanha a fila de cadastros
    http.expectOne('/api/equipe/cadastros').flush({ aprovados_na_semana: 0, cadastros: [] });
    // Spec LD, LD4: e os leads novos, para o contador de "Leads do site"
    http.expectOne((r) => r.url === '/api/equipe/leads').flush({ leads: [], total: 0, pagina: 1, por_pagina: 50, novos: 0 });
    // Spec U5, U24: e a fila de todos os clientes, para o contador de "Esperando a equipe"
    http.expectOne('/api/equipe/esperando').flush({ total: 0, clientes: [], conversas: [], clientes_com_falha: 0 });
    // Spec H: e as atualizações, para o selo do menu
    http.expectOne('/api/equipe/atualizacoes').flush({ atualizacoes: [] });
    http.expectOne(URL_AGUARDANDO).flush([{ conversa_id: 5 }]);
    await bombear(f);
    // Spec O, O6 (D8): para o administrador a fila saiu do grupo da demonstração (ela é a aba Conversas da ficha e o item "Esperando a equipe"): nenhum contador no menu.
    // O número no aria-label e no title (Spec 18) segue coberto para quem não é administrador, nos testes de contador deste arquivo e do spec18-casca
    expect(contador(f)).toBeNull();
    // Spec U5, U24: o item da fila geral (Deu Retorno) é o único "Esperando a equipe" do administrador
    expect(rotulos(f).filter((r) => r === 'Esperando a equipe')).toHaveLength(1);
    f.destroy();
  });

  it('401 no status com o ATENDIMENTO aberto: sessão some, menu volta aos comuns e a fila para', async () => {
    const f = await abrir();
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    http.expectOne(URL_AGUARDANDO).flush([]);
    TestBed.inject(StatusService).atualizar();
    await bombear(f);
    http
      .expectOne('/api/status')
      .flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(rotulos(f)).toEqual(COMUNS);
    http.expectNone(URL_AGUARDANDO);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: contador de Aguardando e seletor da spec 09 continuam', () => {
  beforeEach(() => configurar());

  it('contador no item Esperando a equipe do ATENDIMENTO; fila vazia não mostra contador', async () => {
    const f = await abrir();
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    http.expectOne(URL_AGUARDANDO).flush([]);
    await bombear(f);
    expect(contador(f)).toBeNull();
    // Contador só no Aguardando, nunca nos comuns
    const aguardando = TestBed.inject(AguardandoService);
    aguardando.carregar(true);
    http.expectOne(URL_AGUARDANDO).flush([{ conversa_id: 1 }, { conversa_id: 2 }, { conversa_id: 3 }]);
    await bombear(f);
    const c = contador(f)!;
    expect(c).not.toBeNull();
    expect(c.textContent!.trim()).toBe('3');
    expect(c.closest('a')!.getAttribute('href')).toBe('/atendimento/aguardando');
    // Spec 18: o número vai no aria-label e no title do item; o contador visual é aria-hidden
    expect(c.closest('a')!.getAttribute('aria-label')).toBe('Esperando a equipe: 3');
    expect(c.closest('a')!.getAttribute('title')).toBe('Esperando a equipe: 3');
    expect(c.getAttribute('aria-hidden')).toBe('true');
    expect(el(f).querySelectorAll('[data-contador]').length).toBe(1);
    f.destroy();
  });

  it('fila que dá erro não quebra o menu do atendimento', async () => {
    const f = await abrir();
    responderStatus(status('ATENDIMENTO'));
    await bombear(f);
    http.expectOne(URL_AGUARDANDO).flush('x', { status: 500, statusText: 'ISE' });
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_ATENDIMENTO);
    expect(contador(f)).toBeNull();
    f.destroy();
  });

  it('seletor da spec 09 no ATENDIMENTO: marca Atendimento e o clique em Pessoal pede o passe e sai', async () => {
    const f = await abrir();
    responderStatus(status('ATENDIMENTO', { outro_painel: true }));
    await bombear(f);
    http.match(URL_AGUARDANDO).forEach((r) => r.flush([]));
    const seletor = el(f).querySelector('[data-seletor="perfil"]')!;
    expect(seletor).not.toBeNull();
    expect(seletor.querySelector('[data-perfil="ATENDIMENTO"]')!.getAttribute('aria-pressed')).toBe('true');
    expect(seletor.querySelector('[data-perfil="PESSOAL"]')!.getAttribute('aria-pressed')).toBe('false');
    (seletor.querySelector('[data-perfil="PESSOAL"]') as HTMLButtonElement).click();
    await bombear(f);
    const passe = http.expectOne('/api/auth/passe');
    expect(passe.request.method).toBe('POST');
    expect(passe.request.headers.get('Authorization')).toBe('Bearer tok');
    passe.flush({ url: 'https://pessoal.exemplo.invalid/admin/entrar#passe=a.b.c' });
    await bombear(f);
    expect(navegar).toHaveBeenCalledWith('https://pessoal.exemplo.invalid/admin/entrar#passe=a.b.c');
    // O menu não mudou por causa do seletor
    expect(rotulos(f)).toEqual(MENU_ATENDIMENTO);
    f.destroy();
  });

  it('seletor da spec 09 no PESSOAL convive com o menu completo', async () => {
    const f = await abrir();
    responderStatus(status('PESSOAL', { outro_painel: true }));
    await bombear(f);
    expect(rotulos(f)).toEqual(MENU_PESSOAL);
    const seletor = el(f).querySelector('[data-seletor="perfil"]')!;
    expect(seletor.querySelector('[data-perfil="PESSOAL"]')!.getAttribute('aria-pressed')).toBe('true');
    f.destroy();
  });

  it('sem status, o seletor e o contador não aparecem e o menu tem os comuns', async () => {
    const f = await abrir();
    expect(el(f).querySelector('[data-seletor="perfil"]')).toBeNull();
    expect(contador(f)).toBeNull();
    expect(itens(f)).toEqual(COMUNS);
    f.destroy();
  });
});
