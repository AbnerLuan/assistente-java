// Spec 10: guards de perfil nas rotas reais (app.routes). Ataque: deep links de Agentes, Serviços e
// Custos (e filhas) no ATENDIMENTO caem em /atendimento e abrem no PESSOAL (CA10.3); '' e URL
// inexistente vão para a tela de cada perfil (CA10.4); o guard espera o /api/status em vez de
// decidir pelo PESSOAL enquanto carrega; não trava para sempre (status que dá erro depois, 401 que
// derruba a sessão enquanto espera, status que não responde até o próximo polling); nenhum laço de
// redirect; /login e /entrar (spec 09) fora dos guards; troca de sessão na mesma aba não usa o
// perfil da sessão anterior; perfil ausente, null ou desconhecido não trava a navegação.
// Sem outlet: só o roteamento e os guards rodam (nenhuma página é criada).
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Location } from '@angular/common';
import { provideLocationMocks } from '@angular/common/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { NavigationEnd, NavigationStart, Router, provideRouter } from '@angular/router';
import { routes } from '../app.routes';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { soPessoalGuard, telaInicialGuard } from './perfil.guard';
import { StatusService } from './status.service';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

type Resposta = 'PESSOAL' | 'ATENDIMENTO' | 'pendente' | 500 | 401 | 0 | Record<string, unknown>;

function status(perfil: unknown, extra: Record<string, unknown> = {}): Record<string, unknown> {
  const s: Record<string, unknown> = {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    ...extra,
  };
  if (perfil !== undefined) s['perfil'] = perfil;
  return s;
}

let http: HttpTestingController;
let resposta: Resposta;
let pedidosStatus: number;

function configurar(opcoes: { sessao?: boolean } = {}): void {
  localStorage.clear();
  if (opcoes.sessao !== false) {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  }
  resposta = 'pendente';
  pedidosStatus = 0;
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes),
      provideLocationMocks(),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function servirStatus(): void {
  if (resposta === 'pendente') return;
  for (const r of http.match('/api/status')) {
    if (r.cancelled) continue;
    pedidosStatus++;
    if (resposta === 'PESSOAL' || resposta === 'ATENDIMENTO') r.flush(status(resposta));
    else if (resposta === 0) r.error(new ProgressEvent('error'), { status: 0, statusText: '' });
    else if (resposta === 401) {
      r.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    } else if (resposta === 500) r.flush('x', { status: 500, statusText: 'ISE' });
    else r.flush(resposta);
  }
}

async function bombear(voltas = 6): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    app.tick();
    servirStatus();
    await new Promise((r) => setTimeout(r, 0));
  }
  app.tick();
}

// Navega e bombeia até a navegação terminar (ou desistir em `voltas`).
async function navegar(url: string, voltas?: number): Promise<{ terminou: boolean; ok?: boolean }> {
  const router = TestBed.inject(Router);
  const estado: { terminou: boolean; ok?: boolean } = { terminou: false };
  void router.navigateByUrl(url).then(
    (ok) => {
      estado.terminou = true;
      estado.ok = ok;
    },
    () => (estado.terminou = true),
  );
  // Sem `voltas`: espera a navegação terminar pelo relógio (os chunks lazy demoram mais com a
  // suíte inteira), com limite generoso. Com `voltas`: o teste quer conferir que ela NÃO termina.
  if (voltas === undefined) {
    const limite = Date.now() + LIMITE_ESPERA_MS;
    while (!estado.terminou && Date.now() < limite) await bombear(1);
  } else {
    for (let i = 0; i < voltas && !estado.terminou; i++) await bombear(1);
  }
  await bombear(2);
  return estado;
}

const LIMITE_ESPERA_MS = 15_000;

// Bombeia até a URL chegar e a navegação acabar (ou o limite): a mesma conferência de antes, sem
// contar voltas.
async function ateUrl(esperada: string): Promise<void> {
  const router = TestBed.inject(Router);
  const limite = Date.now() + LIMITE_ESPERA_MS;
  while ((router.url !== esperada || router.currentNavigation()) && Date.now() < limite) await bombear(1);
  await bombear(2);
}

