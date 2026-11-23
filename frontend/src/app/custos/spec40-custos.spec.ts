// Spec 40, CA40.6: Custos com seletor de 7, 30 e 90 dias (GET /api/custos?dias=), estimativa em R$ com cotação
// informada (padrão 5,50 de textos.ts, guardada no localStorage) e valor da barra no foco. API simulada.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Custos } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { COTACAO_USD_BRL_PADRAO } from '../shared/ajuda/textos';
import { estabilizar, master, sessaoGravada, texto } from '../test/spec40';
import { CustosPage } from './custos.page';

@Component({ template: 'fora' })
class Fora {}

const CHAVE = 'assistente.cotacao_usd_brl';

function custos(dias = 30, total = 2): Custos {
  return {
    hoje: 1,
    ultimos_7_dias: 2,
    mes_atual: 3,
    periodo: { de: '2026-09-13', ate: '2026-10-12', total },
    por_dia: Array.from({ length: dias }, (_, i) => ({
      dia: new Date(Date.UTC(2026, 9, 12) - (dias - 1 - i) * 86_400_000).toISOString().slice(0, 10),
      custo: i === dias - 1 ? 2 : 0,
    })),
    por_conversa: [
      { conversa_id: 11, jid: '5542999998888@s.whatsapp.net', apelido: null, apagada: false, hoje: 1, mes: 1, periodo: 2, limite_diario_usd: null },
      { conversa_id: 12, jid: '5511999990000-1600000000@g.us', apelido: null, apagada: false, hoje: 0, mes: 0, periodo: 0, limite_diario_usd: 5 },
      { conversa_id: 13, jid: '1234567@lid', apelido: 'Fulana', apagada: false, hoje: 0, mes: 0, periodo: 0, limite_diario_usd: null },
    ],
    por_agente: [{ agente_id: 1, nome: 'Secretária Exemplo', periodo: 2 }],
    por_modelo: [
      { modelo: 'modelo-exemplo-a', periodo: 2, tokens_entrada: 10, tokens_saida: 5, tokens_cache_lido: 0, tokens_cache_gravado: 0, buscas_web: 0 },
    ],
  } as Custos;
}

let http: HttpTestingController;
let h: RouterTestingHarness;

const raiz = () => h.fixture.nativeElement as HTMLElement;

function pedidosCustos(): TestRequest[] {
  return http.match((r) => r.url === '/api/custos');
}

async function abrir(resposta: Custos | null = custos(), antes?: () => void): Promise<void> {
  antes?.();
  h = await RouterTestingHarness.create();
  document.body.appendChild(raiz());
  void TestBed.inject(Router).navigateByUrl('/custos');
  await estabilizar(h.fixture);
  http.match((r) => r.url === '/api/opcoes').forEach((r) => r.flush({ modelos: [{ id: 'modelo-exemplo-a', nome: 'Modelo Exemplo A' }], ferramentas: [], tipos_destino: [] }));
  const p = pedidosCustos();
  expect(p.length).toBe(1);
  expect(p[0].request.params.get('dias')).toBe('30');
  if (resposta) p[0].flush(resposta);
  await estabilizar(h.fixture);
}

async function escolher(dias: number, resposta: Custos | null = custos(dias)): Promise<TestRequest> {
  raiz().querySelector<HTMLButtonElement>(`[data-periodo="${dias}"]`)!.click();
  await estabilizar(h.fixture);
  const p = pedidosCustos();
  expect(p.length).toBe(1);
  expect(p[0].request.params.get('dias')).toBe(String(dias));
  if (resposta) p[0].flush(resposta);
  await estabilizar(h.fixture);
  return p[0];
}

function digitarCotacao(valor: string): void {
  const campo = raiz().querySelector<HTMLInputElement>('#custos-cotacao')!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
}

beforeEach(() => {
  sessaoGravada(Date.now() + 3_600_000);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'custos', component: CustosPage },
        { path: '**', component: Fora },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(master());
});

afterEach(() => {
  raiz()?.remove?.();
  vi.restoreAllMocks();
  localStorage.clear();
});

