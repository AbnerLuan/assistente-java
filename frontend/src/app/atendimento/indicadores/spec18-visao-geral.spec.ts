// Spec 18 (painel): Visão geral no design system do Otimiza. API sempre simulada
// (HttpTestingController). Ataque: CA18.4 os quatro estados (carregando, erro de primeira carga,
// vazio, normal) com otz-estado e as ilustrações locais; CA18.6 erro numa recarga do MESMO filtro
// mantém os dados com otz-mensagem--erro e "Tentar de novo", e com filtro diferente vira erro de tela
// cheia sem misturar "Sem resposta agora"/saúde com os KPIs; o ao vivo não roda durante uma carga e
// segue o filtro exibido; Exportar com o filtro exibido; "Ver todas" volta a 10 a cada visita e o
// erro da lista aparece na visita seguinte; tendência com ícone e texto; milhar; CA18.5 os três
// gráficos com zero, vazio, negativo, enorme e NaN, só com --otz-color-chart-*, legenda e tabela
// alternativa com os mesmos números; CA18.8 termos proibidos.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpRequest, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { ConversaSemResposta, Indicadores, IndicadoresPorDia, SemRespostaAgora, TemposIndicador } from '../../core/api';
import { TEXTOS, EntradaAjuda, textoDe } from '../../shared/ajuda/textos';
import { IndicadoresPage } from './indicadores.page';
import { INTERVALO_INDICADORES_MS, IndicadoresService, SEM_RESPOSTA_NA_TELA, SEM_RESPOSTA_TODAS, dataIso } from './indicadores.service';
import { SerieDiaria } from './serie-diaria';
import { MapaCalor } from './mapa-calor';
import { BarraProporcional, larguraProporcional } from './barra-proporcional';

@Component({ template: '<p data-outra>outra</p>' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const BASE = '/api/atendimento/indicadores';
const SR = `${BASE}/sem-resposta`;
const CSV = `${BASE}.csv`;
const URL_A = '/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17&numero=2';
const URL_B = '/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17&numero=3';
const URL_PERIODO = '/atendimento/indicadores?periodo=personalizado&desde=2026-09-01&ate=2026-09-07&numero=2';

// ------------------------------------------------------------------------------------------
// Dados

function t(mediana: number | null, p90: number | null = mediana, amostras = mediana === null ? 0 : 3): TemposIndicador {
  return { mediana_s: mediana, p90_s: p90, amostras };
}

function totais(conversas: number, taxa: number | null, mediana: number | null, espera: number | null) {
  return {
    volume: { conversas_atendidas: conversas, contatos_novos: 2, mensagens_recebidas: conversas * 3 + 1 },
    ia: { ligada: true, conversas, resolvidas: 1, taxa },
    tempos: {
      rodadas: conversas + 1,
      respondidas_ia: 3,
      respondidas_colaborador: 1,
      sem_resposta: 1,
      primeira_resposta: t(mediana),
      primeira_resposta_ia: t(mediana),
      primeira_resposta_colaborador: t(mediana),
      espera_transferencia: t(espera),
    },
    transferencias: {
      total: 3,
      por_motivo: [
        { motivo: 'ia', rotulo: 'pedida pela empresa', total: 2 },
        { motivo: 'erro_ia', rotulo: 'falhas seguidas do sistema da empresa', total: 1 },
      ],
      sem_resposta: 1,
      com_realerta: 2,
    },
    fora_do_horario: { rodadas: 1, respondidas: 0 },
  };
}

function dias(n: number, inicio = '2026-10-11'): IndicadoresPorDia[] {
  const base = new Date(`${inicio}T12:00:00`);
  return Array.from({ length: n }, (_, i) => {
    const d = new Date(base);
    d.setDate(d.getDate() + i);
    return { dia: dataIso(d), conversas: i + 1, respondidas_ia: i, respondidas_colaborador: i ? 1 : 0 };
  });
}

function mapa(valor = 0): number[][] {
  const m = Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => valor));
  m[1][14] = 23;
  m[0][9] = 1;
  return m;
}

function indicadores(extra: Partial<Indicadores> = {}, conversas = 4): Indicadores {
  return {
    ...totais(conversas, 0.25, 90, 600),
    periodo: { desde: '2026-10-11', ate: '2026-10-17', dias: 7 },
    numero_id: 2,
    numeros: [
      { numero_id: 2, apelido: 'ana' },
      { numero_id: 3, apelido: 'Carla' },
    ],
    por_numero: [
      { numero_id: 2, apelido: 'ana', conversas: 10, respondidas_ia: 7, transferencias_recebidas: 2, primeira_resposta_colaborador: t(30, 45), espera_transferencia: t(null), sem_resposta: 1 },
    ],
    por_dia: dias(7),
    mapa_hora: mapa(),
    saude: {
      numeros: {
        conectados: 1,
        ativos: 2,
        lista: [
          { numero_id: 2, apelido: 'ana', status: 'conectado', status_em: '2026-10-17T10:00:00' },
          { numero_id: 3, apelido: 'Carla', status: 'desconectado', status_em: null },
        ],
      },
      pedidos: 40,
      falhas: { total: 2, por_codigo: { timeout: 2 } },
      duracao_ms: { mediana: 1200, p90: 4000, amostras: 40 },
      descartadas: { total: 0, por_motivo: {} },
    },
    sombra: { avaliadas: 10, boa: 8, taxa_boa: 0.8 },
    anterior: { ...totais(2, 0.2, 90, 600), desde: '2026-10-04', ate: '2026-10-10' },
    sem_resposta_min: 15,
    ...extra,
  } as Indicadores;
}

function conversa(id: number, extra: Partial<ConversaSemResposta> = {}): ConversaSemResposta {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'ana',
    nome: `Cliente ${id}`,
    estado: 'ia',
    desde: '2026-10-17T09:00:00',
    ultima_em: '2026-10-17T09:05:00',
    ultima_mensagem: 'quero saber do pedido',
    ...extra,
  };
}

function semResposta(total = 12, n = 2, numero = 'ana'): SemRespostaAgora {
  return {
    total,
    sem_resposta_min: 15,
    conversas: Array.from({ length: n }, (_, i) => conversa(10 + i, { numero_apelido: numero, nome: `Cliente ${numero} ${i}` })),
  };
}

function zerado(): Indicadores {
  const d = indicadores();
  const z = {
    volume: { conversas_atendidas: 0, contatos_novos: 0, mensagens_recebidas: 0 },
    ia: { ligada: false, conversas: 0, resolvidas: 0, taxa: null },
    tempos: {
      rodadas: 0,
      respondidas_ia: 0,
      respondidas_colaborador: 0,
      sem_resposta: 0,
      primeira_resposta: t(null),
      primeira_resposta_ia: t(null),
      primeira_resposta_colaborador: t(null),
      espera_transferencia: t(null),
    },
    transferencias: { total: 0, por_motivo: [], sem_resposta: 0, com_realerta: 0 },
    fora_do_horario: { rodadas: 0, respondidas: 0 },
  };
  return { ...d, ...z, por_numero: [], anterior: { ...z, desde: '2026-10-04', ate: '2026-10-10' } } as Indicadores;
}

// ------------------------------------------------------------------------------------------
// Harness

let http: HttpTestingController;

function configurar(): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'atendimento/indicadores', component: IndicadoresPage },
        { path: 'atendimento/:id', component: Vazio },
        { path: 'login', component: Vazio },
        { path: 'outra', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

async function abrir(url = URL_A): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  await bombear(h);
  return h;
}

const eh = (url: string, saude?: boolean) => (r: HttpRequest<unknown>) =>
  r.url === url && (saude === undefined || r.params.has('so_saude') === saude);

function pendentes(url: string, saude?: boolean): TestRequest[] {
  return http.match(eh(url, saude)).filter((r) => !r.cancelled);
}

function responderTudo(dados: Indicadores = indicadores(), sr: SemRespostaAgora = semResposta()): void {
  for (const r of pendentes(BASE, false)) r.flush(dados as Qualquer);
  for (const r of pendentes(SR)) r.flush(sr as Qualquer);
}

async function aberta(url = URL_A, dados = indicadores(), sr = semResposta()): Promise<RouterTestingHarness> {
  const h = await abrir(url);
  responderTudo(dados, sr);
  await bombear(h);
  return h;
}

