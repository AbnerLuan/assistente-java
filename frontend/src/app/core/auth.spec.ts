import { TestBed } from '@angular/core/testing';
import { Component } from '@angular/core';
import {
  HttpClient,
  HttpErrorResponse,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  ActivatedRouteSnapshot,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { AuthService } from './auth.service';
import { authInterceptor } from './auth.interceptor';
import { authGuard } from './auth.guard';

@Component({ template: '' })
class Vazio {}

const CHAVE_TOKEN = 'assistente.token';
const CHAVE_EXPIRA = 'assistente.expira_em';

function futuro(ms = 3_600_000): string {
  return new Date(Date.now() + ms).toISOString();
}

function passado(ms = 1000): string {
  return new Date(Date.now() - ms).toISOString();
}

function configurar(token?: string, expira?: string | null): void {
  localStorage.clear();
  if (token !== undefined) localStorage.setItem(CHAVE_TOKEN, token);
  if (expira) localStorage.setItem(CHAVE_EXPIRA, expira);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
}

function rodarGuard(): boolean | UrlTree {
  return TestBed.runInInjectionContext(() =>
    authGuard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot),
  ) as boolean | UrlTree;
}

afterEach(() => {
  vi.useRealTimers();
  localStorage.clear();
});

describe('AuthService', () => {
  it('descarta ao iniciar um token já expirado', () => {
    configurar('tok-velho', passado());
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBeNull();
    expect(auth.autenticado()).toBe(false);
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
    expect(localStorage.getItem(CHAVE_EXPIRA)).toBeNull();
  });

  it('descarta token que expira exatamente agora', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-09-29T12:00:00Z'));
    configurar('tok', '2026-09-29T12:00:00Z');
    expect(TestBed.inject(AuthService).token()).toBeNull();
  });

  it('mantém token válido', () => {
    configurar('tok-bom', futuro());
    const auth = TestBed.inject(AuthService);
    expect(auth.token()).toBe('tok-bom');
    expect(auth.autenticado()).toBe(true);
  });

  it('sem nada no localStorage começa deslogado', () => {
    configurar();
    expect(TestBed.inject(AuthService).autenticado()).toBe(false);
  });

  it('token vazio no localStorage não conta como sessão', () => {
    configurar('', futuro());
    expect(TestBed.inject(AuthService).autenticado()).toBe(false);
  });

  it('login grava token e validade; falha não grava nada', () => {
    configurar();
    const auth = TestBed.inject(AuthService);
    const http = TestBed.inject(HttpTestingController);

    let erro: unknown;
    auth.login('errada').subscribe({ error: (e) => (erro = e) });
    const r1 = http.expectOne('/api/auth/login');
    expect(r1.request.body).toEqual({ senha: 'errada' });
    r1.flush({ detail: 'Senha errada' }, { status: 401, statusText: 'Unauthorized' });
    expect(erro).toBeInstanceOf(HttpErrorResponse);
    expect(auth.autenticado()).toBe(false);
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();

    const expira = futuro();
    auth.login('certa 🔑 ção').subscribe();
    http.expectOne('/api/auth/login').flush({ token: 'novo', expira_em: expira });
    expect(auth.token()).toBe('novo');
    expect(localStorage.getItem(CHAVE_TOKEN)).toBe('novo');
    expect(localStorage.getItem(CHAVE_EXPIRA)).toBe(expira);
    http.verify();
  });

  it('sair limpa e vai para o login', () => {
    configurar('tok', futuro());
    const auth = TestBed.inject(AuthService);
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    auth.sair();
    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
    expect(navegar).toHaveBeenCalledWith(['/login']);
  });

  it('sair apaga também a paleta guardada da equipe (spec U5, U22)', () => {
    configurar('tok', futuro());
    localStorage.setItem('assistente.tema-da-equipe', 'otimiza');
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    TestBed.inject(AuthService).sair();
    expect(localStorage.getItem('assistente.tema-da-equipe')).toBeNull();
  });
});

