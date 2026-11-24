// QA da spec 23 (painel): Documentação no design system do Otimiza, nos dois perfis.
// CA23.1 (só otz-/pi/docs__ fora do HTML do markdown, em todos os estados), CA23.17 (h1, subtítulo,
// abas com role=tab, URL, setas/Home/End, quem vê), CA23.18 (Guia: estados, render, sanitizador,
// âncoras, 401), CA23.19 (Situação: estados, nuvem, empresa, credencial nunca no DOM), CA23.20
// (Testar integração), CA23.21 (Últimos erros e Contrato), CA23.22 (sair cancela as leituras, não o
// teste), CA23.23 (foco), CA23.24 (vocabulário), CA23.25 (status, ícones, controles), CA23.27
// (Object.hasOwn com constructor, toString, __proto__, hasOwnProperty).
// Ataques: guia vazio, só espaços, CRLF, BOM, <script>, onerror, javascript:, pre largo; situação lista,
// null, erros ausente e de tipo errado; nuvem com erros; teste com resposta não objeto, acao fora do
// contrato, mensagens com quebra, 409, 429 e rede fora; ?aba= desconhecido e repetido; /docs#<id> nas
// duas abas; detail com HTML.
// API sempre simulada (HttpTestingController); só dados sintéticos.
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, PerfilInstalacao, Permissoes, SituacaoIntegracao, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { ancoraDoTitulo, duracao } from '../shared/ajuda/textos';
import { DocsPage } from './docs.page';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

@Component({ template: '<p>login</p>' })
class Login {}

@Component({ template: '' })
class Vazio {}

const GUIA = '/api/docs';
const CONTRATO = '/api/docs/integracao';
const SITUACAO = '/api/atendimento/integracao';
const TESTAR = '/api/atendimento/integracao/testar';
const URL_EMPRESA = 'https://sistema.exemplo.invalid/atendimento/responder';
const CREDENCIAL = 'valor-credencial-exemplo';

const EMPRESA: SituacaoIntegracao = {
  provedor: 'empresa',
  configurado: true,
  url: URL_EMPRESA,
  cabecalho_auth: 'X-Chave-Exemplo',
  auth_definida: true,
  timeout_s: 300,
  concorrencia: 4,
  versao_contrato: 1,
  erros: [],
};

const NUVEM: SituacaoIntegracao = { ...EMPRESA, provedor: 'nuvem', url: null, cabecalho_auth: null, auth_definida: null, erros: [] };

const TEXTO_GUIA = '# Guia de exemplo\n\n## Primeiros passos\n\nTexto.\n\n## Integração técnica\n\nA aba Integração.\n';
const TEXTO_CONTRATO = '# Contrato de exemplo\n\n## Chamada\n\nPOST /responder\n';

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let falso: StatusFalso;

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Login },
        { path: 'docs', component: DocsPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      { provide: StatusService, useValue: falso },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

beforeEach(() => configurar());
afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

function master(perfil: PerfilInstalacao | undefined): Eu {
  return { tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, ...(perfil ? { perfil } : {}), permissoes: {} };
}

function usuarioEu(perfil: PerfilInstalacao, permissoes: Permissoes): Eu {
  return { tipo: 'usuario', id: 4, login: 'ana.exemplo', nome: 'Ana Exemplo', trocar_senha: false, perfil, permissoes };
}

async function bombear(h: RouterTestingHarness, voltas = 6): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    if (!h.fixture.componentRef.hostView.destroyed) h.detectChanges();
    app.tick();
    await h.fixture.whenStable();
    await new Promise((r) => setTimeout(r, 5));
  }
  if (!h.fixture.componentRef.hostView.destroyed) h.detectChanges();
}

function pendentes(url: string): TestRequest[] {
  return http.match((r: HttpRequest<unknown>) => r.url === url);
}

function responder(req: TestRequest, status: number, corpo: unknown = { detail: 'falhou' }): void {
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else req.flush(corpo as Qualquer, { status, statusText: 'x' });
}

interface Abrir {
  guia?: string | ((r: TestRequest) => void);
  situacao?: SituacaoIntegracao | Record<string, unknown> | unknown[] | string | null | ((r: TestRequest) => void);
  contrato?: string | ((r: TestRequest) => void);
  responder?: boolean;
}

async function abrir(url: string, eu: Eu | null, o: Abrir = {}): Promise<RouterTestingHarness> {
  if (eu) TestBed.inject(EuService).eu.set(eu);
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  await bombear(h, 2);
  if (o.responder === false) return h;
  const aplicar = (url: string, v: unknown, padrao: unknown) => {
    for (const r of pendentes(url)) {
      if (typeof v === 'function') (v as (r: TestRequest) => void)(r);
      else r.flush((v === undefined ? padrao : v) as Qualquer);
    }
  };
  aplicar(GUIA, o.guia, TEXTO_GUIA);
  aplicar(SITUACAO, o.situacao, EMPRESA);
  aplicar(CONTRATO, o.contrato, TEXTO_CONTRATO);
  await bombear(h);
  // O ngx-markdown renderiza depois (marked + sanitização)
  for (let i = 0; i < 20 && raiz()?.querySelector('article.docs__markdown') && !raiz()!.querySelector('article.docs__markdown markdown')?.innerHTML.trim(); i++) {
    await bombear(h, 1);
  }
  return h;
}

function raiz(): HTMLElement {
  return document.querySelector('app-docs-page') as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function abas(): HTMLElement | null {
  return raiz().querySelector('[role="tablist"][aria-label="Abas da documentação"]');
}

function aba(nome: 'guia' | 'integracao' | 'assistente'): HTMLButtonElement {
  return raiz().querySelector<HTMLButtonElement>(`#docs-aba-${nome}`)!;
}

function secao(id: string): HTMLElement | null {
  return raiz().querySelector<HTMLElement>(`section[aria-labelledby="${id}"]`);
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === rotulo);
}

const testarB = () => raiz().querySelector<HTMLButtonElement>('button[data-acao="testar"]');

async function clicar(h: RouterTestingHarness, b: HTMLElement | null | undefined, nome = 'botão'): Promise<void> {
  expect(b, nome).toBeTruthy();
  b!.focus();
  b!.click();
  await bombear(h);
}

async function tecla(h: RouterTestingHarness, alvo: HTMLElement, key: string): Promise<KeyboardEvent> {
  const e = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
  alvo.dispatchEvent(e);
  await bombear(h);
  return e;
}

const AJUDA = 'app-ajuda, app-como-funciona, app-apoio';

function foraDoMarkdown(e: Element): boolean {
  // O HTML gerado pelo markdown fica dentro de article.docs__markdown (o article conta)
  return !e.parentElement?.closest('.docs__markdown');
}

function classesForaDoDesignSystem(r: HTMLElement): string[] {
  const ruins: string[] = [];
  if (r.classList.length) ruins.push(`host: ${r.className}`);
  for (const e of Array.from(r.querySelectorAll<HTMLElement>('*'))) {
    if (e.closest(AJUDA) || !foraDoMarkdown(e)) continue;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!/^(otz-|pi$|pi-|docs__)/.test(c)) ruins.push(`${tag}.${c}`);
  }
  return ruins;
}

// O \b do JavaScript só conhece ASCII: /\bbot\b/ casaria com "botões". Fronteira com letras Unicode.
const PROIBIDOS = [/assistente/i, /(?<![\p{L}\p{N}_])bot(?![\p{L}\p{N}_])/iu, /atendentes?/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabularioRuim(r: HTMLElement): string[] {
  const clone = r.cloneNode(true) as HTMLElement;
  clone.querySelectorAll('.docs__markdown').forEach((e) => (e.innerHTML = ''));
  const textos = [clone.textContent ?? ''];
  for (const e of Array.from(clone.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) textos.push(v);
    }
  }
  const ruins: string[] = [];
  for (const t of textos) {
    for (const re of PROIBIDOS) {
      const m = re.exec(t);
      if (m) ruins.push(`${re} em "…${t.slice(Math.max(0, m.index - 60), m.index + 60).replace(/\s+/g, ' ')}…"`);
    }
  }
  return ruins;
}

