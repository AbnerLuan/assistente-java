// Spec 39 no Aguardando (CA39.7, D6): o cartão inteiro abre a conversa; "Responder" abre a conversa com o foco no
// campo de envio sem chamar o endpoint de estado e só para quem pode enviar; o cartão sai da fila quando o colaborador
// responde (a fila do servidor deixa de trazê-lo); "Voltar às conversas" some; ?numero=ID filtra no painel. API
// simulada; só Date e setInterval são falsos; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ClienteAguardando } from '../core/api';
import { AguardandoPage } from './aguardando.page';
import { AtendimentoConversaPage } from './atendimento-conversa.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import { BASE, bombear, comoUsuario, detalheConversa, el, lerArquivo, limparBed, prepararBed, texto } from '../test/spec39';

const URL = `${BASE}/aguardando`;
const ROTAS: Routes = [
  { path: 'atendimento/aguardando', component: AguardandoPage },
  { path: 'atendimento/:id', component: AtendimentoConversaPage },
];

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ rotas: ROTAS });
});
afterEach(() => limparBed());

function cliente(id: number, extra: Partial<ClienteAguardando> = {}): ClienteAguardando {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'Loja Exemplo',
    nome: `Ana Exemplo ${id}`,
    telefone: '5511900000001',
    motivo: 'Pedido de reembolso',
    desde: '2026-10-16T14:05:00',
    alertas_enviados: 0,
    ultima_mensagem: 'Quero falar com alguém',
    ...extra,
  };
}

const pedido = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === URL);

async function abrir(
  lista: ClienteAguardando[] = [cliente(1), cliente(2)],
  url = '/atendimento/aguardando',
): Promise<{ h: RouterTestingHarness; f: ComponentFixture<unknown> }> {
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl(url);
  pedido().flush(lista);
  const f = h.fixture as ComponentFixture<unknown>;
  await bombear(f);
  return { h, f };
}

const cartoes = (f: ComponentFixture<unknown>) => Array.from(el(f).querySelectorAll<HTMLElement>('li.otz-card-tarefa'));
const responder = (c: Element) => c.querySelector<HTMLAnchorElement>('a[data-acao="responder"]');

describe('CA39.7 Aguardando: cartão e "Responder"', () => {
  it('CA39.7 o cartão tem o link do nome para a conversa e o botão "Responder" com ?foco=envio', async () => {
    const { f } = await abrir([cliente(41)]);
    const [c] = cartoes(f);
    expect(c.querySelector('h3 a')!.getAttribute('href')).toBe('/atendimento/41');
    const r = responder(c)!;
    expect(texto(r)).toBe('Responder');
    expect(r.getAttribute('href')).toBe('/atendimento/41?foco=envio');
    expect(r.classList.contains('otz-botao')).toBe(true);
    expect(r.querySelector('i.pi')!.getAttribute('aria-hidden')).toBe('true');
  });

  it('CA39.7 ao lado do botão: "Sai da fila quando você responder"', async () => {
    const { f } = await abrir();
    for (const c of cartoes(f)) {
      expect(texto(c.querySelector('.aguardando__responder'))).toContain('Sai da fila quando você responder');
    }
  });

  it('CA39.7 o cartão inteiro é clicável: o link do nome é esticado sobre o cartão e o botão fica por cima dele (CSS)', async () => {
    const css = await lerArquivo('src/app/atendimento/aguardando.page.css');
    expect(css).toMatch(/\.otz-card-tarefa\s*\{\s*position:\s*relative/);
    expect(css).toMatch(/\.aguardando__cartao::after\s*\{[^}]*position:\s*absolute[^}]*inset:\s*0/);
    expect(css).toMatch(/\.aguardando__responder\s*\{[^}]*position:\s*relative/);
    const { f } = await abrir([cliente(1)]);
    expect(cartoes(f)[0].querySelector('a.aguardando__cartao')).not.toBeNull();
  });

  it('CA39.7 clicar em "Responder" não chama o endpoint de estado: nenhum POST, só a navegação', async () => {
    const { h, f } = await abrir([cliente(1, { numero_id: 2 })]);
    responder(cartoes(f)[0]!)!.click();
    await bombear(f);
    http.expectOne(`${BASE}/conversas/1`).flush(detalheConversa({ conversa_id: 1, estado: 'humano', aguardando_humano_desde: '2026-10-16T14:05:00' }));
    await bombear(f);
    expect(h.routeNativeElement?.tagName.toLowerCase()).toBe('app-atendimento-conversa-page');
    http.expectNone((r) => r.method !== 'GET');
  });

  it('CA39.7 "Responder" leva à conversa com o foco no campo de envio', async () => {
    const { f } = await abrir([cliente(1)]);
    responder(cartoes(f)[0]!)!.click();
    await bombear(f);
    http.expectOne(`${BASE}/conversas/1`).flush(detalheConversa({ conversa_id: 1, estado: 'humano' }));
    await bombear(f);
    expect(document.activeElement).toBe(el(f).querySelector('#atendimento-envio-texto'));
  });

  it('CA39.7 sem poder enviar (só ver) o botão "Responder" não existe, mas o cartão ainda abre a conversa', async () => {
    comoUsuario({ atendimento_fila: 'ver', atendimento_conversas: 'ver' });
    const { f } = await abrir([cliente(1)]);
    expect(responder(cartoes(f)[0])).toBeNull();
    expect(cartoes(f)[0].querySelector('h3 a')!.getAttribute('href')).toBe('/atendimento/1');
    expect(texto(cartoes(f)[0])).not.toContain('Sai da fila quando você responder');
  });

  it('CA39.7 o "Voltar às conversas" saiu do Aguardando', async () => {
    const { f } = await abrir();
    expect(Array.from(el(f).querySelectorAll('a, button')).some((x) => /Voltar às conversas/.test(texto(x)))).toBe(false);
  });

  it('CA39.7 o cartão sai da fila quando o colaborador responde (o polling traz a fila sem ele)', async () => {
    const { f } = await abrir([cliente(1), cliente(2)]);
    expect(cartoes(f)).toHaveLength(2);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedido().flush([cliente(2)]);
    await bombear(f);
    expect(cartoes(f).map((c) => c.querySelector('h3 a')!.getAttribute('href'))).toEqual(['/atendimento/2']);
    expect(texto(el(f).querySelector('[data-contagem]'))).toBe('1 cliente');
  });

  it('CA39.7 quando o último cartão sai, aparece "Ninguém na fila"', async () => {
    const { f } = await abrir([cliente(1)]);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedido().flush([]);
    await bombear(f);
    expect(cartoes(f)).toHaveLength(0);
    expect(texto(el(f))).toContain('Ninguém na fila');
  });

  it('CA39.7 nome hostil e motivo hostil aparecem como texto, não como marcação', async () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
    const { f } = await abrir([cliente(1, { nome: hostil, motivo: hostil })]);
    expect(el(f).querySelector('li.otz-card-tarefa img')).toBeNull();
    expect(texto(cartoes(f)[0])).toContain(hostil);
  });
});

