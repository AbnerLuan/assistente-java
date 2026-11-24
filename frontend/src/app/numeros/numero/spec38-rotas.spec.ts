// Spec 38, CA38.5 (e a D3/permissões): a rota antiga /atendimento/numeros/:id redireciona para
// /numeros/:id/quem-responde; as rotas novas existem uma por aba; quem tinha o acesso antigo à config
// (conversas + config) abre a página sem precisar da função Números. Rotas reais do app, API simulada.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { routes } from '../../app.routes';
import { Eu, FuncaoPainel, Status } from '../../core/api';
import { authInterceptor } from '../../core/auth.interceptor';
import { EuService } from '../../core/eu.service';
import { StatusService } from '../../core/status.service';
import { cfg, num, resumo } from '../../test/pagina-numero';

let http: HttpTestingController;

function status(perfil: string): Status {
  return {
    evolution: { estado: 'open' },
    conversas: { total: 1, autorizadas: 1, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil,
  } as Status;
}

function usuario(permissoes: Partial<Record<FuncaoPainel, 'ver' | 'editar'>>): Eu {
  return { tipo: 'usuario', id: 9, login: 'gestor', nome: 'Gestor', trocar_senha: false, permissoes } as unknown as Eu;
}

function configurar(perfil = 'ATENDIMENTO', eu: Eu | 'master' = 'master', comToken = true): void {
  localStorage.clear();
  if (comToken) {
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  }
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes, withComponentInputBinding(), withRouterConfig({ paramsInheritanceStrategy: 'always' })),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(StatusService).status.set(status(perfil));
  if (eu === 'master') TestBed.inject(EuService).definirMaster();
  else TestBed.inject(EuService).eu.set(eu);
}

async function esperar(vezes = 6): Promise<void> {
  for (let i = 0; i < vezes; i++) await new Promise((r) => setTimeout(r, 0));
}

// Responde o que a página pede; o resto fica sem resposta (a tela não depende dele)
function responder(id = 5): void {
  for (let volta = 0; volta < 3; volta++) {
    http.match((r) => r.method === 'GET' && r.url === '/api/status').forEach((r) => r.flush(status('ATENDIMENTO')));
    http.match((r) => r.method === 'GET' && r.url === '/api/numeros').forEach((r) => r.flush([num(id, 'Loja Centro')]));
    http
      .match((r) => r.method === 'GET' && r.url === `/api/atendimento/numeros/${id}/config`)
      .forEach((r) => r.flush(cfg({ numero_id: id })));
    http
      .match((r) => r.method === 'GET' && r.url === '/api/atendimento/numeros/resumo')
      .forEach((r) => r.flush([resumo(id)]));
    http.match((r) => r.method === 'GET' && r.url.endsWith('/grupos')).forEach((r) => r.flush([]));
    http.match((r) => r.method === 'GET' && r.url.endsWith('/bloqueios')).forEach((r) => r.flush([]));
    http.match((r) => r.method === 'GET' && r.url === '/api/atendimento/conversas').forEach((r) => r.flush([]));
  }
}

async function abrir(url: string): Promise<{ h: RouterTestingHarness; router: Router }> {
  const h = await RouterTestingHarness.create();
  const router = TestBed.inject(Router);
  void router.navigateByUrl(url);
  for (let i = 0; i < 12 && (router.currentNavigation() || !router.navigated); i++) await esperar(1);
  await esperar();
  responder();
  await esperar();
  h.detectChanges();
  responder();
  await esperar();
  h.detectChanges();
  return { h, router };
}

const raiz = (h: RouterTestingHarness) => h.routeNativeElement as HTMLElement;

afterEach(() => {
  localStorage.clear();
});

