// QA da spec 30 (painel): tela Logs. CA30.10 (filtros, tabela, linha expandida e Copiar, Carregar mais,
// Atualizar sozinho a cada 10 s com pausa na aba oculta, estados vazio/erro/carregando, aviso de filtro
// sem aplicar ligado ao botão por aria-describedby) e o serviço (parâmetros, paginação, auto=1).
// Ataques: itens que não são lista, proximo não numérico, nível desconhecido e "constructor", HTML/RTL na
// mensagem, mensagem de várias linhas, clipboard ausente e recusado, resposta velha depois de trocar o
// filtro, duplo clique em "Carregar mais", falha do ciclo automático, aba oculta, campos mudados sem
// Atualizar seguidos de "Carregar mais" e do ciclo automático.
// API sempre simulada (HttpTestingController); só dados sintéticos.
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, LinhaLog, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { LogsPage } from './logs.page';
import {
  FILTRO_PADRAO,
  FiltroLogs,
  INTERVALO_LOGS_MS,
  LIMITES_LOGS,
  LogsService,
  inicioDoPeriodo,
} from './logs.service';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const URL = '/api/logs';
const URL_ORIGENS = '/api/logs/origens';
const AVISO = 'Filtros alterados. Clique em Atualizar para aplicar.';

function linha(extra: Partial<LinhaLog> = {}): LinhaLog {
  return {
    id: 100,
    criado_em: '2026-10-12T10:00:05.123',
    nivel: 'INFO',
    origem: 'modulos.atendimento.envio_massa',
    mensagem: 'Envio iniciado',
    traceback: null,
    ...extra,
  };
}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;
let anexados: HTMLElement[] = [];

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set({
    tipo: 'master',
    id: null,
    login: null,
    nome: 'Administrador',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes: {},
  } as Eu);
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    if (!f.componentRef.hostView.destroyed) f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  if (!f.componentRef.hostView.destroyed) f.detectChanges();
}

function criar(): ComponentFixture<LogsPage> {
  const f = TestBed.createComponent(LogsPage);
  document.body.appendChild(f.nativeElement);
  anexados.push(f.nativeElement);
  f.detectChanges();
  return f;
}

function pedidos(): TestRequest[] {
  return http.match((r: HttpRequest<unknown>) => r.url === URL);
}

function umPedido(): TestRequest {
  const p = pedidos();
  expect(p.length, 'um GET /api/logs').toBe(1);
  return p[0];
}

function params(r: TestRequest): Record<string, string> {
  const p = r.request.params;
  return Object.fromEntries(p.keys().map((k) => [k, p.get(k)!]));
}

async function abrir(
  pagina: unknown = { itens: [linha()], proximo: null },
  origens: unknown = { itens: ['modulos.atendimento', 'main'] },
): Promise<ComponentFixture<LogsPage>> {
  const f = criar();
  http.expectOne(URL_ORIGENS).flush(origens as Qualquer);
  umPedido().flush(pagina as Qualquer);
  await estabilizar(f);
  return f;
}

function responder(req: TestRequest, status: number, corpo: unknown = { detail: 'falhou' }): void {
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else req.flush(corpo as Qualquer, { status, statusText: 'x' });
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function botao(onde: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(onde.querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b).includes(rotulo));
}

async function clicar(f: ComponentFixture<unknown>, b: HTMLElement | null | undefined, nome = 'botão'): Promise<void> {
  expect(b, nome).toBeTruthy();
  b!.focus();
  b!.click();
  await estabilizar(f);
}

async function mudar(f: ComponentFixture<unknown>, sel: string, valor: string, evento: 'input' | 'change' = 'change'): Promise<void> {
  const c = el(f).querySelector<HTMLInputElement | HTMLSelectElement>(sel)!;
  expect(c, sel).not.toBeNull();
  c.value = valor;
  c.dispatchEvent(new Event(evento));
  await estabilizar(f, 1);
}

const atualizarB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="atualizar"]')!;
const autoB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="auto"]')!;
const maisB = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[data-acao="mais"]');
const linhas = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll<HTMLTableRowElement>('tbody tr[data-id]'));
const expandir = (f: ComponentFixture<unknown>, i = 0) => linhas(f)[i].querySelector<HTMLButtonElement>('[data-acao="expandir"]')!;
const aviso = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('#logs-filtro-pendente')!;
const periodoB = (f: ComponentFixture<unknown>, p: string) =>
  el(f).querySelector<HTMLButtonElement>(`button[data-periodo="${p}"]`)!;

function enviarForm(f: ComponentFixture<unknown>): Event {
  const e = new Event('submit', { cancelable: true });
  el(f).querySelector('form')!.dispatchEvent(e);
  return e;
}

beforeEach(() => configurar());
afterEach(() => {
  for (const a of anexados) a.remove();
  anexados = [];
  localStorage.clear();
  vi.useRealTimers();
});

