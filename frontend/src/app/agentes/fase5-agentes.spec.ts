// Fase 5 (correção da fase 4 em Agentes): /agentes/1 → /agentes/2 reaproveita o componente. Ataque:
// carga, conversas, salvar, criar, duplicar e apagar do 1 respondendo com a tela já no 2 não podem
// mexer no 2, nem navegar, nem deixar o 2 "ocupado".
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
import { Agente, Conversa, Opcoes } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { routes } from '../app.routes';
import { Avisos } from '../shared/avisos';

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

const OPCOES: Opcoes = {
  modelos: [
    { id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' },
    { id: 'claude-opus-5', nome: 'Claude Opus 5' },
  ],
  ferramentas: ['web_search', 'lembretes'],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

function agente(extra: Partial<Agente> = {}): Agente {
  return {
    id: 1,
    nome: 'Vendas',
    system_prompt: 'Você vende.',
    modelo: 'claude-sonnet-5',
    ferramentas: ['lembretes'],
    ativo: true,
    criado_em: '2026-09-01T10:00:00',
    atualizado_em: '2026-09-01T10:00:00',
    ...extra,
  };
}

let proximoId = 1;

function conversa(jid: string, apelido: string): Conversa {
  return {
    id: proximoId++,
    numero_id: 1,
    numero_apelido: 'Principal',
    jid,
    apelido,
    tipo_jid: 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Vendas',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
  };
}

let http: HttpTestingController;
let rotaAgentes: Route;
let banco: { agentes: Agente[]; conversas: Record<number, Conversa[]>; segurar: Set<string> };

beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaAgentes = await semLazy(pai.children!.find((r) => r.path === 'agentes')!);
});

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

