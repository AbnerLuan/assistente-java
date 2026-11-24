// Spec 14 (painel): a "Visão geral" do atendimento (IndicadoresPage, IndicadoresService, SerieDiaria,
// MapaCalor). API sempre simulada (HttpTestingController). Ataque: CA14.9 (os cinco números de
// destaque, a série, as transferências, o mapa, a tabela ordenável, "Sem resposta agora" e a saúde;
// filtros na URL restaurados ao recarregar), período personalizado inválido, troca rápida de filtro
// (só a última resposta vale), 403 sem a permissão, 401 que leva ao login, erro com "Tentar de novo",
// atualização automática de 60 s só da lista e da saúde (e parando ao sair), 360 px sem largura fixa
// que estoure a página, leitor de tela no mapa e na série, nenhum texto com o nome do fornecedor da
// conexão.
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
import { ConversaSemResposta, Eu, Indicadores, IndicadoresPorDia, SemRespostaAgora, TemposIndicador } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { TEXTOS, EntradaAjuda, textoDe } from '../../shared/ajuda/textos';
import { IndicadoresPage } from './indicadores.page';
import { INTERVALO_INDICADORES_MS, SEM_RESPOSTA_NA_TELA, SEM_RESPOSTA_TODAS, dataIso, periodoDoFiltro } from './indicadores.service';
import { SerieDiaria } from './serie-diaria';
import { MapaCalor } from './mapa-calor';

@Component({ template: '<p data-outra>outra</p>' })
class Vazio {}

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const BASE = '/api/atendimento/indicadores';
const SR = `${BASE}/sem-resposta`;
const CSV = `${BASE}.csv`;
const URL_PERSONALIZADO = '/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17';

// ------------------------------------------------------------------------------------------
// Dados

function t(mediana: number | null, p90: number | null = mediana, amostras = mediana === null ? 0 : 3): TemposIndicador {
  return { mediana_s: mediana, p90_s: p90, amostras };
}

function totais(conversas: number, taxa: number | null, mediana: number | null, espera: number | null) {
  return {
    volume: { conversas_atendidas: conversas, contatos_novos: 2, mensagens_recebidas: conversas * 3 },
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
        { motivo: 'limite_hora', rotulo: 'limite de respostas por hora', total: 0 },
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
    return { dia: dataIso(d), conversas: i === n - 1 ? 4 : i % 3, respondidas_ia: i === n - 1 ? 3 : 0, respondidas_colaborador: i === n - 1 ? 1 : 0 };
  });
}

function mapa(): number[][] {
  const m = Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0));
  m[1][14] = 23;
  m[0][9] = 1;
  return m;
}

function indicadores(extra: Partial<Indicadores> = {}): Indicadores {
  return {
    ...totais(4, 0.25, 90, 600),
    periodo: { desde: '2026-10-11', ate: '2026-10-17', dias: 7 },
    numero_id: null,
    numeros: [
      { numero_id: 1, apelido: 'Bruno' },
      { numero_id: 2, apelido: 'ana' },
      { numero_id: 3, apelido: 'Carla' },
    ],
    por_numero: [
      { numero_id: 1, apelido: 'Bruno', conversas: 3, respondidas_ia: 2, transferencias_recebidas: 1, primeira_resposta_colaborador: t(60, 120), espera_transferencia: t(300), sem_resposta: 0 },
      { numero_id: 2, apelido: 'ana', conversas: 10, respondidas_ia: 7, transferencias_recebidas: 2, primeira_resposta_colaborador: t(30, 45), espera_transferencia: t(null), sem_resposta: 1 },
      { numero_id: 3, apelido: 'Carla', conversas: 5, respondidas_ia: 0, transferencias_recebidas: 0, primeira_resposta_colaborador: t(null), espera_transferencia: t(null), sem_resposta: 2 },
    ],
    por_dia: dias(7),
    mapa_hora: mapa(),
    saude: {
      numeros: {
        conectados: 1,
        ativos: 2,
        lista: [
          { numero_id: 1, apelido: 'Bruno', status: 'conectado', status_em: '2026-10-17T10:00:00' },
          { numero_id: 2, apelido: 'ana', status: 'desconectado', status_em: null },
        ],
      },
      pedidos: 40,
      falhas: { total: 2, por_codigo: { timeout: 2 } },
      duracao_ms: { mediana: 1200, p90: 4000, amostras: 40 },
      descartadas: { total: 1, por_motivo: { cliente_escreveu: 1 } },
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
    numero_id: 1,
    numero_apelido: 'Bruno',
    nome: `Cliente ${id}`,
    estado: 'ia',
    desde: '2026-10-17T09:00:00',
    ultima_em: '2026-10-17T09:05:00',
    ultima_mensagem: 'quero saber do pedido',
    ...extra,
  };
}

function semResposta(total = 12, n = 2): SemRespostaAgora {
  return { total, sem_resposta_min: 15, conversas: Array.from({ length: n }, (_, i) => conversa(10 + i)) };
}

const ZERADO = (): Indicadores => {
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
  return {
    ...d,
    ...z,
    por_numero: [],
    por_dia: dias(7).map((x) => ({ ...x, conversas: 0, respondidas_ia: 0, respondidas_colaborador: 0 })),
    mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)),
    saude: { ...d.saude, numeros: { conectados: 0, ativos: 0, lista: [] }, pedidos: 0, falhas: { total: 0, por_codigo: {} }, duracao_ms: { mediana: null, p90: null, amostras: 0 }, descartadas: { total: 0, por_motivo: {} } },
    sombra: { avaliadas: 0, boa: 0, taxa_boa: null },
    anterior: { ...z, desde: '2026-10-04', ate: '2026-10-10' },
  } as Indicadores;
};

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
        { path: 'atendimento/sombra', component: Vazio },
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

async function abrir(url = URL_PERSONALIZADO): Promise<RouterTestingHarness> {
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

async function aberta(url = URL_PERSONALIZADO, dados = indicadores(), sr = semResposta()): Promise<RouterTestingHarness> {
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

function botao(h: RouterTestingHarness, rotulo: string | RegExp): HTMLButtonElement | undefined {
  return Array.from(raiz(h).querySelectorAll<HTMLButtonElement>('button')).find((b) =>
    typeof rotulo === 'string' ? texto(b) === rotulo : rotulo.test(texto(b)),
  );
}

function linhasColaborador(h: RouterTestingHarness): string[] {
  return Array.from(raiz(h).querySelectorAll('[data-por-colaborador] tbody tr')).map((tr) => tr.getAttribute('data-numero')!);
}

function comoUsuario(permissoes: Eu['permissoes']): void {
  TestBed.inject(EuService).eu.set({
    tipo: 'usuario',
    id: 4,
    login: 'gestor',
    nome: 'Gestor',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes,
  });
}

beforeEach(() => configurar());
afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
});