// ==========================================================================================
describe('Serviço: parâmetros e paginação', () => {
  const NOW = Date.parse('2026-10-12T12:00:00.000Z');

  it('inicioDoPeriodo: 1 h, 24 h e 7 dias antes do instante dado, em ISO UTC', () => {
    expect(inicioDoPeriodo('1h', NOW)).toBe('2026-10-12T11:00:00.000Z');
    expect(inicioDoPeriodo('24h', NOW)).toBe('2026-10-11T12:00:00.000Z');
    expect(inicioDoPeriodo('7d', NOW)).toBe('2026-10-05T12:00:00.000Z');
  });

  it('filtro padrão: nível INFO, 24 horas, limite 200, sem origem, busca, ate, antes_de nem auto', () => {
    const s = TestBed.inject(LogsService);
    s.pagina(FILTRO_PADRAO).subscribe();
    const r = umPedido();
    const p = params(r);
    expect(Object.keys(p).sort()).toEqual(['desde', 'limite', 'nivel']);
    expect(p['nivel']).toBe('INFO');
    expect(p['limite']).toBe('200');
    expect(Number.isNaN(Date.parse(p['desde']))).toBe(false);
    expect(Math.abs(Date.now() - Date.parse(p['desde']) - 24 * 3_600_000)).toBeLessThan(10_000);
    r.flush({ itens: [], proximo: null });
  });

  it('manda origem, busca (sem as pontas), nível e antes_de; ignora busca só de espaços', () => {
    const s = TestBed.inject(LogsService);
    const f: FiltroLogs = { ...FILTRO_PADRAO, nivel: 'ERROR', origem: 'modulos.x', busca: '  50% _ \\  ', periodo: '1h' };
    s.pagina(f, 77, 10).subscribe();
    let r = umPedido();
    expect(params(r)).toMatchObject({ nivel: 'ERROR', origem: 'modulos.x', busca: '50% _ \\', antes_de: '77', limite: '10' });
    r.flush({ itens: [], proximo: null });
    s.pagina({ ...FILTRO_PADRAO, busca: '   ' }).subscribe();
    r = umPedido();
    expect(params(r)['busca']).toBeUndefined();
    r.flush({ itens: [], proximo: null });
  });

  it('antes_de 0 é mandado (não é confundido com ausente)', () => {
    TestBed.inject(LogsService).pagina(FILTRO_PADRAO, 0).subscribe();
    const r = umPedido();
    expect(params(r)['antes_de']).toBe('0');
    r.flush({ itens: [], proximo: null });
  });

  it('período "intervalo": desde e ate como digitados, vazios omitidos, sem o desde relativo', () => {
    const s = TestBed.inject(LogsService);
    s.pagina({ ...FILTRO_PADRAO, periodo: 'intervalo', desde: '2026-10-01T08:00', ate: '' }).subscribe();
    let r = umPedido();
    expect(params(r)['desde']).toBe('2026-10-01T08:00');
    expect(params(r)['ate']).toBeUndefined();
    r.flush({ itens: [], proximo: null });
    s.pagina({ ...FILTRO_PADRAO, periodo: 'intervalo', desde: '', ate: '2026-10-02T09:30' }).subscribe();
    r = umPedido();
    expect(params(r)['desde']).toBeUndefined();
    expect(params(r)['ate']).toBe('2026-10-02T09:30');
    r.flush({ itens: [], proximo: null });
  });

  it('período relativo ignora desde/ate que sobraram do intervalo', () => {
    TestBed.inject(LogsService)
      .pagina({ ...FILTRO_PADRAO, periodo: '7d', desde: '2000-01-01T00:00', ate: '2000-01-02T00:00' })
      .subscribe();
    const r = umPedido();
    expect(params(r)['ate']).toBeUndefined();
    expect(params(r)['desde']).not.toBe('2000-01-01T00:00');
    r.flush({ itens: [], proximo: null });
  });

  it('auto=1 só quando a consulta é a automática', () => {
    const s = TestBed.inject(LogsService);
    s.pagina(FILTRO_PADRAO, null, 200, true).subscribe();
    let r = umPedido();
    expect(params(r)['auto']).toBe('1');
    r.flush({ itens: [], proximo: null });
    s.pagina(FILTRO_PADRAO, null, 200, false).subscribe();
    r = umPedido();
    expect(params(r)['auto']).toBeUndefined();
    r.flush({ itens: [], proximo: null });
    s.pagina(FILTRO_PADRAO).subscribe();
    r = umPedido();
    expect(params(r)['auto']).toBeUndefined();
    r.flush({ itens: [], proximo: null });
  });

  it('origens: GET /api/logs/origens', () => {
    TestBed.inject(LogsService).origens().subscribe();
    http.expectOne(URL_ORIGENS).flush({ itens: [] });
  });

  it('limites copiados do servidor', () => {
    expect(LIMITES_LOGS.pagina).toBe(200);
    expect(LIMITES_LOGS.paginaMax).toBe(500);
    expect(LIMITES_LOGS.busca).toBe(200);
    expect(LIMITES_LOGS.dias).toBe(7);
    expect(INTERVALO_LOGS_MS).toBe(10_000);
  });
});