function problemasDeControles(r: HTMLElement): string[] {
  const ruins: string[] = [];
  for (const i of Array.from(r.querySelectorAll('i'))) {
    if (i.closest(AJUDA) || !foraDoMarkdown(i)) continue;
    if (!i.classList.contains('pi')) ruins.push(`i sem pi: ${i.outerHTML}`);
    if (i.getAttribute('aria-hidden') !== 'true') ruins.push(`ícone sem aria-hidden: ${i.outerHTML}`);
  }
  for (const c of Array.from(r.querySelectorAll<HTMLElement>('button, a'))) {
    if (!foraDoMarkdown(c)) continue;
    const nome = (c.getAttribute('aria-label') ?? '').trim() || texto(c);
    if (!nome) ruins.push(`sem nome: ${c.outerHTML.slice(0, 120)}`);
    if (c.closest(AJUDA)) continue;
    if (c.hidden || c.style.opacity === '0' || c.style.display === 'none') ruins.push(`escondido: ${texto(c)}`);
    for (const k of Array.from(c.classList)) if (/opacity-0|hidden|invisible|sr-only/.test(k)) ruins.push(`${k}: ${texto(c)}`);
  }
  return ruins;
}

// Todo id citado em aria-describedby/labelledby/controls existe e nenhum id repete (CA11.4).
function referenciasQuebradas(): string[] {
  const ruins: string[] = [];
  for (const e of Array.from(document.body.querySelectorAll('[aria-describedby], [aria-labelledby], [aria-controls]'))) {
    for (const a of ['aria-describedby', 'aria-labelledby', 'aria-controls']) {
      for (const id of (e.getAttribute(a) ?? '').split(/\s+/).filter(Boolean)) {
        if (!document.getElementById(id)) ruins.push(`${e.tagName.toLowerCase()} ${a} -> ${id}`);
      }
    }
  }
  const ids = Array.from(raiz().querySelectorAll('[id]')).map((e) => e.id);
  const repetidos = ids.filter((id, i) => ids.indexOf(id) !== i);
  return [...ruins, ...[...new Set(repetidos)].map((id) => `id repetido: ${id}`)];
}

interface Estado {
  nome: string;
  montar: () => Promise<RouterTestingHarness>;
}

const ESTADOS: Estado[] = [
  { nome: 'PESSOAL guia carregando', montar: () => abrir('/docs', master('PESSOAL'), { responder: false }) },
  { nome: 'PESSOAL guia erro', montar: () => abrir('/docs', master('PESSOAL'), { guia: (r) => responder(r, 500, JSON.stringify({ detail: 'Guia de exemplo indisponível' })) }) },
  { nome: 'PESSOAL guia vazio', montar: () => abrir('/docs', master('PESSOAL'), { guia: '   \n ' }) },
  { nome: 'PESSOAL guia normal', montar: () => abrir('/docs', master('PESSOAL')) },
  { nome: 'ATENDIMENTO guia normal com abas', montar: () => abrir('/docs', master('ATENDIMENTO')) },
  { nome: 'ATENDIMENTO integração carregando', montar: () => abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: () => undefined, contrato: () => undefined }) },
  { nome: 'ATENDIMENTO integração erro', montar: () => abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: (r) => responder(r, 500, { detail: 'Situação de exemplo indisponível' }), contrato: (r) => responder(r, 404, JSON.stringify({ detail: 'Contrato de exemplo ausente' })) }) },
  { nome: 'ATENDIMENTO integração nuvem', montar: () => abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: NUVEM }) },
  { nome: 'ATENDIMENTO integração não configurada', montar: () => abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: { ...EMPRESA, configurado: false, url: null, cabecalho_auth: null, auth_definida: false }, contrato: '' }) },
  {
    nome: 'ATENDIMENTO integração com erros',
    montar: () =>
      abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
        situacao: { ...EMPRESA, erros: [{ em: '2026-10-18T10:02:11', pedido_id: 'p1', modo: 'real', http_status: 500, duracao_ms: 1830, erro: 'http_5xx' }] },
      }),
  },
  {
    nome: 'ATENDIMENTO teste em voo',
    montar: async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      return h;
    },
  },
  {
    nome: 'ATENDIMENTO teste ok',
    montar: async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      pendentes(TESTAR)[0].flush({ ok: true, http_status: 200, duracao_ms: 840, acao: 'transferir', mensagens: ['Olá', 'Tudo bem?'], motivo: 'pediu', erro: null });
      await bombear(h);
      return h;
    },
  },
  {
    nome: 'ATENDIMENTO teste falhou',
    montar: async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      pendentes(TESTAR)[0].flush({ ok: false, http_status: null, duracao_ms: null, acao: null, mensagens: null, motivo: null, erro: 'sem resposta no prazo' });
      await bombear(h);
      return h;
    },
  },
  {
    nome: 'ATENDIMENTO teste 429',
    montar: async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      responder(pendentes(TESTAR)[0], 429, { detail: 'Aguarde o teste anterior terminar' });
      await bombear(h);
      return h;
    },
  },
];

async function cadaEstado(visitar: (nome: string, h: RouterTestingHarness) => Promise<void> | void): Promise<void> {
  for (const e of ESTADOS) {
    TestBed.resetTestingModule();
    configurar();
    const h = await e.montar();
    await visitar(e.nome, h);
    h.fixture.destroy();
  }
}

async function lerFonte(rel: string): Promise<string> {
  const fs = (await import(/* @vite-ignore */ 'node:' + 'fs')) as { readFileSync(p: string, e: string): string; existsSync(p: string): boolean };
  const path = (await import(/* @vite-ignore */ 'node:' + 'path')) as { resolve(...p: string[]): string };
  const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
  const base = [cwd, path.resolve(cwd, 'frontend')].find((b) => fs.existsSync(path.resolve(b, 'src/app/docs/docs.page.ts')))!;
  return fs.readFileSync(path.resolve(base, rel), 'utf8');
}

// ==========================================================================================
describe('CA23.1 Documentação: só o design system, em todos os estados', () => {
  it('test_ca23_1_classes_atributos_e_host_em_todos_os_estados', async () => {
    await cadaEstado((nome, h) => {
      expect(raiz(), nome).not.toBeNull();
      expect(classesForaDoDesignSystem(raiz()), nome).toEqual([]);
      const proibidos = Array.from(raiz().querySelectorAll('ng-icon, hlm-spinner, nav')).filter((e) => !e.closest(AJUDA) && foraDoMarkdown(e) && !e.matches('nav.docs__sumario'));
      expect(proibidos.map((e) => e.tagName), nome).toEqual([]);
      void h;
    });
  }, 60_000);
});

