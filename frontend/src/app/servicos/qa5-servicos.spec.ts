// QA rodada 5: lista de Serviços sem ações por linha (linha = link para o editor) e Apagar só no
// editor (menu ⋯), com confirmação e 409. Infra copiada de fase5-servicos.spec.ts.
// Spec 24a: o Apagar fica no cartão Mais ações e confirma pela Confirmacao.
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
import { LIMITE_NOME, ResultadoTeste, Servico } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { routes } from '../app.routes';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Avisos } from '../shared/avisos';

@Component({ template: 'fora' })
class Fora {}

// loadComponent vira import() de chunk no bundle de teste: resolvido uma vez antes dos testes para
// a navegação não depender de quantas voltas o import leva sob carga.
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

const SEGREDO1 = 'Bearer SEGREDO-UM-9f8e7d';
const SEGREDO2 = 'SEGREDO-DOIS-a1b2c3';

function servico(extra: Partial<Servico> = {}): Servico {
  return {
    id: 1,
    nome: 'CRM',
    webhook_url: 'https://crm.exemplo.com/hook',
    headers: { Authorization: SEGREDO1 },
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

let http: HttpTestingController;
let rotaServicos: Route;
// "Banco" do backend falso: só os GETs são servidos automaticamente; mutações o teste responde.
let banco: {
  servicos: Servico[] | { erro: number; detail: unknown };
  segurar: Set<string>;
};

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaServicos = await semLazy(pai.children!.find((r) => r.path === 'servicos')!);
});

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    servicos: [
      servico(),
      servico({
        id: 2,
        nome: 'Faturamento',
        webhook_url: 'https://fat.exemplo.com/entrada',
        headers: { 'X-Token': SEGREDO2 },
        ativo: false,
      }),
    ],
    segurar: new Set(),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          { path: 'login', component: Fora },
          { path: 'agentes', component: Fora },
          rotaServicos,
          { path: '', pathMatch: 'full', redirectTo: 'servicos' },
        ],
        withComponentInputBinding(),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function lista(): Servico[] {
  return Array.isArray(banco.servicos) ? banco.servicos : [];
}

function servir(r: TestRequest): void {
  const url = r.request.url;
  if (url === '/api/servicos') {
    const s = banco.servicos;
    if (Array.isArray(s)) r.flush(s);
    else r.flush({ detail: s.detail }, { status: s.erro, statusText: 'x' });
    return;
  }
  const m = /^\/api\/servicos\/(\d+)$/.exec(url);
  const achado = m ? lista().find((s) => s.id === Number(m[1])) : undefined;
  if (achado) r.flush(achado);
  else r.flush({ detail: 'Serviço não encontrado' }, { status: 404, statusText: 'x' });
}

function servirGets(): void {
  for (const r of http.match((x) => x.method === 'GET' && !banco.segurar.has(x.url))) {
    if (r.cancelled) continue;
    servir(r);
  }
}

async function bombear(h?: RouterTestingHarness, voltas = 8): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h?.detectChanges();
    app.tick();
    servirGets();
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

async function ir(h: RouterTestingHarness, url: string): Promise<void> {
  void TestBed.inject(Router).navigateByUrl(url);
  await bombear(h);
}

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.fixture.nativeElement as HTMLElement;
}

function url(): string {
  return TestBed.inject(Router).url;
}

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function colunaLista(h: RouterTestingHarness): HTMLElement {
  const s = raiz(h).querySelector<HTMLElement>('section[aria-labelledby="servicos-titulo-lista"]');
  if (!s) throw new Error('coluna da lista não encontrada');
  return s;
}

// Spec 24a: a coluna de detalhe da grade mestre-detalhe (com o router-outlet).
function colunaDireita(h: RouterTestingHarness): HTMLElement {
  const s = raiz(h).querySelector<HTMLElement>('.servicos__detalhe');
  if (!s) throw new Error('coluna da direita não encontrada');
  return s;
}

function linkServico(h: RouterTestingHarness, id: number): HTMLAnchorElement {
  const a = raiz(h).querySelector<HTMLAnchorElement>(
    `tbody tr[data-servico="${id}"] a[href="/servicos/${id}"]`,
  );
  if (!a) throw new Error(`link do serviço ${id} não encontrado`);
  return a;
}

function itensLista(h: RouterTestingHarness): HTMLTableRowElement[] {
  return Array.from(raiz(h).querySelectorAll<HTMLTableRowElement>('tbody tr[data-servico]'));
}

