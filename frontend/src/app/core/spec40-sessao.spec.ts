// Spec 40, CA40.1: aviso 2 min antes do expira_em, 401 leva a /login?motivo=sessao&volta=..., o login volta
// só para rota interna. API simulada; relógio falso nos temporizadores.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { LoginPage } from '../login/login.page';
import { AuthService, AVISO_ANTES_MS, NAVEGAR_PARA_FORA, voltaInterna } from './auth.service';
// Spec Y: a config pública responde como no PESSOAL (404), e o login fica no layout de sempre
import { semCadastro } from '../conta/sem-cadastro.testing';
import { authInterceptor } from './auth.interceptor';
import { estabilizar, sessaoGravada, texto } from '../test/spec40';

@Component({ template: 'x' })
class Vazio {}

const ROTAS = [
  { path: 'login', component: LoginPage },
  { path: 'agentes/:id', component: Vazio },
  { path: 'agentes', component: Vazio },
  { path: 'custos', component: Vazio },
  { path: 'conversas', component: Vazio },
  { path: '', pathMatch: 'full' as const, component: Vazio },
  { path: '**', component: Vazio },
];

let http: HttpTestingController;

function configurar(): void {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(ROTAS),
      provideHttpClient(withInterceptors([semCadastro, authInterceptor])),
      provideHttpClientTesting(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  vi.useRealTimers();
  localStorage.clear();
});

describe('CA40.1 voltaInterna: só rota interna do painel', () => {
  const recusadas: (string | null | undefined)[] = [
    '//evil.com',
    '//exemplo.com',
    '/\\evil.com',
    '\\\\evil.com',
    '%2F%2Fevil.com',
    'javascript:alert(1)',
    'JaVaScRiPt:alert(1)',
    'https://x',
    'https://exemplo.com',
    'http://exemplo.com/agentes',
    'data:text/html,x',
    '/login',
    '/login?motivo=sessao',
    '/login#x',
    '/login/',
    '/entrar',
    '/entrar?passe=abc',
    '',
    'agentes',
    '@',
    '@evil.com',
    '/\t/evil.com',
    '/\n/evil.com',
    '/\r/evil.com',
    '/\u0000x',
    '/a\u007fb',
    '/\u0001',
    null,
    undefined,
  ];
  for (const v of recusadas) {
    it(`recusa ${JSON.stringify(v)}`, () => {
      expect(voltaInterna(v)).toBeNull();
    });
  }

  it('recusa tipo errado (número, objeto, lista)', () => {
    for (const v of [5, {}, ['/agentes'], true] as unknown[]) {
      expect(voltaInterna(v as string)).toBeNull();
    }
  });

  const aceitas = ['/', '/agentes', '/agentes/3?a=1#x', '/conversas?filtro=pendentes', '/custos', '/loginx', '/@', '/%2Fevil.com'];
  for (const v of aceitas) {
    it(`aceita ${v}`, () => {
      expect(voltaInterna(v)).toBe(v);
    });
  }

  it('aceita URL enorme sem travar', () => {
    const grande = '/' + 'a'.repeat(100_000);
    expect(voltaInterna(grande)).toBe(grande);
  });
});