function raiz(h: RouterTestingHarness): HTMLElement {
  return h.routeNativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

function botao(h: RouterTestingHarness, rotulo: string | RegExp, dentro: ParentNode = raiz(h)): HTMLButtonElement | undefined {
  return Array.from(dentro.querySelectorAll<HTMLButtonElement>('button')).find((b) =>
    typeof rotulo === 'string' ? texto(b) === rotulo : rotulo.test(texto(b)),
  );
}

function valor(h: RouterTestingHarness, chave: string): string {
  return texto(raiz(h).querySelector(`[data-destaque="${chave}"] .otz-kpi__valor[data-valor]`));
}

function falhar(r: TestRequest, codigo = 500, detalhe = 'erro interno'): void {
  if (codigo === 0) r.error(new ProgressEvent('error'), { status: 0, statusText: '' });
  else r.flush({ detail: detalhe }, { status: codigo, statusText: 'x' });
}

function css(): string {
  return Array.from(document.querySelectorAll('style')).map((s) => s.textContent ?? '').join('\n');
}

function criar<T>(tipo: new (...a: Qualquer[]) => T, entradas: Record<string, unknown>) {
  const f = TestBed.createComponent(tipo);
  for (const [k, v] of Object.entries(entradas)) f.componentRef.setInput(k, v);
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

const SEM_LIXO = /NaN|Infinity|undefined|null/;

beforeEach(() => configurar());
afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

// ==========================================================================================
describe('CA18.4 os quatro estados', () => {
  it('carregando (primeira carga): faixa de KPIs com esqueleto e otz-estado com a ilustração local', async () => {
    const h = await abrir();
    const carregando = raiz(h).querySelector('[data-carregando]')!;
    expect(carregando).not.toBeNull();
    expect(carregando.getAttribute('aria-busy')).toBe('true');
    expect(carregando.querySelector('.otz-kpi-faixa')).not.toBeNull();
    expect(Array.from(carregando.querySelectorAll('.otz-kpi__rotulo')).map((r) => texto(r))).toEqual([
      'Conversas atendidas',
      'Resolvidas pela IA',
      'Primeira resposta (mediana)',
      'Espera depois da transferência (mediana)',
      'Sem resposta agora',
    ]);
    const estado = raiz(h).querySelector('.otz-estado[aria-busy="true"]')!;
    expect(texto(estado)).toContain('Carregando a visão geral');
    const img = estado.querySelector('img.otz-estado__ilustracao')!;
    expect(img.getAttribute('src')).toBe('otz/ilustracoes/wait.svg');
    expect(img.getAttribute('alt')).toBe('');
    expect(raiz(h).querySelector('[data-destaque]')).toBeNull();
    responderTudo();
    await bombear(h);
    expect(raiz(h).querySelector('[data-carregando]')).toBeNull();
  });

  it('erro na primeira carga: otz-estado de tela cheia com a ilustração, a mensagem e "Tentar de novo"', async () => {
    const h = await abrir();
    falhar(pendentes(BASE, false)[0]);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h);
    const erro = raiz(h).querySelector('[data-erro="carga"]')!;
    expect(erro.classList.contains('otz-estado')).toBe(true);
    expect(erro.getAttribute('role')).toBe('alert');
    expect(erro.querySelector('img')!.getAttribute('src')).toBe('otz/ilustracoes/generic-system-error.svg');
    expect(texto(erro)).toContain('Não conseguimos carregar a visão geral');
    expect(texto(erro)).toContain('erro interno');
    expect(raiz(h).querySelector('[data-erro="recarga"]')).toBeNull();
    expect(raiz(h).querySelector('[data-destaque]')).toBeNull();
    expect(raiz(h).querySelector('#sem-resposta-agora')).toBeNull();
    botao(h, 'Tentar de novo', erro)!.click();
    await bombear(h);
    // (http.match tira o pedido da fila: guarda e responde o mesmo)
    const novos = pendentes(BASE, false);
    expect(novos.length).toBe(1);
    novos[0].flush(indicadores() as Qualquer);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h);
    expect(raiz(h).querySelector('[data-erro]')).toBeNull();
    expect(valor(h, 'conversas')).toBe('4');
  });

  it('vazio: otz-estado com a ilustração e a ação "Ver os últimos 30 dias", que troca o período na URL', async () => {
    const h = await aberta(URL_A, zerado(), { total: 0, sem_resposta_min: 15, conversas: [] });
    const vazio = raiz(h).querySelector('[data-vazio]')!;
    expect(vazio.querySelector('.otz-estado')).not.toBeNull();
    expect(vazio.querySelector('img')!.getAttribute('src')).toBe('otz/ilustracoes/empty-state.svg');
    expect(texto(vazio)).toContain('Nenhuma mensagem neste período');
    expect(texto(vazio)).toContain('entre 11/10 e 17/10');
    expect(texto(raiz(h))).not.toMatch(SEM_LIXO);
    botao(h, 'Ver os últimos 30 dias', vazio)!.click();
    await bombear(h);
    const router = TestBed.inject(Router);
    expect(router.parseUrl(router.url).queryParams['periodo']).toBe('30d');
    // O número escolhido continua
    expect(router.parseUrl(router.url).queryParams['numero']).toBe('2');
    responderTudo();
  });

  it('normal: cabeçalho otz-cabecalho-pagina com período, número, Atualizar e Exportar; KPIs, três gráficos em otz-card', async () => {
    const h = await aberta();
    const cab = raiz(h).querySelector('header.otz-cabecalho-pagina')!;
    expect(texto(cab.querySelector('.otz-cabecalho-pagina__titulo'))).toBe('Visão geral');
    const acoes = cab.querySelector('.otz-cabecalho-pagina__acoes')!;
    expect(acoes.querySelector('.otz-segmentado [data-periodo="personalizado"]')!.getAttribute('aria-pressed')).toBe('true');
    expect(acoes.querySelector('.otz-campo select#indicadores-numero')).not.toBeNull();
    for (const r of ['Atualizar', 'Exportar CSV']) {
      const b = botao(h, r, acoes)!;
      expect(b.classList.contains('otz-botao--secundario'), r).toBe(true);
    }
    expect(raiz(h).querySelectorAll('.otz-kpi-faixa[data-destaques] > .otz-kpi').length).toBe(5);
    for (const [id, componente] of [
      ['titulo-serie', 'app-serie-diaria'],
      ['titulo-transferencias', 'app-barra-proporcional'],
      ['titulo-mapa', 'app-mapa-calor'],
    ]) {
      const card = raiz(h).querySelector(`section.otz-card[aria-labelledby="${id}"]`)!;
      expect(card, id).not.toBeNull();
      expect(card.querySelector(`.otz-secao__cabecalho #${id}`), id).not.toBeNull();
      expect(card.querySelector(componente), componente).not.toBeNull();
    }
    expect(texto(raiz(h).querySelector('[data-destaque="sem-resposta"]'))).toContain('Conversas ao vivo, fora do período escolhido');
    // Por colaborador em otz-tabela dentro de otz-tabela-rolagem
    const tabela = raiz(h).querySelector('table[data-por-colaborador]')!;
    expect(tabela.classList.contains('otz-tabela')).toBe(true);
    expect(tabela.parentElement!.classList.contains('otz-tabela-rolagem')).toBe(true);
    expect(texto(raiz(h))).not.toMatch(SEM_LIXO);
  });

  it('CA18.1 ilustrações e ícones são locais: nenhum src/href com http, CDN ou fonte externa', async () => {
    const h = await aberta(URL_A, zerado(), { total: 0, sem_resposta_min: 15, conversas: [] });
    const html = raiz(h).innerHTML;
    expect(html).not.toMatch(/https?:\/\/|fonts\.googleapis|cdn\./i);
    for (const img of Array.from(raiz(h).querySelectorAll('img'))) {
      expect(img.getAttribute('src')).toMatch(/^otz\/ilustracoes\/[a-z-]+\.svg$/);
    }
  });
});

// ==========================================================================================
describe('CA18.6 erro numa recarga do mesmo filtro', () => {
  for (const codigo of [500, 0, 503, 422]) {
    it(`Atualizar que falha (${codigo}): os dados ficam, otz-mensagem--erro com "Tentar de novo"`, async () => {
      const h = await aberta();
      botao(h, 'Atualizar')!.click();
      await bombear(h);
      // Durante a recarga os dados continuam e o período diz "atualizando"
      expect(valor(h, 'conversas')).toBe('4');
      expect(texto(raiz(h).querySelector('.indicadores__periodo'))).toContain('atualizando');
      falhar(pendentes(BASE, false)[0], codigo);
      for (const r of pendentes(SR)) r.flush(semResposta(5, 1) as Qualquer);
      await bombear(h);
      const aviso = raiz(h).querySelector('[data-erro="recarga"]')!;
      expect(aviso).not.toBeNull();
      expect(aviso.classList.contains('otz-mensagem')).toBe(true);
      expect(aviso.classList.contains('otz-mensagem--erro')).toBe(true);
      expect(aviso.getAttribute('role')).toBe('alert');
      expect(texto(aviso)).toContain('Os números abaixo são da última carga.');
      expect(raiz(h).querySelector('[data-erro="carga"]')).toBeNull();
      // Tudo continua na tela
      expect(valor(h, 'conversas')).toBe('4');
      expect(raiz(h).querySelectorAll('[data-destaque]').length).toBe(5);
      expect(raiz(h).querySelector('[data-serie]')).not.toBeNull();
      expect(raiz(h).querySelector('[data-saude-numeros]')).not.toBeNull();
      expect(texto(raiz(h).querySelector('.indicadores__periodo'))).not.toContain('atualizando');
      // "Tentar de novo" refaz o mesmo pedido e, dando certo, o aviso some
      botao(h, 'Tentar de novo', aviso)!.click();
      await bombear(h);
      const [r] = pendentes(BASE, false);
      expect([r.request.params.get('desde'), r.request.params.get('ate'), r.request.params.get('numero_id')]).toEqual([
        '2026-10-11',
        '2026-10-17',
        '2',
      ]);
      r.flush(indicadores({}, 9) as Qualquer);
      for (const s of pendentes(SR)) s.flush(semResposta() as Qualquer);
      await bombear(h);
      expect(raiz(h).querySelector('[data-erro="recarga"]')).toBeNull();
      expect(valor(h, 'conversas')).toBe('9');
    });
  }

  it('duas recargas falhando seguidas: um aviso só, dados ainda os da primeira carga', async () => {
    const h = await aberta();
    for (let i = 0; i < 2; i++) {
      botao(h, 'Atualizar')!.click();
      await bombear(h);
      falhar(pendentes(BASE, false)[0]);
      for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
      await bombear(h);
    }
    expect(raiz(h).querySelectorAll('[data-erro="recarga"]').length).toBe(1);
    expect(valor(h, 'conversas')).toBe('4');
  });

  it('voltar para o mesmo filtro pela URL (outro preset com as mesmas datas não conta): recarga vira erro de tela cheia só se o filtro mudou', async () => {
    // Mesmo período e número com outra escrita na URL (ordem dos parâmetros) ainda é o mesmo filtro
    const h = await aberta();
    await TestBed.inject(Router).navigateByUrl(
      '/atendimento/indicadores?numero=2&ate=2026-10-17&desde=2026-10-11&periodo=personalizado',
    );
    await bombear(h);
    const pedidos = pendentes(BASE, false);
    if (pedidos.length) {
      falhar(pedidos[0]);
      for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
      await bombear(h);
      expect(raiz(h).querySelector('[data-erro="recarga"]')).not.toBeNull();
      expect(valor(h, 'conversas')).toBe('4');
    }
  });
});