// ==========================================================================================
describe('Spec 14: CA14.9 a tela mostra tudo', () => {
  it('pede o período da URL e a lista ao vivo com as primeiras 10', async () => {
    const h = await abrir();
    const [r] = pendentes(BASE, false);
    expect(r.request.params.get('desde')).toBe('2026-10-11');
    expect(r.request.params.get('ate')).toBe('2026-10-17');
    expect(r.request.params.has('numero_id')).toBe(false);
    const [s] = pendentes(SR);
    expect(s.request.params.get('limite')).toBe(String(SEM_RESPOSTA_NA_TELA));
    expect(SEM_RESPOSTA_NA_TELA).toBe(10);
    responderTudo();
    await bombear(h);
    // Nenhum outro pedido da tela (o /api/status é do AuthService, fora daqui)
    expect(pendentes(BASE).length + pendentes(SR).length + pendentes(CSV).length).toBe(0);
  });

  it('os cinco números de destaque, na ordem, com o delta em texto sem cor de estado e a dica', async () => {
    const h = await aberta();
    const cartoes = Array.from(raiz(h).querySelectorAll('[data-destaque]'));
    expect(cartoes.map((c) => c.getAttribute('data-destaque'))).toEqual([
      'conversas',
      'resolvidas',
      'primeira-resposta',
      'espera',
      'sem-resposta',
    ]);
    // Spec 18: o número de destaque é o .otz-kpi__valor[data-valor]
    const valor = (i: number) => texto(cartoes[i].querySelector('.otz-kpi__valor[data-valor]'));
    expect(valor(0)).toBe('4');
    expect(valor(1)).toBe('25%');
    expect(valor(2)).toBe('2 min');
    expect(valor(3)).toBe('10 min');
    expect(valor(4)).toBe('12');
    expect(texto(cartoes[0])).toContain('+100% que os 7 dias anteriores');
    expect(texto(cartoes[1])).toContain('+5 pontos que os 7 dias anteriores');
    expect(texto(cartoes[2])).toContain('Igual a os 7 dias anteriores');
    for (const c of cartoes) {
      expect(c.querySelector('app-ajuda'), c.getAttribute('data-destaque')!).not.toBeNull();
      expect(c.innerHTML).not.toMatch(/text-(halt|live)|bg-(halt|live)/);
    }
    expect(cartoes.map((c) => c.querySelector('app-ajuda')!.getAttribute('data-ajuda'))).toEqual([
      'indicadores.conversas',
      'indicadores.resolvidas',
      'indicadores.primeiraResposta',
      'indicadores.esperaTransferencia',
      'indicadores.semResposta',
    ]);
    // "Sem resposta agora" tem o link para a lista
    expect(cartoes[4].querySelector('button')).not.toBeNull();
  });

  it('série diária, transferências por motivo (só as que têm total), mapa 7 × 24 e saúde', async () => {
    const h = await aberta();
    const serie = raiz(h).querySelector('[data-serie]')!;
    expect(serie.querySelectorAll(':scope > li').length).toBe(7);
    const tr = Array.from(raiz(h).querySelectorAll('[data-transferencias] tbody tr'));
    expect(tr.map((x) => Array.from(x.querySelectorAll('td')).map((td) => texto(td)))).toEqual([
      ['pedida pela empresa', '2'],
      ['falhas seguidas do sistema da empresa', '1'],
    ]);
    // A barra é proporcional ao maior (2 -> 100%, 1 -> 50%) e escondida do leitor de tela
    // Spec 18: a barra é o app-barra-proporcional (aria-hidden no host), com o preenchimento dentro
    const hosts = tr.map((x) => x.querySelector<HTMLElement>('app-barra-proporcional')!);
    for (const b of hosts) expect(b.getAttribute('aria-hidden')).toBe('true');
    const barras = hosts.map((b) => b.querySelector<HTMLElement>('.barra__preenchimento')!.style.width);
    expect(barras).toEqual(['100%', '50%']);
    expect(texto(raiz(h))).toContain('1 sem resposta do colaborador · 2 com realerta à equipe');
    const linhas = raiz(h).querySelectorAll('[data-mapa] tbody tr');
    expect(linhas.length).toBe(7);
    for (const l of Array.from(linhas)) expect(l.querySelectorAll('td').length).toBe(24);
    // Spec 18: a saúde dos números é uma tabela, com o status em otz-tag (ícone + texto)
    const saude = Array.from(raiz(h).querySelectorAll('[data-saude-numeros] tbody tr'));
    expect(saude.map((l) => l.getAttribute('data-estado'))).toEqual(['conectado', 'desconectado']);
    expect(saude[0].querySelector('.otz-tag.otz-tag--concluido')).not.toBeNull();
    expect(texto(saude[0].querySelector('.otz-tag'))).toBe('Conectado');
    expect(saude[1].querySelector('.otz-tag.otz-tag--erro')).not.toBeNull();
    expect(texto(saude[1].querySelector('.otz-tag'))).toBe('Desconectado');
    for (const l of saude) expect(l.querySelector('.otz-tag i.pi')!.getAttribute('aria-hidden')).toBe('true');
    const corpo = texto(raiz(h));
    expect(corpo).toContain('1 de 2');
    expect(corpo).toContain('2 de 40');
    // Spec 32 (CA32.11): o rótulo no lugar do código cru
    expect(corpo).toContain('Sem resposta no prazo 2');
    expect(corpo).toContain('1 resposta descartada');
    expect(texto(raiz(h).querySelector('[data-sombra]'))).toContain('80%');
  });

  it('tabela por colaborador ordenável: conversas desc, Colaborador (número) asc/desc, sem amostras sempre no fim', async () => {
    const h = await aberta();
    expect(linhasColaborador(h)).toEqual(['2', '3', '1']);
    // Spec 18: a primeira coluna é "Colaborador (número)"
    const primeira = raiz(h).querySelector('[data-por-colaborador] thead th')!;
    expect(texto(primeira)).toBe('Colaborador (número)');
    botao(h, /^Colaborador \(número\)/)!.click();
    await bombear(h, 2);
    expect(linhasColaborador(h)).toEqual(['2', '1', '3']);
    const th = botao(h, /^Colaborador \(número\)/)!.closest('th')!;
    expect(th).toBe(primeira);
    expect(th.getAttribute('aria-sort')).toBe('ascending');
    botao(h, /^Colaborador \(número\)/)!.click();
    await bombear(h, 2);
    expect(linhasColaborador(h)).toEqual(['3', '1', '2']);
    expect(th.getAttribute('aria-sort')).toBe('descending');
    botao(h, /^Primeira resposta/)!.click();
    await bombear(h, 2);
    expect(linhasColaborador(h)).toEqual(['1', '2', '3']);
    botao(h, /^Primeira resposta/)!.click();
    await bombear(h, 2);
    expect(linhasColaborador(h)).toEqual(['2', '1', '3']);
    // Sem amostras: texto, não "null"
    expect(texto(raiz(h).querySelector('[data-numero="3"]'))).toContain('sem respostas');
    expect(texto(raiz(h).querySelector('[data-por-colaborador]'))).not.toMatch(/null|NaN|undefined/);
  });

  it('"Sem resposta agora": cada linha abre a conversa e "Ver todas" pede o máximo da API', async () => {
    const h = await aberta();
    // Spec 18: "Sem resposta agora" é uma tabela
    const itens = Array.from(raiz(h).querySelectorAll('[data-sem-resposta] tbody tr'));
    expect(itens.length).toBe(2);
    expect(itens[0].querySelector('a')!.getAttribute('href')).toBe('/atendimento/10');
    expect(texto(itens[0])).toContain('Cliente 10');
    expect(texto(itens[0])).toContain('quero saber do pedido');
    botao(h, 'Ver todas (12)')!.click();
    await bombear(h, 2);
    const [r] = pendentes(SR);
    expect(r.request.params.get('limite')).toBe(String(SEM_RESPOSTA_TODAS));
    r.flush(semResposta(12, 12) as Qualquer);
    await bombear(h);
    expect(raiz(h).querySelectorAll('[data-sem-resposta] tbody tr').length).toBe(12);
    expect(botao(h, /^Ver todas/)).toBeUndefined();
  });

  it('sem a permissão das conversas, a linha não vira link (mas a lista aparece)', async () => {
    comoUsuario({ atendimento_indicadores: 'ver' });
    const h = await aberta();
    const itens = Array.from(raiz(h).querySelectorAll('[data-sem-resposta] tbody tr'));
    expect(itens.length).toBe(2);
    expect(itens[0].querySelector('a')).toBeNull();
    // Nem o link do modo sombra
    expect(raiz(h).querySelector('[data-sombra] a')).toBeNull();
  });

  it('cliente sem nome e prévia nula não quebram a linha', async () => {
    const h = await aberta(URL_PERSONALIZADO, indicadores(), {
      total: 1,
      sem_resposta_min: 15,
      conversas: [conversa(5, { nome: null, ultima_mensagem: null })],
    });
    const li = raiz(h).querySelector('[data-sem-resposta] tbody tr')!;
    expect(texto(li)).toContain('Sem nome');
    expect(texto(li)).toContain('desde 17/10 09:00');
    expect(texto(li)).not.toMatch(/null|NaN|undefined/);
  });

  it('"desde" que não é data não derruba o desenho: a linha mostra "espera há ?"', async () => {
    const h = await abrir();
    responderTudo(indicadores(), { total: 1, sem_resposta_min: 15, conversas: [conversa(5, { desde: 'lixo' })] });
    let erro: unknown = null;
    try {
      await bombear(h);
    } catch (e) {
      erro = e;
    }
    expect(erro).toBeNull();
    expect(texto(raiz(h).querySelector('[data-sem-resposta] tbody tr'))).toContain('espera há ?');
  });
});

