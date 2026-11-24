// QA: formatação de moeda, campo em US$ e página de Custos (vazio, erro, 401, conversa apagada,
// agente apagado, HTML como texto, jid com @ e hífen no link).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { Custos } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { formatarInteiro, formatarUsd, lerUsd, usdParaCampo } from '../shared/moeda';
import { CustosPage } from './custos.page';

@Component({ template: 'fora' })
class Fora {}

const GRUPO = '5511999990000-1600000000@g.us';

function dias(n: number, valor = 0): { dia: string; custo: number }[] {
  // Termina em 2026-10-12, em ordem
  const fim = Date.UTC(2026, 9, 12);
  return Array.from({ length: n }, (_, i) => ({
    dia: new Date(fim - (n - 1 - i) * 86_400_000).toISOString().slice(0, 10),
    custo: valor,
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
  c.periodo.total = 2;
  c.por_dia = dias(30);
  c.por_dia[29] = { dia: '2026-10-12', custo: 2 };
  c.por_conversa = [
    { conversa_id: 11, jid: GRUPO, apelido: '<img src=x onerror=alert(1)> Família 🏠', apagada: false, hoje: 1, mes: 1, periodo: 1, limite_diario_usd: null },
    { conversa_id: null, jid: '5521977770000@s.whatsapp.net', apelido: null, apagada: true, hoje: 0, mes: 0.5, periodo: 0.5, limite_diario_usd: null },
    { conversa_id: 13, jid: '5531966660000@s.whatsapp.net', apelido: null, apagada: false, hoje: 0, mes: 0.5, periodo: 0.5, limite_diario_usd: 0 },
  ];
  c.por_agente = [
    { agente_id: 1, nome: 'Assistente', periodo: 1 },
    { agente_id: 9, nome: null, periodo: 0.5 },
    { agente_id: null, nome: null, periodo: 0.5 },
  ];
  c.por_modelo = [
    { modelo: 'claude-sonnet-5', periodo: 2, tokens_entrada: 1234567, tokens_saida: 10, tokens_cache_lido: 0, tokens_cache_gravado: 0, buscas_web: 3 },
  ];
  return c;
}

function texto(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

describe('QA: moeda', () => {
  it('formatarUsd: 2 casas a partir de 1, até 4 abaixo, milhar com ponto', () => {
    expect(formatarUsd(0.0123)).toBe('US$ 0,0123');
    expect(formatarUsd(0.5)).toBe('US$ 0,50');
    expect(formatarUsd(1)).toBe('US$ 1,00');
    expect(formatarUsd(12.5)).toBe('US$ 12,50');
    expect(formatarUsd(1234.5)).toBe('US$ 1.234,50');
    expect(formatarUsd(1.005)).toMatch(/^US\$ 1,0[01]$/);
    expect(formatarUsd(0)).toMatch(/^US\$ 0,00(00)?$/);
  });

  it('formatarUsd: logo abaixo de 1 não vira "1,0000"', () => {
    expect(formatarUsd(0.99999)).not.toBe('US$ 1,0000');
  });

  it('formatarUsd: inválidos viram traço', () => {
    for (const v of [null, undefined, NaN, Infinity, -Infinity]) expect(formatarUsd(v)).toBe('—');
    expect(formatarUsd('1' as unknown as number)).toBe('—');
  });

  it('formatarInteiro', () => {
    expect(formatarInteiro(1234567)).toBe('1.234.567');
    expect(formatarInteiro(0)).toBe('0');
    expect(formatarInteiro(null)).toBe('—');
    expect(formatarInteiro(NaN)).toBe('—');
  });

  it('lerUsd aceita vírgula ou ponto, com espaços nas pontas', () => {
    expect(lerUsd(' 0,50 ')).toBe(0.5);
    expect(lerUsd('1.5')).toBe(1.5);
    expect(lerUsd('2')).toBe(2);
    expect(lerUsd('0')).toBe(0);
    expect(lerUsd('00,5')).toBe(0.5);
  });

  it('lerUsd recusa o que não é número >= 0 simples', () => {
    for (const ruim of ['', '   ', 'abc', '-1', '-0', '+1', '1,2,3', '1.000,50', '1e3', ',5', '5,', 'NaN',
      'Infinity', '０,５', '١٢', '1 000', '0x10', '1_000']) {
      expect(lerUsd(ruim), ruim).toBeNull();
    }
  });

  it('usdParaCampo escreve como o usuário digitaria', () => {
    expect(usdParaCampo(0.5)).toBe('0,5');
    expect(usdParaCampo(2)).toBe('2');
    expect(usdParaCampo(1234.5)).toBe('1234,5');
    expect(usdParaCampo(0)).toBe('0');
    expect(usdParaCampo(null)).toBe('');
    expect(usdParaCampo(undefined)).toBe('');
    expect(usdParaCampo(NaN)).toBe('');
  });

  it('ida e volta campo -> número preserva o valor gravado', () => {
    for (const v of [0, 0.5, 2, 1234.5, 0.123456, 0.0001, 0.1234567, 1e-7, 123456789.123]) {
      expect(lerUsd(usdParaCampo(v)), String(v)).toBe(v);
    }
  });

  it('ida e volta nos extremos: subnormal, 1e21, 1e300, MAX_VALUE, 0.1+0.2, expoentes', () => {
    const valores = [
      5e-324,
      Number.MIN_VALUE * 3,
      2.2250738585072014e-308,
      1e-7,
      1.5e-7,
      9.999999999999999e-8,
      0.1 + 0.2,
      1e21,
      1.2345678901234567e21,
      123456789012345680000,
      1e300,
      Number.MAX_VALUE,
      Number.MAX_SAFE_INTEGER,
      2 ** 53 + 2,
    ];
    for (const v of valores) {
      const campo = usdParaCampo(v);
      expect(campo, String(v)).not.toMatch(/[eE+\-.]/);
      expect(campo, String(v)).toMatch(/^\d+(,\d+)?$/);
      expect(lerUsd(campo), String(v)).toBe(v);
    }
  });

  it('zero e menos zero viram "0" e voltam como 0', () => {
    expect(usdParaCampo(0)).toBe('0');
    expect(usdParaCampo(-0)).toBe('0');
    expect(lerUsd(usdParaCampo(-0))).toBe(0);
  });

  it('o campo de 5e-324 tem a quantidade certa de zeros', () => {
    expect(usdParaCampo(5e-324)).toBe('0,' + '0'.repeat(323) + '5');
    expect(usdParaCampo(1e21)).toBe('1' + '0'.repeat(21));
    expect(usdParaCampo(1.5e-7)).toBe('0,00000015');
  });

  it('lerUsd do texto enorme não vira Infinity aceito', () => {
    expect(lerUsd('9'.repeat(400))).toBeNull();
  });
});

describe('QA: página de Custos', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Fora },
          { path: 'conversas', component: Fora },
          { path: 'conversas/:id', component: Fora },
          { path: 'agentes/:id', component: Fora },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideSpartanHlm(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => localStorage.clear());

  async function abrir(): Promise<ComponentFixture<CustosPage>> {
    const f = TestBed.createComponent(CustosPage);
    f.detectChanges();
    await f.whenStable();
    return f;
  }

  function pedido() {
    return http.expectOne((r) => r.url === '/api/custos');
  }

  async function responder(f: ComponentFixture<CustosPage>, corpo: object, status = 200): Promise<void> {
    const r = pedido();
    expect(r.request.params.get('dias')).toBe('30');
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    if (status === 200) r.flush(corpo);
    else r.flush(corpo, { status, statusText: 'x' });
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
  }

  it('carregando mostra o spinner', async () => {
    const f = await abrir();
    expect(texto(f.nativeElement)).toContain('Carregando custos');
    pedido().flush(vazio());
  });

  it('banco vazio: destaques zerados e estado vazio com ação', async () => {
    const f = await abrir();
    await responder(f, vazio());
    const t = texto(f.nativeElement);
    expect(t).toContain('Nenhum gasto nos últimos 30 dias');
    expect(t).not.toMatch(/NaN|undefined/);
    expect(f.nativeElement.querySelector('a[href="/conversas"]')).not.toBeNull();
    expect(f.nativeElement.querySelectorAll('dl dd').length).toBe(3);
  });

  it('spec 01: mesmo jid em dois números são duas linhas, cada uma com link para o seu conversa_id', async () => {
    const f = await abrir();
    const c = cheio();
    c.por_conversa = [
      { conversa_id: 21, jid: GRUPO, apelido: 'Pessoal', apagada: false, hoje: 1, mes: 1, periodo: 1, limite_diario_usd: null },
      { conversa_id: 22, jid: GRUPO, apelido: 'Loja', apagada: false, hoje: 0.5, mes: 0.5, periodo: 0.5, limite_diario_usd: null },
      // Duas conversas apagadas com o mesmo jid: sem link, e nenhuma some da tabela
      { conversa_id: null, jid: GRUPO, apelido: null, apagada: true, hoje: 0, mes: 0.2, periodo: 0.2, limite_diario_usd: null },
      { conversa_id: null, jid: GRUPO, apelido: null, apagada: true, hoje: 0, mes: 0.1, periodo: 0.1, limite_diario_usd: null },
    ];
    await responder(f, c);
    const el = f.nativeElement as HTMLElement;
    const links = Array.from(el.querySelectorAll<HTMLAnchorElement>('tbody a[href^="/conversas/"]'));
    expect(links.map((a) => [texto(a), a.getAttribute('href')])).toEqual([
      ['Pessoal', '/conversas/21'],
      ['Loja', '/conversas/22'],
    ]);
    const apagadas = Array.from(el.querySelectorAll('tr')).filter((tr) => texto(tr).includes('Conversa apagada'));
    expect(apagadas.length).toBe(2);
    for (const tr of apagadas) expect(tr.querySelector('a')).toBeNull();
  });

  it('com dados: destaques, tabelas, apagados e HTML como texto', async () => {
    const f = await abrir();
    await responder(f, cheio());
    const el = f.nativeElement as HTMLElement;
    const dds = Array.from(el.querySelectorAll('dl dd')).map(texto);
    // Spec 40, D8: dólar com a estimativa em reais (cotação padrão 5,50)
    expect(dds).toEqual(['US$ 0,0123 (≈ R$ 0,07)', 'US$ 1,50 (≈ R$ 8,25)', 'US$ 1.234,50 (≈ R$ 6.789,75)']);
    expect(el.querySelector('img')).toBeNull();
    expect(texto(el)).toContain('<img src=x onerror=alert(1)> Família 🏠');
    expect(texto(el)).toContain('Conversa apagada');
    expect(texto(el)).toContain('31 96666-0000');
    expect(texto(el)).toContain('Agente apagado');
    expect(texto(el)).toContain('Sem agente');
    expect(texto(el)).toContain('Sem limite');
    expect(texto(el)).toContain('1.234.567');
    // a rota da conversa vai pelo conversa_id (o jid com @ e hífen não entra mais na URL)
    const router = TestBed.inject(Router);
    const link = Array.from(el.querySelectorAll<HTMLAnchorElement>('a[href]')).find((a) =>
      texto(a).includes('Família'),
    )!;
    const segs = router.parseUrl(link.getAttribute('href')!).root.children['primary'].segments.map((s) => s.path);
    expect(segs).toEqual(['conversas', '11']);
    // conversa apagada não tem link
    const linhaApagada = Array.from(el.querySelectorAll('tr')).find((tr) => texto(tr).includes('Conversa apagada'))!;
    expect(linhaApagada.querySelector('a')).toBeNull();
    // série: um item por dia, rótulo dd/mm
    const barras = el.querySelectorAll('ol li');
    expect(barras.length).toBe(30);
    expect(barras[29].getAttribute('title')).toBe('12/10: US$ 2,00');
  });

  it('limite 0 aparece como valor, não como Sem limite', async () => {
    const f = await abrir();
    await responder(f, cheio());
    const linha = Array.from((f.nativeElement as HTMLElement).querySelectorAll('tr')).find((tr) =>
      texto(tr).includes('5531966660000'),
    )!;
    expect(texto(linha)).not.toContain('Sem limite');
    expect(texto(linha)).toMatch(/US\$ 0,00/);
  });

  it('erro 500: mensagem na tela e Tentar de novo refaz o pedido', async () => {
    const f = await abrir();
    await responder(f, { detail: 'Banco travado' }, 500);
    const alerta = f.nativeElement.querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('Banco travado');
    const botao = Array.from(alerta.querySelectorAll('button') as NodeListOf<HTMLButtonElement>).find(
      (b) => texto(b) === 'Tentar de novo',
    )!;
    botao.click();
    f.detectChanges();
    await responder(f, cheio());
    expect(f.nativeElement.querySelector('[role="alert"]')).toBeNull();
    expect(texto(f.nativeElement)).toContain('US$ 1.234,50');
  });

  it('erro sem detail e sem conexão: mensagem padrão legível', async () => {
    const f = await abrir();
    pedido().error(new ProgressEvent('error'), { status: 0 });
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect(texto(f.nativeElement.querySelector('[role="alert"]'))).toContain('Sem conexão com o servidor.');
  });

  it('401: limpa o token e vai para /login', async () => {
    const f = await abrir();
    await responder(f, { detail: 'Token expirado' }, 401);
    await f.whenStable();
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
  });

  it('por_dia vazio não quebra a série', async () => {
    const f = await abrir();
    const c = cheio();
    c.por_dia = [];
    await responder(f, c);
    expect((f.nativeElement as HTMLElement).querySelectorAll('ol li').length).toBe(0);
    expect(texto(f.nativeElement)).not.toMatch(/NaN|undefined|Infinity/);
  });
});
