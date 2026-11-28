// QA da spec 21 (painel): Modo sombra no design system do Otimiza (SombraPage).
// CA21.1 (só otz-/pi/sombra__/bolha-mensagem, sem hlm/brn/ng-icon, host sem classe), CA21.3 (resumo
// em sete otz-kpi), CA21.4 (cartão), CA21.5 (colunas, tags e bolhas), CA21.6 (filtros), CA21.7
// (avaliação e nota por code point), CA21.8 (estados e Carregar mais), CA21.18 (vocabulário),
// CA21.19 (status em tag, ícone i.pi[aria-hidden]), CA21.20 (só-ícone com aria-label; nada só no
// hover). Volta 1: bolha-mensagem--coluna só no Modo sombra.
// Ataques: 0, 1, 49 e 50 sugestões, Carregar mais com erro e com duplo clique, erro + acao ao mesmo
// tempo, provedor ausente e fora do contrato (inclusive nomes de Object.prototype), nome com emoji e
// RTL, texto hostil (HTML) em todos os campos, nota de 1000 e 1001 code points com emoji, nota só com
// espaços, avaliação com duplo clique e com erro, nome '' (cai no telefone), só leitura (spec 13).
// API sempre simulada (HttpTestingController); dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Eu, Numero, ResumoSugestoes, Sugestao } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { TEXTOS, textoDe } from '../shared/ajuda/textos';
import { BolhaMensagem, ItemDeBolha } from './bolha/bolha-mensagem';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, PAGINA_SUGESTOES, SombraService } from './sombra.service';

@Component({ template: '' })
class Vazio {}

@Component({
  imports: [BolhaMensagem],
  template: `<app-bolha-mensagem [item]="item" />`,
})
class SemColuna {
  item: ItemDeBolha = { lado: 'contato', tipo: 'texto', texto: 'oi', criadoEm: '2026-10-16T14:30:00' };
}

const BASE = '/api/atendimento/sugestoes';
const HOSTIL = '<img src=x onerror=alert(1)><script>alert(2)</script><b>negrito</b> مرحبا بك 🌸';

function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id,
    conversa_id: 100 + id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome_cliente: 'Ana Exemplo',
    telefone: '5511900000001',
    mensagens_cliente: ['Oi, quero saber do meu pedido'],
    acao: 'responder',
    mensagens: ['Olá! Já vejo isso para você.'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 1200,
    provedor: 'empresa',
    iniciado_em: '2026-10-16T14:30:00',
    concluido_em: '2026-10-16T14:30:01',
    resposta_atendente: 'Já te respondo, Ana.',
    respondida_em: '2026-10-16T14:35:00',
    avaliacao: null,
    avaliacao_nota: null,
    ...extra,
  };
}

function resumo(extra: Partial<ResumoSugestoes> = {}): ResumoSugestoes {
  return {
    total: 1240,
    responder: 90,
    nao_responder: 10,
    transferir: 12,
    falhas: 8,
    avaliadas: 80,
    boa: 50,
    aceitavel: 20,
    ruim: 10,
    duracao_media_ms: 1200,
    ...extra,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-exemplo-${id}`,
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

function pagina(n: number, inicio = 1): Sugestao[] {
  return Array.from({ length: n }, (_, i) => sugestao(inicio + n - 1 - i, { nome_cliente: `Cliente ${inicio + n - 1 - i}` }));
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
  return http.match((r) => r.method === 'GET' && r.url === BASE);
}

function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === BASE);
}

function pedidoResumo(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/resumo`);
}

function servirNumeros(): void {
  http
    .match((x) => x.url === '/api/numeros')
    .forEach((x) => x.flush([numero(2, 'Loja Exemplo'), numero(3, 'Bruno Teste 🌸')]));
}

async function abrir(
  lista: Sugestao[] = [sugestao(1)],
  r: ResumoSugestoes | null = resumo(),
): Promise<ComponentFixture<SombraPage>> {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  servirNumeros();
  pedidoLista().flush(lista);
  const rr = pedidoResumo();
  if (r) rr.flush(r);
  else rr.flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
  await bombear(f);
  return f;
}

function cartoes(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ul[aria-label="Sugestões"] > li > article'));
}

function coluna(c: HTMLElement, nome: 'cliente' | 'empresa' | 'atendente'): HTMLElement {
  return c.querySelector<HTMLElement>(`section[data-coluna="${nome}"]`)!;
}

function bolhas(dentro: ParentNode): { lado: string | null; autor: string; texto: string }[] {
  return Array.from(dentro.querySelectorAll('app-bolha-mensagem .bolha-mensagem')).map((b) => ({
    lado: b.getAttribute('data-lado'),
    autor: texto(b.querySelector('[data-autor]')),
    texto: texto(b.querySelector('.bolha-mensagem__conteudo')),
  }));
}

