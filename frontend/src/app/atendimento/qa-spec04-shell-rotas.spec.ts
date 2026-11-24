// QA da spec 04 (painel): item "Atendimento" no menu e rotas /atendimento.
// Ataques: menu ausente no PESSOAL, sem campo perfil, com perfil inesperado e quando /api/status
// falha (500, 0, não JSON); menu some ao sair; rotas só com token (sem token vai para /login sem
// chamar a API); 401 em qualquer chamada do atendimento limpa o token e leva ao login; 404 do
// PESSOAL (acesso direto pela URL) vira erro na tela, sem travar.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { routes } from '../app.routes';
import { Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService } from '../core/auth.service';
import { Shell } from '../layout/shell';

@Component({ template: '' })
class Vazio {}

function status(extra: Partial<Status> & Record<string, unknown> = {}): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    ...extra,
  } as Status;
}

function token(): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
}

async function esperar(vezes = 5): Promise<void> {
  for (let i = 0; i < vezes; i++) await new Promise((r) => setTimeout(r, 0));
}

async function bombear(f: ComponentFixture<unknown>, vezes = 4): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function rotulosDoMenu(f: ComponentFixture<unknown>): string[] {
  // Spec 38 (D1): rótulo inteiro de cada item (o curto fica ao lado, escondido por CSS)
  return Array.from((f.nativeElement as HTMLElement).querySelectorAll('nav a')).map((a) =>
    (a.querySelector('.shell__rotulo--longo')?.textContent ?? a.textContent ?? '').replace(/\s+/g, ' ').trim(),
  );
}

afterEach(() => {
  localStorage.clear();
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
});

