// Spec 09, CA09.12: rota pública /entrar. Ataque: o fragmento some ANTES do pedido ao trocar (e
// sem o passe sobrar na URL, no histórico nem no estado); sucesso grava a sessão pelo caminho do
// login e vai para '/'; falha (401/404/422/429/500/rede) ou fragmento ausente/vazio vai para
// /login?motivo=outro-painel com a mensagem; fragmento com lixo ou outros parâmetros; o interceptor
// não manda Bearer no trocar e o 401 dele não derruba a sessão que já existe.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  HttpClient,
  HttpInterceptorFn,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { semCadastro } from '../conta/sem-cadastro.testing';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService, URL_TROCAR_PASSE } from '../core/auth.service';
import { LoginPage } from '../login/login.page';
import { EntrarPage } from './entrar.page';

@Component({ template: 'inicio' })
class Inicio {}

const CHAVE_TOKEN = 'assistente.token';
const CHAVE_EXPIRA = 'assistente.expira_em';
const PASSE = 'eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJhZG1pbiJ9.assinatura_-123';
const MENSAGEM = 'Não foi possível entrar pelo outro painel; entre com a senha';

let http: HttpTestingController;
// O que aconteceu, em ordem: 'replace' (history.replaceState) e 'http' (pedido saindo)
let ordem: string[];
let urlNoPedido: string[];

const espiaoDePedidos: HttpInterceptorFn = (req, next) => {
  ordem.push('http');
  urlNoPedido.push(window.location.href);
  return next(req);
};

function futuro(ms = 3_600_000): string {
  return new Date(Date.now() + ms).toISOString();
}

function configurar(opcoes: { fragmento?: string; busca?: string; sessao?: boolean } = {}): void {
  localStorage.clear();
  if (opcoes.sessao) {
    localStorage.setItem(CHAVE_TOKEN, 'sessao-antiga');
    localStorage.setItem(CHAVE_EXPIRA, futuro());
  }
  ordem = [];
  urlNoPedido = [];
  window.history.replaceState(null, '', `/entrar${opcoes.busca ?? ''}${opcoes.fragmento ?? ''}`);
  const original = window.history.replaceState.bind(window.history);
  vi.spyOn(window.history, 'replaceState').mockImplementation((...args: Parameters<History['replaceState']>) => {
    ordem.push('replace');
    original(...args);
  });
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: LoginPage },
        { path: 'entrar', component: EntrarPage },
        { path: '', component: Inicio, pathMatch: 'full' },
        { path: '**', component: Inicio },
      ]),
      provideHttpClient(withInterceptors([semCadastro, authInterceptor, espiaoDePedidos])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

async function abrir(): Promise<ComponentFixture<EntrarPage>> {
  const f = TestBed.createComponent(EntrarPage);
  await estabilizar(f);
  return f;
}

async function esperarNavegacao(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r, 0));
}

function urlDoRouter(): string {
  return TestBed.inject(Router).url;
}

afterEach(() => {
  http?.verify();
  vi.restoreAllMocks();
  localStorage.clear();
  window.history.replaceState(null, '', '/');
});