describe('CA38.5 rota antiga e rotas novas', () => {
  it('CA38.5 /atendimento/numeros/5 redireciona para /numeros/5/quem-responde e mostra a aba', async () => {
    configurar();
    const { h, router } = await abrir('/atendimento/numeros/5');
    expect(router.url).toBe('/numeros/5/quem-responde');
    expect(raiz(h).querySelector('#aba-quem-responde-form')).not.toBeNull();
    expect(raiz(h).querySelector('#numero-aba-quem-responde')?.getAttribute('aria-selected')).toBe('true');
  });

  it('CA38.5 o redirecionamento cai na aba mesmo com query e fragmento na rota antiga', async () => {
    configurar();
    const { router } = await abrir('/atendimento/numeros/5?origem=lista#topo');
    expect(router.url.startsWith('/numeros/5/quem-responde')).toBe(true);
  });

  it('CA38.5 /numeros/5 abre o Resumo e cada aba tem a URL dela', async () => {
    configurar();
    for (const [url, aba, form] of [
      ['/numeros/5', 'resumo', null],
      ['/numeros/5/conexao', 'conexao', null],
      ['/numeros/5/quem-responde', 'quem-responde', '#aba-quem-responde-form'],
      ['/numeros/5/limites', 'limites', '#aba-limites-form'],
      ['/numeros/5/horario', 'horario', '#aba-horario-form'],
      ['/numeros/5/equipe', 'equipe', '#aba-equipe-form'],
      ['/numeros/5/contatos', 'contatos', null],
    ] as const) {
      TestBed.resetTestingModule();
      configurar();
      const { h, router } = await abrir(url);
      expect(router.url, url).toBe(url);
      expect(raiz(h).querySelector(`#numero-aba-${aba}`)?.getAttribute('aria-selected'), url).toBe('true');
      if (form) expect(raiz(h).querySelector(form), url).not.toBeNull();
    }
  });

  it('CA38.5 a aba Comandos só existe no número de comandos; num número de atendimento volta ao Resumo', async () => {
    configurar();
    const { router } = await abrir('/numeros/5/comandos');
    expect(router.url).toBe('/numeros/5');
  });

  it('CA38.5 uma aba que não existe (/numeros/5/xyz) não derruba nem abre outra página', async () => {
    configurar();
    const { h, router } = await abrir('/numeros/5/xyz');
    // Cai na tela inicial ou fica sem aba selecionada, mas nunca com erro e sem chamar a API com "xyz"
    expect(router.url).not.toContain('xyz/xyz');
    expect(raiz(h).querySelector('[aria-selected="true"]')?.getAttribute('data-aba') ?? 'nenhuma').not.toBe('xyz');
    http.expectNone((r) => r.url.includes('xyz'));
  });

  it('CA38.5 id inválido na rota antiga (abc): vai para a página, que mostra "Número inválido" sem chamar a API com o id', async () => {
    configurar();
    const { h, router } = await abrir('/atendimento/numeros/abc');
    expect(router.url).toBe('/numeros/abc/quem-responde');
    expect(raiz(h).textContent).toContain('Número inválido');
    http.expectNone((r) => /\/numeros\/abc/.test(r.url));
  });

  it('CA38.5 sem token: a rota antiga e as novas vão para /login sem chamar a API', async () => {
    for (const url of ['/atendimento/numeros/5', '/numeros/5', '/numeros/5/conexao']) {
      TestBed.resetTestingModule();
      configurar('ATENDIMENTO', 'master', false);
      const router = TestBed.inject(Router);
      await router.navigateByUrl(url);
      expect(router.url, url).toBe('/login');
      http.expectNone((r) => r.url.startsWith('/api/atendimento'));
    }
  });

  it('CA38.5 no PESSOAL a página do número não existe: /numeros/5 volta para a lista', async () => {
    configurar('PESSOAL');
    const router = TestBed.inject(Router);
    void router.navigateByUrl('/numeros/5');
    for (let i = 0; i < 12 && (router.currentNavigation() || !router.navigated); i++) await esperar(1);
    await esperar();
    expect(router.url).toBe('/numeros');
    http.expectNone((r) => r.url.startsWith('/api/atendimento/numeros/5'));
  });
});

describe('CA38.5 permissões: quem tinha a config pela engrenagem continua abrindo', () => {
  // O caso do revisor: usuário com atendimento_conversas + atendimento_config, sem a função Números, abre a
  // página pela engrenagem (/numeros/5/quem-responde) e por um link antigo (/atendimento/numeros/5).
  it('CA38.5 conversas + config, sem Números: abre /numeros/5/quem-responde (engrenagem)', async () => {
    configurar('ATENDIMENTO', usuario({ atendimento_conversas: 'ver', atendimento_config: 'editar' }));
    const { h, router } = await abrir('/numeros/5/quem-responde');
    expect(router.url).toBe('/numeros/5/quem-responde');
    expect(raiz(h).querySelector('#aba-quem-responde-form')).not.toBeNull();
  });

  it('CA38.5 conversas + config, sem Números: o link antigo /atendimento/numeros/5 chega à mesma aba', async () => {
    configurar('ATENDIMENTO', usuario({ atendimento_conversas: 'ver', atendimento_config: 'ver' }));
    const { h, router } = await abrir('/atendimento/numeros/5');
    expect(router.url).toBe('/numeros/5/quem-responde');
    expect(raiz(h).querySelector('#aba-quem-responde-form')).not.toBeNull();
  });

  it('CA38.5 conversas + bloqueios (sem config e sem Números): abre a página na aba Contatos', async () => {
    configurar('ATENDIMENTO', usuario({ atendimento_conversas: 'ver', atendimento_bloqueios: 'editar' }));
    const { h, router } = await abrir('/numeros/5/contatos');
    expect(router.url).toBe('/numeros/5/contatos');
    expect(raiz(h).querySelector('#titulo-bloqueios')).not.toBeNull();
  });

  it('CA38.5 sem Números a aba Conexão é barrada e a lista /numeros também', async () => {
    configurar('ATENDIMENTO', usuario({ atendimento_conversas: 'ver', atendimento_config: 'editar' }));
    const { router } = await abrir('/numeros/5/conexao');
    expect(router.url).not.toBe('/numeros/5/conexao');
    TestBed.resetTestingModule();
    configurar('ATENDIMENTO', usuario({ atendimento_conversas: 'ver', atendimento_config: 'editar' }));
    const outra = await abrir('/numeros');
    expect(outra.router.url).not.toBe('/numeros');
  });

  it('CA38.5 sem nenhuma das funções da config (só atendimento_fila): a página é barrada', async () => {
    configurar('ATENDIMENTO', usuario({ atendimento_fila: 'ver' }));
    const { router } = await abrir('/numeros/5/quem-responde');
    expect(router.url).not.toBe('/numeros/5/quem-responde');
    http.expectNone((r) => r.url === '/api/atendimento/numeros/5/config');
  });

  it('CA38.5 com a função Números e sem config: abre a página (Resumo/Conexão), sem pedir a configuração', async () => {
    configurar('ATENDIMENTO', usuario({ numeros: 'ver' }));
    const { h, router } = await abrir('/numeros/5/conexao');
    expect(router.url).toBe('/numeros/5/conexao');
    expect(raiz(h).querySelector('#conexao-titulo')).not.toBeNull();
    http.expectNone((r) => r.url === '/api/atendimento/numeros/5/config');
  });

  it('CA38.5 a aba Quem responde exige atendimento_config: só com Números não abre', async () => {
    configurar('ATENDIMENTO', usuario({ numeros: 'ver' }));
    const { router } = await abrir('/numeros/5/quem-responde');
    expect(router.url).not.toBe('/numeros/5/quem-responde');
  });
});
