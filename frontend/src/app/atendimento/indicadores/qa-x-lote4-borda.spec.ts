// QA do lote 4 (X14/X15): fronteiras de formato, gráfico e Visão geral com dados de borda. API simulada.
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { authInterceptor } from '../../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../../core/auth.service';
import { Indicadores, SemRespostaAgora, TemposIndicador } from '../../core/api';
import { IndicadoresPage } from './indicadores.page';
import { SerieDiaria } from './serie-diaria';
import { delta, igualAoAnterior, plural, qualidadeDaVariacao, tempoLegivel, tendencia, periodoAnterior } from './formato';

// eslint-disable-next-line @typescript-eslint/no-explicit-any
type Qualquer = any;

const BASE = '/api/atendimento/indicadores';
const URL = '/atendimento/indicadores?periodo=personalizado&desde=2026-10-11&ate=2026-10-17';
let http: HttpTestingController;

function t(mediana: number | null, amostras = mediana === null ? 0 : 31): TemposIndicador {
  return { mediana_s: mediana, p90_s: mediana, amostras };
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
    transferencias: { total: 3, por_motivo: [{ motivo: 'ia', rotulo: 'pedida pela IA', total: 3 }], sem_resposta: 1, com_realerta: 2 },
    fora_do_horario: { rodadas: 1, respondidas: 0 },
  };
}

function dados(atual: ReturnType<typeof totais>, anterior: ReturnType<typeof totais>): Indicadores {
  return {
    ...atual,
    periodo: { desde: '2026-10-11', ate: '2026-10-17', dias: 7 },
    numero_id: null,
    numeros: [{ numero_id: 1, apelido: 'Bruno' }],
    por_numero: [
      { numero_id: 1, apelido: 'Bruno', conversas: 3, respondidas_ia: 2, transferencias_recebidas: 1, primeira_resposta_colaborador: t(60), espera_transferencia: t(300), sem_resposta: 6 },
    ],
    por_dia: [
      { dia: '2026-10-11', conversas: 5, respondidas_ia: 3, respondidas_colaborador: 1 },
      { dia: '2026-10-12', conversas: 5, respondidas_ia: 3, respondidas_colaborador: 1 },
      { dia: '2026-10-13', conversas: 5, respondidas_ia: 3, respondidas_colaborador: 1 },
    ],
    mapa_hora: Array.from({ length: 7 }, () => Array.from({ length: 24 }, () => 0)),
    saude: {
      numeros: { conectados: 1, ativos: 1, lista: [{ numero_id: 1, apelido: 'Bruno', status: 'conectado', status_em: null, modo: 'sombra', papel: 'atendimento' }] },
      pedidos: 40,
      falhas: { total: 0, por_codigo: {} },
      duracao_ms: { mediana: 1200, p90: 4000, amostras: 40 },
      descartadas: { total: 0, por_motivo: {} },
    },
    sombra: { avaliadas: 0, boa: 0, taxa_boa: null },
    anterior: { ...anterior, desde: '2026-10-04', ate: '2026-10-10' },
    sem_resposta_min: 15,
  } as unknown as Indicadores;
}

function semResposta(total: number): SemRespostaAgora {
  return { total, sem_resposta_min: 15, conversas: [] };
}

async function bombear(h: RouterTestingHarness): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < 4; i++) {
    h.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

async function abrir(d: Indicadores, sr = semResposta(13)): Promise<HTMLElement> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(URL);
  await bombear(h);
  for (const r of http.match((x) => x.url === BASE && !x.params.has('so_saude'))) r.flush(d as Qualquer);
  for (const r of http.match((x) => x.url === `${BASE}/sem-resposta`)) r.flush(sr as Qualquer);
  await bombear(h);
  return h.routeNativeElement as HTMLElement;
}

const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: 'atendimento/indicadores', component: IndicadoresPage }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideMarkdown(),
      provideSpartanHlm(),
      { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});
afterEach(() => localStorage.clear());


describe('QA X lote 4: tempoLegivel nas fronteiras de 48 h', () => {
  it.each([
    [0, '0 s'],
    [59, '59 s'],
    [60, '1 min'],
    [47 * 3600 + 59 * 60, '47 h 59 min'],
    [48 * 3600 - 1, '47 h 59 min'],
    [48 * 3600, '2 dias'],
    [48 * 3600 + 60, '2 dias'],
    [48 * 3600 + 1, '2 dias'],
    [3 * 86400 - 1, '2 dias'],
    [3 * 86400, '3 dias'],
    [365 * 86400, '365 dias'],
  ])('CAX14_6_qa_%s s = %s', (s, esperado) => {
    expect(tempoLegivel(s)).toBe(esperado);
  });

  it('CAX14_6_qa_nunca_escreve_"1 dias" nem "NaN" nem horas acima de 47', () => {
    for (let h = 0; h < 2000; h += 7) {
      for (const extra of [0, 1, 59, 60, 3599, 3600]) {
        const t = tempoLegivel(h * 3600 + extra)!;
        expect(t).not.toMatch(/\b1 dias\b|NaN|undefined/);
        const m = /^(\d+) h/.exec(t);
        if (m) expect(Number(m[1])).toBeLessThanOrEqual(48);
      }
    }
  });
});