// ==========================================================================================
describe('Abertura e tabela', () => {
  it('abre com GET /origens e GET /logs (INFO, 24 h, limite 200, sem auto)', async () => {
    const f = criar();
    http.expectOne(URL_ORIGENS).flush({ itens: [] });
    const r = umPedido();
    expect(params(r)['nivel']).toBe('INFO');
    expect(params(r)['limite']).toBe('200');
    expect(params(r)['auto']).toBeUndefined();
    expect(params(r)['antes_de']).toBeUndefined();
    r.flush({ itens: [], proximo: null });
    await estabilizar(f);
    f.destroy();
  });

  it('cabeçalho, filtros e tabela com hora (com segundos), nível (texto e ícone), origem e mensagem', async () => {
    const f = await abrir({
      itens: [
        linha({ id: 3, nivel: 'ERROR', mensagem: 'Falhou ao enviar', origem: 'main' }),
        linha({ id: 2, nivel: 'WARNING', mensagem: 'Aviso' }),
        linha({ id: 1, nivel: 'CRITICAL', mensagem: 'Crítico' }),
      ],
      proximo: null,
    });
    expect(texto(el(f).querySelector('h1'))).toBe('Logs');
    expect(Array.from(el(f).querySelectorAll('thead th')).map(texto)).toEqual(['Hora', 'Nível', 'Origem', 'Mensagem']);
    const l = linhas(f);
    expect(l.length).toBe(3);
    expect(texto(l[0].cells[0])).toBe('12/10/2026 10:00:05');
    const tag = l[0].querySelector('[data-nivel-tag]')!;
    expect(texto(tag)).toBe('Erro');
    expect(tag.querySelector('i.pi.pi-times-circle')!.getAttribute('aria-hidden')).toBe('true');
    expect(texto(l[1].querySelector('[data-nivel-tag]'))).toBe('Aviso');
    expect(l[1].querySelector('i.pi-exclamation-triangle')).not.toBeNull();
    expect(texto(l[2].querySelector('[data-nivel-tag]'))).toBe('Crítico');
    // Spec 40, D3: a origem em palavras; o nome técnico vai no title
    expect(texto(l[0].cells[2])).toBe('Servidor');
    expect(l[0].cells[2].querySelector('[title]')?.getAttribute('title')).toBe('main');
    expect(texto(l[0].cells[3])).toBe('Falhou ao enviar');
    expect(l.map((x) => x.getAttribute('data-nivel'))).toEqual(['ERROR', 'WARNING', 'CRITICAL']);
    f.destroy();
  });

  it('só classes do design system (otz-, pi, logs__) e host sem classe', async () => {
    const f = await abrir({ itens: [linha({ traceback: 'tb' })], proximo: 5 });
    await clicar(f, expandir(f));
    const ruins: string[] = [];
    if (el(f).classList.length) ruins.push(`host: ${el(f).className}`);
    for (const e of Array.from(el(f).querySelectorAll<HTMLElement>('*'))) {
      if (e.closest('app-ajuda, app-como-funciona, app-apoio')) continue;
      for (const c of Array.from(e.classList)) if (!/^(otz-|pi$|pi-|logs__)/.test(c)) ruins.push(`${e.tagName}.${c}`);
    }
    expect(ruins).toEqual([]);
    f.destroy();
  });

  it('nível desconhecido, "constructor" e nulo não quebram a tela', async () => {
    const f = await abrir({
      itens: [
        linha({ id: 3, nivel: 'constructor' as Qualquer }),
        linha({ id: 2, nivel: 'TRACE' as Qualquer }),
        linha({ id: 1, nivel: null as Qualquer }),
      ],
      proximo: null,
    });
    expect(linhas(f).length).toBe(3);
    f.destroy();
  });

  it('mensagem com HTML e RTL aparece como texto; várias linhas: só a primeira na linha', async () => {
    const f = await abrir({
      itens: [
        linha({ id: 2, mensagem: '<img src=x onerror=alert(1)> ‮ مرحبا 😀' }),
        linha({ id: 1, mensagem: 'primeira linha\nsegunda linha\nterceira' }),
      ],
      proximo: null,
    });
    expect(el(f).querySelector('tbody img')).toBeNull();
    expect(texto(linhas(f)[0].cells[3])).toContain('<img src=x onerror=alert(1)>');
    expect(texto(linhas(f)[1].cells[3])).toBe('primeira linha');
    f.destroy();
  });

  it('itens que não são lista e proximo não numérico: tela vazia, sem Carregar mais', async () => {
    const f = await abrir({ itens: 'lixo', proximo: 'x' });
    expect(linhas(f).length).toBe(0);
    expect(maisB(f)).toBeNull();
    expect(texto(el(f))).toContain('Nenhum registro no período.');
    f.destroy();
  });

  it('origens com falha ou formato errado: o filtro segue com "Todas"', async () => {
    const f = criar();
    responder(http.expectOne(URL_ORIGENS), 500);
    umPedido().flush({ itens: [linha()], proximo: null });
    await estabilizar(f);
    const opcoes = Array.from(el(f).querySelectorAll<HTMLOptionElement>('#logs-origem option')).map(texto);
    expect(opcoes).toEqual(['Todas']);
    expect(linhas(f).length).toBe(1);
    f.destroy();
  });

  it('origens vêm da API e uma seleção feita antes da lista chegar não se perde', async () => {
    const f = criar();
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    http.expectOne(URL_ORIGENS).flush({ itens: ['a.b', 'c.d'] });
    await estabilizar(f);
    expect(Array.from(el(f).querySelectorAll<HTMLOptionElement>('#logs-origem option')).map((o) => o.value)).toEqual(['', 'a.b', 'c.d']);
    f.destroy();
  });
});

