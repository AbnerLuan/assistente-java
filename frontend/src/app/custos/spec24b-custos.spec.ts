// QA da spec 24b (painel), Custos, só o que mudou (CA24b.9): três otz-kpi, Por dia em barras com
// valores acessíveis, tabelas em otz-tabela-rolagem com os mesmos dados e formatos (US$ pt-BR) e os
// estados carregando, vazio e erro. Só dados sintéticos; HttpTestingController; nenhuma rede.
import { ApplicationRef, Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { Custos } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { CustosPage } from './custos.page';

@Component({ template: 'fora' })
class Fora {}

function dias(n: number): { dia: string; custo: number }[] {
  const fim = Date.UTC(2026, 9, 12);
  return Array.from({ length: n }, (_, i) => ({
    dia: new Date(fim - (n - 1 - i) * 86_400_000).toISOString().slice(0, 10),
    custo: 0,
  }));
}

function vazio(): Custos {
  return {
    hoje: 0,
    ultimos_7_dias: 0,
    mes_atual: 0,
    periodo: { de: '2026-09-13', ate: '2026-10-12', total: 0 },
    por_dia: dias(30),
    por_conversa: [],
    por_agente: [],
    por_modelo: [],
  };
}

function cheio(): Custos {
  const c = vazio();
  c.hoje = 0.0123;
  c.ultimos_7_dias = 1.5;
  c.mes_atual = 1234.5;
  c.periodo.total = 3;
  c.por_dia[28] = { dia: '2026-10-11', custo: 1 };
  c.por_dia[29] = { dia: '2026-10-12', custo: 2 };
  c.por_conversa = [
    { conversa_id: 11, jid: 'jid-sintetico-11', apelido: 'Família 🏠', apagada: false, hoje: 1, mes: 1, periodo: 1, limite_diario_usd: null },
    { conversa_id: null, jid: 'jid-sintetico-12', apelido: null, apagada: true, hoje: 0, mes: 0.5, periodo: 0.5, limite_diario_usd: null },
    { conversa_id: 13, jid: 'jid-sintetico-13', apelido: null, apagada: false, hoje: 0, mes: 0.5, periodo: 1.5, limite_diario_usd: 0.25 },
  ];
  c.por_agente = [
    { agente_id: 1, nome: 'Secretária Exemplo', periodo: 1 },
    { agente_id: 9, nome: null, periodo: 0.5 },
    { agente_id: null, nome: null, periodo: 0.5 },
  ];
  c.por_modelo = [
    { modelo: 'modelo-exemplo-a', periodo: 2, tokens_entrada: 1234567, tokens_saida: 10, tokens_cache_lido: 0, tokens_cache_gravado: 4321, buscas_web: 3 },
  ];
  return c;
}

let http: HttpTestingController;
let harness: RouterTestingHarness | undefined;

const texto = (el: Element | null | undefined): string =>
  (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
const raiz = (h: RouterTestingHarness): HTMLElement => h.fixture.nativeElement as HTMLElement;
const q = <T extends HTMLElement>(h: RouterTestingHarness, sel: string): T | null =>
  raiz(h).querySelector<T>(sel);

async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    h.detectChanges();
    app.tick();
    for (const r of http.match('/api/status')) r.flush({ perfil: 'PESSOAL' });
    await new Promise((r) => setTimeout(r, 0));
  }
  h.detectChanges();
}

async function abrir(): Promise<RouterTestingHarness> {
  const h = await RouterTestingHarness.create();
  harness = h;
  document.body.appendChild(h.fixture.nativeElement as HTMLElement);
  void TestBed.inject(Router).navigateByUrl('/custos');
  await bombear(h);
  return h;
}

const celulas = (tr: Element): string[] =>
  Array.from(tr.querySelectorAll('td')).map((td) => texto(td));

const pedido = () => http.expectOne((r) => r.url === '/api/custos' && r.params.get('dias') === '30');

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'custos', component: CustosPage },
        { path: 'conversas/:id', component: Fora },
        { path: 'conversas', component: Fora },
        { path: 'agentes/:id', component: Fora },
        { path: 'login', component: Fora },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  (harness?.fixture.nativeElement as HTMLElement | undefined)?.remove();
  harness = undefined;
  localStorage.clear();
});

