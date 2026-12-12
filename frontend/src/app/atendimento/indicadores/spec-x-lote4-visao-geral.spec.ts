// Spec X, lote 4 (X14 e X15): a Visão geral da equipe. CAX14.1 (gráfico por dia), CAX14.2 (mediana com a amostra), CAX14.3 (dois "sem resposta"), CAX14.5 a CAX14.9
// e CAX15.1 (sem "colaborador"). API simulada (HttpTestingController).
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

describe('Spec X lote 4: CAX14.1 o gráfico conta as conversas de cada dia', () => {
  it('título, nota e coluna dizem que a soma dos dias passa do cartão', async () => {
    // O cartão conta 4 conversas; as barras, 3 dias x 5 conversas: o gráfico tem de dizer que é outra conta
    const el = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600)));
    expect(texto(el.querySelector('[data-destaque="conversas"] .otz-kpi__valor'))).toBe('4');
    expect(texto(el.querySelector('#titulo-serie'))).toBe('Conversas com mensagem por dia');
    expect(texto(el.querySelector('[data-nota-serie]'))).toContain('aparece em cada dia');
    expect(texto(el.querySelector('[data-nota-serie]'))).toContain('a soma dos dias passa do total');
    const cabecalhos = Array.from(el.querySelectorAll('[data-serie-tabela] thead th')).map((th) => texto(th));
    expect(cabecalhos).toEqual(['Dia', 'Conversas no dia', 'Pela IA', 'Pela equipe', 'Sem resposta']);
    expect(el.textContent).not.toContain('Conversas atendidas por dia');
  });
});

describe('Spec X lote 4: CAX14.2 a mediana mostra de quantas respostas vem', () => {
  it('"de 31 respostas" no cartão', async () => {
    const el = await abrir(dados(totais(4, 0.25, 300, 600), totais(2, 0.2, 224, 600)));
    const amostras = el.querySelector('[data-destaque="primeira-resposta"] [data-amostras]')!;
    expect(texto(amostras)).toBe('de 31 respostas');
    expect(amostras.getAttribute('title')).toContain('Ela se mexe ao longo do dia');
    // visível também no toque e a 390 px, onde o title não aparece
    expect(texto(el.querySelector('[data-destaque="primeira-resposta"] [data-explicacao-mediana]'))).toBe('Só as respostas já dadas até agora: o número muda ao longo do dia.');
  });

  it('D2: sem as amostras na resposta da API, nunca "NaN" nem "undefined"', async () => {
    const d = dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600));
    delete (d.tempos.primeira_resposta as Qualquer).amostras;
    const el = await abrir(d);
    expect(el.textContent).not.toMatch(/NaN|undefined/);
    expect(texto(el.querySelector('[data-destaque="primeira-resposta"] [data-amostras]'))).toBe('de — respostas');
  });

  it('com uma resposta só, o singular', async () => {
    const um = totais(4, 0.25, 300, 600);
    um.tempos.primeira_resposta = t(300, 1);
    const el = await abrir(dados(um, totais(2, 0.2, 224, 600)));
    expect(texto(el.querySelector('[data-destaque="primeira-resposta"] [data-amostras]'))).toBe('de 1 resposta');
  });

  it('sem resposta no período, o cartão não mostra amostra', async () => {
    const el = await abrir(dados(totais(4, 0.25, null, 600), totais(2, 0.2, 224, 600)));
    expect(el.querySelector('[data-destaque="primeira-resposta"] [data-amostras]')).toBeNull();
  });

});

describe('Spec X lote 4: CAX14.3 dois "sem resposta", dois nomes', () => {
  it('a coluna da tabela diz "no período" e explica; o cartão segue ao vivo', async () => {
    const el = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600)), semResposta(13));
    expect(texto(el.querySelector('[data-destaque="sem-resposta"] .otz-kpi__valor'))).toBe('13');
    expect(texto(el.querySelector('[data-destaque="sem-resposta"]'))).toContain('Conversas ao vivo, fora do período escolhido');
    const cabecalho = Array.from(el.querySelectorAll('[data-por-colaborador] thead th button')).find((b) => texto(b).startsWith('Sem resposta'))!;
    expect(texto(cabecalho)).toBe('Sem resposta no período');
    expect(cabecalho.getAttribute('title')).toContain('conversas, ao vivo');
    expect(texto(el.querySelector('[data-por-colaborador] tbody tr td:last-child'))).toBe('6');
  });
});