// ==========================================================================================
describe('Spec 14: filtros na URL', () => {
  it('período personalizado e número na URL viram o pedido; recarregar restaura o mesmo filtro', async () => {
    const url = '/atendimento/indicadores?periodo=personalizado&desde=2026-09-01&ate=2026-09-30&numero=2';
    let h = await abrir(url);
    const pedir = () => {
      const [r] = pendentes(BASE, false);
      const [s] = pendentes(SR);
      return { r, s };
    };
    let { r, s } = pedir();
    expect([r.request.params.get('desde'), r.request.params.get('ate'), r.request.params.get('numero_id')]).toEqual([
      '2026-09-01',
      '2026-09-30',
      '2',
    ]);
    expect(s.request.params.get('numero_id')).toBe('2');
    responderTudo();
    await bombear(h);
    const desde = raiz(h).querySelector<HTMLInputElement>('#indicadores-desde')!;
    expect(desde.value).toBe('2026-09-01');
    expect(raiz(h).querySelector('[data-periodo="personalizado"]')!.getAttribute('aria-pressed')).toBe('true');

    // "Recarregar": uma tela nova, do zero, com a mesma URL
    h.fixture.destroy();
    TestBed.resetTestingModule();
    configurar();
    h = await abrir(url);
    ({ r, s } = pedir());
    expect(r.request.params.get('desde')).toBe('2026-09-01');
    expect(r.request.params.get('numero_id')).toBe('2');
    responderTudo();
    await bombear(h);
  });

  it('escolher "Hoje" e um número escreve na URL (link compartilhável) e pede de novo', async () => {
    const h = await aberta();
    const router = TestBed.inject(Router);
    raiz(h).querySelector<HTMLButtonElement>('[data-periodo="hoje"]')!.click();
    await bombear(h);
    const tree = router.parseUrl(router.url);
    expect(tree.queryParams['periodo']).toBe('hoje');
    expect(tree.queryParams['desde']).toBeUndefined();
    const [r] = pendentes(BASE, false);
    const hoje = dataIso(new Date());
    expect([r.request.params.get('desde'), r.request.params.get('ate')]).toEqual([hoje, hoje]);
    responderTudo();
    await bombear(h);
    const select = raiz(h).querySelector<HTMLSelectElement>('#indicadores-numero')!;
    expect(Array.from(select.options).map((o) => o.text.trim())).toEqual(['Todos', 'Bruno', 'ana', 'Carla']);
    select.value = '3';
    select.dispatchEvent(new Event('change'));
    await bombear(h);
    expect(router.parseUrl(router.url).queryParams['numero']).toBe('3');
    const [r2] = pendentes(BASE, false);
    expect(r2.request.params.get('numero_id')).toBe('3');
    responderTudo();
    await bombear(h);
    // "Todos" tira o número da URL
    select.value = '';
    select.dispatchEvent(new Event('change'));
    await bombear(h);
    expect(router.parseUrl(router.url).queryParams['numero']).toBeUndefined();
    expect(pendentes(BASE, false)[0].request.params.has('numero_id')).toBe(false);
    responderTudo();
  });

  for (const [nome, q] of [
    ['número que não é inteiro', 'numero=abc'],
    ['número negativo', 'numero=-3'],
    ['número zero', 'numero=0'],
    ['período desconhecido', 'periodo=semana'],
    ['parâmetro com unicode', 'periodo=%F0%9F%8E%89&numero=1.5'],
  ] as const) {
    it(`URL com ${nome}: cai no padrão (7 dias, todos os números)`, async () => {
      const h = await abrir(`/atendimento/indicadores?${q}`);
      const [r] = pendentes(BASE, false);
      expect(r.request.params.has('numero_id')).toBe(false);
      const p = periodoDoFiltro({ preset: '7d', desde: null, ate: null, numeroId: null });
      expect('desde' in p && r.request.params.get('desde')).toBe('desde' in p ? p.desde : false);
      responderTudo();
      await bombear(h);
    });
  }
});

