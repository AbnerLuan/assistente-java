// Spec 39 na lista do Atendimento: CA39.2 (tag "Aguardando há X" e filtro "Aguardando" junto com o número,
// ?numero=ID inicial), CA39.3 (faixa da fila) e CA39.11 (legenda e "Como funciona" recolhíveis, localStorage
// que lança exceção). API simulada; só Date e setInterval são falsos; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { ConversaAtendimento, SemRespostaAgora } from '../core/api';
import { EuService } from '../core/eu.service';
import { AguardandoService } from './aguardando.service';
import { AtendimentoListaPage } from './atendimento-lista.page';
import { INTERVALO_ATENDIMENTO_MS } from './atendimento.service';
import { IndicadoresService } from './indicadores/indicadores.service';
import {
  BASE,
  comoUsuario,
  VazioSpec39,
  bombear,
  botaoPorTexto,
  conversaLista,
  el,
  limparBed,
  prepararBed,
  texto,
} from '../test/spec39';

const URL_LISTA = `${BASE}/conversas`;
const ROTAS: Routes = [
  { path: 'atendimento/aguardando', component: VazioSpec39 },
  { path: 'atendimento', component: AtendimentoListaPage },
  { path: '**', component: VazioSpec39 },
];

let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({ rotas: ROTAS });
});
afterEach(() => limparBed());

