// Fase 3 da migração: tela de Conversas em duas colunas (lista + detalhe/memória como rotas filhas).
// Ataque: URLs inalteradas (jid com @ e hífen, memória na coluna da direita), pendente com borda
// --halt e sem badge, autorizada com ponto --live + texto, filtro com aria-pressed e estados vazios
// com botão que faz, ação Autorizar na linha (hover/foco, nunca na conversa aberta), erro com Tentar
// de novo, troca rápida de conversa com resposta atrasada, switches que voltam em 409/422, destino
// salvo no jid codificado, guard de apelido/destino sujo, menu ⋯ com confirmação, diálogo de nova
// conversa (validação, normalização, 409, Esc), HTML/RTL/emoji como texto, sentence case e botões
// sem cores de estado.
import { provideMarkdown } from 'ngx-markdown';
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Route, Router, provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Agente, Conversa, Opcoes, Servico, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { StatusService } from '../core/status.service';
import { routes } from '../app.routes';
import { alteracoesPendentesGuard } from '../shared/alteracoes-pendentes.guard';
import { Avisos } from '../shared/avisos';
// Importados estaticamente para os loadComponent das rotas resolverem na hora.
import { ConversasListaPage } from './conversas-lista.page';
import { ConversaPage } from './conversa.page';
import { MemoriaPage } from './memoria/memoria.page';
import { MensagensTab } from './memoria/mensagens.tab';
import { FatosTab } from './memoria/fatos.tab';
import { PerfilTab } from './memoria/perfil.tab';
import { normalizarJid } from './nova-conversa.dialog';

// Spec 24b: os diálogos são <dialog> nativos (Confirmacao e JanelaModal). O jsdom não
// implementa showModal/close: substituídos no protótipo em cada teste e restaurados depois.
const dialogoOriginal = {
  showModal: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'showModal'),
  close: Object.getOwnPropertyDescriptor(HTMLDialogElement.prototype, 'close'),
};
beforeEach(() => {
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
});
afterEach(() => {
  document.querySelectorAll('app-dialogo-confirmacao, app-janela-modal').forEach((d) => d.remove());
  const proto = HTMLDialogElement.prototype as unknown as Record<string, unknown>;
  for (const nome of ['showModal', 'close'] as const) {
    const original = dialogoOriginal[nome];
    if (original) Object.defineProperty(HTMLDialogElement.prototype, nome, original);
    else delete proto[nome];
  }
});

void [ConversasListaPage, ConversaPage, MemoriaPage, MensagensTab, FatosTab, PerfilTab];

// Mesmo importado estaticamente, o loadComponent vira import() de um chunk do bundle de teste,
// que sob carga pode demorar mais que as voltas do bombear() (o teste via 0 requisições). Resolver
// os loadComponent uma vez, antes dos testes, e registrar a rota com component tira essa corrida.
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

let rotaConversas: Route;
beforeAll(async () => {
  const pai = routes.find((r) => r.path === '' && r.children)!;
  rotaConversas = await semLazy(pai.children!.find((r) => r.path === 'conversas')!);
});