describe('Spec 09: /entrar (CA09.12)', () => {
  it('CA09.12 apaga o fragmento antes de chamar o trocar e manda o passe no corpo', async () => {
    configurar({ fragmento: `#passe=${PASSE}` });
    const f = await abrir();
    const req = http.expectOne(URL_TROCAR_PASSE);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ passe: PASSE });
    expect(ordem[0]).toBe('replace');
    expect(ordem.indexOf('replace')).toBeLessThan(ordem.indexOf('http'));
    // Quando o pedido saiu, a URL já não tinha o passe
    expect(urlNoPedido[0]).not.toContain(PASSE);
    expect(urlNoPedido[0]).not.toContain('#');
    expect(window.location.hash).toBe('');
    expect(window.location.href).not.toContain(PASSE);
    // Nem no estado do histórico
    expect(JSON.stringify(window.history.state ?? null)).not.toContain(PASSE);
    req.flush({ token: 'novo', expira_em: futuro() });
    await esperarNavegacao();
    f.destroy();
  });

  it('CA09.12 o trocar vai sem Bearer, mesmo com uma sessão já aberta neste painel', async () => {
    configurar({ fragmento: `#passe=${PASSE}`, sessao: true });
    const f = await abrir();
    const req = http.expectOne(URL_TROCAR_PASSE);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ token: 'novo', expira_em: futuro() });
    await esperarNavegacao();
    f.destroy();
  });

  it('CA09.12 sucesso grava a sessão pelo caminho do login e vai para a tela inicial', async () => {
    configurar({ fragmento: `#passe=${PASSE}` });
    const f = await abrir();
    const expira = futuro(12 * 3_600_000);
    http.expectOne(URL_TROCAR_PASSE).flush({ token: 'token-novo', expira_em: expira });
    await esperarNavegacao();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('token-novo');
    expect(localStorage.getItem(CHAVE_EXPIRA)).toBe(expira);
    const auth = TestBed.inject(AuthService);
    expect(auth.autenticado()).toBe(true);
    expect(auth.token()).toBe('token-novo');
    expect(urlDoRouter()).toBe('/');
    // O passe não foi guardado em lugar nenhum
    for (let i = 0; i < localStorage.length; i++) {
      expect(localStorage.getItem(localStorage.key(i)!)).not.toContain(PASSE);
    }
    // A sessão nova vale nos pedidos seguintes, com Bearer
    TestBed.inject(HttpClient).get('/api/status').subscribe();
    expect(http.expectOne('/api/status').request.headers.get('Authorization')).toBe('Bearer token-novo');
    f.destroy();
  });

  it('CA09.12 sucesso substitui uma sessão antiga deste painel', async () => {
    configurar({ fragmento: `#passe=${PASSE}`, sessao: true });
    const f = await abrir();
    http.expectOne(URL_TROCAR_PASSE).flush({ token: 'token-novo', expira_em: futuro() });
    await esperarNavegacao();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('token-novo');
    f.destroy();
  });

  for (const [codigo, nome] of [
    [401, 'passe recusado'],
    [404, 'recurso desligado deste lado'],
    [422, 'corpo inválido'],
    [429, 'bloqueado'],
    [500, 'erro do servidor'],
    [503, 'API desligada'],
  ] as const) {
    it(`CA09.12 ${codigo} (${nome}) no trocar vai para /login com a mensagem`, async () => {
      configurar({ fragmento: `#passe=${PASSE}` });
      const f = await abrir();
      http
        .expectOne(URL_TROCAR_PASSE)
        .flush({ detail: 'Passe inválido ou expirado' }, { status: codigo, statusText: 'Erro' });
      await esperarNavegacao();
      expect(urlDoRouter()).toBe('/login?motivo=outro-painel');
      expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
      expect(urlDoRouter()).not.toContain(PASSE);
      f.destroy();
    });
  }

  it('CA09.12 erro de rede no trocar vai para /login com a mensagem', async () => {
    configurar({ fragmento: `#passe=${PASSE}` });
    const f = await abrir();
    http.expectOne(URL_TROCAR_PASSE).error(new ProgressEvent('error'));
    await esperarNavegacao();
    expect(urlDoRouter()).toBe('/login?motivo=outro-painel');
    f.destroy();
  });

  it('CA09.12 a tela de login mostra a mensagem do outro painel', async () => {
    configurar({ fragmento: `#passe=${PASSE}` });
    const f = await abrir();
    http.expectOne(URL_TROCAR_PASSE).flush({ detail: 'x' }, { status: 401, statusText: 'U' });
    await esperarNavegacao();
    const login = TestBed.createComponent(LoginPage);
    await estabilizar(login);
    const aviso = (login.nativeElement as HTMLElement).querySelector('[data-aviso="outro-painel"]');
    expect(aviso?.textContent?.trim()).toBe(MENSAGEM);
    login.destroy();
    f.destroy();
  });

  it('CA09.12 401 do trocar não derruba a sessão que já existe neste painel', async () => {
    configurar({ fragmento: `#passe=${PASSE}`, sessao: true });
    const f = await abrir();
    http
      .expectOne(URL_TROCAR_PASSE)
      .flush({ detail: 'Passe inválido ou expirado' }, { status: 401, statusText: 'U' });
    await esperarNavegacao();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-antiga');
    expect(TestBed.inject(AuthService).autenticado()).toBe(true);
    f.destroy();
  });

  for (const [descricao, fragmento] of [
    ['sem fragmento', ''],
    ['só #', '#'],
    ['#passe= vazio', '#passe='],
    ['#passe= com espaços', '#passe=%20%20%20'],
    ['#passe= com + (vira espaço)', '#passe=+++'],
    ['outro parâmetro sem passe', '#token=abc'],
    ['passe com maiúscula na chave', '#Passe=abc'],
    ['#passe sem =', '#passe'],
  ] as const) {
    it(`CA09.12 ${descricao} vai para /login sem chamar o trocar`, async () => {
      configurar({ fragmento });
      const f = await abrir();
      http.expectNone(URL_TROCAR_PASSE);
      await esperarNavegacao();
      expect(urlDoRouter()).toBe('/login?motivo=outro-painel');
      expect(window.location.hash).toBe('');
      f.destroy();
    });
  }

  for (const [descricao, fragmento, esperado] of [
    ['com outros parâmetros antes', `#a=1&passe=${PASSE}`, PASSE],
    ['com outros parâmetros depois', `#passe=${PASSE}&b=2`, PASSE],
    ['repetido (vale o primeiro)', `#passe=${PASSE}&passe=outro`, PASSE],
    ['percent-encoded', '#passe=a%2Eb%2Ec', 'a.b.c'],
    ['com caracteres estranhos', '#passe=%3Cscript%3E%00%F0%9F%98%80', '<script>\u0000\u{1F600}'],
    ['com % solto', '#passe=abc%zz', 'abc%zz'],
    ['enorme', `#passe=${'a'.repeat(20000)}`, 'a'.repeat(20000)],
  ] as const) {
    it(`CA09.12 fragmento ${descricao}: apaga e manda o valor ao trocar`, async () => {
      configurar({ fragmento });
      const f = await abrir();
      expect(window.location.hash).toBe('');
      const req = http.expectOne(URL_TROCAR_PASSE);
      expect(req.request.body).toEqual({ passe: esperado });
      expect(ordem.indexOf('replace')).toBeLessThan(ordem.indexOf('http'));
      req.flush({ detail: 'Passe inválido ou expirado' }, { status: 401, statusText: 'U' });
      await esperarNavegacao();
      expect(urlDoRouter()).toBe('/login?motivo=outro-painel');
      f.destroy();
    });
  }

  it('CA09.12 apagar o fragmento mantém o caminho e a query', async () => {
    configurar({ busca: '?x=1', fragmento: `#passe=${PASSE}` });
    const f = await abrir();
    expect(window.location.pathname).toBe('/entrar');
    expect(window.location.search).toBe('?x=1');
    expect(window.location.hash).toBe('');
    http.expectOne(URL_TROCAR_PASSE).flush({ token: 't', expira_em: futuro() });
    await esperarNavegacao();
    f.destroy();
  });

  it('CA09.12 o passe na query (e não no fragmento) não é usado', async () => {
    configurar({ busca: `?passe=${PASSE}` });
    const f = await abrir();
    http.expectNone(URL_TROCAR_PASSE);
    await esperarNavegacao();
    expect(urlDoRouter()).toBe('/login?motivo=outro-painel');
    f.destroy();
  });
});