const pedidoLista = (): TestRequest => http.expectOne((r) => r.method === 'GET' && r.url === URL_LISTA);
const minutosAtras = (min: number): string => {
  // o banco guarda a hora local sem fuso, como "2026-10-16T14:05:00"
  const d = new Date(Date.now() - min * 60_000);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}:${p(d.getSeconds())}`;
};

async function abrir(
  lista: ConversaAtendimento[] = [conversaLista(1), conversaLista(2)],
  url = '/atendimento',
): Promise<ComponentFixture<AtendimentoListaPage>> {
  const h = await RouterTestingHarness.create();
  const c = await h.navigateByUrl(url, AtendimentoListaPage);
  const f = h.fixture as ComponentFixture<unknown>;
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
  pedidoLista().flush(lista);
  await bombear(f);
  expect(c).toBeInstanceOf(AtendimentoListaPage);
  return h.fixture as unknown as ComponentFixture<AtendimentoListaPage>;
}

const tagEspera = (f: ComponentFixture<unknown>, linha: number) =>
  el(f).querySelectorAll('tbody tr')[linha].querySelector<HTMLElement>('[data-aguardando-ha]');

describe('CA39.2 lista: "Aguardando há X" com os limiares da spec 37 (D10)', () => {
  const casos: [number, string, string][] = [
    [0, 'neutra', 'menos de 1 min'],
    [5, 'neutra', '5 min'],
    [14, 'neutra', '14 min'],
    [15, 'alerta', '15 min'],
    [30, 'alerta', '30 min'],
    [31, 'erro', '31 min'],
    [90, 'erro', '1 h 30 min'],
  ];
  for (const [min, urgencia, rotulo] of casos) {
    it(`CA39.2 humano esperando há ${min} min: ${urgencia} e "Aguardando há ${rotulo}"`, async () => {
      const f = await abrir([conversaLista(1, { estado: 'humano', aguardando_humano_desde: minutosAtras(min) })]);
      const tag = tagEspera(f, 0)!;
      expect(tag, 'tag').not.toBeNull();
      expect(tag.getAttribute('data-urgencia')).toBe(urgencia);
      expect(texto(tag)).toBe(`Aguardando há ${rotulo}`);
      // nunca só a cor: ícone e texto
      expect(tag.querySelector('i.pi')).not.toBeNull();
    });
  }

  it('CA39.2 o limiar vem do "sem resposta" do servidor quando já foi carregado (60 min: 40 min ainda é neutra)', async () => {
    TestBed.inject(IndicadoresService).semResposta.set({ total: 0, sem_resposta_min: 60, conversas: [] } as SemRespostaAgora);
    const f = await abrir([
      conversaLista(1, { estado: 'humano', aguardando_humano_desde: minutosAtras(40) }),
      conversaLista(2, { estado: 'humano', aguardando_humano_desde: minutosAtras(61) }),
      conversaLista(3, { estado: 'humano', aguardando_humano_desde: minutosAtras(121) }),
    ]);
    expect(tagEspera(f, 0)!.getAttribute('data-urgencia')).toBe('neutra');
    expect(tagEspera(f, 1)!.getAttribute('data-urgencia')).toBe('alerta');
    expect(tagEspera(f, 2)!.getAttribute('data-urgencia')).toBe('erro');
  });

  it('CA39.2 sem tag: IA/silenciada com espera residual, humano sem espera, campo ausente, data inválida', async () => {
    const f = await abrir([
      conversaLista(1, { estado: 'ia', aguardando_humano_desde: minutosAtras(50) }),
      conversaLista(2, { estado: 'silenciada', aguardando_humano_desde: minutosAtras(50) }),
      conversaLista(3, { estado: 'humano', aguardando_humano_desde: null }),
      conversaLista(4, { estado: 'humano', aguardando_humano_desde: undefined }),
      conversaLista(5, { estado: 'humano', aguardando_humano_desde: 'ontem de manhã' }),
      conversaLista(6, { estado: 'humano', aguardando_humano_desde: '' }),
    ]);
    for (let i = 0; i < 6; i++) expect(tagEspera(f, i), `linha ${i}`).toBeNull();
    expect(el(f).textContent).not.toContain('NaN');
    expect(el(f).querySelectorAll('tbody tr')).toHaveLength(6);
  });

  it('CA39.2 espera no futuro (relógio do servidor adiantado) vira "menos de 1 min", nunca negativa', async () => {
    const f = await abrir([conversaLista(1, { estado: 'humano', aguardando_humano_desde: minutosAtras(-20) })]);
    expect(texto(tagEspera(f, 0))).toBe('Aguardando há menos de 1 min');
  });

  it('CA39.2 o polling recalcula a espera sem pedir outra coisa à tela', async () => {
    const f = await abrir([conversaLista(1, { estado: 'humano', aguardando_humano_desde: minutosAtras(14) })]);
    expect(tagEspera(f, 0)!.getAttribute('data-urgencia')).toBe('neutra');
    vi.setSystemTime(new Date(Date.now() + 2 * 60_000));
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    pedidoLista().flush([conversaLista(1, { estado: 'humano', aguardando_humano_desde: minutosAtras(16) })]);
    await bombear(f);
    expect(tagEspera(f, 0)!.getAttribute('data-urgencia')).toBe('alerta');
  });

  it('CA39.2 nome hostil (HTML, RTL, emoji) é texto, não marcação', async () => {
    const hostil = '<img src=x onerror=alert(1)> مرحبا 🌸';
    const f = await abrir([conversaLista(1, { nome: hostil, estado: 'humano', aguardando_humano_desde: minutosAtras(3) })]);
    expect(el(f).querySelector('tbody img')).toBeNull();
    expect(texto(el(f).querySelector('tbody strong'))).toBe(hostil);
  });
});

describe('CA39.2 lista: filtro "Aguardando" junto com o número', () => {
  it('CA39.2 o botão "Aguardando" pede estado=aguardando, marca só ele e "Todos" volta ao pedido sem estado', async () => {
    const f = await abrir();
    botaoPorTexto(f, 'Aguardando')!.click();
    const r = pedidoLista();
    expect(r.request.params.get('estado')).toBe('aguardando');
    expect(r.request.params.has('numero_id')).toBe(false);
    r.flush([conversaLista(7, { estado: 'humano', aguardando_humano_desde: minutosAtras(3) })]);
    await bombear(f);
    const grupo = el(f).querySelector('[role="group"][aria-labelledby="atendimento-rotulo-estado"]')!;
    const marcados = Array.from(grupo.querySelectorAll('button'))
      .filter((b) => b.getAttribute('aria-pressed') === 'true')
      .map(texto);
    expect(marcados).toEqual(['Aguardando']);
    botaoPorTexto(f, 'Todos')!.click();
    expect(pedidoLista().request.params.has('estado')).toBe(false);
  });

  it('CA39.2 "Aguardando" + número: um só pedido com numero_id e estado=aguardando (nos dois sentidos)', async () => {
    const f = await abrir();
    // número primeiro
    const sel = el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!;
    const opcao = document.createElement('option');
    opcao.value = '2';
    opcao.textContent = 'Loja Centro';
    sel.appendChild(opcao);
    sel.value = '2';
    sel.dispatchEvent(new Event('change'));
    pedidoLista().flush([]);
    await bombear(f);
    botaoPorTexto(f, 'Aguardando')!.click();
    const r = pedidoLista();
    expect(r.request.params.get('numero_id')).toBe('2');
    expect(r.request.params.get('estado')).toBe('aguardando');
    r.flush([]);
    await bombear(f);
    // e trocar o número com "Aguardando" marcado mantém o estado
    sel.value = '';
    sel.dispatchEvent(new Event('change'));
    const r2 = pedidoLista();
    expect(r2.request.params.has('numero_id')).toBe(false);
    expect(r2.request.params.get('estado')).toBe('aguardando');
    r2.flush([]);
  });

  it('CA39.2 sem resultado no filtro "Aguardando": estado vazio com "Limpar filtros", sem quebrar', async () => {
    const f = await abrir();
    botaoPorTexto(f, 'Aguardando')!.click();
    pedidoLista().flush([]);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhuma conversa com esses filtros');
    botaoPorTexto(f, 'Limpar filtros')!.click();
    const r = pedidoLista();
    expect(r.request.params.has('estado')).toBe(false);
    r.flush([conversaLista(1)]);
  });

  it('CA39.2 o polling com "Aguardando" repete o filtro; conversa que saiu da fila não fica de resíduo', async () => {
    const f = await abrir();
    botaoPorTexto(f, 'Aguardando')!.click();
    pedidoLista().flush([
      conversaLista(1, { estado: 'humano', aguardando_humano_desde: minutosAtras(3) }),
      conversaLista(2, { estado: 'humano', aguardando_humano_desde: minutosAtras(4) }),
    ]);
    await bombear(f);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    const r = pedidoLista();
    expect(r.request.params.get('estado')).toBe('aguardando');
    r.flush([conversaLista(2, { estado: 'humano', aguardando_humano_desde: minutosAtras(4) })]);
    await bombear(f);
    expect(el(f).querySelectorAll('tbody tr')).toHaveLength(1);
  });
});

describe('CA39.2 lista: ?numero=ID como filtro inicial', () => {
  it('CA39.2 ?numero=3 pede numero_id=3 já na primeira carga, e um só GET de conversas', async () => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/atendimento?numero=3', AtendimentoListaPage);
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
    const r = pedidoLista();
    expect(r.request.params.get('numero_id')).toBe('3');
    r.flush([conversaLista(1, { numero_id: 3 })]);
    await bombear(h.fixture as ComponentFixture<unknown>);
  });

  for (const invalido of ['abc', '0', '-2', '1.5', '', '99999999999999999999', ' ']) {
    it(`CA39.2 ?numero=${JSON.stringify(invalido)} é ignorado (sem numero_id)`, async () => {
      const h = await RouterTestingHarness.create();
      await h.navigateByUrl(`/atendimento?numero=${encodeURIComponent(invalido)}`, AtendimentoListaPage);
      http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush([]));
      const r = pedidoLista();
      expect(r.request.params.has('numero_id')).toBe(false);
      r.flush([]);
    });
  }
});

describe('CA39.3 faixa da fila', () => {
  const faixa = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('[data-faixa-fila]');

  it('CA39.3 com 3 aguardando: "3 clientes aguardando · Ver fila", e o link leva ao Aguardando', async () => {
    TestBed.inject(AguardandoService).total.set(3);
    const f = await abrir();
    expect(texto(faixa(f))).toBe('3 clientes aguardando · Ver fila');
    expect(faixa(f)!.querySelector('a')!.getAttribute('href')).toBe('/atendimento/aguardando');
  });

  it('CA39.3 com 1 aguardando: singular', async () => {
    TestBed.inject(AguardandoService).total.set(1);
    const f = await abrir();
    expect(texto(faixa(f))).toBe('1 cliente aguardando · Ver fila');
  });

  it('CA39.3 com 0 ou ainda sem consulta (null): a faixa não existe', async () => {
    const f = await abrir();
    expect(faixa(f)).toBeNull();
    TestBed.inject(AguardandoService).total.set(0);
    await bombear(f);
    expect(faixa(f)).toBeNull();
  });

  it('CA39.3 a faixa some quando a fila zera e volta quando enche (mesmo contador do menu)', async () => {
    const ag = TestBed.inject(AguardandoService);
    ag.total.set(2);
    const f = await abrir();
    expect(faixa(f)).not.toBeNull();
    ag.total.set(0);
    await bombear(f);
    expect(faixa(f)).toBeNull();
    ag.total.set(5);
    await bombear(f);
    expect(texto(faixa(f))).toBe('5 clientes aguardando · Ver fila');
  });

  it('CA39.3 sem a função atendimento_fila a faixa não aparece, mesmo com fila', async () => {
    TestBed.inject(AguardandoService).total.set(4);
    comoUsuario({ atendimento_conversas: 'editar' });
    const f = await abrir();
    expect(TestBed.inject(EuService).pode('atendimento_fila')).toBe(false);
    expect(faixa(f)).toBeNull();
  });

  it('CA39.3 a faixa aparece também com a lista vazia (a fila é de outros números/filtros)', async () => {
    TestBed.inject(AguardandoService).total.set(2);
    const f = await abrir([]);
    expect(faixa(f)).not.toBeNull();
  });
});

describe('CA39.11 ajuda recolhível da lista', () => {
  const legenda = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('#atendimento-legenda')!;
  const como = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLElement>('#atendimento-como')!;
  const alternarLegenda = (f: ComponentFixture<unknown>) =>
    el(f).querySelector<HTMLButtonElement>('[data-legenda-alternar]')!;
  const alternarComo = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('[data-como-alternar]')!;

  it('CA39.11 primeira visita: legenda e "Como funciona" abertos, aria-expanded true', async () => {
    const f = await abrir();
    expect(legenda(f).hidden).toBe(false);
    expect(como(f).hidden).toBe(false);
    expect(alternarLegenda(f).getAttribute('aria-expanded')).toBe('true');
    expect(alternarLegenda(f).getAttribute('aria-controls')).toBe('atendimento-legenda');
  });

  it('CA39.11 recolher a legenda esconde, atualiza o rótulo/aria-expanded e é lembrado ao voltar à tela', async () => {
    const f = await abrir();
    alternarLegenda(f).click();
    await bombear(f);
    expect(legenda(f).hidden).toBe(true);
    expect(alternarLegenda(f).getAttribute('aria-expanded')).toBe('false');
    expect(texto(alternarLegenda(f))).toBe('Mostrar legenda dos estados');
    expect(como(f).hidden).toBe(false);
    // a "volta à tela": uma nova instância da página, com o mesmo localStorage
    f.destroy();
    TestBed.resetTestingModule();
    const guardado = localStorage.getItem('atendimento.lista.legenda');
    expect(guardado).toBe('fechado');
    http = prepararBed({ rotas: ROTAS, relogio: false });
    localStorage.setItem('atendimento.lista.legenda', guardado!); // prepararBed limpa o armazenamento
    const g = await abrir();
    expect(legenda(g).hidden).toBe(true);
    expect(alternarLegenda(g).getAttribute('aria-expanded')).toBe('false');
    expect(como(g).hidden).toBe(false);
    // reabrir é lembrado também
    alternarLegenda(g).click();
    await bombear(g);
    expect(localStorage.getItem('atendimento.lista.legenda')).toBe('aberto');
  });

  it('CA39.11 "Como funciona" recolhido também é lembrado, separado da legenda', async () => {
    const f = await abrir();
    alternarComo(f).click();
    await bombear(f);
    expect(como(f).hidden).toBe(true);
    expect(legenda(f).hidden).toBe(false);
    expect(localStorage.getItem('atendimento.lista.como')).toBe('fechado');
  });

  it('CA39.11 valor estranho guardado (lixo) abre a legenda em vez de quebrar', async () => {
    localStorage.setItem('atendimento.lista.legenda', '\u0000{lixo');
    const f = await abrir();
    expect(legenda(f).hidden).toBe(false);
  });

  it('CA39.11 localStorage que lança exceção: a tela abre com a legenda aberta e alternar não quebra', async () => {
    // só as chaves da ajuda lançam: a sessão (token) continua legível, senão nenhum pedido sairia
    const getItem = Storage.prototype.getItem;
    const setItem = Storage.prototype.setItem;
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(function (this: Storage, chave: string) {
      if (chave.startsWith('atendimento.lista.')) throw new DOMException('negado', 'SecurityError');
      return getItem.call(this, chave);
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(function (this: Storage, chave: string, v: string) {
      if (chave.startsWith('atendimento.lista.')) throw new DOMException('cheio', 'QuotaExceededError');
      setItem.call(this, chave, v);
    });
    const f = await abrir();
    expect(legenda(f).hidden).toBe(false);
    expect(como(f).hidden).toBe(false);
    alternarLegenda(f).click();
    await bombear(f);
    // sem armazenamento, a escolha vale nesta visita
    expect(legenda(f).hidden).toBe(true);
    alternarComo(f).click();
    await bombear(f);
    expect(como(f).hidden).toBe(true);
    expect(el(f).querySelectorAll('tbody tr').length).toBeGreaterThan(0);
  });
});