// ==========================================================================================
describe('Spec 14: período personalizado inválido', () => {
  for (const [nome, desde, ate, mensagem] of [
    ['desde depois de até', '2026-10-17', '2026-10-01', 'A data inicial precisa ser igual ou anterior à final.'],
    ['mais de 90 dias', '2026-01-01', '2026-10-17', 'Escolha um período de até 90 dias.'],
    ['sem a data final', '2026-10-01', '', 'Escolha as duas datas do período.'],
    ['data malformada', '01/10/2026', '2026-10-17', 'Escolha as duas datas do período.'],
    ['texto qualquer', 'abc', 'def', 'Escolha as duas datas do período.'],
  ] as const) {
    it(`${nome}: mensagem na tela, campos marcados, nenhum pedido e botões desligados`, async () => {
      const h = await abrir(`/atendimento/indicadores?periodo=personalizado&desde=${desde}&ate=${ate}`);
      expect(pendentes(BASE).length).toBe(0);
      const alerta = raiz(h).querySelector('#indicadores-erro-periodo')!;
      expect(alerta.getAttribute('role')).toBe('alert');
      expect(texto(alerta)).toBe(mensagem);
      for (const id of ['#indicadores-desde', '#indicadores-ate']) {
        const campo = raiz(h).querySelector(id)!;
        expect(campo.getAttribute('aria-describedby')).toBe('indicadores-erro-periodo');
      }
      expect(botao(h, 'Atualizar')!.disabled).toBe(true);
      expect(botao(h, 'Exportar CSV')!.disabled).toBe(true);
      botao(h, 'Atualizar')!.click();
      await bombear(h, 2);
      expect(pendentes(BASE).length).toBe(0);
      // Os pedidos que sobraram são só os da lista ao vivo (se houver); nada do período
      for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    });
  }

  it('período inválido: os campos De/Até ficam com aria-invalid="true"', async () => {
    // O aria-invalid do template chega ao DOM (o BrnInput do hlmInput não o sobrescreve com null).
    const h = await abrir('/atendimento/indicadores?periodo=personalizado&desde=2026-10-17&ate=2026-10-01');
    expect(raiz(h).querySelector('#indicadores-erro-periodo')).not.toBeNull();
    for (const id of ['#indicadores-desde', '#indicadores-ate']) {
      expect(raiz(h).querySelector(id)!.getAttribute('aria-invalid'), id).toBe('true');
    }
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
  });

  it('90 dias exatos valem', async () => {
    const h = await abrir('/atendimento/indicadores?periodo=personalizado&desde=2026-07-20&ate=2026-10-17');
    expect(pendentes(BASE, false).length).toBe(1);
    expect(raiz(h).querySelector('#indicadores-erro-periodo')).toBeNull();
    responderTudo();
  });

  it('data que o navegador aceita mas o servidor recusa (30/02): o erro da API aparece, sem travar', async () => {
    const h = await abrir('/atendimento/indicadores?periodo=personalizado&desde=2026-02-30&ate=2026-03-02');
    const pedidos = pendentes(BASE, false);
    if (pedidos.length) {
      pedidos[0].flush({ detail: 'desde deve ser uma data AAAA-MM-DD' }, { status: 422, statusText: 'x' });
      for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
      await bombear(h);
      expect(texto(raiz(h))).toContain('desde deve ser uma data AAAA-MM-DD');
      expect(botao(h, 'Tentar de novo')).toBeDefined();
    } else {
      expect(raiz(h).querySelector('#indicadores-erro-periodo')).not.toBeNull();
    }
  });

  it('corrigir a data some com o erro e carrega', async () => {
    const h = await abrir('/atendimento/indicadores?periodo=personalizado&desde=2026-10-17&ate=2026-10-01');
    const ate = raiz(h).querySelector<HTMLInputElement>('#indicadores-ate')!;
    ate.value = '2026-10-17';
    ate.dispatchEvent(new Event('change'));
    await bombear(h);
    expect(raiz(h).querySelector('#indicadores-erro-periodo')).toBeNull();
    expect(pendentes(BASE, false).length).toBe(1);
    responderTudo();
  });
});