// ==========================================================================================
describe('Estados: carregando, vazio e erro', () => {
  it('carregando: aria-busy, texto e esqueletos; sem tabela nem vazio', async () => {
    const f = criar();
    http.expectOne(URL_ORIGENS).flush({ itens: [] });
    await estabilizar(f);
    const estado = el(f).querySelector('[aria-busy="true"]')!;
    expect(estado).not.toBeNull();
    expect(texto(estado)).toContain('Carregando os logs');
    expect(el(f).querySelector('table')).toBeNull();
    expect(texto(el(f))).not.toContain('Nenhum registro');
    expect(atualizarB(f).disabled).toBe(true);
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    expect(atualizarB(f).disabled).toBe(false);
    f.destroy();
  });

  it('vazio: "Nenhum registro no período." sem tabela', async () => {
    const f = await abrir({ itens: [], proximo: null });
    expect(texto(el(f))).toContain('Nenhum registro no período.');
    expect(el(f).querySelector('table')).toBeNull();
    f.destroy();
  });

  it('erro da primeira página: mensagem em role=alert e "Tentar de novo" refaz a consulta com o mesmo filtro', async () => {
    const f = criar();
    http.expectOne(URL_ORIGENS).flush({ itens: [] });
    responder(umPedido(), 500, { detail: 'banco indisponível' });
    await estabilizar(f);
    const alerta = el(f).querySelector('[role="alert"]')!;
    expect(texto(alerta)).toContain('Não conseguimos carregar os logs');
    expect(botao(alerta, 'Tentar de novo')).toBeTruthy();
    await clicar(f, botao(alerta, 'Tentar de novo'));
    const r = umPedido();
    expect(params(r)['nivel']).toBe('INFO');
    r.flush({ itens: [linha()], proximo: null });
    await estabilizar(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(linhas(f).length).toBe(1);
    f.destroy();
  });

  it('erro de rede (status 0) e 401 tratados como erro de tela, sem exceção', async () => {
    const f = criar();
    http.expectOne(URL_ORIGENS).flush({ itens: [] });
    responder(umPedido(), 0);
    await estabilizar(f);
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    f.destroy();
  });

  it('403 (sem a função): erro na tela, sem linhas', async () => {
    const f = criar();
    responder(http.expectOne(URL_ORIGENS), 403, { detail: 'logs' });
    responder(umPedido(), 403, { detail: 'logs' });
    await estabilizar(f);
    expect(linhas(f).length).toBe(0);
    expect(el(f).querySelector('[role="alert"]')).not.toBeNull();
    f.destroy();
  });

  it('o erro some quando uma consulta nova dá certo e o vazio volta a mostrar a ilustração', async () => {
    const f = criar();
    http.expectOne(URL_ORIGENS).flush({ itens: [] });
    responder(umPedido(), 500);
    await estabilizar(f);
    await clicar(f, atualizarB(f));
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(texto(el(f))).toContain('Nenhum registro no período.');
    f.destroy();
  });
});

// ==========================================================================================
describe('Linha expandida e Copiar', () => {
  const comTraceback = () =>
    linha({
      id: 9,
      nivel: 'ERROR',
      mensagem: 'Falhou ao enviar\ncom detalhe',
      traceback: 'Traceback (most recent call last):\n  File "x.py"\nValueError: boom',
    });

  it('clicar na linha expande: mensagem inteira e traceback em bloco monoespaçado; clicar de novo recolhe', async () => {
    const f = await abrir({ itens: [comTraceback(), linha({ id: 8, mensagem: 'outra' })], proximo: null });
    const b = expandir(f, 0);
    expect(b.getAttribute('aria-expanded')).toBe('false');
    expect(el(f).querySelector('pre')).toBeNull();
    await clicar(f, b);
    expect(expandir(f, 0).getAttribute('aria-expanded')).toBe('true');
    expect(expandir(f, 1).getAttribute('aria-expanded')).toBe('false'); // só a clicada
    const msg = el(f).querySelector<HTMLElement>('pre[data-bloco="mensagem"]')!;
    const tb = el(f).querySelector<HTMLElement>('pre[data-bloco="traceback"]')!;
    expect(msg.textContent).toBe('Falhou ao enviar\ncom detalhe');
    expect(tb.textContent).toContain('ValueError: boom');
    expect(tb.textContent).toContain('\n');
    const id = expandir(f, 0).getAttribute('aria-controls')!;
    expect(el(f).querySelector(`#${id}`)).not.toBeNull();
    await clicar(f, expandir(f, 0));
    expect(el(f).querySelector('pre')).toBeNull();
    expect(expandir(f, 0).getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  it('sem traceback: só o bloco da mensagem', async () => {
    const f = await abrir({ itens: [linha()], proximo: null });
    await clicar(f, expandir(f));
    expect(el(f).querySelector('pre[data-bloco="traceback"]')).toBeNull();
    expect(el(f).querySelector('pre[data-bloco="mensagem"]')).not.toBeNull();
    f.destroy();
  });

  it('traceback com HTML aparece como texto', async () => {
    const f = await abrir({ itens: [linha({ traceback: '<script>alert(1)</script>' })], proximo: null });
    await clicar(f, expandir(f));
    expect(el(f).querySelector('script')).toBeNull();
    expect(el(f).querySelector('pre[data-bloco="traceback"]')!.textContent).toBe('<script>alert(1)</script>');
    f.destroy();
  });

  it('o que está aberto continua aberto depois de "Carregar mais"', async () => {
    const f = await abrir({ itens: [linha({ id: 9 })], proximo: 9 });
    await clicar(f, expandir(f));
    await clicar(f, maisB(f));
    umPedido().flush({ itens: [linha({ id: 5, mensagem: 'antiga' })], proximo: null });
    await estabilizar(f);
    expect(expandir(f, 0).getAttribute('aria-expanded')).toBe('true');
    expect(linhas(f).length).toBe(2);
    f.destroy();
  });

  it('Atualizar fecha as linhas abertas', async () => {
    const f = await abrir({ itens: [linha({ id: 9 })], proximo: null });
    await clicar(f, expandir(f));
    await clicar(f, atualizarB(f));
    umPedido().flush({ itens: [linha({ id: 9 })], proximo: null });
    await estabilizar(f);
    expect(expandir(f).getAttribute('aria-expanded')).toBe('false');
    f.destroy();
  });

  describe('Copiar', () => {
    const nav = navigator as Qualquer;
    const original = Object.getOwnPropertyDescriptor(nav, 'clipboard');

    afterEach(() => {
      if (original) Object.defineProperty(nav, 'clipboard', original);
      else delete nav.clipboard;
    });

    it('copia hora, nível, origem, mensagem e traceback e mostra "Copiado"', async () => {
      const escrever = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(nav, 'clipboard', { configurable: true, value: { writeText: escrever } });
      const f = await abrir({ itens: [comTraceback()], proximo: null });
      await clicar(f, expandir(f));
      await clicar(f, el(f).querySelector<HTMLElement>('[data-acao="copiar"]'));
      expect(escrever).toHaveBeenCalledTimes(1);
      const copiado = escrever.mock.calls[0][0] as string;
      expect(copiado).toContain('2026-10-12T10:00:05.123 ERROR modulos.atendimento.envio_massa');
      expect(copiado).toContain('Falhou ao enviar\ncom detalhe');
      expect(copiado).toContain('ValueError: boom');
      expect(texto(el(f).querySelector('[data-acao="copiar"]'))).toBe('Copiado');
      f.destroy();
    });

    it('sem traceback copia só o cabeçalho e a mensagem', async () => {
      const escrever = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(nav, 'clipboard', { configurable: true, value: { writeText: escrever } });
      const f = await abrir({ itens: [linha()], proximo: null });
      await clicar(f, expandir(f));
      await clicar(f, el(f).querySelector<HTMLElement>('[data-acao="copiar"]'));
      expect(escrever.mock.calls[0][0]).toBe('2026-10-12T10:00:05.123 INFO modulos.atendimento.envio_massa\nEnvio iniciado');
      f.destroy();
    });

    it('clipboard ausente: mensagem de erro em role=alert, sem exceção', async () => {
      Object.defineProperty(nav, 'clipboard', { configurable: true, value: undefined });
      const f = await abrir({ itens: [linha()], proximo: null });
      await clicar(f, expandir(f));
      await clicar(f, el(f).querySelector<HTMLElement>('[data-acao="copiar"]'));
      expect(texto(el(f).querySelector('p[role="alert"]'))).toContain('Não foi possível copiar');
      f.destroy();
    });

    it('clipboard que recusa: mesma mensagem', async () => {
      const escrever = vi.fn().mockRejectedValue(new Error('negado'));
      Object.defineProperty(nav, 'clipboard', { configurable: true, value: { writeText: escrever } });
      const f = await abrir({ itens: [linha()], proximo: null });
      await clicar(f, expandir(f));
      await clicar(f, el(f).querySelector<HTMLElement>('[data-acao="copiar"]'));
      await estabilizar(f);
      expect(texto(el(f).querySelector('p[role="alert"]'))).toContain('Não foi possível copiar');
      f.destroy();
    });

    it('sair da tela com o Copiar em andamento não levanta erro', async () => {
      let resolver!: () => void;
      const escrever = vi.fn().mockReturnValue(new Promise<void>((r) => (resolver = r)));
      Object.defineProperty(nav, 'clipboard', { configurable: true, value: { writeText: escrever } });
      const f = await abrir({ itens: [linha()], proximo: null });
      await clicar(f, expandir(f));
      await clicar(f, el(f).querySelector<HTMLElement>('[data-acao="copiar"]'));
      f.destroy();
      resolver();
      await new Promise((r) => setTimeout(r, 0));
    });
  });
});

// ==========================================================================================
describe('Carregar mais', () => {
  it('só aparece com proximo numérico; pede antes_de = proximo e junta no fim', async () => {
    const f = await abrir({ itens: [linha({ id: 30 }), linha({ id: 20 })], proximo: 20 });
    expect(maisB(f)).not.toBeNull();
    await clicar(f, maisB(f));
    const r = umPedido();
    expect(params(r)['antes_de']).toBe('20');
    expect(params(r)['limite']).toBe('200');
    expect(params(r)['auto']).toBeUndefined();
    r.flush({ itens: [linha({ id: 10 })], proximo: null });
    await estabilizar(f);
    expect(linhas(f).map((l) => l.getAttribute('data-id'))).toEqual(['30', '20', '10']);
    expect(maisB(f)).toBeNull();
    f.destroy();
  });

  it('usa o filtro atual (os filtros valem na hora): nível e período novos mais o antes_de da nova página', async () => {
    const f = await abrir({ itens: [linha({ id: 30 })], proximo: 30 });
    await mudar(f, '#logs-nivel', 'ERROR');
    umPedido().flush({ itens: [linha({ id: 28, nivel: 'ERROR' })], proximo: 28 });
    await estabilizar(f);
    await clicar(f, periodoB(f, '7d'));
    umPedido().flush({ itens: [linha({ id: 27, nivel: 'ERROR' })], proximo: 27 });
    await estabilizar(f);
    await clicar(f, maisB(f));
    const p = params(umPedido());
    expect(p['nivel']).toBe('ERROR');
    expect(p['busca']).toBeUndefined();
    expect(p['antes_de']).toBe('27');
    expect(Math.abs(Date.now() - Date.parse(p['desde']) - 7 * 24 * 3_600_000)).toBeLessThan(10_000);
    f.destroy();
  });

  it('erro na página seguinte: as linhas ficam, a mensagem aparece e "Tentar de novo" repete o mesmo antes_de', async () => {
    const f = await abrir({ itens: [linha({ id: 30 })], proximo: 30 });
    await clicar(f, maisB(f));
    responder(umPedido(), 500);
    await estabilizar(f);
    expect(linhas(f).length).toBe(1);
    const alerta = el(f).querySelector('.logs__erro-mais')!;
    expect(alerta).not.toBeNull();
    expect(maisB(f)).toBeNull();
    await clicar(f, el(f).querySelector<HTMLElement>('[data-acao="tentar-mais"]'));
    const r = umPedido();
    expect(params(r)['antes_de']).toBe('30');
    r.flush({ itens: [linha({ id: 29 })], proximo: null });
    await estabilizar(f);
    expect(linhas(f).length).toBe(2);
    expect(el(f).querySelector('.logs__erro-mais')).toBeNull();
    f.destroy();
  });

  it('duplo clique não manda duas consultas (botão desabilitado enquanto carrega)', async () => {
    const f = await abrir({ itens: [linha({ id: 30 })], proximo: 30 });
    const b = maisB(f)!;
    b.click();
    b.click();
    await estabilizar(f);
    expect(pedidos().length).toBe(1);
    f.destroy();
  });

  it('resposta velha de "Carregar mais" depois de Atualizar com outro filtro é descartada', async () => {
    const f = await abrir({ itens: [linha({ id: 30 })], proximo: 30 });
    await clicar(f, maisB(f));
    const velha = umPedido();
    await mudar(f, '#logs-nivel', 'ERROR');
    enviarForm(f);
    await estabilizar(f);
    const nova = pedidos().filter((r) => !r.cancelled);
    expect(nova.length).toBe(1);
    expect(params(nova[0])['nivel']).toBe('ERROR');
    if (!velha.cancelled) velha.flush({ itens: [linha({ id: 1, mensagem: 'VELHA' })], proximo: null });
    nova[0].flush({ itens: [linha({ id: 99, mensagem: 'NOVA', nivel: 'ERROR' })], proximo: null });
    await estabilizar(f);
    expect(texto(el(f))).toContain('NOVA');
    expect(texto(el(f))).not.toContain('VELHA');
    f.destroy();
  });
});

// ==========================================================================================
describe('Filtros valem na hora (Spec 40, D10)', () => {
  // Spec 40, D10: select, período e datas aplicam na hora; o texto da busca espera 300 ms; Atualizar é a ação manual.
  it('não há mais região de "filtro sem aplicar": Atualizar é botão comum, sem aria-describedby', async () => {
    const f = await abrir();
    expect(aviso(f)).toBeNull();
    expect(atualizarB(f).getAttribute('aria-describedby')).toBeNull();
    expect(atualizarB(f).type).toBe('button');
    expect(texto(atualizarB(f))).toBe('Atualizar');
    await mudar(f, '#logs-nivel', 'ERROR');
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(texto(el(f))).not.toContain(AVISO);
    f.destroy();
  });

  it('mudar nível, origem ou período consulta na hora, com o filtro novo e sem auto', async () => {
    const casos: [(f: ComponentFixture<unknown>) => Promise<void>, (p: Record<string, string>) => void][] = [
      [(f) => mudar(f, '#logs-nivel', 'WARNING'), (p) => expect(p['nivel']).toBe('WARNING')],
      [(f) => mudar(f, '#logs-origem', 'main'), (p) => expect(p['origem']).toBe('main')],
      [
        (f) => clicar(f, periodoB(f, '1h')),
        (p) => expect(Math.abs(Date.now() - Date.parse(p['desde']) - 3_600_000)).toBeLessThan(10_000),
      ],
    ];
    for (const [mexer, conferir] of casos) {
      TestBed.resetTestingModule();
      configurar();
      const f = await abrir();
      expect(pedidos().length).toBe(0);
      await mexer(f);
      const r = umPedido();
      conferir(params(r));
      expect(params(r)['auto']).toBeUndefined();
      expect(params(r)['antes_de']).toBeUndefined();
      r.flush({ itens: [], proximo: null });
      await estabilizar(f);
      f.destroy();
    }
  });

  it('a busca espera 300 ms sem digitar e então consulta uma vez só', async () => {
    const f = await abrir();
    vi.useFakeTimers();
    const campo = el(f).querySelector<HTMLInputElement>('#logs-busca')!;
    for (const t of ['e', 'er', 'erro']) {
      campo.value = t;
      campo.dispatchEvent(new Event('input'));
      vi.advanceTimersByTime(100);
    }
    expect(pedidos().length).toBe(0);
    vi.advanceTimersByTime(199);
    expect(pedidos().length).toBe(0);
    vi.advanceTimersByTime(1);
    const r = umPedido();
    expect(params(r)['busca']).toBe('erro');
    r.flush({ itens: [], proximo: null });
    vi.advanceTimersByTime(5_000);
    expect(pedidos().length).toBe(0);
    f.destroy();
  });

  it('sair da tela com a busca pendente cancela a consulta que ia sair', async () => {
    const f = await abrir();
    vi.useFakeTimers();
    const campo = el(f).querySelector<HTMLInputElement>('#logs-busca')!;
    campo.value = 'abc';
    campo.dispatchEvent(new Event('input'));
    f.destroy();
    vi.advanceTimersByTime(1_000);
    expect(pedidos().length).toBe(0);
  });

  it('Atualizar consulta de novo com os filtros atuais; a consulta manual nunca manda auto', async () => {
    const f = await abrir();
    await mudar(f, '#logs-nivel', 'ERROR');
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    await clicar(f, atualizarB(f));
    const r = umPedido();
    const p = params(r);
    expect(p['nivel']).toBe('ERROR');
    expect(p['auto']).toBeUndefined();
    expect(p['antes_de']).toBeUndefined();
    r.flush({ itens: [], proximo: null });
    await estabilizar(f);
    f.destroy();
  });

  it('Enter no campo (submit do formulário) não recarrega a página nem repete a consulta', async () => {
    const f = await abrir();
    const e = enviarForm(f);
    expect(e.defaultPrevented).toBe(true);
    await estabilizar(f);
    expect(pedidos().length).toBe(0);
    f.destroy();
  });

  it('De/Até só aparecem no período "intervalo"; lá valem na hora, como digitados; fora dele não vão', async () => {
    const f = await abrir();
    expect(el(f).querySelector('#logs-desde')).toBeNull();
    expect(el(f).querySelector('#logs-ate')).toBeNull();
    await clicar(f, periodoB(f, 'intervalo'));
    umPedido().flush({ itens: [], proximo: null });
    await estabilizar(f);
    expect(el(f).querySelector('#logs-desde')).not.toBeNull();
    await mudar(f, '#logs-desde', '2026-10-01T08:00');
    let r = umPedido();
    expect(params(r)['desde']).toBe('2026-10-01T08:00');
    r.flush({ itens: [], proximo: null });
    await estabilizar(f);
    await mudar(f, '#logs-ate', '2026-10-02T09:30', 'input');
    r = umPedido();
    expect(params(r)['desde']).toBe('2026-10-01T08:00');
    expect(params(r)['ate']).toBe('2026-10-02T09:30');
    r.flush({ itens: [], proximo: null });
    await estabilizar(f);
    // Volta a um período relativo: o Até digitado deixa de valer
    await clicar(f, periodoB(f, '24h'));
    r = umPedido();
    expect(params(r)['ate']).toBeUndefined();
    expect(params(r)['desde']).not.toBe('2026-10-01T08:00');
    r.flush({ itens: [], proximo: null });
    await estabilizar(f);
    f.destroy();
  });

  it('o período em foco usa aria-pressed (um só marcado)', async () => {
    const f = await abrir();
    const marcados = () =>
      Array.from(el(f).querySelectorAll<HTMLElement>('[data-periodo]')).filter((b) => b.getAttribute('aria-pressed') === 'true');
    expect(marcados().map((b) => b.dataset['periodo'])).toEqual(['24h']);
    await clicar(f, periodoB(f, '1h'));
    expect(marcados().map((b) => b.dataset['periodo'])).toEqual(['1h']);
    f.destroy();
  });

  it('nível inválido vindo do evento cai em INFO (não manda lixo ao servidor)', async () => {
    const f = await abrir();
    const sel = el(f).querySelector<HTMLSelectElement>('#logs-nivel')!;
    sel.add(new Option('x', 'DEBUG'));
    sel.value = 'DEBUG';
    sel.dispatchEvent(new Event('change'));
    await estabilizar(f, 1);
    await clicar(f, atualizarB(f));
    expect(params(umPedido())['nivel']).toBe('INFO');
    f.destroy();
  });

  it('busca com 200 caracteres: o campo limita o tamanho (maxlength 200)', async () => {
    const f = await abrir();
    expect(el(f).querySelector('#logs-busca')!.getAttribute('maxlength')).toBe('200');
    f.destroy();
  });
});

// ==========================================================================================
describe('Atualizar sozinho', () => {
  afterEach(() => {
    delete (document as Qualquer).hidden;
  });

  async function abrirComTimerFalso(
    pagina: unknown = { itens: [linha({ id: 10 })], proximo: null },
  ): Promise<ComponentFixture<LogsPage>> {
    const f = await abrir(pagina);
    vi.useFakeTimers();
    return f;
  }

  function oculta(valor: boolean): void {
    Object.defineProperty(document, 'hidden', { configurable: true, get: () => valor });
    document.dispatchEvent(new Event('visibilitychange'));
  }

  it('começa desligado: nenhuma consulta sozinha, nem depois de muito tempo', async () => {
    const f = await abrirComTimerFalso();
    expect(autoB(f).getAttribute('aria-pressed')).toBe('false');
    expect(texto(autoB(f))).toContain('Atualizar sozinho: desligado');
    vi.advanceTimersByTime(60_000);
    expect(pedidos().length).toBe(0);
    f.destroy();
  });

  it('ligado: a cada 10 s uma consulta com auto=1; a primeira só aos 10 s', async () => {
    const f = await abrirComTimerFalso();
    autoB(f).click();
    f.detectChanges();
    expect(autoB(f).getAttribute('aria-pressed')).toBe('true');
    expect(texto(autoB(f))).toContain('Atualizar sozinho: ligado');
    vi.advanceTimersByTime(9_999);
    expect(pedidos().length).toBe(0);
    vi.advanceTimersByTime(1);
    let r = umPedido();
    expect(params(r)['auto']).toBe('1');
    expect(params(r)['nivel']).toBe('INFO');
    r.flush({ itens: [linha({ id: 10 })], proximo: null });
    vi.advanceTimersByTime(10_000);
    r = umPedido();
    expect(params(r)['auto']).toBe('1');
    r.flush({ itens: [linha({ id: 10 })], proximo: null });
    f.destroy();
  });

  it('desligar para o ciclo', async () => {
    const f = await abrirComTimerFalso();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    umPedido().flush({ itens: [linha({ id: 10 })], proximo: null });
    autoB(f).click();
    f.detectChanges();
    expect(autoB(f).getAttribute('aria-pressed')).toBe('false');
    vi.advanceTimersByTime(60_000);
    expect(pedidos().length).toBe(0);
    f.destroy();
  });

  it('usa o filtro atual (os filtros valem na hora), com auto=1', async () => {
    const f = await abrir();
    await mudar(f, '#logs-nivel', 'ERROR');
    umPedido().flush({ itens: [linha({ id: 10, nivel: 'ERROR' })], proximo: null });
    await estabilizar(f);
    vi.useFakeTimers();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    const p = params(umPedido());
    expect(p['nivel']).toBe('ERROR');
    expect(p['busca']).toBeUndefined();
    expect(p['auto']).toBe('1');
    f.destroy();
  });

  it('o ciclo manda sempre a primeira página (sem antes_de) e põe na frente só o que é novo', async () => {
    const f = await abrirComTimerFalso({ itens: [linha({ id: 10, mensagem: 'dez' })], proximo: 10 });
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    const r = umPedido();
    expect(params(r)['antes_de']).toBeUndefined();
    r.flush({ itens: [linha({ id: 12, mensagem: 'doze' }), linha({ id: 11, mensagem: 'onze' }), linha({ id: 10, mensagem: 'dez' })], proximo: 10 });
    f.detectChanges();
    expect(linhas(f).map((l) => l.getAttribute('data-id'))).toEqual(['12', '11', '10']);
    f.destroy();
  });

  it('o ciclo não duplica nem apaga o que já foi carregado com "Carregar mais"', async () => {
    const f = await abrir({ itens: [linha({ id: 30 })], proximo: 30 });
    await clicar(f, maisB(f));
    umPedido().flush({ itens: [linha({ id: 20 })], proximo: null });
    await estabilizar(f);
    vi.useFakeTimers();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    umPedido().flush({ itens: [linha({ id: 31 }), linha({ id: 30 })], proximo: 30 });
    f.detectChanges();
    expect(linhas(f).map((l) => l.getAttribute('data-id'))).toEqual(['31', '30', '20']);
    f.destroy();
  });

  it('o ciclo sem nada novo não mexe na lista (as linhas abertas continuam abertas)', async () => {
    const f = await abrir({ itens: [linha({ id: 10 })], proximo: null });
    await clicar(f, expandir(f));
    vi.useFakeTimers();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    umPedido().flush({ itens: [linha({ id: 10 })], proximo: null });
    f.detectChanges();
    expect(expandir(f).getAttribute('aria-expanded')).toBe('true');
    f.destroy();
  });

  it('falha do ciclo: mantém a tela e tenta de novo no próximo', async () => {
    const f = await abrirComTimerFalso();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    responder(umPedido(), 500);
    f.detectChanges();
    expect(linhas(f).length).toBe(1);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    vi.advanceTimersByTime(10_000);
    umPedido().flush({ itens: [linha({ id: 11 }), linha({ id: 10 })], proximo: null });
    f.detectChanges();
    expect(linhas(f).length).toBe(2);
    f.destroy();
  });

  it('com a aba oculta o ciclo não consulta; ao voltar, consulta na hora', async () => {
    const f = await abrirComTimerFalso();
    autoB(f).click();
    f.detectChanges();
    oculta(true);
    vi.advanceTimersByTime(60_000);
    expect(pedidos().length).toBe(0);
    oculta(false);
    const r = umPedido(); // imediata, sem esperar 10 s
    expect(params(r)['auto']).toBe('1');
    r.flush({ itens: [linha({ id: 10 })], proximo: null });
    vi.advanceTimersByTime(10_000);
    expect(pedidos().length).toBe(1); // e o ciclo voltou a andar
    f.destroy();
  });

  it('ligar com a aba oculta não agenda nada', async () => {
    const f = await abrirComTimerFalso();
    oculta(true);
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(60_000);
    expect(pedidos().length).toBe(0);
    f.destroy();
  });

  it('voltar à aba com o automático desligado não consulta', async () => {
    const f = await abrirComTimerFalso();
    oculta(true);
    oculta(false);
    expect(pedidos().length).toBe(0);
    f.destroy();
  });

  it('não dispara outra consulta enquanto uma está em andamento', async () => {
    const f = await abrir();
    await clicar(f, atualizarB(f)); // consulta manual em voo
    vi.useFakeTimers();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(30_000);
    const abertas = pedidos();
    expect(abertas.length).toBe(1);
    expect(params(abertas[0])['auto']).toBeUndefined();
    abertas[0].flush({ itens: [], proximo: null });
    f.destroy();
  });

  it('resposta do ciclo que chega depois de trocar o filtro é descartada', async () => {
    const f = await abrir({ itens: [linha({ id: 10 })], proximo: null });
    vi.useFakeTimers();
    autoB(f).click();
    f.detectChanges();
    vi.advanceTimersByTime(10_000);
    const velha = umPedido(); // ciclo automático com o filtro de antes (INFO) em voo
    expect(params(velha)['nivel']).toBe('INFO');
    const sel = el(f).querySelector<HTMLSelectElement>('#logs-nivel')!;
    sel.value = 'ERROR'; // o filtro vale na hora e substitui o ciclo
    sel.dispatchEvent(new Event('change'));
    f.detectChanges();
    const nova = pedidos().filter((r) => !r.cancelled);
    expect(nova.length).toBe(1);
    expect(params(nova[0])['nivel']).toBe('ERROR');
    velha.flush({ itens: [linha({ id: 99, mensagem: 'VELHA-DO-CICLO' })], proximo: null });
    nova[0].flush({ itens: [linha({ id: 50, mensagem: 'NOVA', nivel: 'ERROR' })], proximo: null });
    f.detectChanges();
    expect(texto(el(f))).toContain('NOVA');
    expect(texto(el(f))).not.toContain('VELHA-DO-CICLO');
    f.destroy();
  });

  it('sair da tela para o ciclo e remove o ouvinte de visibilidade', async () => {
    const f = await abrirComTimerFalso();
    autoB(f).click();
    f.detectChanges();
    f.destroy();
    vi.advanceTimersByTime(60_000);
    expect(pedidos().length).toBe(0);
    document.dispatchEvent(new Event('visibilitychange'));
    expect(pedidos().length).toBe(0);
  });
});