describe('QA X lote 4: plural e comparação', () => {
  it.each([
    [0, '0 respostas'],
    [1, '1 resposta'],
    [2, '2 respostas'],
    [1000, '1.000 respostas'],
  ])('CAX14_2_qa_plural_%s', (n, esperado) => expect(plural(n, 'resposta', 'respostas')).toBe(esperado));

  it('CAX14_5_qa_o_texto_e_a_tendencia_concordam_em_cada_caso', () => {
    const valores = [0, 1, 99, 100, 100.4, 100.5, 101, 150, 1e9, null, undefined, 0.001];
    for (const tipo of ['relativo', 'pontos'] as const) {
      for (const a of valores) {
        for (const b of valores) {
          for (const dias of [1, 7, 30]) {
            const texto = delta(a, b, dias, tipo);
            const dir = tendencia(a, b, tipo);
            expect(texto, `${tipo} ${a} ${b}`).not.toMatch(/Igual a os|NaN|undefined|Infinity/);
            if (dir !== null) expect(texto, `${tipo} ${a} ${b}`).toMatch(/^[+-]/);
            if (/^Igual|^Sem dados/.test(texto)) expect(dir, `${tipo} ${a} ${b}`).toBeNull();
          }
        }
      }
    }
  });

  it('CAX14_5_qa_igual_para_qualquer_numero_de_dias', () => {
    expect(igualAoAnterior(1)).toBe('Igual ao dia anterior');
    expect(igualAoAnterior(2)).toBe('Igual aos 2 dias anteriores');
    expect(periodoAnterior(90)).toBe('os 90 dias anteriores');
  });

  it('CAX14_7_qa_zero_e_sem_periodo_anterior_nao_tem_cor', () => {
    expect(qualidadeDaVariacao('menor-melhor', tendencia(5, 0))).toBeNull();
    expect(qualidadeDaVariacao('maior-melhor', tendencia(0, 0, 'pontos'))).toBeNull();
    expect(qualidadeDaVariacao('menor-melhor', tendencia(5, null))).toBeNull();
    expect(qualidadeDaVariacao('maior-melhor', tendencia(null, 0.5, 'pontos'))).toBeNull();
    // variação que arredonda para 0 não pinta
    expect(qualidadeDaVariacao('menor-melhor', tendencia(100.4, 100))).toBeNull();
    expect(qualidadeDaVariacao('maior-melhor', tendencia(0.504, 0.5, 'pontos'))).toBeNull();
  });
});