// ==========================================================================================
describe('Spec 14: troca rápida de filtro', () => {
  it('a resposta do filtro antigo, chegando depois, é descartada (só a última vale)', async () => {
    const h = await abrir();
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/atendimento/indicadores?periodo=personalizado&desde=2026-09-01&ate=2026-09-07');
    await bombear(h);
    await router.navigateByUrl('/atendimento/indicadores?periodo=personalizado&desde=2026-08-01&ate=2026-08-07&numero=2');
    await bombear(h);
    const pedidos = pendentes(BASE, false);
    expect(pedidos.length).toBe(3);
    const ultimo = pedidos.find((r) => r.request.params.get('desde') === '2026-08-01')!;
    ultimo.flush(indicadores({ periodo: { desde: '2026-08-01', ate: '2026-08-07', dias: 7 }, volume: { conversas_atendidas: 777, contatos_novos: 0, mensagens_recebidas: 1 } }) as Qualquer);
    await bombear(h);
    for (const r of pedidos.filter((x) => x !== ultimo)) {
      r.flush(indicadores({ volume: { conversas_atendidas: 111, contatos_novos: 0, mensagens_recebidas: 1 } }) as Qualquer);
    }
    const srs = pendentes(SR);
    // A lista também: a última (do número 2) vale
    const srUltima = srs.find((r) => r.request.params.get('numero_id') === '2')!;
    srUltima.flush(semResposta(3, 1) as Qualquer);
    for (const r of srs.filter((x) => x !== srUltima)) r.flush(semResposta(99, 2) as Qualquer);
    await bombear(h);
    const valor = texto(raiz(h).querySelector('[data-destaque="conversas"] [data-valor]'));
    expect(valor).toBe('777');
    expect(texto(raiz(h).querySelector('[data-destaque="sem-resposta"] [data-valor]'))).toBe('3');
    expect(texto(raiz(h))).toContain('01/08/2026 a 07/08/2026');
  });

  it('o erro do filtro antigo, chegando depois, não apaga a tela nova', async () => {
    const h = await abrir();
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/atendimento/indicadores?periodo=personalizado&desde=2026-09-01&ate=2026-09-07');
    await bombear(h);
    const [antigo, novo] = pendentes(BASE, false);
    novo.flush(indicadores() as Qualquer);
    antigo.flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    for (const r of pendentes(SR)) r.flush(semResposta() as Qualquer);
    await bombear(h);
    expect(raiz(h).querySelectorAll('[data-destaque]').length).toBe(5);
    expect(botao(h, 'Tentar de novo')).toBeUndefined();
  });
});

// ==========================================================================================
describe('Spec 14: erros da API', () => {
  it('403 sem a permissão: diz que o usuário não tem acesso (e não trava carregando)', async () => {
    const h = await abrir();
    pendentes(BASE, false)[0].flush({ detail: 'Sem permissão' }, { status: 403, statusText: 'Forbidden' });
    pendentes(SR)[0].flush({ detail: 'Sem permissão' }, { status: 403, statusText: 'Forbidden' });
    await bombear(h);
    const corpo = texto(raiz(h));
    expect(corpo).toContain('Seu usuário não tem acesso à visão geral do atendimento');
    expect(corpo).not.toContain('Carregando a visão geral');
    expect(raiz(h).querySelector('[role="alert"]')).not.toBeNull();
    // O token continua (403 não é sessão vencida)
    expect(localStorage.getItem('assistente.token')).toBe('tok');
  });

  it('500: mensagem com "Tentar de novo", que pede de novo e mostra a tela', async () => {
    const h = await abrir();
    pendentes(BASE, false)[0].flush({ detail: 'erro interno' }, { status: 500, statusText: 'x' });
    pendentes(SR)[0].flush(semResposta() as Qualquer);
    await bombear(h);
    expect(texto(raiz(h))).toContain('erro interno');
    botao(h, 'Tentar de novo')!.click();
    await bombear(h);
    responderTudo();
    await bombear(h);
    expect(raiz(h).querySelectorAll('[data-destaque]').length).toBe(5);
  });

  it('sem conexão: mensagem de sem conexão', async () => {
    const h = await abrir();
    pendentes(BASE, false)[0].error(new ProgressEvent('error'), { status: 0, statusText: '' });
    for (const r of pendentes(SR)) r.error(new ProgressEvent('error'), { status: 0, statusText: '' });
    await bombear(h);
    expect(texto(raiz(h))).toContain('Sem conexão com o servidor.');
  });

  it('401 em qualquer chamada: limpa o token e vai para o login', async () => {
    const h = await abrir();
    pendentes(BASE, false)[0].flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'Unauthorized' });
    for (const r of pendentes(SR)) r.flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    await bombear(h, 6);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2Fatendimento%2Findicadores%3Fperiodo%3Dpersonalizado%26desde%3D2026-10-11%26ate%3D2026-10-17');
  });

  it('só a lista ao vivo falha: o resto da tela aparece e a lista mostra o erro com "Tentar de novo"', async () => {
    const h = await abrir();
    pendentes(BASE, false)[0].flush(indicadores() as Qualquer);
    pendentes(SR)[0].flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(h);
    expect(raiz(h).querySelectorAll('[data-destaque]').length).toBe(5);
    // Spec 18: sem valor, o .otz-kpi__valor mostra "—" e o motivo vai na referência
    expect(texto(raiz(h).querySelector('[data-destaque="sem-resposta"] [data-valor]'))).toBe('—');
    expect(texto(raiz(h).querySelector('[data-destaque="sem-resposta"] [data-vazio-destaque]'))).toBe('Indisponível');
    const secao = raiz(h).querySelector('#sem-resposta-agora')!;
    expect(texto(secao)).toContain('Tentar de novo');
  });

  it('exportar CSV: pede o .csv com o mesmo filtro; 403 aparece na tela', async () => {
    const criar = vi.fn(() => 'blob:falso');
    const revogar = vi.fn();
    const original = { criar: URL.createObjectURL, revogar: URL.revokeObjectURL };
    URL.createObjectURL = criar as Qualquer;
    URL.revokeObjectURL = revogar as Qualquer;
    const clique = vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(() => undefined);
    try {
      const h = await aberta('/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17&numero=2');
      botao(h, 'Exportar CSV')!.click();
      await bombear(h, 2);
      const [r] = pendentes(CSV);
      expect(r.request.params.get('desde')).toBe('2026-10-11');
      expect(r.request.params.get('numero_id')).toBe('2');
      expect(r.request.responseType).toBe('blob');
      r.flush(new Blob(['﻿dia;numero\r\n']));
      await bombear(h);
      expect(criar).toHaveBeenCalledTimes(1);
      expect(clique).toHaveBeenCalledTimes(1);
      botao(h, 'Exportar CSV')!.click();
      await bombear(h, 2);
      pendentes(CSV)[0].flush(new Blob(['{}']), { status: 403, statusText: 'Forbidden' });
      await bombear(h);
      expect(texto(raiz(h))).toContain('Seu usuário não tem acesso à visão geral do atendimento');
    } finally {
      URL.createObjectURL = original.criar;
      URL.revokeObjectURL = original.revogar;
      clique.mockRestore();
    }
  });
});