@Component({ template: 'fora' })
class Fora {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const GRUPO = '5511999990000-1600000000@g.us';
const PESSOA = '5511988887777@s.whatsapp.net';
const PENDENTE = '5521977770000@s.whatsapp.net';
const PENDENTE2 = '5531966660000@s.whatsapp.net';
// Rotas por conversa.id: o jid (com @ e hífen) não entra mais na URL. Cada jid ganha um id fixo.
const IDS: Record<string, number> = { [GRUPO]: 7, [PESSOA]: 5, [PENDENTE]: 8, [PENDENTE2]: 9 };
function idDe(jid: string): number {
  if (!(jid in IDS)) IDS[jid] = 100 + Object.keys(IDS).length;
  return IDS[jid];
}
const GRUPO_URL = String(idDe(GRUPO));

const OPCOES: Opcoes = {
  modelos: [{ id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' }],
  ferramentas: [],
  tipos_destino: ['AGENTE', 'SERVICO'],
};

const AGENTES: Agente[] = [
  {
    id: 1,
    nome: 'Assistente pessoal',
    system_prompt: 'p',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: true,
    criado_em: '',
    atualizado_em: '',
  },
  {
    id: 2,
    nome: 'Desligado',
    system_prompt: 'p',
    modelo: 'claude-sonnet-5',
    ferramentas: [],
    ativo: false,
    criado_em: '',
    atualizado_em: '',
  },
];

const SERVICOS: Servico[] = [
  { id: 1, nome: 'CRM', webhook_url: 'http://crm', headers: {}, ativo: true, criado_em: '' },
];

function conversa(jid: string, extra: Partial<Conversa> = {}): Conversa {
  return {
    id: idDe(jid),
    numero_id: 1,
    numero_apelido: 'Principal',
    jid,
    apelido: null,
    tipo_jid: jid.endsWith('@g.us') ? 'grupo' : 'individual',
    destino_tipo: 'AGENTE',
    destino_id: 1,
    destino_nome: 'Assistente pessoal',
    autorizada: true,
    responder_sempre: false,
    criada_em: '2026-09-01T10:00:00',
    ultima_mensagem_em: null,
    ...extra,
  };
}

class StatusFalso {
  // Spec 29: as ações de cadastro e destino só aparecem com o perfil conhecido = PESSOAL
  readonly status = signal<Status | null>({ perfil: 'PESSOAL' } as Status);
  readonly erro = signal(false);
  chamadas = 0;
  atualizar(): void {
    this.chamadas++;
  }
}

let http: HttpTestingController;
let statusFalso: StatusFalso;
// "Banco" do backend falso: só os GETs são servidos automaticamente; mutações o teste responde.
let banco: {
  conversas: Conversa[] | { erro: number; detail: unknown };
  segurar: Set<string>;
  tudo401: boolean;
};

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    conversas: [
      conversa(GRUPO, { apelido: 'Família' }),
      conversa(PESSOA, { apelido: 'Abner' }),
      conversa(PENDENTE, {
        destino_tipo: null,
        destino_id: null,
        destino_nome: null,
        autorizada: false,
      }),
      conversa(PENDENTE2, { autorizada: false }),
    ],
    segurar: new Set(),
    tudo401: false,
  };
  statusFalso = new StatusFalso();
  const conversas = rotaConversas;
  TestBed.configureTestingModule({
    providers: [
      // Spec 24b: o Perfil renderiza com o DocsMarkdown (ngx-markdown)
      provideMarkdown(),
      provideRouter(
        [
          { path: 'login', component: Fora },
          { path: 'agentes', component: Fora },
          conversas as Route,
          { path: '', pathMatch: 'full', redirectTo: 'conversas' },
        ],
        withComponentInputBinding(),
        withRouterConfig({ paramsInheritanceStrategy: 'always' }),
      ),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: statusFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function lista(): Conversa[] {
  return Array.isArray(banco.conversas) ? banco.conversas : [];
}

function servir(r: TestRequest): void {
  const url = r.request.url;
  if (banco.tudo401) {
    r.flush({ detail: 'Token expirado' }, { status: 401, statusText: 'Unauthorized' });
    return;
  }
  if (url === '/api/opcoes') return r.flush(OPCOES);
  if (url === '/api/agentes') return r.flush(AGENTES);
  if (url === '/api/servicos') return r.flush(SERVICOS);
  if (url === '/api/conversas') {
    const c = banco.conversas;
    if (!Array.isArray(c)) {
      r.flush({ detail: c.detail }, { status: c.erro, statusText: 'x' });
      return;
    }
    const a = r.request.params.get('autorizada');
    r.flush(a === null ? c : c.filter((x) => x.autorizada === (a === 'true')));
    return;
  }
  const m = /^\/api\/conversas\/([^/]+)(\/[a-z]+)?$/.exec(url);
  if (m) {
    const achada = lista().find((c) => String(c.id) === m[1]);
    if (!achada) {
      r.flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'x' });
      return;
    }
    if (m[2] === '/mensagens') return r.flush({ mensagens: [], proximo: null });
    if (m[2] === '/fatos') return r.flush([]);
    if (m[2] === '/perfil') return r.flush({ jid: achada.jid, conteudo_md: '', atualizado_em: null });
    return r.flush(achada);
  }
  r.flush({ detail: 'rota desconhecida no teste: ' + url }, { status: 404, statusText: 'x' });
}

function servirGets(): void {
  for (const r of http.match(
    (x) => x.method === 'GET' && !banco.segurar.has(x.urlWithParams),
  )) {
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

function colunaLista(h: RouterTestingHarness): HTMLElement {
  const s = raiz(h).querySelector<HTMLElement>('section[aria-labelledby="conversas-titulo-lista"]');
  if (!s) throw new Error('coluna da lista não encontrada');
  return s;
}

function colunaDetalhe(h: RouterTestingHarness): HTMLElement {
  const s = colunaLista(h).nextElementSibling as HTMLElement | null;
  if (!s) throw new Error('coluna do detalhe não encontrada');
  return s;
}

function linkConversa(h: RouterTestingHarness, jid: string): HTMLAnchorElement {
  const router = TestBed.inject(Router);
  const a = Array.from(
    raiz(h).querySelectorAll<HTMLAnchorElement>('ul[aria-label="Conversas"] a[href]'),
  ).find((x) => {
    const segs = router.parseUrl(x.getAttribute('href') ?? '').root.children['primary']?.segments;
    return segs?.map((s) => s.path).join('|') === `conversas|${idDe(jid)}`;
  });
  if (!a) throw new Error(`link da conversa ${jid} não encontrado`);
  return a;
}

function linha(h: RouterTestingHarness, jid: string): HTMLLIElement {
  return linkConversa(h, jid).closest('li') as HTMLLIElement;
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

// Spec 37 (D12): sem destino a linha mostra "Definir destino"; estes testes precisam do "Autorizar".
function comDestino(jid: string): void {
  const lista = banco.conversas as Conversa[];
  banco.conversas = lista.map((c) =>
    c.jid === jid ? conversa(jid, { ...c, destino_tipo: 'AGENTE', destino_id: 1, destino_nome: 'Assistente pessoal' }) : c,
  );
}

function autorizarNaLinha(h: RouterTestingHarness, jid: string): HTMLButtonElement | null {
  return linha(h, jid).querySelector<HTMLButtonElement>('button[aria-label^="Autorizar"]');
}

function filtro(h: RouterTestingHarness, rotulo: string): HTMLButtonElement {
  const b = botao(raiz(h).querySelector('[role="group"][aria-label="Filtro de conversas"]')!, rotulo);
  if (!b) throw new Error(`filtro ${rotulo} não encontrado`);
  return b;
}

// Spec 24b: os interruptores viraram segmentados Sim/Não. Este adaptador lê o segmentado como o
// switch de antes: aria-checked é o "Sim" marcado, click() escolhe a outra opção, disabled é o do "Sim".
const SEGMENTADOS: Record<string, string> = {
  Autorizada: 'conversa-autorizada',
  'Responder sempre': 'conversa-responder',
  Ilimitado: 'conversa-ilimitado',
};

interface ComoSwitch {
  getAttribute(nome: string): string | null;
  click(): void;
  readonly disabled: boolean;
}

function sw(h: RouterTestingHarness, rotulo: string): ComoSwitch {
  const prefixo = SEGMENTADOS[rotulo];
  const sim = raiz(h).querySelector<HTMLButtonElement>(`#${prefixo}-sim`);
  const nao = raiz(h).querySelector<HTMLButtonElement>(`#${prefixo}-nao`);
  if (!sim || !nao) throw new Error(`switch ${rotulo} não encontrado`);
  const ligado = () => sim.getAttribute('aria-pressed') === 'true';
  return {
    getAttribute: (nome) => (nome === 'aria-checked' ? String(ligado()) : sim.getAttribute(nome)),
    click: () => (ligado() ? nao : sim).click(),
    get disabled() {
      return sim.disabled;
    },
  };
}

function apelido(h: RouterTestingHarness): HTMLInputElement {
  return raiz(h).querySelector('#conversa-apelido') as HTMLInputElement;
}

function titulo(h: RouterTestingHarness): string {
  return texto(colunaDetalhe(h).querySelector('h2'));
}

async function digitar(h: RouterTestingHarness, el: HTMLInputElement, valor: string): Promise<void> {
  el.value = valor;
  el.dispatchEvent(new Event('input'));
  await bombear(h, 2);
}

async function escolher(h: RouterTestingHarness, id: string, valor: string): Promise<void> {
  const s = document.querySelector<HTMLSelectElement>(`select#${id}`);
  if (!s) throw new Error(`select ${id} não encontrado`);
  s.value = valor;
  s.dispatchEvent(new Event('change'));
  await bombear(h, 2);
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

// Spec 24b: o menu ⋯ virou o cartão "Mais ações", com os botões visíveis.
async function abrirMenu(h: RouterTestingHarness): Promise<HTMLElement[]> {
  const cartao = raiz(h).querySelector<HTMLElement>('section[aria-labelledby="titulo-mais-acoes"]');
  if (!cartao) throw new Error('menu ⋯ não encontrado');
  await bombear(h, 1);
  return Array.from(cartao.querySelectorAll<HTMLElement>('button'));
}

function item(itens: HTMLElement[], rotulo: string): HTMLElement {
  const i = itens.find((x) => x.textContent?.includes(rotulo));
  if (!i) throw new Error(`item ${rotulo} não está no menu`);
  return i;
}

function ultimoAviso(): string | undefined {
  return TestBed.inject(Avisos).lista().at(-1)?.mensagem;
}

function beforeUnloadBloqueado(): boolean {
  const ev = new Event('beforeunload', { cancelable: true });
  window.dispatchEvent(ev);
  return ev.defaultPrevented;
}

function limparOverlays(): void {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
}

const ESTADO = /(^|[\s:])(bg|text|border|ring|fill|stroke|outline|before:bg)-(live|halt)\b/;

beforeEach(() => configurar());

afterEach(() => {
  limparOverlays();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: rotas em duas colunas com URLs inalteradas', () => {
  it('/conversas tem :id (com guard) e :id/memoria (mensagens, fatos, perfil) como filhas', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const conv = pai.children!.find((r) => r.path === 'conversas')!;
    const filhos = conv.children ?? [];
    const det = filhos.find((r) => r.path === ':id');
    expect(det?.canDeactivate).toContain(alteracoesPendentesGuard);
    const mem = filhos.find((r) => r.path === ':id/memoria');
    expect(mem).toBeDefined();
    const abas = (mem!.children ?? []).map((r) => r.path);
    expect(abas).toEqual(expect.arrayContaining(['', 'mensagens', 'fatos', 'perfil']));
    expect(mem!.children!.find((r) => r.path === '')?.redirectTo).toBe('mensagens');
    // Nada de rota plana antiga concorrendo com as filhas.
    expect(pai.children!.some((r) => r.path?.startsWith('conversas/'))).toBe(false);
  });

  it.each([`/conversas/${GRUPO_URL}`])(
    '%s abre a lista à esquerda e o detalhe à direita, com uma consulta só pelo id',
    async (caminho) => {
      banco.segurar.add(`/api/conversas/${GRUPO_URL}`);
      const h = await abrir(caminho);
      const reqs = http.match(`/api/conversas/${GRUPO_URL}`);
      expect(reqs.length).toBe(1);
      reqs[0].flush(lista()[0]);
      await bombear(h);
      expect(TestBed.inject(Router).parseUrl(url()).root.children['primary'].segments.map((s) => s.path)).toEqual(['conversas', String(idDe(GRUPO))]);
      expect(colunaLista(h).classList).toContain('conversas__lista');
      expect(texto(colunaLista(h).querySelector('ul'))).toContain('Abner');
      expect(titulo(h)).toBe('Família');
      expect(texto(colunaDetalhe(h))).toContain(GRUPO);
      expect(texto(colunaDetalhe(h))).not.toContain('Escolha uma conversa');
      http.expectNone('/api/conversas/5511999990000-1600000000@g.us');
    },
  );

  it('/conversas/:id/memoria redireciona para mensagens e abre NA coluna da direita, com a lista ao lado', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}/memoria`);
    expect(url()).toContain('/memoria/mensagens');
    expect(url()).toContain(`/conversas/${idDe(GRUPO)}`);
    expect(colunaLista(h).querySelector('ul[aria-label="Conversas"]')).not.toBeNull();
    const direita = colunaDetalhe(h);
    expect(direita.querySelector('app-memoria-page')).not.toBeNull();
    expect(direita.querySelector('app-conversa-page')).toBeNull();
    expect(raiz(h).querySelector('#conversa-apelido')).toBeNull();
    expect(texto(direita)).not.toContain('Escolha uma conversa');
  });

  it.each(['mensagens', 'fatos', 'perfil'])(
    '/conversas/:id/memoria/%s pede a aba certa pelo id',
    async (aba) => {
      const h = await abrir(`/conversas/${idDe(GRUPO)}/memoria/${aba}`);
      expect(url().endsWith(`/memoria/${aba}`)).toBe(true);
      expect(colunaDetalhe(h).querySelector('app-memoria-page')).not.toBeNull();
      // Já foi servida; a URL codificada foi a única usada
      http.expectNone((r) => r.url.includes('@g.us'));
    },
  );

  it('/conversas sem detalhe pede para escolher uma conversa e não mostra editor', async () => {
    const h = await abrir('/conversas');
    expect(texto(colunaDetalhe(h))).toContain('Escolha uma conversa na lista');
    expect(raiz(h).querySelector('#conversa-apelido')).toBeNull();
  });

  it('clicar numa conversa navega sem recarregar a lista; seleção com aria-current e barra', async () => {
    const h = await abrir('/conversas');
    linkConversa(h, GRUPO).click();
    await bombear(h);
    expect(url()).toContain(`/conversas/${idDe(GRUPO)}`);
    http.expectNone((r) => r.url === '/api/conversas');
    const sel = linkConversa(h, GRUPO);
    expect(sel.getAttribute('aria-current')).toBe('page');
    expect(sel.classList).toContain('conversas__link--atual');
    expect(linkConversa(h, PESSOA).getAttribute('aria-current')).toBeNull();
    expect(titulo(h)).toBe('Família');
  });

  it('na memória, a conversa continua selecionada na lista', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}/memoria/fatos`);
    expect(linkConversa(h, GRUPO).getAttribute('aria-current')).toBe('page');
  });

  it('botão Memória do detalhe leva à memória da mesma conversa (jid com @ e hífen)', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    const mem = Array.from(colunaDetalhe(h).querySelectorAll<HTMLAnchorElement>('a[href]')).find(
      (a) => texto(a) === 'Memória',
    )!;
    expect(mem).toBeDefined();
    mem.click();
    await bombear(h);
    expect(url()).toContain('/memoria/mensagens');
    const segs = TestBed.inject(Router)
      .parseUrl(url())
      .root.children['primary'].segments.map((s) => s.path);
    expect(segs).toEqual(['conversas', String(idDe(GRUPO)), 'memoria', 'mensagens']);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: lista de conversas', () => {
  // Spec 24b: o estado vai numa otz-tag com ícone e texto (Pendente com pi-clock, Autorizada com
  // pi-check-circle), nada só por cor.
  it('pendente e autorizada: tag com ícone e texto, sem cor de estado na linha', async () => {
    const h = await abrir('/conversas');
    const pend = linha(h, PENDENTE);
    const tagPend = pend.querySelector<HTMLElement>('[data-autorizada="false"]')!;
    expect(tagPend).not.toBeNull();
    expect(texto(tagPend)).toBe('Pendente');
    expect(tagPend.classList).toContain('otz-tag');
    expect(tagPend.querySelector('i.pi-clock')?.getAttribute('aria-hidden')).toBe('true');
    expect(pend.getAttribute('class') ?? '').not.toMatch(ESTADO);

    const aut = linha(h, GRUPO);
    expect(aut.querySelector('[data-autorizada="false"]')).toBeNull();
    const tagAut = aut.querySelector<HTMLElement>('[data-autorizada="true"]')!;
    expect(texto(tagAut)).toBe('Autorizada');
    expect(tagAut.classList).toContain('otz-tag--concluido');
    expect(tagAut.querySelector('i.pi-check-circle')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('filtro Todas/Autorizadas/Pendentes com aria-pressed e o parâmetro certo', async () => {
    const h = await abrir('/conversas');
    const estado = () =>
      ['Todas', 'Autorizadas', 'Pendentes'].map((r) => filtro(h, r).getAttribute('aria-pressed'));
    expect(estado()).toEqual(['true', 'false', 'false']);

    banco.segurar.add('/api/conversas?autorizada=false');
    filtro(h, 'Pendentes').click();
    await bombear(h, 2);
    const req = http.expectOne((r) => r.url === '/api/conversas');
    expect(req.request.params.get('autorizada')).toBe('false');
    req.flush(lista().filter((c) => !c.autorizada));
    banco.segurar.clear();
    await bombear(h);
    expect(estado()).toEqual(['false', 'false', 'true']);
    expect(raiz(h).querySelectorAll('ul[aria-label="Conversas"] li').length).toBe(2);

    filtro(h, 'Autorizadas').click();
    await bombear(h);
    expect(estado()).toEqual(['false', 'true', 'false']);
    expect(raiz(h).querySelectorAll('ul[aria-label="Conversas"] li').length).toBe(2);

    filtro(h, 'Todas').click();
    await bombear(h);
    expect(estado()).toEqual(['true', 'false', 'false']);
    expect(raiz(h).querySelectorAll('ul[aria-label="Conversas"] li').length).toBe(4);
  });

  it('filtro selecionado não usa cor de estado', async () => {
    const h = await abrir('/conversas');
    for (const r of ['Todas', 'Autorizadas', 'Pendentes']) {
      expect(filtro(h, r).getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
  });

  it('vazio em Pendentes: frase + "Ver todas" que troca o filtro', async () => {
    banco.conversas = [conversa(GRUPO)];
    const h = await abrir('/conversas');
    filtro(h, 'Pendentes').click();
    await bombear(h);
    expect(texto(colunaLista(h))).toContain('Nenhuma conversa pendente');
    botao(colunaLista(h), 'Ver todas')!.click();
    await bombear(h);
    expect(filtro(h, 'Todas').getAttribute('aria-pressed')).toBe('true');
    expect(linkConversa(h, GRUPO)).toBeDefined();
  });

  it('vazio em Autorizadas: frase + "Ver pendentes" que troca o filtro', async () => {
    banco.conversas = [conversa(PENDENTE, { autorizada: false })];
    const h = await abrir('/conversas');
    filtro(h, 'Autorizadas').click();
    await bombear(h);
    expect(texto(colunaLista(h))).toContain('Nenhuma conversa autorizada');
    botao(colunaLista(h), 'Ver pendentes')!.click();
    await bombear(h);
    expect(filtro(h, 'Pendentes').getAttribute('aria-pressed')).toBe('true');
    expect(linkConversa(h, PENDENTE)).toBeDefined();
  });

  it('vazio em Todas: frase + "Nova conversa" que abre o diálogo', async () => {
    banco.conversas = [];
    const h = await abrir('/conversas');
    // Spec 24b: o vazio de Todas fica no cartão da lista (a coluna de detalhe some)
    const esquerda = colunaLista(h);
    expect(texto(esquerda)).toContain('Nenhuma conversa ainda');
    expect(texto(raiz(h))).not.toContain('Escolha uma conversa');
    botao(esquerda, 'Nova conversa')!.click();
    await bombear(h);
    expect(document.querySelector('#nova-jid')).not.toBeNull();
  });

  it('Autorizar na linha: visível no hover e no foco de teclado, focável, só em pendente', async () => {
    comDestino(PENDENTE);
    const h = await abrir('/conversas');
    const li = linha(h, PENDENTE);
    const b = autorizarNaLinha(h, PENDENTE)!;
    expect(b).not.toBeNull();
    // Spec 24b: sempre visível (não só no hover), como botão secundário
    expect(b.classList).toContain('otz-botao--secundario');
    expect(b.getAttribute('class') ?? '').not.toMatch(/opacity/);
    expect(b.getAttribute('tabindex')).not.toBe('-1');
    expect(b.disabled).toBe(false);
    expect(b.getAttribute('class') ?? '').not.toMatch(/\b(hidden|invisible)\b/);
    expect(b.getAttribute('class') ?? '').not.toMatch(ESTADO);
    expect(b.getAttribute('aria-label')).toBe('Autorizar 21 97777-0000');
    // Foco de teclado: focar o link da linha põe a linha em focus-within
    linkConversa(h, PENDENTE).focus();
    expect(li.matches(':focus-within')).toBe(true);
    b.focus();
    expect(document.activeElement).toBe(b);
    expect(autorizarNaLinha(h, GRUPO)).toBeNull();
  });

  it('Autorizar não aparece na conversa aberta e volta a aparecer ao trocar de conversa', async () => {
    comDestino(PENDENTE);
    const h = await abrir(`/conversas/${idDe(PENDENTE2)}`);
    expect(autorizarNaLinha(h, PENDENTE2)).toBeNull();
    expect(autorizarNaLinha(h, PENDENTE)).not.toBeNull();
    linkConversa(h, PENDENTE).click();
    await bombear(h);
    expect(url()).toContain(`/conversas/${idDe(PENDENTE)}`);
    expect(autorizarNaLinha(h, PENDENTE)).toBeNull();
    expect(autorizarNaLinha(h, PENDENTE2)).not.toBeNull();
  });

  it('Autorizar na linha: PUT no jid codificado; sucesso tira a borda --halt e atualiza o status', async () => {
    const h = await abrir('/conversas');
    autorizarNaLinha(h, PENDENTE2)!.click();
    await bombear(h, 2);
    const req = http.expectOne(`/api/conversas/${idDe(PENDENTE2)}`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ autorizada: true });
    req.flush(conversa(PENDENTE2, { autorizada: true }));
    await bombear(h);
    expect(linha(h, PENDENTE2).querySelector('[data-autorizada="false"]')).toBeNull();
    expect(autorizarNaLinha(h, PENDENTE2)).toBeNull();
    expect(statusFalso.chamadas).toBeGreaterThan(0);
    expect(ultimoAviso()).toBe('Conversa autorizada.');
  });

  it('Autorizar na linha: 409 vira aviso com o detail e a linha continua pendente', async () => {
    comDestino(PENDENTE);
    const h = await abrir('/conversas');
    autorizarNaLinha(h, PENDENTE)!.click();
    await bombear(h, 2);
    http
      .expectOne(`/api/conversas/${idDe(PENDENTE)}`)
      .flush({ detail: 'Defina o destino antes de autorizar' }, { status: 409, statusText: 'x' });
    await bombear(h);
    // Spec 24b: o 409 de autorizar sem destino tem o texto da tela, não o detail técnico
    expect(ultimoAviso()).toBe('Defina o destino da conversa antes de autorizar.');
    expect(linha(h, PENDENTE).querySelector('[data-autorizada="false"]')).not.toBeNull();
    expect(autorizarNaLinha(h, PENDENTE)!.disabled).toBe(false);
  });

  it('dois cliques em Autorizar mandam um PUT só', async () => {
    comDestino(PENDENTE);
    const h = await abrir('/conversas');
    const b = autorizarNaLinha(h, PENDENTE2)!;
    b.click();
    b.click();
    await bombear(h, 2);
    autorizarNaLinha(h, PENDENTE)!.click();
    await bombear(h, 2);
    const reqs = http.match((r) => r.method === 'PUT');
    expect(reqs.length).toBe(1);
    reqs[0].flush(conversa(PENDENTE2));
  });

  it('erro da API: mensagem em role=alert, sem estado vazio, e Tentar de novo recarrega', async () => {
    banco.conversas = { erro: 500, detail: 'database is locked' };
    const h = await abrir('/conversas');
    const alerta = colunaLista(h).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('database is locked');
    expect(texto(raiz(h))).not.toContain('Nenhuma conversa');
    expect(texto(raiz(h))).not.toContain('Escolha uma conversa');
    banco.conversas = [conversa(GRUPO, { apelido: 'Família' })];
    botao(alerta!, 'Tentar de novo')!.click();
    await bombear(h);
    expect(colunaLista(h).querySelector('[role="alert"]')).toBeNull();
    expect(linkConversa(h, GRUPO)).toBeDefined();
  });

  it('erro sem detail (status 0) ainda mostra mensagem legível', async () => {
    banco.segurar.add('/api/conversas');
    const h = await abrir('/conversas');
    http
      .expectOne('/api/conversas')
      .error(new ProgressEvent('error'), { status: 0, statusText: '' });
    await bombear(h);
    const t = texto(colunaLista(h).querySelector('[role="alert"]'));
    expect(t.length).toBeGreaterThan(5);
    expect(t).not.toMatch(/undefined|\[object|null/);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: detalhe da conversa', () => {
  it('trocar rápido de conversa: resposta atrasada da anterior não aparece na atual', async () => {
    const A = `/api/conversas/${GRUPO_URL}`;
    const B = `/api/conversas/${idDe(PESSOA)}`;
    banco.segurar.add(A);
    banco.segurar.add(B);
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    linkConversa(h, PESSOA).click();
    await bombear(h);
    expect(url()).toContain(`/conversas/${idDe(PESSOA)}`);
    // B chega primeiro, A (da conversa anterior) chega depois
    const reqB = http.match(B);
    const reqA = http.match(A);
    expect(reqB.length).toBe(1);
    reqB[0].flush(conversa(PESSOA, { apelido: 'Abner' }));
    await bombear(h, 2);
    for (const r of reqA) if (!r.cancelled) r.flush(conversa(GRUPO, { apelido: 'Família' }));
    await bombear(h);
    expect(titulo(h)).toBe('Abner');
    expect(apelido(h).value).toBe('Abner');
    expect(texto(colunaDetalhe(h))).not.toContain(GRUPO);
  });

  it('trocar rápido de conversa: a anterior chegando antes da atual não aparece enquanto carrega', async () => {
    const A = `/api/conversas/${GRUPO_URL}`;
    const B = `/api/conversas/${idDe(PESSOA)}`;
    banco.segurar.add(A);
    banco.segurar.add(B);
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    linkConversa(h, PESSOA).click();
    await bombear(h);
    for (const r of http.match(A)) if (!r.cancelled) r.flush(conversa(GRUPO, { apelido: 'Família' }));
    await bombear(h, 2);
    // URL já é da PESSOA: não pode mostrar "Família" nem deixar editar o apelido dela
    expect(texto(colunaDetalhe(h))).not.toContain('Família');
    expect(raiz(h).querySelector('#conversa-apelido')).toBeNull();
    http.match(B).forEach((r) => r.flush(conversa(PESSOA, { apelido: 'Abner' })));
    await bombear(h);
    expect(titulo(h)).toBe('Abner');
  });

  it('switch Autorizada: 409 volta para desligado e mostra o aviso', async () => {
    const h = await abrir(`/conversas/${idDe(PENDENTE)}`);
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('false');
    sw(h, 'Autorizada').click();
    await bombear(h, 2);
    const req = http.expectOne(`/api/conversas/${idDe(PENDENTE)}`);
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ autorizada: true });
    req.flush(
      { detail: 'Defina o destino (PUT /api/conversas/{jid}/destino) antes de autorizar' },
      { status: 409, statusText: 'x' },
    );
    await bombear(h);
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('false');
    expect(sw(h, 'Autorizada').disabled).toBe(false);
    expect(ultimoAviso()).toContain('Defina o destino');
    expect(texto(colunaDetalhe(h))).toContain('Pendente: as mensagens são ignoradas');
  });

  it('switch Autorizada: 409 duas vezes seguidas ainda volta (o [checked] não fica preso)', async () => {
    const h = await abrir(`/conversas/${idDe(PENDENTE)}`);
    for (let i = 0; i < 2; i++) {
      sw(h, 'Autorizada').click();
      await bombear(h, 2);
      http
        .expectOne(`/api/conversas/${idDe(PENDENTE)}`)
        .flush({ detail: 'sem destino' }, { status: 409, statusText: 'x' });
      await bombear(h);
      expect(sw(h, 'Autorizada').getAttribute('aria-checked'), `tentativa ${i + 1}`).toBe('false');
    }
  });

  it('switch Responder sempre: 422 volta e mostra aviso legível (lista de validação)', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Responder sempre').click();
    await bombear(h, 2);
    const req = http.expectOne(`/api/conversas/${GRUPO_URL}`);
    expect(req.request.body).toEqual({ responder_sempre: true });
    req.flush(
      { detail: [{ loc: ['body', 'responder_sempre'], msg: 'Input should be a valid boolean' }] },
      { status: 422, statusText: 'x' },
    );
    await bombear(h);
    expect(sw(h, 'Responder sempre').getAttribute('aria-checked')).toBe('false');
    expect(ultimoAviso()).toBe('responder_sempre: Input should be a valid boolean');
  });

  it('switch Autorizada desligando: 409 volta para ligado', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('true');
    sw(h, 'Autorizada').click();
    await bombear(h, 2);
    await responderDialogo(h, 'Revogar'); // Spec 37 (D4): revogar pede confirmação
    const req = http.expectOne(`/api/conversas/${GRUPO_URL}`);
    expect(req.request.body).toEqual({ autorizada: false });
    req.flush({ detail: 'não pode' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('true');
  });

  it('switch com sucesso: fica no novo estado, atualiza status e a linha da lista', async () => {
    const h = await abrir(`/conversas/${idDe(PENDENTE2)}`);
    sw(h, 'Autorizada').click();
    await bombear(h, 2);
    http
      .expectOne(`/api/conversas/${idDe(PENDENTE2)}`)
      .flush(conversa(PENDENTE2, { autorizada: true }));
    await bombear(h);
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('true');
    expect(statusFalso.chamadas).toBeGreaterThan(0);
    expect(linha(h, PENDENTE2).querySelector('[data-autorizada="false"]')).toBeNull();
    expect(ultimoAviso()).toBe('Conversa autorizada.');
  });

  it('switch desabilitado enquanto salva: segundo clique não manda outro PUT', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Responder sempre').click();
    await bombear(h, 2);
    sw(h, 'Responder sempre').click();
    sw(h, 'Autorizada').click();
    await bombear(h, 2);
    const reqs = http.match((r) => r.method === 'PUT');
    expect(reqs.length).toBe(1);
    reqs[0].flush(conversa(GRUPO, { responder_sempre: true }));
  });

  it.each([
    ['SERVICO', '1', conversa(GRUPO), 'CRM (Serviço)'],
    [
      'AGENTE',
      '1',
      conversa(GRUPO, { destino_tipo: 'SERVICO', destino_id: 1, destino_nome: 'CRM' }),
      'Assistente pessoal (Agente)',
    ],
  ])(
    'destino %s: PUT /destino no jid codificado com {tipo, id} numérico',
    async (tipo, id, inicial, rotulo) => {
      banco.conversas = [inicial];
      const h = await abrir(`/conversas/${idDe(GRUPO)}`);
      const trocar = () => botao(colunaDetalhe(h), 'Trocar destino')!;
      expect(trocar().disabled).toBe(true);
      await escolher(h, 'conversa-tipo', tipo);
      await escolher(h, 'conversa-destino', id);
      expect(trocar().disabled).toBe(false);
      trocar().click();
      await bombear(h, 2);
      const req = http.expectOne(`/api/conversas/${GRUPO_URL}/destino`);
      expect(req.request.method).toBe('PUT');
      expect(req.request.body).toEqual({ tipo, id: 1 });
      req.flush(
        conversa(GRUPO, {
          destino_tipo: tipo,
          destino_id: 1,
          destino_nome: tipo === 'SERVICO' ? 'CRM' : 'Assistente pessoal',
        }),
      );
      await bombear(h);
      expect(texto(colunaDetalhe(h))).toContain(`Atual: ${rotulo}`);
      expect(trocar().disabled).toBe(true);
      expect(ultimoAviso()).toBe('Destino trocado.');
    },
  );

  it('destino: agente inativo aparece desabilitado no select', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    const op = document.querySelector<HTMLOptionElement>('select#conversa-destino option[value="2"]');
    expect(op?.disabled).toBe(true);
    expect(texto(op)).toContain('(inativo)');
  });

  it('erro ao carregar a conversa: role=alert com Tentar de novo que recarrega', async () => {
    banco.segurar.add(`/api/conversas/${GRUPO_URL}`);
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    http
      .expectOne(`/api/conversas/${GRUPO_URL}`)
      .flush({ detail: 'database is locked' }, { status: 500, statusText: 'x' });
    await bombear(h);
    const alerta = colunaDetalhe(h).querySelector('[role="alert"]')!;
    expect(texto(alerta)).toContain('database is locked');
    banco.segurar.clear();
    botao(alerta, 'Tentar de novo')!.click();
    await bombear(h);
    expect(titulo(h)).toBe('Família');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: guard de alterações não salvas', () => {
  it('apelido sujo: trocar de conversa pergunta; Continuar editando mantém o texto', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), 'Família 2');
    linkConversa(h, PESSOA).click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(url()).toContain(`/conversas/${idDe(GRUPO)}`);
    expect(apelido(h).value).toBe('Família 2');
  });

  it('apelido sujo: Descartar e sair navega e carrega a outra', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), 'Família 2');
    linkConversa(h, PESSOA).click();
    await bombear(h);
    await responderDialogo(h, 'Descartar e sair');
    expect(url()).toContain(`/conversas/${idDe(PESSOA)}`);
    expect(apelido(h).value).toBe('Abner');
  });

  it('apelido só com espaços a mais nas pontas não conta como alteração', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), '  Família  ');
    linkConversa(h, PESSOA).click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toContain(`/conversas/${idDe(PESSOA)}`);
  });

  it('destino sujo: ir para a Memória pergunta', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await escolher(h, 'conversa-tipo', 'SERVICO');
    await escolher(h, 'conversa-destino', '1');
    void TestBed.inject(Router).navigate(['/conversas', idDe(GRUPO), 'memoria']);
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(url()).not.toContain('memoria');
  });