describe('D6 Aguardando: ?numero=ID', () => {
  const lista = [cliente(1, { numero_id: 2 }), cliente(2, { numero_id: 3, numero_apelido: 'Outro número' }), cliente(3, { numero_id: 2 })];
  const hrefs = (f: ComponentFixture<unknown>) => cartoes(f).map((c) => c.querySelector('h3 a')!.getAttribute('href'));

  it('D6 ?numero=2 mostra só os cartões do número 2, com a marca "Só o número"', async () => {
    const { f } = await abrir(lista, '/atendimento/aguardando?numero=2');
    expect(hrefs(f)).toEqual(['/atendimento/1', '/atendimento/3']);
    expect(texto(el(f).querySelector('[data-filtro-numero]'))).toContain('Só o número Loja Exemplo');
    expect(texto(el(f).querySelector('[data-contagem]'))).toBe('2 clientes');
  });

  it('D6 "Ver todos os números" limpa o filtro e mostra a fila toda', async () => {
    const { f } = await abrir(lista, '/atendimento/aguardando?numero=2');
    el(f).querySelector<HTMLAnchorElement>('[data-filtro-numero] a')!.click();
    await bombear(f);
    expect(hrefs(f)).toEqual(['/atendimento/1', '/atendimento/2', '/atendimento/3']);
    expect(el(f).querySelector('[data-filtro-numero]')).toBeNull();
  });

  it('D6 número sem ninguém na fila: "Ninguém na fila" com "neste número", sem vazar os de outro número', async () => {
    const { f } = await abrir(lista, '/atendimento/aguardando?numero=99');
    expect(cartoes(f)).toHaveLength(0);
    expect(texto(el(f))).toContain('neste número');
  });

  for (const ruim of ['abc', '0', '-3', '1.5', '']) {
    it(`D6 ?numero=${JSON.stringify(ruim)} é ignorado: fila toda`, async () => {
      const { f } = await abrir(lista, `/atendimento/aguardando?numero=${encodeURIComponent(ruim)}`);
      expect(cartoes(f)).toHaveLength(3);
      expect(el(f).querySelector('[data-filtro-numero]')).toBeNull();
    });
  }

  it('D6 o polling com o filtro continua mostrando só o número escolhido', async () => {
    const { f } = await abrir(lista, '/atendimento/aguardando?numero=3');
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedido().flush([...lista, cliente(4, { numero_id: 2 }), cliente(5, { numero_id: 3 })]);
    await bombear(f);
    expect(hrefs(f)).toEqual(['/atendimento/2', '/atendimento/5']);
  });
});