// ==========================================================================================
describe('Spec 14: estados vazios', () => {
  it('período sem mensagens: estado vazio com ação, sem série, mapa nem tabela; lista vazia diz isso', async () => {
    const h = await aberta(URL_PERSONALIZADO, ZERADO(), { total: 0, sem_resposta_min: 15, conversas: [] });
    expect(raiz(h).querySelector('[data-vazio]')).not.toBeNull();
    expect(raiz(h).querySelector('[data-serie]')).toBeNull();
    expect(raiz(h).querySelector('[data-mapa]')).toBeNull();
    expect(raiz(h).querySelector('[data-por-colaborador]')).toBeNull();
    expect(texto(raiz(h))).toContain('Ninguém está esperando resposta há mais de 15 min.');
    expect(texto(raiz(h))).toContain('Nenhum número ativo');
    expect(texto(raiz(h))).not.toMatch(/null|NaN|undefined/);
    expect(botao(h, 'Ver os últimos 30 dias')).toBeDefined();
  });

  it('número em desligado ou sombra no período inteiro: "A IA não estava respondendo neste período"', async () => {
    const d = indicadores();
    const h = await aberta(URL_PERSONALIZADO, { ...d, ia: { ligada: false, conversas: 0, resolvidas: 0, taxa: null } });
    expect(texto(raiz(h).querySelector('[data-destaque="resolvidas"]'))).toContain(
      'A IA não estava respondendo neste período',
    );
  });

  it('sem respostas e sem transferências: os cartões de tempo dizem isso, sem "null"', async () => {
    const d = indicadores();
    const h = await aberta(URL_PERSONALIZADO, {
      ...d,
      tempos: { ...d.tempos, primeira_resposta: t(null), espera_transferencia: t(null) },
      anterior: { ...d.anterior, tempos: { ...d.anterior.tempos, primeira_resposta: t(null), espera_transferencia: t(null) } },
    });
    expect(texto(raiz(h).querySelector('[data-destaque="primeira-resposta"]'))).toContain('Sem respostas');
    expect(texto(raiz(h).querySelector('[data-destaque="espera"]'))).toContain('Sem transferências respondidas');
    expect(texto(raiz(h).querySelector('[data-destaques]'))).not.toMatch(/null|NaN|undefined/);
  });
});

// ==========================================================================================
describe('Spec 14: atualização automática de 60 s', () => {
  it('só a saúde (so_saude) e a lista ao vivo, a cada 60 s; o resto fica; parou ao sair da tela', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    expect(INTERVALO_INDICADORES_MS).toBe(60_000);
    const h = await aberta();
    vi.advanceTimersByTime(59_000);
    await bombear(h, 2);
    expect(pendentes(BASE).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
    vi.advanceTimersByTime(1_000);
    await bombear(h, 2);
    expect(pendentes(BASE, false).length).toBe(0);
    const [saude] = pendentes(BASE, true);
    expect(saude.request.params.get('so_saude')).toBe('true');
    expect(saude.request.params.get('desde')).toBe('2026-10-11');
    const [sr] = pendentes(SR);
    const d = indicadores();
    saude.flush({ saude: { ...d.saude, numeros: { ...d.saude.numeros, conectados: 0 } }, sombra: { avaliadas: 10, boa: 5, taxa_boa: 0.5 } } as Qualquer);
    sr.flush(semResposta(30, 3) as Qualquer);
    await bombear(h);
    expect(texto(raiz(h))).toContain('0 de 2');
    expect(texto(raiz(h).querySelector('[data-sombra]'))).toContain('50%');
    expect(texto(raiz(h).querySelector('[data-destaque="sem-resposta"] [data-valor]'))).toBe('30');
    // O resto não mudou
    expect(texto(raiz(h).querySelector('[data-destaque="conversas"] [data-valor]'))).toBe('4');
    // Falha passageira da saúde: fica a anterior
    vi.advanceTimersByTime(60_000);
    await bombear(h, 2);
    pendentes(BASE, true)[0].flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    pendentes(SR)[0].flush(semResposta(30, 3) as Qualquer);
    await bombear(h);
    expect(texto(raiz(h))).toContain('0 de 2');
    expect(raiz(h).querySelectorAll('[data-destaque]').length).toBe(5);

    // Sai da tela: nenhum pedido depois
    await TestBed.inject(Router).navigateByUrl('/outra');
    await bombear(h);
    vi.advanceTimersByTime(180_000);
    await bombear(h, 2);
    expect(pendentes(BASE).length).toBe(0);
    expect(pendentes(SR).length).toBe(0);
  });

  it('o botão Atualizar refaz tudo (não só a saúde)', async () => {
    const h = await aberta();
    botao(h, 'Atualizar')!.click();
    await bombear(h, 2);
    expect(pendentes(BASE, false).length).toBe(1);
    expect(pendentes(SR).length).toBe(1);
    responderTudo();
  });
});