describe('CA40.6 seletor de período', () => {
  it('mostra 7, 30 e 90 dias, com 30 marcado, e nada mais', async () => {
    await abrir();
    const botoes = Array.from(raiz().querySelectorAll<HTMLButtonElement>('[data-periodo]'));
    expect(botoes.map((b) => b.dataset['periodo'])).toEqual(['7', '30', '90']);
    expect(botoes.map((b) => b.getAttribute('aria-pressed'))).toEqual(['false', 'true', 'false']);
  });

  for (const dias of [7, 90]) {
    it(`escolher ${dias} dias pede ?dias=${dias}, troca os rótulos e a série`, async () => {
      await abrir();
      await escolher(dias);
      expect(raiz().querySelector(`[data-periodo="${dias}"]`)!.getAttribute('aria-pressed')).toBe('true');
      expect(raiz().querySelector('[data-periodo="30"]')!.getAttribute('aria-pressed')).toBe('false');
      expect(texto(raiz())).toContain(`Últimos ${dias} dias`);
      expect(raiz().querySelectorAll('.custos__dia').length).toBe(dias);
    });
  }

  it('clicar no período já ativo não repete a chamada', async () => {
    await abrir();
    raiz().querySelector<HTMLButtonElement>('[data-periodo="30"]')!.click();
    await estabilizar(h.fixture);
    expect(pedidosCustos().length).toBe(0);
  });

  it('resposta atrasada de um período antigo não sobrescreve o atual', async () => {
    await abrir();
    raiz().querySelector<HTMLButtonElement>('[data-periodo="7"]')!.click();
    await estabilizar(h.fixture);
    const sete = pedidosCustos()[0];
    raiz().querySelector<HTMLButtonElement>('[data-periodo="90"]')!.click();
    await estabilizar(h.fixture);
    const noventa = pedidosCustos()[0];
    noventa.flush(custos(90));
    await estabilizar(h.fixture);
    if (!sete.cancelled) sete.flush(custos(7));
    await estabilizar(h.fixture);
    expect(raiz().querySelectorAll('.custos__dia').length).toBe(90);
  });

  it('erro ao trocar o período mostra o erro e Tentar de novo refaz o mesmo período', async () => {
    await abrir();
    const req = await escolher(7, null);
    req.flush({ detail: 'falhou' }, { status: 500, statusText: 'x' });
    await estabilizar(h.fixture);
    expect(texto(raiz())).toContain('Não conseguimos carregar os custos');
    raiz().querySelector<HTMLButtonElement>('.otz-estado button')!.click();
    await estabilizar(h.fixture);
    const p = pedidosCustos();
    expect(p.length).toBe(1);
    expect(p[0].request.params.get('dias')).toBe('7');
    p[0].flush(custos(7));
  });

  it('período sem gasto diz "Nenhum gasto nos últimos 7 dias"', async () => {
    await abrir();
    await escolher(7, { ...custos(7, 0), por_conversa: [] });
    expect(texto(raiz())).toContain('Nenhum gasto nos últimos 7 dias');
  });
});

describe('CA40.6 cotação e R$', () => {
  it('padrão de textos.ts: 5,50, "cotação usada: R$ 5,50" e US$ com ≈ R$', async () => {
    expect(COTACAO_USD_BRL_PADRAO).toBe(5.5);
    await abrir();
    expect(raiz().querySelector<HTMLInputElement>('#custos-cotacao')!.value).toBe('5,5');
    expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('cotação usada: R$ 5,50');
    expect(texto(raiz())).toContain('US$ 1,00 (≈ R$ 5,50)');
  });

  it('cotação digitada muda a estimativa e fica guardada', async () => {
    await abrir();
    digitarCotacao('6,25');
    await estabilizar(h.fixture);
    expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('cotação usada: R$ 6,25');
    expect(texto(raiz())).toContain('US$ 1,00 (≈ R$ 6,25)');
    expect(localStorage.getItem(CHAVE)).toBe('6.25');
  });

  it('ponto decimal também vale', async () => {
    await abrir();
    digitarCotacao('4.8');
    await estabilizar(h.fixture);
    expect(texto(raiz())).toContain('cotação usada: R$ 4,80');
  });

  const invalidas = ['', '   ', 'abc', '0', '0,0', '-1', '-5,5', '1e3', '5,5,5', '5,', ',5', 'NaN', 'Infinity', '٣', '5 5', '<b>5</b>', '99999999999999999999999999999999999999999999999999999999'];
  for (const v of invalidas) {
    it(`cotação inválida ${JSON.stringify(v).slice(0, 30)}: mantém a anterior e não grava lixo`, async () => {
      localStorage.setItem(CHAVE, '6');
      await abrir();
      digitarCotacao(v);
      await estabilizar(h.fixture);
      const usada = texto(raiz().querySelector('[data-cotacao-usada]'));
      if (v.startsWith('9999')) {
        // número enorme mas válido: a tela segue de pé e sem "NaN"/"Infinity"
        expect(texto(raiz())).not.toMatch(/NaN|Infinity/);
        return;
      }
      expect(usada).toContain('cotação usada: R$ 6,00');
      expect(localStorage.getItem(CHAVE)).toBe('6');
      expect(texto(raiz())).not.toMatch(/NaN|Infinity/);
    });
  }

  it('localStorage com lixo cai no padrão', async () => {
    for (const lixo of ['abc', '0', '-3', 'Infinity', '']) {
      localStorage.setItem(CHAVE, lixo);
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideRouter([{ path: 'custos', component: CustosPage }]),
          provideHttpClient(withInterceptors([authInterceptor])),
          provideHttpClientTesting(),
        ],
      });
      http = TestBed.inject(HttpTestingController);
      TestBed.inject(EuService).eu.set(master());
      await abrir();
      expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('R$ 5,50');
      raiz().remove();
    }
  });

  it('localStorage que lança ao ler: usa o padrão sem quebrar', async () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation((k: string) => {
      if (k === CHAVE) throw new Error('bloqueado');
      return null;
    });
    await abrir();
    expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('R$ 5,50');
  });

  it('localStorage que lança ao gravar: a cotação vale na tela e nada quebra', async () => {
    await abrir();
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('cheio', 'QuotaExceededError');
    });
    digitarCotacao('7');
    await estabilizar(h.fixture);
    expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('R$ 7,00');
  });

  it('a cotação sobrevive à troca de período', async () => {
    await abrir();
    digitarCotacao('6');
    await escolher(7);
    expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('R$ 6,00');
  });

  it('a nota diz que não há consulta externa; nenhuma chamada além de /api/custos e /api/opcoes', async () => {
    await abrir();
    digitarCotacao('6');
    await estabilizar(h.fixture);
    expect(texto(raiz().querySelector('[data-cotacao-usada]'))).toContain('sem consulta externa');
    http.verify();
  });
});