describe('Spec X lote 4: CAX14.5 e CAX14.7 comparação e cor no cartão', () => {
  it('resposta mais lenta: "+34%" em alerta; igual: "Igual aos 7 dias anteriores" sem seta', async () => {
    const lenta = await abrir(dados(totais(4, 0.25, 300, 600), totais(2, 0.2, 224, 600)));
    const seta = lenta.querySelector('[data-destaque="primeira-resposta"] .otz-kpi__tendencia')!;
    expect(texto(lenta.querySelector('[data-destaque="primeira-resposta"]'))).toContain('+34% que os 7 dias anteriores');
    expect(seta.getAttribute('data-qualidade')).toBe('ruim');
    expect(seta.classList.contains('otz-kpi__tendencia--baixa')).toBe(true);
  });

  it('igual aos 7 dias anteriores', async () => {
    const el = await abrir(dados(totais(4, 0.25, 180, 600), totais(2, 0.2, 180, 600)));
    expect(texto(el.querySelector('[data-destaque="primeira-resposta"]'))).toContain('Igual aos 7 dias anteriores');
    expect(el.textContent).not.toContain('Igual a os');
    expect(el.querySelector('[data-destaque="primeira-resposta"] .otz-kpi__tendencia')).toBeNull();
  });

  it('resposta mais rápida: bom (verde); menos conversas: sem cor', async () => {
    const el = await abrir(dados(totais(1, 0.25, 120, 600), totais(2, 0.2, 224, 600)));
    expect(el.querySelector('[data-destaque="primeira-resposta"] .otz-kpi__tendencia')!.getAttribute('data-qualidade')).toBe('boa');
    const conversas = el.querySelector('[data-destaque="conversas"] .otz-kpi__tendencia')!;
    expect(texto(conversas)).toBe('Menor');
    expect(conversas.hasAttribute('data-qualidade') && conversas.getAttribute('data-qualidade') !== '').toBe(false);
    expect(conversas.classList.contains('otz-kpi__tendencia--baixa')).toBe(false);
  });

  it('espera acima de 48 h aparece em dias', async () => {
    const el = await abrir(dados(totais(4, 0.25, 90, 311 * 3600 + 51 * 60), totais(2, 0.2, 90, 600)));
    expect(texto(el.querySelector('[data-destaque="espera"] .otz-kpi__valor'))).toBe('12 dias');
  });
});

describe('Spec X lote 4: CAX14.9 e CAX15.1 vocabulário da Visão geral', () => {
  it('a coluna é "A IA responde agora?" e os cartões da saúde dizem o que medem', async () => {
    const el = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600)));
    expect(Array.from(el.querySelectorAll('[data-saude-numeros] thead th')).map((th) => texto(th))).toContain('A IA responde agora?');
    const rotulos = Array.from(el.querySelectorAll('.otz-kpi__rotulo')).map((r) => texto(r));
    expect(rotulos).toContain('Pedidos à IA com falha');
    expect(rotulos).toContain('Tempo da IA para responder');
    expect(el.textContent).not.toContain('sistema da empresa');
    expect(el.textContent).not.toContain('Quem responde agora');
  });

  it('nenhuma palavra "colaborador" na tela (títulos, legenda, tabelas, linha de motivos, estado vazio)', async () => {
    const el = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600)));
    expect(el.textContent ?? '').not.toMatch(/colaborador/i);
    expect(el.innerHTML).not.toMatch(/\btitle="[^"]*colaborador/i);
    expect(texto(el.querySelector('#titulo-colaborador'))).toBe('Por número');
    expect(texto(el.querySelector('[data-por-colaborador] thead th'))).toBe('Número');
  });

  it('sem transferências, o texto vazio diz "a equipe"', async () => {
    const d = dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600));
    d.transferencias = { total: 0, por_motivo: [], sem_resposta: 0, com_realerta: 0 };
    const el = await abrir(d);
    expect(el.textContent).toContain('Nenhuma conversa passou para a equipe neste período.');
  });
});

