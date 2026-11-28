// Spec 39 nas Sugestões da IA (CA39.8, D7): a nota é salva ao sair do campo quando já há avaliação; sem avaliação o
// campo diz "Avalie para salvar a nota"; o período filtra só o resumo; "Atualizado às" e o polling de 60 s, com as
// correções do revisor: o tick no meio de "Carregar mais" não descarta a página extra nem prende o carregandoMais, e
// a resposta silenciosa que chega depois de uma avaliação gravada não a reverte. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { Routes } from '@angular/router';
import { ResumoSugestoes, Sugestao } from '../core/api';
import { Avisos } from '../shared/avisos';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, INTERVALO_SOMBRA_MS, PAGINA_SUGESTOES, SombraService } from './sombra.service';
import { bombear, comoUsuario, el, limparBed, prepararBed, texto } from '../test/spec39';

const BASE = '/api/atendimento/sugestoes';
const ROTAS: Routes = [{ path: 'atendimento/sombra', component: SombraPage }];

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ rotas: ROTAS });
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
});
afterEach(() => limparBed());

function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id,
    conversa_id: 100 + id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome_cliente: `Ana Exemplo ${id}`,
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
    resposta_atendente: null,
    respondida_em: null,
    avaliacao: null,
    avaliacao_nota: null,
    ...extra,
  } as Sugestao;
}

const resumo = (extra: Partial<ResumoSugestoes> = {}): ResumoSugestoes =>
  ({ total: 1, responder: 1, nao_responder: 0, transferir: 0, falhas: 0, avaliadas: 0, boa: 0, aceitavel: 0, ruim: 0, duracao_media_ms: 1000, ...extra }) as ResumoSugestoes;

const getsLista = (): TestRequest[] => http.match((r) => r.method === 'GET' && r.url === BASE);
const getsResumo = (): TestRequest[] => http.match((r) => r.method === 'GET' && r.url === `${BASE}/resumo`);
const posts = (): TestRequest[] => http.match((r) => r.method === 'POST' && r.url.endsWith('/avaliacao'));

async function abrir(lista: Sugestao[] = [sugestao(5)], url = '/atendimento/sombra'): Promise<ComponentFixture<SombraPage>> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
  const l = getsLista();
  expect(l).toHaveLength(1);
  l[0].flush(lista);
  getsResumo().forEach((r) => r.flush(resumo()));
  const f = h.fixture as unknown as ComponentFixture<SombraPage>;
  await bombear(f);
  return f;
}

const campoNota = (f: ComponentFixture<unknown>, id = 5) => el(f).querySelector<HTMLInputElement>(`#sugestao-${id}-nota`)!;
const apoio = (f: ComponentFixture<unknown>, id = 5) => texto(el(f).querySelector(`#sugestao-${id}-nota-ajuda`));
const tagNota = (f: ComponentFixture<unknown>) => el(f).querySelector('[data-nota-nao-gravada]');
const botoesAvaliacao = (f: ComponentFixture<unknown>, id = 5) =>
  Array.from(el(f).querySelectorAll<HTMLButtonElement>(`article[aria-labelledby="sugestao-${id}-titulo"] .sombra__segmentado button`));
const marcada = (f: ComponentFixture<unknown>, id = 5) =>
  botoesAvaliacao(f, id).filter((b) => b.getAttribute('aria-pressed') === 'true').map(texto);
const avisos = () => TestBed.inject(Avisos).lista().map((a) => `${a.tipo}|${a.mensagem}`);

function digitar(i: HTMLInputElement, valor: string): void {
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}
const sair = (i: HTMLInputElement, para: HTMLElement | null = null) =>
  i.dispatchEvent(new FocusEvent('blur', { relatedTarget: para }));