function url(): string {
  return TestBed.inject(Router).url;
}

afterEach(() => localStorage.clear());

// -------------------------------------------------------------------------------------------
describe('Spec 10: configuração das rotas', () => {
  const pai = () => routes.find((r) => r.path === '' && r.children)!;
  const filha = (p: string) => pai().children!.find((r) => r.path === p)!;

  it('agentes, servicos e custos têm o soPessoalGuard na rota pai (as filhas herdam)', () => {
    for (const p of ['agentes', 'servicos', 'custos']) {
      expect(filha(p).canActivate, p).toContain(soPessoalGuard);
    }
  });

  it("'' e '**' usam o telaInicialGuard, e as rotas comuns e do atendimento não têm guard de perfil", () => {
    expect(filha('').canActivate).toContain(telaInicialGuard);
    expect(filha('**').canActivate).toContain(telaInicialGuard);
    for (const p of [
      'conversas',
      'numeros',
      'docs',
      'atendimento',
      'atendimento/aguardando',
      'atendimento/sombra',
    ]) {
      const r = filha(p);
      expect(r, p).toBeDefined();
      expect(r.canActivate ?? [], p).not.toContain(soPessoalGuard);
      expect(r.canActivate ?? [], p).not.toContain(telaInicialGuard);
    }
  });

  it('/login e /entrar (spec 09) ficam fora do Shell e de qualquer guard', () => {
    for (const p of ['login', 'entrar']) {
      const r = routes.find((x) => x.path === p)!;
      expect(r, p).toBeDefined();
      expect(r.canActivate, p).toBeUndefined();
      expect(r.canActivateChild, p).toBeUndefined();
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: CA10.3 deep links por perfil', () => {
  const URLS = ['/agentes', '/agentes/3', '/agentes/novo', '/servicos', '/servicos/novo', '/servicos/1', '/custos'];

  for (const u of URLS) {
    it(`CA10.3 ATENDIMENTO: ${u} termina em /atendimento`, async () => {
      configurar();
      resposta = 'ATENDIMENTO';
      const r = await navegar(u);
      expect(r.terminou).toBe(true);
      expect(url()).toBe('/atendimento');
    });

    it(`CA10.3 PESSOAL: ${u} abre normalmente`, async () => {
      configurar();
      resposta = 'PESSOAL';
      const r = await navegar(u);
      expect(r).toEqual({ terminou: true, ok: true });
      expect(url()).toBe(u);
    });
  }

  it('CA10.3 ATENDIMENTO: query e fragmento no deep link não furam o guard', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    await navegar('/agentes/3?aba=prompt#x');
    expect(url()).toBe('/atendimento');
    await navegar('/custos?de=2026-01-01');
    expect(url()).toBe('/atendimento');
  });

  it('CA10.3 ATENDIMENTO: navegar entre filhas (/agentes/novo dentro de /agentes) também não passa', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    await navegar('/conversas');
    expect(url()).toBe('/conversas');
    for (const u of ['/agentes/novo', '/agentes/3', '/servicos/1', '/custos']) {
      await navegar(u);
      expect(url(), u).toBe('/atendimento');
    }
  });

  it('CA10.3 ATENDIMENTO: as rotas comuns e as do atendimento abrem sem redirecionar', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    for (const u of ['/conversas', '/conversas/7', '/numeros', '/docs', '/atendimento/aguardando', '/atendimento/12']) {
      const r = await navegar(u);
      expect(r.ok, u).toBe(true);
      expect(url(), u).toBe(u);
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: CA10.4 rota inicial e coringa', () => {
  // Spec 14: no ATENDIMENTO a tela inicial é a Visão geral para quem pode vê-la (aqui, sem /api/eu,
  // a sessão pode tudo).
  for (const [perfil, destino] of [
    ['ATENDIMENTO', '/atendimento/indicadores'],
    ['PESSOAL', '/conversas'],
  ] as const) {
    for (const u of ['/', '']) {
      it(`CA10.4 ${perfil}: "${u}" vai para ${destino}`, async () => {
        configurar();
        resposta = perfil;
        const r = await navegar(u);
        expect(r.terminou).toBe(true);
        expect(url()).toBe(destino);
      });
    }
    // Spec U3, D11 (CAU3.7): endereço que não existe não volta em silêncio para a tela inicial; fica onde está e a rota curinga mostra "Página não encontrada"
    for (const u of ['/rota-que-nao-existe', '/a/b/c', '/%F0%9F%8E%89', '/agentes-x', '/docs/../nada']) {
      it(`CAU3.7 ${perfil}: "${u}" não vai para ${destino} (fica no endereço, na curinga da página não encontrada)`, async () => {
        configurar();
        resposta = perfil;
        const r = await navegar(u);
        expect(r.terminou).toBe(true);
        expect(url()).toBe(u);
        expect(url()).not.toBe(destino);
      });
    }
  }

  it('nenhum laço de redirect: no máximo a navegação original e um redirecionamento', async () => {
    for (const [perfil, u] of [
      ['ATENDIMENTO', '/'],
      ['ATENDIMENTO', '/nao-existe'],
      ['ATENDIMENTO', '/agentes/3'],
      ['PESSOAL', '/'],
      ['PESSOAL', '/nao-existe'],
    ] as const) {
      TestBed.resetTestingModule();
      configurar();
      resposta = perfil;
      const router = TestBed.inject(Router);
      let inicios = 0;
      let fins = 0;
      const sub = router.events.subscribe((e) => {
        if (e instanceof NavigationStart) inicios++;
        if (e instanceof NavigationEnd) fins++;
      });
      await navegar(u);
      // Depois de terminar, mais voltas não disparam navegação nova
      await bombear(10);
      sub.unsubscribe();
      expect(inicios, `${perfil} ${u}`).toBeLessThanOrEqual(2);
      expect(fins, `${perfil} ${u}`).toBe(1);
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: o guard espera o status', () => {
  it('com o status carregando, /agentes não abre (não decide pelo PESSOAL) e cai em /atendimento quando chega', async () => {
    configurar();
    const r = navegar('/agentes', 15);
    const fim = await r;
    expect(fim.terminou).toBe(false);
    expect(url()).not.toBe('/agentes');
    resposta = 'ATENDIMENTO';
    await ateUrl('/atendimento');
    expect(url()).toBe('/atendimento');
  });

  it("com o status carregando, '' não vai para /agentes antes da resposta", async () => {
    configurar();
    const fim = await navegar('/', 15);
    expect(fim.terminou).toBe(false);
    expect(url()).not.toBe('/agentes');
    resposta = 'ATENDIMENTO';
    await ateUrl('/atendimento/indicadores');
    expect(url()).toBe('/atendimento/indicadores');
  });

  it('o mesmo, com PESSOAL: espera e depois abre /agentes/3', async () => {
    configurar();
    const fim = await navegar('/agentes/3', 15);
    expect(fim.terminou).toBe(false);
    resposta = 'PESSOAL';
    await ateUrl('/agentes/3');
    expect(url()).toBe('/agentes/3');
  });

  it('rotas sem guard de perfil não esperam o status (/docs, /conversas, /numeros abrem já)', async () => {
    configurar();
    for (const u of ['/docs', '/conversas', '/numeros', '/atendimento']) {
      const fim = await navegar(u);
      expect(fim, u).toEqual({ terminou: true, ok: true });
      expect(url()).toBe(u);
    }
  });

  it('/login e /entrar abrem com sessão e status pendente, sem esperar o status', async () => {
    configurar();
    for (const u of ['/login', '/entrar']) {
      const fim = await navegar(u);
      expect(fim, u).toEqual({ terminou: true, ok: true });
      expect(url()).toBe(u);
    }
  });

  it('sem sessão, /agentes e "" vão para /login sem pedir o status', async () => {
    configurar({ sessao: false });
    for (const u of ['/agentes', '/', '/custos']) {
      await navegar(u);
      expect(url(), u).toBe('/login');
    }
    http.expectNone('/api/status');
  });

  it('Spec Z, E14: sem sessão, um endereço que não existe fica onde está (a "Página não encontrada" pública), sem ir ao login nem pedir o status', async () => {
    configurar({ sessao: false });
    for (const u of ['/nao-existe', '/agente/um', '/qualquer/coisa/aqui']) {
      await navegar(u);
      expect(url(), u).toBe(u);
      expect(TestBed.inject(Router).routerState.snapshot.root.firstChild?.title, u).toBe('Página não encontrada');
    }
    http.expectNone('/api/status');
  });

  it('status já conhecido: decide na hora, sem pedir o status de novo', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    await navegar('/');
    expect(url()).toBe('/atendimento/indicadores');
    const antes = pedidosStatus;
    expect(antes).toBe(1);
    await navegar('/servicos/novo');
    expect(url()).toBe('/atendimento');
    await navegar('/');
    expect(url()).toBe('/atendimento/indicadores');
    expect(pedidosStatus).toBe(antes);
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: o guard não trava para sempre', () => {
  for (const erro of [500, 0] as const) {
    it(`status pendente que dá erro ${erro} depois: a navegação termina (como PESSOAL)`, async () => {
      configurar();
      const fim = await navegar('/', 10);
      expect(fim.terminou).toBe(false);
      resposta = erro;
      await ateUrl('/conversas');
      expect(url()).toBe('/conversas');
      // e o /agentes do PESSOAL abre com o status em erro
      await navegar('/custos');
      expect(url()).toBe('/custos');
    });
  }

  it('401 no status enquanto o guard espera: sessão limpa e /login', async () => {
    configurar();
    const fim = await navegar('/agentes/3', 10);
    expect(fim.terminou).toBe(false);
    resposta = 401;
    await ateUrl('/login?motivo=sessao&volta=%2F');
    expect(url()).toBe('/login?motivo=sessao&volta=%2F');
    expect(localStorage.getItem('assistente.token')).toBeNull();
    // Nada volta a navegar sozinho depois
    await bombear(10);
    expect(url()).toBe('/login?motivo=sessao&volta=%2F');
  });

  it('sair (logout) enquanto o guard espera: termina em /login e não volta para /agentes', async () => {
    configurar();
    await navegar('/', 10);
    TestBed.inject(AuthService).sair();
    await ateUrl('/login');
    expect(url()).toBe('/login');
    resposta = 'PESSOAL';
    await bombear(10);
    expect(url()).toBe('/login');
  });

  it('status que nunca responde: o polling de 30 s pede de novo e a resposta nova destrava', async () => {
    vi.useFakeTimers();
    try {
      configurar();
      const router = TestBed.inject(Router);
      const app = TestBed.inject(ApplicationRef);
      let terminou = false;
      void router.navigateByUrl('/agentes').finally(() => (terminou = true));
      for (let i = 0; i < 5; i++) {
        app.tick();
        await vi.advanceTimersByTimeAsync(5);
      }
      expect(terminou).toBe(false);
      const primeiro = http.match('/api/status');
      expect(primeiro.length).toBe(1);
      await vi.advanceTimersByTimeAsync(30_000);
      app.tick();
      expect(primeiro[0].cancelled).toBe(true);
      const segundo = http.match('/api/status');
      expect(segundo.length).toBe(1);
      segundo[0].flush(status('ATENDIMENTO'));
      for (let i = 0; i < 5 && !terminou; i++) {
        app.tick();
        await vi.advanceTimersByTimeAsync(5);
      }
      expect(router.url).toBe('/atendimento');
    } finally {
      vi.useRealTimers();
    }
  });

  it('sessão que vence enquanto o guard espera: o próximo polling leva 401 e vai para /login', async () => {
    vi.useFakeTimers();
    try {
      vi.setSystemTime(new Date('2026-10-17T12:00:00Z'));
      // Sessão que vence em 10 s, com o pedido do status pendurado
      localStorage.clear();
      localStorage.setItem('assistente.token', 'tok');
      localStorage.setItem('assistente.expira_em', '2026-10-17T12:00:10Z');
      TestBed.configureTestingModule({
        providers: [
          provideRouter(routes),
          provideLocationMocks(),
          provideHttpClient(withInterceptors([authInterceptor])),
          provideHttpClientTesting(),
        ],
      });
      http = TestBed.inject(HttpTestingController);
      const router = TestBed.inject(Router);
      const app = TestBed.inject(ApplicationRef);
      let terminou = false;
      void router.navigateByUrl('/servicos/novo').finally(() => (terminou = true));
      for (let i = 0; i < 5; i++) {
        app.tick();
        await vi.advanceTimersByTimeAsync(5);
      }
      expect(terminou).toBe(false);
      // Vence com o pedido pendurado; o backend recusa o próximo
      await vi.advanceTimersByTimeAsync(30_000);
      app.tick();
      for (const r of http.match('/api/status')) {
        if (!r.cancelled) {
          r.flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
        }
      }
      for (let i = 0; i < 5; i++) {
        app.tick();
        await vi.advanceTimersByTimeAsync(5);
      }
      expect(router.url).toBe('/login?motivo=sessao&volta=%2F');
      expect(localStorage.getItem('assistente.token')).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: perfil ausente, null ou desconhecido', () => {
  for (const [nome, corpo] of [
    ['ausente', status(undefined)],
    ['null', status(null)],
    ['desconhecido', status('EMPRESA')],
    ['minúsculo', status('atendimento')],
    ['número', status(2)],
    ['objeto', status({ valor: 'ATENDIMENTO' })],
    ['com espaço', status(' ATENDIMENTO ')],
  ] as const) {
    it(`perfil ${nome}: '' e /agentes terminam (sem travar nem tratar como ATENDIMENTO)`, async () => {
      configurar();
      resposta = corpo as Qualquer;
      const a = await navegar('/');
      expect(a.terminou).toBe(true);
      expect(url()).toBe('/conversas');
      const b = await navegar('/custos');
      expect(b.terminou).toBe(true);
      expect(url()).toBe('/custos');
    });
  }

  // 200 com corpo que não é objeto (proxy, corpo vazio): o guard não pode esperar para sempre.
  for (const [nome, corpo] of [
    ['string', 'ok'],
    ['string vazia', ''],
    ['lista vazia', []],
    ['lista com um status dentro', [{ perfil: 'ATENDIMENTO' }]],
    ['null (corpo vazio)', null],
    ['0', 0],
    ['false', false],
    ['número', 42],
    ['true', true],
  ] as const) {
    it(`corpo do status ${nome} com 200: '' termina a navegação (não trava o guard)`, async () => {
      configurar();
      const router = TestBed.inject(Router);
      let terminou = false;
      void router.navigateByUrl('/').finally(() => (terminou = true));
      const limite = Date.now() + LIMITE_ESPERA_MS;
      while (!terminou && Date.now() < limite) {
        TestBed.inject(ApplicationRef).tick();
        for (const r of http.match('/api/status')) r.flush(corpo as Qualquer);
        await new Promise((r) => setTimeout(r, 0));
      }
      expect(terminou, `corpo ${JSON.stringify(corpo)}`).toBe(true);
      // Conta como erro (nada de "status" falso): o guard decide como no erro, PESSOAL
      const st = TestBed.inject(StatusService);
      expect(st.erro()).toBe(true);
      expect(st.status()).toBeNull();
      expect(router.url).toBe('/conversas');
    });
  }
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: troca de perfil na mesma aba', () => {
  it('logout no ATENDIMENTO e login numa sessão PESSOAL: o guard não usa o perfil antigo', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    await navegar('/');
    expect(url()).toBe('/atendimento/indicadores');
    const auth = TestBed.inject(AuthService);
    auth.sair();
    await bombear(5);
    expect(url()).toBe('/login');
    expect(TestBed.inject(StatusService).status()).toBeNull();

    // Login de novo; agora a instalação responde PESSOAL
    resposta = 'pendente';
    auth.login('senha').subscribe();
    http.expectOne('/api/auth/login').flush({
      token: 'tok2',
      expira_em: new Date(Date.now() + 3_600_000).toISOString(),
    });
    const fim = await navegar('/', 10);
    // Ainda sem resposta do status novo: não pode ter decidido com o ATENDIMENTO antigo
    expect(fim.terminou).toBe(false);
    expect(url()).not.toBe('/atendimento');
    expect(url()).not.toBe('/atendimento/indicadores');
    resposta = 'PESSOAL';
    await ateUrl('/conversas');
    expect(url()).toBe('/conversas');
    await navegar('/custos');
    expect(url()).toBe('/custos');
  });

  it('o contrário: PESSOAL, logout, login com ATENDIMENTO, e /agentes passa a cair em /atendimento', async () => {
    configurar();
    resposta = 'PESSOAL';
    await navegar('/agentes');
    expect(url()).toBe('/agentes');
    const auth = TestBed.inject(AuthService);
    auth.sair();
    await bombear(5);
    resposta = 'pendente';
    auth.login('senha').subscribe();
    http.expectOne('/api/auth/login').flush({
      token: 'tok2',
      expira_em: new Date(Date.now() + 3_600_000).toISOString(),
    });
    const fim = await navegar('/agentes', 10);
    expect(fim.terminou).toBe(false);
    expect(url()).not.toBe('/agentes');
    resposta = 'ATENDIMENTO';
    await ateUrl('/atendimento');
    expect(url()).toBe('/atendimento');
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 10: histórico do navegador', () => {
  it('deep link /agentes no ATENDIMENTO: voltar não cai de novo em /agentes', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    await navegar('/agentes');
    expect(url()).toBe('/atendimento');
    const location = TestBed.inject(Location);
    expect(location.path()).toBe('/atendimento');
  });

  it('dentro do painel (de /conversas para /agentes) no ATENDIMENTO: voltar retorna a /conversas', async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    const router = TestBed.inject(Router);
    // Sem componente raiz o bootstrap não roda: liga o popstate do Router como o
    // initialNavigation() faria, para o Voltar mover o Router de verdade.
    router.setUpLocationChangeListener();
    let inicios = 0;
    router.events.subscribe((e) => {
      if (e instanceof NavigationStart) inicios++;
    });
    await navegar('/docs');
    await navegar('/conversas');
    expect(url()).toBe('/conversas');
    await navegar('/agentes');
    expect(url()).toBe('/atendimento');
    const location = TestBed.inject(Location);
    const antes = inicios;
    location.back();
    await bombear(10);
    // O Voltar gerou uma navegação do Router (e só uma) até /conversas
    expect(inicios - antes).toBe(1);
    expect(location.path()).toBe('/conversas');
    expect(url()).toBe('/conversas');
    // E mais um Voltar chega a /docs: nenhuma entrada foi apagada
    location.back();
    await ateUrl('/docs');
    expect(url()).toBe('/docs');
  });

  // O login (e o /entrar) navegam para '' depois de entrar: o /login sai do histórico.
  it("depois do login, '' no ATENDIMENTO: Voltar não volta ao /login nem entra em laço", async () => {
    configurar();
    resposta = 'ATENDIMENTO';
    const router = TestBed.inject(Router);
    router.setUpLocationChangeListener();
    await navegar('/login');
    expect(url()).toBe('/login');
    await navegar('/');
    expect(url()).toBe('/atendimento/indicadores');
    let inicios = 0;
    const sub = router.events.subscribe((e) => {
      if (e instanceof NavigationStart) inicios++;
    });
    TestBed.inject(Location).back();
    await bombear(15);
    sub.unsubscribe();
    expect(inicios).toBeLessThanOrEqual(2);
    expect(url()).not.toBe('/login');
    expect(url()).toBe('/atendimento/indicadores');
  });
});