function busca(h: RouterTestingHarness): HTMLInputElement {
  const b = colunaLista(h).querySelector<HTMLInputElement>('input[type="search"]');
  if (!b) throw new Error('busca não encontrada');
  return b;
}

function campoNome(h: RouterTestingHarness): HTMLInputElement {
  return raiz(h).querySelector('#servico-nome') as HTMLInputElement;
}

function campoUrl(h: RouterTestingHarness): HTMLInputElement {
  return raiz(h).querySelector('#servico-url') as HTMLInputElement;
}

function chaves(h: RouterTestingHarness): HTMLInputElement[] {
  return Array.from(
    raiz(h).querySelectorAll<HTMLInputElement>('input[aria-label^="Nome do header"]'),
  );
}

function valores(h: RouterTestingHarness): HTMLInputElement[] {
  return Array.from(
    raiz(h).querySelectorAll<HTMLInputElement>('input[aria-label^="Valor do header"]'),
  );
}

function titulo(h: RouterTestingHarness): string {
  return texto(raiz(h).querySelector('#titulo-servico'));
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

function botaoSalvar(h: RouterTestingHarness): HTMLButtonElement {
  const b = botao(raiz(h), 'Salvar');
  if (!b) throw new Error('Salvar não encontrado');
  return b;
}

function botaoTestar(h: RouterTestingHarness): HTMLButtonElement | undefined {
  return botao(raiz(h), 'Testar');
}

// Spec 24a: o Ativo é o segmentado; o "Inativo" desliga (os serviços de teste começam ativos).
function switchAtivo(h: RouterTestingHarness): HTMLElement {
  const s = Array.from(raiz(h).querySelectorAll<HTMLElement>('form [data-ativo] button')).find(
    (b) => texto(b) === 'Inativo',
  );
  if (!s) throw new Error('segmentado Ativo não encontrado');
  return s;
}

async function digitar(
  h: RouterTestingHarness,
  el: HTMLInputElement | HTMLTextAreaElement,
  valor: string,
): Promise<void> {
  el.value = valor;
  el.dispatchEvent(new Event('input'));
  el.dispatchEvent(new Event('blur'));
  await bombear(h, 2);
}

async function clicar(h: RouterTestingHarness, el: HTMLElement | undefined | null): Promise<void> {
  if (!el) throw new Error('elemento para clicar não existe');
  el.click();
  await bombear(h);
}

function dialogos(): HTMLElement[] {
  return Array.from(document.querySelectorAll<HTMLElement>('[role="alertdialog"]'));
}

async function responderDialogo(h: RouterTestingHarness, rotulo: string): Promise<void> {
  const d = dialogos();
  expect(d.length).toBeGreaterThan(0);
  const b = botao(d.at(-1)!, rotulo);
  if (!b) throw new Error(`botão ${rotulo} não está no diálogo`);
  b.click();
  await bombear(h);
}

async function esc(h: RouterTestingHarness): Promise<void> {
  // Esc no <dialog> nativo dispara o evento cancel (o jsdom não faz isso sozinho).
  const d = dialogos().at(-1)!;
  d.dispatchEvent(new Event('cancel', { cancelable: true }));
  await bombear(h);
}

// Spec 24a: sem menu; as ações são os botões do cartão "Mais ações".
async function abrirMenu(h: RouterTestingHarness): Promise<HTMLButtonElement[]> {
  const titulo = raiz(h).querySelector('#servico-titulo-mais');
  if (!titulo) throw new Error('cartão Mais ações não encontrado');
  await bombear(h, 1);
  return Array.from(titulo.closest('section')!.querySelectorAll<HTMLButtonElement>('button'));
}

function item(itens: HTMLButtonElement[], rotulo: string): HTMLButtonElement {
  const i = itens.find((x) => x.textContent?.includes(rotulo));
  if (!i) throw new Error(`botão ${rotulo} não está em Mais ações`);
  return i;
}

async function pedirApagar(h: RouterTestingHarness): Promise<void> {
  item(await abrirMenu(h), 'Apagar').click();
  await bombear(h);
  expect(dialogos().length).toBe(1);
}

function avisos(): { tipo: string; mensagem: string }[] {
  return TestBed.inject(Avisos).lista();
}

function ultimoAviso(): { tipo: string; mensagem: string } | undefined {
  return avisos().at(-1);
}

function beforeUnloadBloqueado(): boolean {
  const ev = new Event('beforeunload', { cancelable: true });
  window.dispatchEvent(ev);
  return ev.defaultPrevented;
}

let originalShowModal: PropertyDescriptor | undefined;
let originalClose: PropertyDescriptor | undefined;

// Spec 24a: o Apagar e o guard usam a Confirmacao (<dialog> nativo); o jsdom não
// implementa showModal/close, então os métodos são substituídos no protótipo e restaurados.
function substituirDialogo(): void {
  originalShowModal = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal');
  originalClose = Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close');
  Object.defineProperty(HTMLDialogElement.prototype, 'showModal', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.setAttribute('open', '');
    },
  });
  Object.defineProperty(HTMLDialogElement.prototype, 'close', {
    configurable: true,
    writable: true,
    value(this: HTMLDialogElement) {
      this.removeAttribute('open');
    },
  });
}