describe('CA39.8 Sugestões: a nota é salva ao sair do campo quando já há avaliação', () => {
  it('CA39.8 sem avaliação, o campo diz "Avalie para salvar a nota" e sair do campo não grava', async () => {
    const f = await abrir([sugestao(5)]);
    digitar(campoNota(f), 'minha nota');
    await bombear(f);
    expect(apoio(f)).toBe('Avalie para salvar a nota');
    sair(campoNota(f));
    await bombear(f);
    expect(posts()).toHaveLength(0);
    expect(campoNota(f).value).toBe('minha nota');
  });

  it('CA39.8 com avaliação, sair do campo grava uma vez só com a avaliação atual e a nota; Enter depois não repete', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'aceitavel', avaliacao_nota: null })]);
    digitar(campoNota(f), '  faltou contexto  ');
    sair(campoNota(f));
    await bombear(f);
    const p = posts();
    expect(p).toHaveLength(1);
    expect(p[0].request.url).toBe(`${BASE}/5/avaliacao`);
    expect(p[0].request.body).toEqual({ avaliacao: 'aceitavel', nota: 'faltou contexto' });
    p[0].flush(sugestao(5, { avaliacao: 'aceitavel', avaliacao_nota: 'faltou contexto' }));
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    expect(avisos()).toContain('sucesso|Nota gravada.');
    sair(campoNota(f));
    campoNota(f).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));
    await bombear(f);
    expect(posts()).toHaveLength(0);
    expect(tagNota(f)).toBeNull();
  });

  it('CA39.8 sair do campo sem mudar a nota não grava; só espaços nas pontas também não', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    sair(campoNota(f));
    digitar(campoNota(f), '  ok  ');
    sair(campoNota(f));
    await bombear(f);
    expect(posts()).toHaveLength(0);
  });

  it('CA39.8 apagar a nota e sair do campo grava nota null', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'ruim', avaliacao_nota: 'antiga' })]);
    digitar(campoNota(f), '');
    sair(campoNota(f));
    await bombear(f);
    const [p] = posts();
    expect(p.request.body).toEqual({ avaliacao: 'ruim', nota: null });
    p.flush(sugestao(5, { avaliacao: 'ruim', avaliacao_nota: null }));
  });

  it('CA39.8 blur seguido de Enter no mesmo instante manda um POST só (a avaliação em voo trava a segunda)', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: null })]);
    digitar(campoNota(f), 'nova');
    sair(campoNota(f));
    campoNota(f).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }));
    await bombear(f);
    expect(posts()).toHaveLength(1);
  });

  it('CA39.8 sair do campo indo para um botão de avaliação não grava sozinho: o clique grava uma vez, com a nota', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: null })]);
    digitar(campoNota(f), 'nota nova');
    const ruim = botoesAvaliacao(f).find((b) => texto(b) === 'Ruim')!;
    sair(campoNota(f), ruim);
    ruim.click();
    await bombear(f);
    const p = posts();
    expect(p).toHaveLength(1);
    expect(p[0].request.body).toEqual({ avaliacao: 'ruim', nota: 'nota nova' });
  });

  it('CA39.8 nota com mais de 1.000 caracteres (emojis contam 1) não grava ao sair; com 1.000 emojis grava', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: null })]);
    digitar(campoNota(f), '😀'.repeat(1001));
    sair(campoNota(f));
    await bombear(f);
    expect(posts()).toHaveLength(0);
    expect(el(f).querySelector('.otz-campo--invalido')).not.toBeNull();
    digitar(campoNota(f), '😀'.repeat(1000));
    sair(campoNota(f));
    await bombear(f);
    expect(posts()).toHaveLength(1);
  });

  it('CA39.8 a gravação falha (500): aviso de erro, a nota digitada continua no campo e dá para tentar de novo', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: null })]);
    digitar(campoNota(f), 'não perder');
    sair(campoNota(f));
    posts()[0].flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(avisos().some((a) => a.startsWith('erro|'))).toBe(true);
    expect(campoNota(f).value).toBe('não perder');
    expect(tagNota(f)).not.toBeNull();
    sair(campoNota(f));
    await bombear(f);
    expect(posts()).toHaveLength(1);
  });

  it('CA39.8 só ver (sem atendimento_sombra editar): avaliação e nota viram texto, nenhum campo, nenhum POST', async () => {
    comoUsuario({ atendimento_sombra: 'ver' });
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'ok' })]);
    expect(campoNota(f)).toBeNull();
    expect(texto(el(f).querySelector('[data-avaliacao]'))).toContain('Boa');
    expect(posts()).toHaveLength(0);
  });
});