// ==========================================================================================
describe('CA23.17 Documentação, cabeçalho e abas', () => {
  for (const [perfil, eu, comAbas] of [
    ['PESSOAL', master('PESSOAL'), false],
    ['ATENDIMENTO master', master('ATENDIMENTO'), true],
    ['ATENDIMENTO com ver', usuarioEu('ATENDIMENTO', { atendimento_integracao: 'ver' }), true],
    ['ATENDIMENTO sem a função', usuarioEu('ATENDIMENTO', { numeros: 'editar' }), false],
    ['sem /api/eu', null, false],
  ] as [string, Eu | null, boolean][]) {
    it(`test_ca23_17_h1_e_subtitulo_${perfil}`, async () => {
      await abrir('/docs', eu);
      const h1 = raiz().querySelector('h1#docs-titulo')!;
      expect(texto(h1)).toBe('Documentação');
      expect(h1.getAttribute('tabindex')).toBe('-1');
      // O primeiro h1 da página é o da tela
      expect(raiz().querySelector('h1')).toBe(h1);
      expect(texto(raiz().querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(
        comAbas
          ? 'O guia de uso deste painel e, para quem integra, o contrato com o sistema da empresa.'
          : 'O guia de uso deste painel.',
      );
      expect(!!abas()).toBe(comAbas);
      if (!comAbas) {
        expect(raiz().querySelector('[role="tab"], [role="tabpanel"], [role="tablist"]')).toBeNull();
        expect(raiz().querySelector('article.docs__markdown')).not.toBeNull();
      }
    });
  }

  it('test_ca23_17_abas_com_role_tab_aria_selected_tabindex_e_aria_controls', async () => {
    await abrir('/docs', master('ATENDIMENTO'));
    const lista = abas()!;
    expect(lista.classList.contains('otz-abas')).toBe(true);
    const tabs = Array.from(lista.querySelectorAll<HTMLButtonElement>('[role="tab"]'));
    expect(tabs.map((t) => [t.id, t.getAttribute('data-aba'), texto(t), t.getAttribute('type'), t.classList.contains('otz-abas__aba')])).toEqual([
      ['docs-aba-guia', 'guia', 'Guia', 'button', true],
      ['docs-aba-integracao', 'integracao', 'Integração', 'button', true],
      ['docs-aba-assistente', 'assistente', 'Pergunte à IA', 'button', true],
    ]);
    expect(aba('guia').getAttribute('aria-selected')).toBe('true');
    expect(aba('integracao').getAttribute('aria-selected')).toBe('false');
    expect(aba('guia').getAttribute('tabindex')).toBe('0');
    expect(aba('integracao').getAttribute('tabindex')).toBe('-1');
    // aria-controls aponta para um tabpanel que existe, rotulado pela aba
    const controla = aba('guia').getAttribute('aria-controls')!;
    expect(controla).toBe('docs-painel-guia');
    const painel = document.getElementById(controla)!;
    expect(painel.getAttribute('role')).toBe('tabpanel');
    expect(painel.getAttribute('aria-labelledby')).toBe('docs-aba-guia');
    expect(painel.querySelector('section.otz-card[aria-label="Guia"]')).not.toBeNull();
    for (const t of tabs) {
      const c = t.getAttribute('aria-controls');
      if (c) expect(document.getElementById(c)?.getAttribute('role'), t.id).toBe('tabpanel');
    }
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca23_17_clique_navega_pela_url_e_a_aba_ativa_segue_a_url', async () => {
    const h = await abrir('/docs', master('ATENDIMENTO'));
    const router = TestBed.inject(Router);
    await clicar(h, aba('integracao'));
    expect(router.url).toBe('/docs?aba=integracao');
    for (const r of pendentes(SITUACAO)) r.flush(EMPRESA);
    for (const r of pendentes(CONTRATO)) r.flush(TEXTO_CONTRATO);
    await bombear(h);
    expect(aba('integracao').getAttribute('aria-selected')).toBe('true');
    expect(aba('integracao').getAttribute('tabindex')).toBe('0');
    expect(aba('guia').getAttribute('aria-selected')).toBe('false');
    const painel = document.getElementById(aba('integracao').getAttribute('aria-controls')!)!;
    expect(painel.id).toBe('docs-painel-integracao');
    expect(painel.getAttribute('data-aba-conteudo')).toBe('integracao');
    expect(raiz().querySelector('#docs-painel-guia')).toBeNull();
    await clicar(h, aba('guia'));
    expect(router.url).toBe('/docs');
    // Voltar do navegador (navegação pela URL): a aba segue
    await router.navigateByUrl('/docs?aba=integracao');
    await bombear(h);
    expect(aba('integracao').getAttribute('aria-selected')).toBe('true');
    expect(referenciasQuebradas()).toEqual([]);
  });

  for (const [teclaNome, de, para] of [
    ['ArrowRight', 'guia', 'integracao'],
    ['ArrowLeft', 'guia', 'assistente'],
    ['End', 'guia', 'assistente'],
    ['ArrowRight', 'integracao', 'assistente'],
    ['ArrowLeft', 'integracao', 'guia'],
    ['Home', 'integracao', 'guia'],
  ] as [string, 'guia' | 'integracao' | 'assistente', 'guia' | 'integracao' | 'assistente'][]) {
    it(`test_ca23_17_tecla_${teclaNome}_de_${de}_vai_para_${para}_e_leva_o_foco`, async () => {
      const h = await abrir(de === 'guia' ? '/docs' : `/docs?aba=${de}`, master('ATENDIMENTO'));
      aba(de).focus();
      const e = await tecla(h, aba(de), teclaNome);
      expect(e.defaultPrevented).toBe(true);
      for (const r of pendentes(SITUACAO)) r.flush(EMPRESA);
      for (const r of pendentes(CONTRATO)) r.flush(TEXTO_CONTRATO);
      for (const r of pendentes('/api/atendimento/assistente')) r.flush({ configurada: true, modelo: 'm', tokens_do_mes: { entrada: 0, saida: 0, total: 0 }, limites: {} } as Qualquer);
      for (const r of pendentes('/api/atendimento/assistente/fios')) r.flush([]);
      await bombear(h);
      expect(TestBed.inject(Router).url).toBe(para === 'guia' ? '/docs' : `/docs?aba=${para}`);
      expect(aba(para).getAttribute('aria-selected')).toBe('true');
      expect(document.activeElement).toBe(aba(para));
    });
  }

  it('test_ca23_17_home_na_primeira_e_tecla_qualquer_nao_navegam', async () => {
    const h = await abrir('/docs', master('ATENDIMENTO'));
    aba('guia').focus();
    await tecla(h, aba('guia'), 'Home');
    expect(TestBed.inject(Router).url).toBe('/docs');
    expect(document.activeElement).toBe(aba('guia'));
    const e = await tecla(h, aba('guia'), 'a');
    expect(e.defaultPrevented).toBe(false);
    expect(TestBed.inject(Router).url).toBe('/docs');
    expect(pendentes(SITUACAO)).toEqual([]);
  });

  for (const url of ['/docs?aba=<script>', '/docs?aba=INTEGRACAO', '/docs?aba=', '/docs?aba=constructor', '/docs?aba=guia&aba=integracao']) {
    it(`test_ca23_17_aba_desconhecida_ou_repetida_cai_no_guia ${url}`, async () => {
      await abrir(url, master('ATENDIMENTO'));
      expect(aba('guia').getAttribute('aria-selected')).toBe('true');
      expect(raiz().querySelector('[data-aba-conteudo="integracao"]')).toBeNull();
      expect(pendentes(SITUACAO)).toEqual([]);
    });
  }

  it('test_ca23_17_aba_repetida_com_integracao_primeiro_abre_a_integracao_sem_quebrar', async () => {
    await abrir('/docs?aba=integracao&aba=guia', master('ATENDIMENTO'));
    expect(raiz().querySelectorAll('[role="tab"][aria-selected="true"]').length).toBe(1);
    expect(raiz().querySelectorAll('[role="tabpanel"]').length).toBe(1);
  });

  for (const [caso, eu] of [
    ['PESSOAL', master('PESSOAL')],
    ['sem a função', usuarioEu('ATENDIMENTO', { numeros: 'ver' })],
    ['sem /api/eu', null],
  ] as [string, Eu | null][]) {
    it(`test_ca23_17_${caso}_com_aba_integracao_na_url_so_o_guia`, async () => {
      await abrir('/docs?aba=integracao', eu);
      expect(abas()).toBeNull();
      expect(raiz().querySelector('[role="tab"]')).toBeNull();
      expect(raiz().querySelector('[data-aba-conteudo]')).toBeNull();
      expect(raiz().querySelector('article.docs__markdown')).not.toBeNull();
      http.verify();
    });
  }

  it('test_ca23_17_master_sem_perfil_usa_o_status', async () => {
    falso.status.set({ evolution: { estado: 'open' }, conversas: { total: 0, autorizadas: 0, pendentes: 0 }, ultima_mensagem_em: null, perfil: 'ATENDIMENTO' } as Status);
    await abrir('/docs', master(undefined));
    expect(abas()).not.toBeNull();
    expect(texto(raiz().querySelector('.otz-cabecalho-pagina__subtitulo'))).toContain('contrato com o sistema da empresa');
  });
});

// ==========================================================================================
describe('CA23.18 Documentação, Guia', () => {
  it('test_ca23_18_carregando', async () => {
    await abrir('/docs', master('PESSOAL'), { responder: false });
    const estado = raiz().querySelector('section[aria-label="Guia"] .otz-estado[aria-busy="true"]')!;
    expect(texto(estado)).toContain('Carregando o guia');
    expect(texto(estado)).not.toContain('…');
    expect(estado.querySelector('img[alt=""]')?.getAttribute('src')).toContain('wait.svg');
    expect(estado.querySelectorAll('.otz-esqueleto').length).toBeGreaterThan(0);
  });

  for (const [caso, status, corpo, esperado] of [
    ['detail', 404, JSON.stringify({ detail: 'Guia de exemplo não encontrado' }), 'Guia de exemplo não encontrado'],
    ['padrão com o status', 502, '<html>Bad Gateway</html>', 'Não foi possível carregar o guia. Confira se o servidor está no ar (HTTP 502)'],
    ['rede fora', 0, null, 'Sem conexão com o servidor.'],
    ['detail com HTML', 404, JSON.stringify({ detail: '<img src=x onerror="alert(1)"><b>guia</b>' }), '<img src=x onerror="alert(1)"><b>guia</b>'],
  ] as [string, number, unknown, string][]) {
    it(`test_ca23_18_erro_${caso}_com_tentar_de_novo`, async () => {
      const h = await abrir('/docs', master('PESSOAL'), { guia: (r) => responder(r, status, corpo) });
      const alerta = raiz().querySelector('section[aria-label="Guia"] .otz-estado[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta.querySelector('.otz-estado__titulo'))).toBe('Não conseguimos carregar o guia');
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe(esperado);
      expect(alerta.querySelector('img:not(.otz-estado__ilustracao), b')).toBeNull();
      expect(alerta.querySelector('img.otz-estado__ilustracao[alt=""]')?.getAttribute('src')).toContain('generic-system-error.svg');
      const tentar = botao(alerta, 'Tentar de novo')!;
      expect(tentar.classList.contains('otz-botao--secundario')).toBe(true);
      await clicar(h, tentar);
      expect(document.activeElement?.id).toBe('docs-titulo');
      const de_novo = pendentes(GUIA);
      expect(de_novo.length).toBe(1);
      de_novo[0].flush(TEXTO_GUIA);
      await bombear(h);
      expect(raiz().querySelector('[role="alert"]')).toBeNull();
      expect(document.activeElement).not.toBe(document.body);
    });
  }

  for (const [caso, corpo] of [
    ['vazio', ''],
    ['só espaços', '   \n\t \r\n '],
    ['só BOM e espaços', '﻿  \n'],
  ]) {
    it(`test_ca23_18_guia_${caso}_mostra_o_estado_vazio`, async () => {
      await abrir('/docs', master('PESSOAL'), { guia: corpo });
      const sec = raiz().querySelector('section[aria-label="Guia"]')!;
      const estado = sec.querySelector('.otz-estado')!;
      expect(estado).not.toBeNull();
      expect(texto(estado.querySelector('.otz-estado__titulo'))).toBe('O guia está vazio');
      expect(texto(estado.querySelector('.otz-estado__texto'))).toBe('Avise quem cuida do servidor.');
      expect(estado.querySelector('img[alt=""]')?.getAttribute('src')).toContain('empty-state.svg');
      expect(estado.getAttribute('role')).toBeNull();
      expect(sec.querySelector('article')).toBeNull();
      expect(texto(sec)).not.toContain('Carregando');
    });
  }

  it('test_ca23_18_normal_em_app_docs_markdown_com_titulo_tabela_lista_codigo_e_acentos', async () => {
    await abrir('/docs', master('PESSOAL'), {
      guia: '﻿# Título com ação 🚀\r\n\r\n## Seção dois\r\n\r\n| A | B |\r\n| --- | --- |\r\n| 1 | 2 |\r\n\r\n- item\r\n- outro\r\n\r\n```\r\nCOMANDO <x>\r\n```\r\n',
    });
    const art = raiz().querySelector('app-docs-markdown article.docs__markdown')!;
    expect(art).not.toBeNull();
    expect(texto(art.querySelector('h1'))).toBe('Título com ação 🚀');
    expect(texto(art.querySelector('h2'))).toBe('Seção dois');
    expect(art.querySelector('table')).not.toBeNull();
    expect(art.querySelectorAll('li').length).toBe(2);
    expect(art.querySelector('pre code')?.textContent).toContain('COMANDO <x>');
    // O markdown fica dentro do cartão do Guia
    expect(art.closest('section.otz-card[aria-label="Guia"]')).not.toBeNull();
  });

  it('test_ca23_18_pre_largo_fica_dentro_do_article_do_markdown', async () => {
    await abrir('/docs', master('PESSOAL'), { guia: '# T\n\n```\n' + 'x'.repeat(2000) + '\n```\n\n| ' + 'c | '.repeat(40) + '\n|' + ' --- |'.repeat(40) + '\n' });
    const art = raiz().querySelector('article.docs__markdown')!;
    expect(art.querySelector('pre')).not.toBeNull();
    expect(art.querySelector('pre')!.closest('.docs__markdown')).toBe(art);
  });

  it('test_ca23_18_sanitizador_remove_script_iframe_form_object_embed_style_meta_on_e_javascript', async () => {
    const alertar = vi.spyOn(window, 'alert').mockImplementation(() => undefined);
    await abrir('/docs', master('PESSOAL'), {
      guia: [
        '# T',
        '',
        '<script>window.__xss23 = 1</script>',
        '',
        '<img src="x" onerror="window.__xss23 = 2">',
        '',
        '<iframe src="https://evil.invalid"></iframe>',
        '',
        '<form action="https://evil.invalid"><input name="senha"></form>',
        '',
        '<object data="x.swf"></object><embed src="x.swf">',
        '',
        '<style>body{display:none}</style>',
        '',
        '<meta http-equiv="refresh" content="0;url=https://evil.invalid">',
        '',
        '<div onclick="alert(1)" onmouseover="alert(2)">clique</div>',
        '',
        '[a](javascript:alert(1)) <a href=" JaVaScRiPt:alert(1)">b</a>',
        '',
        'fim',
      ].join('\n'),
    });
    const art = raiz().querySelector('article.docs__markdown')!;
    expect(art.querySelector('script, iframe, form, object, embed, style, meta, input')).toBeNull();
    for (const e of Array.from(art.querySelectorAll('*'))) {
      for (const a of Array.from(e.attributes)) {
        expect(a.name.toLowerCase().startsWith('on'), `${e.tagName}[${a.name}]`).toBe(false);
        if (['href', 'src'].includes(a.name)) expect(a.value.replace(/[\s\u0000-\u001f]/g, ''), a.name).not.toMatch(/^javascript:/i);
      }
    }
    expect((window as unknown as Record<string, unknown>)['__xss23']).toBeUndefined();
    expect(alertar).not.toHaveBeenCalled();
    expect(texto(art)).toContain('fim');
  });

  it('test_ca23_18_ids_so_nos_titulos_do_markdown_e_o_h1_da_pagina_mantem_o_id', async () => {
    await abrir('/docs', master('PESSOAL'), { guia: '# Documentação\n\n## Primeiros passos\n\n### Detalhe\n\n#### Mais fundo\n' });
    const h1 = raiz().querySelector('header h1')!;
    expect(h1.id).toBe('docs-titulo');
    const art = raiz().querySelector('article.docs__markdown')!;
    for (const [sel, t] of [
      ['h1', 'Documentação'],
      ['h2', 'Primeiros passos'],
      ['h3', 'Detalhe'],
      ['h4', 'Mais fundo'],
    ]) {
      expect(art.querySelector(sel)!.id, sel).toBe(ancoraDoTitulo(t));
    }
    // Os h2 da página fora do markdown não ganham id de âncora
    for (const h of Array.from(raiz().querySelectorAll('h1, h2, h3, h4')).filter((x) => !x.closest('.docs__markdown'))) {
      expect(h.id === '' || ['docs-titulo', 'docs-glossario', 'integracao-situacao', 'integracao-teste', 'integracao-erros', 'integracao-contrato'].includes(h.id), h.id).toBe(true);
    }
    expect(referenciasQuebradas()).toEqual([]);
  });

  for (const perfil of ['PESSOAL', 'ATENDIMENTO'] as PerfilInstalacao[]) {
    it(`test_ca23_18_ancora_rola_e_foca_o_titulo_so_no_guia_${perfil}`, async () => {
      const ancora = ancoraDoTitulo('Integração técnica');
      await abrir(`/docs#${ancora}`, master(perfil));
      const alvo = raiz().querySelector<HTMLElement>(`.docs__markdown [id="${ancora}"]`)!;
      expect(alvo).not.toBeNull();
      expect(document.activeElement).toBe(alvo);
    });
  }

  it('test_ca23_18_ancora_na_aba_integracao_nao_rouba_o_foco', async () => {
    const ancora = ancoraDoTitulo('Chamada');
    await abrir(`/docs?aba=integracao#${ancora}`, master('ATENDIMENTO'));
    const alvo = raiz().querySelector<HTMLElement>(`[id="${ancora}"]`)!;
    expect(alvo).not.toBeNull();
    expect(document.activeElement).not.toBe(alvo);
  });

  it('test_ca23_18_fragmento_com_o_id_do_h1_da_pagina_nao_mexe_em_nada', async () => {
    await abrir('/docs#docs-titulo', master('PESSOAL'));
    expect(raiz().querySelectorAll('#docs-titulo').length).toBe(1);
    expect(referenciasQuebradas()).toEqual([]);
  });

  it('test_ca23_18_401_leva_ao_login_e_limpa_o_token', async () => {
    await abrir('/docs', master('PESSOAL'), { guia: (r) => responder(r, 401, JSON.stringify({ detail: 'Token inválido' })) });
    await new Promise((r) => setTimeout(r, 0));
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url.startsWith('/login')).toBe(true);
  });
});

// ==========================================================================================
describe('CA23.19 Documentação, Situação', () => {
  it('test_ca23_19_carregando', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: () => undefined });
    const s = secao('integracao-situacao')!;
    expect(texto(s.querySelector('.otz-estado[aria-busy="true"]'))).toContain('Carregando a configuração');
    expect(s.querySelector('.otz-secao__contadores')).toBeNull();
    // Sem situação, nada de Testar nem Últimos erros
    expect(testarB()).toBeNull();
    expect(secao('integracao-erros')).toBeNull();
  });

  for (const [caso, resposta, esperado] of [
    ['500 com detail', (r: TestRequest) => responder(r, 500, { detail: 'Situação de exemplo indisponível' }), 'Situação de exemplo indisponível'],
    ['rede fora', (r: TestRequest) => responder(r, 0), 'Sem conexão com o servidor.'],
    ['lista', (r: TestRequest) => r.flush([EMPRESA] as Qualquer), 'Resposta inesperada do servidor ao ler a configuração da integração.'],
    ['null', (r: TestRequest) => r.flush(null), 'Resposta inesperada do servidor ao ler a configuração da integração.'],
    ['texto', (r: TestRequest) => r.flush('texto' as Qualquer), 'Resposta inesperada do servidor ao ler a configuração da integração.'],
  ] as [string, (r: TestRequest) => void, string][]) {
    it(`test_ca23_19_erro_${caso}_com_tentar_de_novo_que_repete_o_get`, async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: resposta });
      const s = secao('integracao-situacao')!;
      const alerta = s.querySelector('.otz-estado[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta.querySelector('.otz-estado__titulo'))).toBe('Não conseguimos carregar a configuração');
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe(esperado);
      expect(s.querySelector('table')).toBeNull();
      await clicar(h, botao(alerta, 'Tentar de novo'));
      expect(document.activeElement?.id).toBe('integracao-situacao');
      const de_novo = pendentes(SITUACAO);
      expect(de_novo.length).toBe(1);
      expect(pendentes(CONTRATO)).toEqual([]);
      de_novo[0].flush(EMPRESA);
      await bombear(h);
      expect(secao('integracao-situacao')!.querySelector('table[data-situacao]')).not.toBeNull();
      expect(document.activeElement?.id).toBe('integracao-situacao');
    });
  }

  it('test_ca23_19_nuvem_com_aviso_tag_sem_testar_nem_erros_mesmo_com_erros_na_api', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: { ...NUVEM, erros: [{ em: null, pedido_id: 'x', modo: 'real', http_status: null, duracao_ms: null, erro: 'conexao' }] },
    });
    const s = secao('integracao-situacao')!;
    const aviso = s.querySelector('[data-aviso="nuvem"]')!;
    expect(aviso.classList.contains('otz-mensagem--info')).toBe(true);
    expect(aviso.getAttribute('role')).toBe('status');
    expect(aviso.querySelector('i.pi-info-circle')).not.toBeNull();
    expect(texto(aviso)).toBe('Esta instalação responde com a IA na nuvem; o endpoint da empresa não é chamado.');
    expect(texto(s.querySelector('.otz-secao__contadores .otz-tag--neutra'))).toBe('IA na nuvem');
    expect(s.querySelector('table')).toBeNull();
    expect(testarB()).toBeNull();
    expect(secao('integracao-erros')).toBeNull();
    expect(texto(raiz())).not.toContain('Sem conexão com o endpoint');
  });

  it('test_ca23_19_empresa_tabela_de_duas_colunas_com_os_sete_campos', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    const s = secao('integracao-situacao')!;
    const h2 = s.querySelector('h2#integracao-situacao')!;
    expect(h2.getAttribute('tabindex')).toBe('-1');
    const tag = s.querySelector('.otz-secao__contadores .otz-tag')!;
    expect(tag.classList.contains('otz-tag--concluido')).toBe(true);
    expect(tag.querySelector('i.pi-check-circle')).not.toBeNull();
    expect(texto(tag)).toBe('Configurado');
    expect(s.querySelector('[data-aviso="sem-endpoint"]')).toBeNull();
    const tabela = s.querySelector('table[data-situacao]')!;
    expect(tabela.closest('.otz-tabela-rolagem')).not.toBeNull();
    const linhas = Array.from(tabela.querySelectorAll('tr')).map((tr) => [texto(tr.querySelector('th[scope="row"]')), texto(tr.querySelector('td'))]);
    expect(linhas).toEqual([
      ['Provedor', 'Sistema da empresa'],
      ['URL do endpoint', URL_EMPRESA],
      ['Cabeçalho de autenticação', 'X-Chave-Exemplo'],
      ['Credencial', 'Definida'],
      ['Tempo limite', duracao(300)],
      ['Concorrência', '4 pedidos ao mesmo tempo'],
      ['Versão do contrato', '1'],
    ]);
    expect(tabela.querySelector('td code')?.textContent).toBe(URL_EMPRESA);
    const credencial = Array.from(tabela.querySelectorAll('tr')).find((tr) => texto(tr.querySelector('th')) === 'Credencial')!;
    expect(credencial.querySelector('.otz-tag.otz-tag--concluido')).not.toBeNull();
  });

  it('test_ca23_19_nao_configurado_com_aviso_alerta_nao_configurada_nenhum_e_nao_definida', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: { ...EMPRESA, configurado: false, url: null, cabecalho_auth: null, auth_definida: false },
    });
    const s = secao('integracao-situacao')!;
    const tag = s.querySelector('.otz-secao__contadores .otz-tag')!;
    expect(tag.classList.contains('otz-tag--externo')).toBe(true);
    expect(tag.querySelector('i.pi-clock')).not.toBeNull();
    expect(texto(tag)).toBe('Não configurado');
    const aviso = s.querySelector('[data-aviso="sem-endpoint"]')!;
    expect(aviso.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(aviso.getAttribute('role')).toBe('status');
    expect(aviso.querySelector('i.pi-exclamation-triangle')).not.toBeNull();
    expect(texto(aviso)).toBe('O endpoint da empresa ainda não está configurado no servidor.');
    const tabela = s.querySelector('table[data-situacao]')!;
    const celula = (rotulo: string) => Array.from(tabela.querySelectorAll('tr')).find((tr) => texto(tr.querySelector('th')) === rotulo)!.querySelector('td')!;
    expect(texto(celula('URL do endpoint').querySelector('em'))).toBe('Não configurada');
    expect(texto(celula('Cabeçalho de autenticação').querySelector('em'))).toBe('Nenhum');
    const cred = celula('Credencial').querySelector('.otz-tag')!;
    expect(texto(cred)).toBe('Não definida');
    expect(cred.classList.contains('otz-tag--concluido')).toBe(false);
    expect(cred.querySelector('i.pi-circle')).not.toBeNull();
    expect(testarB()!.disabled).toBe(true);
  });

  it('test_ca23_19_credencial_nunca_aparece_no_dom', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: { ...EMPRESA, auth_valor: CREDENCIAL, ATENDIMENTO_LLM_AUTH_VALOR: CREDENCIAL, credencial: CREDENCIAL },
    });
    expect(document.body.innerHTML).not.toContain(CREDENCIAL);
    expect(document.body.textContent).not.toContain(CREDENCIAL);
    expect(document.body.innerHTML).not.toContain('ATENDIMENTO_LLM_AUTH_VALOR');
  });

  it('test_ca23_19_url_e_cabecalho_hostis_como_texto', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: { ...EMPRESA, url: 'https://x.invalid/<img src=x onerror=alert(1)>' + 'a'.repeat(500), cabecalho_auth: '<b>X</b>‮' },
    });
    const s = secao('integracao-situacao')!;
    expect(s.querySelector('img, b')).toBeNull();
    expect(texto(s)).toContain('<img src=x onerror=alert(1)>');
    expect(texto(s)).toContain('<b>X</b>');
  });
});

