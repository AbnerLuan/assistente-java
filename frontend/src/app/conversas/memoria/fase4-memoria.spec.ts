// Fase 4 da migração: Memória (mensagens, fatos, perfil) em Tailwind + spartan, na coluna da direita.
// Ataque: rotas e abas (redirect, aria-current, voltar), isolamento por jid com respostas fora de
// ordem (carga, adicionar/apagar fato, salvar perfil, carregar mais), voltar para a conversa
// original antes da resposta chegar, paginação por cursor, estados vazio/erro, texto hostil,
// tabela de fatos (sem zebra, ação neutra no hover/foco, confirmação), editor de perfil (mono,
// 400px, contador, guard, beforeunload, preview sanitizado), "Limpar histórico" fora da Memória,
// correções da fase 3 (ação de A respondendo com a tela em B) e caixa alta.
import { provideMarkdown } from 'ngx-markdown';
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import {
  Route,
  Router,
  provideRouter,
  withComponentInputBinding,
  withRouterConfig,
} from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Agente, Conversa, Fato, Mensagem, Opcoes, Perfil, Servico, Status } from '../../core/api';
import { authInterceptor } from '../../core/auth.interceptor';
import { StatusService } from '../../core/status.service';
import { routes } from '../../app.routes';
import { Avisos } from '../../shared/avisos';
import { TEXTOS, textoDe } from '../../shared/ajuda/textos';
// Importados estaticamente para os loadComponent das rotas resolverem na hora.
import { ConversasListaPage } from '../conversas-lista.page';
import { ConversaPage } from '../conversa.page';
import { MemoriaPage } from './memoria.page';
import { MensagensTab } from './mensagens.tab';
import { FatosTab } from './fatos.tab';
import { PerfilTab } from './perfil.tab';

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

@Component({ template: 'fora' })
class Fora {}

const A = '5511999990000-1600000000@g.us';
const B = '5511988887777@s.whatsapp.net';
const P = '5521977770000@s.whatsapp.net';
// Rotas por conversa.id: o jid (com @ e hífen) não entra mais na URL. Cada jid ganha um id fixo.
const IDS: Record<string, number> = { [A]: 7, [B]: 5, [P]: 8 };
function idDe(jid: string): number {
  if (!(jid in IDS)) IDS[jid] = 100 + Object.keys(IDS).length;
  return IDS[jid];
}
const A_URL = String(idDe(A));
const B_URL = String(idDe(B));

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
];