// ==========================================================================================
describe('CA18.6 erro com filtro diferente', () => {
  for (const [nome, url] of [
    ['outro número', URL_B],
    ['outro período, mesmo número', URL_PERIODO],
  ] as const) {
    it(`${nome}: os dados antigos saem e fica o erro de tela cheia, sem lista nem saúde do filtro antigo`, async () => {
      const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
      await TestBed.inject(Router).navigateByUrl(url);
      await bombear(h);
      // A lista do filtro novo chega antes do erro
      for (const r of pendentes(SR)) r.flush(semResposta(1, 1, 'Carla') as Qualquer);
      await bombear(h);
      falhar(pendentes(BASE, false)[0]);
      await bombear(h);
      expect(raiz(h).querySelector('[data-erro="carga"]')).not.toBeNull();
      expect(raiz(h).querySelector('[data-erro="recarga"]')).toBeNull();
      expect(raiz(h).querySelector('[data-destaque]')).toBeNull();
      expect(raiz(h).querySelector('#sem-resposta-agora')).toBeNull();
      expect(raiz(h).querySelector('[data-saude-numeros]')).toBeNull();
      const corpo = texto(raiz(h));
      expect(corpo).not.toContain('Cliente ana');
      expect(corpo).not.toContain('11/10/2026 a 17/10/2026');
      // "Tentar de novo" pede o filtro novo (o da URL), não o antigo
      botao(h, 'Tentar de novo')!.click();
      await bombear(h);
      const [r] = pendentes(BASE, false);
      const esperado = new URLSearchParams(url.split('?')[1]);
      expect(r.request.params.get('desde')).toBe(esperado.get('desde'));
      expect(r.request.params.get('numero_id')).toBe(esperado.get('numero'));
      r.flush(indicadores({}, 33) as Qualquer);
      responderTudo(indicadores({}, 33), semResposta(1, 1, 'Carla'));
      await bombear(h);
      expect(valor(h, 'conversas')).toBe('33');
      expect(valor(h, 'sem-resposta')).toBe('1');
    });
  }

  it('erro do filtro novo com a lista antiga ainda pendente: a lista antiga, chegando depois, não volta para a tela', async () => {
    const h = await aberta();
    botao(h, 'Atualizar')!.click();
    await bombear(h);
    // Uma lista do filtro A fica pendente (a do Atualizar); depois troca para B
    const listaA = pendentes(SR);
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    await TestBed.inject(Router).navigateByUrl(URL_B);
    await bombear(h);
    falhar(pendentes(BASE, false)[0]);
    await bombear(h);
    for (const r of listaA) r.flush(semResposta(77, 2, 'ana') as Qualquer);
    for (const r of pendentes(SR)) r.flush(semResposta(1, 1, 'Carla') as Qualquer);
    await bombear(h);
    expect(raiz(h).querySelector('[data-erro="carga"]')).not.toBeNull();
    expect(texto(raiz(h))).not.toContain('77');
    expect(texto(raiz(h))).not.toContain('Cliente ana');
  });

  it('número novo carrega mas a lista dele falha: a lista e o KPI "Sem resposta agora" não mostram os do número antigo', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    expect(valor(h, 'sem-resposta')).toBe('12');
    await TestBed.inject(Router).navigateByUrl(URL_B);
    await bombear(h);
    pendentes(BASE, false)[0].flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    expect(valor(h, 'conversas')).toBe('50');
    const secao = raiz(h).querySelector('#sem-resposta-agora')!;
    // Os clientes do número 2 (ana) não podem aparecer ao lado dos números do número 3
    expect(texto(secao)).not.toContain('Cliente ana');
    expect(valor(h, 'sem-resposta')).not.toBe('12');
    expect(texto(secao)).toContain('Tentar de novo');
  });
});

// ==========================================================================================
describe('Ao vivo (60 s) e filtro exibido', () => {
  it('não roda durante uma carga: nenhum so_saude nem lista extra enquanto o Atualizar está pendente', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const h = await aberta();
    botao(h, 'Atualizar')!.click();
    await bombear(h, 2);
    const carga = pendentes(BASE, false);
    const lista = pendentes(SR);
    expect(carga.length).toBe(1);
    expect(lista.length).toBe(1);
    vi.advanceTimersByTime(INTERVALO_INDICADORES_MS);
    await bombear(h, 2);
    expect(pendentes(BASE, true).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
    carga[0].flush(indicadores() as Qualquer);
    lista[0].flush(semResposta() as Qualquer);
    await bombear(h, 2);
    // Terminada a carga, o ciclo seguinte volta a atualizar
    vi.advanceTimersByTime(INTERVALO_INDICADORES_MS);
    await bombear(h, 2);
    const saude = pendentes(BASE, true);
    const lista2 = pendentes(SR);
    expect(saude.length).toBe(1);
    expect(lista2.length).toBe(1);
    saude[0].flush({ saude: indicadores().saude, sombra: indicadores().sombra } as Qualquer);
    lista2[0].flush(semResposta() as Qualquer);
  });

  it('durante a troca de filtro (B pendente) o ao vivo não roda; depois do erro de B, nada de ao vivo sem dados', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const h = await aberta();
    await TestBed.inject(Router).navigateByUrl(URL_B);
    await bombear(h, 2);
    vi.advanceTimersByTime(INTERVALO_INDICADORES_MS);
    await bombear(h, 2);
    expect(pendentes(BASE, true).length).toBe(0);
    falhar(pendentes(BASE, false)[0]);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h, 2);
    vi.advanceTimersByTime(INTERVALO_INDICADORES_MS);
    await bombear(h, 2);
    expect(pendentes(BASE, true).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
  });

  it('depois de uma recarga que falhou, o ao vivo segue o filtro exibido', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const h = await aberta();
    botao(h, 'Atualizar')!.click();
    await bombear(h, 2);
    falhar(pendentes(BASE, false)[0]);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h, 2);
    vi.advanceTimersByTime(INTERVALO_INDICADORES_MS);
    await bombear(h, 2);
    const [s] = pendentes(BASE, true);
    expect(s).toBeDefined();
    expect([s.request.params.get('desde'), s.request.params.get('numero_id')]).toEqual(['2026-10-11', '2']);
    const [l] = pendentes(SR);
    expect(l.request.params.get('numero_id')).toBe('2');
    s.flush({ saude: indicadores().saude, sombra: indicadores().sombra } as Qualquer);
    l.flush(semResposta() as Qualquer);
  });

  it('a resposta do ao vivo que chega depois de uma carga nova é descartada (a saúde da carga vale)', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const h = await aberta();
    vi.advanceTimersByTime(INTERVALO_INDICADORES_MS);
    await bombear(h, 2);
    const [aoVivo] = pendentes(BASE, true);
    const listaAoVivo = pendentes(SR);
    botao(h, 'Atualizar')!.click();
    await bombear(h, 2);
    const d = indicadores();
    pendentes(BASE, false)[0].flush({ ...d, saude: { ...d.saude, numeros: { ...d.saude.numeros, conectados: 2 } } } as Qualquer);
    const listaNova = pendentes(SR).filter((r) => !listaAoVivo.includes(r));
    for (const r of listaNova) r.flush(semResposta(4, 1) as Qualquer);
    aoVivo.flush({ saude: { ...d.saude, numeros: { ...d.saude.numeros, conectados: 0 } }, sombra: d.sombra } as Qualquer);
    for (const r of listaAoVivo) r.flush(semResposta(99, 2) as Qualquer);
    await bombear(h, 2);
    expect(texto(raiz(h))).toContain('2 de 2');
    expect(valor(h, 'sem-resposta')).toBe('4');
  });

  it('Exportar usa o filtro exibido, não o pedido pendente', async () => {
    const criar = vi.fn(() => 'blob:falso');
    const original = { criar: URL.createObjectURL, revogar: URL.revokeObjectURL };
    URL.createObjectURL = criar as Qualquer;
    URL.revokeObjectURL = vi.fn() as Qualquer;
    const clique = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    try {
      const h = await aberta();
      await TestBed.inject(Router).navigateByUrl(URL_B);
      await bombear(h);
      botao(h, 'Exportar CSV')!.click();
      await bombear(h, 2);
      const [r] = pendentes(CSV);
      expect(r.request.params.get('numero_id')).toBe('2');
      expect(r.request.params.get('desde')).toBe('2026-10-11');
      r.flush(new Blob(['x']));
      responderTudo();
      await bombear(h);
    } finally {
      URL.createObjectURL = original.criar;
      URL.revokeObjectURL = original.revogar;
      clique.mockRestore();
    }
  });

  it('erro do Exportar: otz-mensagem--erro com role=alert, sem tirar os dados', async () => {
    const h = await aberta();
    botao(h, 'Exportar CSV')!.click();
    await bombear(h, 2);
    pendentes(CSV)[0].flush(new Blob(['{}']), { status: 500, statusText: 'x' });
    await bombear(h);
    const erro = raiz(h).querySelector('[data-erro="exportar"]')!;
    expect(erro.classList.contains('otz-mensagem--erro')).toBe(true);
    expect(erro.getAttribute('role')).toBe('alert');
    expect(valor(h, 'conversas')).toBe('4');
  });

  it('Exportar sem dados na tela (filtro novo falhou) não pede o CSV de outro filtro', async () => {
    const h = await aberta();
    await TestBed.inject(Router).navigateByUrl(URL_B);
    await bombear(h);
    falhar(pendentes(BASE, false)[0]);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h);
    botao(h, 'Exportar CSV')!.click();
    await bombear(h, 2);
    expect(pendentes(CSV)).toEqual([]);
  });
});