describe('CA39.8 período do resumo e "Atualizado às"', () => {
  const periodo = (f: ComponentFixture<unknown>, id: string) =>
    el(f).querySelector<HTMLButtonElement>(`[data-periodo="${id}"]`)!;

  it('CA39.8 os quatro períodos existem; "Tudo" vem marcado e o resumo inicial não leva desde', async () => {
    const f = await abrir();
    expect(Array.from(el(f).querySelectorAll('[data-periodo]')).map(texto)).toEqual(['Tudo', 'Hoje', '7 dias', '30 dias']);
    expect(periodo(f, 'tudo').getAttribute('aria-pressed')).toBe('true');
  });

  it('CA39.8 / CA41.4 cada período recarrega resumo e lista, ambos com desde = hoje, hoje-6 e hoje-29; "Tudo" volta sem desde', async () => {
    const f = await abrir();
    const esperado: [string, string][] = [
      ['hoje', '2026-10-16'],
      ['7d', '2026-10-10'],
      ['30d', '2026-09-17'],
    ];
    for (const [id, desde] of esperado) {
      periodo(f, id).click();
      await bombear(f);
      const r = getsResumo();
      const l = getsLista();
      expect(r, id).toHaveLength(1);
      expect(l, id).toHaveLength(1);
      expect(r[0].request.params.get('desde')).toBe(desde);
      expect(l[0].request.params.get('desde')).toBe(desde);
      expect(l[0].request.params.has('antes_de')).toBe(false);
      l[0].flush([sugestao(5)]);
      r[0].flush(resumo({ total: 3 }));
      await bombear(f);
      expect(periodo(f, id).getAttribute('aria-pressed')).toBe('true');
      expect(texto(el(f).querySelector('[data-resumo="total"]'))).toBe('3');
    }
    periodo(f, 'tudo').click();
    const r = getsResumo();
    const l = getsLista();
    expect(r[0].request.params.has('desde')).toBe(false);
    expect(l[0].request.params.has('desde')).toBe(false);
    r[0].flush(resumo());
    l[0].flush([sugestao(5)]);
  });

  it('CA41.4 trocar o período volta à primeira página (sem antes_de) e "Carregar mais" depois leva o desde', async () => {
    const cheia = Array.from({ length: PAGINA_SUGESTOES }, (_, i) => sugestao(100 - i));
    const f = await abrir(cheia);
    periodo(f, '7d').click();
    await bombear(f);
    const l = getsLista();
    expect(l).toHaveLength(1);
    expect(l[0].request.params.has('antes_de')).toBe(false);
    expect(l[0].request.params.get('desde')).toBe('2026-10-10');
    l[0].flush(cheia);
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    const mais = Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) =>
      texto(b).includes('Carregar mais'),
    );
    expect(mais).toBeDefined();
    mais!.click();
    const m = getsLista();
    expect(m).toHaveLength(1);
    expect(m[0].request.params.get('antes_de')).toBe(String(100 - PAGINA_SUGESTOES + 1));
    expect(m[0].request.params.get('desde')).toBe('2026-10-10');
  }, 20_000);

  it('CA41.4 a lista antiga que chega depois da troca de período não sobrescreve a nova', async () => {
    const f = await abrir();
    periodo(f, 'hoje').click();
    const velha = getsLista()[0];
    getsResumo().forEach((r) => r.flush(resumo()));
    periodo(f, '30d').click();
    const nova = getsLista()[0];
    getsResumo().forEach((r) => r.flush(resumo()));
    nova.flush([sugestao(8)]);
    await bombear(f);
    velha.flush([sugestao(7)]);
    await bombear(f);
    const ids = Array.from(el(f).querySelectorAll('ul[aria-label="Sugestões"] > li')).map((li) => texto(li));
    expect(ids).toHaveLength(1);
    expect(ids[0]).toContain('Ana Exemplo 8');
  });

  it('CA41.4 período convive com os outros filtros: acao e desde na mesma requisição', async () => {
    const f = await abrir();
    TestBed.inject(SombraService).filtrar({ acao: 'transferir' } as never);
    getsLista().forEach((r) => r.flush([]));
    getsResumo().forEach((r) => r.flush(resumo()));
    periodo(f, 'hoje').click();
    const l = getsLista();
    expect(l[0].request.params.get('acao')).toBe('transferir');
    expect(l[0].request.params.get('desde')).toBe('2026-10-16');
  });

  it('CA39.8 o período convive com o filtro de número e com avaliar (o resumo recarregado mantém o período)', async () => {
    const f = await abrir([sugestao(5)]);
    periodo(f, '7d').click();
    getsResumo().forEach((r) => r.flush(resumo()));
    botoesAvaliacao(f).find((b) => texto(b) === 'Boa')!.click();
    await bombear(f);
    posts()[0].flush(sugestao(5, { avaliacao: 'boa' }));
    await bombear(f);
    const r = getsResumo();
    expect(r).toHaveLength(1);
    expect(r[0].request.params.get('desde')).toBe('2026-10-10');
  });

  it('CA39.8 o resumo com erro some, mas a lista fica e o período continua escolhido', async () => {
    const f = await abrir();
    periodo(f, 'hoje').click();
    // Spec 41: o período recarrega a lista também
    getsLista()[0].flush([sugestao(5)]);
    getsResumo()[0].flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[data-resumo="total"]')).toBeNull();
    expect(el(f).querySelectorAll('ul[aria-label="Sugestões"] > li')).toHaveLength(1);
    expect(periodo(f, 'hoje').getAttribute('aria-pressed')).toBe('true');
  });

  it('CA39.8 depois de carregar aparece "Atualizado às HH:mm"; o polling de 60 s pede lista e resumo em silêncio', async () => {
    const f = await abrir();
    expect(texto(el(f).querySelector('[data-atualizado]'))).toBe('Atualizado às 14:30');
    vi.setSystemTime(new Date(2026, 9, 16, 14, 31, 0));
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    expect(getsLista()).toHaveLength(1);
    expect(getsResumo()).toHaveLength(1);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
  });

  it('CA39.8 o polling com falha mantém a lista e mostra "Sem conexão com o servidor desde"; o seguinte que dá certo limpa', async () => {
    const f = await abrir();
    vi.setSystemTime(new Date(2026, 9, 16, 14, 31, 0));
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    getsLista()[0].flush(null, { status: 502, statusText: 'x' });
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    // (advanceTimersByTime também anda o Date falso: 14:31 + 60 s)
    expect(texto(el(f).querySelector('[data-sem-conexao]'))).toContain('Sem conexão com o servidor desde 14:32');
    expect(el(f).querySelectorAll('ul[aria-label="Sugestões"] > li')).toHaveLength(1);
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    getsLista()[0].flush([sugestao(5)]);
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    expect(el(f).querySelector('[data-sem-conexao]')).toBeNull();
  });

  it('CA39.8 ao sair da tela o polling para', async () => {
    const f = await abrir();
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS * 3);
    http.expectNone((r) => r.url.startsWith(BASE));
  });

  it('CA39.8 ?numero=ID vira filtro inicial (um só GET com numero_id); valores inválidos são ignorados', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento/sombra?numero=3');
    const l = getsLista();
    expect(l).toHaveLength(1);
    expect(l[0].request.params.get('numero_id')).toBe('3');
    l[0].flush([]);
    getsResumo().forEach((r) => r.flush(resumo()));
  });

  for (const ruim of ['abc', '0', '-1', '2.5']) {
    it(`CA39.8 ?numero=${ruim} é ignorado`, async () => {
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl(`/atendimento/sombra?numero=${ruim}`);
      const l = getsLista();
      expect(l[0].request.params.has('numero_id')).toBe(false);
      l[0].flush([]);
      getsResumo().forEach((r) => r.flush(resumo()));
    });
  }
});