const SERVICOS: Servico[] = [
  { id: 1, nome: 'Crm', webhook_url: 'http://crm', headers: {}, ativo: true, criado_em: '' },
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

function msg(jid: string, id: number, conteudo: string, extra: Partial<Mensagem> = {}): Mensagem {
  return {
    id,
    jid,
    papel: id % 2 ? 'user' : 'assistant',
    autor_jid: null,
    autor_nome: null,
    conteudo,
    criado_em: '2026-09-10T10:00:00',
    ...extra,
  };
}

function fato(jid: string, id: number, texto: string, origem: Fato['origem'] = 'manual'): Fato {
  return { id, jid, texto, origem, criado_em: '2026-09-10T10:00:00' };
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

type Filtro = (r: HttpRequest<unknown>) => boolean;

let http: HttpTestingController;
let banco: {
  conversas: Conversa[];
  mensagens: Record<string, Mensagem[] | { erro: number; detail: unknown }>;
  fatos: Record<string, Fato[] | { erro: number; detail: unknown }>;
  perfis: Record<string, Perfil | null | { erro: number; detail: unknown }>;
  segurar: Filtro[];
  log: string[];
};

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  banco = {
    conversas: [
      conversa(A, { apelido: 'Família' }),
      conversa(B, { apelido: 'Abner' }),
      conversa(P, { autorizada: false, destino_tipo: null, destino_id: null, destino_nome: null }),
    ],
    mensagens: {
      [A]: Array.from({ length: 60 }, (_, i) => msg(A, i + 1, `mensagem de a ${i + 1}`)),
      [B]: [1, 2, 3].map((i) => msg(B, i, `mensagem de b ${i}`)),
      [P]: [],
    },
    fatos: {
      [A]: [fato(A, 1, 'fato de a', 'manual'), fato(A, 2, 'gosta de café', 'auto')],
      [B]: [fato(B, 1, 'fato de b')],
      [P]: [],
    },
    perfis: {
      [A]: { jid: A, conteudo_md: '# Perfil de a\n\nMora em Recife.', atualizado_em: '2026-09-10T10:00:00' },
      [B]: { jid: B, conteudo_md: '# Perfil de b', atualizado_em: '2026-09-10T10:00:00' },
      [P]: null,
    },
    segurar: [],
    log: [],
  };
  const pai = routes.find((r) => r.path === '' && r.children)!;
  const conversas = pai.children!.find((r) => r.path === 'conversas')!;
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
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

function erroOu<T>(r: TestRequest, v: T | { erro: number; detail: unknown }, ok: (x: T) => void): void {
  if (v && typeof v === 'object' && 'erro' in (v as object)) {
    const e = v as { erro: number; detail: unknown };
    r.flush({ detail: e.detail }, { status: e.erro, statusText: 'x' });
    return;
  }
  ok(v as T);
}

function servir(r: TestRequest): void {
  const u = r.request.url;
  banco.log.push(`${r.request.method} ${r.request.urlWithParams}`);
  if (u === '/api/opcoes') return r.flush(OPCOES);
  if (u === '/api/agentes') return r.flush(AGENTES);
  if (u === '/api/servicos') return r.flush(SERVICOS);
  if (u === '/api/conversas') return r.flush(banco.conversas);
  const m = /^\/api\/conversas\/([^/]+)(\/[a-z]+)?$/.exec(u);
  if (m) {
    const achada = banco.conversas.find((c) => String(c.id) === m[1]);
    if (!achada) {
      r.flush({ detail: 'Conversa não encontrada' }, { status: 404, statusText: 'x' });
      return;
    }
    const jid = achada.jid;
    if (m[2] === '/mensagens') {
      erroOu<Mensagem[]>(r, banco.mensagens[jid] ?? [], (todas) => {
        const limite = Number(r.request.params.get('limite') ?? 50);
        const antes = r.request.params.get('antes_de');
        const ord = [...todas]
          .sort((x, y) => y.id - x.id)
          .filter((x) => antes === null || x.id < Number(antes));
        const pagina = ord.slice(0, limite);
        r.flush({
          mensagens: pagina,
          proximo: ord.length > limite ? pagina.at(-1)!.id : null,
        });
      });
      return;
    }
    if (m[2] === '/fatos') {
      erroOu<Fato[]>(r, banco.fatos[jid] ?? [], (f) => r.flush(f));
      return;
    }
    if (m[2] === '/perfil') {
      erroOu<Perfil | null>(r, banco.perfis[jid] ?? null, (p) => {
        // Como o backend real (rotas.py obter_perfil): perfil inexistente é 200 com conteudo_md
        // vazio; 404 só quando a conversa não existe (tratado acima).
        if (!p) r.flush({ jid, conteudo_md: '', atualizado_em: null });
        else r.flush(p);
      });
      return;
    }
    return r.flush(achada);
  }
  r.flush({ detail: 'rota desconhecida no teste: ' + u }, { status: 404, statusText: 'x' });
}

function servirGets(): void {
  for (const r of http.match(
    (x) => x.method === 'GET' && !banco.segurar.some((f) => f(x)),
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

async function abrir(caminho: string): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  const router = TestBed.inject(Router);
  void router.navigateByUrl(caminho);
  await bombear(h);
  // Rotas lazy carregadas a frio (primeiro teste, CI lento) podem levar mais que as voltas fixas
  for (let i = 0; i < 50 && router.currentNavigation(); i++) await bombear(h, 1);
  await bombear(h, 2);
  return h;
}

async function ir(h: RouterTestingHarness, caminho: string | string[]): Promise<void> {
  const router = TestBed.inject(Router);
  if (Array.isArray(caminho)) void router.navigate(caminho);
  else void router.navigateByUrl(caminho);
  await bombear(h);
}

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.fixture.nativeElement as HTMLElement;
}

function segmentos(): string[] {
  const router = TestBed.inject(Router);
  return router.parseUrl(router.url).root.children['primary']?.segments.map((s) => s.path) ?? [];
}

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function colunaLista(h: RouterTestingHarness): HTMLElement {
  const s = raiz(h).querySelector<HTMLElement>('section[aria-labelledby="conversas-titulo-lista"]');
  if (!s) throw new Error('coluna da lista não encontrada');
  return s;
}

function colunaDireita(h: RouterTestingHarness): HTMLElement {
  const s = colunaLista(h).nextElementSibling as HTMLElement | null;
  if (!s) throw new Error('coluna da direita não encontrada');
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

// Spec 24b: as abas são um tablist (botões role="tab") que navega pelo Router.
function abas(h: RouterTestingHarness): HTMLButtonElement[] {
  return Array.from(
    raiz(h).querySelectorAll<HTMLButtonElement>('[role="tablist"][aria-label="Abas da memória"] [role="tab"]'),
  );
}

function aba(h: RouterTestingHarness, rotulo: string): HTMLButtonElement {
  const a = abas(h).find((x) => texto(x) === rotulo);
  if (!a) throw new Error(`aba ${rotulo} não encontrada`);
  return a;
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find(
    (b) => texto(b) === rotulo,
  );
}

function itensMensagem(h: RouterTestingHarness): HTMLLIElement[] {
  return Array.from(raiz(h).querySelectorAll<HTMLLIElement>('ol[aria-label="Mensagens"] > li'));
}

function campoFato(h: RouterTestingHarness): HTMLInputElement {
  const c = raiz(h).querySelector<HTMLInputElement>('#novo-fato');
  if (!c) throw new Error('#novo-fato não encontrado');
  return c;
}

function linhasFato(h: RouterTestingHarness): HTMLTableRowElement[] {
  return Array.from(raiz(h).querySelectorAll<HTMLTableRowElement>('tbody tr'));
}

function apagarFato(h: RouterTestingHarness, textoFato: string): HTMLButtonElement {
  const b = Array.from(
    raiz(h).querySelectorAll<HTMLButtonElement>('button[aria-label^="Apagar fato"]'),
  ).find((x) => x.getAttribute('aria-label') === `Apagar fato: ${textoFato}`);
  if (!b) throw new Error(`Apagar do fato ${textoFato} não encontrado`);
  return b;
}

function perfilMd(h: RouterTestingHarness): HTMLTextAreaElement | null {
  return raiz(h).querySelector<HTMLTextAreaElement>('#perfil-md');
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

// Bombeia até a condição valer e a navegação acabar (ou o limite): com a suíte inteira os chunks
// lazy demoram mais que as voltas fixas do bombear.
async function ateQue(h: RouterTestingHarness, condicao: () => boolean, limiteMs = 15_000): Promise<void> {
  const router = TestBed.inject(Router);
  const limite = Date.now() + limiteMs;
  while ((!condicao() || router.currentNavigation()) && Date.now() < limite) await bombear(h, 1);
  await bombear(h, 2);
}

// O texto que a pessoa vê: sem o texto das dicas (spec 11), que fica oculto e só é lido como
// descrição do ícone de ajuda por aria-describedby.
function textoVisivel(el: Element): string {
  const copia = el.cloneNode(true) as Element;
  for (const oculto of Array.from(copia.querySelectorAll('app-ajuda [hidden]'))) oculto.remove();
  return texto(copia);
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

// Se o guard perguntar (rascunho sujo), confirma a saída.
async function descartarSePerguntar(h: RouterTestingHarness): Promise<void> {
  if (dialogos().length) await responderDialogo(h, 'Descartar e sair');
}

async function esc(h: RouterTestingHarness): Promise<void> {
  const d = dialogos().at(-1)!;
  // Spec 24b: <dialog> nativo; no navegador o Esc vira o evento cancel (o jsdom não o gera).
  d.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
  (d.closest('dialog') ?? d).dispatchEvent(new Event('cancel', { cancelable: true }));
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

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => a.mensagem);
}

function ultimoAviso(): string | undefined {
  return avisos().at(-1);
}

function beforeUnloadBloqueado(): boolean {
  const ev = new Event('beforeunload', { cancelable: true });
  window.dispatchEvent(ev);
  return ev.defaultPrevented;
}

function limparOverlays(): void {
  document.querySelectorAll('.cdk-overlay-container').forEach((c) => (c.innerHTML = ''));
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

function titulo(h: RouterTestingHarness): string {
  return texto(colunaDireita(h).querySelector('h2'));
}

async function escolher(h: RouterTestingHarness, id: string, valor: string): Promise<void> {
  const s = document.querySelector<HTMLSelectElement>(`select#${id}`);
  if (!s) throw new Error(`select ${id} não encontrado`);
  s.value = valor;
  s.dispatchEvent(new Event('change'));
  await bombear(h, 2);
}

function segurar(f: Filtro): void {
  banco.segurar.push(f);
}

function soltar(): void {
  banco.segurar = [];
}

const ESTADO = /(^|[\s:])(bg|text|border|ring|fill|stroke|outline|before:bg)-(live|halt)\b/;
const DESTRUTIVO = /(^|\s)(bg|text|border)-destructive\b/;

beforeEach(() => configurar());

afterEach(() => {
  limparOverlays();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: rotas e abas da memória', () => {
  it.each([`/conversas/${A_URL}/memoria`])(
    '%s redireciona para mensagens, na coluna da direita, com a lista ao lado',
    async (caminho) => {
      const h = await abrir(caminho);
      expect(segmentos()).toEqual(['conversas', String(idDe(A)), 'memoria', 'mensagens']);
      expect(colunaLista(h).querySelector('ul[aria-label="Conversas"]')).not.toBeNull();
      const direita = colunaDireita(h);
      expect(direita.querySelector('app-memoria-page')).not.toBeNull();
      expect(direita.querySelector('app-conversa-page')).toBeNull();
      expect(direita.querySelector('ol[aria-label="Mensagens"]')).not.toBeNull();
      expect(texto(direita)).not.toContain('Escolha uma conversa');
      // Pedido feito pelo id da conversa, nunca com o jid
      expect(banco.log.some((l) => l.includes('@g.us'))).toBe(false);
      expect(banco.log).toContain(`GET /api/conversas/${A_URL}/mensagens?limite=50`);
    },
  );

  it('abas mantêm as URLs /conversas/:id/memoria/{mensagens,fatos,perfil,resumo} (pelo id da conversa)', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    const router = TestBed.inject(Router);
    expect(abas(h).map((a) => texto(a))).toEqual(['Mensagens', 'Fatos', 'Sobre a pessoa', 'Resumo']);
    // Spec 24b: as abas são botões role="tab" que navegam pelo Router; a URL continua a mesma.
    for (const [rotulo, caminho] of [
      ['Fatos', 'fatos'],
      ['Sobre a pessoa', 'perfil'], // Spec 40, D3: a aba Perfil virou "Sobre a pessoa"
      ['Resumo', 'resumo'],
      ['Mensagens', 'mensagens'],
    ] as const) {
      await clicar(h, aba(h, rotulo));
      await ateQue(h, () => segmentos().at(-1) === caminho);
      expect(
        router.parseUrl(router.url).root.children['primary'].segments.map((s) => s.path),
      ).toEqual(['conversas', String(idDe(A)), 'memoria', caminho]);
    }
  });

  it('aba ativa tem aria-selected (só ela) e troca ao clicar, sem recarregar lista nem título', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    const atual = () => abas(h).filter((a) => a.getAttribute('aria-selected') === 'true').map(texto);
    expect(atual()).toEqual(['Mensagens']);
    banco.log = [];
    await clicar(h, aba(h, 'Fatos'));
    await ateQue(h, () => segmentos().at(-1) === 'fatos' && atual()[0] === 'Fatos');
    expect(segmentos()).toEqual(['conversas', String(idDe(A)), 'memoria', 'fatos']);
    expect(atual()).toEqual(['Fatos']);
    await clicar(h, aba(h, 'Sobre a pessoa'));
    await ateQue(h, () => segmentos().at(-1) === 'perfil' && atual()[0] === 'Sobre a pessoa');
    expect(atual()).toEqual(['Sobre a pessoa']);
    expect(segmentos().at(-1)).toBe('perfil');
    expect(banco.log).not.toContain('GET /api/conversas');
    expect(banco.log).not.toContain(`GET /api/conversas/${A_URL}`);
    // Aba ativa usa --ink, nunca cor de estado
    for (const a of abas(h)) expect(a.getAttribute('class') ?? '').not.toMatch(ESTADO);
  });

  it('título mostra o apelido; sem apelido, o telefone formatado (o jid cru não aparece; Spec 40, D2)', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    expect(titulo(h)).toContain('Família');
    await ir(h, `/conversas/${idDe(P)}/memoria/fatos`);
    expect(titulo(h)).toContain('21 97777-0000');
    expect(colunaDireita(h).querySelector('h2 code')).toBeNull();
    expect(titulo(h)).not.toContain(P);
  });

  it('botão voltar leva a /conversas/:id (detalhe) da mesma conversa', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    // Spec 24b: o botão de voltar tem o texto visível (não só o ícone com aria-label)
    const voltar = Array.from(raiz(h).querySelectorAll<HTMLAnchorElement>('a[href]')).find(
      (a) => texto(a) === 'Voltar para a conversa',
    );
    expect(voltar).not.toBeNull();
    await clicar(h, voltar);
    await ateQue(h, () => segmentos().length === 2);
    expect(segmentos()).toEqual(['conversas', String(idDe(A))]);
    expect(colunaDireita(h).querySelector('app-conversa-page')).not.toBeNull();
    expect(colunaDireita(h).querySelector('app-memoria-page')).toBeNull();
  });

  it('na memória, a conversa continua selecionada na lista', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    expect(linkConversa(h, A).getAttribute('aria-current')).toBe('page');
    expect(linkConversa(h, B).getAttribute('aria-current')).toBeNull();
  });

  it('botão "Limpar histórico" não existe em nenhuma aba; "Limpar contexto" só no menu ⋯ do detalhe', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    for (const nome of ['Mensagens', 'Fatos', 'Sobre a pessoa']) {
      await clicar(h, aba(h, nome));
      const tudo = texto(document.body);
      expect(tudo).not.toMatch(/limpar hist[óo]rico/i);
      expect(tudo).not.toMatch(/recome[cç]ar conversa/i);
    }
    http.expectNone((r) => r.url.endsWith('/limpar'));
    await ir(h, ['/conversas', A_URL]);
    // Spec 11: a dica (conversas.limparApagar) cita a ação só no texto oculto ligado ao ícone de ajuda.
    // Spec 24b: o menu ⋯ virou o cartão "Mais ações"; fora dele, nada visível fala em limpar, e o único
    // botão de limpar é o do cartão.
    const detalhe = colunaDireita(h);
    const cartao = detalhe.querySelector<HTMLElement>('section[aria-labelledby="titulo-mais-acoes"]')!;
    expect(cartao).not.toBeNull();
    const semCartao = detalhe.cloneNode(true) as HTMLElement;
    semCartao.querySelector('section[aria-labelledby="titulo-mais-acoes"]')?.remove();
    expect(textoVisivel(semCartao)).not.toMatch(/recome[cç]ar/i);
    const botoes = Array.from(detalhe.querySelectorAll<HTMLElement>('button, a, [role="menuitem"]'));
    expect(
      botoes.filter((b) => /recome[cç]ar/i.test(texto(b) + ' ' + (b.getAttribute('title') ?? ''))).map((b) => b.id),
    ).toEqual(['conversa-limpar']);
    // A dica existe de verdade: o ícone aponta, por aria-describedby, para um elemento oculto com o
    // texto do catálogo (que cita a ação), e esse texto não está no que a pessoa vê.
    const dica = detalhe.querySelector('app-ajuda[data-ajuda="conversas.limparApagar"] button');
    expect(dica, 'ícone de ajuda de Limpar contexto e Apagar').not.toBeNull();
    const descricao = document.getElementById(dica!.getAttribute('aria-describedby') ?? '');
    expect(descricao, 'texto da dica ligado ao ícone').not.toBeNull();
    expect(descricao!.hidden).toBe(true);
    const textoDica = texto(descricao);
    expect(textoDica).toBe(textoDe(TEXTOS['conversas.limparApagar'].texto).replace(/\s+/g, ' ').trim());
    expect(textoDica).toMatch(/recome[cç]ar/i);
    expect(textoVisivel(detalhe)).not.toContain(textoDica);
    const itens = await abrirMenu(h);
    expect(itens.map((i) => texto(i))).toEqual(expect.arrayContaining(['Recomeçar conversa']));
    expect(itens.some((i) => /hist[óo]rico/i.test(texto(i)))).toBe(false);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: isolamento por jid (respostas fora de ordem)', () => {
  const msgs = (jid: string): Filtro => (r) => r.url === `/api/conversas/${idDe(jid)}/mensagens`;
  const fatosDe = (jid: string): Filtro => (r) => r.url === `/api/conversas/${idDe(jid)}/fatos`;
  const perfilDe = (jid: string): Filtro => (r) => r.url === `/api/conversas/${idDe(jid)}/perfil`;

  it.each([
    ['mensagens', msgs, 'mensagem de a', 'mensagem de b'],
    ['fatos', fatosDe, 'fato de a', 'fato de b'],
    ['perfil', perfilDe, 'Perfil de a', 'Perfil de b'],
  ] as const)(
    '%s: B responde primeiro e A (anterior) depois: B não mostra nada de A',
    async (nomeAba, filtro, deA, deB) => {
      segurar(filtro(A));
      segurar(filtro(B));
      const h = await abrir(`/conversas/${idDe(A)}/memoria/${nomeAba}`);
      await ir(h, `/conversas/${B_URL}/memoria/${nomeAba}`);
      expect(segmentos()).toEqual(['conversas', String(idDe(B)), 'memoria', nomeAba]);
      const reqA = http.match((r) => filtro(A)(r));
      const reqB = http.match((r) => filtro(B)(r));
      expect(reqB.length).toBe(1);
      soltar();
      servir(reqB[0]);
      await bombear(h, 2);
      for (const r of reqA) if (!r.cancelled) servir(r);
      await bombear(h);
      expect(texto(colunaDireita(h))).toContain(deB);
      expect(texto(colunaDireita(h))).not.toContain(deA);
    },
  );

  it.each([
    ['mensagens', msgs, 'mensagem de a'],
    ['fatos', fatosDe, 'fato de a'],
    ['perfil', perfilDe, 'Perfil de a'],
  ] as const)(
    '%s: A (anterior) chega antes de B: enquanto B carrega, nada de A aparece',
    async (nomeAba, filtro, deA) => {
      segurar(filtro(A));
      segurar(filtro(B));
      const h = await abrir(`/conversas/${idDe(A)}/memoria/${nomeAba}`);
      await ir(h, `/conversas/${B_URL}/memoria/${nomeAba}`);
      for (const r of http.match((x) => filtro(A)(x))) if (!r.cancelled) servir(r);
      await bombear(h, 2);
      expect(texto(colunaDireita(h))).not.toContain(deA);
      // Nada editável de A enquanto B carrega
      expect(perfilMd(h)).toBeNull();
      soltar();
      await bombear(h);
    },
  );

  it('adicionar fato em A e trocar para B antes da resposta: POST foi para A e o fato não aparece em B', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await digitar(h, campoFato(h), 'só de a');
    await clicar(h, botao(raiz(h), 'Adicionar'));
    const post = http.expectOne((r) => r.method === 'POST');
    expect(post.request.url).toBe(`/api/conversas/${A_URL}/fatos`);
    expect(post.request.body).toEqual({ texto: 'só de a' });
    await ir(h, `/conversas/${B_URL}/memoria/fatos`);
    // Spec 37 (D3): o texto ainda está na caixa enquanto o POST está em voo; o guard pergunta antes de sair
    await responderDialogo(h, 'Descartar e sair');
    // O campo em B não herda o texto digitado em A, e Adicionar não fica travado
    expect(campoFato(h).value).toBe('');
    post.flush(fato(A, 77, 'só de a'));
    await bombear(h);
    expect(texto(colunaDireita(h))).not.toContain('só de a');
    expect(texto(colunaDireita(h))).toContain('fato de b');
    expect(linhasFato(h).length).toBe(1);
    expect(ultimoAviso()).toContain('Família');
  });

  it('apagar fato em A e trocar para B (com fato de mesmo id) antes da resposta: B continua com o dele', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await clicar(h, apagarFato(h, 'fato de a'));
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`/api/conversas/${A_URL}/fatos/1`);
    await ir(h, `/conversas/${B_URL}/memoria/fatos`);
    del.flush(null);
    await bombear(h);
    expect(texto(colunaDireita(h))).toContain('fato de b');
    expect(linhasFato(h).length).toBe(1);
    expect(apagarFato(h, 'fato de b').disabled).toBe(false);
    http.expectNone((r) => r.method === 'DELETE');
  });

  it('salvar perfil de A e trocar para B antes da resposta: PUT foi para A e B não recebe o conteúdo', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'conteúdo só de a');
    await clicar(h, botao(raiz(h), 'Salvar'));
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(`/api/conversas/${A_URL}/perfil`);
    expect(put.request.body).toEqual({ conteudo_md: 'conteúdo só de a' });
    await ir(h, `/conversas/${B_URL}/memoria/perfil`);
    await descartarSePerguntar(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B)), 'memoria', 'perfil']);
    put.flush({ jid: A, conteudo_md: 'conteúdo só de a', atualizado_em: '2026-09-30T10:00:00' });
    await bombear(h);
    expect(texto(colunaDireita(h))).toContain('Perfil de b');
    expect(texto(colunaDireita(h))).not.toContain('conteúdo só de a');
    expect(perfilMd(h)).toBeNull();
    expect(ultimoAviso()).toContain('Família');
  });

  it('carregar mais de A respondendo depois de trocar para B não entra em B', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    expect(itensMensagem(h).length).toBe(50);
    segurar((r) => r.params.has('antes_de'));
    await clicar(h, botao(raiz(h), 'Carregar mais'));
    const mais = http.match((r) => r.params.has('antes_de'));
    expect(mais.length).toBe(1);
    expect(mais[0].request.url).toBe(`/api/conversas/${A_URL}/mensagens`);
    await ir(h, `/conversas/${B_URL}/memoria/mensagens`);
    soltar();
    await bombear(h);
    if (!mais[0].cancelled) servir(mais[0]);
    await bombear(h);
    expect(itensMensagem(h).length).toBe(3);
    expect(texto(colunaDireita(h))).not.toContain('mensagem de a');
    expect(texto(colunaDireita(h))).toContain('Início da conversa.');
  });

  it('adicionar em A, ir para B e voltar para A: texto novo digitado não é apagado pela resposta atrasada', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await digitar(h, campoFato(h), 'primeiro');
    await clicar(h, botao(raiz(h), 'Adicionar'));
    const post = http.expectOne((r) => r.method === 'POST');
    await ir(h, `/conversas/${B_URL}/memoria/fatos`);
    await ir(h, `/conversas/${A_URL}/memoria/fatos`);
    await digitar(h, campoFato(h), 'segundo, ainda digitando');
    post.flush(fato(A, 77, 'primeiro'));
    await bombear(h);
    expect(campoFato(h).value).toBe('segundo, ainda digitando');
  });

  it('adicionar em A, ir para B e voltar para A (GET já traz o fato): o fato não aparece duplicado', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await digitar(h, campoFato(h), 'primeiro');
    await clicar(h, botao(raiz(h), 'Adicionar'));
    const post = http.expectOne((r) => r.method === 'POST');
    await ir(h, `/conversas/${B_URL}/memoria/fatos`);
    // O backend já gravou: a nova carga de A traz o fato
    (banco.fatos[A] as Fato[]).push(fato(A, 77, 'primeiro'));
    await ir(h, `/conversas/${A_URL}/memoria/fatos`);
    post.flush(fato(A, 77, 'primeiro'));
    await bombear(h);
    const iguais = linhasFato(h).filter((l) => texto(l.cells[0]) === 'primeiro');
    expect(iguais.length).toBe(1);
  });

  it('salvar perfil de A, ir para B e voltar para A editando: resposta atrasada não fecha o editor nem descarta o rascunho', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'versão salva');
    await clicar(h, botao(raiz(h), 'Salvar'));
    const put = http.expectOne((r) => r.method === 'PUT');
    await ir(h, `/conversas/${B_URL}/memoria/perfil`);
    await descartarSePerguntar(h);
    await ir(h, `/conversas/${A_URL}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'rascunho novo');
    put.flush({ jid: A, conteudo_md: 'versão salva', atualizado_em: '2026-09-30T10:00:00' });
    await bombear(h);
    expect(perfilMd(h)).not.toBeNull();
    expect(perfilMd(h)!.value).toBe('rascunho novo');
  });

  it('título da memória: obter(A) atrasado não aparece no título de B', async () => {
    segurar((r) => r.url === `/api/conversas/${A_URL}`);
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    const reqA = http.match(`/api/conversas/${A_URL}`);
    await ir(h, `/conversas/${B_URL}/memoria/fatos`);
    for (const r of reqA) if (!r.cancelled) r.flush(conversa(A, { apelido: 'Família' }));
    await bombear(h);
    expect(titulo(h)).toContain('Abner');
    expect(titulo(h)).not.toContain('Família');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: mensagens', () => {
  it('paginação por cursor: limite=50 sem antes_de, depois antes_de=proximo, até o início', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    expect(banco.log).toContain(`GET /api/conversas/${A_URL}/mensagens?limite=50`);
    expect(itensMensagem(h).length).toBe(50);
    // Ordem cronológica: a mais antiga carregada em cima, a mais recente embaixo
    expect(texto(itensMensagem(h)[0])).toContain('mensagem de a 11');
    expect(texto(itensMensagem(h)[49])).toContain('mensagem de a 60');
    expect(texto(colunaDireita(h))).not.toContain('Início da conversa.');
    banco.log = [];
    await clicar(h, botao(raiz(h), 'Carregar mais'));
    const pedidos = banco.log.filter((l) => l.includes('/mensagens'));
    expect(pedidos.length).toBe(1);
    expect(pedidos[0]).toContain('antes_de=11');
    expect(itensMensagem(h).length).toBe(60);
    expect(texto(itensMensagem(h)[0])).toContain('mensagem de a 1');
    expect(texto(itensMensagem(h)[59])).toContain('mensagem de a 60');
    expect(botao(raiz(h), 'Carregar mais')).toBeUndefined();
    expect(texto(colunaDireita(h))).toContain('Início da conversa.');
  });

  it('proximo=0 é cursor válido (não é fim da lista)', async () => {
    segurar((r) => r.url.endsWith('/mensagens'));
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    http.expectOne((r) => r.url.endsWith('/mensagens')).flush({
      mensagens: [msg(A, 5, 'cinco')],
      proximo: 0,
    });
    await bombear(h);
    expect(botao(raiz(h), 'Carregar mais')).toBeDefined();
  });

  it('dois cliques em Carregar mais mandam um pedido só', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    segurar((r) => r.params.has('antes_de'));
    const b = botao(raiz(h), 'Carregar mais')!;
    b.click();
    b.click();
    await bombear(h, 2);
    botao(raiz(h), 'Carregar mais')?.click();
    await bombear(h, 2);
    expect(http.match((r) => r.params.has('antes_de')).length).toBe(1);
  });

  it('página repetida (mesmos ids) não duplica mensagens', async () => {
    segurar((r) => r.url.endsWith('/mensagens'));
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    http.expectOne((r) => r.url.endsWith('/mensagens')).flush({
      mensagens: [msg(A, 3, 'três'), msg(A, 2, 'dois')],
      proximo: 2,
    });
    await bombear(h);
    await clicar(h, botao(raiz(h), 'Carregar mais'));
    http.expectOne((r) => r.params.get('antes_de') === '2').flush({
      mensagens: [msg(A, 2, 'dois'), msg(A, 1, 'um')],
      proximo: null,
    });
    await bombear(h);
    expect(itensMensagem(h).map((l) => texto(l.querySelector('p')))).toEqual(['um', 'dois', 'três']);
  });

  it('vazio: frase + Atualizar, que busca de novo e mostra as novas', async () => {
    const h = await abrir(`/conversas/${idDe(P)}/memoria/mensagens`);
    expect(texto(colunaDireita(h))).toContain('Nenhuma mensagem nesta conversa');
    expect(raiz(h).querySelector('ol[aria-label="Mensagens"]')).toBeNull();
    banco.mensagens[P] = [msg(P, 1, 'chegou agora')];
    banco.log = [];
    await clicar(h, botao(colunaDireita(h), 'Atualizar'));
    expect(banco.log.filter((l) => l.includes('/mensagens')).length).toBe(1);
    expect(itensMensagem(h).length).toBe(1);
    expect(texto(itensMensagem(h)[0])).toContain('chegou agora');
  });

  it('erro: diz o que houve (detail) em role=alert, sem estado vazio, e Tentar de novo recarrega', async () => {
    banco.mensagens[A] = { erro: 500, detail: 'database is locked' };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    const alerta = colunaDireita(h).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('database is locked');
    expect(texto(colunaDireita(h))).not.toContain('Nenhuma mensagem');
    banco.mensagens[A] = [msg(A, 1, 'voltou')];
    await clicar(h, botao(colunaDireita(h), 'Tentar de novo'));
    expect(colunaDireita(h).querySelector('[role="alert"]')).toBeNull();
    expect(texto(itensMensagem(h)[0])).toContain('voltou');
  });

  it('erro sem conexão (status 0) mostra mensagem legível', async () => {
    segurar((r) => r.url.endsWith('/mensagens'));
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    http
      .expectOne((r) => r.url.endsWith('/mensagens'))
      .error(new ProgressEvent('error'), { status: 0, statusText: '' });
    await bombear(h);
    expect(texto(colunaDireita(h).querySelector('[role="alert"]'))).toContain(
      'Sem conexão com o servidor.',
    );
  });

  it('erro no carregar mais mantém as mensagens já carregadas e permite tentar de novo', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    segurar((r) => r.params.has('antes_de'));
    await clicar(h, botao(raiz(h), 'Carregar mais'));
    http
      .expectOne((r) => r.params.has('antes_de'))
      .flush({ detail: 'timeout' }, { status: 504, statusText: 'x' });
    await bombear(h);
    expect(itensMensagem(h).length).toBe(50);
    expect(texto(colunaDireita(h).querySelector('[role="alert"]'))).toContain('timeout');
    soltar();
    await clicar(h, botao(raiz(h), 'Carregar mais'));
    expect(itensMensagem(h).length).toBe(60);
  });

  it('conteúdo com HTML, RTL, emoji, \\x00 e quebras de linha aparece como texto', async () => {
    const hostil =
      '<img src=x onerror="alert(1)"><script>alert(2)</script><b>negrito</b>\nsegunda linha\n' +
      'مرحبا بالعالم 👨‍👩‍👧‍👦 ‮abc\u0000fim';
    banco.mensagens[A] = [
      msg(A, 1, hostil, {
        papel: 'user',
        autor_nome: '<i>Ana</i> 😀',
        autor: '<i>Ana</i> 😀',
        autor_jid: '5511911112222@s.whatsapp.net',
      }),
    ];
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    const ol = raiz(h).querySelector('ol[aria-label="Mensagens"]')!;
    expect(ol.querySelector('img, script, b, i:not(.pi)')).toBeNull();
    const p = itensMensagem(h)[0].querySelector('p')!;
    expect(p.textContent).toContain('<img src=x onerror="alert(1)">');
    expect(p.textContent).toContain('\nsegunda linha\n');
    expect(p.textContent).toContain('👨‍👩‍👧‍👦');
    expect(p.textContent).toContain('مرحبا');
    // Spec 24b: na BolhaMensagem, as quebras ficam pelo CSS de .bolha-mensagem__conteudo (pre-wrap)
    expect(p.querySelector('.bolha-mensagem__conteudo')).not.toBeNull();
    expect(texto(ol)).toContain('<i>Ana</i> 😀');
  });

  it('grupo: autor acima da bolha do usuário, com o autor_jid em <code>; papel na tag da bolha', async () => {
    banco.mensagens[A] = [
      msg(A, 2, '  resposta', {
        papel: 'assistant',
        autor_jid: 'naoaparece@s.whatsapp.net',
        texto: 'resposta',
      }),
      msg(A, 1, '[segunda-feira, 29/09/2026 10:00] (…2222) Ana: pergunta', {
        papel: 'user',
        autor_jid: '5511911112222@s.whatsapp.net',
        autor_nome: 'Ana',
        autor: 'Ana',
        texto: 'pergunta',
      }),
    ];
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    const [perg, resp] = itensMensagem(h);
    // Spec 40, D2: o telefone formatado distingue o autor; o jid cru fica só no title
    const mono = Array.from(perg.querySelectorAll<HTMLElement>('.mensagens__autor-jid')).find(
      (e) => texto(e) === '11 91111-2222',
    );
    expect(mono).toBeDefined();
    expect(mono!.getAttribute('title')).toBe('5511911112222@s.whatsapp.net');
    expect(perg.querySelector('code')).toBeNull();
    expect(texto(perg)).toContain('Ana');
    // O cabeçalho e o carimbo não se repetem dentro da bolha
    expect(texto(perg.querySelector('p'))).toBe('pergunta');
    expect(texto(resp.querySelector('p'))).toBe('resposta');
    expect(texto(resp)).not.toContain('naoaparece');
    // Spec 24b: quem fala vai na tag da BolhaMensagem (ícone e texto), com os rótulos do PESSOAL
    expect(texto(perg.querySelector('[data-autor]'))).toBe('Usuário');
    expect(texto(resp.querySelector('[data-autor]'))).toBe('Assistente');
  });

  it('item de mensagem com papel desconhecido ou campos nulos não quebra a lista', async () => {
    segurar((r) => r.url.endsWith('/mensagens'));
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    http.expectOne((r) => r.url.endsWith('/mensagens')).flush({
      mensagens: [
        { id: 2, jid: A, papel: 'system', autor_jid: null, autor_nome: null, conteudo: '', criado_em: null },
        msg(A, 1, 'normal'),
      ],
      proximo: null,
    });
    await bombear(h);
    expect(itensMensagem(h).length).toBe(2);
    // Ordem cronológica: a de id 1 vem primeiro
    expect(texto(itensMensagem(h)[0])).toContain('normal');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: fatos', () => {
  it('tabela densa sem zebra, separador de 1px, origem Manual/Automático', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    const tabela = colunaDireita(h).querySelector('table')!;
    expect(tabela).not.toBeNull();
    for (const el of [tabela, ...Array.from(tabela.querySelectorAll<HTMLElement>('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(/\b(odd|even|nth-child|nth-of-type)[:\-[]/);
      expect(el.getAttribute('class') ?? '').not.toMatch(/\bshadow/);
    }
    // Spec 24b: tabela do design system (otz-tabela, com o separador dela) em otz-tabela-rolagem
    expect(tabela.classList).toContain('otz-tabela');
    expect(tabela.closest('.otz-tabela-rolagem')).not.toBeNull();
    const linhas = linhasFato(h);
    expect(linhas.length).toBe(2);
    expect(texto(linhas[0].cells[1])).toBe('Manual');
    expect(texto(linhas[1].cells[1])).toBe('Automático');
    const cab = Array.from(tabela.querySelectorAll('th')).map(texto);
    expect(cab).toEqual(expect.arrayContaining(['Fato', 'Origem', 'Criado em']));
  });

  // Spec 24b: Apagar fica sempre visível na linha (não só no hover).
  it('Apagar por linha: sempre visível, focável e rotulado', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    const linha = linhasFato(h)[0];
    const b = apagarFato(h, 'fato de a');
    expect(linha.contains(b)).toBe(true);
    const cls = b.getAttribute('class') ?? '';
    expect(cls).toContain('otz-botao--secundario');
    expect(cls).not.toMatch(/opacity|\b(hidden|invisible|otz-sr-only)\b/);
    expect(b.tabIndex).toBeGreaterThanOrEqual(0);
    expect(b.disabled).toBe(false);
    b.focus();
    expect(document.activeElement).toBe(b);
  });

  it('Apagar é neutro: sem live/halt nem destructive (botão e diálogo)', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    const b = apagarFato(h, 'fato de a');
    for (const el of [b, ...Array.from(b.querySelectorAll('*'))]) {
      expect(el.getAttribute('class') ?? '').not.toMatch(ESTADO);
      expect(el.getAttribute('class') ?? '').not.toMatch(DESTRUTIVO);
    }
    expect(b.getAttribute('variant')).not.toBe('destructive');
    await clicar(h, b);
    const confirmar = botao(dialogos()[0], 'Apagar')!;
    expect(confirmar.getAttribute('class') ?? '').not.toMatch(ESTADO);
    expect(confirmar.getAttribute('class') ?? '').not.toMatch(DESTRUTIVO);
    await responderDialogo(h, 'Cancelar');
  });

  it('Cancelar e Esc na confirmação não chamam DELETE; confirmar apaga no jid codificado', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await clicar(h, apagarFato(h, 'fato de a'));
    expect(dialogos().length).toBe(1);
    expect(texto(dialogos()[0])).toContain('fato de a');
    await responderDialogo(h, 'Cancelar');
    expect(dialogos().length).toBe(0);
    await clicar(h, apagarFato(h, 'fato de a'));
    await esc(h);
    expect(dialogos().length).toBe(0);
    http.expectNone((r) => r.method === 'DELETE');
    expect(linhasFato(h).length).toBe(2);
    await clicar(h, apagarFato(h, 'fato de a'));
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`/api/conversas/${A_URL}/fatos/1`);
    del.flush(null);
    await bombear(h);
    expect(linhasFato(h).length).toBe(1);
    expect(texto(colunaDireita(h))).not.toContain('fato de a');
    expect(ultimoAviso()).toBe('Fato apagado.');
  });

  it('erro ao apagar (404) vira aviso e o fato continua na tabela, com Apagar habilitado', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await clicar(h, apagarFato(h, 'fato de a'));
    await responderDialogo(h, 'Apagar');
    http
      .expectOne((r) => r.method === 'DELETE')
      .flush({ detail: 'Fato não encontrado' }, { status: 404, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()).toBe('Fato não encontrado');
    expect(linhasFato(h).length).toBe(2);
    expect(apagarFato(h, 'fato de a').disabled).toBe(false);
  });

  it('confirmação mostra texto hostil do fato como texto', async () => {
    banco.fatos[A] = [fato(A, 9, '<img src=x onerror=alert(1)><b>x</b> 😀 مرحبا')];
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    expect(colunaDireita(h).querySelector('tbody img, tbody b')).toBeNull();
    expect(texto(linhasFato(h)[0].cells[0])).toContain('<img src=x onerror=alert(1)>');
    await clicar(h, raiz(h).querySelector<HTMLButtonElement>('button[aria-label^="Apagar fato"]'));
    expect(dialogos()[0].querySelector('img, b')).toBeNull();
    expect(texto(dialogos()[0])).toContain('<b>x</b>');
    await responderDialogo(h, 'Cancelar');
  });

  it.each(['', '   ', '\t\n  '])(
    'adicionar vazio/só espaços (%j) fica bloqueado: botão desabilitado e submit (Enter) não manda POST',
    async (valor) => {
      const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
      await digitar(h, campoFato(h), valor);
      expect(botao(raiz(h), 'Adicionar')!.disabled).toBe(true);
      const form = campoFato(h).closest('form')!;
      form.dispatchEvent(new Event('submit', { cancelable: true }));
      await bombear(h);
      http.expectNone((r) => r.method === 'POST');
    },
  );

  it('adicionar manda o texto sem espaços nas pontas, uma vez só mesmo com dois submits', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    await digitar(h, campoFato(h), '  gosta de chá  ');
    const form = campoFato(h).closest('form')!;
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    form.dispatchEvent(new Event('submit', { cancelable: true }));
    await bombear(h, 2);
    botao(raiz(h), 'Adicionar')?.click();
    await bombear(h, 2);
    const posts = http.match((r) => r.method === 'POST');
    expect(posts.length).toBe(1);
    expect(posts[0].request.url).toBe(`/api/conversas/${A_URL}/fatos`);
    expect(posts[0].request.body).toEqual({ texto: 'gosta de chá' });
    posts[0].flush(fato(A, 3, 'gosta de chá'));
    await bombear(h);
    expect(campoFato(h).value).toBe('');
    expect(linhasFato(h).length).toBe(3);
    expect(texto(linhasFato(h)[2].cells[1])).toBe('Manual');
    expect(ultimoAviso()).toBe('Fato adicionado.');
  });

  it.each([
    [409, { detail: 'Fato já existe' }, 'Fato já existe'],
    [422, { detail: [{ loc: ['body', 'texto'], msg: 'muito longo' }] }, 'texto: muito longo'],
    [500, 'Internal Server Error', 'HTTP 500'],
  ] as const)(
    'adicionar com %s vira aviso legível; o texto continua no campo e dá para reenviar',
    async (status, corpo, esperado) => {
      const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
      await digitar(h, campoFato(h), 'fato repetido');
      await clicar(h, botao(raiz(h), 'Adicionar'));
      http.expectOne((r) => r.method === 'POST').flush(corpo, { status, statusText: 'x' });
      await bombear(h);
      expect(ultimoAviso()).toContain(esperado);
      expect(campoFato(h).value).toBe('fato repetido');
      expect(linhasFato(h).length).toBe(2);
      expect(botao(raiz(h), 'Adicionar')!.disabled).toBe(false);
    },
  );

  it('vazio: frase + "Adicionar fato" que foca #novo-fato (sem chamar a API)', async () => {
    const h = await abrir(`/conversas/${idDe(P)}/memoria/fatos`);
    expect(colunaDireita(h).querySelector('table')).toBeNull();
    expect(texto(colunaDireita(h))).toContain('Nenhum fato guardado');
    const b = botao(colunaDireita(h), 'Adicionar fato');
    expect(b).toBeDefined();
    banco.log = [];
    await clicar(h, b);
    expect(document.activeElement).toBe(campoFato(h));
    http.expectNone((r) => r.method !== 'GET');
  });

  it('erro ao carregar fatos: role=alert com detail e Tentar de novo', async () => {
    banco.fatos[A] = { erro: 503, detail: 'Banco indisponível' };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    expect(texto(colunaDireita(h).querySelector('[role="alert"]'))).toContain('Banco indisponível');
    expect(texto(colunaDireita(h))).not.toContain('Nenhum fato guardado');
    banco.fatos[A] = [fato(A, 1, 'fato de a')];
    await clicar(h, botao(colunaDireita(h), 'Tentar de novo'));
    expect(linhasFato(h).length).toBe(1);
  });

  it('fato com texto enorme sem espaços quebra (break-words) e não some', async () => {
    const enorme = 'x'.repeat(5000);
    banco.fatos[A] = [fato(A, 1, enorme)];
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    const cel = linhasFato(h)[0].cells[0];
    expect(cel.textContent?.trim().length).toBe(5000);
    // Spec 24b: a célula do fato quebra pelo CSS do componente (.fatos__texto, overflow-wrap)
    expect(cel.classList).toContain('fatos__texto');
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: perfil', () => {
  it('vazio (200 com conteudo_md ""): frase + "Escrever perfil" que abre o editor mono de 400px com contador', async () => {
    const h = await abrir(`/conversas/${idDe(P)}/memoria/perfil`);
    expect(colunaDireita(h).querySelector('[role="alert"]')).toBeNull();
    expect(texto(colunaDireita(h))).toContain('Nada sobre a pessoa ainda');
    await clicar(h, botao(colunaDireita(h), 'Escrever perfil'));
    const ta = perfilMd(h)!;
    expect(ta).not.toBeNull();
    expect(ta.tagName).toBe('TEXTAREA');
    expect(ta.value).toBe('');
    // Spec 24b: campo do design system; a altura mínima vem do CSS do componente (.perfil__editor).
    // A fonte monoespaçada fica pendente (sem token no design system, como o system prompt).
    expect(ta.classList).toContain('otz-campo__controle');
    expect(ta.classList).toContain('perfil__editor');
    const rotulo = raiz(h).querySelector('label[for="perfil-md"]');
    expect(rotulo).not.toBeNull();
    expect(texto(colunaDireita(h))).toContain('0 caracteres');
  });

  it('404 na carga do perfil (conversa não existe) mostra o erro, não "Perfil vazio"', async () => {
    banco.perfis[A] = { erro: 404, detail: 'Conversa não encontrada' };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    const alerta = colunaDireita(h).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('Conversa não encontrada');
    expect(texto(colunaDireita(h))).not.toContain('Nada sobre a pessoa ainda');
    expect(botao(colunaDireita(h), 'Escrever perfil')).toBeUndefined();
    expect(botao(colunaDireita(h), 'Tentar de novo')).toBeDefined();
  });

  it('404 sem detail na carga do perfil mostra o padrão com HTTP 404', async () => {
    banco.perfis[A] = { erro: 404, detail: null };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    expect(texto(colunaDireita(h).querySelector('[role="alert"]'))).toContain(
      'Não foi possível carregar o perfil. (HTTP 404)',
    );
    expect(texto(colunaDireita(h))).not.toContain('Nada sobre a pessoa ainda');
  });

  it('perfil com conteúdo só de espaços conta como vazio', async () => {
    banco.perfis[A] = { jid: A, conteudo_md: '   \n\t ', atualizado_em: null };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    expect(botao(colunaDireita(h), 'Escrever perfil')).toBeDefined();
  });

  it('contador: singular, milhar com ponto, conta emoji e quebras', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    const ta = perfilMd(h)!;
    expect(ta.value).toBe('# Perfil de a\n\nMora em Recife.');
    await digitar(h, ta, 'a');
    expect(texto(colunaDireita(h))).toContain('1 caractere');
    expect(texto(colunaDireita(h))).not.toContain('1 caracteres');
    await digitar(h, ta, 'y'.repeat(1234));
    expect(texto(colunaDireita(h))).toContain('1.234 caracteres');
    await digitar(h, ta, '');
    expect(texto(colunaDireita(h))).toContain('0 caracteres');
  });

  it('guard: rascunho sujo e trocar de aba pergunta; Continuar editando mantém; Descartar sai', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'rascunho sujo');
    await clicar(h, aba(h, 'Fatos'));
    expect(dialogos().length).toBe(1);
    expect(texto(dialogos()[0])).toContain('Descartar alterações?');
    await responderDialogo(h, 'Continuar editando');
    expect(segmentos().at(-1)).toBe('perfil');
    expect(perfilMd(h)!.value).toBe('rascunho sujo');
    await clicar(h, aba(h, 'Mensagens'));
    await responderDialogo(h, 'Descartar e sair');
    expect(segmentos().at(-1)).toBe('mensagens');
  });

  it('guard: rascunho sujo e trocar de conversa pela lista pergunta', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'rascunho sujo');
    await clicar(h, linkConversa(h, B));
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(segmentos()).toEqual(['conversas', String(idDe(A)), 'memoria', 'perfil']);
    expect(perfilMd(h)!.value).toBe('rascunho sujo');
  });

  it('guard: rascunho sujo e ir para o perfil de outra conversa (mesmo componente) pergunta', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'rascunho sujo');
    await ir(h, `/conversas/${B_URL}/memoria/perfil`);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(segmentos()).toEqual(['conversas', String(idDe(A)), 'memoria', 'perfil']);
    expect(perfilMd(h)!.value).toBe('rascunho sujo');
    await ir(h, `/conversas/${B_URL}/memoria/perfil`);
    await responderDialogo(h, 'Descartar e sair');
    expect(segmentos()).toEqual(['conversas', String(idDe(B)), 'memoria', 'perfil']);
    expect(perfilMd(h)).toBeNull();
    expect(texto(colunaDireita(h))).toContain('Perfil de b');
  });

  it('guard: botão voltar com rascunho sujo pergunta', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'rascunho sujo');
    const voltar = Array.from(raiz(h).querySelectorAll<HTMLElement>('a[href]')).find(
      (a) => texto(a) === 'Voltar para a conversa',
    );
    await clicar(h, voltar);
    expect(dialogos().length).toBe(1);
    await responderDialogo(h, 'Continuar editando');
    expect(segmentos().at(-1)).toBe('perfil');
  });

  it('editor aberto sem mudança não pergunta ao sair', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await clicar(h, aba(h, 'Fatos'));
    expect(dialogos().length).toBe(0);
    expect(segmentos().at(-1)).toBe('fatos');
  });

  it('beforeunload só bloqueia com rascunho sujo', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    expect(beforeUnloadBloqueado()).toBe(false);
    await clicar(h, botao(raiz(h), 'Editar'));
    expect(beforeUnloadBloqueado()).toBe(false);
    await digitar(h, perfilMd(h)!, 'mudou');
    expect(beforeUnloadBloqueado()).toBe(true);
    await digitar(h, perfilMd(h)!, '# Perfil de a\n\nMora em Recife.');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('beforeunload deixa de bloquear depois de sair da aba perfil (listener não vaza)', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'mudou');
    await clicar(h, aba(h, 'Fatos'));
    await responderDialogo(h, 'Descartar e sair');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('Cancelar descarta sem perguntar e volta ao preview; depois sair não pergunta', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'vou descartar');
    await clicar(h, botao(raiz(h), 'Cancelar'));
    expect(dialogos().length).toBe(0);
    expect(perfilMd(h)).toBeNull();
    expect(texto(colunaDireita(h).querySelector('article'))).toContain('Perfil de a');
    expect(beforeUnloadBloqueado()).toBe(false);
    await clicar(h, aba(h, 'Fatos'));
    expect(dialogos().length).toBe(0);
    http.expectNone((r) => r.method === 'PUT');
    // Reabrir o editor começa do conteúdo salvo, não do rascunho descartado
    await clicar(h, aba(h, 'Sobre a pessoa'));
    await clicar(h, botao(raiz(h), 'Editar'));
    expect(perfilMd(h)!.value).toBe('# Perfil de a\n\nMora em Recife.');
  });

  it('preview sanitizado: script, onerror, javascript: e iframe removidos', async () => {
    banco.perfis[A] = {
      jid: A,
      conteudo_md:
        '# Título\n\n<script>window.__pwn = 1</script>\n\n<img src="x" onerror="window.__pwn = 2">\n\n' +
        '[clique](javascript:window.__pwn=3)\n\n<a href="javascript:window.__pwn=4">outro</a>\n\n' +
        '<iframe src="https://evil.example"></iframe>\n\n<div onclick="x()" style="position:fixed">z</div>\n\n**negrito** 😀 مرحبا',
      atualizado_em: null,
    };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    const art = colunaDireita(h).querySelector('article')!;
    expect(art).not.toBeNull();
    expect(art.querySelector('h1')).not.toBeNull();
    expect(art.querySelector('strong')).not.toBeNull();
    expect(art.querySelector('script, iframe')).toBeNull();
    for (const el of Array.from(art.querySelectorAll('*'))) {
      for (const at of Array.from(el.attributes)) {
        expect(at.name.startsWith('on'), `${el.tagName} ${at.name}`).toBe(false);
        expect(at.value.trim().toLowerCase().startsWith('javascript:'), `${el.tagName} ${at.name}=${at.value}`).toBe(false);
      }
    }
    expect((window as unknown as { __pwn?: number }).__pwn).toBeUndefined();
  });

  it('salvar: PUT com o conteúdo, volta ao preview e avisa; texto com \\x00 e emoji vai intacto', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    const novo = 'Novo 😀\u0000 مرحبا\n- item';
    await digitar(h, perfilMd(h)!, novo);
    await clicar(h, botao(raiz(h), 'Salvar'));
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(`/api/conversas/${A_URL}/perfil`);
    expect(put.request.body).toEqual({ conteudo_md: novo });
    put.flush({ jid: A, conteudo_md: novo, atualizado_em: '2026-09-30T10:00:00' });
    await bombear(h);
    expect(perfilMd(h)).toBeNull();
    expect(texto(colunaDireita(h).querySelector('article'))).toContain('Novo 😀');
    expect(ultimoAviso()).toBe('Perfil salvo.');
    expect(beforeUnloadBloqueado()).toBe(false);
  });

  it('dois cliques em Salvar mandam um PUT só', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'x');
    const s = botao(raiz(h), 'Salvar')!;
    s.click();
    s.click();
    await bombear(h, 2);
    expect(http.match((r) => r.method === 'PUT').length).toBe(1);
  });

  it('erro ao salvar: aviso legível e o texto continua no editor', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'não perder');
    await clicar(h, botao(raiz(h), 'Salvar'));
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: [{ loc: ['body', 'conteudo_md'], msg: 'muito longo' }] }, { status: 422, statusText: 'x' });
    await bombear(h);
    expect(ultimoAviso()).toContain('conteudo_md: muito longo');
    expect(perfilMd(h)!.value).toBe('não perder');
    expect(botao(raiz(h), 'Salvar')!.disabled).toBe(false);
  });

  it('erro ao carregar (500): role=alert com detail e Tentar de novo; não vira "Perfil vazio"', async () => {
    banco.perfis[A] = { erro: 500, detail: 'disco cheio' };
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    expect(texto(colunaDireita(h).querySelector('[role="alert"]'))).toContain('disco cheio');
    expect(texto(colunaDireita(h))).not.toContain('Nada sobre a pessoa ainda');
    expect(botao(colunaDireita(h), 'Escrever perfil')).toBeUndefined();
    banco.perfis[A] = { jid: A, conteudo_md: 'ok', atualizado_em: null };
    await clicar(h, botao(colunaDireita(h), 'Tentar de novo'));
    expect(texto(colunaDireita(h).querySelector('article'))).toContain('ok');
  });

  it('401 com rascunho sujo vai para /login sem ficar preso no diálogo', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/perfil`);
    await clicar(h, botao(raiz(h), 'Editar'));
    await digitar(h, perfilMd(h)!, 'sujo');
    await clicar(h, botao(raiz(h), 'Salvar'));
    http
      .expectOne((r) => r.method === 'PUT')
      .flush({ detail: 'Token expirado' }, { status: 401, statusText: 'x' });
    await bombear(h);
    expect(dialogos().length).toBe(0);
    expect(segmentos()).toEqual(['login']);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: correções da fase 3 (ação de A respondendo com a tela em B)', () => {
  it('switch Autorizada em A, trocar para B, sucesso de A: B intacta, sem navegar, aviso diz de quem era', async () => {
    const h = await abrir(`/conversas/${idDe(P)}`);
    sw(h, 'Autorizada').click();
    await bombear(h, 2);
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(`/api/conversas/${idDe(P)}`);
    await clicar(h, linkConversa(h, B));
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    put.flush(conversa(P, { autorizada: true }));
    await bombear(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    expect(titulo(h)).toBe('Abner');
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('true');
    expect(sw(h, 'Autorizada').disabled).toBe(false);
    expect(ultimoAviso()).toContain('21 97777-0000');
  });

  it('switch Autorizada em A falha (409) com a tela em B: o switch de B não é "desfeito"', async () => {
    const h = await abrir(`/conversas/${idDe(P)}`);
    sw(h, 'Autorizada').click();
    await bombear(h, 2);
    const put = http.expectOne((r) => r.method === 'PUT');
    await clicar(h, linkConversa(h, A));
    put.flush({ detail: 'Sem destino' }, { status: 409, statusText: 'x' });
    await bombear(h);
    expect(sw(h, 'Autorizada').getAttribute('aria-checked')).toBe('true');
    expect(titulo(h)).toBe('Família');
    // Spec 24b: o 409 de autorizar sem destino tem o texto da tela, não o detail
    expect(ultimoAviso()).toContain('Defina o destino da conversa antes de autorizar.');
  });

  it('trocar destino em A e ir para B antes da resposta: B mostra o destino dela', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    await escolher(h, 'conversa-tipo', 'SERVICO');
    await escolher(h, 'conversa-destino', '1');
    await clicar(h, botao(colunaDireita(h), 'Trocar destino'));
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.url).toBe(`/api/conversas/${A_URL}/destino`);
    await clicar(h, linkConversa(h, B));
    await descartarSePerguntar(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    put.flush(conversa(A, { apelido: 'Família', destino_tipo: 'SERVICO', destino_id: 1, destino_nome: 'Crm' }));
    await bombear(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    expect(titulo(h)).toBe('Abner');
    expect(texto(colunaDireita(h))).toContain('Atual: Assistente pessoal (Agente)');
    expect(texto(colunaDireita(h))).not.toContain('Crm (Serviço)');
    expect(botao(colunaDireita(h), 'Trocar destino')!.disabled).toBe(true);
  });

  it('limpar contexto de A e ir para B antes da resposta: B intacta', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    item(await abrirMenu(h), 'Recomeçar conversa').click();
    await bombear(h);
    await responderDialogo(h, 'Recomeçar conversa');
    const post = http.expectOne((r) => r.method === 'POST');
    expect(post.request.url).toBe(`/api/conversas/${A_URL}/limpar`);
    await clicar(h, linkConversa(h, B));
    post.flush(conversa(A, { apelido: 'Família' }));
    await bombear(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    expect(titulo(h)).toBe('Abner');
    expect(ultimoAviso()).toContain('Família');
  });

  it('renomear A e ir para B antes da resposta: título e campo de B não viram o apelido de A', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    const campo = raiz(h).querySelector<HTMLInputElement>('#conversa-apelido')!;
    await digitar(h, campo, 'Família nova');
    await clicar(h, botao(colunaDireita(h), 'Salvar apelido'));
    const put = http.expectOne((r) => r.method === 'PUT');
    expect(put.request.body).toEqual({ apelido: 'Família nova' });
    await clicar(h, linkConversa(h, B));
    await descartarSePerguntar(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    put.flush(conversa(A, { apelido: 'Família nova' }));
    await bombear(h);
    expect(titulo(h)).toBe('Abner');
    expect(raiz(h).querySelector<HTMLInputElement>('#conversa-apelido')!.value).toBe('Abner');
    // A lista reflete o novo apelido de A
    expect(texto(linkConversa(h, A))).toContain('Família nova');
  });

  it('apagar A e ir para B (detalhe) antes da resposta: continua em B; A some da lista', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    expect(del.request.url).toBe(`/api/conversas/${A_URL}`);
    await clicar(h, linkConversa(h, B));
    del.flush(null);
    await bombear(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B))]);
    expect(titulo(h)).toBe('Abner');
    expect(() => linkConversa(h, A)).toThrow();
  });

  it('apagar A e ir para a memória de B antes da resposta: continua na memória de B', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    await ir(h, `/conversas/${B_URL}/memoria/fatos`);
    expect(segmentos()).toEqual(['conversas', String(idDe(B)), 'memoria', 'fatos']);
    del.flush(null);
    await bombear(h);
    expect(segmentos()).toEqual(['conversas', String(idDe(B)), 'memoria', 'fatos']);
  });

  it('apagar A e sair para /agentes antes da resposta: não puxa de volta para /conversas', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    item(await abrirMenu(h), 'Apagar').click();
    await bombear(h);
    await responderDialogo(h, 'Apagar');
    const del = http.expectOne((r) => r.method === 'DELETE');
    await ir(h, '/agentes');
    expect(segmentos()).toEqual(['agentes']);
    del.flush(null);
    await bombear(h);
    expect(segmentos()).toEqual(['agentes']);
  });

  it('ação de A pendente não trava B: em B os switches e Salvar apelido funcionam', async () => {
    const h = await abrir(`/conversas/${idDe(A)}`);
    sw(h, 'Responder sempre').click();
    await bombear(h, 2);
    const putA = http.expectOne((r) => r.method === 'PUT');
    await clicar(h, linkConversa(h, B));
    expect(sw(h, 'Responder sempre').disabled).toBe(false);
    sw(h, 'Responder sempre').click();
    await bombear(h, 2);
    const putB = http.expectOne((r) => r.method === 'PUT');
    expect(putB.request.url).toBe(`/api/conversas/${B_URL}`);
    // A responde antes de B: B continua ocupada até a resposta dela
    putA.flush(conversa(A, { apelido: 'Família', responder_sempre: true }));
    await bombear(h);
    expect(sw(h, 'Responder sempre').disabled).toBe(true);
    putB.flush(conversa(B, { apelido: 'Abner', responder_sempre: true }));
    await bombear(h);
    expect(sw(h, 'Responder sempre').getAttribute('aria-checked')).toBe('true');
    expect(sw(h, 'Responder sempre').disabled).toBe(false);
  });
});

