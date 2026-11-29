// Spec 40, CA40.1 (aviso de sessão no Shell) e D9 (topo a 360 px): o estado do WhatsApp é uma tag curta, as
// pendentes viram link para Conversas filtradas, e "Continuar conectado" leva ao login com a tela de origem.
// Shell real; API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService, NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { ConversasListaPage } from '../conversas/conversas-lista.page';
import { estabilizar as estabilizarComum, master, sessaoGravada, texto, usuario } from '../test/spec40';
import { Shell } from './shell';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}
class AguardandoFalso {
  readonly temFila = signal(false);
  readonly total = signal(0);
  readonly acompanhar = vi.fn();
}

let falso: StatusFalso;
let http: HttpTestingController;
let original: typeof window.matchMedia | undefined;

function largura(estreita: boolean): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({ matches: estreita, media, addEventListener: () => undefined, removeEventListener: () => undefined }),
  });
}

function status(perfil: string, estado = 'open', pendentes = 1, extra: Partial<Status> = {}): Status {
  return {
    evolution: { estado },
    conversas: { total: 3, autorizadas: 2, pendentes },
    ultima_mensagem_em: null,
    perfil,
    ...extra,
  } as unknown as Status;
}

function configurar(expiraEmMs = Date.now() + 3_600_000): void {
  sessaoGravada(expiraEmMs);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: 'conversas', component: ConversasListaPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

beforeEach(() => {
  original = window.matchMedia;
  falso = new StatusFalso();
  largura(false);
});

afterEach(() => {
  localStorage.clear();
  document.querySelectorAll('app-shell').forEach((e) => e.remove());
  if (original) Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
  else delete (window as unknown as Record<string, unknown>)['matchMedia'];
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(eu: Eu, s: Status, url = '/'): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(s);
  await TestBed.inject(Router).navigateByUrl(url);
  const f = TestBed.createComponent(Shell);
  document.body.appendChild(f.nativeElement as HTMLElement);
  await estabilizar(f);
  return f;
}

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const tagWhats = (f: ComponentFixture<unknown>) => raiz(f).querySelector<HTMLElement>('header [data-estado]');

// Texto que se vê (sem o que é só para leitor de tela)
function visivel(e: Element | null): string {
  if (!e) return '';
  const c = e.cloneNode(true) as HTMLElement;
  c.querySelectorAll('.otz-sr-only').forEach((x) => x.remove());
  return texto(c);
}

describe('D9 / CA40.11 topo: estado do WhatsApp como tag curta', () => {
  const casos: [string, string, string][] = [
    ['open', 'WhatsApp ok', 'WhatsApp conectado'],
    ['close', 'WhatsApp fora', 'WhatsApp desconectado'],
    ['indisponivel', 'WhatsApp fora', 'serviço de conexão indisponível'],
    ['connecting', 'WhatsApp conectando', 'WhatsApp conectando'],
  ];
  for (const [estado, curto, longo] of casos) {
    for (const estreita of [false, true]) {
      it(`${estado} (${estreita ? '360 px' : '1440 px'}): "${curto}", estado longo no title e para o leitor de tela`, async () => {
        largura(estreita);
        configurar();
        const f = await abrir(master(), status('PESSOAL', estado));
        const t = tagWhats(f)!;
        expect(visivel(t)).toBe(curto);
        expect(t.getAttribute('title')).toContain(longo);
        expect(texto(t.querySelector('.otz-sr-only'))).toContain(longo);
        expect(visivel(t).length).toBeLessThanOrEqual(22);
      });
    }
  }

  it('estado fora do contrato aparece como erro, sem quebrar', async () => {
    configurar();
    const f = await abrir(master(), status('PESSOAL', 'estado-novo-xyz'));
    const t = tagWhats(f)!;
    expect(t.classList.contains('otz-tag--erro')).toBe(true);
  });

  it('constructor/__proto__ como estado não vira texto de protótipo', async () => {
    for (const estado of ['constructor', '__proto__', 'toString']) {
      TestBed.resetTestingModule();
      configurar();
      const f = await abrir(master(), status('PESSOAL', estado));
      expect(visivel(tagWhats(f))).not.toMatch(/function|\[object/);
      f.destroy();
    }
  });

  it('status em erro mostra o aviso de indisponível, sem tag de WhatsApp', async () => {
    configurar();
    TestBed.inject(EuService).eu.set(master());
    falso.erro.set(true);
    const f = TestBed.createComponent(Shell);
    document.body.appendChild(f.nativeElement as HTMLElement);
    await estabilizar(f);
    expect(raiz(f).querySelector('header [data-estado="erro"]')).not.toBeNull();
  });

  it('a 360 px o topo do PESSOAL não mostra a contagem longa de autorizadas/pendentes', async () => {
    largura(true);
    configurar();
    const f = await abrir(master(), status('PESSOAL'));
    expect(raiz(f).querySelector('[data-topo="contagem"]')).toBeNull();
  });
});

describe('D9 pendentes viram link para Conversas filtradas', () => {
  it('com a função de Conversas: link para /conversas?filtro=pendentes', async () => {
    configurar();
    const f = await abrir(master(), status('PESSOAL', 'open', 3));
    const a = raiz(f).querySelector<HTMLAnchorElement>('[data-link-pendentes]')!;
    expect(a.getAttribute('href')).toBe('/conversas?filtro=pendentes');
    expect(texto(a)).toBe('3 pendentes');
  });

  it('singular: "1 pendente"; zero: "0 pendentes"', async () => {
    configurar();
    let f = await abrir(master(), status('PESSOAL', 'open', 1));
    expect(texto(raiz(f).querySelector('[data-link-pendentes]'))).toBe('1 pendente');
    f.destroy();
    TestBed.resetTestingModule();
    configurar();
    f = await abrir(master(), status('PESSOAL', 'open', 0));
    expect(texto(raiz(f).querySelector('[data-link-pendentes]'))).toBe('0 pendentes');
  });

  it('sem a função de Conversas: texto simples, sem link', async () => {
    configurar();
    const f = await abrir(usuario({ agentes: 'ver' }), status('PESSOAL', 'open', 2));
    expect(raiz(f).querySelector('[data-link-pendentes]')).toBeNull();
    expect(texto(raiz(f).querySelector('[data-topo="contagem"]'))).toContain('2 pendentes');
  });

  it('clicar no link abre Conversas já filtrada por pendentes (GET com autorizada=false)', async () => {
    configurar();
    const f = await abrir(master(), status('PESSOAL', 'open', 2), '/agentes');
    raiz(f).querySelector<HTMLAnchorElement>('[data-link-pendentes]')!.click();
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/conversas?filtro=pendentes');
    const req = http.match((r) => r.url === '/api/conversas');
    expect(req.length).toBe(1);
    expect(req[0].request.params.get('autorizada')).toBe('false');
  });
});

describe('D9 /conversas?filtro=...', () => {
  async function lista(url: string): Promise<URLSearchParams[]> {
    configurar();
    TestBed.inject(EuService).eu.set(master());
    const h = await RouterTestingHarness.create();
    void TestBed.inject(Router).navigateByUrl(url);
    await estabilizarComum(h.fixture);
    const reqs = http.match((r) => r.url === '/api/conversas');
    http.match((r) => r.url.startsWith('/api/numeros')).forEach((r) => r.flush([]));
    return reqs.map((r) => new URLSearchParams(r.request.params.toString()));
  }

  it('pendentes pede autorizada=false', async () => {
    const r = await lista('/conversas?filtro=pendentes');
    expect(r.length).toBe(1);
    expect(r[0].get('autorizada')).toBe('false');
  });

  it('autorizadas pede autorizada=true', async () => {
    const r = await lista('/conversas?filtro=autorizadas');
    expect(r[0].get('autorizada')).toBe('true');
  });

  for (const lixo of ['todas', 'lixo', '<script>', '', 'PENDENTES', 'pendentes&autorizada=true', '__proto__']) {
    it(`filtro inválido ${JSON.stringify(lixo)}: lista todas (sem o parâmetro)`, async () => {
      const r = await lista('/conversas?filtro=' + encodeURIComponent(lixo));
      expect(r.length).toBe(1);
      expect(r[0].has('autorizada')).toBe(false);
    });
  }
});

describe('CA40.1 aviso de sessão no Shell', () => {
  it('faltando menos de 2 min: mostra "Sua sessão vai expirar." e o botão Continuar conectado', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes');
    const aviso = raiz(f).querySelector('[data-aviso-sessao]')!;
    expect(aviso).not.toBeNull();
    expect(texto(aviso)).toContain('Sua sessão vai expirar.');
    expect(texto(aviso.querySelector('button'))).toBe('Continuar conectado');
    expect(aviso.getAttribute('role')).toBe('alert');
  });

  it('com a sessão longe de acabar não mostra o aviso', async () => {
    configurar(Date.now() + 3_600_000);
    const f = await abrir(master(), status('PESSOAL'));
    expect(raiz(f).querySelector('[data-aviso-sessao]')).toBeNull();
  });

  // Spec 41 D5: o clique chama POST /api/auth/renovar; só se ele falhar vai ao login
  const renovar = () => http.expectOne((r) => r.method === 'POST' && r.url === '/api/auth/renovar');

  it('CA41.13 renovação que falha leva a /login?motivo=renovar&volta=<tela atual>', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes?a=1');
    raiz(f).querySelector<HTMLButtonElement>('[data-continuar-conectado]')!.click();
    renovar().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/login?motivo=renovar&volta=%2Fagentes%3Fa%3D1');
  });

  it('Continuar conectado a partir de uma URL com barra dupla não leva volta', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'));
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('//evil.com');
    const navegar = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    raiz(f).querySelector<HTMLButtonElement>('[data-continuar-conectado]')!.click();
    renovar().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    expect(navegar).toHaveBeenCalledTimes(1);
    const extras = navegar.mock.calls[0][1] as { queryParams: Record<string, string> };
    expect(extras.queryParams['motivo']).toBe('renovar');
    expect(extras.queryParams).not.toHaveProperty('volta');
  });
});