// ==========================================================================================
describe('CA23.20 Documentação, Testar integração', () => {
  it('test_ca23_20_so_com_empresa_e_editar', async () => {
    await abrir('/docs?aba=integracao', usuarioEu('ATENDIMENTO', { atendimento_integracao: 'ver' }));
    expect(testarB()).toBeNull();
    expect(secao('integracao-teste')).toBeNull();
    expect(secao('integracao-erros')).not.toBeNull();
    TestBed.resetTestingModule();
    configurar();
    await abrir('/docs?aba=integracao', usuarioEu('ATENDIMENTO', { atendimento_integracao: 'editar' }));
    expect(testarB()).not.toBeNull();
  });

  it('test_ca23_20_botao_com_icone_e_apoio_ligado', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    const b = testarB()!;
    expect(b.classList.contains('otz-botao')).toBe(true);
    expect(texto(b)).toBe('Testar integração');
    expect(b.querySelector('i.pi-play[aria-hidden="true"]')).not.toBeNull();
    expect(b.getAttribute('aria-describedby')).toBe('integracao-teste-apoio');
    const apoio = document.getElementById('integracao-teste-apoio')!;
    expect(apoio.tagName.toLowerCase()).toBe('app-apoio');
    expect(texto(apoio)).toContain('modo sombra');
    expect(texto(apoio)).toContain('30 segundos');
    expect(b.closest('.otz-secao__cabecalho')).not.toBeNull();
    expect(b.disabled).toBe(false);
  });

  it('test_ca23_20_em_voo_desabilitado_aria_busy_testando_e_espera_em_status_duplo_clique_um_post', async () => {
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    const b = testarB()!;
    b.focus();
    b.click();
    b.click();
    await bombear(h, 2);
    testarB()!.click();
    await bombear(h, 2);
    const posts = pendentes(TESTAR);
    expect(posts.length).toBe(1);
    expect(posts[0].request.method).toBe('POST');
    expect(testarB()!.disabled).toBe(true);
    expect(testarB()!.getAttribute('aria-busy')).toBe('true');
    expect(texto(testarB())).toBe('Testando…');
    expect(testarB()!.querySelector('i.pi-spin.pi-spinner[aria-hidden="true"]')).not.toBeNull();
    const espera = secao('integracao-teste')!.querySelector('[role="status"]')!;
    expect(texto(espera)).toBe('Aguardando a resposta do endpoint…');
    posts[0].flush({ ok: true, http_status: 200, duracao_ms: 5, acao: 'responder', mensagens: null, motivo: null, erro: null });
    await bombear(h);
    expect(testarB()!.disabled).toBe(false);
    expect(testarB()!.getAttribute('aria-busy')).toBeNull();
    expect(texto(testarB())).toBe('Testar integração');
    // O foco volta ao botão (não fica no body)
    expect(document.activeElement).toBe(testarB());
  });

  it('test_ca23_20_resultado_ok_em_sucesso_com_a_tabela', async () => {
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    await clicar(h, testarB());
    pendentes(TESTAR)[0].flush({ ok: true, http_status: 200, duracao_ms: 1500, acao: 'responder', mensagens: ['Olá!\nLinha 2', '<b>x</b>'], motivo: null, erro: null });
    await bombear(h);
    const r = raiz().querySelector('[data-resultado-teste]')!;
    const msg = r.querySelector('.otz-mensagem--sucesso')!;
    expect(msg.getAttribute('role')).toBe('status');
    expect(texto(msg)).toBe('O endpoint respondeu dentro do contrato.');
    const linhas = Array.from(r.querySelectorAll('tr')).map((tr) => texto(tr.querySelector('th')));
    expect(linhas).toEqual(['Status HTTP', 'Tempo', 'Ação', 'Mensagens sugeridas']);
    expect(texto(r)).toContain('1,5 s');
    expect(texto(r)).toContain('Responder');
    const itens = Array.from(r.querySelectorAll('ol li'));
    expect(itens.map((l) => l.textContent?.trim())).toEqual(['Olá!\nLinha 2', '<b>x</b>']);
    expect(r.querySelector('li b')).toBeNull();
    expect(r.querySelector('table')!.closest('.otz-tabela-rolagem')).not.toBeNull();
  });

  it('test_ca23_20_resultado_falha_em_erro_com_status_e_tempo_nulos_como_traco', async () => {
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    await clicar(h, testarB());
    pendentes(TESTAR)[0].flush({ ok: false, http_status: null, duracao_ms: null, acao: null, mensagens: null, motivo: 'motivo de exemplo', erro: 'erro de exemplo' });
    await bombear(h);
    const r = raiz().querySelector('[data-resultado-teste]')!;
    const msg = r.querySelector('.otz-mensagem--erro')!;
    expect(msg.getAttribute('role')).toBe('status');
    expect(texto(msg)).toBe('O teste falhou.');
    const celula = (rotulo: string) => texto(Array.from(r.querySelectorAll('tr')).find((tr) => texto(tr.querySelector('th')) === rotulo)?.querySelector('td'));
    expect(celula('Status HTTP')).toBe('-');
    expect(celula('Tempo')).toBe('-');
    expect(celula('Motivo')).toBe('motivo de exemplo');
    expect(celula('Erro')).toBe('erro de exemplo');
    expect(Array.from(r.querySelectorAll('th')).map(texto)).not.toContain('Ação');
    expect(Array.from(r.querySelectorAll('th')).map(texto)).not.toContain('Mensagens sugeridas');
  });

  for (const acao of ['acao_nova', 'constructor', 'toString', '__proto__', 'hasOwnProperty', '<b>x</b>']) {
    it(`test_ca23_27_acao_fora_do_contrato_aparece_crua ${acao}`, async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      pendentes(TESTAR)[0].flush({ ok: true, http_status: 200, duracao_ms: 5, acao, mensagens: null, motivo: null, erro: null });
      await bombear(h);
      const r = raiz().querySelector('[data-resultado-teste]')!;
      const celula = Array.from(r.querySelectorAll('tr')).find((tr) => texto(tr.querySelector('th')) === 'Ação')!.querySelector('td')!;
      expect(texto(celula)).toBe(acao);
      expect(celula.querySelector('b')).toBeNull();
    });
  }

  for (const [caso, status, corpo, esperado] of [
    ['409', 409, { detail: 'Esta instalação não usa o endpoint da empresa' }, 'Esta instalação não usa o endpoint da empresa'],
    ['429', 429, { detail: 'Aguarde o teste anterior terminar' }, 'Aguarde o teste anterior terminar'],
    ['rede fora', 0, null, 'Sem conexão com o servidor.'],
    ['500 sem JSON', 500, '<html>x</html>', 'Não foi possível testar a integração. (HTTP 500)'],
  ] as [string, number, unknown, string][]) {
    it(`test_ca23_20_${caso}_em_mensagem_de_erro_role_alert`, async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      responder(pendentes(TESTAR)[0], status, corpo);
      await bombear(h);
      const alerta = secao('integracao-teste')!.querySelector('.otz-mensagem.otz-mensagem--erro[role="alert"]')!;
      expect(alerta).not.toBeNull();
      expect(texto(alerta)).toBe(esperado);
      expect(raiz().querySelector('[data-resultado-teste]')).toBeNull();
      expect(testarB()!.disabled).toBe(false);
    });
  }

  for (const corpo of [[true], 'texto', 42, null]) {
    it(`test_ca23_20_resposta_que_nao_e_objeto ${JSON.stringify(corpo)}`, async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
      await clicar(h, testarB());
      pendentes(TESTAR)[0].flush(corpo as Qualquer);
      await bombear(h);
      expect(texto(secao('integracao-teste'))).toContain('Resposta inesperada do servidor ao testar a integração.');
      expect(raiz().querySelector('[data-resultado-teste]')).toBeNull();
    });
  }
});