describe('Spec 09: interceptor e AuthService no passe', () => {
  beforeEach(() => configurar({ sessao: true }));

  it('trocarPasse vai sem Bearer e o 401 dele não limpa a sessão nem navega', async () => {
    const auth = TestBed.inject(AuthService);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/conversas');
    let falhou = false;
    auth.trocarPasse('x.y.z').subscribe({ error: () => (falhou = true) });
    const req = http.expectOne(URL_TROCAR_PASSE);
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ detail: 'Passe inválido ou expirado' }, { status: 401, statusText: 'U' });
    await esperarNavegacao();
    expect(falhou).toBe(true);
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('sessao-antiga');
    expect(router.url).toBe('/conversas');
  });

  it('pedirPasse vai com Bearer, POST, e o 401 dele derruba a sessão (sessão vencida)', async () => {
    const auth = TestBed.inject(AuthService);
    auth.pedirPasse().subscribe({ error: () => undefined });
    const req = http.expectOne('/api/auth/passe');
    expect(req.request.method).toBe('POST');
    expect(req.request.headers.get('Authorization')).toBe('Bearer sessao-antiga');
    req.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'U' });
    await esperarNavegacao();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
  });

  it('uma URL que só contém o caminho do trocar no meio não perde o Bearer', () => {
    TestBed.inject(HttpClient).get('/api/conversas?volta=/api/auth/passe/trocar/x').subscribe();
    const req = http.expectOne((r) => r.url.startsWith('/api/conversas'));
    expect(req.request.headers.get('Authorization')).toBe('Bearer sessao-antiga');
    req.flush([]);
  });

  it('trocarPasse com resposta sem expira_em grava o token (sessão até o 401)', async () => {
    const auth = TestBed.inject(AuthService);
    auth.trocarPasse('x.y.z').subscribe();
    http.expectOne(URL_TROCAR_PASSE).flush({ token: 'só-token' });
    expect(auth.token()).toBe('só-token');
  });
});