describe('CA40.1 aviso 2 min antes do expira_em', () => {
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout'] });
    vi.setSystemTime(new Date(2026, 9, 31, 10, 0, 0));
  });

  it('CA40.1 vaiExpirar liga exatamente 2 min antes e a sessão expira no fim, indo ao login', async () => {
    sessaoGravada(Date.now() + 10 * 60_000);
    configurar();
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/agentes/3?a=1');
    const auth = TestBed.inject(AuthService);
    expect(AVISO_ANTES_MS).toBe(120_000);
    expect(auth.vaiExpirar()).toBe(false);
    await vi.advanceTimersByTimeAsync(8 * 60_000 - 1);
    expect(auth.vaiExpirar()).toBe(false);
    await vi.advanceTimersByTimeAsync(1);
    expect(auth.vaiExpirar()).toBe(true);
    expect(auth.autenticado()).toBe(true);
    await vi.advanceTimersByTimeAsync(2 * 60_000);
    await vi.advanceTimersByTimeAsync(10);
    expect(auth.autenticado()).toBe(false);
    expect(router.url).toBe('/login?motivo=sessao&volta=%2Fagentes%2F3%3Fa%3D1');
  });

  it('CA40.1 sessão com menos de 2 min restantes já nasce avisando', () => {
    sessaoGravada(Date.now() + 60_000);
    configurar();
    expect(TestBed.inject(AuthService).vaiExpirar()).toBe(true);
  });

  it('CA40.1 sessão com mais de 2 min restantes não avisa antes da hora', () => {
    sessaoGravada(Date.now() + 120_001);
    configurar();
    expect(TestBed.inject(AuthService).vaiExpirar()).toBe(false);
  });

  it('CA40.1 sessão já vencida é descartada e não agenda nada', async () => {
    sessaoGravada(Date.now() - 1000);
    configurar();
    const auth = TestBed.inject(AuthService);
    expect(auth.autenticado()).toBe(false);
    expect(auth.vaiExpirar()).toBe(false);
    expect(vi.getTimerCount()).toBe(0);
  });

  it('CA40.1 sair apaga os temporizadores e o aviso', async () => {
    sessaoGravada(Date.now() + 10 * 60_000);
    configurar();
    const auth = TestBed.inject(AuthService);
    auth.limpar();
    expect(auth.vaiExpirar()).toBe(false);
    expect(vi.getTimerCount()).toBe(0);
    const router = TestBed.inject(Router);
    await vi.advanceTimersByTimeAsync(11 * 60_000);
    expect(router.url).not.toContain('/login?motivo=sessao');
  });

  it('CA40.1 sessão muito longa (30 dias) não dispara de imediato por estouro do setTimeout', async () => {
    sessaoGravada(Date.now() + 30 * 24 * 3_600_000);
    configurar();
    const auth = TestBed.inject(AuthService);
    await vi.advanceTimersByTimeAsync(60_000);
    expect(auth.autenticado()).toBe(true);
    expect(auth.vaiExpirar()).toBe(false);
  });

  it('CA40.1 expira_em inválido no storage não quebra nem agenda', () => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', 'lixo');
    configurar();
    expect(() => TestBed.inject(AuthService)).not.toThrow();
  });

  it('CA40.1 expirar a partir de /login não gera volta=/login', async () => {
    sessaoGravada(Date.now() + 5 * 60_000);
    configurar();
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/login');
    TestBed.inject(AuthService);
    await vi.advanceTimersByTimeAsync(6 * 60_000);
    await vi.advanceTimersByTimeAsync(10);
    expect(router.url).not.toContain('volta=');
  });

  it('CA40.1 duas abas: o temporizador desta aba não apaga o token novo gravado por outra aba', async () => {
    sessaoGravada(Date.now() + 5 * 60_000, 'tok-desta-aba');
    configurar();
    TestBed.inject(AuthService);
    // Outra aba entrou de novo e gravou um token novo no mesmo localStorage
    localStorage.setItem('assistente.token', 'tok-outra-aba');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 60 * 60_000).toISOString());
    await vi.advanceTimersByTimeAsync(6 * 60_000);
    await vi.advanceTimersByTimeAsync(10);
    expect(localStorage.getItem('assistente.token')).toBe('tok-outra-aba');
    expect(localStorage.getItem('assistente.expira_em')).not.toBeNull();
  });

  it('CA40.1 sem outra aba, o temporizador limpa o próprio token ao expirar', async () => {
    sessaoGravada(Date.now() + 5 * 60_000, 'tok-desta-aba');
    configurar();
    TestBed.inject(AuthService);
    await vi.advanceTimersByTimeAsync(6 * 60_000);
    await vi.advanceTimersByTimeAsync(10);
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });
});

describe('CA40.1 401 fora do login', () => {
  beforeEach(() => {
    sessaoGravada(Date.now() + 3_600_000);
    configurar();
  });

  it('CA40.1 401 leva a /login?motivo=sessao&volta=<url interna>', async () => {
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/custos?x=1');
    TestBed.inject(HttpClient).get('/api/custos').subscribe({ error: () => undefined });
    http.expectOne('/api/custos').flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    await estabilizar();
    expect(router.url).toBe('/login?motivo=sessao&volta=%2Fcustos%3Fx%3D1');
    expect(TestBed.inject(AuthService).autenticado()).toBe(false);
  });

  it('CA40.1 vários 401 seguidos navegam uma vez só e sem laço', async () => {
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/agentes');
    const navegar = vi.spyOn(router, 'navigate');
    const cliente = TestBed.inject(HttpClient);
    for (const u of ['/api/a', '/api/b', '/api/c']) cliente.get(u).subscribe({ error: () => undefined });
    for (const u of ['/api/a', '/api/b', '/api/c']) {
      http.expectOne(u).flush({}, { status: 401, statusText: 'Unauthorized' });
    }
    await estabilizar();
    expect(router.url.startsWith('/login?motivo=sessao')).toBe(true);
    expect(router.url.match(/volta=/g)?.length).toBe(1);
    expect(navegar.mock.calls.length).toBeLessThanOrEqual(3);
    expect(router.url).not.toContain('volta=%2Flogin');
  });

  it('CA40.1 401 do próprio /api/auth/login não mexe na sessão nem navega', async () => {
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/login');
    TestBed.inject(HttpClient).post('/api/auth/login', {}).subscribe({ error: () => undefined });
    http.expectOne('/api/auth/login').flush({}, { status: 401, statusText: 'Unauthorized' });
    await estabilizar();
    expect(router.url).toBe('/login');
  });

  it('CA40.1 500 não derruba a sessão', async () => {
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/agentes');
    TestBed.inject(HttpClient).get('/api/x').subscribe({ error: () => undefined });
    http.expectOne('/api/x').flush({}, { status: 500, statusText: 'Erro' });
    await estabilizar();
    expect(router.url).toBe('/agentes');
    expect(TestBed.inject(AuthService).autenticado()).toBe(true);
  });
});

