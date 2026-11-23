// QA da ferramenta "central" no editor de agente: rótulo, nota de que só vale na conversa do
// dono, marcar/desmarcar e o PUT. API sempre simulada.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Agente, Opcoes } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { routes } from '../app.routes';

@Component({ template: 'fora' })
class Fora {}

async function semLazy(r: Route): Promise<Route> {
  const copia: Route = { ...r };
  if (r.loadComponent) {
    const c = await r.loadComponent();
    delete copia.loadComponent;
    copia.component = ((c as { default?: unknown }).default ?? c) as Route['component'];
  }
  if (r.children) copia.children = await Promise.all(r.children.map(semLazy));
  return copia;
}

const ROTULO = 'Central (finanças e saúde)';
const NOTA = 'só funciona na conversa do dono';

function agente(extra: Partial<Agente> = {}): Agente {
  return {
    id: 1,
    nome: 'Dono',
    system_prompt: 'Você ajuda.',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    atualizado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

let http: HttpTestingController;
let rotaAgentes: Route;
let opcoes: Opcoes;
let banco: Agente[];

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaAgentes = await semLazy(pai.children!.find((r) => r.path === 'agentes')!);
});

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  opcoes = {
    modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
    ferramentas: ['web_search', 'lembretes', 'historico', 'central'],
    tipos_destino: ['AGENTE', 'SERVICO'],
  };
  banco = [agente()];
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [{ path: 'login', component: Fora }, rotaAgentes, { path: '', pathMatch: 'full', redirectTo: 'agentes' }],
        withComponentInputBinding(),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  localStorage.clear();
});

function servir(r: TestRequest): void {
  const url = r.request.url;
  if (url === '/api/opcoes') return r.flush(opcoes);
  if (url === '/api/agentes') return r.flush(banco);
  const m = /^\/api\/agentes\/(\d+)(\/conversas)?$/.exec(url);
  if (m && m[2]) return r.flush([]);
  const achado = m ? banco.find((a) => a.id === Number(m[1])) : undefined;
  if (achado) return r.flush(achado);
  r.flush({ detail: 'Agente não encontrado' }, { status: 404, statusText: 'x' });
}

async function bombear(h?: RouterTestingHarness, voltas = 8): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h?.detectChanges();
    app.tick();
    for (const r of http.match((x) => x.method === 'GET')) if (!r.cancelled) servir(r);
    await new Promise((r) => setTimeout(r, 0));
  }
  h?.detectChanges();
  app.tick();
}

async function abrir(url: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  void TestBed.inject(Router).navigateByUrl(url);
  await bombear(h);
  return h;
}

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.fixture.nativeElement as HTMLElement;
}

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

// Spec 24a: o grupo é a seção rotulada pelo h2 "Ferramentas"; cada ferramenta é um chip.
function fieldset(h: RouterTestingHarness): HTMLElement {
  const titulo = Array.from(raiz(h).querySelectorAll('h2')).find((x) => texto(x) === 'Ferramentas');
  const f = titulo?.closest('section');
  if (!f) throw new Error('seção de ferramentas não encontrada');
  return f as HTMLElement;
}

function rotulosDosChips(h: RouterTestingHarness): string[] {
  return Array.from(fieldset(h).querySelectorAll('button.otz-chip-filtro[data-ferramenta]')).map(
    (c) => texto(c),
  );
}

function caixa(h: RouterTestingHarness, rotulo: string): HTMLElement {
  const c = Array.from(
    fieldset(h).querySelectorAll<HTMLElement>('button.otz-chip-filtro[data-ferramenta]'),
  ).find((b) => texto(b) === rotulo);
  if (!c) throw new Error(`chip ${rotulo} não encontrado`);
  return c;
}

function notas(h: RouterTestingHarness): string[] {
  return Array.from(fieldset(h).querySelectorAll('.otz-mensagem--info')).map((p) => texto(p));
}

describe('ferramenta central no editor de agente', () => {
  it('mostra o rótulo amigável e a nota de que só vale na conversa do dono', async () => {
    const h = await abrir('/agentes/1');
    const rotulos = rotulosDosChips(h);
    expect(rotulos).toContain(ROTULO);
    expect(rotulos).not.toContain('central');
    const n = notas(h);
    expect(n.length).toBe(1);
    expect(n[0]).toContain(ROTULO);
    expect(n[0]).toContain(NOTA);
  });

  it('sem "central" nas opções não há nota nem rótulo', async () => {
    opcoes = { ...opcoes, ferramentas: ['web_search', 'lembretes'] };
    const h = await abrir('/agentes/1');
    expect(texto(fieldset(h))).not.toContain(ROTULO);
    expect(notas(h)).toEqual([]);
  });

  it('sem nenhuma ferramenta mostra o vazio e nenhuma nota', async () => {
    opcoes = { ...opcoes, ferramentas: [] };
    const h = await abrir('/agentes/1');
    expect(texto(fieldset(h).querySelector('.otz-estado'))).toBe('Nenhuma ferramenta disponível.');
    expect(notas(h)).toEqual([]);
  });

  it('marcar central entra no PUT, desmarcar sai', async () => {
    const h = await abrir('/agentes/1');
    caixa(h, ROTULO).click();
    await bombear(h, 2);
    const salvar = Array.from(raiz(h).querySelectorAll('button')).find((b) => texto(b) === 'Salvar')!;
    salvar.click();
    await bombear(h, 2);
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/agentes/1');
    expect(put.request.body.ferramentas).toEqual(['central']);
    put.flush(agente({ ferramentas: ['central'] }));
    await bombear(h);

    caixa(h, ROTULO).click();
    await bombear(h, 2);
    salvar.click();
    await bombear(h, 2);
    const put2 = http.expectOne((r) => r.method === 'PUT');
    expect(put2.request.body.ferramentas).toEqual([]);
    put2.flush(agente());
    await bombear(h);
  });

  it('agente já com central abre com a caixa marcada e a nota continua lá', async () => {
    banco = [agente({ ferramentas: ['central', 'lembretes'] })];
    const h = await abrir('/agentes/1');
    const c = caixa(h, ROTULO);
    expect(c.getAttribute('aria-pressed')).toBe('true');
    expect(notas(h).some((n) => n.includes(NOTA))).toBe(true);
  });

  it('ferramenta desconhecida vinda da API aparece pela chave crua, sem nota', async () => {
    opcoes = { ...opcoes, ferramentas: ['central', 'nova_ferramenta'] };
    const h = await abrir('/agentes/1');
    const rotulos = rotulosDosChips(h);
    expect(rotulos).toContain('nova_ferramenta');
    expect(notas(h).length).toBe(1);
  });

  it('401 ao salvar com central leva ao login e limpa o token', async () => {
    const h = await abrir('/agentes/1');
    caixa(h, ROTULO).click();
    await bombear(h, 2);
    Array.from(raiz(h).querySelectorAll('button'))
      .find((b) => texto(b) === 'Salvar')!
      .click();
    await bombear(h, 2);
    http.expectOne((r) => r.method === 'PUT').flush({ detail: 'x' }, { status: 401, statusText: 'x' });
    await bombear(h);
    expect(TestBed.inject(Router).url.startsWith('/login')).toBe(true);
    expect(localStorage.getItem('assistente.token')).toBeNull();
  });
});