// ==========================================================================================
describe('Spec 14: 360 px (jsdom: estrutura e classes)', () => {
  // Largura útil numa tela de 360 px: o host tem p-6 (24 px de cada lado)
  const UTIL = 360 - 48;
  const FIXA = /(?:^|\s)(?:min-w|w)-\[(\d+)px\]/;

  // Spec 18: as classes do design system fazem o que o Tailwind fazia: otz-kpi-faixa é grade com
  // auto-fit (empilha numa coluna em tela estreita), otz-tabela-rolagem rola na horizontal dentro do
  // bloco e otz-cabecalho-pagina__acoes quebra linha.
  it('cartões empilham em uma coluna; mapa e tabela rolam dentro do próprio bloco', async () => {
    const h = await aberta();
    const destaques = raiz(h).querySelector('[data-destaques]')!;
    expect(destaques.classList.contains('otz-kpi-faixa')).toBe(true);
    const mapaHost = raiz(h).querySelector('app-mapa-calor')!;
    const visual = mapaHost.querySelector('[data-mapa-visual]')!;
    expect(visual.parentElement!.classList.contains('otz-tabela-rolagem')).toBe(true);
    expect(raiz(h).querySelector('[data-mapa]')!.closest('.otz-tabela-rolagem')).not.toBeNull();
    const tabela = raiz(h).querySelector('[data-por-colaborador]')!;
    expect(tabela.parentElement!.classList.contains('otz-tabela-rolagem')).toBe(true);
    expect(raiz(h).querySelector('[data-filtros]')!.classList.contains('otz-cabecalho-pagina__acoes')).toBe(true);
    expect(raiz(h).querySelector('[data-filtros]')!.closest('.otz-cabecalho-pagina')).not.toBeNull();
    // As regras globais do design system estão carregadas no teste? Se estiverem, conferem o que
    // as classes prometem.
    const css = Array.from(document.querySelectorAll('style')).map((s) => s.textContent ?? '').join('\n');
    if (css.includes('.otz-tabela-rolagem')) {
      expect(css).toMatch(/\.otz-tabela-rolagem\s*\{[^}]*overflow-x:\s*auto/);
      expect(css).toMatch(/\.otz-kpi-faixa\s*\{[^}]*auto-fit/);
      expect(css).toMatch(/\.otz-cabecalho-pagina__acoes\s*\{[^}]*flex-wrap:\s*wrap/);
    }
  });

  it('nenhum elemento com largura fixa maior que a tela fora de um bloco que rola', async () => {
    const h = await aberta();
    const ruins: string[] = [];
    for (const e of Array.from(raiz(h).querySelectorAll<HTMLElement>('[class]'))) {
      const m = FIXA.exec(e.getAttribute('class') ?? '');
      if (!m || Number(m[1]) <= UTIL) continue;
      let rola = false;
      for (let p: HTMLElement | null = e.parentElement; p && p !== raiz(h); p = p.parentElement) {
        if (/(^|\s)overflow-x-auto(\s|$)/.test(p.className)) rola = true;
      }
      if (!rola) ruins.push(`${e.tagName.toLowerCase()}.${m[0].trim()}`);
    }
    expect(ruins).toEqual([]);
  });

  // Tailwind: gap-N = N × 4 px; gap-px = 1 px
  function gapPx(classe: string): number {
    const m = /(?:^|\s)gap-(?:x-)?(px|\d+(?:\.\d+)?)(?:\s|$)/.exec(classe);
    if (!m) return 0;
    return m[1] === 'px' ? 1 : Number(m[1]) * 4;
  }

  it('90 dias cabem em 360 px (folga proporcional) ou rolam dentro do próprio bloco', () => {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput('dias', dias(90, '2026-07-20'));
    f.componentRef.setInput('rotulo', 'Conversas atendidas por dia');
    f.detectChanges();
    const host = f.nativeElement as HTMLElement;
    const ol = host.querySelector('[data-serie]')!;
    expect(ol.querySelectorAll(':scope > li').length).toBe(90);
    // Spec 18: a folga vem do CSS do componente; acima de 31 dias a série fica "densa" (folga de
    // uma borda) em vez do espaço normal
    expect(ol.classList.contains('serie__barras--densa')).toBe(true);
    const minimo = (90 - 1) * gapPx(ol.getAttribute('class') ?? '');
    const rola = [ol, host, ...Array.from(host.querySelectorAll('*'))].some(
      (e) => e.contains(ol) && /(^|\s)overflow-x-auto(\s|$)/.test(e.getAttribute('class') ?? ''),
    );
    expect(
      minimo <= UTIL || rola,
      `as ${90 - 1} folgas somam ${minimo}px (> ${UTIL}px úteis) e o bloco não rola`,
    ).toBe(true);
  });

  it('7 e 30 dias cabem', () => {
    for (const n of [7, 30]) {
      const f = TestBed.createComponent(SerieDiaria);
      f.componentRef.setInput('dias', dias(n));
      f.componentRef.setInput('rotulo', 'x');
      f.detectChanges();
      const ol = (f.nativeElement as HTMLElement).querySelector('[data-serie]')!;
      expect((n - 1) * gapPx(ol.getAttribute('class') ?? ''), `${n} dias`).toBeLessThanOrEqual(UTIL);
      // Até 31 dias a folga normal (var(--otz-space-2xs)) cabe
      expect(ol.classList.contains('serie__barras--densa'), `${n} dias`).toBe(false);
      f.destroy();
    }
  });
});