beforeEach(() => {
  substituirDialogo();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    agentes: [
      agente(),
      agente({ id: 2, nome: 'Suporte', system_prompt: 'Você dá suporte.', ferramentas: [] }),
    ],
    conversas: {},
    segurar: new Set(),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter(
        [
          { path: 'login', component: Fora },
          { path: 'conversas/:id', component: Fora },
          rotaAgentes,
          { path: '', pathMatch: 'full', redirectTo: 'agentes' },
        ],
        withComponentInputBinding(),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
  document.querySelectorAll('app-dialogo-confirmacao').forEach((d) => d.remove());
  restaurarDialogo();
  localStorage.clear();
});

function servir(r: TestRequest): void {
  const url = r.request.url;
  if (url === '/api/opcoes') return r.flush(OPCOES);
  if (url === '/api/agentes') return r.flush(banco.agentes);
  const m = /^\/api\/agentes\/(\d+)(\/conversas)?$/.exec(url);
  const achado = m ? banco.agentes.find((a) => a.id === Number(m[1])) : undefined;
  if (m && m[2]) return r.flush(banco.conversas[Number(m[1])] ?? []);
  if (achado) return r.flush(achado);
  r.flush({ detail: 'Agente não encontrado' }, { status: 404, statusText: 'x' });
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

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.fixture.nativeElement as HTMLElement;
}

function url(): string {
  return TestBed.inject(Router).url;
}

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function campoNome(h: RouterTestingHarness): HTMLInputElement {
  return raiz(h).querySelector('#agente-nome') as HTMLInputElement;
}

function prompt(h: RouterTestingHarness): HTMLTextAreaElement {
  return raiz(h).querySelector('#agente-prompt') as HTMLTextAreaElement;
}

function linkAgente(h: RouterTestingHarness, id: number): HTMLAnchorElement {
  const a = raiz(h).querySelector<HTMLAnchorElement>(
    `tbody tr[data-agente="${id}"] a[href="/agentes/${id}"]`,
  );
  if (!a) throw new Error(`link do agente ${id} não encontrado`);
  return a;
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

async function digitar(
  h: RouterTestingHarness,
  el: HTMLInputElement | HTMLTextAreaElement,
  valor: string,
): Promise<void> {
  el.value = valor;
  el.dispatchEvent(new Event('input'));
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

// Spec 24a: sem menu; as ações são os botões do cartão "Mais ações".
async function abrirMenu(h: RouterTestingHarness): Promise<HTMLButtonElement[]> {
  const titulo = raiz(h).querySelector('#agente-titulo-mais');
  if (!titulo) throw new Error('cartão Mais ações não encontrado');
  await bombear(h, 1);
  return Array.from(titulo.closest('section')!.querySelectorAll<HTMLButtonElement>('button'));
}

function item(itens: HTMLButtonElement[], rotulo: string): HTMLButtonElement {
  const i = itens.find((x) => x.textContent?.includes(rotulo));
  if (!i) throw new Error(`botão ${rotulo} não está em Mais ações`);
  return i;
}

function avisos(): { tipo: string; mensagem: string }[] {
  return TestBed.inject(Avisos).lista();
}

function beforeUnloadBloqueado(): boolean {
  const ev = new Event('beforeunload', { cancelable: true });
  window.dispatchEvent(ev);
  return ev.defaultPrevented;
}

// O 2 está íntegro: dados do 2, sem nada do 1, e sem ficar "ocupado".
async function doisIntacto(h: RouterTestingHarness): Promise<void> {
  expect(url()).toBe('/agentes/2');
  expect(campoNome(h).value).toBe('Suporte');
  expect(prompt(h).value).toBe('Você dá suporte.');
  expect(linkAgente(h, 2).getAttribute('aria-current')).toBe('page');
  await digitar(h, campoNome(h), 'Suporte teste');
  expect(botaoSalvar(h).disabled).toBe(false);
  await clicar(h, botao(raiz(h), 'Descartar alterações'));
  expect(campoNome(h).value).toBe('Suporte');
}

describe('Fase 5: /agentes/1 → /agentes/2 com respostas atrasadas do 1', () => {
  it('carga do 1 chegando depois não sobrescreve o 2', async () => {
    banco.segurar.add('/api/agentes/1');
    const h = await abrir('/agentes/1');
    const req1 = http.expectOne('/api/agentes/1');
    await clicar(h, linkAgente(h, 2));
    expect(campoNome(h).value).toBe('Suporte');
    if (!req1.cancelled) {
      req1.flush(banco.agentes[0]);
      await bombear(h);
    }
    await doisIntacto(h);
  });

  it('carga do 2 mais lenta que a do 1: a tela não mostra o 1 enquanto o 2 não chega', async () => {
    banco.segurar.add('/api/agentes/1');
    banco.segurar.add('/api/agentes/2');
    const h = await abrir('/agentes/1');
    const req1 = http.expectOne('/api/agentes/1');
    await clicar(h, linkAgente(h, 2));
    const req2 = http.expectOne('/api/agentes/2');
    if (!req1.cancelled) req1.flush(banco.agentes[0]);
    await bombear(h);
    expect(campoNome(h)?.value ?? '').not.toBe('Vendas');
    req2.flush(banco.agentes[1]);
    await bombear(h);
    expect(campoNome(h).value).toBe('Suporte');
  });

  it('conversas do 1 chegando depois não aparecem no 2 nem bloqueiam o Ativo do 2', async () => {
    banco.conversas[1] = [conversa('5511999990000@s.whatsapp.net', 'Cliente do 1')];
    banco.segurar.add('/api/agentes/1/conversas');
    const h = await abrir('/agentes/1');
    const req = http.expectOne('/api/agentes/1/conversas');
    await clicar(h, linkAgente(h, 2));
    if (!req.cancelled) {
      req.flush(banco.conversas[1]);
      await bombear(h);
    }
    expect(texto(raiz(h))).not.toContain('Cliente do 1');
    // Spec 24a: o Ativo é o segmentado; sem conversas do 2, os botões ficam livres
    for (const b of Array.from(raiz(h).querySelectorAll<HTMLButtonElement>('form [data-ativo] button'))) {
      expect(b.disabled).toBe(false);
    }
    await doisIntacto(h);
  });

  it('salvar do 1 respondendo com a tela no 2: não mexe no 2, não navega, avisa com o nome', async () => {
    const h = await abrir('/agentes/1');
    await digitar(h, campoNome(h), 'Vendas editado');
    await clicar(h, botaoSalvar(h));
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/agentes/1');
    await clicar(h, linkAgente(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toBe('/agentes/2');
    await digitar(h, prompt(h), 'rascunho do 2');
    put.flush(agente({ nome: 'Vendas editado' }));
    await bombear(h);
    expect(url()).toBe('/agentes/2');
    expect(campoNome(h).value).toBe('Suporte');
    expect(prompt(h).value).toBe('rascunho do 2');
    expect(beforeUnloadBloqueado()).toBe(true);
    expect(avisos().at(-1)?.mensagem).toContain('Vendas editado');
    expect(texto(linkAgente(h, 1))).toContain('Vendas editado');
    expect(botaoSalvar(h).disabled).toBe(false);
  });

  it('erro ao salvar o 1 com a tela no 2 não trava o 2', async () => {
    const h = await abrir('/agentes/1');
    await digitar(h, campoNome(h), 'Vendas editado');
    await clicar(h, botaoSalvar(h));
    const put = http.expectOne((r) => r.method === 'PUT');
    await clicar(h, linkAgente(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    put.flush({ detail: 'Conflito no 1' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(avisos().at(-1)?.tipo).toBe('erro');
    expect(avisos().at(-1)?.mensagem).toBe('Conflito no 1');
    await doisIntacto(h);
  });

  it('criar em /agentes/novo respondendo com a tela no 2 não navega para o criado', async () => {
    const h = await abrir('/agentes/novo');
    await digitar(h, campoNome(h), 'Criado tarde');
    await digitar(h, prompt(h), 'p');
    await clicar(h, botaoSalvar(h));
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/agentes');
    await clicar(h, linkAgente(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    post.flush(agente({ id: 9, nome: 'Criado tarde' }));
    banco.agentes.push(agente({ id: 9, nome: 'Criado tarde' }));
    await bombear(h);
    await doisIntacto(h);
  });

  it('duplicar do 1 respondendo com a tela no 2 não navega para a cópia', async () => {
    const h = await abrir('/agentes/1');
    item(await abrirMenu(h), 'Duplicar').click();
    await bombear(h);
    const dup = http.expectOne('/api/agentes/1/duplicar');
    await clicar(h, linkAgente(h, 2));
    expect(url()).toBe('/agentes/2');
    const copia = agente({ id: 11, nome: 'Vendas (cópia)' });
    dup.flush(copia);
    banco.agentes.push(copia);
    await bombear(h);
    expect(url()).toBe('/agentes/2');
    expect(avisos().at(-1)?.mensagem).toContain('Vendas (cópia)');
    await doisIntacto(h);
    // O Mais ações do 2 não herdou "ocupado"
    expect(item(await abrirMenu(h), 'Duplicar').disabled).toBe(false);
  });

  it('erro ao duplicar o 1 com a tela no 2 não trava o menu do 2', async () => {
    const h = await abrir('/agentes/1');
    item(await abrirMenu(h), 'Duplicar').click();
    await bombear(h);
    const dup = http.expectOne('/api/agentes/1/duplicar');
    await clicar(h, linkAgente(h, 2));
    dup.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(url()).toBe('/agentes/2');
    expect(item(await abrirMenu(h), 'Apagar').disabled).toBe(false);
  });

  it('apagar do 1 respondendo com a tela no 2: fica no 2, 2 intacto, lista sem o 1', async () => {
    const h = await abrir('/agentes/1');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/agentes/1');
    await clicar(h, linkAgente(h, 2));
    expect(url()).toBe('/agentes/2');
    del.flush(null);
    banco.agentes = banco.agentes.filter((a) => a.id !== 1);
    await bombear(h);
    expect(url()).toBe('/agentes/2');
    expect(raiz(h).querySelector('tbody a[href="/agentes/1"]')).toBeNull();
    expect(avisos().at(-1)?.mensagem).toContain('Vendas');
    await doisIntacto(h);
  });

  it('409 do apagar do 1 com a tela no 2 avisa e não trava o 2', async () => {
    const h = await abrir('/agentes/1');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    await clicar(h, linkAgente(h, 2));
    del.flush({ detail: 'Em uso' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(avisos().at(-1)?.mensagem).toBe('Em uso');
    await doisIntacto(h);
  });

  it('diálogo de apagar do 1 aberto e navegação para o 2: confirmar não apaga o 1', async () => {
    const h = await abrir('/agentes/1');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    void TestBed.inject(Router).navigateByUrl('/agentes/2');
    await bombear(h);
    if (dialogos().length) await responderDialogo(h, 'Apagar');
    http.expectNone((r) => r.method === 'DELETE');
    expect(url()).toBe('/agentes/2');
  });
});