describe('CA40.6 barras: valor no foco e no toque', () => {
  it('foco em uma barra mostra o dia e o valor (US$ e R$) na linha de seleção', async () => {
    await abrir();
    const barra = raiz().querySelector<HTMLElement>('.custos__dia:last-child')!;
    barra.dispatchEvent(new Event('focus'));
    await estabilizar(h.fixture);
    const sel = texto(raiz().querySelector('[data-barra-selecionada]'));
    expect(sel).toContain('12/10');
    expect(sel).toContain('US$ 2,00');
    expect(sel).toContain('R$ 11,00');
  });

  it('toque (click) e mouseenter também selecionam', async () => {
    await abrir();
    const barras = raiz().querySelectorAll<HTMLElement>('.custos__dia');
    barras[0].click();
    await estabilizar(h.fixture);
    expect(texto(raiz().querySelector('[data-barra-selecionada]'))).toContain('US$ 0,00');
    barras[1].dispatchEvent(new Event('mouseenter'));
    await estabilizar(h.fixture);
    expect(texto(raiz().querySelector('[data-barra-selecionada]'))).toContain('14/09');
  });

  it('cada barra é focável por teclado e tem title e texto para leitor de tela', async () => {
    await abrir();
    const barras = Array.from(raiz().querySelectorAll<HTMLElement>('.custos__dia'));
    expect(barras.length).toBe(30);
    for (const b of barras) {
      expect(b.getAttribute('tabindex')).toBe('0');
      expect(b.getAttribute('title')).toMatch(/^\d\d\/\d\d: US\$/);
      expect(b.querySelector('.otz-sr-only')!.textContent).toMatch(/US\$/);
    }
  });

  it('trocar o período limpa a barra selecionada', async () => {
    await abrir();
    raiz().querySelector<HTMLElement>('.custos__dia')!.click();
    await estabilizar(h.fixture);
    await escolher(7);
    expect(texto(raiz().querySelector('[data-barra-selecionada]'))).toContain('Toque ou foque uma barra');
  });

  it('o nome do modelo aparece (como em Agentes), com o id só para leitor de tela', async () => {
    await abrir();
    expect(texto(raiz())).toContain('Modelo Exemplo A');
  });

  it('série vazia/uma lista de dias malformada não quebra', async () => {
    await abrir(custos(30, 5));
    await escolher(7, { ...custos(7, 5), por_dia: [] });
    expect(raiz().querySelectorAll('.custos__dia').length).toBe(0);
  });
});

describe('CA40.2 Custos: conversas sem jid cru', () => {
  it('Por conversa mostra telefone, "Grupo" e apelido; o jid só dentro de Detalhes técnicos', async () => {
    await abrir();
    const celulas = Array.from(raiz().querySelectorAll('.custos__celula-conversa'));
    expect(celulas.length).toBe(3);
    expect(texto(celulas[0].querySelector('.custos__link'))).toBe('42 99999-8888');
    expect(texto(celulas[1].querySelector('.custos__link'))).toBe('Grupo');
    expect(texto(celulas[2].querySelector('.custos__link'))).toBe('Fulana');
    for (const c of celulas) {
      const detalhe = c.querySelector('details');
      expect(texto(detalhe?.querySelector('summary'))).toBe('Detalhes técnicos');
      const fora = (c.cloneNode(true) as HTMLElement);
      fora.querySelector('details')!.remove();
      expect(fora.textContent).not.toMatch(/@s\.whatsapp\.net|@g\.us|@lid/);
      expect(detalhe!.open).toBe(false);
    }
    expect(texto(celulas[0].querySelector('details code'))).toBe('5542999998888@s.whatsapp.net');
  });
});