// ==========================================================================================
describe('"Ver todas" volta a 10 a cada visita', () => {
  it('visita 1 com "Ver todas"; visita 2 pede 10 e não mostra a lista longa enquanto carrega', async () => {
    const h = await aberta();
    botao(h, 'Ver todas (12)')!.click();
    await bombear(h, 2);
    const [todas] = pendentes(SR);
    expect(todas.request.params.get('limite')).toBe(String(SEM_RESPOSTA_TODAS));
    todas.flush(semResposta(12, 12) as Qualquer);
    await bombear(h);
    expect(raiz(h).querySelectorAll('[data-sem-resposta] tbody tr').length).toBe(12);

    const router = TestBed.inject(Router);
    await router.navigateByUrl('/outra');
    await bombear(h);
    await router.navigateByUrl(URL_A);
    await bombear(h);
    const pedidos = pendentes(SR);
    expect(pedidos.length).toBe(1);
    expect(pedidos[0].request.params.get('limite')).toBe(String(SEM_RESPOSTA_NA_TELA));
    // Enquanto a lista não chega, nada da lista longa
    expect(raiz(h).querySelectorAll('[data-sem-resposta] tbody tr').length).toBe(0);
    pedidos[0].flush(semResposta(12, 10) as Qualquer);
    responderTudo(indicadores(), semResposta(12, 10));
    await bombear(h);
    expect(raiz(h).querySelectorAll('[data-sem-resposta] tbody tr').length).toBe(10);
    expect(botao(h, 'Ver todas (12)')).toBeDefined();
  });

  it('o erro da lista aparece na visita seguinte (a lista longa da anterior não o esconde)', async () => {
    const h = await aberta();
    botao(h, 'Ver todas (12)')!.click();
    await bombear(h, 2);
    pendentes(SR)[0].flush(semResposta(12, 12) as Qualquer);
    await bombear(h);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/outra');
    await bombear(h);
    await router.navigateByUrl(URL_A);
    await bombear(h);
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    const secao = raiz(h).querySelector('#sem-resposta-agora')!;
    expect(secao.querySelector('[data-sem-resposta]')).toBeNull();
    expect(secao.querySelector('[role="alert"]')).not.toBeNull();
    expect(texto(secao)).toContain('Tentar de novo');
    expect(texto(raiz(h).querySelector('[data-destaque="sem-resposta"] [data-vazio-destaque]'))).toBe('Indisponível');
  });

  it('erro da lista numa visita não aparece como erro na visita seguinte enquanto a lista nova carrega', async () => {
    const h = await abrir();
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    expect(raiz(h).querySelector('#sem-resposta-agora [role="alert"]')).not.toBeNull();
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/outra');
    await bombear(h);
    await router.navigateByUrl(URL_A);
    await bombear(h);
    // A lista nova está pendente: a seção mostra que carrega, não o erro da visita anterior
    const secao = raiz(h).querySelector('#sem-resposta-agora');
    const lista = pendentes(SR);
    expect(lista.length).toBe(1);
    if (secao) {
      expect(secao.querySelector('[role="alert"]')).toBeNull();
      expect(secao.querySelector('[aria-busy="true"]')).not.toBeNull();
    }
    lista[0].flush(semResposta() as Qualquer);
    responderTudo();
  });

  it('voltarAoInicioDaLista no serviço: limpa a lista e o "todas"', () => {
    const s = TestBed.inject(IndicadoresService);
    s.todasSemResposta.set(true);
    s.semResposta.set(semResposta(200, 200));
    s.voltarAoInicioDaLista();
    expect(s.todasSemResposta()).toBe(false);
    expect(s.semResposta()).toBeNull();
  });
});

// ==========================================================================================
describe('Tendência com ícone e texto', () => {
  it('maior: conversas sem cor (volume), taxa boa e tempo maior em alerta; igual sem tendência', async () => {
    const d = indicadores();
    const h = await aberta(URL_A, {
      ...d,
      tempos: { ...d.tempos, primeira_resposta: t(120), espera_transferencia: t(300) },
      anterior: { ...d.anterior, tempos: { ...d.anterior.tempos, primeira_resposta: t(60), espera_transferencia: t(300) } },
    });
    const tend = (chave: string) => raiz(h).querySelector(`[data-destaque="${chave}"] .otz-kpi__tendencia`);
    const conv = tend('conversas')!;
    expect(conv.getAttribute('data-tendencia')).toBe('alta');
    expect(texto(conv)).toBe('Maior');
    // Spec X, lote 4: volume não é bom nem ruim, a seta fica sem cor
    expect(conv.classList.contains('otz-kpi__tendencia--alta')).toBe(false);
    expect(conv.classList.contains('otz-kpi__tendencia--baixa')).toBe(false);
    const icone = conv.querySelector('i.pi')!;
    expect(icone.classList.contains('pi-arrow-up-right')).toBe(true);
    expect(icone.getAttribute('aria-hidden')).toBe('true');
    expect(texto(tend('resolvidas'))).toBe('Maior');
    expect(tend('resolvidas')!.classList.contains('otz-kpi__tendencia--alta')).toBe(true);
    // Tempo maior: texto, ícone e a cor de alerta (resposta mais lenta é ruim)
    const pr = tend('primeira-resposta')!;
    expect(texto(pr)).toBe('Maior');
    expect(pr.classList.contains('otz-kpi__tendencia--alta')).toBe(false);
    expect(pr.classList.contains('otz-kpi__tendencia--baixa')).toBe(true);
    expect(pr.querySelector('i.pi-arrow-up-right')).not.toBeNull();
    // Igual: sem tendência; "Sem resposta agora" (ao vivo) nunca tem
    expect(tend('espera')).toBeNull();
    expect(tend('sem-resposta')).toBeNull();
  });

  it('menor: ícone para baixo e texto "Menor"; sem base no anterior: sem tendência', async () => {
    const d = indicadores({}, 1);
    const h = await aberta(URL_A, {
      ...d,
      ia: { ...d.ia, taxa: 0.1 },
      anterior: { ...d.anterior, volume: { ...d.anterior.volume, conversas_atendidas: 10 }, ia: { ...d.anterior.ia, taxa: 0.5 }, tempos: { ...d.anterior.tempos, primeira_resposta: t(null) } },
    });
    const conv = raiz(h).querySelector('[data-destaque="conversas"] .otz-kpi__tendencia')!;
    expect(texto(conv)).toBe('Menor');
    expect(conv.getAttribute('data-tendencia')).toBe('baixa');
    // Menos conversas: sem cor; taxa menor: alerta
    expect(conv.classList.contains('otz-kpi__tendencia--baixa')).toBe(false);
    expect(conv.querySelector('i.pi-arrow-down-right')).not.toBeNull();
    const resolvidas = raiz(h).querySelector('[data-destaque="resolvidas"] .otz-kpi__tendencia')!;
    expect(texto(resolvidas)).toBe('Menor');
    expect(resolvidas.classList.contains('otz-kpi__tendencia--baixa')).toBe(true);
    expect(raiz(h).querySelector('[data-destaque="primeira-resposta"] .otz-kpi__tendencia')).toBeNull();
    expect(texto(raiz(h).querySelector('[data-destaque="primeira-resposta"]'))).toContain('Sem dados para comparar');
  });

  it('toda tendência na tela tem texto (nunca só o ícone)', async () => {
    const h = await aberta();
    const todas = Array.from(raiz(h).querySelectorAll('.otz-kpi__tendencia'));
    expect(todas.length).toBeGreaterThan(0);
    for (const tnd of todas) expect(['Maior', 'Menor']).toContain(texto(tnd));
  });
});

// ==========================================================================================
describe('Formatação de milhar', () => {
  it('KPIs, transferências, totais, saúde, "Ver todas", tabela por colaborador, série e mapa', async () => {
    const d = indicadores({}, 12345);
    const m = mapa();
    m[2][3] = 4321;
    const h = await aberta(
      URL_A,
      {
        ...d,
        transferencias: {
          total: 3000,
          por_motivo: [{ motivo: 'ia', rotulo: 'pedida pela empresa', total: 2500 }],
          sem_resposta: 1234,
          com_realerta: 5678,
        },
        por_numero: [{ ...d.por_numero[0], conversas: 98765 }],
        por_dia: [{ dia: '2026-10-11', conversas: 1500, respondidas_ia: 1200, respondidas_colaborador: 100 }],
        mapa_hora: m,
        saude: { ...d.saude, numeros: { ...d.saude.numeros, conectados: 1000, ativos: 2000 }, pedidos: 40000, falhas: { total: 1200, por_codigo: { timeout: 1200 } } },
      },
      semResposta(4567, 2),
    );
    expect(valor(h, 'conversas')).toBe('12.345');
    expect(valor(h, 'sem-resposta')).toBe('4.567');
    expect(texto(raiz(h).querySelector('[data-transferencias-totais]'))).toBe(
      '1.234 sem resposta da equipe · 5.678 com realerta à equipe',
    );
    expect(texto(raiz(h).querySelector('[data-transferencias] tbody td.otz-num'))).toBe('2.500');
    expect(texto(raiz(h).querySelector('[data-por-colaborador] tbody td.otz-num'))).toBe('98.765');
    const corpo = texto(raiz(h));
    expect(corpo).toContain('1.000 de 2.000');
    expect(corpo).toContain('1.200 de 40.000');
    // Spec 32 (CA32.11): o rótulo no lugar do código cru
    expect(corpo).toContain('Sem resposta no prazo 1.200');
    expect(botao(h, 'Ver todas (4.567)')).toBeDefined();
    const serie = Array.from(raiz(h).querySelectorAll('[data-serie-tabela] tbody td')).map((c) => texto(c));
    expect(serie).toEqual(['1.500', '1.200', '100', '200']);
    expect(texto(raiz(h).querySelector('[data-serie] .serie__total'))).toBe('1.500');
    expect(texto(raiz(h).querySelectorAll('[data-mapa] tbody tr')[2].querySelectorAll('td')[3])).toBe('4.321');
    expect(texto(raiz(h).querySelector('.mapa__legenda'))).toContain('4.321 mensagens');
  });

  it('o title de cada dia da série também usa milhar (é o mesmo número da tabela)', () => {
    const { el } = criar(SerieDiaria, {
      dias: [{ dia: '2026-10-11', conversas: 1500, respondidas_ia: 1200, respondidas_colaborador: 100 }],
      rotulo: 'x',
    });
    expect(el.querySelector('li')!.getAttribute('title')).toBe(
      '11/10: 1.500 conversas, 1.200 pela IA, 100 pela equipe, 200 sem resposta',
    );
  });
});