describe('CA24b.9 Custos', () => {
  it('test_ca24b_9_tres_otz_kpi_com_rotulo_e_valor_em_usd_pt_br', async () => {
    const h = await abrir();
    pedido().flush(cheio());
    await bombear(h);
    const kpis = Array.from(raiz(h).querySelectorAll('.otz-kpi-faixa > .otz-kpi'));
    expect(kpis.length).toBe(3);
    const pares = kpis.map((k) => [texto(k.querySelector('dt.otz-kpi__rotulo')), texto(k.querySelector('dd.otz-kpi__valor'))]);
    expect(pares).toEqual([
      ['Hoje', 'US$ 0,0123 (≈ R$ 0,07)'],
      ['Últimos 7 dias', 'US$ 1,50 (≈ R$ 8,25)'],
      ['Este mês', 'US$ 1.234,50 (≈ R$ 6.789,75)'],
    ]);
    // O ícone de ajuda fica fora do dt (não entra no nome do total)
    for (const k of kpis) expect(k.querySelector('dt app-ajuda, dd app-ajuda')).toBeNull();
  });

  it('test_ca24b_9_por_dia_em_barras_com_valores_para_o_leitor_de_tela', async () => {
    const h = await abrir();
    pedido().flush(cheio());
    await bombear(h);
    const ol = q(h, 'ol.custos__barras')!;
    expect(ol.getAttribute('aria-label')).toBe('Gasto por dia nos últimos 30 dias');
    const dias = Array.from(ol.querySelectorAll('li'));
    expect(dias.length).toBe(30);
    const ultimo = dias[29];
    expect(texto(ultimo.querySelector('.otz-sr-only'))).toBe('12/10: US$ 2,00');
    expect(texto(dias[28].querySelector('.otz-sr-only'))).toBe('11/10: US$ 1,00');
    expect(texto(dias[0].querySelector('.otz-sr-only'))).toMatch(/^13\/09: US\$ 0,00(00)?$/);
    const barra = ultimo.querySelector<HTMLElement>('.custos__barra')!;
    expect(barra.getAttribute('aria-hidden')).toBe('true');
    expect(barra.style.height).toContain('100%');
    expect(dias[28].querySelector<HTMLElement>('.custos__barra')!.style.height).toContain('50%');
    expect(dias[0].querySelector('.custos__barra')!.classList).toContain('custos__barra--vazia');
    expect(Array.from(q(h, '.custos__eixo')!.children).map((e) => texto(e))).toEqual(['13/09', '12/10']);
    expect(texto(raiz(h))).toContain('Últimos 30 dias: US$ 3,00');
  });

  it('test_ca24b_9_tabelas_em_otz_tabela_rolagem_com_os_mesmos_dados', async () => {
    const h = await abrir();
    pedido().flush(cheio());
    await bombear(h);
    const tabelas = Array.from(raiz(h).querySelectorAll<HTMLTableElement>('table.otz-tabela'));
    expect(tabelas.length).toBe(3);
    for (const t of tabelas) expect(t.parentElement!.classList).toContain('otz-tabela-rolagem');
    const [conv, agentes, modelos] = tabelas;
    expect(Array.from(conv.querySelectorAll('thead th')).map((t) => texto(t))).toEqual([
      'Conversa',
      'Hoje',
      'Este mês',
      '30 dias',
      'Limite diário',
    ]);
    const lc = Array.from(conv.querySelectorAll('tbody tr'));
    expect(celulas(lc[0])).toEqual(['Família 🏠 Detalhes técnicosjid-sintetico-11', 'US$ 1,00', 'US$ 1,00', 'US$ 1,00', 'Sem limite']);
    expect(lc[0].querySelector('a')!.getAttribute('href')).toBe('/conversas/11');
    expect(texto(lc[1])).toContain('Conversa apagada');
    expect(lc[1].querySelector('a')).toBeNull();
    expect(texto(lc[2].querySelector('a'))).toBe('jid-sintetico-13');
    expect(lc[2].querySelector('a')!.getAttribute('href')).toBe('/conversas/13');
    expect(texto(lc[2].querySelector('code'))).toBe('jid-sintetico-13');
    expect(texto(lc[2].querySelectorAll('td')[4])).toBe('US$ 0,25');

    const la = Array.from(agentes.querySelectorAll('tbody tr')).map((tr) => celulas(tr));
    expect(la).toEqual([
      ['Secretária Exemplo', 'US$ 1,00'],
      ['Agente apagado', 'US$ 0,50'],
      ['Sem agente', 'US$ 0,50'],
    ]);
    expect(agentes.querySelector('a')!.getAttribute('href')).toBe('/agentes/1');

    expect(celulas(modelos.querySelector('tbody tr')!)).toEqual([
      'modelo-exemplo-a',
      'US$ 2,00',
      '1.234.567',
      '10',
      '0',
      '4.321',
      '3',
    ]);
  });

  it('test_ca24b_9_carregando_vazio_e_erro_com_tentar_de_novo', async () => {
    const h = await abrir();
    // Carregando: os três rótulos com esqueleto, ocupado
    expect(q(h, '[aria-busy="true"]')).not.toBeNull();
    expect(texto(raiz(h))).toContain('Carregando custos');
    expect(raiz(h).querySelectorAll('.otz-kpi .otz-esqueleto').length).toBe(3);
    pedido().flush({ detail: 'Falha sintética.' }, { status: 500, statusText: 'x' });
    await bombear(h);
    const alerta = q(h, '[role="alert"]')!;
    expect(texto(alerta)).toContain('Não conseguimos carregar os custos');
    expect(texto(alerta)).toContain('Falha sintética.');
    const tentar = Array.from(alerta.querySelectorAll('button')).find((b) => texto(b) === 'Tentar de novo')!;
    tentar.focus();
    tentar.click();
    await bombear(h);
    pedido().flush(vazio());
    await bombear(h);
    expect(document.activeElement?.id).toBe('titulo-custos');
    expect(texto(raiz(h))).toContain('Nenhum gasto nos últimos 30 dias');
    expect(raiz(h).querySelectorAll('.otz-kpi-faixa > .otz-kpi').length).toBe(3);
    expect(raiz(h).querySelector('table')).toBeNull();
    expect(raiz(h).querySelector('ol.custos__barras')).toBeNull();
  });
});