describe('CA40.1 tela de login com a sessão expirada', () => {
  beforeEach(() => {
    localStorage.clear();
    configurar();
  });

  async function abrirLogin(url: string): Promise<RouterTestingHarness> {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl(url);
    await estabilizar(h.fixture);
    return h;
  }

  async function entrar(h: RouterTestingHarness): Promise<void> {
    const raiz = h.fixture.nativeElement as HTMLElement;
    const usuario = raiz.querySelector<HTMLInputElement>('#usuario')!;
    const senha = raiz.querySelector<HTMLInputElement>('#senha')!;
    usuario.value = 'ana.exemplo';
    usuario.dispatchEvent(new Event('input'));
    senha.value = 'senha-falsa-1';
    senha.dispatchEvent(new Event('input'));
    h.detectChanges();
    raiz.querySelector('form')!.dispatchEvent(new Event('submit'));
    await estabilizar(h.fixture, 2);
    http.expectOne('/api/auth/login').flush({ token: 'tok-novo', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
    await estabilizar(h.fixture, 4);
    for (const r of http.match('/api/eu')) r.flush({ tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, perfil: 'PESSOAL', permissoes: {} });
    await estabilizar(h.fixture, 3);
  }

  it('CA40.1 mostra "Sua sessão expirou. Entre de novo"', async () => {
    const h = await abrirLogin('/login?motivo=sessao&volta=%2Fagentes');
    const aviso = (h.fixture.nativeElement as HTMLElement).querySelector('[data-aviso="sessao"]');
    expect(texto(aviso)).toBe('Sua sessão expirou. Entre de novo');
  });

  it('CA40.1 sem motivo não mostra aviso de sessão', async () => {
    const h = await abrirLogin('/login');
    expect((h.fixture.nativeElement as HTMLElement).querySelector('[data-aviso="sessao"]')).toBeNull();
  });

  it('CA40.1 motivo desconhecido (HTML, script) não vira aviso nem texto', async () => {
    const h = await abrirLogin('/login?motivo=%3Cb%3Ex%3C%2Fb%3E');
    const raiz = h.fixture.nativeElement as HTMLElement;
    expect(raiz.querySelector('[data-aviso="sessao"]')).toBeNull();
    expect(raiz.querySelector('b')).toBeNull();
  });

  it('CA40.1 depois de entrar, volta para a URL interna de origem', async () => {
    const h = await abrirLogin('/login?motivo=sessao&volta=%2Fagentes%2F7');
    await entrar(h);
    expect(TestBed.inject(Router).url).toBe('/agentes/7');
  });

  const externas = ['//exemplo.com', 'https://exemplo.com', '//evil.com', '/\\evil.com', '%2F%2Fevil.com', 'javascript:alert(1)', '/login', '@'];
  for (const volta of externas) {
    it(`CA40.1 volta externa/inválida ${JSON.stringify(volta)} é ignorada (vai para a raiz)`, async () => {
      const h = await abrirLogin('/login?motivo=sessao&volta=' + encodeURIComponent(volta));
      await entrar(h);
      const url = TestBed.inject(Router).url;
      expect(url).not.toContain('evil');
      expect(url).not.toContain('exemplo.com');
      expect(url).not.toContain('javascript');
      expect(url.startsWith('/login')).toBe(false);
    });
  }

  it('CA40.1 volta duplicada (?volta=/a&volta=//evil.com) não escapa', async () => {
    const h = await abrirLogin('/login?motivo=sessao&volta=%2F%2Fevil.com&volta=%2Fagentes');
    await entrar(h);
    expect(TestBed.inject(Router).url).not.toContain('evil');
  });
});