describe('authInterceptor', () => {
  function preparar(token?: string) {
    configurar(token, token ? futuro() : null);
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    return {
      http: TestBed.inject(HttpClient),
      mock: TestBed.inject(HttpTestingController),
      auth: TestBed.inject(AuthService),
      navegar,
    };
  }

  it('injeta Bearer com o token', () => {
    const { http, mock } = preparar('abc.def.ghi');
    http.get('/api/agentes').subscribe();
    const req = mock.expectOne('/api/agentes');
    expect(req.request.headers.get('Authorization')).toBe('Bearer abc.def.ghi');
    req.flush([]);
    mock.verify();
  });

  it('sem token não manda Authorization', () => {
    const { http, mock } = preparar();
    http.get('/api/agentes').subscribe({ error: () => undefined });
    const req = mock.expectOne('/api/agentes');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush([]);
  });

  it('nunca manda o token para o próprio login', () => {
    const { http, mock } = preparar('abc');
    http.post('/api/auth/login', { senha: 'x' }).subscribe({ error: () => undefined });
    const req = mock.expectOne('/api/auth/login');
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({});
  });

  it('401 limpa o token, vai para /login e repassa o erro', () => {
    const { http, mock, auth, navegar } = preparar('abc');
    let erro: HttpErrorResponse | undefined;
    http.get('/api/conversas').subscribe({ error: (e) => (erro = e) });
    mock
      .expectOne('/api/conversas')
      .flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    expect(erro?.status).toBe(401);
    expect(auth.token()).toBeNull();
    expect(auth.autenticado()).toBe(false);
    expect(localStorage.getItem(CHAVE_TOKEN)).toBeNull();
    expect(localStorage.getItem(CHAVE_EXPIRA)).toBeNull();
    expect(navegar).toHaveBeenCalledWith(
      ['/login'],
      expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }),
    );
  });

  it.each([
    ['get', '/api/status'],
    ['post', '/api/agentes/1/duplicar'],
    ['put', '/api/conversas/5511999990000-1600000000%40g.us/destino'],
    ['delete', '/api/servicos/1'],
  ])('401 em %s %s também desloga', (metodo, url) => {
    const { http, mock, auth, navegar } = preparar('abc');
    const h = http as unknown as Record<string, (u: string, b?: unknown) => ReturnType<HttpClient['get']>>;
    (metodo === 'get' || metodo === 'delete' ? h[metodo](url) : h[metodo](url, {})).subscribe({
      error: () => undefined,
    });
    mock.expectOne(url).flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(auth.autenticado()).toBe(false);
    expect(navegar).toHaveBeenCalledWith(
      ['/login'],
      expect.objectContaining({ queryParams: expect.objectContaining({ motivo: 'sessao' }) }),
    );
  });

  it('401 do próprio login não redireciona nem mexe na sessão', () => {
    const { http, mock, auth, navegar } = preparar('abc');
    let erro: HttpErrorResponse | undefined;
    http.post('/api/auth/login', { senha: 'errada' }).subscribe({ error: (e) => (erro = e) });
    mock
      .expectOne('/api/auth/login')
      .flush({ detail: 'Senha errada' }, { status: 401, statusText: 'Unauthorized' });
    expect(erro?.status).toBe(401);
    expect(navegar).not.toHaveBeenCalled();
    expect(auth.token()).toBe('abc');
  });

  it.each([403, 404, 409, 422, 429, 500, 503])('%i não desloga', (status) => {
    const { http, mock, auth, navegar } = preparar('abc');
    http.get('/api/agentes').subscribe({ error: () => undefined });
    mock.expectOne('/api/agentes').flush({ detail: 'x' }, { status, statusText: 'x' });
    expect(auth.token()).toBe('abc');
    expect(navegar).not.toHaveBeenCalled();
  });

  it('erro de rede (status 0) não desloga', () => {
    const { http, mock, auth, navegar } = preparar('abc');
    http.get('/api/agentes').subscribe({ error: () => undefined });
    mock.expectOne('/api/agentes').error(new ProgressEvent('error'));
    expect(auth.token()).toBe('abc');
    expect(navegar).not.toHaveBeenCalled();
  });

  it('vários 401 simultâneos não quebram', () => {
    const { http, mock, auth } = preparar('abc');
    for (let i = 0; i < 5; i++) http.get(`/api/x${i}`).subscribe({ error: () => undefined });
    for (let i = 0; i < 5; i++) {
      mock.expectOne(`/api/x${i}`).flush(null, { status: 401, statusText: 'Unauthorized' });
    }
    expect(auth.autenticado()).toBe(false);
    mock.verify();
  });

  it('depois do 401 a próxima chamada já sai sem token', () => {
    const { http, mock } = preparar('abc');
    http.get('/api/a').subscribe({ error: () => undefined });
    mock.expectOne('/api/a').flush(null, { status: 401, statusText: 'Unauthorized' });
    http.get('/api/b').subscribe({ error: () => undefined });
    expect(mock.expectOne('/api/b').request.headers.has('Authorization')).toBe(false);
  });
});

describe('authGuard', () => {
  it('sem token manda para /login', () => {
    configurar();
    const r = rodarGuard();
    expect(r).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(r as UrlTree)).toBe('/login');
  });

  it('token expirado ao abrir o painel manda para /login', () => {
    configurar('tok', passado());
    const r = rodarGuard();
    expect(r).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(r as UrlTree)).toBe('/login');
  });

  it('token válido deixa passar', () => {
    configurar('tok', futuro());
    expect(rodarGuard()).toBe(true);
  });

  it('depois do 401 (limpar) o guard bloqueia', () => {
    configurar('tok', futuro());
    TestBed.inject(AuthService).limpar();
    expect(rodarGuard()).toBeInstanceOf(UrlTree);
  });

  it('token que expira com o painel aberto não passa mais no guard', () => {
    vi.useFakeTimers();
    vi.setSystemTime(new Date('2026-09-29T12:00:00Z'));
    configurar('tok', '2026-09-29T12:30:00Z');
    expect(rodarGuard()).toBe(true);
    // 12h de sessão depois: o token venceu, mas a aba continua aberta
    vi.setSystemTime(new Date('2026-09-29T13:00:00Z'));
    expect(rodarGuard()).toBeInstanceOf(UrlTree);
  });
});