function restaurarDialogo(): void {
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  if (originalShowModal) Object.defineProperty(HTMLDialogElement.prototype, 'showModal', originalShowModal);
  else delete proto['showModal'];
  if (originalClose) Object.defineProperty(HTMLDialogElement.prototype, 'close', originalClose);
  else delete proto['close'];
}

function limparOverlays(): void {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  document.querySelectorAll('app-dialogo-confirmacao').forEach((d) => d.remove());
}

function resultadoTeste(extra: Partial<ResultadoTeste> = {}): ResultadoTeste {
  return { ok: true, status: 200, tempo_ms: 123, corpo: '{"ok":true}', erro: null, ...extra };
}

function caixaResultado(h: RouterTestingHarness): HTMLElement | null {
  return raiz(h).querySelector<HTMLElement>('section[aria-labelledby="titulo-teste"] #servico-resultado');
}

const ESTADO = /(^|[\s:])(bg|text|border|ring|fill|stroke|outline|before:bg)-(live|halt)\b/;

beforeEach(() => {
  substituirDialogo();
  configurar();
});

afterEach(() => {
  limparOverlays();
  restaurarDialogo();
  localStorage.clear();
  vi.restoreAllMocks();
});


// -------------------------------------------------------------------------------------------
describe('QA5: linha da lista sem ações', () => {
  it('Delete/Backspace/menu de contexto numa linha focada não apagam nem abrem menu', async () => {
    const h = await abrir('/servicos');
    const a = linkServico(h, 1);
    a.focus();
    for (const key of ['Delete', 'Backspace', 'ContextMenu', 'F10']) {
      a.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, shiftKey: key === 'F10' }));
    }
    a.dispatchEvent(new MouseEvent('contextmenu', { bubbles: true, cancelable: true }));
    await bombear(h);
    http.expectNone((r) => r.method === 'DELETE');
    expect(dialogos().length).toBe(0);
    expect(document.querySelectorAll('[data-slot="dropdown-menu-item"]').length).toBe(0);
    expect(url()).toBe('/servicos');
  });

  it('cada linha leva ao editor do próprio id, inclusive ids grandes', async () => {
    banco.servicos = [servico({ id: 123456789, nome: 'Grande' }), servico({ id: 7, nome: 'Sete' })];
    const h = await abrir('/servicos');
    await clicar(h, linkServico(h, 123456789));
    expect(url()).toBe('/servicos/123456789');
    expect(campoNome(h).value).toBe('Grande');
    await clicar(h, linkServico(h, 7));
    expect(url()).toBe('/servicos/7');
    expect(campoNome(h).value).toBe('Sete');
  });

  it('nome enorme, com HTML e aspas não cria botão nem ação na linha', async () => {
    banco.servicos = [servico({ nome: '<button>Apagar</button>"x"' + 'y'.repeat(500) })];
    const h = await abrir('/servicos');
    const [li] = itensLista(h);
    expect(li).toBeDefined();
    expect(li.querySelectorAll('button').length).toBe(0);
    expect(li.querySelectorAll('a').length).toBe(1);
  });
});