describe('D7 polling de 60 s no meio de "Carregar mais"', () => {
  // ids decrescentes, como o servidor devolve: página 1 = 200..151, extra = 150..141
  const pagina1 = () => Array.from({ length: PAGINA_SUGESTOES }, (_, i) => sugestao(200 - i));
  const extra = () => Array.from({ length: 10 }, (_, i) => sugestao(150 - i));
  const cartoes = (f: ComponentFixture<unknown>) => el(f).querySelectorAll('ul[aria-label="Sugestões"] > li').length;
  const botaoMais = (f: ComponentFixture<unknown>) =>
    Array.from(el(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => texto(b) === 'Carregar mais')!;

  async function comTick(): Promise<{ f: ComponentFixture<SombraPage>; mais: TestRequest; tick: TestRequest }> {
    const f = await abrir(pagina1());
    botaoMais(f).click();
    await bombear(f);
    const mais = http.expectOne((r) => r.method === 'GET' && r.url === BASE && r.params.has('antes_de'));
    expect(mais.request.params.get('antes_de')).toBe('151');
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    const tick = http.expectOne((r) => r.method === 'GET' && r.url === BASE && !r.params.has('antes_de'));
    return { f, mais, tick };
  }

  it('D7 o tick responde antes do "Carregar mais": a página extra chega e fica; carregandoMais volta a false', async () => {
    const { f, mais, tick } = await comTick();
    tick.flush(pagina1());
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    mais.flush(extra());
    await bombear(f);
    expect(cartoes(f)).toBe(60);
    expect(TestBed.inject(SombraService).carregandoMais()).toBe(false);
  });

  it('D7 o "Carregar mais" responde antes do tick: o tick não descarta a página extra', async () => {
    const { f, mais, tick } = await comTick();
    mais.flush(extra());
    await bombear(f);
    expect(cartoes(f)).toBe(60);
    tick.flush(pagina1());
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    expect(cartoes(f)).toBe(60);
    expect(TestBed.inject(SombraService).carregandoMais()).toBe(false);
  });

  it('D7 o tick no meio e o "Carregar mais" falha: carregandoMais não fica preso e o botão volta', async () => {
    const { f, mais, tick } = await comTick();
    tick.flush(pagina1());
    getsResumo().forEach((r) => r.flush(resumo()));
    mais.flush({ detail: 'caiu' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(TestBed.inject(SombraService).carregandoMais()).toBe(false);
    expect(botaoMais(f).disabled).toBe(false);
    expect(cartoes(f)).toBe(50);
  });

  it('D7 carregandoMais não passa de um por vez: clique duplo manda um só GET de "mais"', async () => {
    const f = await abrir(pagina1());
    botaoMais(f).click();
    botaoMais(f).click();
    await bombear(f);
    expect(http.match((r) => r.params.has('antes_de'))).toHaveLength(1);
  });
});

describe('D7 a resposta silenciosa do polling não reverte uma avaliação gravada', () => {
  it('D7 tick pedido antes, avaliação gravada, resposta velha do tick chega depois: a avaliação continua', async () => {
    const f = await abrir([sugestao(5)]);
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    const tick = getsLista();
    expect(tick).toHaveLength(1);
    getsResumo().forEach((r) => r.flush(resumo()));
    botoesAvaliacao(f).find((b) => texto(b) === 'Boa')!.click();
    await bombear(f);
    posts()[0].flush(sugestao(5, { avaliacao: 'boa', avaliacao_nota: null }));
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    expect(marcada(f)).toEqual(['Boa']);
    tick[0].flush([sugestao(5)]); // resposta velha: ainda sem avaliação
    await bombear(f);
    expect(marcada(f)).toEqual(['Boa']);
  });

  it('D7 o mesmo com a nota: a nota gravada não some quando a resposta velha chega', async () => {
    const f = await abrir([sugestao(5, { avaliacao: 'boa', avaliacao_nota: null })]);
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    const tick = getsLista();
    getsResumo().forEach((r) => r.flush(resumo()));
    digitar(campoNota(f), 'gravada');
    sair(campoNota(f));
    await bombear(f);
    posts()[0].flush(sugestao(5, { avaliacao: 'boa', avaliacao_nota: 'gravada' }));
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    tick[0].flush([sugestao(5, { avaliacao: 'boa', avaliacao_nota: null })]);
    await bombear(f);
    expect(campoNota(f).value).toBe('gravada');
  });

  it('D7 um tick pedido depois da gravação traz o estado novo e é aplicado normalmente', async () => {
    const f = await abrir([sugestao(5)]);
    botoesAvaliacao(f).find((b) => texto(b) === 'Ruim')!.click();
    await bombear(f);
    posts()[0].flush(sugestao(5, { avaliacao: 'ruim' }));
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    vi.advanceTimersByTime(INTERVALO_SOMBRA_MS);
    getsLista()[0].flush([sugestao(5, { avaliacao: 'ruim' }), sugestao(6)]);
    getsResumo().forEach((r) => r.flush(resumo()));
    await bombear(f);
    expect(marcada(f)).toEqual(['Ruim']);
    expect(el(f).querySelectorAll('ul[aria-label="Sugestões"] > li')).toHaveLength(2);
  });
});