// ==========================================================================================
describe('CA23.21 Documentação, Últimos erros e Contrato', () => {
  it('test_ca23_21_erros_em_tabela_com_rolagem_e_contagem', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: {
        ...EMPRESA,
        erros: [
          { em: '2026-10-18T10:02:11', pedido_id: 'a', modo: 'real', http_status: 500, duracao_ms: 1830, erro: 'http_5xx' },
          { em: null, pedido_id: 'b', modo: 'sombra', http_status: null, duracao_ms: null, erro: 'timeout' },
        ],
      },
    });
    const s = secao('integracao-erros')!;
    const tag = s.querySelector('.otz-secao__contadores .otz-tag.otz-tag--erro')!;
    expect(tag.querySelector('i.pi-exclamation-triangle')).not.toBeNull();
    expect(texto(tag)).toBe('2 erros');
    const tabela = s.querySelector('table')!;
    expect(tabela.closest('.otz-tabela-rolagem')).not.toBeNull();
    expect(Array.from(tabela.querySelectorAll('thead th')).map(texto)).toEqual(['Data', 'Modo', 'Status HTTP', 'Duração', 'Erro']);
    const [a, b] = Array.from(tabela.querySelectorAll('tbody tr')).map((tr) => Array.from(tr.querySelectorAll('td')).map(texto));
    expect(a).toEqual(['18/10/2026 10:02:11', 'Real', '500', '1,8 s', 'Erro no servidor da empresa (HTTP 5xx)']);
    expect(b).toEqual(['-', 'Sombra', '-', '-', 'Sem resposta no prazo']);
  });

  it('test_ca23_21_um_erro_no_singular', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      situacao: { ...EMPRESA, erros: [{ em: null, pedido_id: 'a', modo: 'real', http_status: 401, duracao_ms: 20, erro: 'http_4xx' }] },
    });
    expect(texto(secao('integracao-erros')!.querySelector('.otz-tag'))).toBe('1 erro');
  });

  for (const valor of ['constructor', '__proto__', 'toString', 'hasOwnProperty', 'codigo_novo', '<img src=x onerror=alert(1)>']) {
    it(`test_ca23_27_modo_e_erro_fora_do_mapa_aparecem_crus ${valor}`, async () => {
      await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
        situacao: { ...EMPRESA, erros: [{ em: null, pedido_id: 'a', modo: valor, http_status: 400, duracao_ms: 10, erro: valor }] },
      });
      const tds = Array.from(secao('integracao-erros')!.querySelectorAll('tbody td'));
      expect(texto(tds[1])).toBe(valor);
      expect(texto(tds[4])).toBe(valor);
      expect(secao('integracao-erros')!.querySelector('tbody img')).toBeNull();
      expect(texto(secao('integracao-erros'))).not.toMatch(/\[object Object\]|native code|function /);
    });
  }

  for (const [caso, erros] of [
    ['vazia', []],
    ['ausente', undefined],
    ['texto', 'x'],
    ['objeto', { a: 1 }],
    ['null', null],
  ] as [string, unknown][]) {
    it(`test_ca23_21_sem_erros_${caso}_mostra_o_estado_vazio`, async () => {
      const situacao: Record<string, unknown> = { ...EMPRESA, erros };
      if (erros === undefined) delete situacao['erros'];
      await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao });
      const s = secao('integracao-erros')!;
      expect(s.querySelector('table')).toBeNull();
      expect(s.querySelector('.otz-secao__contadores')).toBeNull();
      const estado = s.querySelector('.otz-estado')!;
      expect(texto(estado.querySelector('.otz-estado__titulo'))).toBe('Nenhum erro recente');
      expect(texto(estado.querySelector('.otz-estado__texto'))).toBe('Quando uma chamada ao sistema da empresa falhar, ela aparece aqui.');
      expect(estado.querySelector('img[alt=""]')?.getAttribute('src')).toContain('empty-state.svg');
    });
  }

  it('test_ca23_21_contrato_carregando', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { contrato: () => undefined });
    expect(texto(secao('integracao-contrato')!.querySelector('.otz-estado[aria-busy="true"]'))).toContain('Carregando o contrato');
  });

  for (const [caso, status, corpo, esperado] of [
    ['detail', 404, JSON.stringify({ detail: 'Contrato de exemplo ausente' }), 'Contrato de exemplo ausente'],
    ['sem JSON', 500, 'erro', 'Não foi possível carregar o contrato (HTTP 500)'],
    ['rede fora', 0, null, 'Sem conexão com o servidor.'],
  ] as [string, number, unknown, string][]) {
    it(`test_ca23_21_contrato_erro_${caso}_com_tentar_de_novo`, async () => {
      const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { contrato: (r) => responder(r, status, corpo) });
      const s = secao('integracao-contrato')!;
      const alerta = s.querySelector('.otz-estado[role="alert"]')!;
      expect(texto(alerta.querySelector('.otz-estado__titulo'))).toBe('Não conseguimos carregar o contrato');
      expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe(esperado);
      // A situação continua
      expect(secao('integracao-situacao')!.querySelector('table[data-situacao]')).not.toBeNull();
      await clicar(h, botao(alerta, 'Tentar de novo'));
      expect(document.activeElement?.id).toBe('integracao-contrato');
      const de_novo = pendentes(CONTRATO);
      expect(de_novo.length).toBe(1);
      expect(pendentes(SITUACAO)).toEqual([]);
      de_novo[0].flush(TEXTO_CONTRATO);
      await bombear(h);
      expect(secao('integracao-contrato')!.querySelector('article.docs__markdown')).not.toBeNull();
      expect(document.activeElement).not.toBe(document.body);
    });
  }

  for (const [caso, corpo] of [
    ['vazio', ''],
    ['só espaços', ' \r\n\t '],
  ]) {
    it(`test_ca23_21_contrato_${caso}`, async () => {
      await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { contrato: corpo });
      const s = secao('integracao-contrato')!;
      expect(texto(s.querySelector('.otz-estado__titulo'))).toBe('O contrato está vazio');
      expect(texto(s.querySelector('.otz-estado__texto'))).toBe('Avise quem cuida do servidor.');
      expect(s.querySelector('article')).toBeNull();
    });
  }

  it('test_ca23_21_contrato_normal_com_o_mesmo_sanitizador', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'), {
      contrato: '# C\n\n<script>window.__xss23c = 1</script>\n\n<img src=x onerror="window.__xss23c=2">\n\n[l](javascript:alert(1))\n\nfim\n',
    });
    const art = secao('integracao-contrato')!.querySelector('app-docs-markdown article.docs__markdown')!;
    expect(art).not.toBeNull();
    expect(art.querySelector('script')).toBeNull();
    expect(art.querySelector('[onerror]')).toBeNull();
    for (const a of Array.from(art.querySelectorAll('a'))) expect(a.getAttribute('href') ?? '').not.toMatch(/^\s*javascript:/i);
    expect((window as unknown as Record<string, unknown>)['__xss23c']).toBeUndefined();
  });
});