// -------------------------------------------------------------------------------------------
describe('Spec 04: menu Atendimento no Shell (StatusService real)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    token();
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
    http = TestBed.inject(HttpTestingController);
  });

  async function abrirComStatus(resposta: (r: TestRequest) => void): Promise<ComponentFixture<Shell>> {
    const f = TestBed.createComponent(Shell);
    await bombear(f);
    const r = http.expectOne('/api/status');
    resposta(r);
    await bombear(f);
    return f;
  }

  it('PESSOAL: sem item Atendimento', async () => {
    const f = await abrirComStatus((r) => r.flush(status({ perfil: 'PESSOAL' })));
    expect(rotulosDoMenu(f)).not.toContain('Atendimento');
    expect(rotulosDoMenu(f)).toContain('Agentes');
    f.destroy();
  });

  it('sem o campo perfil (backend antigo) conta como PESSOAL', async () => {
    const f = await abrirComStatus((r) => r.flush(status()));
    expect(rotulosDoMenu(f)).not.toContain('Atendimento');
    f.destroy();
  });

  for (const perfil of ['atendimento', 'Atendimento', ' ATENDIMENTO', 'ATENDIMENTO ', '', null, 1, true, ['ATENDIMENTO']]) {
    it(`perfil fora do contrato (${JSON.stringify(perfil)}) não mostra o item`, async () => {
      const f = await abrirComStatus((r) => r.flush(status({ perfil: perfil as never })));
      expect(rotulosDoMenu(f)).not.toContain('Atendimento');
      f.destroy();
    });
  }

  it('ATENDIMENTO: item Atendimento no topo do menu (Spec 38, D2: Visão geral, Números, Atendimento), com link para /atendimento', async () => {
    const f = await abrirComStatus((r) => r.flush(status({ perfil: 'ATENDIMENTO' })));
    expect(rotulosDoMenu(f).slice(0, 3)).toEqual(['Visão geral', 'Números', 'Atendimento']);
    const links = (f.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>('nav a');
    expect(links[0].getAttribute('href')).toBe('/atendimento/indicadores');
    expect(links[1].getAttribute('href')).toBe('/numeros');
    expect(links[2].getAttribute('href')).toBe('/atendimento');
    // Uma vez só.
    expect(rotulosDoMenu(f).filter((r) => r === 'Atendimento').length).toBe(1);
    f.destroy();
  });

  it('/api/status 500: sem item Atendimento e o painel continua com o resto do menu', async () => {
    const f = await abrirComStatus((r) =>
      r.flush({ detail: 'boom' }, { status: 500, statusText: 'Server Error' }),
    );
    expect(rotulosDoMenu(f)).not.toContain('Atendimento');
    expect(rotulosDoMenu(f)).toContain('Conversas');
    expect((f.nativeElement as HTMLElement).textContent).toContain('Status indisponível');
    f.destroy();
  });

  it('/api/status sem conexão (status 0): sem item Atendimento', async () => {
    const f = await abrirComStatus((r) => r.error(new ProgressEvent('error')));
    expect(rotulosDoMenu(f)).not.toContain('Atendimento');
    f.destroy();
  });

  it('/api/status com corpo que não é JSON (HTML do proxy): sem item e sem exceção', async () => {
    const f = await abrirComStatus((r) =>
      r.flush('<html>502 Bad Gateway</html>', { status: 502, statusText: 'Bad Gateway' }),
    );
    expect(rotulosDoMenu(f)).not.toContain('Atendimento');
    f.destroy();
  });

  it('ao sair, o item Atendimento some junto com o status', async () => {
    const f = await abrirComStatus((r) => r.flush(status({ perfil: 'ATENDIMENTO' })));
    expect(rotulosDoMenu(f)).toContain('Atendimento');
    TestBed.inject(AuthService).sair();
    await bombear(f);
    expect(rotulosDoMenu(f)).not.toContain('Atendimento');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04: rotas /atendimento', () => {
  function configurar(comToken: boolean): void {
    localStorage.clear();
    if (comToken) token();
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding(), withRouterConfig({ paramsInheritanceStrategy: 'always' })),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideMarkdown(),
      ],
    });
  }

  it('as três rotas estão dentro do Shell protegido', () => {
    const pai = routes.find((r) => r.path === '' && r.children);
    const atendimento = pai!.children!.find((r) => r.path === 'atendimento');
    expect(atendimento).toBeTruthy();
    const filhos = (atendimento!.children ?? []).map((r) => r.path);
    expect(filhos).toContain(':id');
    // Spec 38 (CA38.5): a config do número saiu daqui; a rota antiga só redireciona, antes de 'atendimento'
    // (senão "numeros" casaria como o :id de uma conversa)
    expect(filhos).not.toContain('numeros/:numeroId');
    const irmaos = pai!.children!.map((r) => r.path);
    const antiga = pai!.children!.find((r) => r.path === 'atendimento/numeros/:numeroId');
    expect(antiga?.redirectTo).toBe('/numeros/:numeroId/quem-responde');
    expect(irmaos.indexOf('atendimento/numeros/:numeroId')).toBeLessThan(irmaos.indexOf('atendimento'));
  });

  for (const url of [
    '/atendimento',
    '/atendimento/10',
    '/atendimento/numeros/2',
    '/atendimento/../atendimento/10',
    '/atendimento/%2e%2e%2fagentes',
    '/atendimento/numeros/2?x=%00',
  ]) {
    it(`sem token: ${url} vai para /login sem chamar a API`, async () => {
      configurar(false);
      const router = TestBed.inject(Router);
      await router.navigateByUrl(url);
      expect(router.url).toBe('/login');
      TestBed.inject(HttpTestingController).expectNone(() => true);
    });
  }

  it('token expirado: /atendimento vai para /login sem chamar a API', async () => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() - 1000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter(routes, withComponentInputBinding(), withRouterConfig({ paramsInheritanceStrategy: 'always' })),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideMarkdown(),
      ],
    });
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/atendimento');
    expect(router.url).toBe('/login');
    TestBed.inject(HttpTestingController).expectNone((r) => r.url.startsWith('/api/atendimento'));
  });

  // Spec 38: a rota antiga redireciona para a página do número (só no ATENDIMENTO: o guard espera o /api/status)
  it('401 em /api/atendimento/numeros/2/config (abrindo a rota antiga /atendimento/numeros/2) limpa o token e leva ao login', async () => {
    configurar(true);
    const router = TestBed.inject(Router);
    const http = TestBed.inject(HttpTestingController);
    const h = await RouterTestingHarness.create();
    const nav = h.navigateByUrl('/atendimento/numeros/2');
    await esperar();
    http.match('/api/status').forEach((r) => r.flush(status({ perfil: 'ATENDIMENTO' })));
    await nav;
    h.detectChanges();
    await esperar();
    h.detectChanges();
    expect(router.url).toBe('/numeros/2/quem-responde');
    const r = http.expectOne((x) => x.url === '/api/atendimento/numeros/2/config');
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    r.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    await esperar();
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(router.url).toBe('/login?motivo=sessao&volta=%2Fnumeros%2F2%2Fquem-responde');
    http.match(() => true).filter((x) => !x.cancelled).forEach((x) => x.flush([]));
  });

  for (const [url, alvo] of [
    ['/atendimento', '/api/atendimento/conversas'],
    ['/atendimento/10', '/api/atendimento/conversas/10'],
  ] as const) {
    it(`401 em ${alvo} (abrindo ${url}) limpa o token e leva ao login`, async () => {
      configurar(true);
      const router = TestBed.inject(Router);
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl(url);
      h.detectChanges();
      await esperar();
      h.detectChanges();
      expect(router.url).toBe(url);
      const http = TestBed.inject(HttpTestingController);
      const r = http.expectOne((x) => x.url === alvo);
      expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
      r.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
      await esperar();
      expect(localStorage.getItem('assistente.token')).toBeNull();
      expect(router.url).toBe(`/login?motivo=sessao&volta=${encodeURIComponent(url)}`);
      http.match(() => true).filter((x) => !x.cancelled).forEach((x) => x.flush([]));
    });
  }

  it('PESSOAL com a URL digitada: 404 da API vira mensagem na tela, sem travar em Carregando', async () => {
    configurar(true);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento');
    h.detectChanges();
    await esperar();
    const http = TestBed.inject(HttpTestingController);
    http
      .expectOne('/api/atendimento/conversas?limite=50')
      .flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
    http.match(() => true).filter((x) => !x.cancelled).forEach((x) => x.flush(x.request.url === '/api/status' ? status() : []));
    await esperar();
    h.detectChanges();
    const tela = (h.routeNativeElement as HTMLElement).textContent ?? '';
    expect(tela).not.toContain('Carregando conversas');
    expect((h.routeNativeElement as HTMLElement).querySelector('[role="alert"]')).not.toBeNull();
  });
  it('id inválido pela URL (/atendimento/numeros/x%40y, via redirecionamento): erro na tela e nenhuma chamada com o id cru', async () => {
    configurar(true);
    const http = TestBed.inject(HttpTestingController);
    const h = await RouterTestingHarness.create();
    const nav = h.navigateByUrl('/atendimento/numeros/x%40y');
    await esperar();
    http.match('/api/status').forEach((r) => r.flush(status({ perfil: 'ATENDIMENTO' })));
    await nav;
    h.detectChanges();
    await esperar();
    h.detectChanges();
    http.expectNone((r) => /\/api\/atendimento\/numeros\/[^/]*[^0-9/][^/]*\/config/.test(r.url));
    http.expectNone((r) => /x%40y|x@y/.test(r.urlWithParams));
    expect((h.routeNativeElement as HTMLElement).textContent ?? '').toContain('Número inválido');
    http.match(() => true).filter((x) => !x.cancelled).forEach((x) => x.flush([]));
  });

  for (const url of ['/atendimento/abc', '/atendimento/-1']) {
    it(`id inválido pela URL (${url}): erro na tela e nenhuma chamada com o id cru`, async () => {
      configurar(true);
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl(url);
      h.detectChanges();
      await esperar();
      h.detectChanges();
      const http = TestBed.inject(HttpTestingController);
      http.expectNone((r) => /\/api\/atendimento\/(conversas|numeros)\/[^/]*[^0-9/]/.test(r.url));
      const tela = (h.routeNativeElement as HTMLElement).textContent ?? '';
      expect(tela).toMatch(/Conversa inválida|Número inválido/);
      http.match(() => true).filter((x) => !x.cancelled).forEach((x) => x.flush(x.request.url === '/api/status' ? status() : []));
    });
  }
});
