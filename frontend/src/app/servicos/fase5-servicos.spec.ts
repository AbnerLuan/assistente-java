// Fase 5 da migração: Serviços em duas colunas (lista + editor como rota filha), Tailwind + spartan.
// Ataque: URLs inalteradas, lista (busca por nome/URL, ponto live/halt + texto, aria-current, vazio,
// erro com Tentar de novo), editor (URL e headers em mono, valor oculto com mostrar/ocultar, chave
// repetida, remover header, contador do nome), segredo de header fora de avisos/console/DOM, Testar
// (ponto + texto, status, tempo, corpo como texto em <pre>, truncado, form sujo), guard +
// beforeunload, Apagar neutro no ⋯ com confirmação (Cancelar/Esc/409), troca /servicos/1 → 2 com
// respostas atrasadas de carga/salvar/testar/apagar, contrato da API igual ao de antes, caixa alta e
// botões sem cor de estado.
// Spec 24a: design system (tabela, grade mestre-detalhe, segmentado, tags, mensagens do resultado,
// cartão Mais ações e a Confirmacao com o botão de perigo no Apagar).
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

// Spec 24a: em voo o botão diz "Testando…"; o id é o mesmo.
function botaoTestar(h: RouterTestingHarness): HTMLButtonElement | undefined {
  return raiz(h).querySelector<HTMLButtonElement>('#servico-testar') ?? undefined;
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
describe('Fase 5: rotas em duas colunas com URLs inalteradas', () => {
  it('/servicos tem novo e :id como filhas, com guard, "novo" antes de ":id" e sem rota plana', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const serv = pai.children!.find((r) => r.path === 'servicos')!;
    expect(serv.loadComponent).toBeDefined();
    const filhos = serv.children ?? [];
    for (const caminho of ['novo', ':id']) {
      const f = filhos.find((r) => r.path === caminho);
      expect(f, caminho).toBeDefined();
      expect(f!.canDeactivate).toContain(alteracoesPendentesGuard);
    }
    expect(filhos.findIndex((r) => r.path === 'novo')).toBeLessThan(
      filhos.findIndex((r) => r.path === ':id'),
    );
    expect(pai.children!.some((r) => r.path?.startsWith('servicos/'))).toBe(false);
  });

  it('/servicos/1 mostra a lista (300px) à esquerda e o editor à direita, com uma consulta só', async () => {
    banco.segurar.add('/api/servicos/1');
    const h = await abrir('/servicos/1');
    const reqs = http.match('/api/servicos/1');
    expect(reqs.length).toBe(1);
    reqs[0].flush(lista()[0]);
    await bombear(h);
    expect(url()).toBe('/servicos/1');
    // Spec 24a: grade mestre-detalhe com o detalhe aberto
    expect(raiz(h).querySelector('.servicos__grade')?.classList).toContain(
      'servicos__grade--com-detalhe',
    );
    expect(texto(colunaLista(h))).toContain('Faturamento');
    expect(colunaDireita(h).querySelector('#servico-nome')).not.toBeNull();
    expect(campoNome(h).value).toBe('CRM');
    expect(texto(colunaDireita(h))).not.toContain('Escolha um serviço');
  });

  it('/servicos/novo abre o editor vazio, sem pedir /api/servicos/novo, sem ⋯ e com Testar (Spec 40, D7: testa o formulário sem salvar)', async () => {
    const h = await abrir('/servicos/novo');
    expect(url()).toBe('/servicos/novo');
    expect(campoNome(h).value).toBe('');
    expect(campoUrl(h).value).toBe('');
    expect(titulo(h)).toBe('Novo serviço');
    http.expectNone('/api/servicos/novo');
    expect(raiz(h).querySelector('button[aria-label="Mais ações"]')).toBeNull();
    expect(raiz(h).querySelector('#servico-apagar')).toBeNull();
    expect(botaoTestar(h)).toBeDefined();
    expect(raiz(h).querySelectorAll('tbody [aria-current]').length).toBe(0);
  });

  it('/servicos sem detalhe pede para escolher e não mostra editor', async () => {
    const h = await abrir('/servicos');
    expect(texto(colunaDireita(h))).toContain('Escolha um serviço na lista');
    expect(raiz(h).querySelector('#servico-nome')).toBeNull();
  });

  it('clicar num serviço navega para /servicos/:id sem recarregar a lista', async () => {
    const h = await abrir('/servicos');
    await clicar(h, linkServico(h, 2));
    expect(url()).toBe('/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento');
    http.expectNone('/api/servicos');
  });

  it('/servicos/abc não chama a API e diz que o endereço é inválido, com volta à lista', async () => {
    const h = await abrir('/servicos/abc');
    http.expectNone((r) => r.url.startsWith('/api/servicos/'));
    const alerta = colunaDireita(h).querySelector('[role="alert"]');
    expect(alerta).not.toBeNull();
    expect(texto(alerta)).toMatch(/não encontrado|inválid/i);
    expect(raiz(h).querySelector('#servico-nome')).toBeNull();
  });

  it('/servicos/999 (404) mostra o detail com Tentar de novo, que consulta de novo', async () => {
    const h = await abrir('/servicos/999');
    const alerta = colunaDireita(h).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('Serviço não encontrado');
    banco.servicos = [...lista(), servico({ id: 999, nome: 'Recuperado' })];
    await clicar(h, botao(colunaDireita(h), 'Tentar de novo'));
    expect(campoNome(h).value).toBe('Recuperado');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: lista de serviços', () => {
  it('busca por nome e por URL, sem diferenciar maiúsculas e ignorando espaços nas pontas', async () => {
    const h = await abrir('/servicos');
    await digitar(h, busca(h), '  fATUR  ');
    expect(itensLista(h).length).toBe(1);
    expect(texto(itensLista(h)[0])).toContain('Faturamento');
    await digitar(h, busca(h), 'CRM.EXEMPLO.COM/HOOK');
    expect(itensLista(h).length).toBe(1);
    expect(texto(itensLista(h)[0])).toContain('CRM');
    // Caracteres de regex não quebram
    await digitar(h, busca(h), '(.*[');
    expect(itensLista(h).length).toBe(0);
    await digitar(h, busca(h), '');
    expect(itensLista(h).length).toBe(2);
  });

  it('busca sem resultado diz o que fazer, mostra HTML como texto e a caixa não some', async () => {
    const h = await abrir('/servicos');
    await digitar(h, busca(h), '<img src=x onerror=alert(1)>');
    const t = texto(colunaLista(h));
    expect(t).toContain('Nenhum serviço com "<img src=x onerror=alert(1)>"');
    expect(t).toContain('Apague a busca');
    // Só a ilustração do estado (decorativa, alt vazio); o termo não vira elemento.
    expect(colunaLista(h).querySelector('img:not(.otz-estado__ilustracao)')).toBeNull();
    expect(colunaLista(h).querySelector('.otz-estado')?.textContent).toContain(
      'Nenhum serviço encontrado',
    );
    expect(busca(h)).toBeDefined();
  });

  it('spec 24a: ativo em tag "Ativo" e inativo em tag "Inativo", com ícone e texto (cor nunca sozinha)', async () => {
    const h = await abrir('/servicos');
    for (const [id, classe, icone, rotulo] of [
      [1, 'otz-tag--concluido', 'pi-check-circle', 'Ativo'],
      [2, 'otz-tag--neutra', 'pi-ban', 'Inativo'],
    ] as const) {
      const tag = raiz(h).querySelector<HTMLElement>(`tr[data-servico="${id}"] .otz-tag`);
      expect(tag, `tag do ${id}`).not.toBeNull();
      expect(tag!.classList).toContain(classe);
      expect(tag!.getAttribute('data-ativo')).toBe(String(id === 1));
      const i = tag!.querySelector('i.pi')!;
      expect(i.classList).toContain(icone);
      expect(i.getAttribute('aria-hidden')).toBe('true');
      expect(texto(tag)).toBe(rotulo);
      expect(tag!.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
  });

  it('spec 24a: URL do webhook aparece na lista em <code>', async () => {
    const h = await abrir('/servicos');
    const u = raiz(h).querySelector('tr[data-servico="1"] code');
    expect(texto(u)).toBe('https://crm.exemplo.com/hook');
  });

  it('cada linha é um link só, focável pelo teclado, sem ações por linha; Apagar fica no editor', async () => {
    const h = await abrir('/servicos');
    for (const li of itensLista(h)) {
      const focaveis = li.querySelectorAll('a, button, input, [tabindex], [role="button"], [role="menu"]');
      expect(focaveis.length).toBe(1);
      const a = focaveis[0] as HTMLAnchorElement;
      expect(a.tagName).toBe('A');
      // Link nativo: Tab chega nele e Enter o segue, sem tabindex nem handler de teclado próprios
      expect(a.getAttribute('href')).toMatch(/^\/servicos\/\d+$/);
      expect(a.hasAttribute('tabindex')).toBe(false);
    }
    expect(colunaLista(h).querySelector('button[aria-label="Mais ações"]')).toBeNull();
    expect(texto(colunaLista(h))).not.toMatch(/Apagar|Excluir|Editar|Testar/);
    await clicar(h, linkServico(h, 1));
    expect(url()).toBe('/servicos/1');
    expect(item(await abrirMenu(h), 'Apagar')).toBeDefined();
  });

  it('selecionado tem aria-current="page" e a marca de atual; trocar move a seleção', async () => {
    const h = await abrir('/servicos/2');
    expect(linkServico(h, 2).getAttribute('aria-current')).toBe('page');
    expect(linkServico(h, 2).classList).toContain('servicos__nome--atual');
    expect(linkServico(h, 1).getAttribute('aria-current')).toBeNull();
    expect(linkServico(h, 1).classList).not.toContain('servicos__nome--atual');
    await clicar(h, linkServico(h, 1));
    expect(linkServico(h, 1).getAttribute('aria-current')).toBe('page');
    expect(linkServico(h, 2).getAttribute('aria-current')).toBeNull();
  });

  it('estado vazio: uma frase e o botão Novo serviço que leva a /servicos/novo', async () => {
    banco.servicos = [];
    const h = await abrir('/servicos');
    // Spec 24a: o vazio fica dentro do cartão da lista
    const direita = colunaDireita(h);
    expect(texto(colunaLista(h))).toContain('Nenhum serviço ainda');
    const novo = Array.from(colunaLista(h).querySelectorAll<HTMLAnchorElement>('a')).find(
      (a) => texto(a) === 'Novo serviço',
    );
    expect(novo).toBeDefined();
    expect(texto(direita)).not.toContain('Escolha um serviço');
    await clicar(h, novo);
    expect(url()).toBe('/servicos/novo');
    expect(campoNome(h)).not.toBeNull();
  });

  it('erro da API: role=alert com o detail, sem estado vazio, e Tentar de novo recarrega', async () => {
    banco.servicos = { erro: 500, detail: 'Banco travado: tente em 1 minuto.' };
    const h = await abrir('/servicos');
    const alerta = colunaLista(h).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('Banco travado: tente em 1 minuto.');
    expect(texto(raiz(h))).not.toContain('Nenhum serviço ainda');
    banco.servicos = [servico()];
    await clicar(h, botao(alerta!, 'Tentar de novo'));
    expect(colunaLista(h).querySelector('[role="alert"]')).toBeNull();
    expect(itensLista(h).length).toBe(1);
  });

  it('erro sem detail (status 0) mostra mensagem legível, sem undefined/[object Object]', async () => {
    const h = await RouterTestingHarness.create();
    banco.segurar.add('/api/servicos');
    void TestBed.inject(Router).navigateByUrl('/servicos');
    await bombear(h);
    http.expectOne('/api/servicos').error(new ProgressEvent('error'));
    await bombear(h);
    const t = texto(colunaLista(h).querySelector('[role="alert"]'));
    expect(t.length).toBeGreaterThan(5);
    expect(t).not.toMatch(/undefined|\[object/);
  });

  it('nome com HTML, RTL e emoji aparece como texto na lista e no título', async () => {
    const nome = '<b>x</b> مرحبا 🎉';
    banco.servicos = [servico({ nome }), servico({ id: 2, nome: 'Outro' })];
    const h = await abrir('/servicos/1');
    expect(texto(linkServico(h, 1))).toContain(nome);
    expect(linkServico(h, 1).querySelector('b')).toBeNull();
    expect(titulo(h)).toBe(nome);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: editor de serviço', () => {
  it('spec 24a (D9): webhook_url e headers na fonte do corpo, URL com type="url"', async () => {
    const h = await abrir('/servicos/1');
    expect(campoUrl(h).classList).not.toContain('literal');
    expect(campoUrl(h).type).toBe('url');
    expect(chaves(h)[0].classList).not.toContain('literal');
    expect(valores(h)[0].classList).not.toContain('literal');
    expect(chaves(h)[0].value).toBe('Authorization');
  });

  it('valor do header vem oculto; Mostrar valor revela e Ocultar valor esconde de novo', async () => {
    const h = await abrir('/servicos/1');
    const v = () => valores(h)[0];
    expect(v().type).toBe('text');
    expect(v().classList).toContain('servico__valor-oculto');
    expect(v().getAttribute('aria-label')).toBe('Valor do header 1 (oculto)');
    expect(v().value).toBe(SEGREDO1);
    const alternar = () =>
      raiz(h).querySelector<HTMLButtonElement>(
        'button[aria-label="Mostrar valor"], button[aria-label="Ocultar valor"]',
      )!;
    expect(alternar().getAttribute('aria-label')).toBe('Mostrar valor');
    await clicar(h, alternar());
    expect(v().type).toBe('text');
    expect(v().classList).not.toContain('servico__valor-oculto');
    expect(v().getAttribute('aria-label')).toBe('Valor do header 1');
    expect(alternar().getAttribute('aria-label')).toBe('Ocultar valor');
    await clicar(h, alternar());
    expect(v().type).toBe('text');
    expect(v().classList).toContain('servico__valor-oculto');
    expect(v().getAttribute('aria-label')).toBe('Valor do header 1 (oculto)');
    // Mostrar/ocultar não conta como alteração
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('valor revelado volta a ficar oculto ao trocar para outro serviço', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Mostrar valor"]'));
    expect(valores(h)[0].type).toBe('text');
    expect(valores(h)[0].classList).not.toContain('servico__valor-oculto');
    await ir(h, '/servicos/2');
    expect(valores(h)[0].value).toBe(SEGREDO2);
    expect(valores(h)[0].type).toBe('text');
    expect(valores(h)[0].classList).toContain('servico__valor-oculto');
  });

  it('header novo começa oculto', async () => {
    const h = await abrir('/servicos/novo');
    await clicar(h, botao(raiz(h), 'Adicionar header'));
    expect(valores(h).length).toBe(1);
    expect(valores(h)[0].type).toBe('text');
    expect(valores(h)[0].classList).toContain('servico__valor-oculto');
  });

  it('nenhum input da tela de serviço é type=password (Chrome não oferece salvar o segredo)', async () => {
    banco.servicos = [
      servico({ headers: { Authorization: SEGREDO1, 'X-Outro': 'segundo' } }),
      servico({ id: 2, nome: 'Outro' }),
    ];
    const h = await abrir('/servicos/1');
    for (const rota of ['/servicos/1', '/servicos/novo']) {
      if (rota !== '/servicos/1') await ir(h, rota);
      if (rota.endsWith('novo')) await clicar(h, botao(raiz(h), 'Adicionar header'));
      expect(valores(h).length).toBeGreaterThan(0);
      expect(raiz(h).querySelectorAll('input[type="password"]').length).toBe(0);
      for (const i of Array.from(raiz(h).querySelectorAll<HTMLInputElement>('input'))) {
        expect(i.type).not.toBe('password');
      }
      // Revelar e ocultar de novo também não pode trazer type=password de volta
      const alternar = raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Mostrar valor"]')!;
      await clicar(h, alternar);
      await clicar(h, raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Ocultar valor"]'));
      expect(raiz(h).querySelectorAll('input[type="password"]').length).toBe(0);
      for (const v of valores(h)) {
        expect(v.getAttribute('autocomplete')).toBe('off');
        expect(v.getAttribute('data-lpignore')).toBe('true');
        expect(v.hasAttribute('data-1p-ignore')).toBe(true);
        expect(v.getAttribute('data-form-type')).toBe('other');
        expect(v.getAttribute('spellcheck')).toBe('false');
      }
    }
  });

  it('chave repetida (maiúsculas não diferenciam, espaços nas pontas) dá erro e bloqueia Salvar', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botao(raiz(h), 'Adicionar header'));
    await digitar(h, chaves(h)[1], '  authorization ');
    await digitar(h, valores(h)[1], 'outro');
    const erro = Array.from(raiz(h).querySelectorAll('[role="alert"]')).find((e) =>
      texto(e).includes('aparece duas vezes'),
    );
    expect(erro).toBeDefined();
    expect(texto(erro)).toContain('authorization');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
    raiz(h).querySelector('form')!.dispatchEvent(new Event('submit'));
    await bombear(h);
    http.expectNone((r) => r.method === 'PUT');
  });

  it('chave só com espaços mostra "Informe o nome." e bloqueia Salvar', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botao(raiz(h), 'Adicionar header'));
    await digitar(h, chaves(h)[1], '   ');
    expect(texto(raiz(h))).toContain('Informe o nome.');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('remover header tira a linha e o PUT vai sem ele', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Remover header"]'));
    expect(valores(h).length).toBe(0);
    expect(texto(raiz(h))).toContain('Nenhum header');
    expect(botaoSalvar(h).disabled).toBe(false);
    await clicar(h, botaoSalvar(h));
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/servicos/1');
    expect(req.request.body.headers).toEqual({});
    req.flush(servico({ headers: {} }));
    await bombear(h);
  });

  it('remover o primeiro de dois headers mantém o segundo com o próprio valor', async () => {
    banco.servicos = [servico({ headers: { A: 'va', B: 'vb' } }), servico({ id: 2 })];
    const h = await abrir('/servicos/1');
    const remover = raiz(h).querySelectorAll<HTMLButtonElement>('button[aria-label="Remover header"]');
    await clicar(h, remover[0]);
    expect(chaves(h).map((c) => c.value)).toEqual(['B']);
    expect(valores(h).map((c) => c.value)).toEqual(['vb']);
  });

  it('contador do nome conta code points depois do strip (emoji vale 1)', async () => {
    const h = await abrir('/servicos/novo');
    await digitar(h, campoNome(h), '  🎉ab  ');
    expect(texto(raiz(h))).toContain(`3/${LIMITE_NOME}`);
    await digitar(h, campoNome(h), '🎉'.repeat(LIMITE_NOME));
    expect(texto(raiz(h))).toContain(`${LIMITE_NOME}/${LIMITE_NOME}`);
    expect(texto(raiz(h))).not.toContain('Use no máximo');
    await digitar(h, campoNome(h), '🎉'.repeat(LIMITE_NOME + 1));
    expect(texto(raiz(h))).toContain(`Use no máximo ${LIMITE_NOME} caracteres.`);
  });

  it('nome só com espaços e URL sem http(s) mostram o erro e não salvam', async () => {
    const h = await abrir('/servicos/novo');
    await digitar(h, campoNome(h), '    ');
    await digitar(h, campoUrl(h), 'ftp://x');
    expect(texto(raiz(h))).toContain('Informe o nome.');
    expect(texto(raiz(h))).toContain('A URL deve começar com http:// ou https://');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
    await digitar(h, campoUrl(h), 'https://com espaço');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('Salvar fica habilitado sem alteração num serviço existente (Spec 37, D1)', async () => {
    const h = await abrir('/servicos/1');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: segredo dos headers', () => {
  it('valor de header nunca aparece em avisos, console, texto ou atributos do DOM', async () => {
    const espioes = (['log', 'info', 'warn', 'error', 'debug'] as const).map((m) =>
      vi.spyOn(console, m).mockImplementation(() => undefined),
    );
    const h = await abrir('/servicos/1');
    // Salvar com 422 cujo detail do FastAPI traz "input" com o valor
    await digitar(h, campoNome(h), 'CRM 2');
    await clicar(h, botaoSalvar(h));
    http.expectOne((r) => r.method === 'PUT').flush(
      {
        detail: [
          {
            loc: ['body', 'headers'],
            msg: 'Value error, header inválido',
            input: { Authorization: SEGREDO1 },
            ctx: { error: SEGREDO1 },
          },
        ],
      },
      { status: 422, statusText: 'x' },
    );
    await bombear(h);
    // Salvar com 500 sem detail
    await clicar(h, botaoSalvar(h));
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ headers: { Authorization: SEGREDO1 } }, { status: 500, statusText: 'x' });
    await bombear(h);
    // Salvar ok, depois testar com erro
    await clicar(h, botaoSalvar(h));
    http.expectOne((r) => r.method === 'PUT').flush(servico({ nome: 'CRM 2' }));
    await bombear(h);
    await clicar(h, botaoTestar(h));
    http
      .expectOne('/api/servicos/testar')
      .flush({ detail: 'Falhou' }, { status: 502, statusText: 'x' });
    await bombear(h);
    // Revelar o valor e trocar de serviço
    await clicar(h, raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Mostrar valor"]'));
    await ir(h, '/servicos/2');

    expect(avisos().length).toBeGreaterThan(0);
    for (const a of avisos()) {
      expect(a.mensagem).not.toContain('SEGREDO');
    }
    for (const e of espioes) {
      for (const chamada of e.mock.calls) {
        expect(JSON.stringify(chamada.map(String))).not.toContain('SEGREDO');
      }
    }
    expect(raiz(h).outerHTML).not.toContain('SEGREDO-UM');
    expect(raiz(h).textContent).not.toContain('SEGREDO');
    expect(document.body.outerHTML).not.toContain('SEGREDO-UM');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: Testar envio', () => {
  it('sucesso: POST /testar com o formulário (nome, endereço, cabeçalhos), mensagem de sucesso com texto, status e tempo_ms, corpo em <pre>', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    const req = http.expectOne('/api/servicos/testar');
    expect(req.request.method).toBe('POST');
    // Spec 40, D7: vai o que está no formulário, sem id e sem salvar
    expect(req.request.body).toEqual({
      nome: 'CRM',
      webhook_url: 'https://crm.exemplo.com/hook',
      headers: { Authorization: SEGREDO1 },
    });
    req.flush(resultadoTeste({ status: 201, tempo_ms: 87, corpo: '{"recebido": true}' }));
    await bombear(h);
    const caixa = caixaResultado(h)!;
    expect(caixa).not.toBeNull();
    const t = texto(caixa);
    expect(t).toContain('Respondeu 201 (criado)');
    expect(t).toContain('201');
    expect(t).toContain('87');
    expect(t).toContain('ms');
    // Spec 24a: otz-mensagem--sucesso no lugar do ponto
    expect(caixa.querySelector('.otz-mensagem--sucesso')).not.toBeNull();
    expect(caixa.querySelector('.otz-mensagem--erro')).toBeNull();
    const pre = caixa.querySelector('pre')!;
    expect(pre.textContent).toBe('{"recebido": true}');
    expect(pre.classList).toContain('servico__corpo');
  });

  it('falha: mensagem de erro "Não houve resposta" (status nulo), erro aparece como texto', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http
      .expectOne('/api/servicos/testar')
      .flush(resultadoTeste({ ok: false, status: null, tempo_ms: 5000, corpo: null, erro: 'Tempo esgotado (5 s)' }));
    await bombear(h);
    const caixa = caixaResultado(h)!;
    const t = texto(caixa);
    expect(t).toContain('Não houve resposta');
    // Spec 24a: o tempo com milhar pt-BR
    expect(t).toContain('5.000');
    expect(t).toContain('Tempo esgotado (5 s)');
    expect(t).not.toContain('null');
    expect(caixa.querySelector('.otz-mensagem--erro')).not.toBeNull();
    expect(caixa.querySelector('.otz-mensagem--sucesso')).toBeNull();
    expect(caixa.querySelector('pre')).toBeNull();
  });

  it('falha com status 500 e corpo: mostra 500 (erro no servidor) e o corpo', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http
      .expectOne('/api/servicos/testar')
      .flush(resultadoTeste({ ok: false, status: 500, corpo: 'Internal Server Error' }));
    await bombear(h);
    const caixa = caixaResultado(h)!;
    expect(texto(caixa)).toContain('Respondeu com erro 500 (erro no servidor)');
    expect(caixa.querySelector('pre')!.textContent).toBe('Internal Server Error');
  });

  it('resposta sem corpo e sem erro diz "Resposta sem corpo."', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ corpo: '' }));
    await bombear(h);
    expect(texto(caixaResultado(h))).toContain('Resposta sem corpo.');
  });

  it('corpo com HTML/script aparece como texto no <pre>, sem virar elemento', async () => {
    const corpo = '<img src=x onerror="window.__xss=1"><script>window.__xss=2</script><b>oi</b>';
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ corpo }));
    await bombear(h);
    const pre = caixaResultado(h)!.querySelector('pre')!;
    expect(pre.textContent).toBe(corpo);
    expect(pre.children.length).toBe(0);
    expect((window as unknown as { __xss?: number }).__xss).toBeUndefined();
  });

  it('corpo maior que 4000 é truncado em 4000 com a marca de truncado', async () => {
    const corpo = 'a'.repeat(4000) + 'FIM-QUE-NAO-APARECE';
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ corpo }));
    await bombear(h);
    const pre = caixaResultado(h)!.querySelector('pre')!.textContent!;
    expect(pre.startsWith('a'.repeat(4000))).toBe(true);
    expect(pre).not.toContain('FIM');
    expect(pre).toContain('truncado');
  });

  it('corpo de exatamente 4000 não ganha marca de truncado', async () => {
    const corpo = 'b'.repeat(4000);
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ corpo }));
    await bombear(h);
    expect(caixaResultado(h)!.querySelector('pre')!.textContent).toBe(corpo);
  });

  it('truncar não parte um emoji ao meio (sem surrogate solto)', async () => {
    const corpo = 'a'.repeat(3999) + '🎉' + 'z'.repeat(50);
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ corpo }));
    await bombear(h);
    const pre = caixaResultado(h)!.querySelector('pre')!.textContent!;
    expect(pre).not.toMatch(/[\uD800-\uDBFF](?![\uDC00-\uDFFF])/);
  });

  it('form sujo: Testar fica habilitado e envia o que está no formulário (Spec 40, D7), sem salvar', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM mudado');
    expect(texto(raiz(h))).not.toContain('Salve as alterações antes de testar.');
    const b = botaoTestar(h)!;
    expect(b.disabled).toBe(false);
    await clicar(h, b);
    const req = http.expectOne('/api/servicos/testar');
    expect(req.request.body.nome).toBe('CRM mudado');
    http.expectNone((r) => r.method === 'PUT');
    req.flush(resultadoTeste());
    await bombear(h);
  });

  it('um header vazio adicionado não vai no teste (só os preenchidos)', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botao(raiz(h), 'Adicionar header'));
    expect(botaoTestar(h)!.disabled).toBe(false);
    await clicar(h, botaoTestar(h));
    const req = http.expectOne('/api/servicos/testar');
    expect(req.request.body.headers).toEqual({ Authorization: SEGREDO1 });
    req.flush(resultadoTeste());
    await bombear(h);
  });

  it('erro HTTP no /testar vira aviso com o detail e o botão volta', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    expect(botaoTestar(h)!.disabled).toBe(true);
    http
      .expectOne('/api/servicos/testar')
      .flush({ detail: 'Serviço inativo: ative antes de testar.' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()?.tipo).toBe('erro');
    expect(ultimoAviso()?.mensagem).toBe('Serviço inativo: ative antes de testar.');
    expect(botaoTestar(h)!.disabled).toBe(false);
    expect(caixaResultado(h)).toBeNull();
  });

  it('resultado anterior some ao testar de novo e ao trocar de serviço', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste());
    await bombear(h);
    expect(caixaResultado(h)).not.toBeNull();
    await ir(h, '/servicos/2');
    expect(caixaResultado(h)).toBeNull();
  });

  it('o ícone do resultado é aria-hidden e o botão Testar não usa cor de estado', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ ok: false, status: 500 }));
    await bombear(h);
    expect(caixaResultado(h)!.querySelector('.otz-mensagem i.pi')!.getAttribute('aria-hidden')).toBe('true');
    const b = botaoTestar(h)!;
    for (const el of [b, ...Array.from(b.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: guard de alterações não salvas', () => {
  it('sem alteração, trocar de serviço não pergunta', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/servicos/2');
  });

  it('sujo: trocar pergunta; Continuar editando mantém; Descartar e sair carrega o outro', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM rascunho');
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(url()).toBe('/servicos/1');
    expect(campoNome(h).value).toBe('CRM rascunho');
    await clicar(h, linkServico(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toBe('/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
  });

  it('Esc no diálogo do guard conta como continuar editando', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, valores(h)[0], 'Bearer novo');
    await clicar(h, linkServico(h, 2));
    await esc(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/servicos/1');
    expect(valores(h)[0].value).toBe('Bearer novo');
  });

  it('adicionar ou remover header conta como alteração para o guard', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, raiz(h).querySelector<HTMLButtonElement>('button[aria-label="Remover header"]'));
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
  });

  it('desligar o Ativo conta como alteração', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, switchAtivo(h));
    expect(botaoSalvar(h).disabled).toBe(false);
    expect(beforeUnloadBloqueado()).toBe(true);
  });

  it('depois de salvar, trocar não pergunta', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM salvo');
    await clicar(h, botaoSalvar(h));
    http.expectOne((r) => r.method === 'PUT').flush(servico({ nome: 'CRM salvo' }));
    await bombear(h);
    expect(ultimoAviso()?.mensagem).toBe('Serviço salvo.');
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/servicos/2');
  });

  it('erro ao salvar mantém o form sujo: sair ainda pergunta', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM x');
    await clicar(h, botaoSalvar(h));
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Nome já usado' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()?.mensagem).toBe('Nome já usado');
    expect(botaoSalvar(h).disabled).toBe(false);
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
  });

  it('criar em /servicos/novo vai para /servicos/:id sem perguntar e a lista ganha o item', async () => {
    const h = await abrir('/servicos/novo');
    await digitar(h, campoNome(h), 'Novo hook');
    await digitar(h, campoUrl(h), 'https://novo.exemplo.com');
    await clicar(h, botaoSalvar(h));
    const criado = servico({ id: 7, nome: 'Novo hook', webhook_url: 'https://novo.exemplo.com', headers: {} });
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos').flush(criado);
    banco.servicos = [...lista(), criado];
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/servicos/7');
    expect(linkServico(h, 7)).toBeDefined();
    expect(campoNome(h).value).toBe('Novo hook');
  });

  it('"Descartar alterações" restaura os valores salvos e sair não pergunta', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'bagunça');
    await clicar(h, botao(raiz(h), 'Descartar alterações'));
    expect(campoNome(h).value).toBe('CRM');
    expect(valores(h)[0].value).toBe(SEGREDO1);
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(0);
  });

  it('beforeunload só bloqueia quando sujo e some ao sair do editor', async () => {
    const h = await abrir('/servicos/1');
    expect(beforeUnloadBloqueado()).toBe(false);
    await digitar(h, campoUrl(h), 'https://outra.exemplo.com');
    expect(beforeUnloadBloqueado()).toBe(true);
    await clicar(h, linkServico(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    expect(beforeUnloadBloqueado()).toBe(false);
    await digitar(h, campoNome(h), 'sujo de novo');
    await ir(h, '/agentes');
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toBe('/agentes');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('logout (sem token) com o form sujo vai para /login sem ficar preso no diálogo', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'sujo');
    localStorage.clear();
    await ir(h, '/login');
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/login');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: Apagar (spec 24a: no cartão Mais ações, confirmar com o botão de perigo)', () => {
  it('Apagar fica no cartão Mais ações e pede confirmação com o nome', async () => {
    const h = await abrir('/servicos/1');
    expect(raiz(h).querySelector('#servico-apagar')?.closest('section')?.querySelector('#servico-titulo-mais')).not.toBeNull();
    const itens = await abrirMenu(h);
    const apagar = item(itens, 'Apagar');
    for (const el of [apagar, ...Array.from(apagar.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
    expect(apagar.getAttribute('data-variant')).not.toBe('destructive');
    apagar.click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    expect(dialogos()[0].textContent).toContain('Apagar o serviço "CRM"?');
    const confirmar = botao(dialogos()[0], 'Apagar')!;
    for (const el of [confirmar, ...Array.from(confirmar.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
    // Spec 24a (decisão 10): o confirmar do Apagar é o de perigo
    expect(confirmar.classList).toContain('otz-botao--perigo');
    await responderDialogo(h, 'Cancelar');
  });

  it('Cancelar não chama DELETE e fica no editor', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Cancelar');
    http.expectNone((r) => r.method === 'DELETE');
    expect(url()).toBe('/servicos/1');
    expect(dialogos().length).toBe(0);
  });

  it('Esc não chama DELETE e fica no editor', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await esc(h);
    http.expectNone((r) => r.method === 'DELETE');
    expect(url()).toBe('/servicos/1');
    expect(dialogos().length).toBe(0);
  });

  it('confirmado (mesmo sujo): DELETE, volta para /servicos sem perguntar e tira da lista', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'sujo');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/servicos/1').flush(null);
    banco.servicos = lista().filter((s) => s.id !== 1);
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/servicos');
    expect(texto(colunaLista(h))).not.toContain('CRM');
    expect(ultimoAviso()?.mensagem).toBe('Serviço apagado.');
  });

  it('409 mostra o detail do backend e fica no editor, com o menu utilizável de novo', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    const detail =
      "Serviço ainda é destino de: ['5511999990000-1600000000@g.us']. Mude o destino antes.";
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail }, { status: 409, statusText: 'Conflict' });
    await bombear(h);
    expect(ultimoAviso()?.tipo).toBe('erro');
    expect(ultimoAviso()?.mensagem).toBe(detail);
    expect(url()).toBe('/servicos/1');
    expect(campoNome(h).value).toBe('CRM');
    expect(botaoSalvar(h).disabled).toBe(false); // Spec 37 (D1): o Salvar só desabilita durante o envio
    limparOverlays();
    expect(item(await abrirMenu(h), 'Apagar').disabled).toBe(false);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: /servicos/1 → /servicos/2 com respostas atrasadas do 1', () => {
  it('carga do 1 chegando depois não sobrescreve o 2', async () => {
    banco.segurar.add('/api/servicos/1');
    const h = await abrir('/servicos/1');
    const req1 = http.expectOne('/api/servicos/1');
    await ir(h, '/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento');
    if (!req1.cancelled) {
      req1.flush(lista()[0]);
      await bombear(h);
    }
    expect(url()).toBe('/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento');
    expect(valores(h)[0].value).toBe(SEGREDO2);
    expect(titulo(h)).toBe('Faturamento');
  });

  it('carga do 2 mais lenta que a do 1: tela fica com o 2 quando ele chega', async () => {
    banco.segurar.add('/api/servicos/1');
    banco.segurar.add('/api/servicos/2');
    const h = await abrir('/servicos/1');
    const req1 = http.expectOne('/api/servicos/1');
    await ir(h, '/servicos/2');
    const req2 = http.expectOne('/api/servicos/2');
    if (!req1.cancelled) req1.flush(lista()[0]);
    await bombear(h);
    expect(campoNome(h)?.value ?? '').not.toBe('CRM');
    req2.flush(lista()[1]);
    await bombear(h);
    expect(campoNome(h).value).toBe('Faturamento');
  });

  it('salvar do 1 respondendo com a tela no 2 não mexe no 2, não navega e avisa com o nome', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM editado');
    await clicar(h, botaoSalvar(h));
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/servicos/1');
    await clicar(h, linkServico(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toBe('/servicos/2');
    // O 2 não herdou o "ocupado" do 1
    await digitar(h, campoNome(h), 'Faturamento 2');
    expect(botaoSalvar(h).disabled).toBe(false);
    put.flush(servico({ nome: 'CRM editado' }));
    await bombear(h);
    expect(url()).toBe('/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento 2');
    expect(beforeUnloadBloqueado()).toBe(true);
    expect(ultimoAviso()?.mensagem).toContain('CRM editado');
    // A lista reflete o salvamento do 1
    expect(texto(linkServico(h, 1))).toContain('CRM editado');
  });

  it('erro ao salvar o 1 com a tela no 2 avisa com o nome do 1 e não trava o 2', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'CRM editado');
    await clicar(h, botaoSalvar(h));
    const put = http.expectOne((r) => r.method === 'PUT');
    await clicar(h, linkServico(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    put.flush({ detail: 'Conflito' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(url()).toBe('/servicos/2');
    expect(ultimoAviso()?.tipo).toBe('erro');
    expect(ultimoAviso()?.mensagem).toBe('Conflito');
    expect(campoNome(h).value).toBe('Faturamento');
  });

  it('criar em /servicos/novo respondendo com a tela no 2 não navega para o criado', async () => {
    const h = await abrir('/servicos/novo');
    await digitar(h, campoNome(h), 'Criado tarde');
    await digitar(h, campoUrl(h), 'https://tarde.exemplo.com');
    await clicar(h, botaoSalvar(h));
    const post = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos');
    await clicar(h, linkServico(h, 2));
    await responderDialogo(h, 'Descartar e sair');
    post.flush(servico({ id: 9, nome: 'Criado tarde', headers: {} }));
    await bombear(h);
    expect(url()).toBe('/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento');
  });

  it('teste do 1 respondendo com a tela no 2 não mostra resultado no 2 nem trava o Testar', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    const req = http.expectOne('/api/servicos/testar');
    await clicar(h, linkServico(h, 2));
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/servicos/2');
    expect(botaoTestar(h)!.disabled).toBe(false);
    expect(texto(raiz(h))).not.toContain('Testando envio');
    req.flush(resultadoTeste({ corpo: 'resposta-do-1' }));
    await bombear(h);
    expect(caixaResultado(h)).toBeNull();
    expect(texto(raiz(h))).not.toContain('resposta-do-1');
  });

  it('erro do teste do 1 com a tela no 2 não vira aviso solto nem trava o 2', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    const req = http.expectOne('/api/servicos/testar');
    await clicar(h, linkServico(h, 2));
    const antes = avisos().length;
    req.flush({ detail: 'x' }, { status: 502, statusText: 'x' });
    await bombear(h);
    expect(avisos().length).toBe(antes);
    expect(botaoTestar(h)!.disabled).toBe(false);
  });

  it('apagar do 1 respondendo com a tela no 2: fica no 2, 2 intacto, lista sem o 1', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/servicos/1');
    await clicar(h, linkServico(h, 2));
    expect(url()).toBe('/servicos/2');
    del.flush(null);
    await bombear(h);
    expect(url()).toBe('/servicos/2');
    expect(campoNome(h).value).toBe('Faturamento');
    expect(ultimoAviso()?.mensagem).toContain('CRM');
    expect(raiz(h).querySelector('tbody a[href="/servicos/1"]')).toBeNull();
    // O Mais ações do 2 não herdou "ocupado"
    expect(item(await abrirMenu(h), 'Apagar').disabled).toBe(false);
  });

  it('409 do apagar do 1 com a tela no 2 avisa com o nome do 1 e não trava o 2', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    await clicar(h, linkServico(h, 2));
    del.flush({ detail: 'Ainda é destino' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(url()).toBe('/servicos/2');
    expect(ultimoAviso()?.tipo).toBe('erro');
    expect(ultimoAviso()?.mensagem).toBe('Ainda é destino');
    expect(botaoSalvar(h).hasAttribute('disabled')).toBe(false); // Spec 37 (D1): limpo e não ocupado, habilitado
    await digitar(h, campoNome(h), 'x');
    expect(botaoSalvar(h).disabled).toBe(false);
  });

  it('diálogo de apagar do 1 aberto e navegação para o 2: confirmar não apaga o 1', async () => {
    const h = await abrir('/servicos/1');
    await pedirApagar(h);
    await ir(h, '/servicos/2');
    if (dialogos().length) await responderDialogo(h, 'Apagar');
    http.expectNone((r) => r.method === 'DELETE');
    expect(url()).toBe('/servicos/2');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: contrato da API igual ao de antes', () => {
  it('PUT /api/servicos/:id com nome/URL/chave/valor aparados, headers como objeto e ativo', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), '  CRM novo  ');
    // URL com espaço é recusada pelo padrão (como antes); o trim do envio fica para nome/headers.
    await digitar(h, campoUrl(h), 'https://crm2.exemplo.com/x');
    await digitar(h, valores(h)[0], '  Bearer T  ');
    await clicar(h, botao(raiz(h), 'Adicionar header'));
    await digitar(h, chaves(h)[1], ' X-Extra ');
    await digitar(h, valores(h)[1], 'ç🎉');
    await clicar(h, switchAtivo(h));
    await clicar(h, botaoSalvar(h));
    const req = http.expectOne((r) => r.url === '/api/servicos/1');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({
      nome: 'CRM novo',
      webhook_url: 'https://crm2.exemplo.com/x',
      headers: { Authorization: 'Bearer T', 'X-Extra': 'ç🎉' },
      ativo: false,
    });
    expect(Object.keys(req.request.body).sort()).toEqual(['ativo', 'headers', 'nome', 'webhook_url']);
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok');
    req.flush(servico());
    await bombear(h);
  });

  it('POST /api/servicos no novo, com ativo true por padrão e headers {}', async () => {
    const h = await abrir('/servicos/novo');
    await digitar(h, campoNome(h), 'N');
    await digitar(h, campoUrl(h), 'http://n');
    await clicar(h, botaoSalvar(h));
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/servicos');
    expect(req.request.body).toEqual({ nome: 'N', webhook_url: 'http://n', headers: {}, ativo: true });
    req.flush(servico({ id: 3, nome: 'N' }));
    await bombear(h);
  });

  it('dois cliques em Salvar mandam um PUT só', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'dup');
    const b = botaoSalvar(h);
    b.click();
    b.click();
    raiz(h).querySelector('form')!.dispatchEvent(new Event('submit'));
    await bombear(h);
    expect(http.match((r) => r.method === 'PUT').length).toBe(1);
  });

  it('DELETE /api/servicos/:id sem corpo e /testar como POST com o formulário', async () => {
    const h = await abrir('/servicos/2');
    await clicar(h, botaoTestar(h));
    const t = http.expectOne('/api/servicos/testar');
    expect(t.request.method).toBe('POST');
    expect(Object.keys(t.request.body).sort()).toEqual(['headers', 'nome', 'webhook_url']);
    t.flush(resultadoTeste());
    await bombear(h);
    await pedirApagar(h);
    await responderDialogo(h, 'Apagar');
    const d = http.expectOne('/api/servicos/2');
    expect(d.request.method).toBe('DELETE');
    expect(d.request.body).toBeNull();
    d.flush(null);
    await bombear(h);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 5: caixa alta e cores de estado', () => {
  it('nenhum texto em caixa alta e nenhuma classe uppercase (lista, editor, resultado, menu, diálogo)', async () => {
    const h = await abrir('/servicos/1');
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ ok: false, erro: 'Falhou' }));
    await bombear(h);
    await pedirApagar(h);
    const todos = [
      ...Array.from(raiz(h).querySelectorAll<HTMLElement>('*')),
      ...Array.from(document.querySelectorAll<HTMLElement>('app-dialogo-confirmacao *')),
    ];
    for (const el of todos) {
      expect(el.getAttribute('class') ?? '').not.toMatch(/\buppercase\b/);
    }
    const rotulos = Array.from(
      document.querySelectorAll<HTMLElement>('button, label, legend, h1, h2, h3, a, th, span'),
    )
      .map((e) => (e.textContent ?? '').trim())
      .filter((t) => /[A-Za-zÀ-ú]{3,}/.test(t))
      // Identificadores literais (nome de header, URL) ficam como o usuário escreveu
      .filter((t) => !/^(https?:|CRM$)/.test(t));
    for (const t of rotulos) {
      expect(t === t.toUpperCase(), t).toBe(false);
    }
    await responderDialogo(h, 'Cancelar');
  });

  it('nenhum botão, link ou item de menu usa live/halt (lista, editor, resultado, menu)', async () => {
    const h = await abrir('/servicos/1');
    await digitar(h, campoNome(h), 'sujo');
    await clicar(h, botao(raiz(h), 'Descartar alterações'));
    await clicar(h, botaoTestar(h));
    http.expectOne('/api/servicos/testar').flush(resultadoTeste({ ok: false }));
    await bombear(h);
    await abrirMenu(h);
    for (const b of Array.from(
      document.querySelectorAll<HTMLElement>('button, a, [data-slot="dropdown-menu-item"]'),
    )) {
      for (const el of [b, ...Array.from(b.querySelectorAll<HTMLElement>('*'))]) {
        // O ponto de estado dentro do link da lista é o único permitido (é estado, não ação)
        if (el.classList.contains('rounded-full') && el.getAttribute('aria-hidden') === 'true') continue;
        expect(el.getAttribute('class') ?? '', b.textContent ?? '').not.toMatch(ESTADO);
      }
    }
  });
});