// ==========================================================================================
describe('CA23.22 Documentação, sair da tela', () => {
  it('test_ca23_22_destruir_com_o_guia_em_voo_cancela', async () => {
    const h = await abrir('/docs', master('PESSOAL'), { responder: false });
    const [r] = pendentes(GUIA);
    expect(r).toBeDefined();
    h.fixture.destroy();
    expect(r.cancelled).toBe(true);
  });

  it('test_ca23_22_destruir_com_situacao_e_contrato_em_voo_cancela', async () => {
    const abertos: TestRequest[] = [];
    const guardar = (r: TestRequest) => void abertos.push(r);
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'), { situacao: guardar, contrato: guardar });
    expect(abertos.map((r) => r.request.url).sort()).toEqual([CONTRATO, SITUACAO].sort());
    h.fixture.destroy();
    for (const r of abertos) expect(r.cancelled, r.request.url).toBe(true);
  });

  it('test_ca23_22_destruir_com_o_teste_em_voo_nao_cancela_o_post_e_a_resposta_nao_quebra', async () => {
    const erros = vi.spyOn(console, 'error');
    const h = await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    await clicar(h, testarB());
    const [post] = pendentes(TESTAR);
    h.fixture.destroy();
    const fora = document.createElement('button');
    document.body.appendChild(fora);
    fora.focus();
    try {
      expect(post.cancelled).toBe(false);
      post.flush({ ok: true, http_status: 200, duracao_ms: 1, acao: 'responder', mensagens: null, motivo: null, erro: null });
      await new Promise((r) => setTimeout(r, 0));
      TestBed.inject(ApplicationRef).tick();
      await new Promise((r) => setTimeout(r, 0));
      expect(document.activeElement).toBe(fora);
      expect(erros.mock.calls.map((c) => String(c[0])).filter((m) => /NG0|Error/.test(m))).toEqual([]);
    } finally {
      fora.remove();
    }
  });
});