describe('QA5: Apagar no editor', () => {
  it('apagar o único serviço volta para /servicos com o estado vazio', async () => {
    banco.servicos = [servico()];
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    banco.servicos = [];
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/servicos/1').flush(null);
    await bombear(h);
    expect(url()).toBe('/servicos');
    expect(itensLista(h).length).toBe(0);
    // Spec 24a: o vazio fica dentro do cartão da lista
    expect(texto(colunaLista(h))).toContain('Nenhum serviço ainda');
    expect(texto(colunaDireita(h))).not.toContain('Escolha um serviço');
  });

  it('409 com o form sujo mantém a edição, o Salvar e o guard', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM editado');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail: 'Serviço em uso.' }, { status: 409, statusText: 'Conflict' });
    await bombear(h);
    expect(url()).toBe('/servicos/1');
    expect(campoNome(h).value).toBe('CRM editado');
    expect(botaoSalvar(h).disabled).toBe(false);
    expect(texto(colunaLista(h))).toContain('CRM');
    void TestBed.inject(Router).navigateByUrl('/servicos/2');
    await bombear(h);
    expect(dialogos().length).toBe(1);
  });

  it('409 com detail em lista (formato de validação) vira texto legível', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush(
        { detail: [{ loc: ['path', 'id'], msg: 'em uso' }, null, 3] },
        { status: 409, statusText: 'Conflict' },
      );
    await bombear(h);
    const m = ultimoAviso()?.mensagem ?? '';
    expect(m).toBe('id: em uso');
    expect(m).not.toMatch(/undefined|object Object|null/);
  });

  it('409 sem corpo JSON mostra mensagem padrão com o status', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush('<html>conflict</html>', { status: 409, statusText: 'Conflict' });
    await bombear(h);
    expect(ultimoAviso()?.tipo).toBe('erro');
    expect(ultimoAviso()?.mensagem).toBe('Não foi possível apagar o serviço. (HTTP 409)');
    expect(url()).toBe('/servicos/1');
  });

  it('401 no DELETE leva ao login e limpa o token', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail: 'Token expirado' }, { status: 401, statusText: 'x' });
    await bombear(h);
    expect(url()).toBe('/login?motivo=sessao&volta=%2Fservicos%2F1');
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(dialogos().length).toBe(0);
  });

  it('404 no DELETE (já apagado em outra aba) avisa e não trava o editor', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail: 'Serviço não encontrado' }, { status: 404, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()?.mensagem).toBe('Serviço não encontrado');
    limparOverlays();
    expect(item(await abrirMenu(h), 'Apagar').disabled).toBe(false);
  });

  it('com o DELETE pendente, Apagar fica desabilitado e não sai um segundo DELETE', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    const pendente = http.expectOne((r) => r.method === 'DELETE');
    limparOverlays();
    // Spec 24a: em voo o botão diz "Apagando…"
    await abrirMenu(h);
    const apagar = raiz(h).querySelector<HTMLButtonElement>('#servico-apagar')!;
    expect(apagar.textContent).toContain('Apagando…');
    expect(apagar.disabled).toBe(true);
    apagar.click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    http.expectNone((r) => r.method === 'DELETE');
    pendente.flush(null);
    await bombear(h);
    expect(url()).toBe('/servicos');
  });

  it('com o PUT pendente, Apagar fica desabilitado', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'Outro');
    await clicar(h, botaoSalvar(h));
    const put = http.expectOne((r) => r.method === 'PUT');
    const apagar = item(await abrirMenu(h), 'Apagar');
    expect(apagar.disabled).toBe(true);
    apagar.click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    put.flush(servico({ nome: 'Outro' }));
    await bombear(h);
  });

  it('nome com aspas, HTML e RTL aparece como texto no diálogo de confirmação', async () => {
    const nome = '"><img src=x onerror=alert(1)>‮abc';
    banco.servicos = [servico({ nome })];
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    const d = dialogos()[0];
    expect(d.querySelector('img')).toBeNull();
    expect(d.textContent).toContain(`Apagar o serviço "${nome}"?`);
    await responderDialogo(h, 'Cancelar');
    http.expectNone((r) => r.method === 'DELETE');
  });

  it('/servicos/novo e erro de carga não oferecem Apagar', async () => {
    const h = await abrir("/servicos/novo");
    expect(raiz(h).querySelector('button[aria-label="Mais ações"]')).toBeNull();
    expect(raiz(h).querySelector('#servico-apagar')).toBeNull();
    await ir(h, "/servicos/999");
    expect(raiz(h).querySelector('button[aria-label="Mais ações"]')).toBeNull();
    expect(raiz(h).querySelector('#servico-apagar')).toBeNull();
    expect(texto(raiz(h))).not.toContain('Apagar');
  });
});