function botaoEm(dentro: ParentNode, rotulo: string): HTMLButtonElement | undefined {
  return Array.from(dentro.querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
}

function escolher(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>(seletor)!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

function digitar(input: HTMLInputElement, valor: string): void {
  input.value = valor;
  input.dispatchEvent(new Event('input'));
}

function soVer(): void {
  const eu: Eu = {
    tipo: 'usuario',
    id: 9,
    login: 'leitor',
    nome: 'Leitor',
    trocar_senha: false,
    permissoes: { atendimento_sombra: 'ver', atendimento_conversas: 'ver' },
  } as Eu;
  TestBed.inject(EuService).eu.set(eu);
}

// Elementos fora das ajudas (componentes que a spec mantém como estão).
function foraDaAjuda(raiz: HTMLElement): Element[] {
  return Array.from(raiz.querySelectorAll('*')).filter((e) => !e.closest('app-ajuda, app-como-funciona, app-apoio'));
}

const PREFIXOS = /^(otz-|pi$|pi-|sombra__|bolha-mensagem|atualizacao__)/;

function conferirClasses(f: ComponentFixture<unknown>): void {
  const raiz = el(f);
  expect(raiz.getAttribute('class') ?? '', 'host da página').toBe('');
  for (const e of foraDaAjuda(raiz)) {
    for (const c of Array.from(e.classList)) expect(PREFIXOS.test(c), `${e.tagName}.${c}`).toBe(true);
    for (const a of Array.from(e.attributes)) expect(/^(hlm|brn)/i.test(a.name), `${e.tagName}[${a.name}]`).toBe(false);
  }
  expect(foraDaAjuda(raiz).filter((e) => /^(NG-ICON|HLM-SPINNER)$/.test(e.tagName))).toEqual([]);
}

// CA21.18: vocabulário nos textos visíveis e nos atributos lidos por quem usa.
const PROIBIDAS: RegExp[] = [/atendentes?/i, /assistente/i, /vendedor/i, /\bbot\b/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/];

function vocabulario(raiz: HTMLElement): string[] {
  const achados: string[] = [];
  const pedacos = [raiz.textContent ?? ''];
  for (const e of Array.from(raiz.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) pedacos.push(v);
    }
  }
  for (const p of pedacos) for (const r of PROIBIDAS) if (r.test(p)) achados.push(`${r}: ${p.slice(0, 120)}`);
  return achados;
}

function conferirIcones(raiz: HTMLElement): void {
  for (const i of Array.from(raiz.querySelectorAll('i')).filter((x) => !x.closest('app-ajuda, app-como-funciona, app-apoio'))) {
    expect(i.classList.contains('pi'), i.outerHTML).toBe(true);
    expect(i.getAttribute('aria-hidden'), i.outerHTML).toBe('true');
  }
}

function conferirSoIcone(raiz: HTMLElement): void {
  const controles = Array.from(raiz.querySelectorAll<HTMLElement>('button, a')).filter(
    (b) => !b.closest('app-ajuda, app-como-funciona, app-apoio'),
  );
  for (const b of controles) {
    const clone = b.cloneNode(true) as HTMLElement;
    clone.querySelectorAll('.otz-sr-only').forEach((s) => s.remove());
    if (!texto(clone)) {
      expect((b.getAttribute('aria-label') ?? '').trim(), b.outerHTML).not.toBe('');
      expect((b.getAttribute('title') ?? '').trim(), b.outerHTML).not.toBe('');
    }
  }
  for (const e of foraDaAjuda(raiz)) {
    const c = e.getAttribute('class') ?? '';
    expect(/opacity-0|invisible|group-hover|\bhidden\b/.test(c), `${e.tagName}.${c}`).toBe(false);
    expect((e as HTMLElement).style?.display, e.tagName).not.toBe('none');
    expect(e.hasAttribute('hidden'), e.tagName).toBe(false);
  }
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
  TestBed.inject(EuService).definirMaster();
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// Os quatro casos do "o que faria" e os vazios das colunas.
const QUATRO: Sugestao[] = [
  sugestao(4, { acao: 'responder', mensagens: ['Primeira', 'Segunda'] }),
  sugestao(3, { acao: 'nao_responder', mensagens: [], motivo: 'Cliente só agradeceu', provedor: 'nuvem' }),
  sugestao(2, {
    acao: 'transferir',
    mensagens: [],
    motivo: 'Pedido de reembolso',
    mensagem_cliente: 'Vou te passar para a equipe.',
    provedor: undefined,
  }),
  sugestao(1, {
    acao: 'responder',
    erro: 'tempo esgotado',
    http_status: 504,
    duracao_ms: null,
    mensagens: ['não deveria aparecer'],
    mensagens_cliente: [],
    resposta_atendente: null,
    nome_cliente: null,
  }),
];

// -------------------------------------------------------------------------------------------
describe('CA21.1 sombra: só o design system', () => {
  it('test_ca21_1_sombra_normal: os quatro casos, sem hlm/brn/ng-icon e host sem classe', async () => {
    const f = await abrir(QUATRO);
    expect(cartoes(f).length).toBe(4);
    conferirClasses(f);
    f.destroy();
  });

  it('test_ca21_1_sombra_estados: carregando, vazio, vazio com filtro, erro e só leitura', async () => {
    let f = TestBed.createComponent(SombraPage);
    await bombear(f);
    conferirClasses(f);
    servirNumeros();
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    conferirClasses(f);
    el(f).querySelector<HTMLButtonElement>('#sombra-com-erro')!.click();
    await bombear(f);
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(botaoEm(el(f), 'Limpar filtros')).toBeDefined();
    conferirClasses(f);
    f.destroy();

    TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
    f = TestBed.createComponent(SombraPage);
    await bombear(f);
    servirNumeros();
    pedidoLista().flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    pedidoResumo().flush({}, { status: 500, statusText: 'x' });
    await bombear(f);
    conferirClasses(f);
    f.destroy();

    soVer();
    f = await abrir([sugestao(1, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    conferirClasses(f);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.3 sombra: resumo em sete otz-kpi', () => {
  it('test_ca21_3_sete_kpis: data-resumo e valores, um otz-kpi por número', async () => {
    const f = await abrir();
    const secao = el(f).querySelector('section[aria-label="Resumo"]')!;
    expect(secao).not.toBeNull();
    const kpis = Array.from(secao.querySelectorAll('.otz-kpi'));
    expect(kpis.length).toBe(7);
    const chaves = kpis.map((k) => k.querySelector('[data-resumo]')?.getAttribute('data-resumo'));
    expect(chaves).toEqual(['total', 'responder', 'nao_responder', 'transferir', 'falhas', 'avaliadas', 'duracao']);
    const valores = kpis.map((k) => texto(k.querySelector('[data-resumo]')));
    expect(valores).toEqual(['1240', '90', '10', '12', '8', '80', '1,2 s']);
    for (const k of kpis) expect(k.classList.contains('otz-kpi--compacto')).toBe(true);
    const avaliadas = kpis[5];
    expect(texto(avaliadas.querySelector('.otz-kpi__referencia'))).toBe('Boa 50 · Aceitável 20 · Ruim 10');
    f.destroy();
  });

  it('duracao_media_ms null: "sem dados" em itálico; zeros aparecem como 0', async () => {
    const f = await abrir([sugestao(1)], resumo({ duracao_media_ms: null, total: 0, avaliadas: 0, boa: 0, aceitavel: 0, ruim: 0 }));
    const d = el(f).querySelector('[data-resumo="duracao"]')!;
    expect(texto(d)).toBe('sem dados');
    expect(d.querySelector('em')).not.toBeNull();
    expect(texto(el(f).querySelector('[data-resumo="total"]'))).toBe('0');
    expect(texto(el(f).querySelector('[data-resumo="avaliadas"]')!.closest('.otz-kpi')!.querySelector('.otz-kpi__referencia'))).toBe(
      'Boa 0 · Aceitável 0 · Ruim 0',
    );
    f.destroy();
  });

  it('test_ca21_3_transferencias_so_com_campo: a linha cita "colaborador" e some sem o campo', async () => {
    let f = await abrir([sugestao(1)], resumo({ transferencias: { empresa: 6, limite_hora: 2, erro_ia: 1, muitos_turnos: 0 } }));
    const linha = el(f).querySelector('[data-resumo="transferencias"]')!;
    expect(texto(linha)).toContain('para o colaborador (modos com IA)');
    expect(texto(linha)).toContain('pela empresa 6');
    expect(texto(linha)).toContain('limite por hora 2');
    expect(texto(linha)).not.toMatch(/atendente/i);
    f.destroy();
    f = await abrir([sugestao(1)], resumo());
    expect(el(f).querySelector('[data-resumo="transferencias"]')).toBeNull();
    f.destroy();
  });

  it('test_ca21_3_resumo_com_erro_some: o bloco some, sem alerta, e a lista continua', async () => {
    const f = await abrir([sugestao(1)], null);
    expect(el(f).querySelector('section[aria-label="Resumo"]')).toBeNull();
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(cartoes(f).length).toBe(1);
    f.destroy();
  });

  it('test_ca21_3_resumo_so_numero_id: com todos os filtros, o resumo só leva numero_id', async () => {
    const f = await abrir();
    escolher(f, '#sombra-numero', '3');
    await bombear(f);
    pedidoLista().flush([]);
    expect(pedidoResumo().request.params.keys()).toEqual(['numero_id']);
    escolher(f, '#sombra-acao', 'transferir');
    await bombear(f);
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    el(f).querySelector<HTMLButtonElement>('#sombra-sem-avaliacao')!.click();
    await bombear(f);
    pedidoLista().flush([]);
    const r = pedidoResumo();
    expect(r.request.params.keys()).toEqual(['numero_id']);
    expect(r.request.params.get('numero_id')).toBe('3');
    r.flush(resumo());
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.4 sombra: cartão', () => {
  it('test_ca21_4_cartao: article→h2, telefone em code, apelido, provedor, time e "Ver conversa"', async () => {
    const f = await abrir([sugestao(7)]);
    const [c] = cartoes(f);
    const h2 = document.getElementById(c.getAttribute('aria-labelledby')!)!;
    expect(h2.tagName).toBe('H2');
    expect(c.contains(h2)).toBe(true);
    expect(texto(h2)).toBe('Ana Exemplo');
    expect(texto(c.querySelector('header .sombra__telefone'))).toBe('11 90000-0001');
    expect(texto(c.querySelector('header'))).toContain('Loja Exemplo');
    const tag = c.querySelector('[data-provedor]')!;
    expect(tag.getAttribute('data-provedor')).toBe('empresa');
    expect(tag.classList.contains('otz-tag')).toBe(true);
    expect(texto(tag)).toBe('Respondida por: Empresa');
    expect(texto(tag.querySelector('.otz-sr-only'))).toBe('Respondida por:');
    const t = c.querySelector('header time')!;
    expect(t.getAttribute('datetime')).toBe('2026-10-16T14:30:00');
    expect(texto(t)).toBe('16/10/2026 14:30');
    const ver = Array.from(c.querySelectorAll('a')).find((a) => texto(a) === 'Ver conversa')!;
    expect(ver.getAttribute('href')).toBe('/atendimento/107');
    f.destroy();
  });

  it('sem nome: h2 "Sem nome"; nome com emoji e RTL aparece inteiro', async () => {
    const f = await abrir([sugestao(1, { nome_cliente: null }), sugestao(2, { nome_cliente: 'Ana 🌸 مرحبا' })]);
    const [a, b] = cartoes(f);
    expect(texto(document.getElementById(a.getAttribute('aria-labelledby')!))).toBe('Sem nome');
    expect(texto(document.getElementById(b.getAttribute('aria-labelledby')!))).toBe('Ana 🌸 مرحبا');
    // ids únicos por sugestão
    expect(a.getAttribute('aria-labelledby')).not.toBe(b.getAttribute('aria-labelledby'));
    f.destroy();
  });

  it('test_ca21_4_colunas_por_provedor: empresa/sem provedor → "A empresa faria"; nuvem → "A IA na nuvem faria"', async () => {
    const f = await abrir([
      sugestao(3, { provedor: 'nuvem' }),
      sugestao(2, { provedor: 'empresa' }),
      sugestao(1, { provedor: undefined }),
    ]);
    const esperados = ['A IA na nuvem faria', 'A empresa faria', 'A empresa faria'];
    cartoes(f).forEach((c, i) => {
      const cl = coluna(c, 'cliente');
      const em = coluna(c, 'empresa');
      const at = coluna(c, 'atendente');
      expect(cl.getAttribute('aria-label')).toBe('O cliente escreveu');
      expect(texto(cl.querySelector('h3'))).toBe('O cliente escreveu');
      expect(em.getAttribute('aria-label')).toBe(esperados[i]);
      expect(texto(em.querySelector('h3'))).toBe(esperados[i]);
      expect(at.getAttribute('aria-label')).toBe('O colaborador respondeu');
      expect(texto(at.querySelector('h3'))).toBe('O colaborador respondeu');
    });
    // Sem provedor: sem a tag
    expect(cartoes(f)[2].querySelector('[data-provedor]')).toBeNull();
    expect(texto(cartoes(f)[0].querySelector('[data-provedor]'))).toBe('Respondida por: Nuvem');
    f.destroy();
  });

  it('provedor fora do contrato ("local"): a tag mostra o valor cru e a coluna fica "A empresa faria"', async () => {
    const f = await abrir([sugestao(1, { provedor: 'local' as never })]);
    const [c] = cartoes(f);
    expect(texto(c.querySelector('[data-provedor]'))).toBe('Respondida por: local');
    expect(coluna(c, 'empresa').getAttribute('aria-label')).toBe('A empresa faria');
    f.destroy();
  });

  it('provedor fora do contrato com nome de Object.prototype ("constructor"): mostra o valor cru, não código', async () => {
    const f = await abrir([sugestao(1, { provedor: 'constructor' as never })]);
    const [c] = cartoes(f);
    expect(texto(c.querySelector('[data-provedor]'))).toBe('Respondida por: constructor');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.5 sombra: conteúdo das colunas', () => {
  it('test_ca21_5_tags_por_acao: Responderia, Não responderia, Transferiria e Falhou com ícone e texto', async () => {
    const f = await abrir(QUATRO);
    const tags = cartoes(f).map((c) => coluna(c, 'empresa').querySelector('[data-acao]')!);
    const esperado = [
      ['Responderia', 'otz-tag--concluido', 'pi-check-circle'],
      ['Não responderia', null, 'pi-circle'],
      ['Transferiria', 'otz-tag--externo', 'pi-arrow-right-arrow-left'],
      ['Falhou', 'otz-tag--erro', 'pi-times-circle'],
    ] as const;
    tags.forEach((t, i) => {
      const [rotulo, classe, icone] = esperado[i];
      expect(t.classList.contains('otz-tag')).toBe(true);
      expect(texto(t)).toBe(rotulo);
      if (classe) expect(t.classList.contains(classe), rotulo).toBe(true);
      else expect(Array.from(t.classList).filter((x) => /^otz-tag--(concluido|externo|erro|andamento|novo|neutra)$/.test(x))).toEqual([]);
      const i0 = t.querySelector('i')!;
      expect(i0.classList.contains('pi')).toBe(true);
      expect(i0.classList.contains(icone)).toBe(true);
      expect(i0.getAttribute('aria-hidden')).toBe('true');
    });
    f.destroy();
  });

  it('test_ca21_5_erro_com_acao_vale_falhou: "Falhou: <erro>", HTTP em code, sem bolhas nem Motivo da ação', async () => {
    const f = await abrir([QUATRO[3]]);
    const em = coluna(cartoes(f)[0], 'empresa');
    expect(texto(em.querySelector('[data-acao]'))).toBe('Falhou');
    expect(em.querySelectorAll('[data-acao]').length).toBe(1);
    expect(texto(em.querySelector('[data-erro]'))).toBe('Falhou: tempo esgotado');
    expect(texto(em.querySelector('code'))).toBe('HTTP 504');
    expect(bolhas(em)).toEqual([]);
    expect(texto(em)).not.toContain('não deveria aparecer');
    expect(texto(em)).not.toContain('Responderia');
    expect(em.querySelector('[data-duracao]')).toBeNull();
    f.destroy();
  });

  it('erro sem http_status: sem "HTTP"; erro com transferir e motivo: sem "Motivo" nem bolha', async () => {
    const f = await abrir([
      sugestao(2, { erro: 'conexão recusada', http_status: null }),
      sugestao(1, { acao: 'transferir', erro: '500 do servidor', motivo: 'x', mensagem_cliente: 'y' }),
    ]);
    const [a, b] = cartoes(f).map((c) => coluna(c, 'empresa'));
    expect(texto(a)).not.toContain('HTTP');
    expect(a.querySelector('code')).toBeNull();
    expect(texto(b)).not.toContain('Motivo');
    expect(bolhas(b)).toEqual([]);
    expect(b.querySelector('[data-mensagem-cliente]')).toBeNull();
    f.destroy();
  });

  it('acao null sem erro (backend estranho): sem tag, sem quebrar', async () => {
    const f = await abrir([sugestao(1, { acao: null, mensagens: [] })]);
    const em = coluna(cartoes(f)[0], 'empresa');
    expect(em.querySelector('[data-acao]')).toBeNull();
    f.destroy();
  });

  it('test_ca21_5_motivo_so_com_motivo: "Motivo: …" só em nao_responder/transferir com motivo', async () => {
    const f = await abrir([
      sugestao(4, { acao: 'nao_responder', motivo: 'Cliente só agradeceu', mensagens: [] }),
      sugestao(3, { acao: 'nao_responder', motivo: null, mensagens: [] }),
      sugestao(2, { acao: 'transferir', motivo: '', mensagens: [] }),
      sugestao(1, { acao: 'responder', motivo: 'não mostra' }),
    ]);
    const cols = cartoes(f).map((c) => coluna(c, 'empresa'));
    expect(texto(cols[0].querySelector('[data-motivo]'))).toBe('Motivo: Cliente só agradeceu');
    expect(texto(cols[0])).not.toContain('Não responderia:');
    expect(cols[1].querySelector('[data-motivo]')).toBeNull();
    expect(cols[2].querySelector('[data-motivo]')).toBeNull();
    expect(cols[3].querySelector('[data-motivo]')).toBeNull();
    expect(texto(cols[3])).not.toContain('não mostra');
    f.destroy();
  });

  it('test_ca21_5_duracao_so_com_duracao_ms: " em N s" só quando vem', async () => {
    const f = await abrir([sugestao(2, { duracao_ms: 1500 }), sugestao(1, { duracao_ms: null })]);
    const [a, b] = cartoes(f).map((c) => coluna(c, 'empresa'));
    expect(texto(a.querySelector('[data-duracao]'))).toBe('em 1,5 s');
    expect(b.querySelector('[data-duracao]')).toBeNull();
    f.destroy();
  });

  it('test_ca21_5_bolhas_com_lado_e_autor: cliente (contato), empresa (ia), colaborador (atendente)', async () => {
    const f = await abrir(QUATRO);
    const [resp, , transf, falha] = cartoes(f);
    expect(bolhas(coluna(resp, 'cliente'))).toEqual([{ lado: 'contato', autor: 'Cliente', texto: 'Oi, quero saber do meu pedido' }]);
    expect(bolhas(coluna(resp, 'empresa'))).toEqual([
      { lado: 'ia', autor: 'IA', texto: 'Primeira' },
      { lado: 'ia', autor: 'IA', texto: 'Segunda' },
    ]);
    expect(bolhas(coluna(resp, 'atendente'))).toEqual([{ lado: 'atendente', autor: 'Colaborador', texto: 'Já te respondo, Ana.' }]);
    // A mensagem ao cliente da transferência, com o rótulo para leitor de tela
    const mc = coluna(transf, 'empresa').querySelector('[data-mensagem-cliente]')!;
    expect(texto(mc.querySelector('.otz-sr-only'))).toBe('Mensagem ao cliente:');
    expect(bolhas(mc)).toEqual([{ lado: 'ia', autor: 'IA', texto: 'Vou te passar para a equipe.' }]);
    // Vazios
    expect(texto(coluna(falha, 'cliente'))).toContain('Mensagens já apagadas');
    expect(coluna(falha, 'cliente').querySelector('em')).not.toBeNull();
    expect(texto(coluna(falha, 'atendente'))).toContain('Sem resposta do colaborador');
    expect(bolhas(coluna(falha, 'atendente'))).toEqual([]);
    // Sem hora na bolha (criadoEm null)
    expect(el(f).querySelector('app-bolha-mensagem time')).toBeNull();
    f.destroy();
  });

  it('resposta do colaborador vazia ("") ainda é uma resposta (não vira "Sem resposta")', async () => {
    const f = await abrir([sugestao(1, { resposta_atendente: '' })]);
    const at = coluna(cartoes(f)[0], 'atendente');
    expect(texto(at)).not.toContain('Sem resposta do colaborador');
    expect(at.querySelectorAll('app-bolha-mensagem').length).toBe(1);
    f.destroy();
  });

  it('test_ca21_5_texto_hostil: HTML, RTL e emoji em todos os campos viram texto; só i.pi[aria-hidden]', async () => {
    const f = await abrir([
      sugestao(1, {
        nome_cliente: HOSTIL,
        telefone: HOSTIL,
        numero_apelido: HOSTIL,
        mensagens_cliente: [HOSTIL, '\u0000'],
        mensagens: [HOSTIL],
        resposta_atendente: HOSTIL,
      }),
      sugestao(2, { acao: 'transferir', motivo: HOSTIL, mensagem_cliente: HOSTIL, mensagens: [] }),
      sugestao(3, { erro: HOSTIL, http_status: 500 }),
    ]);
    const lista = el(f).querySelector('ul[aria-label="Sugestões"]')!;
    expect(lista.querySelector('img, script, b')).toBeNull();
    conferirIcones(lista as HTMLElement);
    expect(texto(lista)).toContain('<img src=x onerror=alert(1)>');
    expect(texto(lista)).toContain('مرحبا بك 🌸');
    const [a] = cartoes(f);
    expect(bolhas(coluna(a, 'cliente'))[0].texto).toBe(texto({ textContent: HOSTIL } as Element));
    expect(coluna(a, 'atendente').querySelector('script')).toBeNull();
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Volta 1: bolha-mensagem--coluna só no Modo sombra', () => {
  it('test_volta1_bolha_coluna_na_sombra: toda bolha da sombra tem a classe', async () => {
    const f = await abrir(QUATRO);
    const todas = Array.from(el(f).querySelectorAll('.bolha-mensagem'));
    expect(todas.length).toBeGreaterThan(0);
    for (const b of todas) expect(b.classList.contains('bolha-mensagem--coluna')).toBe(true);
    f.destroy();
  });

  it('test_volta1_bolha_sem_coluna_fora_da_sombra: sem o atributo, a bolha não tem a classe', () => {
    const f = TestBed.createComponent(SemColuna);
    f.detectChanges();
    const b = el(f).querySelector('.bolha-mensagem')!;
    expect(b.classList.contains('bolha-mensagem--coluna')).toBe(false);
    expect(b.classList.contains('bolha-mensagem--contato')).toBe(true);
    expect(texto(b.querySelector('time'))).toBe('14:30');
    f.destroy();
  });

  it('a conversa do atendimento não liga naColuna no template', async () => {
    const modFs = 'node:fs';
    const modPath = 'node:path';
    const fs = (await import(/* @vite-ignore */ modFs)) as {
      readFileSync(p: string, enc: string): string;
      existsSync(p: string): boolean;
    };
    const path = (await import(/* @vite-ignore */ modPath)) as { resolve(...p: string[]): string };
    const cwd = (globalThis as unknown as { process: { cwd(): string } }).process.cwd();
    const rel = 'src/app/atendimento/atendimento-conversa.page.ts';
    const arq = [path.resolve(cwd, rel), path.resolve(cwd, 'frontend', rel)].find((c) => fs.existsSync(c))!;
    expect(fs.readFileSync(arq, 'utf8')).not.toMatch(/naColuna/);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.6 sombra: filtros', () => {
  it('test_ca21_6_rotulos_e_grupo: selects com label ligado; "Mostrar só" com role=group e aria-labelledby', async () => {
    const f = await abrir();
    for (const [id, rotulo] of [
      ['sombra-numero', 'Número'],
      ['sombra-acao', 'O que a empresa faria'],
    ]) {
      const label = el(f).querySelector(`label[for="${id}"]`);
      expect(texto(label)).toBe(rotulo);
      expect(el(f).querySelector(`select#${id}`)?.classList.contains('otz-campo__controle')).toBe(true);
    }
    const opcoesNumero = Array.from(el(f).querySelectorAll('#sombra-numero option')).map(texto);
    expect(opcoesNumero).toEqual(['Todos', 'Loja Exemplo', 'Bruno Teste 🌸']);
    const opcoesAcao = Array.from(el(f).querySelectorAll('#sombra-acao option')).map(texto);
    expect(opcoesAcao).toEqual(['Todas', 'Responderia', 'Não responderia', 'Transferiria']);
    const grupo = el(f).querySelector('.otz-chips[role="group"]')!;
    const rot = document.getElementById(grupo.getAttribute('aria-labelledby')!)!;
    expect(texto(rot)).toBe('Mostrar só');
    expect(rot.tagName).toBe('SPAN');
    const chips = Array.from(grupo.querySelectorAll('button.otz-chip-filtro'));
    expect(chips.map((c) => c.id)).toEqual(['sombra-sem-avaliacao', 'sombra-com-erro']);
    expect(chips.map(texto)).toEqual(['Sem avaliação', 'Com erro']);
    for (const c of chips) expect(c.getAttribute('aria-pressed')).toBe('false');
    f.destroy();
  });

  it('sem a função numeros: o filtro de número fica só com "Todos" (e nenhum GET /api/numeros)', async () => {
    soVer();
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    expect(http.match((x) => x.url === '/api/numeros')).toEqual([]);
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(Array.from(el(f).querySelectorAll('#sombra-numero option')).map(texto)).toEqual(['Todos']);
    f.destroy();
  });

  it('test_ca21_6_chips_alternam_e_parametros: os quatro filtros e o antes_de iguais aos de hoje', async () => {
    const f = await abrir(pagina(PAGINA_SUGESTOES));
    escolher(f, '#sombra-numero', '2');
    await bombear(f);
    expect(pedidoLista().request.params.get('numero_id')).toBe('2');
    pedidoResumo().flush(resumo());
    escolher(f, '#sombra-acao', 'nao_responder');
    await bombear(f);
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    const sem = () => el(f).querySelector<HTMLButtonElement>('#sombra-sem-avaliacao')!;
    const erro = () => el(f).querySelector<HTMLButtonElement>('#sombra-com-erro')!;
    sem().click();
    await bombear(f);
    expect(sem().getAttribute('aria-pressed')).toBe('true');
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    erro().click();
    await bombear(f);
    expect(erro().getAttribute('aria-pressed')).toBe('true');
    const l = pedidoLista();
    const p = l.request.params;
    expect(p.get('limite')).toBe(String(PAGINA_SUGESTOES));
    expect(p.get('numero_id')).toBe('2');
    expect(p.get('acao')).toBe('nao_responder');
    expect(p.get('sem_avaliacao')).toBe('true');
    expect(p.get('com_erro')).toBe('true');
    expect(p.has('antes_de')).toBe(false);
    l.flush(pagina(PAGINA_SUGESTOES, 100));
    pedidoResumo().flush(resumo());
    await bombear(f);
    // Carregar mais leva antes_de com o último id e os mesmos filtros
    botaoEm(el(f), 'Carregar mais')!.click();
    await bombear(f);
    const mais = pedidoLista();
    expect(mais.request.params.get('antes_de')).toBe('100');
    expect(mais.request.params.get('com_erro')).toBe('true');
    mais.flush([]);
    // Clicar de novo desliga
    sem().click();
    await bombear(f);
    expect(sem().getAttribute('aria-pressed')).toBe('false');
    expect(pedidoLista().request.params.has('sem_avaliacao')).toBe(false);
    pedidoResumo().flush(resumo());
    f.destroy();
  }, 20_000);

  it('valor de número inválido no select (adulterado) vira "Todos", sem mandar lixo', async () => {
    const f = await abrir();
    const s = el(f).querySelector<HTMLSelectElement>('#sombra-numero')!;
    const o = document.createElement('option');
    o.value = '2; DROP';
    s.appendChild(o);
    escolher(f, '#sombra-numero', '2; DROP');
    await bombear(f);
    expect(pedidoLista().request.params.has('numero_id')).toBe(false);
    pedidoResumo().flush(resumo());
    f.destroy();
  });

  it('test_ca21_6_limpar_filtros: zera os quatro, recarrega e volta os controles', async () => {
    const f = await abrir([]);
    TestBed.inject(SombraService).filtro.set({ numeroId: 3, acao: 'transferir', semAvaliacao: true, comErro: true });
    TestBed.inject(SombraService).carregar();
    await bombear(f);
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhuma sugestão com esses filtros');
    botaoEm(el(f), 'Limpar filtros')!.click();
    await bombear(f);
    const l = pedidoLista();
    expect(l.request.params.keys()).toEqual(['limite']);
    l.flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(TestBed.inject(SombraService).filtro()).toEqual(FILTRO_SOMBRA_VAZIO);
    expect(el(f).querySelector<HTMLSelectElement>('#sombra-numero')!.value).toBe('');
    expect(el(f).querySelector<HTMLSelectElement>('#sombra-acao')!.value).toBe('');
    expect(el(f).querySelector('#sombra-sem-avaliacao')!.getAttribute('aria-pressed')).toBe('false');
    expect(el(f).querySelector('#sombra-com-erro')!.getAttribute('aria-pressed')).toBe('false');
    expect(texto(el(f))).toContain('Nenhuma sugestão ainda');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.7 sombra: avaliação', () => {
  function grupo(c: HTMLElement): HTMLElement {
    return c.querySelector<HTMLElement>('.otz-segmentado[role="group"]')!;
  }

  function nota(c: HTMLElement): HTMLInputElement {
    return c.querySelector<HTMLInputElement>('input[id$="-nota"]')!;
  }

  it('test_ca21_7_grupo_e_aria_pressed: rótulo com nome ou telefone; aria-pressed só na gravada', async () => {
    const f = await abrir([
      sugestao(3, { avaliacao: 'aceitavel' }),
      sugestao(2, { nome_cliente: null }),
      sugestao(1, { nome_cliente: '' }),
    ]);
    const [a, b, c] = cartoes(f);
    expect(grupo(a).getAttribute('aria-label')).toBe('Avaliação da sugestão de Ana Exemplo');
    expect(grupo(b).getAttribute('aria-label')).toBe('Avaliação da sugestão de 11 90000-0001');
    expect(grupo(c).getAttribute('aria-label')).toBe('Avaliação da sugestão de 11 90000-0001');
    const opcoes = Array.from(grupo(a).querySelectorAll('button.otz-segmentado__opcao'));
    expect(opcoes.map(texto)).toEqual(['Boa', 'Aceitável', 'Ruim']);
    expect(opcoes.map((o) => o.getAttribute('aria-pressed'))).toEqual(['false', 'true', 'false']);
    expect(Array.from(grupo(b).querySelectorAll('button')).map((o) => o.getAttribute('aria-pressed'))).toEqual([
      'false',
      'false',
      'false',
    ]);
    f.destroy();
  });

  it('test_ca21_7_nota_campo: id, label ligado, aria-describedby no apoio, sem maxlength', async () => {
    const f = await abrir([sugestao(5)]);
    const [c] = cartoes(f);
    const n = nota(c);
    expect(n.id).toBe('sugestao-5-nota');
    expect(texto(c.querySelector('label[for="sugestao-5-nota"]'))).toBe('Nota (opcional)');
    expect(n.hasAttribute('maxlength')).toBe(false);
    expect(n.getAttribute('aria-describedby')).toBe('sugestao-5-nota-ajuda');
    expect(texto(document.getElementById('sugestao-5-nota-ajuda'))).toBe('Gravada junto com a avaliação.');
    expect(n.hasAttribute('aria-invalid')).toBe(false);
    expect(n.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    f.destroy();
  });

  it('test_ca21_7_nota_1000_e_1001_code_points: 1000 emojis vale, 1001 invalida e desabilita', async () => {
    const f = await abrir([sugestao(5)]);
    const [c] = cartoes(f);
    digitar(nota(c), '😀'.repeat(1000));
    await bombear(f);
    expect(nota(c).hasAttribute('aria-invalid')).toBe(false);
    for (const b of Array.from(grupo(c).querySelectorAll<HTMLButtonElement>('button'))) expect(b.disabled).toBe(false);
    digitar(nota(c), '😀'.repeat(1001));
    await bombear(f);
    expect(nota(c).getAttribute('aria-invalid')).toBe('true');
    const campo = nota(c).closest('.otz-campo')!;
    expect(campo.classList.contains('otz-campo--invalido')).toBe(true);
    const erro = document.getElementById(nota(c).getAttribute('aria-describedby')!)!;
    expect(erro.classList.contains('otz-campo__erro')).toBe(true);
    expect(texto(erro)).toBe('A nota tem até 1000 caracteres.');
    const icone = erro.querySelector('i')!;
    expect(icone.classList.contains('pi-exclamation-circle')).toBe(true);
    expect(icone.getAttribute('aria-hidden')).toBe('true');
    for (const b of Array.from(grupo(c).querySelectorAll<HTMLButtonElement>('button'))) expect(b.disabled).toBe(true);
    // Clicar no desabilitado não manda nada
    grupo(c).querySelector<HTMLButtonElement>('button')!.click();
    http.expectNone((r) => r.method === 'POST');
    f.destroy();
  });

  it('nota de 1000 caracteres com espaços nas bordas: vale (aparada como o servidor) e vai aparada', async () => {
    const f = await abrir([sugestao(5)]);
    const [c] = cartoes(f);
    digitar(nota(c), '   ' + 'a'.repeat(1000) + '   ');
    await bombear(f);
    expect(nota(c).hasAttribute('aria-invalid')).toBe(false);
    botaoEm(grupo(c), 'Boa')!.click();
    await bombear(f);
    const post = http.expectOne(`${BASE}/5/avaliacao`);
    expect(post.request.body).toEqual({ avaliacao: 'boa', nota: 'a'.repeat(1000) });
    post.flush(sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'a'.repeat(1000) }));
    pedidoResumo().flush(resumo());
    f.destroy();
  });

  it('test_ca21_7_post_aviso_troca_e_resumo: nota só com espaços vai null; duplo clique manda um POST', async () => {
    const f = await abrir([sugestao(5), sugestao(4)]);
    const [c] = cartoes(f);
    digitar(nota(c), '   ');
    await bombear(f);
    const ruim = botaoEm(grupo(c), 'Ruim')!;
    ruim.click();
    ruim.click();
    await bombear(f);
    const posts = http.match((r) => r.method === 'POST');
    expect(posts.length).toBe(1);
    expect(posts[0].request.url).toBe(`${BASE}/5/avaliacao`);
    expect(posts[0].request.body).toEqual({ avaliacao: 'ruim', nota: null });
    // Desabilitados enquanto grava, só nessa sugestão
    for (const b of Array.from(grupo(cartoes(f)[0]).querySelectorAll<HTMLButtonElement>('button'))) expect(b.disabled).toBe(true);
    for (const b of Array.from(grupo(cartoes(f)[1]).querySelectorAll<HTMLButtonElement>('button'))) expect(b.disabled).toBe(false);
    posts[0].flush(sugestao(5, { avaliacao: 'ruim' }));
    await bombear(f);
    pedidoResumo().flush(resumo({ avaliadas: 81, ruim: 11 }));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Avaliação gravada: Ruim.');
    const opcoes = Array.from(grupo(cartoes(f)[0]).querySelectorAll<HTMLButtonElement>('button'));
    expect(opcoes.map((o) => o.getAttribute('aria-pressed'))).toEqual(['false', 'false', 'true']);
    expect(opcoes.every((o) => !o.disabled)).toBe(true);
    expect(texto(el(f).querySelector('[data-resumo="avaliadas"]'))).toBe('81');
    f.destroy();
  });

  it('erro ao gravar: aviso de erro, botões voltam e a avaliação não muda', async () => {
    const f = await abrir([sugestao(5)]);
    botaoEm(grupo(cartoes(f)[0]), 'Boa')!.click();
    await bombear(f);
    http.expectOne(`${BASE}/5/avaliacao`).flush({ detail: 'Sugestão não encontrada' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Sugestão não encontrada');
    const opcoes = Array.from(grupo(cartoes(f)[0]).querySelectorAll<HTMLButtonElement>('button'));
    expect(opcoes.map((o) => o.getAttribute('aria-pressed'))).toEqual(['false', 'false', 'false']);
    expect(opcoes.every((o) => !o.disabled)).toBe(true);
    f.destroy();
  });

  it('test_ca21_7_so_leitura: nenhum botão nem campo, "Avaliação: …" e a ajuda acesso.soLeitura', async () => {
    soVer();
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    pedidoLista().flush([
      sugestao(2, { avaliacao: 'boa', avaliacao_nota: 'Bem educada 🌸' }),
      sugestao(1, { avaliacao: null, avaliacao_nota: null }),
    ]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    const [a, b] = cartoes(f);
    for (const c of [a, b]) {
      expect(c.querySelector('footer input, footer textarea, .otz-segmentado')).toBeNull();
      expect(Array.from(c.querySelectorAll('footer button')).filter((x) => !x.closest('app-ajuda'))).toEqual([]);
      expect(c.querySelector('app-ajuda[data-ajuda="acesso.soLeitura"]')).not.toBeNull();
    }
    expect(texto(a.querySelector('[data-avaliacao]'))).toBe('Avaliação: Boa · Bem educada 🌸');
    expect(texto(b.querySelector('[data-avaliacao]'))).toBe('Avaliação: sem avaliação');
    expect(el(f).querySelector('app-ajuda[data-ajuda="sombra.avaliacao"]')).toBeNull();
    // Os filtros continuam (são leitura)
    expect(el(f).querySelector('#sombra-com-erro')).not.toBeNull();
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.8 sombra: estados e Carregar mais', () => {
  function estado(f: ComponentFixture<unknown>): HTMLElement | null {
    return el(f).querySelector<HTMLElement>('section[aria-label="Sugestões"] .otz-estado');
  }

  it('test_ca21_8_carregando_em_toda_carga: aria-busy e "Carregando sugestões" na primeira e ao filtrar', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    expect(estado(f)?.getAttribute('aria-busy')).toBe('true');
    expect(texto(estado(f))).toContain('Carregando sugestões');
    expect(texto(estado(f))).not.toContain('…');
    expect(estado(f)?.querySelector('img')?.getAttribute('src')).toContain('wait.svg');
    expect(estado(f)?.querySelector('img')?.getAttribute('alt')).toBe('');
    servirNumeros();
    pedidoLista().flush([sugestao(1)]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(estado(f)).toBeNull();
    el(f).querySelector<HTMLButtonElement>('#sombra-com-erro')!.click();
    await bombear(f);
    expect(texto(estado(f))).toContain('Carregando sugestões');
    expect(cartoes(f)).toEqual([]);
    pedidoLista().flush([sugestao(1)]);
    pedidoResumo().flush(resumo());
    f.destroy();
  });

  it('test_ca21_8_vazio_sem_filtro: "Nenhuma sugestão ainda", sem "Limpar filtros" nem "Configurar"', async () => {
    const f = await abrir([]);
    const e = estado(f)!;
    expect(texto(e)).toContain('Nenhuma sugestão ainda');
    expect(texto(e)).toContain('Ligue o modo na configuração do número.');
    expect(e.querySelector('img')?.getAttribute('src')).toContain('empty-state.svg');
    // Spec 32 (CA32.9): sem filtro, com a função numeros, só o atalho "Ver os números"
    expect(Array.from(e.querySelectorAll('button, a')).map(texto)).toEqual(['Ver os números']);
    expect(texto(el(f))).not.toContain('Configurar um número');
    f.destroy();
  });

  it('test_ca21_8_vazio_com_filtro: search.svg, texto do fragmento e "Limpar filtros"', async () => {
    TestBed.inject(SombraService).filtro.set({ ...FILTRO_SOMBRA_VAZIO, acao: 'transferir' });
    const f = await abrir([]);
    const e = estado(f)!;
    expect(texto(e)).toContain('Nenhuma sugestão com esses filtros');
    expect(e.querySelector('img')?.getAttribute('src')).toContain('search.svg');
    expect(botaoEm(e, 'Limpar filtros')?.classList.contains('otz-botao--secundario')).toBe(true);
    f.destroy();
  });

  it('test_ca21_8_erro_e_tentar_de_novo: role=alert, mensagem da API, repete lista e resumo', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    servirNumeros();
    pedidoLista().flush({ detail: 'Banco indisponível 🌩️' }, { status: 503, statusText: 'x' });
    pedidoResumo().flush({}, { status: 503, statusText: 'x' });
    await bombear(f);
    let e = estado(f)!;
    expect(e.getAttribute('role')).toBe('alert');
    expect(texto(e)).toContain('Não conseguimos carregar as sugestões');
    expect(texto(e)).toContain('Banco indisponível 🌩️');
    expect(e.querySelector('img')?.getAttribute('src')).toContain('generic-system-error.svg');
    botaoEm(e, 'Tentar de novo')!.click();
    await bombear(f);
    const repetidas = pedidosLista();
    expect(repetidas.length).toBe(1);
    http.expectOne(`${BASE}/resumo`).flush(resumo());
    repetidas[0].flush({}, { status: 500, statusText: 'x' });
    await bombear(f);
    e = estado(f)!;
    // Sem detail: o padrão do serviço
    expect(texto(e)).toContain('Não foi possível carregar as sugestões do modo sombra. (HTTP 500)');
    f.destroy();
  });

  it('erro de rede (status 0): "Sem conexão com o servidor."', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    servirNumeros();
    pedidoLista().error(new ProgressEvent('error'), { status: 0 });
    pedidoResumo().error(new ProgressEvent('error'), { status: 0 });
    await bombear(f);
    expect(texto(estado(f))).toContain('Sem conexão com o servidor.');
    f.destroy();
  });

  for (const n of [0, 1, PAGINA_SUGESTOES - 1]) {
    it(`test_ca21_8_sem_carregar_mais_${n}: página com ${n} sugestões não mostra "Carregar mais"`, async () => {
      const f = await abrir(pagina(n));
      expect(botaoEm(el(f), 'Carregar mais')).toBeUndefined();
      expect(cartoes(f).length).toBe(n);
      f.destroy();
    });
  }

  it('test_ca21_8_carregar_mais_50: aria-busy e desabilitado durante a carga; duplo clique = um pedido', async () => {
    const f = await abrir(pagina(PAGINA_SUGESTOES));
    expect(cartoes(f).length).toBe(50);
    const b = botaoEm(el(f), 'Carregar mais')!;
    expect(b.classList.contains('otz-botao--secundario')).toBe(true);
    expect(b.querySelector('i.pi-angle-down')).not.toBeNull();
    b.click();
    b.click();
    await bombear(f);
    expect(pedidosLista().length).toBe(1);
    const b2 = botaoEm(el(f), 'Carregar mais')!;
    expect(b2.disabled).toBe(true);
    expect(b2.getAttribute('aria-busy')).toBe('true');
    f.destroy();
  });

  it('test_ca21_8_carregar_mais_com_erro: otz-mensagem--erro role=alert abaixo, sem esvaziar a lista', async () => {
    const f = await abrir(pagina(PAGINA_SUGESTOES));
    botaoEm(el(f), 'Carregar mais')!.click();
    await bombear(f);
    pedidoLista().flush({ detail: 'Tempo esgotado' }, { status: 504, statusText: 'x' });
    await bombear(f);
    expect(cartoes(f).length).toBe(50);
    const alerta = el(f).querySelector('.otz-mensagem--erro[role="alert"]')!;
    expect(alerta).not.toBeNull();
    expect(texto(alerta)).toBe('Tempo esgotado');
    // Fica depois da lista
    const lista = el(f).querySelector('ul[aria-label="Sugestões"]')!;
    expect(lista.compareDocumentPosition(alerta) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    // Pode tentar de novo pelo mesmo botão
    const b = botaoEm(el(f), 'Carregar mais')!;
    expect(b.disabled).toBe(false);
    b.click();
    await bombear(f);
    pedidoLista().flush(pagina(10, 200).map((s, i) => ({ ...s, id: i + 1000 })));
    await bombear(f);
    expect(cartoes(f).length).toBe(60);
    expect(botaoEm(el(f), 'Carregar mais')).toBeUndefined();
    f.destroy();
  });

  it('resposta atrasada da carga anterior (antes de filtrar) não aparece', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    servirNumeros();
    const velha = pedidoLista();
    const resumoVelho = pedidoResumo();
    el(f).querySelector<HTMLButtonElement>('#sombra-com-erro')!.click();
    await bombear(f);
    const nova = pedidosLista().find((r) => r !== velha)!;
    nova.flush([sugestao(9, { nome_cliente: 'Bruno Teste' })]);
    http.match((r) => r.url === `${BASE}/resumo` && r !== resumoVelho.request).forEach((r) => r.flush(resumo()));
    velha.flush([sugestao(1, { nome_cliente: 'Velho' })]);
    resumoVelho.flush(resumo({ total: 999 }));
    await bombear(f);
    expect(cartoes(f).map((c) => texto(c.querySelector('h2')))).toEqual(['Bruno Teste']);
    expect(texto(el(f).querySelector('[data-resumo="total"]'))).toBe('1240');
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('CA21.18 a CA21.20 sombra: vocabulário, status e só-ícone', () => {
  it('test_ca21_18_sombra_vocabulario: nada de atendente/assistente/bot/fornecedor/variáveis em todos os estados', async () => {
    let f = await abrir(QUATRO, resumo({ transferencias: { empresa: 1, limite_hora: 2, erro_ia: 3, muitos_turnos: 4 } }));
    expect(vocabulario(el(f))).toEqual([]);
    // Avaliar gera aviso: ele também passa pela varredura
    Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Boa')!.click();
    await bombear(f);
    http.expectOne(`${BASE}/4/avaliacao`).flush(sugestao(4, { avaliacao: 'boa' }));
    pedidoResumo().flush(resumo());
    await bombear(f);
    for (const a of avisos()) for (const r of PROIBIDAS) expect(r.test(a), a).toBe(false);
    f.destroy();
    f = await abrir([]);
    expect(vocabulario(el(f))).toEqual([]);
    f.destroy();
    soVer();
    f = await abrir([sugestao(1, { avaliacao: 'ruim' })]);
    expect(vocabulario(el(f))).toEqual([]);
    f.destroy();
  });

  it('textos de ajuda da sombra (abertos) sem o vocabulário proibido', () => {
    for (const chave of ['sombra.comoFunciona', 'sombra.avaliacao', 'acesso.soLeitura'] as const) {
      const e = TEXTOS[chave] as unknown as { texto?: unknown; frases?: unknown[]; titulo?: string; rotulo?: string };
      const partes = [e.titulo ?? '', e.rotulo ?? ''];
      if (e.texto) partes.push(textoDe(e.texto as never));
      for (const fr of e.frases ?? []) partes.push(textoDe(fr as never));
      for (const p of partes) for (const r of PROIBIDAS) expect(r.test(p), `${chave}: ${p}`).toBe(false);
    }
  });

  it('test_ca21_19_sombra_tags_e_icones: toda tag tem texto e todo ícone é i.pi[aria-hidden]', async () => {
    const f = await abrir(QUATRO);
    conferirIcones(el(f));
    for (const t of Array.from(el(f).querySelectorAll('.otz-tag'))) expect(texto(t), t.outerHTML).not.toBe('');
    f.destroy();
  });

  it('test_ca21_20_sombra_so_icone: sem texto visível ⇒ aria-label e title; nada escondido até o hover', async () => {
    const f = await abrir(pagina(PAGINA_SUGESTOES));
    conferirSoIcone(el(f));
    f.destroy();
  });
});
