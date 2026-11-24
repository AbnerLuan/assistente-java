// QA da spec 03: rota /numeros com as rotas reais. Sem token vai para /login sem chamar a API;
// com token abre a tela dentro do Shell; 401 no GET /api/numeros limpa o token e leva ao login.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { routes } from '../app.routes';
import { authInterceptor } from '../core/auth.interceptor';

function configurar(token?: string): void {
  localStorage.clear();
  if (token) {
    localStorage.setItem('assistente.token', token);
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  }
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
    ],
  });
}

afterEach(() => localStorage.clear());

async function esperar(): Promise<void> {
  for (let i = 0; i < 5; i++) await new Promise((r) => setTimeout(r, 0));
}

describe('rota /numeros', () => {
  it('está dentro do Shell protegido', () => {
    const pai = routes.find((r) => r.path === '' && r.children);
    expect(pai!.children!.some((r) => r.path === 'numeros')).toBe(true);
  });

  for (const url of ['/numeros', '/numeros/../agentes', '/numeros?x=%00']) {
    it(`sem token: ${url} vai para /login sem chamar a API`, async () => {
      configurar();
      const router = TestBed.inject(Router);
      await router.navigateByUrl(url);
      expect(router.url).toBe('/login');
      TestBed.inject(HttpTestingController).expectNone(() => true);
    });
  }

  it('401 no GET /api/numeros limpa o token e leva ao login', async () => {
    configurar('tok');
    const router = TestBed.inject(Router);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/numeros');
    h.detectChanges();
    await esperar();
    expect(router.url).toBe('/numeros');
    const http = TestBed.inject(HttpTestingController);
    const r = http.expectOne('/api/numeros');
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    r.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    await esperar();
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(router.url).toBe('/login?motivo=sessao&volta=%2Fnumeros');
    http.match(() => true).filter((x) => !x.cancelled).forEach((x) => x.flush({}));
  });
});