  it('beforeunload só bloqueia com apelido ou destino sujo', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(beforeUnloadBloqueado()).toBe(false);
    await digitar(h, apelido(h), 'x');
    expect(beforeUnloadBloqueado()).toBe(true);
    await digitar(h, apelido(h), 'Família');
    expect(beforeUnloadBloqueado()).toBe(false);
    await escolher(h, 'conversa-tipo', 'SERVICO');
    await escolher(h, 'conversa-destino', '1');
    expect(beforeUnloadBloqueado()).toBe(true);
  });

  it('salvar apelido limpa o sujo: trocar não pergunta', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), '  Família 2  ');
    botao(colunaDetalhe(h), 'Salvar apelido')!.click();
    await bombear(h, 2);
    const req = http.expectOne(`/api/conversas/${GRUPO_URL}`);
    expect(req.request.body).toEqual({ apelido: 'Família 2' });
    req.flush(conversa(GRUPO, { apelido: 'Família 2' }));
    await bombear(h);
    linkConversa(h, PESSOA).click();
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toContain(`/conversas/${idDe(PESSOA)}`);
  });

  it('apagar o apelido manda null (não string vazia)', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), '   ');
    botao(colunaDetalhe(h), 'Salvar apelido')!.click();
    await bombear(h, 2);
    const req = http.expectOne(`/api/conversas/${GRUPO_URL}`);
    expect(req.request.body).toEqual({ apelido: null });
    req.flush(conversa(GRUPO));
  });

  it('401 com apelido sujo vai para /login sem ficar preso no diálogo', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), 'sujo');
    botao(colunaDetalhe(h), 'Salvar apelido')!.click();
    await bombear(h, 2);
    http
      .expectOne(`/api/conversas/${GRUPO_URL}`)
      .flush({ detail: 'Token inválido' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(h);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/login?motivo=sessao&volta=%2Fconversas%2F7');
  });

  it('dois cliques seguidos com o form sujo abrem só um diálogo', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), 'sujo');
    linkConversa(h, PESSOA).click();
    linkConversa(h, PENDENTE).click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(dialogos().length).toBe(0);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: menu ⋯', () => {
  it('Recomeçar conversa: Cancelar não chama a API; confirmar faz POST /limpar no jid codificado', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    item(await abrirMenu(h), 'Recomeçar conversa').click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Cancelar');
    http.expectNone(`/api/conversas/${GRUPO_URL}/limpar`);
    item(await abrirMenu(h), 'Recomeçar conversa').click();
    await bombear(h);
    await responderDialogo(h, 'Recomeçar conversa');
    const req = http.expectOne(`/api/conversas/${GRUPO_URL}/limpar`);
    expect(req.request.method).toBe('POST');
    req.flush(conversa(GRUPO, { apelido: 'Família' }));
    await bombear(h);
    expect(ultimoAviso()).toContain('Contexto limpo');
    expect(url()).toContain(`/conversas/${idDe(GRUPO)}`);
  });

  it('Apagar: Cancelar (e Esc) não chamam a API', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    expect(dialogos().length).toBe(1);
    expect(texto(dialogos()[0])).toContain('Família');
    await responderDialogo(h, 'Cancelar');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    const d = dialogos()[0];
    // Spec 24b: <dialog> nativo; no navegador o Esc vira o evento cancel (o jsdom não o gera).
    d.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    (d.closest('dialog') ?? d).dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(h);
    expect(dialogos().length).toBe(0);
    http.expectNone((r) => r.method === 'DELETE');
  });

  it('Apagar confirmado com apelido sujo: DELETE, volta para /conversas sem perguntar, some da lista', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, apelido(h), 'sujo');
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const req = http.expectOne(`/api/conversas/${GRUPO_URL}`);
    expect(req.request.method).toBe('DELETE');
    req.flush(null);
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(url()).toBe('/conversas');
    expect(texto(colunaLista(h))).not.toContain('Família');
    expect(ultimoAviso()).toBe('Conversa apagada.');
  });

  it('Apagar com erro: aviso com detail e continua na conversa', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    http
      .expectOne(`/api/conversas/${GRUPO_URL}`)
      .flush({ detail: 'database is locked' }, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()).toBe('database is locked');
    expect(url()).toContain(`/conversas/${idDe(GRUPO)}`);
    expect(titulo(h)).toBe('Família');
  });

  it('itens do menu e botão de confirmação não usam live/halt nem variante destructive', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    const itens = await abrirMenu(h);
    for (const i of itens) {
      for (const el of [i, ...Array.from(i.querySelectorAll('*'))]) {
        expect(el.getAttribute('class') ?? '').not.toMatch(ESTADO);
      }
      expect(i.getAttribute('data-variant')).not.toBe('destructive');
    }
    item(itens, 'Apagar').click();
    await bombear(h);
    const confirmar = botao(dialogos()[0], 'Apagar')!;
    expect(confirmar.getAttribute('class') ?? '').not.toMatch(ESTADO);
    await responderDialogo(h, 'Cancelar');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: nova conversa', () => {
  async function abrirNova(h: RouterTestingHarness): Promise<HTMLElement> {
    // Spec 24b: o botão fica no cabeçalho da página, fora do cartão da lista
    botao(raiz(h).querySelector('header')!, 'Nova conversa')!.click();
    await bombear(h);
    const jid = document.querySelector('#nova-jid');
    if (!jid) throw new Error('diálogo de nova conversa não abriu');
    return jid.closest('[role="dialog"]') as HTMLElement;
  }

  function campoJid(): HTMLInputElement {
    return document.querySelector('#nova-jid') as HTMLInputElement;
  }

  async function preencherJid(h: RouterTestingHarness, valor: string): Promise<void> {
    const c = campoJid();
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    c.dispatchEvent(new Event('blur'));
    await bombear(h, 2);
  }

  function cadastrar(d: HTMLElement): HTMLButtonElement {
    return botao(d, 'Cadastrar')!;
  }

  it('normalizarJid: +, espaços, número puro e grupo', () => {
    expect(normalizarJid(' +5511999999999 ')).toBe('5511999999999@s.whatsapp.net');
    expect(normalizarJid('120363000000000000@g.us')).toBe('120363000000000000@g.us');
    expect(normalizarJid(GRUPO)).toBe(GRUPO);
  });

  it('jid vazio: "Informe o jid." e Cadastrar desabilitado', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, '');
    expect(texto(d)).toContain('Informe o jid.');
    expect(campoJid().getAttribute('aria-invalid')).toBe('true');
    expect(cadastrar(d).disabled).toBe(true);
  });

  it.each(['lixo', 'abc@', '123', '5511 9999 9999', '<script>@x'])(
    'jid inválido "%s": mensagem de jid inválido e nada é enviado',
    async (valor) => {
      const h = await abrir('/conversas');
      const d = await abrirNova(h);
      await escolher(h, 'nova-destino', '1');
      await preencherJid(h, valor);
      expect(texto(d)).toContain('Jid inválido');
      expect(cadastrar(d).disabled).toBe(true);
      (d.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
      await bombear(h, 2);
      http.expectNone((r) => r.method === 'POST');
    },
  );

  it.each([
    ['5511999999999', '5511999999999@s.whatsapp.net'],
    ['+5511999999999', '5511999999999@s.whatsapp.net'],
    ['  5511999999999  ', '5511999999999@s.whatsapp.net'],
    ['120363000000000000@g.us', '120363000000000000@g.us'],
    [GRUPO, GRUPO],
  ])('jid "%s" é aceito e vai no POST como %s', async (bruto, esperado) => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, bruto);
    const ap = document.querySelector('#nova-apelido') as HTMLInputElement;
    ap.value = '  Zé 🎉  ';
    ap.dispatchEvent(new Event('input'));
    await escolher(h, 'nova-destino', '1');
    expect(texto(d)).not.toContain('Jid inválido');
    expect(cadastrar(d).disabled).toBe(false);
    cadastrar(d).click();
    await bombear(h, 2);
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/conversas');
    expect(req.request.body).toEqual({
      jid: esperado,
      apelido: 'Zé 🎉',
      destino_tipo: 'AGENTE',
      destino_id: 1,
      responder_sempre: false,
    });
    req.flush(conversa(esperado, { apelido: 'Zé 🎉' }), { status: 201, statusText: 'Created' });
    banco.conversas = [...lista(), conversa(esperado, { apelido: 'Zé 🎉' })];
    await bombear(h);
    expect(document.querySelector('#nova-jid')).toBeNull();
    const segs = TestBed.inject(Router)
      .parseUrl(url())
      .root.children['primary'].segments.map((s) => s.path);
    expect(segs).toEqual(['conversas', String(idDe(esperado))]);
    expect(ultimoAviso()).toBe('Conversa cadastrada.');
    expect(statusFalso.chamadas).toBeGreaterThan(0);
  });

  it('apelido só com espaços vai como null; serviço como destino manda SERVICO', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, '5511999999999');
    const ap = document.querySelector('#nova-apelido') as HTMLInputElement;
    ap.value = '    ';
    ap.dispatchEvent(new Event('input'));
    await escolher(h, 'nova-tipo', 'SERVICO');
    await escolher(h, 'nova-destino', '1');
    cadastrar(d).click();
    await bombear(h, 2);
    const req = http.expectOne((r) => r.method === 'POST');
    expect(req.request.body.apelido).toBeNull();
    expect(req.request.body.destino_tipo).toBe('SERVICO');
    expect(req.request.body.destino_id).toBe(1);
    req.flush(conversa('5511999999999@s.whatsapp.net'), { status: 201, statusText: 'x' });
    await bombear(h);
  });

  it('trocar o tipo zera o destino escolhido (não manda id de agente como serviço)', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, '5511999999999');
    await escolher(h, 'nova-destino', '1');
    await escolher(h, 'nova-tipo', 'SERVICO');
    expect(cadastrar(d).disabled).toBe(true);
  });

  it('200 (jid já existia): aviso de atualizado e navega para a conversa', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, PESSOA);
    await escolher(h, 'nova-destino', '1');
    cadastrar(d).click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'POST')
      .flush(conversa(PESSOA, { apelido: 'Abner' }), { status: 200, statusText: 'OK' });
    await bombear(h);
    expect(ultimoAviso()).toBe('Jid já existia; cadastro atualizado.');
    expect(url()).toContain(`/conversas/${idDe(PESSOA)}`);
    // Sem duplicar na lista
    expect(
      Array.from(raiz(h).querySelectorAll('ul[aria-label="Conversas"] li')).filter(
        (l) => l.querySelector(`a[href$="/conversas/${idDe(PESSOA)}"]`) !== null,
      ).length,
    ).toBe(1);
  });

  it('409: erro aparece no diálogo, que continua aberto e reenviável', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, PESSOA);
    await escolher(h, 'nova-destino', '1');
    cadastrar(d).click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'POST')
      .flush(
        { detail: 'AGENTE 1 está inativo: ative-o antes de apontar uma conversa para ele' },
        { status: 409, statusText: 'x' },
      );
    await bombear(h);
    expect(document.querySelector('#nova-jid')).not.toBeNull();
    expect(texto(d.querySelector('[role="alert"]'))).toContain('está inativo');
    expect(cadastrar(d).disabled).toBe(false);
    expect(url()).toBe('/conversas');
  });

  it('Esc fecha sem enviar e sem navegar', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, '5511999999999');
    await escolher(h, 'nova-destino', '1');
    // Spec 24b: <dialog> nativo; no navegador o Esc vira o evento cancel (o jsdom não o gera).
    d.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    (d.closest('dialog') ?? d).dispatchEvent(new Event('cancel', { cancelable: true }));
    await bombear(h);
    expect(document.querySelector('#nova-jid')).toBeNull();
    http.expectNone((r) => r.method === 'POST');
    expect(url()).toBe('/conversas');
  });

  it('Cancelar fecha sem enviar', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, '5511999999999');
    botao(d, 'Cancelar')!.click();
    await bombear(h);
    expect(document.querySelector('#nova-jid')).toBeNull();
    http.expectNone((r) => r.method === 'POST');
  });

  it('dois cliques em Nova conversa abrem um diálogo só', async () => {
    const h = await abrir('/conversas');
    const b = botao(raiz(h).querySelector('header')!, 'Nova conversa')!;
    b.click();
    b.click();
    await bombear(h);
    expect(document.querySelectorAll('#nova-jid').length).toBe(1);
  });

  // Spec 24b: o erro é o otz-campo__erro do design system, ligado ao campo por aria-describedby.
  it('erro de validação usa o erro de campo e fica ligado ao jid; botões do diálogo sem cor de estado', async () => {
    const h = await abrir('/conversas');
    const d = await abrirNova(h);
    await preencherJid(h, 'lixo');
    const erro = Array.from(d.querySelectorAll('p')).find((p) => texto(p).includes('Jid inválido'))!;
    expect(erro.classList).toContain('otz-campo__erro');
    expect(campoJid().getAttribute('aria-describedby')?.split(' ')).toContain(erro.id);
    for (const b of Array.from(d.querySelectorAll('button'))) {
      expect(b.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 3: texto hostil, caixa alta e cores de estado', () => {
  const HOSTIL = '<img src=x onerror="alert(1)"><b>negrito</b> مرحبا 🎉‮';
  const JID_HOSTIL = '5511<b>1</b>@s.whatsapp.net';

  it('apelido e jid com HTML/RTL/emoji aparecem como texto na lista e no detalhe', async () => {
    banco.conversas = [
      conversa(GRUPO, { apelido: HOSTIL }),
      conversa(JID_HOSTIL, { apelido: null, destino_nome: '<i>ag</i> ✨' }),
    ];
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    // Os ícones do design system são <i class="pi">; nenhum outro elemento sai do texto
    expect(raiz(h).querySelector('img, b, i:not(.pi)')).toBeNull();
    expect(texto(colunaLista(h))).toContain('<b>negrito</b> مرحبا 🎉');
    expect(texto(colunaLista(h))).toContain(JID_HOSTIL);
    expect(texto(colunaLista(h))).toContain('<i>ag</i> ✨ (Agente)');
    expect(titulo(h)).toContain('<img src=x');
    expect(apelido(h).value).toBe(HOSTIL);
    const aut = autorizarNaLinha(h, JID_HOSTIL);
    expect(aut).toBeNull(); // autorizada
  });

  it('jid hostil abre pelo link com o caminho codificado', async () => {
    banco.conversas = [conversa(JID_HOSTIL)];
    const h = await abrir('/conversas');
    linkConversa(h, JID_HOSTIL).click();
    await bombear(h);
    expect(titulo(h)).toBe(JID_HOSTIL);
    expect(raiz(h).querySelector('b')).toBeNull();
    http.expectNone((r) => r.url.includes('<'));
  });

  it('confirmação de apagar mostra apelido hostil como texto', async () => {
    banco.conversas = [conversa(GRUPO, { apelido: HOSTIL })];
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    expect(dialogos()[0].querySelector('img, b')).toBeNull();
    expect(texto(dialogos()[0])).toContain('<b>negrito</b>');
    await responderDialogo(h, 'Cancelar');
  });

  it('nenhum texto em caixa alta e nenhuma classe uppercase (lista, detalhe, menu, diálogos)', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await abrirMenu(h);
    const verificar = () => {
      const todos = [
        ...Array.from(raiz(h).querySelectorAll<HTMLElement>('*')),
        ...Array.from(document.querySelectorAll<HTMLElement>('.cdk-overlay-container *')),
      ];
      for (const el of todos) {
        expect(el.getAttribute('class') ?? '').not.toMatch(/\buppercase\b/);
      }
      const rotulos = Array.from(
        document.querySelectorAll<HTMLElement>('button, label, legend, h1, h2, h3, a, th, p'),
      )
        .map((e) => texto(e))
        .filter((t) => /[A-Za-zÀ-ú]{3,}/.test(t) && !t.includes('@'));
      for (const t of rotulos) {
        expect(t === t.toUpperCase(), t).toBe(false);
      }
    };
    verificar();
    limparOverlays();
    botao(raiz(h).querySelector('header')!, 'Nova conversa')!.click();
    await bombear(h);
    verificar();
  });

  it('nenhum botão ou link-botão usa live/halt (lista, detalhe, menu)', async () => {
    const h = await abrir(`/conversas/${idDe(PENDENTE)}`);
    await abrirMenu(h);
    const els = Array.from(
      document.querySelectorAll<HTMLElement>(
        'button, a[hlmBtn], a[data-slot="button"], [data-slot="dropdown-menu-item"]',
      ),
    );
    expect(els.length).toBeGreaterThan(5);
    for (const b of els) {
      // O switch não é botão de ação; mesmo assim, não pode usar live/halt
      expect(b.getAttribute('class') ?? '', texto(b)).not.toMatch(ESTADO);
      for (const filho of Array.from(b.querySelectorAll('*'))) {
        expect(filho.getAttribute('class') ?? '', texto(b)).not.toMatch(ESTADO);
      }
    }
    // Links da lista também não
    for (const a of Array.from(raiz(h).querySelectorAll<HTMLElement>('ul[aria-label="Conversas"] a'))) {
      expect(a.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Hierarquia visual: seleção na lista e seções do detalhe', () => {
  // Spec 24b: as mesmas hierarquias com as classes do design system.
  it('linha selecionada: marcada como atual além do aria-current; as outras não', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    const sel = linkConversa(h, GRUPO);
    expect(sel.classList).toContain('conversas__link--atual');
    expect(linkConversa(h, PESSOA).classList).not.toContain('conversas__link--atual');
  });

  it('seções Apelido, Destino, Acesso, Uso e limite e Mais ações: um cartão com título cada', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    // Spec 29: com o perfil PESSOAL conhecido, o "Como funciona" do Uso e limite (marcado PESSOAL)
    // aparece, e ele é um <section> dentro do cartão: contam só os cartões
    const secoes = Array.from(colunaDetalhe(h).querySelectorAll<HTMLElement>('section.otz-card'));
    expect(secoes.map((s) => texto(s.querySelector('h3')))).toEqual([
      'Apelido',
      'Destino',
      'Acesso',
      'Uso e limite',
      '',
    ]);
    // Spec 40, D6: "Mais ações" virou o <details> "Ações técnicas" (o título é o summary, não um h3)
    const titulos = secoes.map((s) => s.querySelector<HTMLElement>('h3, summary')!);
    expect(titulos.map((t) => texto(t))).toEqual(['Apelido', 'Destino', 'Acesso', 'Uso e limite', 'Ações técnicas']);
    for (const s of secoes) {
      const t = s.querySelector<HTMLElement>('h3, summary')!;
      expect(s.classList).toContain('otz-card');
      expect(t.classList).toContain('otz-secao__titulo');
      expect(s.getAttribute('aria-labelledby')).toBe(t.id);
    }
  });

  it('jid do detalhe em <code> dentro de "Detalhes técnicos", não no subtítulo (Spec 40, D2)', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    const jid = Array.from(colunaDetalhe(h).querySelectorAll<HTMLElement>('p code')).find(
      (s) => texto(s) === GRUPO,
    )!;
    expect(jid).toBeDefined();
    expect(jid.closest('details[data-detalhes-tecnicos]')).not.toBeNull();
    expect(jid.closest('.otz-cabecalho-pagina__subtitulo')).toBeNull();
  });

  it('sem destino: "nenhum" em itálico, como ausência', async () => {
    const h = await abrir(`/conversas/${idDe(PENDENTE)}`);
    const nenhum = Array.from(colunaDetalhe(h).querySelectorAll<HTMLElement>('em')).find(
      (s) => texto(s) === 'nenhum',
    )!;
    expect(nenhum).toBeDefined();
  });
});

// -------------------------------------------------------------------------------------------
// QA: seção "Uso e limite" (custo de hoje/mês, switch Ilimitado e campo em US$).
describe('QA: Uso e limite no detalhe da conversa', () => {
  function campoLimite(h: RouterTestingHarness): HTMLInputElement | null {
    return raiz(h).querySelector<HTMLInputElement>('#conversa-limite');
  }

  function secaoUso(h: RouterTestingHarness): HTMLElement {
    const s = raiz(h).querySelector<HTMLElement>('section[aria-labelledby="titulo-uso"]');
    if (!s) throw new Error('seção Uso e limite não encontrada');
    return s;
  }

  function comLimite(jid: string, extra: Partial<Conversa>): void {
    banco.conversas = lista().map((c) => (c.jid === jid ? { ...c, ...extra } : c));
  }

  async function salvar(h: RouterTestingHarness): Promise<void> {
    botao(secaoUso(h), 'Salvar limite')!.click();
    await bombear(h, 2);
  }

  it('ilimitado: switch ligado, sem campo, custos formatados em US$ pt-BR', async () => {
    comLimite(GRUPO, { limite_diario_usd: null, custo_hoje: 0.0123, custo_mes: 12.5 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('true');
    expect(campoLimite(h)).toBeNull();
    const t = texto(secaoUso(h));
    expect(t).toContain('US$ 0,0123');
    expect(t).toContain('US$ 12,50');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('sem custo_hoje/custo_mes na resposta: mostra traço, não "NaN" nem "undefined"', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    const t = texto(secaoUso(h));
    expect(t).not.toMatch(/NaN|undefined|null/);
    expect(t).toContain('—');
  });

  it('desligar o switch abre o campo; "0,50" com vírgula salva 0.5 no jid com @ e hífen', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    expect(http.match((r) => r.method === 'PUT')).toEqual([]);
    expect(campoLimite(h)).not.toBeNull();
    await digitar(h, campoLimite(h)!, ' 0,50 ');
    await salvar(h);
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.url).toBe(`/api/conversas/${GRUPO_URL}`);
    expect(req.request.body).toEqual({ limite_diario_usd: 0.5 });
    req.flush(conversa(GRUPO, { apelido: 'Família', limite_diario_usd: 0.5 }));
    await bombear(h);
    expect(ultimoAviso()).toBe('Limite diário salvo.');
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('false');
    expect(campoLimite(h)!.value).toBe('0,5');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('ponto também vale ("1.5") e 0 é aceito', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    await digitar(h, campoLimite(h)!, '1.5');
    await salvar(h);
    const r1 = http.expectOne((r) => r.method === 'PUT');
    expect(r1.request.body).toEqual({ limite_diario_usd: 1.5 });
    r1.flush(conversa(GRUPO, { apelido: 'Família', limite_diario_usd: 1.5 }));
    await bombear(h);
    await digitar(h, campoLimite(h)!, '0');
    await salvar(h);
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.body).toEqual({ limite_diario_usd: 0 });
  });

  for (const ruim of ['', '   ', 'abc', '-1', '1,2,3', '1.000,50', '1e3', ',5', '5,', 'NaN', 'Infinity', '０,５']) {
    it(`valor inválido ${JSON.stringify(ruim)}: erro na tela e nenhum PUT`, async () => {
      const h = await abrir(`/conversas/${idDe(GRUPO)}`);
      sw(h, 'Ilimitado').click();
      await bombear(h, 2);
      await digitar(h, campoLimite(h)!, ruim);
      campoLimite(h)!.dispatchEvent(new Event('blur'));
      await bombear(h, 2);
      // Botão desabilitado ou, se clicado, sem PUT
      botao(secaoUso(h), 'Salvar limite')?.click();
      campoLimite(h)!.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter' }));
      await bombear(h, 2);
      expect(http.match((r) => r.method === 'PUT')).toEqual([]);
      expect(raiz(h).querySelector('#erro-limite')).not.toBeNull();
      expect(campoLimite(h)!.getAttribute('aria-invalid')).toBe('true');
    });
  }

  it('Enter no campo salva', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    await digitar(h, campoLimite(h)!, '2');
    campoLimite(h)!.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter' }));
    await bombear(h, 2);
    expect(http.expectOne((r) => r.method === 'PUT').request.body).toEqual({ limite_diario_usd: 2 });
  });

  it('com limite gravado: switch desligado e campo com o valor; religar manda null', async () => {
    comLimite(GRUPO, { limite_diario_usd: 2 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('false');
    expect(campoLimite(h)!.value).toBe('2');
    expect(botao(secaoUso(h), 'Salvar limite')!.disabled).toBe(true);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    const req = http.expectOne((r) => r.method === 'PUT');
    expect(req.request.body).toEqual({ limite_diario_usd: null });
    req.flush(conversa(GRUPO, { apelido: 'Família', limite_diario_usd: null }));
    await bombear(h);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('true');
    expect(campoLimite(h)).toBeNull();
  });

  it('religar o switch com 422: volta para desligado e mostra o erro', async () => {
    comLimite(GRUPO, { limite_diario_usd: 2 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush(
        { detail: [{ loc: ['body', 'limite_diario_usd'], msg: 'Input should be a valid number' }] },
        { status: 422, statusText: 'x' },
      );
    await bombear(h);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('false');
    expect(ultimoAviso()).toBe('limite_diario_usd: Input should be a valid number');
  });

  it('salvar com 500: aviso de erro e o campo mantém o texto digitado', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    await digitar(h, campoLimite(h)!, '3,25');
    await salvar(h);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Falhou' }, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()).toBe('Falhou');
    expect(campoLimite(h)!.value).toBe('3,25');
    expect(beforeUnloadBloqueado()).toBe(true);
  });

  it('401 ao salvar o limite: limpa o token e vai para /login', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    await digitar(h, campoLimite(h)!, '1');
    await salvar(h);
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Token expirado' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(h);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(url()).toBe('/login?motivo=sessao&volta=%2Fconversas%2F7');
  });

  it('limite com mais de 6 casas gravado pela API não deixa a tela "suja" sem o usuário mexer', async () => {
    comLimite(GRUPO, { limite_diario_usd: 0.1234567 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('false');
    expect(botao(secaoUso(h), 'Salvar limite')!.disabled).toBe(true);
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('limite muito pequeno (1e-7) não aparece como 0 no campo', async () => {
    comLimite(GRUPO, { limite_diario_usd: 1e-7 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(campoLimite(h)!.value).not.toBe('0');
  });

  it('digitar o mesmo valor gravado com outra grafia ("2,00" para 2) não conta como mudança', async () => {
    comLimite(GRUPO, { limite_diario_usd: 2 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    await digitar(h, campoLimite(h)!, '2,00');
    expect(botao(secaoUso(h), 'Salvar limite')!.disabled).toBe(true);
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('valor digitado e não salvo bloqueia o fechamento da aba', async () => {
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    sw(h, 'Ilimitado').click();
    await bombear(h, 2);
    await digitar(h, campoLimite(h)!, '4');
    expect(beforeUnloadBloqueado()).toBe(true);
  });

  it('trocar de conversa leva o limite da nova', async () => {
    comLimite(PESSOA, { limite_diario_usd: 7 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('true');
    void TestBed.inject(Router).navigateByUrl(`/conversas/${idDe(PESSOA)}`);
    await bombear(h);
    expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('false');
    expect(campoLimite(h)!.value).toBe('7');
  });

  it('seção não usa cores de estado', async () => {
    comLimite(GRUPO, { limite_diario_usd: 0 });
    const h = await abrir(`/conversas/${idDe(GRUPO)}`);
    for (const el of Array.from(secaoUso(h).querySelectorAll<HTMLElement>('button, a, [role="switch"]'))) {
      expect(el.getAttribute('class') ?? '').not.toMatch(ESTADO);
    }
  });
});

// QA volta 1: valores extremos de limite gravados pela API não sujam a tela nem mudam ao salvar.
describe('QA volta 1: limite em valores extremos', () => {
  const casos: [number, string][] = [
    [0, '0'],
    [5e-324, '0,' + '0'.repeat(323) + '5'],
    [1e-7, '0,0000001'],
    [0.1 + 0.2, '0,30000000000000004'],
    [1e21, '1' + '0'.repeat(21)],
    [1e300, '1' + '0'.repeat(300)],
  ];
  for (const [valor, campo] of casos) {
    it(`limite ${valor}: campo com o valor exato e tela limpa`, async () => {
      banco.conversas = lista().map((c) => (c.jid === GRUPO ? { ...c, limite_diario_usd: valor } : c));
      const h = await abrir(`/conversas/${idDe(GRUPO)}`);
      const input = raiz(h).querySelector<HTMLInputElement>('#conversa-limite')!;
      expect(input.value).toBe(campo);
      expect(sw(h, 'Ilimitado').getAttribute('aria-checked')).toBe('false');
      const sec = raiz(h).querySelector<HTMLElement>('section[aria-labelledby="titulo-uso"]')!;
      expect(botao(sec, 'Salvar limite')!.disabled).toBe(true);
      expect(beforeUnloadBloqueado()).toBe(false);
      expect(raiz(h).querySelector('#erro-limite')).toBeNull();
      // Mexer e voltar ao texto original não deixa a tela suja
      await digitar(h, input, '7');
      expect(beforeUnloadBloqueado()).toBe(true);
      await digitar(h, input, campo);
      expect(beforeUnloadBloqueado()).toBe(false);
      expect(http.match((r) => r.method === 'PUT')).toEqual([]);
    });
  }
});
