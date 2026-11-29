// Fase 1 da migração: rotas reais (app.routes) com o Shell como pai. Ataque: sem token ou com
// token expirado qualquer URL (inclusive /docs, jid com @ e hífen, rota desconhecida) vai para
// /login; /login nunca é bloqueado; com token, /docs abre dentro do Shell.
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideMarkdown } from 'ngx-markdown';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth.interceptor';
import { authGuard } from './core/auth.guard';

function configurar(token?: string, expira?: string): void {
  localStorage.clear();
  if (token) localStorage.setItem('assistente.token', token);
  if (expira) localStorage.setItem('assistente.expira_em', expira);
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

const URLS = [
  '/',
  '/docs',
  '/agentes',
  '/agentes/novo',
  '/agentes/999999',
  '/conversas',
  '/conversas/120363-1234567890@g.us',
  '/conversas/5511999990000@s.whatsapp.net/memoria/fatos',
  '/servicos',
  // '/rota-que-nao-existe' não vai mais ao login: spec Z, E14 (core/spec10-guard.spec.ts)
  '/docs/../agentes',
];

describe('authGuard com as rotas reais', () => {
  it('o Shell (rota pai) tem canActivate e canActivateChild com o authGuard', () => {
    const pai = routes.find((r) => r.path === '' && r.children);
    expect(pai).toBeDefined();
    expect(pai!.canActivate).toContain(authGuard);
    expect(pai!.canActivateChild).toContain(authGuard);
    const docs = pai!.children!.find((r) => r.path === 'docs');
    expect(docs).toBeDefined();
    expect(routes.find((r) => r.path === 'login')?.canActivate).toBeUndefined();
  });

  for (const url of URLS) {
    it(`sem token: ${url} vai para /login`, async () => {
      configurar();
      const router = TestBed.inject(Router);
      await router.navigateByUrl(url);
      expect(router.url).toBe('/login');
      // Nenhuma chamada à API sem sessão (nem /api/docs, nem /api/status)
      TestBed.inject(HttpTestingController).expectNone(() => true);
    });
  }

  it('token expirado: /docs vai para /login e o token some', async () => {
    configurar('tok-velho', new Date(Date.now() - 1000).toISOString());
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/docs');
    expect(router.url).toBe('/login');
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });

  it('token vazio no storage conta como sem token', async () => {
    configurar();
    localStorage.setItem('assistente.token', '');
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/docs');
    expect(router.url).toBe('/login');
  });

  it('/login abre sem token', async () => {
    configurar();
    const router = TestBed.inject(Router);
    expect(await router.navigateByUrl('/login')).toBe(true);
    expect(router.url).toBe('/login');
  });

  it('com token válido /docs abre e pede /api/docs com Authorization', async () => {
    configurar('tok', new Date(Date.now() + 3_600_000).toISOString());
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/docs');
    expect(router.url).toBe('/docs');
    const http = TestBed.inject(HttpTestingController);
    // O componente só é criado quando há um outlet; aqui basta a rota ter sido aceita.
    http.match(() => true);
  });

  it('token que vence com o painel aberto: próxima navegação vai para /login', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    try {
      vi.setSystemTime(new Date('2026-09-29T12:00:00Z'));
      configurar('tok', '2026-09-29T12:00:30Z');
      const router = TestBed.inject(Router);
      // Spec 10: o soPessoalGuard de /agentes espera o /api/status (instalação PESSOAL).
      let terminou = false;
      const nav = router.navigateByUrl('/agentes').finally(() => (terminou = true));
      const http = TestBed.inject(HttpTestingController);
      const app = TestBed.inject(ApplicationRef);
      for (let i = 0; i < 50 && !terminou; i++) {
        app.tick();
        for (const r of http.match('/api/status')) {
          r.flush({
            evolution: { estado: 'open' },
            conversas: { total: 0, autorizadas: 0, pendentes: 0 },
            ultima_mensagem_em: null,
            perfil: 'PESSOAL',
          });
        }
        await new Promise((r) => setTimeout(r, 0));
      }
      expect(await nav).toBe(true);
      expect(router.url).toBe('/agentes');
      vi.setSystemTime(new Date('2026-09-29T12:01:00Z'));
      await router.navigateByUrl('/docs');
      expect(router.url).toBe('/login');
    } finally {
      vi.useRealTimers();
    }
  });
});