// ==========================================================================================
describe('Spec 14: leitor de tela', () => {
  // Spec 18: o desenho do mapa é só visual (aria-hidden, valor no title de cada célula) e os números
  // ficam na tabela alternativa [data-mapa]; a intensidade é opacidade sobre --otz-color-chart-1.
  it('mapa de calor: legenda, tabela alternativa com cabeçalhos com escopo, title em cada célula ("terça, 14h: 23 mensagens")', () => {
    const f = TestBed.createComponent(MapaCalor);
    f.componentRef.setInput('mapa', mapa());
    f.componentRef.setInput('rotulo', 'Mensagens recebidas por dia da semana e hora');
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const tabela = el.querySelector('table[data-mapa]')!;
    expect(texto(tabela.querySelector('caption.otz-sr-only'))).toBe('Mensagens recebidas por dia da semana e hora');
    expect(tabela.querySelectorAll('thead th[scope="col"]').length).toBe(25);
    expect(tabela.querySelectorAll('tbody th[scope="row"]').length).toBe(7);
    const td = tabela.querySelectorAll('tbody tr')[1].querySelectorAll('td')[14];
    expect(texto(td)).toBe('23');
    const visual = el.querySelector('[data-mapa-visual]')!;
    expect(visual.closest('[aria-hidden="true"]')).not.toBeNull();
    const celulas = Array.from(visual.querySelectorAll('.mapa__celula'));
    expect(celulas.length).toBe(7 * 24);
    const celula = (dia: number, hora: number) => celulas[dia * 24 + hora];
    expect(celula(1, 14).getAttribute('title')).toBe('terça, 14h: 23 mensagens');
    expect(celula(0, 9).getAttribute('title')).toBe('segunda, 9h: 1 mensagem');
    expect(celula(6, 23).getAttribute('title')).toBe('domingo, 23h: 0 mensagens');
    expect(texto(tabela.querySelectorAll('tbody tr')[0].querySelectorAll('td')[9])).toBe('1');
    expect(texto(tabela.querySelectorAll('tbody tr')[6].querySelectorAll('td')[23])).toBe('0');
    // O nome do dia por extenso na tabela (a abreviação fica no desenho, escondida do leitor)
    const linha = tabela.querySelectorAll('tbody th[scope="row"]')[2];
    expect(texto(linha)).toBe('quarta');
    // Intensidade: opacidade cheia no maior valor; zero sem camada de cor; nada de cor literal
    const forte = celula(1, 14).querySelector<HTMLElement>('.mapa__intensidade')!;
    expect(Number(forte.style.opacity)).toBe(1);
    expect(celula(6, 23).querySelector('.mapa__intensidade')).toBeNull();
    expect(el.innerHTML).not.toMatch(/#[0-9a-f]{3,8}\b|rgb\(|hsl\(|--ink/i);
    const css = Array.from(document.querySelectorAll('style')).map((s) => s.textContent ?? '').join('\n');
    expect(css).toMatch(/\.mapa__intensidade[^{]*\{[^}]*background-color:\s*var\(--otz-color-chart-1\)/);
  });

  it('mapa todo zerado não divide por zero', () => {
    const f = TestBed.createComponent(MapaCalor);
    f.componentRef.setInput('mapa', Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)));
    f.componentRef.setInput('rotulo', 'x');
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).innerHTML).not.toMatch(/NaN|Infinity/);
  });

  // Spec 18: o desenho da série é aria-hidden (texto completo no title de cada dia) e os números vão
  // para o leitor de tela na tabela alternativa [data-serie-tabela].
  it('série: desenho escondido do leitor, cada dia com o texto completo no title e a tabela com os números', () => {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput('dias', [
      { dia: '2026-10-12', conversas: 5, respondidas_ia: 3, respondidas_colaborador: 1 },
      { dia: '2026-10-13', conversas: 1, respondidas_ia: 0, respondidas_colaborador: 0 },
      { dia: '2026-10-14', conversas: 0, respondidas_ia: 0, respondidas_colaborador: 0 },
    ]);
    f.componentRef.setInput('rotulo', 'Conversas atendidas por dia');
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const ol = el.querySelector('ol[data-serie]')!;
    expect(ol.closest('[aria-hidden="true"]')).not.toBeNull();
    const itens = Array.from(ol.querySelectorAll(':scope > li'));
    expect(itens.map((li) => li.getAttribute('title'))).toEqual([
      '12/10: 5 conversas, 3 pela IA, 1 pelo colaborador, 1 sem resposta',
      '13/10: 1 conversa, 0 pela IA, 0 pelo colaborador, 1 sem resposta',
      '14/10: 0 conversas, 0 pela IA, 0 pelo colaborador, 0 sem resposta',
    ]);
    const tabela = el.querySelector('table[data-serie-tabela]')!;
    expect(tabela.closest('[aria-hidden="true"]')).toBeNull();
    expect(texto(tabela.querySelector('caption'))).toBe('Conversas atendidas por dia');
    const celulas = (tr: Element) => Array.from(tr.querySelectorAll('th, td')).map((c) => texto(c));
    expect(Array.from(tabela.querySelectorAll('tbody tr')).map(celulas)).toEqual([
      ['12/10', '5', '3', '1', '1'],
      ['13/10', '1', '0', '0', '1'],
      ['14/10', '0', '0', '0', '0'],
    ]);
    // A legenda fica fora do desenho, visível ao leitor
    const legenda = el.querySelector('ul[aria-label="Legenda"]')!;
    expect(legenda.closest('[aria-hidden="true"]')).toBeNull();
    expect(Array.from(legenda.querySelectorAll('li')).map((li) => texto(li))).toEqual([
      'Pela IA',
      'Pelo colaborador',
      'Sem resposta',
    ]);
  });

  it('série com dados incoerentes (respondidas > conversas) não gera barra negativa', () => {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput('dias', [{ dia: '2026-10-12', conversas: 2, respondidas_ia: 5, respondidas_colaborador: 5 }]);
    f.componentRef.setInput('rotulo', 'x');
    f.detectChanges();
    const sr = (f.nativeElement as HTMLElement).querySelector('li')!.getAttribute('title');
    expect(sr).toBe('12/10: 2 conversas, 2 pela IA, 0 pelo colaborador, 0 sem resposta');
    const el = f.nativeElement as HTMLElement;
    expect(el.innerHTML).not.toMatch(/NaN/);
    for (const s of Array.from(el.querySelectorAll<HTMLElement>('[style]'))) {
      expect(s.style.flexGrow === '' || Number(s.style.flexGrow) >= 0, s.outerHTML).toBe(true);
    }
  });

  it('o "Sem resposta agora" recebe o foco quando o cartão manda para a lista', async () => {
    const h = await aberta();
    const secao = raiz(h).querySelector<HTMLElement>('#sem-resposta-agora')!;
    secao.scrollIntoView = vi.fn();
    raiz(h).querySelector<HTMLButtonElement>('[data-destaque="sem-resposta"] button')!.click();
    expect(document.activeElement).toBe(secao);
  });
});

// ==========================================================================================
describe('Spec 14 + 15: nenhum texto com o nome do fornecedor da conexão', () => {
  it('a tela inteira e as ajudas da visão geral não citam Evolution nem manager', async () => {
    const h = await aberta();
    expect(raiz(h).textContent ?? '').not.toMatch(/evolution|manager/i);
    expect(raiz(h).innerHTML).not.toMatch(/evolution|manager/i);
    const entradas = TEXTOS as unknown as Record<string, EntradaAjuda>;
    for (const [chave, e] of Object.entries(entradas)) {
      if (!chave.startsWith('indicadores.') && chave !== 'usuarios.funcao.atendimento_indicadores') continue;
      const partes: string[] = [];
      const x = e as Qualquer;
      for (const campo of ['rotulo', 'titulo']) if (x[campo]) partes.push(String(x[campo]));
      if (x.texto) partes.push(textoDe(x.texto));
      for (const fr of x.frases ?? []) partes.push(textoDe(fr));
      expect(partes.join(' '), chave).not.toMatch(/evolution|manager/i);
      expect(partes.join(' ').length, chave).toBeGreaterThan(0);
    }
  });
});