// ==========================================================================================
describe('CA23.23 Documentação, foco', () => {
  it('test_ca23_23_destinos_tem_tabindex_menos_um', async () => {
    await abrir('/docs?aba=integracao', master('ATENDIMENTO'));
    for (const sel of ['#docs-titulo', '#integracao-situacao', '#integracao-contrato']) {
      expect(raiz().querySelector(sel)?.getAttribute('tabindex'), sel).toBe('-1');
    }
  });

  it('test_ca23_23_tentar_de_novo_do_guia_que_falha_de_novo_nao_deixa_o_foco_no_body', async () => {
    const h = await abrir('/docs', master('PESSOAL'), { guia: (r) => responder(r, 0) });
    await clicar(h, botao(raiz(), 'Tentar de novo'));
    responder(pendentes(GUIA)[0], 0);
    await bombear(h);
    expect(document.activeElement).not.toBe(document.body);
  });
});

// ==========================================================================================
describe('CA23.24, CA23.25 e CA23.26 Documentação: vocabulário, controles e referências', () => {
  it('test_ca23_24_nenhum_termo_proibido_em_todos_os_estados_com_ajudas_abertas', async () => {
    await cadaEstado(async (nome, h) => {
      for (const b of Array.from(raiz().querySelectorAll<HTMLButtonElement>('app-como-funciona button[aria-expanded="false"]'))) b.click();
      await bombear(h, 1);
      expect(vocabularioRuim(raiz()), nome).toEqual([]);
    });
  }, 60_000);

  it('test_ca23_25_icones_botoes_e_nada_escondido_em_todos_os_estados', async () => {
    await cadaEstado((nome) => {
      expect(problemasDeControles(raiz()), nome).toEqual([]);
      // Todo status é tag ou mensagem/estado com texto
      for (const s of Array.from(raiz().querySelectorAll('.otz-tag, .otz-mensagem, .otz-estado'))) {
        expect(texto(s), `${nome}: ${s.className}`).not.toBe('');
      }
    });
  }, 60_000);

  it('test_ca23_26_nenhuma_referencia_quebrada_ou_id_repetido_em_todos_os_estados', async () => {
    await cadaEstado((nome) => {
      expect(referenciasQuebradas(), nome).toEqual([]);
    });
  }, 60_000);
});

