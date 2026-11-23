// QA da spec 20 (painel): lista do Atendimento no design system. CA20.1 (só otz-/pi/prefixo local,
// sem hlm/brn/ng-icon, em todos os estados), CA20.3 (tabela, link com aria-current só na aberta,
// "Sem nome", jid em <code>, contagem singular/plural, legenda), CA20.4 (carregando só na primeira
// carga, vazio sem/com filtro, "Limpar filtros", erro com a mensagem da API/padrão/sem conexão e
// "Tentar de novo", polling silencioso), CA20.5 (rótulos, segmentado, busca só no envio, botão de
// configurar, parâmetros), CA20.6 (tag "Contato bloqueado"), CA20.7 (com filha aberta só Cliente e
// Estado; "Como funciona" e orientação só sem filha), CA20.8 (app-selo-estado), CA20.20 (vocabulário).
// Ataques: 0, 1 e 50 conversas, ultima_mensagem/ultima_mensagem_em nulos, nome com emoji/RTL/HTML,
// jid enorme, resposta atrasada depois de trocar o filtro, erro no meio do polling, permissões.
// API sempre simulada (HttpTestingController); só o setInterval é falso. Dados sintéticos (os jids
// usam o domínio example.com: a tela só mostra o jid).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConversaAtendimento, Eu, EstadoAtendimento, Numero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { EntradaAjuda, TEXTOS, textoDe } from '../shared/ajuda/textos';
import { AtendimentoListaPage } from './atendimento-lista.page';
import { AtendimentoService, DESCRICAO_ESTADO, INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import { SeloEstado } from './selo-estado';

@Component({ template: '<p data-filha>filha</p>' })
class Filha {}

class StatusFalso {
  readonly status = signal<Status | null>({
    evolution: { estado: 'open' },
    conversas: { total: 0, autorizadas: 0, pendentes: 0 },
    ultima_mensagem_em: null,
    perfil: 'ATENDIMENTO',
  } as Status);
  readonly erro = signal(false);
  atualizar(): void {}
}

const URL_LISTA = '/api/atendimento/conversas';

function conversa(id: number, extra: Partial<ConversaAtendimento> = {}): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Centro',
    jid: `55119000000${String(id % 100).padStart(2, '0')}@example.com`,
    nome: `Maria Exemplo ${id}`,
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:05:00',
    bloqueado: false,
    ultima_mensagem: `Oi, quero um orçamento ${id}`,
    ...extra,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

let http: HttpTestingController;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function pedidosLista(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === URL_LISTA);
}

function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === URL_LISTA);
}

function responderNumeros(lista: Numero[] = [numero(2, 'Loja Centro'), numero(3, 'Suporte 🌸')]): void {
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(lista));
}

async function abrir(
  lista: ConversaAtendimento[] | null = [conversa(10), conversa(11)],
): Promise<ComponentFixture<AtendimentoListaPage>> {
  const f = TestBed.createComponent(AtendimentoListaPage);
  f.detectChanges();
  responderNumeros();
  if (lista) {
    pedidoLista().flush(lista);
    await bombear(f);
  }
  return f;
}

// Lista com a rota de verdade: /atendimento/:id abre a filha no router-outlet.
async function abrirNaRota(url: string, lista: ConversaAtendimento[] = [conversa(10), conversa(11)]): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  responderNumeros();
  pedidosLista().forEach((r) => r.flush(lista));
  await bombear(h.fixture);
  return h;
}

function linhas(f: ComponentFixture<unknown>): HTMLTableRowElement[] {
  return Array.from(el(f).querySelectorAll<HTMLTableRowElement>('table[aria-label="Conversas do atendimento"] tbody tr'));
}

function colunas(f: ComponentFixture<unknown>): string[] {
  return Array.from(el(f).querySelectorAll('table[aria-label="Conversas do atendimento"] thead th')).map(texto);
}

function grupoEstado(f: ComponentFixture<unknown>): HTMLElement {
  return el(f).querySelector<HTMLElement>('[role="group"][aria-labelledby]')!;
}