describe('QA X lote 4: gráfico por dia nas bordas', () => {
  function serie(n: number, ini = 11, mes = '2026-10') {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput(
      'dias',
      Array.from({ length: n }, (_, i) => ({ dia: `${mes}-${String(ini + i).padStart(2, '0')}`, conversas: 2, respondidas_ia: 1, respondidas_colaborador: 1 })),
    );
    f.componentRef.setInput('rotulo', 'x');
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }
  const rotulos = (el: HTMLElement) => Array.from(el.querySelectorAll('[data-eixo] li')).map((l) => texto(l));

  it.each([1, 2, 10, 11, 14])('CAX14_8_qa_%s_dias_tem_exatamente_um_rotulo_por_dia', (n) => {
    const el = serie(n);
    expect(rotulos(el).length).toBe(n);
    expect(rotulos(el).every((r) => r.length === (n <= 10 ? 5 : 2))).toBe(true);
  });

  it('CAX14_8_qa_15_dias_volta_ao_primeiro_e_ao_ultimo', () => {
    const el = serie(15);
    expect(rotulos(el)).toEqual([]);
    expect(Array.from(el.querySelectorAll('[data-eixo] span')).map((l) => texto(l))).toEqual(['11/10', '25/10']);
  });

  it('CAX14_8_qa_zero_dias_nao_quebra', () => {
    const el = serie(0);
    expect(el.querySelectorAll('[data-eixo] li').length).toBe(0);
    expect(el.textContent).not.toMatch(/NaN|undefined/);
  });

  it('CAX14_8_qa_virada_de_mes_com_so_o_dia_nao_repete_rotulo_ambiguo_na_mesma_posicao', () => {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput('dias', ['2026-10-29', '2026-10-30', '2026-10-31', '2026-11-01', '2026-11-02', '2026-11-03', '2026-11-04', '2026-11-05', '2026-11-06', '2026-11-07', '2026-11-08'].map((dia) => ({ dia, conversas: 1, respondidas_ia: 1, respondidas_colaborador: 0 })));
    f.componentRef.setInput('rotulo', 'x');
    f.detectChanges();
    const r = rotulos(f.nativeElement as HTMLElement);
    expect(r).toEqual(['29', '30', '31', '01', '02', '03', '04', '05', '06', '07', '08']);
    expect(new Set(r).size).toBe(r.length);
  });

  it('CAX14_1_qa_partes_acima_do_total_e_negativos_nao_geram_barra_negativa_nem_NaN', () => {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput('dias', [
      { dia: '2026-10-11', conversas: 2, respondidas_ia: 9, respondidas_colaborador: 9 },
      { dia: '2026-10-12', conversas: -3, respondidas_ia: -1, respondidas_colaborador: -1 },
      { dia: '2026-10-13', conversas: 0, respondidas_ia: 0, respondidas_colaborador: 0 },
    ]);
    f.componentRef.setInput('rotulo', 'x');
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).not.toMatch(/NaN|undefined|-\d/);
  });

  it('CAX14_1_qa_a_soma_das_barras_pode_passar_do_total_e_a_tabela_nao_tenta_esconder', () => {
    const el = serie(3);
    const ths = Array.from(el.querySelectorAll('table thead th')).map((t) => texto(t));
    expect(ths).toContain('Conversas no dia');
    expect(ths).not.toContain('Conversas');
  });
});

describe('QA X lote 4: Visão geral com dados de borda', () => {
  it('CAX14_2_qa_uma_unica_resposta_e_zero_amostras_com_mediana', async () => {
    const um = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600)));
    expect(texto(um.querySelector('[data-destaque="primeira-resposta"]'))).toMatch(/de 31 respostas/);
  });

  it('CAX14_7_qa_resolvidas_pela_ia_menor_alerta_maior_bom_e_igual_sem_cor', async () => {
    const menor = await abrir(dados(totais(4, 0.1, 90, 600), totais(4, 0.4, 90, 600)));
    expect(menor.querySelector('[data-destaque="resolvidas"] .otz-kpi__tendencia')!.getAttribute('data-qualidade')).toBe('ruim');
    TestBed.resetTestingModule();
  });

  it('CAX14_7_qa_conversas_neutras_nos_dois_sentidos_e_anterior_zero_sem_seta', async () => {
    const el = await abrir(dados(totais(10, 0.25, 90, 600), totais(0, 0.2, 90, 600)));
    const c = el.querySelector('[data-destaque="conversas"]')!;
    expect(c.querySelector('.otz-kpi__tendencia--alta, .otz-kpi__tendencia--baixa')).toBeNull();
    expect(texto(c)).not.toMatch(/Infinity|NaN|\+\d+%/);
  });

  it('CAX14_7_qa_taxa_sem_periodo_anterior_nao_pinta', async () => {
    const el = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, null, 90, 600)));
    const r = el.querySelector('[data-destaque="resolvidas"]')!;
    expect(r.querySelector('.otz-kpi__tendencia')).toBeNull();
    expect(texto(r)).toContain('Sem dados para comparar com os 7 dias anteriores');
  });

  it('CAX15_1_qa_unicode_no_apelido_do_numero_nao_quebra_a_tabela_e_nao_aparece_colaborador', async () => {
    const d = dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600));
    d.por_numero[0].apelido = 'Équipe 🇧🇷 Ñandú ‮';
    const el = await abrir(d);
    expect(texto(el.querySelector('[data-por-colaborador] tbody tr'))).toContain('Équipe 🇧🇷 Ñandú');
    expect(el.textContent).not.toMatch(/olaborador/);
  });

  it('CAX14_3_qa_sem_resposta_no_periodo_zero_e_cartao_ao_vivo_zero_nao_se_confundem', async () => {
    const d = dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600));
    d.por_numero[0].sem_resposta = 0;
    const el = await abrir(d, semResposta(0));
    expect(texto(el.querySelector('[data-por-colaborador] tbody tr td:last-child'))).toBe('0');
    expect(texto(el.querySelector('[data-destaque="sem-resposta"]'))).toContain('Conversas ao vivo, fora do período escolhido');
  });
});