// -------------------------------------------------------------------------------------------
describe('Fase 4: caixa alta e cores de estado na memória', () => {
  function verificarCaixa(h: RouterTestingHarness): void {
    const todos = [
      ...Array.from(raiz(h).querySelectorAll<HTMLElement>('*')),
      ...Array.from(document.querySelectorAll<HTMLElement>('.cdk-overlay-container *')),
    ];
    for (const el of todos) {
      expect(el.getAttribute('class') ?? '').not.toMatch(/\buppercase\b/);
    }
    const rotulos = Array.from(
      document.querySelectorAll<HTMLElement>('button, label, legend, h1, h2, h3, a, th, p, span'),
    )
      .map((e) => texto(e))
      .filter((t) => /[A-Za-zÀ-ú]{3,}/.test(t) && !t.includes('@'));
    for (const t of rotulos) {
      expect(t === t.toUpperCase(), t).toBe(false);
    }
  }

  it('nenhuma caixa alta nas três abas, estados vazios, editor e diálogo', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/mensagens`);
    verificarCaixa(h);
    await clicar(h, aba(h, 'Fatos'));
    verificarCaixa(h);
    await clicar(h, apagarFato(h, 'fato de a'));
    verificarCaixa(h);
    await responderDialogo(h, 'Cancelar');
    await clicar(h, aba(h, 'Sobre a pessoa'));
    verificarCaixa(h);
    await clicar(h, botao(raiz(h), 'Editar'));
    verificarCaixa(h);
    await clicar(h, botao(raiz(h), 'Cancelar'));
    await ir(h, `/conversas/${idDe(P)}/memoria/mensagens`);
    verificarCaixa(h);
    await clicar(h, aba(h, 'Fatos'));
    verificarCaixa(h);
    await clicar(h, aba(h, 'Sobre a pessoa'));
    verificarCaixa(h);
  });

  it('nenhum botão ou link da memória usa live/halt', async () => {
    const h = await abrir(`/conversas/${idDe(A)}/memoria/fatos`);
    const verificar = () => {
      const els = Array.from(
        colunaDireita(h).querySelectorAll<HTMLElement>('button, a, nav, [data-slot="button"]'),
      );
      expect(els.length).toBeGreaterThan(3);
      for (const b of els) {
        for (const el of [b, ...Array.from(b.querySelectorAll('*'))]) {
          expect(el.getAttribute('class') ?? '', texto(b)).not.toMatch(ESTADO);
        }
      }
    };
    verificar();
    await clicar(h, aba(h, 'Sobre a pessoa'));
    verificar();
    await clicar(h, aba(h, 'Mensagens'));
    verificar();
  });
});