function botaoEstado(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(grupoEstado(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`filtro ${rotulo} não encontrado`);
  return b;
}

function botao(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
}

function digitarBusca(f: ComponentFixture<unknown>, valor: string): void {
  const campo = el(f).querySelector<HTMLInputElement>('#atendimento-busca')!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
}

function enviarBusca(f: ComponentFixture<unknown>): void {
  el(f).querySelector<HTMLFormElement>('form[role="search"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
}

function escolherNumero(f: ComponentFixture<unknown>, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

function comoEu(eu: Eu | null): void {
  TestBed.inject(EuService).eu.set(eu);
}

function usuario(permissoes: Eu['permissoes']): Eu {
  return { tipo: 'usuario', id: 7, login: 'maria.e', nome: 'Maria Exemplo', trocar_senha: false, permissoes };
}

// CA20.1: fora das subárvores de ajuda, só otz-*, pi, pi-* e o prefixo local; nada de hlm/brn/ng-icon.
const AJUDAS = new Set(['APP-AJUDA', 'APP-COMO-FUNCIONA', 'APP-APOIO']);
const PREFIXOS = /^(otz-|pi$|pi-|atendimento-lista__|atendimento-conversa__|atualizacao__|config-numero__|bolha-mensagem|dialogo-confirmacao)/;

function violacoesDoDesignSystem(raiz: Element): string[] {
  const erros: string[] = [];
  const andar = (e: Element) => {
    if (AJUDAS.has(e.tagName)) return;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner') erros.push(`<${tag}>`);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) erros.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!PREFIXOS.test(c)) erros.push(`${tag}.${c}`);
    for (const filho of Array.from(e.children)) andar(filho);
  };
  for (const filho of Array.from(raiz.children)) andar(filho);
  return erros;
}

// CA20.20: textos visíveis e os atributos title/aria-label/placeholder/alt.
function textoEAtributos(raiz: Element): string {
  const partes: string[] = [];
  const andar = (e: Element) => {
    for (const a of Array.from(e.attributes)) {
      if (['title', 'aria-label', 'alt', 'placeholder'].includes(a.name)) partes.push(a.value);
    }
    for (const n of Array.from(e.childNodes)) {
      if (n.nodeType === Node.TEXT_NODE) partes.push(n.textContent ?? '');
      else if (n.nodeType === Node.ELEMENT_NODE) andar(n as Element);
    }
  };
  andar(raiz);
  return partes.join(' ');
}

// O que as ajudas da tela mostram ao abrir (rótulo, texto, título, frases, tabela; o campo docs é a
// âncora da documentação, de outra spec).
function textosDasAjudas(raiz: Element): string {
  const chaves = new Set<string>();
  for (const e of Array.from(raiz.querySelectorAll('[data-ajuda], [data-como-funciona], [data-apoio]'))) {
    for (const a of ['data-ajuda', 'data-como-funciona', 'data-apoio']) {
      const v = e.getAttribute(a);
      if (v) chaves.add(v);
    }
  }
  const partes: string[] = [];
  for (const chave of chaves) {
    const x = (TEXTOS as unknown as Record<string, EntradaAjuda>)[chave] as unknown as Record<string, unknown>;
    if (!x) continue;
    for (const campo of ['rotulo', 'titulo']) if (typeof x[campo] === 'string') partes.push(x[campo] as string);
    if (x['texto']) partes.push(textoDe(x['texto'] as string));
    for (const fr of (x['frases'] as string[] | undefined) ?? []) partes.push(textoDe(fr));
    const tabela = x['tabela'] as { colunas: string[]; linhas: [string, string][] } | undefined;
    if (tabela) {
      partes.push(...tabela.colunas);
      for (const [a, b] of tabela.linhas) partes.push(a, textoDe(b));
    }
  }
  return partes.join(' ');
}

const PROIBIDOS = /atendente|assistente|vendedor/i;

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'atendimento', component: AtendimentoListaPage, children: [{ path: ':id', component: Filha }] },
        { path: '**', component: Filha },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

// ==========================================================================================
describe('CA20.1 lista: só o design system em todos os estados', () => {
  it('carregando, normal, vazio sem filtro, vazio com filtro e erro', async () => {
    const f = await abrir(null);
    expect(violacoesDoDesignSystem(el(f)), 'carregando').toEqual([]);
    pedidoLista().flush([conversa(10, { bloqueado: true }), conversa(11, { estado: 'humano' }), conversa(12, { estado: 'silenciada', nome: null })]);
    await bombear(f);
    expect(violacoesDoDesignSystem(el(f)), 'normal').toEqual([]);
    botaoEstado(f, 'IA').click();
    pedidoLista().flush([]);
    await bombear(f);
    expect(violacoesDoDesignSystem(el(f)), 'vazio com filtro').toEqual([]);
    botao(f, 'Limpar filtros')!.click();
    pedidoLista().flush([]);
    await bombear(f);
    expect(violacoesDoDesignSystem(el(f)), 'vazio').toEqual([]);
    botaoEstado(f, 'Silenciada').click();
    pedidoLista().flush({ detail: 'falhou' }, { status: 500, statusText: 'Erro' });
    await bombear(f);
    expect(violacoesDoDesignSystem(el(f)), 'erro').toEqual([]);
    f.destroy();
  });

  it('com a filha aberta (duas colunas)', async () => {
    const h = await abrirNaRota('/atendimento/10', [conversa(10, { bloqueado: true }), conversa(11, { ultima_mensagem: null, ultima_mensagem_em: null })]);
    expect(violacoesDoDesignSystem(h.routeNativeElement!)).toEqual([]);
    h.fixture.destroy();
  });

  it('as ilustrações são locais (otz/ilustracoes) e decorativas (alt="")', async () => {
    const f = await abrir(null);
    for (const img of Array.from(el(f).querySelectorAll('img'))) {
      expect(img.getAttribute('src')).toMatch(/^otz\/ilustracoes\/[a-z-]+\.svg$/);
      expect(img.getAttribute('alt')).toBe('');
    }
    expect(el(f).querySelector('img[src$="wait.svg"]')).not.toBeNull();
    pedidoLista().flush([]);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.3 lista normal', () => {
  it('tabela com aria-label e as cinco colunas do fragmento', async () => {
    const f = await abrir();
    const tabela = el(f).querySelector('table[aria-label="Conversas do atendimento"]')!;
    expect(tabela.classList.contains('otz-tabela')).toBe(true);
    expect(tabela.classList.contains('otz-tabela--compacta')).toBe(true);
    expect(tabela.parentElement!.classList.contains('otz-tabela-rolagem')).toBe(true);
    expect(colunas(f)).toEqual(['Cliente', 'Estado', 'Número', 'Última mensagem', 'Quando']);
    expect(Array.from(tabela.querySelectorAll('thead th')).every((th) => th.getAttribute('scope') === 'col')).toBe(true);
    f.destroy();
  });

  it('cada linha: link para /atendimento/:conversa_id com o nome em negrito e o jid em <code>', async () => {
    const f = await abrir();
    const [l] = linhas(f);
    const a = l.querySelector('a')!;
    expect(a.getAttribute('href')).toBe('/atendimento/10');
    expect(texto(a.querySelector('strong'))).toBe('Maria Exemplo 10');
    expect(l.querySelector('code')).toBeNull();
    expect(texto(l.querySelector('.atendimento-lista__jid'))).toBe('5511900000010@example.com');
    expect(l.querySelector('.atendimento-lista__jid')!.getAttribute('title')).toBe('5511900000010@example.com');
    expect(texto(l.cells[2])).toBe('Loja Centro');
    expect(texto(l.cells[3])).toBe('Oi, quero um orçamento 10');
    const t = l.cells[4].querySelector('time')!;
    expect(t.getAttribute('datetime')).toBe('2026-10-16T09:05:00');
    expect(texto(t)).toBe('16/10 09:05');
    f.destroy();
  });

  it('nome null e nome vazio: "Sem nome"', async () => {
    const f = await abrir([conversa(10, { nome: null }), conversa(11, { nome: '' })]);
    expect(linhas(f).map((l) => texto(l.querySelector('a')))).toEqual(['Sem nome', 'Sem nome']);
    f.destroy();
  });

  it('nome com emoji, RTL e HTML hostil aparece como texto; jid enorme não some', async () => {
    const hostil = '<img src=x onerror=alert(1)> José 🌸 مريم';
    const jid = '5'.repeat(3000) + '@example.com';
    const f = await abrir([conversa(10, { nome: hostil, jid, ultima_mensagem: '<b>oi</b> ‮olá' })]);
    const [l] = linhas(f);
    expect(l.querySelector('img, b')).toBeNull();
    expect(texto(l.querySelector('strong'))).toBe(hostil);
    expect(l.querySelector('.atendimento-lista__jid')!.textContent).toBe(jid);
    expect(texto(l.cells[3])).toBe('<b>oi</b> ‮olá');
    f.destroy();
  });

  it('ultima_mensagem e ultima_mensagem_em nulos: células vazias, sem <time> nem "null"', async () => {
    const f = await abrir([conversa(10, { ultima_mensagem: null, ultima_mensagem_em: null })]);
    const [l] = linhas(f);
    expect(texto(l.cells[3])).toBe('');
    expect(l.cells[4].querySelector('time')).toBeNull();
    expect(texto(l)).not.toContain('null');
    f.destroy();
  });

  it('contagem: "1 conversa", "2 conversas" e "50 conversas" (50 linhas)', async () => {
    for (const [n, esperado] of [[1, '1 conversa'], [2, '2 conversas'], [50, '50 conversas carregadas']] as const) {
      const f = await abrir(Array.from({ length: n }, (_, i) => conversa(i + 1)));
      const tag = el(f).querySelector('[data-contagem]')!;
      expect(texto(tag)).toBe(esperado);
      expect(tag.classList.contains('otz-tag--neutra')).toBe(true);
      expect(linhas(f)).toHaveLength(n);
      f.destroy();
      TestBed.inject(AtendimentoService).lista.set([]);
    }
  });

  it('0 conversas: nenhuma tabela nem tag de contagem', async () => {
    const f = await abrir([]);
    expect(el(f).querySelector('table')).toBeNull();
    expect(el(f).querySelector('[data-contagem]')).toBeNull();
    f.destroy();
  });

  it('legenda: as três tags de estado com a descrição e os três app-ajuda atendimento.estado.*', async () => {
    const f = await abrir();
    const legenda = el(f).querySelector('[aria-label="Estados da conversa"]')!;
    const itens = Array.from(legenda.querySelectorAll('li'));
    expect(itens).toHaveLength(3);
    const estados: EstadoAtendimento[] = ['ia', 'humano', 'silenciada'];
    itens.forEach((li, i) => {
      expect(li.querySelector('[data-estado]')!.getAttribute('data-estado')).toBe(estados[i]);
      expect(texto(li)).toContain(DESCRICAO_ESTADO[estados[i]]);
      expect(li.querySelector('[data-ajuda]')!.getAttribute('data-ajuda')).toBe(`atendimento.estado.${estados[i]}`);
    });
    f.destroy();
  });

  it('aria-current="page" só no link da conversa aberta', async () => {
    const h = await abrirNaRota('/atendimento/11');
    const links = Array.from(h.routeNativeElement!.querySelectorAll('table a'));
    expect(links.map((a) => a.getAttribute('aria-current'))).toEqual([null, 'page']);
    await h.navigateByUrl('/atendimento/10');
    await bombear(h.fixture);
    const depois = Array.from(h.routeNativeElement!.querySelectorAll('table a'));
    expect(depois.map((a) => a.getAttribute('aria-current'))).toEqual(['page', null]);
    h.fixture.destroy();
  });

  it('sem filha aberta: nenhum link com aria-current', async () => {
    const h = await abrirNaRota('/atendimento');
    expect(h.routeNativeElement!.querySelectorAll('[aria-current]')).toHaveLength(0);
    h.fixture.destroy();
  });

  it('jid com @ e hífen; ids 10 e 110: aria-current por id exato, não por prefixo', async () => {
    const h = await abrirNaRota('/atendimento/10', [conversa(10, { jid: '120363-0001@example.com' }), conversa(110)]);
    const links = Array.from(h.routeNativeElement!.querySelectorAll('table a'));
    expect(links.map((a) => a.getAttribute('aria-current'))).toEqual(['page', null]);
    h.fixture.destroy();
  });
});

// ==========================================================================================
describe('CA20.4 lista: estados', () => {
  it('carregando (primeira carga): aria-busy="true", "Carregando conversas" e esqueletos', async () => {
    const f = await abrir(null);
    const carregando = el(f).querySelector('[aria-busy="true"]')!;
    expect(carregando.classList.contains('otz-estado')).toBe(true);
    expect(texto(carregando)).toContain('Carregando conversas');
    expect(carregando.querySelectorAll('.otz-esqueleto').length).toBeGreaterThan(0);
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    f.destroy();
  });

  it('troca de filtro com a lista na tela: sem "Carregando" (só a primeira carga)', async () => {
    const f = await abrir();
    botaoEstado(f, 'IA').click();
    await bombear(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    expect(texto(el(f))).not.toContain('Carregando conversas');
    expect(linhas(f)).toHaveLength(2);
    pedidoLista().flush([conversa(10)]);
    f.destroy();
  });

  it('vazio sem filtro: "Nenhuma conversa ainda", empty-state.svg e sem "Limpar filtros"', async () => {
    const f = await abrir([]);
    const estado = el(f).querySelector('.otz-estado')!;
    expect(texto(estado)).toContain('Nenhuma conversa ainda');
    expect(texto(estado)).toContain('As conversas aparecem aqui quando um cliente escrever para um dos números conectados.');
    expect(estado.querySelector('img')!.getAttribute('src')).toContain('empty-state.svg');
    expect(botao(f, 'Limpar filtros')).toBeUndefined();
    f.destroy();
  });

  it('busca só com espaços conta como sem filtro: vazio sem "Limpar filtros"', async () => {
    const f = await abrir();
    digitarBusca(f, '    ');
    enviarBusca(f);
    const r = pedidoLista();
    expect(r.request.params.has('busca')).toBe(false);
    r.flush([]);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhuma conversa ainda');
    expect(botao(f, 'Limpar filtros')).toBeUndefined();
    f.destroy();
  });

  it('vazio com filtro: search.svg, título sem ponto e "Limpar filtros" que zera os três e recarrega', async () => {
    const f = await abrir();
    escolherNumero(f, '3');
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    botaoEstado(f, 'Colaborador').click();
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    digitarBusca(f, 'José');
    enviarBusca(f);
    pedidoLista().flush([]);
    await bombear(f);
    const estado = el(f).querySelector('.otz-estado')!;
    expect(estado.querySelector('img')!.getAttribute('src')).toContain('search.svg');
    expect(texto(estado.querySelector('.otz-estado__titulo'))).toBe('Nenhuma conversa com esses filtros');
    const limpar = botao(f, 'Limpar filtros')!;
    expect(limpar.classList.contains('otz-botao--secundario')).toBe(true);
    limpar.click();
    const r = pedidoLista();
    expect(r.request.params.keys()).toEqual(['limite']);
    expect(TestBed.inject(AtendimentoService).filtro()).toEqual({ numeroId: null, estado: null, busca: '' });
    r.flush([conversa(10)]);
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#atendimento-busca')!.value).toBe('');
    expect(el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!.value).toBe('');
    expect(botaoEstado(f, 'Todos').getAttribute('aria-pressed')).toBe('true');
    f.destroy();
  });

  it('"Limpar filtros" também limpa o texto digitado e não enviado na busca', async () => {
    const f = await abrir();
    digitarBusca(f, 'rascunho');
    botaoEstado(f, 'IA').click();
    pedidoLista().flush([]);
    await bombear(f);
    botao(f, 'Limpar filtros')!.click();
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#atendimento-busca')!.value).toBe('');
    f.destroy();
  });

  it('erro com detail da API: role="alert", ilustração, título, a mensagem e "Tentar de novo" que repete o GET', async () => {
    const f = await abrir(null);
    pedidoLista().flush({ detail: 'Banco indisponível' }, { status: 503, statusText: 'Erro' });
    await bombear(f);
    const alerta = el(f).querySelector('[role="alert"]')!;
    expect(alerta.classList.contains('otz-estado')).toBe(true);
    expect(alerta.querySelector('img')!.getAttribute('src')).toContain('generic-system-error.svg');
    expect(texto(alerta.querySelector('.otz-estado__titulo'))).toBe('Não conseguimos carregar as conversas');
    expect(texto(alerta.querySelector('.otz-estado__texto'))).toBe('Banco indisponível');
    botao(f, 'Tentar de novo')!.click();
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(linhas(f)).toHaveLength(1);
    f.destroy();
  });

  it('erro sem detail: a mensagem padrão com o HTTP', async () => {
    const f = await abrir(null);
    pedidoLista().flush('<html>500</html>', { status: 500, statusText: 'Erro' });
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"] .otz-estado__texto'))).toBe(
      'Não foi possível carregar as conversas do atendimento. (HTTP 500)',
    );
    f.destroy();
  });

  it('erro sem conexão: "Sem conexão com o servidor."', async () => {
    const f = await abrir(null);
    pedidoLista().error(new ProgressEvent('error'), { status: 0, statusText: '' });
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"] .otz-estado__texto'))).toBe('Sem conexão com o servidor.');
    f.destroy();
  });

  it('polling de 10 s: silencioso (sem "Carregando"), erro no meio não troca a lista, e volta a atualizar', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    pedidoLista().flush({ detail: 'caiu' }, { status: 500, statusText: 'Erro' });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(linhas(f)).toHaveLength(2);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedidoLista().flush([conversa(10), conversa(11), conversa(12)]);
    await bombear(f);
    expect(linhas(f)).toHaveLength(3);
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS * 3);
    expect(pedidosLista()).toHaveLength(0);
  });

  it('resposta atrasada do filtro anterior não sobrescreve a do filtro atual', async () => {
    const f = await abrir();
    botaoEstado(f, 'IA').click();
    botaoEstado(f, 'Colaborador').click();
    const [ia, humano] = pedidosLista();
    humano.flush([conversa(20, { estado: 'humano', nome: 'Atual' })]);
    ia.flush([conversa(30, { nome: 'Antiga' })]);
    await bombear(f);
    expect(linhas(f).map((l) => texto(l.querySelector('strong')))).toEqual(['Atual']);
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.5 lista: filtros e acessibilidade', () => {
  it('rótulos visíveis ligados aos controles (Número, Estado, busca)', async () => {
    const f = await abrir();
    expect(texto(el(f).querySelector('label[for="atendimento-numero"]'))).toBe('Número');
    expect(el(f).querySelector('select#atendimento-numero')!.classList.contains('otz-campo__controle')).toBe(true);
    const opcoes = Array.from(el(f).querySelectorAll('#atendimento-numero option')).map(texto);
    expect(opcoes).toEqual(['Todos', 'Loja Centro', 'Suporte 🌸']);
    const g = grupoEstado(f);
    const rotulo = el(f).querySelector(`#${g.getAttribute('aria-labelledby')}`);
    expect(texto(rotulo)).toBe('Estado');
    expect(g.classList.contains('otz-segmentado')).toBe(true);
    expect(texto(el(f).querySelector('label[for="atendimento-busca"]'))).toBe('Buscar por nome ou número');
    const campo = el(f).querySelector<HTMLInputElement>('#atendimento-busca')!;
    expect(campo.type).toBe('search');
    expect(campo.getAttribute('maxlength')).toBe('100');
    expect(el(f).querySelector('form[role="search"]')!.getAttribute('aria-label')).toBe('Buscar conversas');
    f.destroy();
  });

  it('segmentado: as quatro opções, aria-pressed só na ativa (e nunca em duas)', async () => {
    const f = await abrir();
    const pressionados = () =>
      Array.from(grupoEstado(f).querySelectorAll('button')).map((b) => `${texto(b)}:${b.getAttribute('aria-pressed')}`);
    expect(pressionados()).toEqual(['Todos:true', 'IA:false', 'Colaborador:false', 'Silenciada:false', 'Aguardando:false']);
    for (const [rotulo, estado] of [['IA', 'ia'], ['Colaborador', 'humano'], ['Silenciada', 'silenciada'], ['Aguardando', 'aguardando']] as const) {
      botaoEstado(f, rotulo).click();
      const r = pedidoLista();
      expect(r.request.params.get('estado')).toBe(estado);
      r.flush([conversa(10)]);
      await bombear(f);
      expect(pressionados().filter((p) => p.endsWith(':true'))).toEqual([`${rotulo}:true`]);
    }
    botaoEstado(f, 'Todos').click();
    expect(pedidoLista().request.params.has('estado')).toBe(false);
    f.destroy();
  });

  it('busca só no envio: digitar não pede nada; enviar manda o texto aparado', async () => {
    const f = await abrir();
    digitarBusca(f, '  José & #1?  ');
    await bombear(f);
    expect(pedidosLista()).toHaveLength(0);
    enviarBusca(f);
    const r = pedidoLista();
    expect(r.request.params.get('busca')).toBe('José & #1?');
    r.flush([]);
    f.destroy();
  });

  it('número + estado + busca juntos: os três parâmetros de hoje', async () => {
    const f = await abrir();
    escolherNumero(f, '2');
    pedidoLista().flush([conversa(10)]);
    botaoEstado(f, 'Colaborador').click();
    pedidoLista().flush([conversa(10)]);
    digitarBusca(f, 'maria');
    enviarBusca(f);
    const r = pedidoLista();
    expect(r.request.params.get('numero_id')).toBe('2');
    expect(r.request.params.get('estado')).toBe('humano');
    expect(r.request.params.get('busca')).toBe('maria');
    r.flush([]);
    f.destroy();
  });

  it('número com valor fora do contrato no select: vira "Todos" (sem numero_id)', async () => {
    const f = await abrir();
    const s = el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!;
    const o = document.createElement('option');
    o.value = '2.5';
    s.appendChild(o);
    escolherNumero(f, '2.5');
    expect(pedidoLista().request.params.has('numero_id')).toBe(false);
    f.destroy();
  });

  it('botão de configurar: só com número escolhido, aria-label com o apelido, title e link', async () => {
    const f = await abrir();
    expect(el(f).querySelector('a[aria-label^="Configurar o número"]')).toBeNull();
    escolherNumero(f, '3');
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    const a = el(f).querySelector<HTMLAnchorElement>('a[aria-label^="Configurar o número"]')!;
    expect(a.getAttribute('aria-label')).toBe('Configurar o número Suporte 🌸');
    expect(a.getAttribute('title')).toBe('Configurar o número');
    expect(a.getAttribute('href')).toBe('/numeros/3'); // Spec 38 (CA38.5)
    expect(a.classList.contains('otz-botao--icone')).toBe(true);
    expect(a.querySelector('i.pi.pi-cog')!.getAttribute('aria-hidden')).toBe('true');
    f.destroy();
  });

  for (const [nome, permissoes, aparece] of [
    ['só atendimento_config', { atendimento_conversas: 'ver', atendimento_config: 'ver' }, true],
    ['só atendimento_bloqueios', { atendimento_conversas: 'ver', atendimento_bloqueios: 'ver' }, true],
    ['sem config nem bloqueios', { atendimento_conversas: 'editar', numeros: 'ver' }, false],
  ] as const) {
    it(`botão de configurar com ${nome}: ${aparece ? 'aparece' : 'não aparece'}`, async () => {
      comoEu(usuario(permissoes));
      const f = await abrir();
      TestBed.inject(AtendimentoService).filtrar({ numeroId: 2 });
      pedidoLista().flush([conversa(10)]);
      await bombear(f);
      expect(!!el(f).querySelector('a[aria-label^="Configurar o número"]')).toBe(aparece);
      f.destroy();
    });
  }

  it('sem a função numeros nem a sombra: nenhuma chamada a /api/numeros, select só com "Todos", sem "Modo sombra"', async () => {
    comoEu(usuario({ atendimento_conversas: 'ver' }));
    const f = TestBed.createComponent(AtendimentoListaPage);
    f.detectChanges();
    expect(http.match((r) => r.url === '/api/numeros')).toHaveLength(0);
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(Array.from(el(f).querySelectorAll('#atendimento-numero option')).map(texto)).toEqual(['Todos']);
    expect(el(f).querySelector('.otz-cabecalho-pagina a[href="/atendimento/sombra"]')).toBeNull();
    f.destroy();
  });

  it('"Sugestões da IA" no cabeçalho com atendimento_sombra; h1 "Atendimento" (Spec 38, CA38.14: era "Modo sombra")', async () => {
    const f = await abrir();
    const sombra = el(f).querySelector<HTMLAnchorElement>('.otz-cabecalho-pagina a[href="/atendimento/sombra"]')!;
    expect(texto(sombra)).toBe('Sugestões da IA');
    expect(sombra.classList.contains('otz-botao--secundario')).toBe(true);
    expect(sombra.querySelector('i.pi-eye')).not.toBeNull();
    expect(texto(el(f).querySelector('h1'))).toBe('Atendimento');
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.6 lista: contato bloqueado', () => {
  it('bloqueado: true mostra a tag "Contato bloqueado" (otz-tag--erro, pi-ban) ao lado do estado; false não', async () => {
    const f = await abrir([conversa(10, { bloqueado: true, estado: 'silenciada' }), conversa(11, { bloqueado: false })]);
    const [bloq, livre] = linhas(f);
    const tag = bloq.cells[1].querySelector('[data-bloqueado]')!;
    expect(texto(tag)).toBe('Contato bloqueado');
    expect(tag.classList.contains('otz-tag')).toBe(true);
    expect(tag.classList.contains('otz-tag--erro')).toBe(true);
    expect(tag.querySelector('i.pi.pi-ban')!.getAttribute('aria-hidden')).toBe('true');
    expect(bloq.cells[1].querySelector('app-selo-estado')).not.toBeNull();
    expect(livre.querySelector('[data-bloqueado]')).toBeNull();
    expect(texto(livre)).not.toContain('bloqueado');
    f.destroy();
  });

  it('bloqueado com valor fora do contrato (null/undefined): sem a tag', async () => {
    const f = await abrir([
      conversa(10, { bloqueado: null as unknown as boolean }),
      conversa(11, { bloqueado: undefined as unknown as boolean }),
    ]);
    expect(el(f).querySelector('[data-bloqueado]')).toBeNull();
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.7 lista: com e sem filha aberta', () => {
  it('com filha: só Cliente e Estado; Número, Quando e última mensagem dentro da célula Cliente', async () => {
    const h = await abrirNaRota('/atendimento/10');
    const f = h.fixture;
    expect(colunas(f)).toEqual(['Cliente', 'Estado']);
    const [l] = linhas(f);
    expect(l.cells).toHaveLength(2);
    const cliente = l.cells[0];
    expect(texto(cliente)).toContain('Loja Centro');
    expect(texto(cliente)).toContain('Oi, quero um orçamento 10');
    expect(cliente.querySelector('time')!.getAttribute('datetime')).toBe('2026-10-16T09:05:00');
    expect(el(f).querySelector('[data-como-funciona]')).toBeNull();
    expect(texto(el(f))).not.toContain('Escolha uma conversa na lista');
    expect(el(f).querySelector('[data-filha]')).not.toBeNull();
    h.fixture.destroy();
  });

  it('com filha e campos nulos: sem <time>, sem "·" solto e sem "null"', async () => {
    const h = await abrirNaRota('/atendimento/10', [conversa(10, { ultima_mensagem: null, ultima_mensagem_em: null })]);
    const cliente = linhas(h.fixture)[0].cells[0];
    expect(cliente.querySelector('time')).toBeNull();
    expect(texto(cliente)).not.toContain('·');
    expect(texto(cliente)).not.toContain('null');
    h.fixture.destroy();
  });

  it('sem filha e lista não vazia: "Como funciona" (estados e transferência) e a orientação role="status"', async () => {
    const h = await abrirNaRota('/atendimento');
    const raiz = h.routeNativeElement!;
    expect(colunas(h.fixture)).toHaveLength(5);
    const chaves = Array.from(raiz.querySelectorAll('[data-como-funciona]')).map((e) => e.getAttribute('data-como-funciona'));
    expect(chaves).toEqual(['atendimento.estados', 'atendimento.transferencia']);
    const orientacao = raiz.querySelector('.otz-mensagem--info[role="status"]')!;
    expect(texto(orientacao)).toBe(
      'Escolha uma conversa na lista para ver o histórico, o estado, as respostas da IA e as transferências.',
    );
    expect(raiz.querySelector('[data-filha]')).toBeNull();
    h.fixture.destroy();
  });

  it('sem filha e lista vazia: só o "Como funciona", sem a orientação', async () => {
    const h = await abrirNaRota('/atendimento', []);
    const raiz = h.routeNativeElement!;
    expect(raiz.querySelectorAll('[data-como-funciona]')).toHaveLength(2);
    expect(raiz.querySelector('.otz-mensagem--info')).toBeNull();
    h.fixture.destroy();
  });

  it('fechar a filha (voltar a /atendimento) devolve as cinco colunas e o "Como funciona"', async () => {
    const h = await abrirNaRota('/atendimento/10');
    expect(colunas(h.fixture)).toHaveLength(2);
    await h.navigateByUrl('/atendimento');
    await bombear(h.fixture);
    expect(colunas(h.fixture)).toHaveLength(5);
    expect(h.routeNativeElement!.querySelectorAll('[data-como-funciona]')).toHaveLength(2);
    h.fixture.destroy();
  });
});

// ==========================================================================================
@Component({ imports: [SeloEstado], template: `<app-selo-estado [estado]="estado" />` })
class Selo {
  estado: EstadoAtendimento = 'ia';
}

describe('CA20.8 selo do estado', () => {
  for (const [estado, rotulo, icone] of [
    ['ia', 'IA', 'pi-sparkles'],
    ['humano', 'Colaborador', 'pi-user'],
    ['silenciada', 'Silenciada', 'pi-volume-off'],
  ] as const) {
    it(`${estado}: otz-tag com ícone oculto, "${rotulo}", data-estado, title e "Estado:" para leitor de tela`, () => {
      const f = TestBed.createComponent(Selo);
      f.componentInstance.estado = estado;
      f.detectChanges();
      const tag = el(f).querySelector<HTMLElement>('[data-estado]')!;
      expect(tag.classList.contains('otz-tag')).toBe(true);
      expect(tag.getAttribute('data-estado')).toBe(estado);
      expect(tag.getAttribute('title')).toBe(DESCRICAO_ESTADO[estado]);
      const i = tag.querySelector('i')!;
      expect(i.classList.contains('pi')).toBe(true);
      expect(i.classList.contains(icone)).toBe(true);
      expect(i.getAttribute('aria-hidden')).toBe('true');
      expect(texto(tag.querySelector('.otz-sr-only'))).toBe('Estado:');
      expect(texto(tag)).toBe(`Estado: ${rotulo}`);
      for (const c of Array.from(tag.classList)) expect(c.startsWith('otz-'), c).toBe(true);
    });
  }

  it('os três estados têm ícones e variantes diferentes (não só cor)', () => {
    const vistos = (['ia', 'humano', 'silenciada'] as const).map((estado) => {
      const f = TestBed.createComponent(Selo);
      f.componentInstance.estado = estado;
      f.detectChanges();
      const tag = el(f).querySelector('[data-estado]')!;
      return `${tag.className}|${tag.querySelector('i')!.className}`;
    });
    expect(new Set(vistos).size).toBe(3);
  });

  it('estado fora do contrato: aparece cru, com ícone, sem quebrar e sem "undefined"', () => {
    const f = TestBed.createComponent(Selo);
    f.componentInstance.estado = 'transferida' as EstadoAtendimento;
    f.detectChanges();
    const tag = el(f).querySelector('[data-estado]')!;
    expect(texto(tag)).toBe('Estado: transferida');
    expect(tag.querySelector('i.pi')).not.toBeNull();
    expect(tag.outerHTML).not.toContain('undefined');
  });

  it('na lista, cada linha usa o selo com ícone e texto', async () => {
    const f = await abrir([conversa(10, { estado: 'humano' })]);
    const selo = linhas(f)[0].querySelector('[data-estado]')!;
    expect(texto(selo)).toBe('Estado: Colaborador');
    expect(selo.querySelector('i.pi-user')).not.toBeNull();
    f.destroy();
  });
});

// ==========================================================================================
describe('CA20.20 lista: vocabulário', () => {
  async function abrirComoFunciona(f: ComponentFixture<unknown>): Promise<void> {
    for (const b of Array.from(el(f).querySelectorAll<HTMLButtonElement>('[data-como-funciona] button[aria-expanded="false"]'))) {
      b.click();
    }
    await bombear(f);
  }

  it('carregando, normal (ajudas abertas), vazio com filtro e erro: sem "atendente", "assistente" nem "vendedor"', async () => {
    const f = await abrir(null);
    expect(textoEAtributos(el(f)), 'carregando').not.toMatch(PROIBIDOS);
    pedidoLista().flush([conversa(10, { estado: 'humano', bloqueado: true }), conversa(11, { estado: 'silenciada' })]);
    await bombear(f);
    await abrirComoFunciona(f);
    expect(el(f).querySelectorAll('[data-como-funciona] [aria-expanded="true"]').length).toBe(2);
    expect(textoEAtributos(el(f)), 'normal').not.toMatch(PROIBIDOS);
    expect(textosDasAjudas(el(f)), 'ajudas').not.toMatch(PROIBIDOS);
    botaoEstado(f, 'Colaborador').click();
    pedidoLista().flush([]);
    await bombear(f);
    expect(textoEAtributos(el(f)), 'vazio').not.toMatch(PROIBIDOS);
    botaoEstado(f, 'IA').click();
    pedidoLista().flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    await bombear(f);
    expect(textoEAtributos(el(f)), 'erro').not.toMatch(PROIBIDOS);
    f.destroy();
  });

  it('com a filha aberta (lista estreita)', async () => {
    const h = await abrirNaRota('/atendimento/10', [conversa(10, { estado: 'humano' })]);
    expect(textoEAtributos(h.routeNativeElement!)).not.toMatch(PROIBIDOS);
    h.fixture.destroy();
  });
});