// ==========================================================================================
describe('CA18.5 série diária (barras empilhadas)', () => {
  function alturas(el: HTMLElement): string[] {
    return Array.from(el.querySelectorAll<HTMLElement>('.serie__pilha')).map((p) => p.style.height);
  }

  function semLarguraInvalida(el: HTMLElement): void {
    for (const s of Array.from(el.querySelectorAll<HTMLElement>('[style]'))) {
      const st = s.getAttribute('style') ?? '';
      expect(st, s.outerHTML).not.toMatch(/NaN|Infinity|-\d/);
      if (s.style.height) {
        expect(s.style.height).toMatch(/^\d+(\.\d+)?%$/);
        expect(parseFloat(s.style.height)).toBeLessThanOrEqual(100);
      }
      if (s.style.flexGrow) expect(Number(s.style.flexGrow)).toBeGreaterThan(0);
    }
  }

  it('sem dias: nenhum dia, tabela vazia, legenda presente, nada de NaN', () => {
    const { el } = criar(SerieDiaria, { dias: [], rotulo: 'x' });
    expect(el.querySelectorAll('[data-serie] li').length).toBe(0);
    expect(el.querySelectorAll('[data-serie-tabela] tbody tr').length).toBe(0);
    expect(el.querySelectorAll('ul[aria-label="Legenda"] li').length).toBe(3);
    expect(el.innerHTML).not.toMatch(/NaN|Infinity|undefined/);
  });

  it('todos os dias zerados: barra de zero, sem altura nem divisão por zero', () => {
    const { el } = criar(SerieDiaria, {
      dias: dias(5).map((x) => ({ ...x, conversas: 0, respondidas_ia: 0, respondidas_colaborador: 0 })),
      rotulo: 'x',
    });
    expect(el.querySelectorAll('.serie__pilha--zero').length).toBe(5);
    expect(el.querySelectorAll('.serie__parte').length).toBe(0);
    expect(el.innerHTML).not.toMatch(/NaN|Infinity/);
    semLarguraInvalida(el);
    // Rótulo direto "0" em cada dia (até 14 dias)
    expect(Array.from(el.querySelectorAll('.serie__total')).map((x) => texto(x))).toEqual(['0', '0', '0', '0', '0']);
  });

  it('valores negativos e nulos não geram barra negativa nem NaN', () => {
    const { el } = criar(SerieDiaria, {
      dias: [
        { dia: '2026-10-11', conversas: -5, respondidas_ia: -1, respondidas_colaborador: 3 },
        { dia: '2026-10-12', conversas: 4, respondidas_ia: -2, respondidas_colaborador: -9 },
        { dia: '2026-10-13', conversas: null, respondidas_ia: null, respondidas_colaborador: null } as Qualquer,
        { dia: '2026-10-14', conversas: 2, respondidas_ia: 1, respondidas_colaborador: 1 },
      ],
      rotulo: 'x',
    });
    expect(el.innerHTML).not.toMatch(/NaN|Infinity|undefined|null/);
    semLarguraInvalida(el);
    const linhas = Array.from(el.querySelectorAll('[data-serie-tabela] tbody tr')).map((tr) =>
      Array.from(tr.querySelectorAll('td')).map((c) => texto(c)),
    );
    expect(linhas[0]).toEqual(['0', '0', '0', '0']);
    expect(linhas[1]).toEqual(['4', '0', '0', '4']);
    expect(linhas[2]).toEqual(['0', '0', '0', '0']);
    expect(linhas[3]).toEqual(['2', '1', '1', '0']);
    // A soma das partes é o total, em cada dia
    for (const l of linhas) expect(Number(l[1]) + Number(l[2]) + Number(l[3])).toBe(Number(l[0]));
  });

  it('valor enorme ao lado de um pequeno: altura 100% no maior e mínima visível no menor', () => {
    const { el } = criar(SerieDiaria, {
      dias: [
        { dia: '2026-10-11', conversas: 1e12, respondidas_ia: 5e11, respondidas_colaborador: 0 },
        { dia: '2026-10-12', conversas: 1, respondidas_ia: 1, respondidas_colaborador: 0 },
      ],
      rotulo: 'x',
    });
    expect(alturas(el)).toEqual(['100%', '2%']);
    semLarguraInvalida(el);
    expect(texto(el.querySelector('[data-serie-tabela] tbody td'))).toBe('1.000.000.000.000');
  });

  it('a tabela alternativa tem os mesmos números do desenho (title de cada dia) e fica acessível por teclado', () => {
    const entrada = dias(7);
    const { el } = criar(SerieDiaria, { dias: entrada, rotulo: 'Conversas atendidas por dia' });
    const lis = Array.from(el.querySelectorAll('[data-serie] li'));
    const linhas = Array.from(el.querySelectorAll('[data-serie-tabela] tbody tr'));
    expect(linhas.length).toBe(lis.length);
    lis.forEach((li, i) => {
      const c = Array.from(linhas[i].querySelectorAll('th, td')).map((x) => texto(x));
      expect(li.getAttribute('title')).toBe(
        `${c[0]}: ${c[1]} ${c[1] === '1' ? 'conversa' : 'conversas'}, ${c[2]} pela IA, ${c[3]} pela equipe, ${c[4]} sem resposta`,
      );
      expect(Number(c[1])).toBe(entrada[i].conversas);
    });
    const tabela = el.querySelector('[data-serie-tabela]')!;
    const detalhes = tabela.closest('details')!;
    expect(detalhes).not.toBeNull();
    expect(detalhes.querySelector(':scope > summary')).not.toBeNull();
    expect(tabela.closest('[aria-hidden="true"]')).toBeNull();
    expect(tabela.querySelectorAll('thead th[scope="col"]').length).toBe(5);
    expect(tabela.querySelectorAll('tbody th[scope="row"]').length).toBe(7);
  });

  it('cores pelo significado: IA em chart-1, equipe na cor de informação (azul), sem resposta na cor de erro do tema; legenda com a mesma ordem', () => {
    const { el } = criar(SerieDiaria, { dias: dias(3), rotulo: 'x' });
    const estilos = css();
    expect(estilos).toMatch(/\.serie__parte--1[^{]*\{[^}]*var\(--otz-color-chart-1\)/);
    // Spec X, lote 4 (D13): a cor segue o significado em todos os temas, não a posição na paleta (chart-2 é azul num tema e vermelha em outro):
    // "Pela equipe" nunca usa a cor de erro; "sem resposta" usa a de erro do tema
    expect(estilos).toMatch(/\.serie__parte--2[^{]*\{[^}]*var\(--otz-color-feedback-info-border\)/);
    expect(estilos).toMatch(/\.serie__parte--3[^{]*\{[^}]*var\(--otz-color-feedback-error-border\)/);
    expect(estilos).not.toMatch(/\.serie__parte--[23][^{]*\{[^}]*var\(--otz-color-chart-[23]\)/);
    const amostras = Array.from(el.querySelectorAll('.serie__legenda .serie__amostra')).map((a) =>
      ['serie__parte--1', 'serie__parte--2', 'serie__parte--3'].find((c) => a.classList.contains(c)),
    );
    expect(amostras).toEqual(['serie__parte--1', 'serie__parte--2', 'serie__parte--3']);
    expect(el.innerHTML).not.toMatch(/#[0-9a-f]{3,8}\b|rgb\(|hsl\(/i);
  });

  it('mais de 14 dias: sem rótulo direto; mais de 31: série densa', () => {
    const quinze = criar(SerieDiaria, { dias: dias(15), rotulo: 'x' }).el;
    expect(quinze.querySelector('.serie__total')).toBeNull();
    expect(quinze.querySelector('.serie__barras--densa')).toBeNull();
    const quatorze = criar(SerieDiaria, { dias: dias(14), rotulo: 'x' }).el;
    expect(quatorze.querySelectorAll('.serie__total').length).toBe(14);
    const noventa = criar(SerieDiaria, { dias: dias(90, '2026-07-20'), rotulo: 'x' }).el;
    expect(noventa.querySelector('.serie__barras--densa')).not.toBeNull();
    semLarguraInvalida(noventa);
  });
});

// ==========================================================================================
describe('CA18.5 barra proporcional', () => {
  it('larguraProporcional: zero, negativos, NaN, infinito e valor maior que o máximo', () => {
    expect(larguraProporcional(0, 0)).toBe('0%');
    expect(larguraProporcional(5, 0)).toBe('0%');
    expect(larguraProporcional(0, 5)).toBe('0%');
    expect(larguraProporcional(-3, 5)).toBe('0%');
    expect(larguraProporcional(3, -5)).toBe('0%');
    expect(larguraProporcional(NaN, 5)).toBe('0%');
    expect(larguraProporcional(5, NaN)).toBe('0%');
    expect(larguraProporcional(Infinity, 5)).toBe('0%');
    expect(larguraProporcional(5, Infinity)).toBe('0%');
    expect(larguraProporcional(10, 5)).toBe('100%');
    expect(larguraProporcional(5, 5)).toBe('100%');
    expect(larguraProporcional(1, 1e9)).toBe('2%');
    expect(larguraProporcional(1, 3)).toBe('33.33%');
  });

  it('componente: aria-hidden, cor da série 1, largura sempre válida', () => {
    for (const [v, m] of [
      [0, 0],
      [2, 1],
      [-1, 4],
      [1, 3],
    ]) {
      const { el } = criar(BarraProporcional, { valor: v, maximo: m });
      expect(el.getAttribute('aria-hidden')).toBe('true');
      const w = el.querySelector<HTMLElement>('.barra__preenchimento')!.style.width;
      expect(w, `${v}/${m}`).toMatch(/^\d+(\.\d+)?%$/);
      expect(parseFloat(w)).toBeLessThanOrEqual(100);
    }
    expect(css()).toMatch(/\.barra__preenchimento[^{]*\{[^}]*background-color:\s*var\(--otz-color-chart-1\)/);
  });

  it('na tela: só motivos com total > 0, maior com 100%; total zero diz que ninguém foi transferido', async () => {
    const d = indicadores();
    const h = await aberta(URL_A, {
      ...d,
      transferencias: {
        total: 7,
        por_motivo: [
          { motivo: 'a', rotulo: 'zero', total: 0 },
          { motivo: 'b', rotulo: 'negativo', total: -2 },
          { motivo: 'c', rotulo: 'maior', total: 6 },
          { motivo: 'd', rotulo: 'menor', total: 1 },
        ],
        sem_resposta: 0,
        com_realerta: 0,
      },
    });
    const linhas = Array.from(raiz(h).querySelectorAll('[data-transferencias] tbody tr'));
    expect(linhas.map((l) => texto(l.querySelector('.indicadores__motivo')))).toEqual(['maior', 'menor']);
    expect(linhas.map((l) => l.querySelector<HTMLElement>('.barra__preenchimento')!.style.width)).toEqual(['100%', '16.67%']);
  });
});

// ==========================================================================================
describe('CA18.5 mapa de calor', () => {
  function opacidades(el: HTMLElement): number[] {
    return Array.from(el.querySelectorAll<HTMLElement>('[data-mapa-visual] .mapa__intensidade')).map((x) => Number(x.style.opacity));
  }

  it('mapa vazio ([]) ou nulo: 7 × 24 com zero, sem NaN, legenda "0 mensagens"', () => {
    for (const m of [[], null]) {
      const { el, f } = criar(MapaCalor, { mapa: m, rotulo: 'x' });
      expect(el.querySelectorAll('[data-mapa] tbody tr').length).toBe(7);
      for (const tr of Array.from(el.querySelectorAll('[data-mapa] tbody tr'))) {
        expect(Array.from(tr.querySelectorAll('td')).every((c) => texto(c) === '0')).toBe(true);
      }
      expect(el.querySelectorAll('[data-mapa-visual] .mapa__celula').length).toBe(7 * 24);
      expect(opacidades(el)).toEqual([]);
      expect(el.innerHTML).not.toMatch(/NaN|Infinity|undefined|null/);
      expect(texto(el.querySelector('.mapa__legenda'))).toContain('0 mensagens');
      f.destroy();
    }
  });

  it('linhas curtas, negativos, NaN e infinito: viram zero; a escala sai só dos valores válidos', () => {
    const m: Qualquer[] = [[1, -5, NaN, Infinity, 4], null, [], [2]];
    const { el } = criar(MapaCalor, { mapa: m, rotulo: 'x' });
    expect(el.innerHTML).not.toMatch(/NaN|Infinity|undefined|null/);
    const seg = Array.from(el.querySelectorAll('[data-mapa] tbody tr')[0].querySelectorAll('td')).map((c) => texto(c));
    expect(seg.slice(0, 5)).toEqual(['1', '0', '0', '0', '4']);
    const ops = opacidades(el);
    expect(Math.max(...ops)).toBe(1);
    for (const o of ops) {
      expect(o).toBeGreaterThan(0);
      expect(o).toBeLessThanOrEqual(1);
    }
    expect(texto(el.querySelector('.mapa__legenda'))).toContain('4 mensagens');
  });

  it('valor enorme: opacidade cheia nele e mínima visível no menor; legenda com milhar', () => {
    const m = Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0));
    m[0][0] = 1;
    m[6][23] = 2_000_000;
    const { el } = criar(MapaCalor, { mapa: m, rotulo: 'x' });
    const ops = opacidades(el);
    expect(ops.length).toBe(2);
    expect(ops[0]).toBeGreaterThan(0);
    expect(ops[1]).toBe(1);
    expect(texto(el.querySelector('.mapa__legenda'))).toContain('2.000.000 mensagens');
    expect(el.querySelectorAll('[data-mapa-visual] .mapa__celula')[7 * 24 - 1].getAttribute('title')).toBe(
      'domingo, 23h: 2.000.000 mensagens',
    );
  });

  it('a tabela alternativa tem os mesmos números do title de cada célula', () => {
    const m = mapa();
    m[4][20] = 7;
    const { el } = criar(MapaCalor, { mapa: m, rotulo: 'x' });
    const celulas = Array.from(el.querySelectorAll('[data-mapa-visual] .mapa__celula'));
    const linhas = Array.from(el.querySelectorAll('[data-mapa] tbody tr'));
    for (let d = 0; d < 7; d++) {
      const tds = Array.from(linhas[d].querySelectorAll('td'));
      for (let hh = 0; hh < 24; hh++) {
        const n = texto(tds[hh]);
        expect(celulas[d * 24 + hh].getAttribute('title')).toMatch(new RegExp(`: ${n.replace('.', '\\.')} mensage`));
      }
    }
    const tabela = el.querySelector('[data-mapa]')!;
    expect(tabela.closest('details')!.querySelector(':scope > summary')).not.toBeNull();
    expect(tabela.closest('[aria-hidden="true"]')).toBeNull();
    // A legenda do desenho: degraus de opacidade da mesma cor, do fraco ao forte
    const degraus = Array.from(el.querySelectorAll<HTMLElement>('.mapa__legenda .mapa__intensidade')).map((x) => Number(x.style.opacity));
    expect(degraus).toEqual([...degraus].sort((a, b) => a - b));
  });
});

// ==========================================================================================
describe('Saúde e "Sem resposta agora" (prévia)', () => {
  it('status do número fora do contrato: otz-tag com o texto cru, sem "undefined"', async () => {
    const d = indicadores();
    const h = await aberta(URL_A, {
      ...d,
      saude: {
        ...d.saude,
        numeros: {
          ...d.saude.numeros,
          lista: [
            { numero_id: 2, apelido: 'ana', status: 'qrcode', status_em: null },
            { numero_id: 3, apelido: 'Carla', status: 'desconhecido', status_em: null },
            { numero_id: 4, apelido: 'Duda', status: 'conectando', status_em: null },
          ],
        },
      },
    } as Indicadores);
    const tags = Array.from(raiz(h).querySelectorAll('[data-saude-numeros] tbody tr .otz-tag'));
    expect(tags.map((x) => texto(x))).toEqual(['qrcode', 'Sem verificação ainda', 'Conectando']);
    expect(tags[2].classList.contains('otz-tag--andamento')).toBe(true);
    for (const x of tags) {
      expect(x.querySelector('i.pi')!.getAttribute('aria-hidden')).toBe('true');
      expect(x.className).not.toMatch(/undefined|null/);
    }
  });

  it('"Sem resposta agora" vazio: texto com o limite em minutos; sem "Ver todas"', async () => {
    const h = await aberta(URL_A, indicadores(), { total: 0, sem_resposta_min: 15, conversas: [] });
    const secao = raiz(h).querySelector('#sem-resposta-agora')!;
    expect(texto(secao)).toContain('Ninguém está esperando resposta há mais de 15 min.');
    expect(botao(h, /^Ver todas/)).toBeUndefined();
    expect(valor(h, 'sem-resposta')).toBe('0');
    expect(raiz(h).querySelector('[data-destaque="sem-resposta"] button')).toBeNull();
  });
});

// ==========================================================================================
describe('CA18.8 termos proibidos na Visão geral', () => {
  function textoEAtributos(raizEl: Element): string {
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
    andar(raizEl);
    return partes.join(' ');
  }

  it('estado normal, vazio, erro e carregando: sem "vendedor", "assistente" nem o fornecedor', async () => {
    const checar = (h: RouterTestingHarness, nome: string) => {
      const tudo = textoEAtributos(raiz(h));
      expect(tudo, nome).not.toMatch(/vendedor|assistente|evolution|manager/i);
    };
    let h = await abrir();
    checar(h, 'carregando');
    responderTudo();
    await bombear(h);
    checar(h, 'normal');
    h.fixture.destroy();
    TestBed.resetTestingModule();
    configurar();
    h = await aberta(URL_A, zerado(), { total: 0, sem_resposta_min: 15, conversas: [] });
    checar(h, 'vazio');
    h.fixture.destroy();
    TestBed.resetTestingModule();
    configurar();
    h = await abrir();
    falhar(pendentes(BASE, false)[0]);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h);
    checar(h, 'erro');
  });

  it('as ajudas da visão geral não usam "vendedor" nem "assistente"', () => {
    const entradas = TEXTOS as unknown as Record<string, EntradaAjuda>;
    for (const [chave, e] of Object.entries(entradas)) {
      if (!chave.startsWith('indicadores.') && !chave.startsWith('topo.')) continue;
      const x = e as Qualquer;
      const partes: string[] = [];
      for (const campo of ['rotulo', 'titulo']) if (x[campo]) partes.push(String(x[campo]));
      if (x.texto) partes.push(textoDe(x.texto));
      for (const fr of x.frases ?? []) partes.push(textoDe(fr));
      const tudo = partes.join(' ');
      expect(tudo, chave).not.toMatch(/vendedor|evolution/i);
      if (chave.startsWith('indicadores.')) expect(tudo, chave).not.toMatch(/assistente/i);
    }
  });
});

// ==========================================================================================
// Volta 3: a lista "Sem resposta agora" só é pedida com os indicadores do número novo; a volta com
// período inválido pede a lista; a frase "A lista abaixo é da última atualização." só com lista
// anterior do mesmo número.

const FRASE_LISTA = 'A lista abaixo é da última atualização.';

function secaoLista(h: RouterTestingHarness): HTMLElement | null {
  return raiz(h).querySelector<HTMLElement>('#sem-resposta-agora');
}

function vazioKpiLista(h: RouterTestingHarness): string {
  return texto(raiz(h).querySelector('[data-destaque="sem-resposta"] [data-vazio-destaque]'));
}

function erroDaLista(h: RouterTestingHarness): string {
  return texto(secaoLista(h)?.querySelector('[role="alert"] .indicadores__erro-texto'));
}

const numeroDo = (r: TestRequest) => r.request.params.get('numero_id');

async function ir(h: RouterTestingHarness, url: string): Promise<void> {
  await TestBed.inject(Router).navigateByUrl(url);
  await bombear(h);
}

describe('Volta 3: troca de número e a lista "Sem resposta agora"', () => {
  it('A→B: nenhuma lista antes dos indicadores de B; a lista e o KPI de A não ficam; com B, a lista de B sai uma vez e aparece', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    expect(valor(h, 'sem-resposta')).toBe('12');
    await ir(h, URL_B);
    const cargaB = pendentes(BASE, false);
    expect(cargaB.length).toBe(1);
    expect(numeroDo(cargaB[0])).toBe('3');
    // A lista de B não pode sair (nem chegar) enquanto os dados na tela são de A
    expect(pendentes(SR).length).toBe(0);
    expect(valor(h, 'conversas')).toBe('4');
    const secao = secaoLista(h)!;
    expect(texto(secao)).not.toContain('Cliente ana');
    expect(secao.querySelector('[data-sem-resposta]')).toBeNull();
    expect(secao.querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(secao.querySelector('[role="alert"]')).toBeNull();
    expect(valor(h, 'sem-resposta')).toBe('—');
    expect(vazioKpiLista(h)).toBe('Carregando…');

    cargaB[0].flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    await bombear(h);
    const listas = pendentes(SR);
    expect(listas.length).toBe(1);
    expect(numeroDo(listas[0])).toBe('3');
    expect(listas[0].request.params.get('limite')).toBe(String(SEM_RESPOSTA_NA_TELA));
    // Antes da lista de B chegar: dados de B, lista carregando, nada de A
    expect(valor(h, 'conversas')).toBe('50');
    expect(texto(secaoLista(h))).not.toContain('Cliente ana');
    expect(valor(h, 'sem-resposta')).toBe('—');
    listas[0].flush(semResposta(7, 1, 'Carla') as Qualquer);
    await bombear(h);
    expect(valor(h, 'sem-resposta')).toBe('7');
    expect(texto(secaoLista(h))).toContain('Cliente Carla 0');
    expect(texto(secaoLista(h))).not.toContain('Cliente ana');
    expect(secaoLista(h)!.querySelector('[aria-busy="true"]')).toBeNull();
    // Uma vez só
    expect(pendentes(SR).length).toBe(0);
  });

  it('A→B com a lista de A ainda pendente (Atualizar): ela chega antes dos indicadores de B e não aparece', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    botao(h, 'Atualizar')!.click();
    await bombear(h);
    const listaA = pendentes(SR);
    expect(listaA.length).toBe(1);
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    await bombear(h);
    await ir(h, URL_B);
    for (const r of listaA) r.flush(semResposta(77, 3, 'ana') as Qualquer);
    await bombear(h);
    expect(valor(h, 'sem-resposta')).toBe('—');
    expect(texto(secaoLista(h))).not.toContain('Cliente ana');
    expect(texto(secaoLista(h))).not.toContain('77');
    expect(pendentes(SR).length).toBe(0);
    pendentes(BASE, false)[0].flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    await bombear(h);
    const listas = pendentes(SR);
    expect(listas.map(numeroDo)).toEqual(['3']);
    listas[0].flush(semResposta(1, 1, 'Carla') as Qualquer);
    await bombear(h);
    expect(valor(h, 'sem-resposta')).toBe('1');
    expect(texto(secaoLista(h))).not.toContain('Cliente ana');
  });

  for (const codigo of [500, 0, 403]) {
    it(`a carga de B falha (${codigo}): erro de tela cheia, sem lista de A nem de B e nenhum pedido de lista`, async () => {
      const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
      await ir(h, URL_B);
      expect(pendentes(SR).length).toBe(0);
      falhar(pendentes(BASE, false)[0], codigo);
      await bombear(h);
      expect(raiz(h).querySelector('[data-erro="carga"]')).not.toBeNull();
      expect(raiz(h).querySelector('[data-erro="recarga"]')).toBeNull();
      expect(secaoLista(h)).toBeNull();
      expect(raiz(h).querySelector('[data-destaque]')).toBeNull();
      expect(texto(raiz(h))).not.toContain('Cliente');
      expect(pendentes(SR).length).toBe(0);
      const s = TestBed.inject(IndicadoresService);
      expect(s.semResposta()).toBeNull();
      expect(s.erroSemResposta()).toBeNull();
      // "Tentar de novo" sem dados na tela: B e a lista de B saem juntos
      botao(h, 'Tentar de novo')!.click();
      await bombear(h);
      const carga = pendentes(BASE, false);
      const listas = pendentes(SR);
      expect(carga.map(numeroDo)).toEqual(['3']);
      expect(listas.map(numeroDo)).toEqual(['3']);
      listas[0].flush(semResposta(4, 1, 'Carla') as Qualquer);
      carga[0].flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
      await bombear(h);
      expect(valor(h, 'conversas')).toBe('50');
      expect(valor(h, 'sem-resposta')).toBe('4');
      expect(pendentes(SR).length).toBe(0);
    });
  }

  it('A→B→A rápido: os indicadores atrasados de B não entram na tela de A; a lista de A sai na hora', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, URL_B);
    const [cargaB] = pendentes(BASE, false);
    expect(pendentes(SR).length).toBe(0);
    await ir(h, URL_A);
    const cargaA = pendentes(BASE, false);
    expect(cargaA.length).toBe(1);
    const listas = pendentes(SR);
    // Voltou ao número que está na tela: a lista pode sair na hora
    expect(listas.map(numeroDo)).toEqual(['2']);
    cargaB.flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    await bombear(h);
    expect(valor(h, 'conversas')).toBe('4');
    // A resposta descartada de B não pede a lista de B
    expect(pendentes(SR).length).toBe(0);
    listas[0].flush(semResposta(12, 2, 'ana') as Qualquer);
    cargaA[0].flush(indicadores({}, 5) as Qualquer);
    await bombear(h);
    expect(valor(h, 'conversas')).toBe('5');
    expect(valor(h, 'sem-resposta')).toBe('12');
    expect(texto(secaoLista(h))).toContain('Cliente ana 0');
    expect(texto(secaoLista(h))).not.toContain('Carla');
    expect(pendentes(SR).length).toBe(0);
  });

  it('A→B (B chegou, lista de B pendente)→A: a lista atrasada de B não entra na tela de A', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, URL_B);
    pendentes(BASE, false)[0].flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    await bombear(h);
    const listaB = pendentes(SR);
    expect(listaB.map(numeroDo)).toEqual(['3']);
    await ir(h, URL_A);
    // Dados de B na tela e pedido de A: a lista de A espera os indicadores de A
    expect(pendentes(SR).length).toBe(0);
    const [cargaA] = pendentes(BASE, false);
    listaB[0].flush(semResposta(9, 2, 'Carla') as Qualquer);
    await bombear(h);
    expect(texto(secaoLista(h))).not.toContain('Cliente Carla');
    cargaA.flush(indicadores({}, 6) as Qualquer);
    await bombear(h);
    const listaA = pendentes(SR);
    expect(listaA.map(numeroDo)).toEqual(['2']);
    // Entre os indicadores de A e a lista de A, nada de B
    expect(texto(secaoLista(h))).not.toContain('Cliente Carla');
    expect(valor(h, 'sem-resposta')).not.toBe('9');
    listaA[0].flush(semResposta(12, 2, 'ana') as Qualquer);
    await bombear(h);
    expect(valor(h, 'conversas')).toBe('6');
    expect(valor(h, 'sem-resposta')).toBe('12');
    expect(texto(secaoLista(h))).toContain('Cliente ana 0');
    expect(texto(secaoLista(h))).not.toContain('Carla');
  });

  it('A→B e, com B pendente, período inválido na URL: a lista de A (da tela) não fica ao lado dos dados de B', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, URL_B);
    const [cargaB] = pendentes(BASE, false);
    await ir(h, '/atendimento/indicadores?periodo=personalizado&desde=2026-10-17&ate=2026-10-11&numero=3');
    expect(pendentes(BASE, false).length).toBe(0);
    // Se a lista sair aqui, é a do número dos dados na tela (A)
    const listas = pendentes(SR);
    for (const r of listas) expect(numeroDo(r)).toBe('2');
    for (const r of listas) r.flush(semResposta(12, 2, 'ana') as Qualquer);
    await bombear(h);
    cargaB.flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    await bombear(h);
    if (valor(h, 'conversas') === '50') {
      expect(texto(secaoLista(h))).not.toContain('Cliente ana');
      expect(valor(h, 'sem-resposta')).not.toBe('12');
      const listaB = pendentes(SR);
      expect(listaB.map(numeroDo)).toEqual(['3']);
      listaB[0].flush(semResposta(3, 1, 'Carla') as Qualquer);
      await bombear(h);
      expect(valor(h, 'sem-resposta')).toBe('3');
    }
  });

  it('mesmo número (Atualizar e outro período): a lista é pedida na hora e a anterior fica na tela enquanto isso', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    botao(h, 'Atualizar')!.click();
    await bombear(h);
    let carga = pendentes(BASE, false);
    let listas = pendentes(SR);
    expect(carga.map(numeroDo)).toEqual(['2']);
    expect(listas.map(numeroDo)).toEqual(['2']);
    expect(texto(secaoLista(h))).toContain('Cliente ana 0');
    expect(valor(h, 'sem-resposta')).toBe('12');
    listas[0].flush(semResposta(8, 1, 'ana') as Qualquer);
    carga[0].flush(indicadores() as Qualquer);
    await bombear(h);
    expect(valor(h, 'sem-resposta')).toBe('8');
    expect(pendentes(SR).length).toBe(0);

    await ir(h, URL_PERIODO);
    carga = pendentes(BASE, false);
    listas = pendentes(SR);
    expect(carga.map((r) => r.request.params.get('desde'))).toEqual(['2026-09-01']);
    expect(listas.map(numeroDo)).toEqual(['2']);
    listas[0].flush(semResposta(6, 1, 'ana') as Qualquer);
    carga[0].flush(indicadores({ periodo: { desde: '2026-09-01', ate: '2026-09-07', dias: 7 } }) as Qualquer);
    await bombear(h);
    expect(valor(h, 'sem-resposta')).toBe('6');
    expect(pendentes(SR).length).toBe(0);
  });

  it('todos os números (sem numero na URL) → número 2: conta como troca; a lista espera os indicadores', async () => {
    const h = await aberta('/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17', indicadores({ numero_id: null } as Qualquer), semResposta(12, 2, 'todos'));
    await ir(h, URL_A);
    expect(pendentes(SR).length).toBe(0);
    expect(texto(secaoLista(h))).not.toContain('Cliente todos');
    pendentes(BASE, false)[0].flush(indicadores() as Qualquer);
    await bombear(h);
    expect(pendentes(SR).map(numeroDo)).toEqual(['2']);
  });
});