// ==========================================================================================
describe('CA23.27 Documentação, mapas com Object.hasOwn nas fontes', () => {
  it('test_ca23_27_docs_page_e_integracao_service_leem_os_rotulos_com_hasOwn', async () => {
    const page = await lerFonte('src/app/docs/docs.page.ts');
    const servico = await lerFonte('src/app/docs/integracao.service.ts');
    for (const [fonte, mapas] of [
      [page, ['ROTULO_ACAO', 'ROTULO_MODO', 'ROTULO_ERRO_PEDIDO']],
      [servico, ['ROTULO_ERRO_PEDIDO']],
    ] as [string, string[]][]) {
      for (const mapa of mapas) {
        // Nenhuma leitura direta mapa[chave] (só pelo rotuloDe, que usa Object.hasOwn)
        expect(new RegExp(`${mapa}\\s*\\[`).test(fonte), mapa).toBe(false);
      }
    }
    expect(page).toMatch(/Object\.hasOwn\(mapa, chave\)/);
    expect(page).toMatch(/rotuloDe\(ROTULO_ACAO,/);
    expect(page).toMatch(/rotuloDe\(ROTULO_MODO,/);
    expect(page).toMatch(/rotuloDe\(ROTULO_ERRO_PEDIDO,/);
  });
});