describe('Spec X lote 4: CAX14.3 o cartão "Sem resposta agora" diz que conta conversas', () => {
  it('D4: o texto do cartão (não só o title da coluna) diz "conversas"', async () => {
    const el = await abrir(dados(totais(4, 0.25, 90, 600), totais(2, 0.2, 90, 600)), semResposta(13));
    expect(texto(el.querySelector('[data-destaque="sem-resposta"]'))).toMatch(/conversas/i);
  });
});

describe('Spec X lote 4: CAX14.8 o gráfico', () => {
  function serie(n: number) {
    const f = TestBed.createComponent(SerieDiaria);
    f.componentRef.setInput(
      'dias',
      Array.from({ length: n }, (_, i) => ({ dia: `2026-10-${String(11 + i).padStart(2, '0')}`, conversas: 2, respondidas_ia: 1, respondidas_colaborador: 1 })),
    );
    f.componentRef.setInput('rotulo', 'x');
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('um rótulo por dia até 10 dias: "dd/mm"', () => {
    const el = serie(7);
    expect(Array.from(el.querySelectorAll('[data-eixo] li')).map((l) => texto(l))).toEqual(['11/10', '12/10', '13/10', '14/10', '15/10', '16/10', '17/10']);
  });

  it('de 11 a 14 dias só o dia do mês, para caber em 390 px', () => {
    const el = serie(12);
    const rotulos = Array.from(el.querySelectorAll('[data-eixo] li')).map((l) => texto(l));
    expect(rotulos.length).toBe(12);
    expect(rotulos.slice(0, 3)).toEqual(['11', '12', '13']);
  });

  describe('o eixo conforme a largura medida', () => {
    const original = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'clientWidth');
    const observadorOriginal = (globalThis as Qualquer).ResizeObserver;
    afterEach(() => {
      if (original) Object.defineProperty(HTMLElement.prototype, 'clientWidth', original);
      (globalThis as Qualquer).ResizeObserver = observadorOriginal;
    });

    function serieComLargura(n: number, largura: number) {
      Object.defineProperty(HTMLElement.prototype, 'clientWidth', { configurable: true, get: () => largura });
      (globalThis as Qualquer).ResizeObserver = class {
        constructor(private readonly aoMedir: () => void) {}
        observe(): void {
          this.aoMedir();
        }
        disconnect(): void {}
      };
      const f = TestBed.createComponent(SerieDiaria);
      f.componentRef.setInput(
        'dias',
        Array.from({ length: n }, (_, i) => ({ dia: `2026-10-${String(11 + i).padStart(2, '0')}`, conversas: 2, respondidas_ia: 1, respondidas_colaborador: 1 })),
      );
      f.componentRef.setInput('rotulo', 'x');
      f.detectChanges();
      TestBed.inject(ApplicationRef).tick();
      f.detectChanges();
      return f.nativeElement as HTMLElement;
    }

    it('D12: 10 dias em 330 px (390 px de tela) usam só "dd"; em 800 px, "dd/mm"', () => {
      const estreito = serieComLargura(10, 330);
      expect(Array.from(estreito.querySelectorAll('[data-eixo] li')).map((l) => texto(l))).toEqual(['11', '12', '13', '14', '15', '16', '17', '18', '19', '20']);
      const largo = serieComLargura(10, 800);
      expect(texto(largo.querySelector('[data-eixo] li'))).toBe('11/10');
    });

    it('7 dias em 330 px cabem com "dd/mm"', () => {
      expect(texto(serieComLargura(7, 330).querySelector('[data-eixo] li'))).toBe('11/10');
    });
  });

  it('acima de 14 dias, o primeiro e o último', () => {
    const el = serie(20);
    expect(Array.from(el.querySelectorAll('[data-eixo] span')).map((l) => texto(l))).toEqual(['11/10', '30/10']);
    expect(el.querySelectorAll('[data-eixo] li').length).toBe(0);
  });

  it('a legenda e a tabela dizem "Pela equipe"; nada de "colaborador"', () => {
    const el = serie(3);
    expect(Array.from(el.querySelectorAll('.serie__legenda li')).map((l) => texto(l))).toEqual(['Pela IA', 'Pela equipe', 'Sem resposta']);
    expect(el.textContent ?? '').not.toMatch(/colaborador/i);
    expect(el.querySelector('li[title]')!.getAttribute('title')).toContain('pela equipe');
  });
});