describe('Volta 3: volta à tela com período personalizado inválido', () => {
  const INVALIDAS = [
    ['data inicial depois da final', '/atendimento/indicadores?periodo=personalizado&desde=2026-10-17&ate=2026-10-11&numero=2'],
    ['sem datas', '/atendimento/indicadores?periodo=personalizado&numero=2'],
    ['mais de 90 dias', '/atendimento/indicadores?periodo=personalizado&desde=2026-01-01&ate=2026-10-17&numero=2'],
    ['data lixo', '/atendimento/indicadores?periodo=personalizado&desde=abc&ate=2026-10-17&numero=2'],
  ] as const;

  for (const [nome, url] of INVALIDAS) {
    it(`${nome}, com dados anteriores: a lista é pedida e o "Carregando…" termina`, async () => {
      const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
      await ir(h, '/outra');
      await ir(h, url);
      expect(texto(raiz(h).querySelector('.indicadores__erro-periodo'))).not.toBe('');
      expect(pendentes(BASE, false).length).toBe(0);
      const listas = pendentes(SR);
      expect(listas.length).toBe(1);
      expect(numeroDo(listas[0])).toBe('2');
      expect(listas[0].request.params.get('limite')).toBe(String(SEM_RESPOSTA_NA_TELA));
      listas[0].flush(semResposta(3, 1, 'ana') as Qualquer);
      await bombear(h);
      const secao = secaoLista(h)!;
      expect(secao.querySelector('[aria-busy="true"]')).toBeNull();
      expect(texto(secao)).not.toContain('Carregando');
      expect(texto(secao)).toContain('Cliente ana 0');
      expect(valor(h, 'sem-resposta')).toBe('3');
      expect(vazioKpiLista(h)).toBe('');
      expect(pendentes(SR).length).toBe(0);
    });
  }

  it('com dados anteriores de outro número que o da URL: a lista segue os dados na tela', async () => {
    const h = await aberta(URL_B, indicadores({ numero_id: 3 }, 50), semResposta(5, 1, 'Carla'));
    await ir(h, '/outra');
    await ir(h, INVALIDAS[0][1]);
    const listas = pendentes(SR);
    expect(listas.map(numeroDo)).toEqual(['3']);
    listas[0].flush(semResposta(5, 1, 'Carla') as Qualquer);
    await bombear(h);
    expect(secaoLista(h)!.querySelector('[aria-busy="true"]')).toBeNull();
  });

  it('com dados anteriores e a lista falhando: o erro aparece (sem a frase da última atualização), sem ficar em "Carregando…"', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, '/outra');
    await ir(h, INVALIDAS[0][1]);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    const secao = secaoLista(h)!;
    expect(secao.querySelector('[aria-busy="true"]')).toBeNull();
    expect(secao.querySelector('[role="alert"]')).not.toBeNull();
    expect(erroDaLista(h)).not.toContain(FRASE_LISTA);
    expect(texto(secao)).not.toContain('Cliente ana');
    expect(vazioKpiLista(h)).toBe('Indisponível');
  });

  it('sem dados anteriores (primeira visita já inválida): nenhum pedido', async () => {
    const h = await abrir(INVALIDAS[0][1]);
    expect(pendentes(BASE, false).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
    expect(raiz(h).querySelector('[data-carregando]')).toBeNull();
    expect(texto(raiz(h).querySelector('.indicadores__erro-periodo'))).not.toBe('');
  });

  it('visita anterior terminou em erro (sem dados): a volta inválida não pede nada', async () => {
    const h = await abrir(URL_B);
    falhar(pendentes(BASE, false)[0]);
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h);
    await ir(h, '/outra');
    await ir(h, INVALIDAS[0][1]);
    expect(pendentes(BASE, false).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
  });

  it('na mesma visita, data trocada para inválida com a lista na tela: nenhum pedido extra e a lista fica', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, INVALIDAS[0][1]);
    expect(pendentes(BASE, false).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
    expect(texto(secaoLista(h))).toContain('Cliente ana 0');
    expect(valor(h, 'sem-resposta')).toBe('12');
  });
});