describe('CA41.13 Continuar conectado renova a sessão no lugar', () => {
  const renovarReqs = () => http.match((r) => r.method === 'POST' && r.url === '/api/auth/renovar');
  const botao = (f: ComponentFixture<unknown>) =>
    raiz(f).querySelector<HTMLButtonElement>('[data-continuar-conectado]')!;
  const novo = (ms: number, token = 'tok-novo') => ({ token, expira_em: new Date(Date.now() + ms).toISOString() });

  it('CA41.13 sucesso: não navega, esconde o aviso, grava o token novo e o interceptor o usa', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes?a=1');
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    botao(f).click();
    const [r] = renovarReqs();
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    r.flush(novo(3_600_000));
    await estabilizar(f);
    expect(navegar).not.toHaveBeenCalled();
    expect(TestBed.inject(Router).url).toBe('/agentes?a=1');
    expect(raiz(f).querySelector('[data-aviso-sessao]')).toBeNull();
    expect(localStorage.getItem('assistente.token')).toBe('tok-novo');
    expect(TestBed.inject(AuthService).vaiExpirar()).toBe(false);
  });

  it('CA41.13 reagenda os avisos: novo aviso 2 min antes do novo vencimento', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'));
    const espia = vi.spyOn(globalThis, 'setTimeout');
    botao(f).click();
    renovarReqs()[0].flush(novo(3_600_000));
    const atrasos = espia.mock.calls.map((c) => Number(c[1]));
    // aviso em ~58 min e expiração em ~60 min
    expect(atrasos.some((a) => Math.abs(a - 3_480_000) < 5_000)).toBe(true);
    expect(atrasos.some((a) => Math.abs(a - 3_600_000) < 5_000)).toBe(true);
  });

  it('CA41.13 se o vencimento novo ainda está a menos de 2 min, o aviso volta (não finge que renovou)', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'));
    botao(f).click();
    renovarReqs()[0].flush(novo(60_000));
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-aviso-sessao]')).not.toBeNull();
  });

  it('CA41.13 mantém a edição aberta: a tela e o que está nela continuam', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes/3/editar');
    const main = raiz(f).querySelector('main')!;
    main.setAttribute('data-marca', 'edicao-em-andamento');
    botao(f).click();
    renovarReqs()[0].flush(novo(3_600_000));
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/agentes/3/editar');
    expect(raiz(f).querySelector('main')!.getAttribute('data-marca')).toBe('edicao-em-andamento');
  });

  it('CA41.13 falha 401: cai em /login?motivo=renovar&volta=<tela> (não motivo=sessao)', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes?a=1');
    botao(f).click();
    renovarReqs()[0].flush({ detail: 'teto' }, { status: 401, statusText: 'x' });
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/login?motivo=renovar&volta=%2Fagentes%3Fa%3D1');
  });

  it('CA41.13 falha de rede (status 0): cai em /login?motivo=renovar&volta=<tela>', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes?a=1');
    botao(f).click();
    renovarReqs()[0].error(new ProgressEvent('error'), { status: 0 });
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/login?motivo=renovar&volta=%2Fagentes%3Fa%3D1');
  });

  it('CA41.13 resposta lenta: até chegar, o aviso fica e nada navega; ao chegar, renova', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes');
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    botao(f).click();
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-aviso-sessao]')).not.toBeNull();
    expect(navegar).not.toHaveBeenCalled();
    renovarReqs()[0].flush(novo(3_600_000));
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-aviso-sessao]')).toBeNull();
  });

  it('CA41.13 duplo clique: fica consistente (sem navegar), com o token da última resposta', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes');
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate');
    botao(f).click();
    botao(f).click();
    const reqs = renovarReqs();
    expect(reqs.length).toBeGreaterThanOrEqual(1);
    reqs.forEach((r, i) => r.flush(novo(3_600_000, `tok-${i}`)));
    await estabilizar(f);
    expect(navegar).not.toHaveBeenCalled();
    expect(localStorage.getItem('assistente.token')).toBe(`tok-${reqs.length - 1}`);
    expect(raiz(f).querySelector('[data-aviso-sessao]')).toBeNull();
  });

  it('CA41.13 resposta malformada (sem token): não deixa o painel num estado quebrado', async () => {
    configurar(Date.now() + 90_000);
    const f = await abrir(master(), status('PESSOAL'), '/agentes');
    botao(f).click();
    renovarReqs()[0].flush({});
    await estabilizar(f);
    // Não pode gravar "undefined" como token
    expect(localStorage.getItem('assistente.token')).not.toBe('undefined');
  });
});