describe('Volta 3: "A lista abaixo é da última atualização."', () => {
  it('Atualizar com a lista falhando: a mensagem termina com a frase e a lista anterior continua', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    botao(h, 'Atualizar')!.click();
    await bombear(h);
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    falhar(pendentes(SR)[0], 500, 'lista caiu');
    await bombear(h);
    const msg = erroDaLista(h);
    expect(msg).toContain('lista caiu');
    expect(msg.endsWith(FRASE_LISTA)).toBe(true);
    expect(secaoLista(h)!.querySelectorAll('[data-sem-resposta] tbody tr').length).toBe(2);
    expect(valor(h, 'sem-resposta')).toBe('12');
  });

  it('ao vivo com a lista falhando: frase aparece; "Tentar de novo" com sucesso tira erro e frase', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    TestBed.inject(IndicadoresService).atualizarAoVivo();
    await bombear(h);
    for (const r of pendentes(BASE, true)) r.flush({ saude: indicadores().saude, sombra: indicadores().sombra } as Qualquer);
    falhar(pendentes(SR)[0], 0);
    await bombear(h);
    expect(erroDaLista(h).endsWith(FRASE_LISTA)).toBe(true);
    botao(h, 'Tentar de novo', secaoLista(h)!)!.click();
    await bombear(h);
    const listas = pendentes(SR);
    expect(listas.map(numeroDo)).toEqual(['2']);
    // Enquanto tenta de novo, a lista continua (mesmo número)
    expect(texto(secaoLista(h))).toContain('Cliente ana 0');
    listas[0].flush(semResposta(4, 1, 'ana') as Qualquer);
    await bombear(h);
    expect(secaoLista(h)!.querySelector('[role="alert"]')).toBeNull();
    expect(texto(secaoLista(h))).not.toContain(FRASE_LISTA);
  });

  it('"Ver todas" falhando com as 10 na tela: frase aparece', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    botao(h, 'Ver todas (12)')!.click();
    await bombear(h);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    expect(erroDaLista(h).endsWith(FRASE_LISTA)).toBe(true);
  });

  it('primeira carga com a lista falhando: erro sem a frase', async () => {
    const h = await abrir();
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    falhar(pendentes(SR)[0], 500, 'lista caiu');
    await bombear(h);
    expect(erroDaLista(h)).toContain('lista caiu');
    expect(erroDaLista(h)).not.toContain(FRASE_LISTA);
    expect(texto(secaoLista(h))).not.toContain(FRASE_LISTA);
  });

  it('troca de número e a lista de B falha: erro sem a frase e sem a lista de A', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, URL_B);
    pendentes(BASE, false)[0].flush(indicadores({ numero_id: 3 }, 50) as Qualquer);
    await bombear(h);
    falhar(pendentes(SR)[0], 500, 'lista caiu');
    await bombear(h);
    expect(erroDaLista(h)).toContain('lista caiu');
    expect(texto(secaoLista(h))).not.toContain(FRASE_LISTA);
    expect(texto(secaoLista(h))).not.toContain('Cliente ana');
    expect(vazioKpiLista(h)).toBe('Indisponível');
  });

  it('outro período do mesmo número e a lista falha: a lista de A continua e vale a frase', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, URL_PERIODO);
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    expect(erroDaLista(h).endsWith(FRASE_LISTA)).toBe(true);
    expect(texto(secaoLista(h))).toContain('Cliente ana 0');
  });

  it('volta à tela com a lista falhando: erro sem a frase (a lista da visita anterior não conta)', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    await ir(h, '/outra');
    await ir(h, URL_A);
    for (const r of pendentes(BASE, false)) r.flush(indicadores() as Qualquer);
    falhar(pendentes(SR)[0]);
    await bombear(h);
    expect(secaoLista(h)!.querySelector('[role="alert"]')).not.toBeNull();
    expect(texto(secaoLista(h))).not.toContain(FRASE_LISTA);
    expect(texto(secaoLista(h))).not.toContain('Cliente ana');
  });

  it('duas falhas seguidas da lista com a lista na tela: a frase aparece uma vez só', async () => {
    const h = await aberta(URL_A, indicadores(), semResposta(12, 2, 'ana'));
    for (let i = 0; i < 2; i++) {
      TestBed.inject(IndicadoresService).carregarSemResposta();
      await bombear(h);
      falhar(pendentes(SR)[0]);
      await bombear(h);
    }
    const ocorrencias = texto(secaoLista(h)).split(FRASE_LISTA).length - 1;
    expect(ocorrencias).toBe(1);
  });
});
