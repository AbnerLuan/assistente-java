// QA da spec 04 (painel): lista do Atendimento (AtendimentoListaPage + AtendimentoService).
// Ataques: lista vazia (com e sem filtro), erro na carga e no polling, filtros por número, estado
// e busca (só espaços, unicode, caracteres de URL), resposta atrasada descartada, polling de 10 s
// que para ao destruir a tela, estado fora do contrato, nomes com emoji/RTL/enormes.
// API sempre simulada (HttpTestingController); só o setInterval é falso.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { ConversaAtendimento, Numero } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { AtendimentoListaPage } from './atendimento-lista.page';
import { AtendimentoService, INTERVALO_ATENDIMENTO_MS } from './atendimento.service';

@Component({ template: '' })
class Vazio {}

const URL_LISTA = '/api/atendimento/conversas';

function conversa(id: number, extra: Partial<ConversaAtendimento> = {}): ConversaAtendimento {
  return {
    conversa_id: id,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    jid: `55429999900${String(id).padStart(2, '0')}@s.whatsapp.net`,
    nome: `Cliente ${id}`,
    estado: 'ia',
    ultimo_cliente_em: '2026-10-16T09:00:00',
    ultimo_humano_em: null,
    ultima_mensagem_em: '2026-10-16T09:00:00',
    bloqueado: false,
    ultima_mensagem: `oi ${id}`,
    ...extra,
  };
}

function numero(id: number, apelido: string): Numero {
  return {
    id,
    instancia: `atend-${id}`,
    apelido,
    telefone: null,
    status: 'conectado',
    status_em: null,
    principal: false,
    ativo: true,
    destino_padrao: null,
    conversas: 0,
  };
}

let http: HttpTestingController;

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function pedidosLista(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === URL_LISTA);
}

function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === URL_LISTA);
}

function responderNumeros(lista: Numero[] = [numero(2, 'João - Vendas'), numero(3, 'Maria 🌸 Suporte')]): void {
  http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush(lista));
}

async function abrir(lista: ConversaAtendimento[] | null = [conversa(10), conversa(11)]): Promise<ComponentFixture<AtendimentoListaPage>> {
  const f = TestBed.createComponent(AtendimentoListaPage);
  f.detectChanges();
  responderNumeros();
  if (lista) {
    pedidoLista().flush(lista);
    await bombear(f);
  }
  return f;
}

function itensDaLista(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('table[aria-label="Conversas do atendimento"] tbody tr'));
}

function botaoEstado(f: ComponentFixture<unknown>, rotulo: string): HTMLButtonElement {
  const b = Array.from(
    el(f).querySelectorAll<HTMLButtonElement>('[role="group"][aria-labelledby="atendimento-rotulo-estado"] button'),
  ).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`filtro ${rotulo} não encontrado`);
  return b;
}

function buscar(f: ComponentFixture<unknown>, valor: string): void {
  const campo = el(f).querySelector<HTMLInputElement>('#atendimento-busca')!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
  el(f).querySelector<HTMLFormElement>('form[role="search"]')!.dispatchEvent(new Event('submit', { cancelable: true }));
}

function escolherNumero(f: ComponentFixture<unknown>, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      provideSpartanHlm(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  vi.useRealTimers();
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 lista: vazio, carregando e erro', () => {
  it('abre pedindo a lista sem parâmetros e com o token', async () => {
    const f = await abrir(null);
    const r = pedidoLista();
    expect(r.request.params.keys()).toEqual(['limite']);
    expect(r.request.headers.get('Authorization')).toBe('Bearer tok');
    expect(texto(el(f))).toContain('Carregando conversas');
    r.flush([]);
    await bombear(f);
    expect(texto(el(f))).not.toContain('Carregando conversas');
    f.destroy();
  });

  it('banco vazio: mensagem de lista vazia, sem lista, sem "Limpar filtros"', async () => {
    const f = await abrir([]);
    expect(itensDaLista(f).length).toBe(0);
    expect(texto(el(f))).toContain('Nenhuma conversa ainda');
    expect(texto(el(f))).not.toContain('Limpar filtros');
    // Sem lista, não convida a escolher uma conversa.
    expect(texto(el(f))).not.toContain('Escolha uma conversa');
    f.destroy();
  });

  it('500 na carga: erro na tela com o detail e "Tentar de novo" pede de novo', async () => {
    const f = await abrir(null);
    pedidoLista().flush({ detail: 'banco travado' }, { status: 500, statusText: 'Server Error' });
    await bombear(f);
    const alerta = el(f).querySelector('[role="alert"]');
    expect(texto(alerta)).toContain('banco travado');
    expect(texto(el(f))).not.toContain('Carregando conversas');
    const tentar = Array.from(alerta!.querySelectorAll('button')).find((b) => texto(b) === 'Tentar de novo')!;
    tentar.click();
    await bombear(f);
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(itensDaLista(f).length).toBe(1);
    f.destroy();
  });

  it('sem conexão: "Sem conexão com o servidor."', async () => {
    const f = await abrir(null);
    pedidoLista().error(new ProgressEvent('error'));
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Sem conexão com o servidor.');
    f.destroy();
  });

  it('404 (perfil PESSOAL) sem detail: mensagem padrão com o HTTP', async () => {
    const f = await abrir(null);
    pedidoLista().flush('', { status: 404, statusText: 'Not Found' });
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Não foi possível carregar as conversas do atendimento.');
    f.destroy();
  });

  it('/api/numeros falhando não derruba a lista do atendimento', async () => {
    const f = TestBed.createComponent(AtendimentoListaPage);
    f.detectChanges();
    http.match((r) => r.url === '/api/numeros').forEach((r) => r.flush({}, { status: 500, statusText: 'x' }));
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    expect(itensDaLista(f).length).toBe(1);
    // Só o "Todos" no seletor de número.
    expect(el(f).querySelectorAll('#atendimento-numero option').length).toBe(1);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 lista: itens', () => {
  it('mostra nome, selo do estado, número, última mensagem, jid e link pelo conversa_id', async () => {
    const f = await abrir([conversa(10, { estado: 'humano' })]);
    const [li] = itensDaLista(f);
    expect(texto(li)).toContain('Cliente 10');
    expect(li.querySelector('[data-estado]')?.getAttribute('data-estado')).toBe('humano');
    expect(texto(li.querySelector('[data-estado]'))).toContain('Colaborador');
    expect(texto(li)).toContain('João - Vendas');
    expect(texto(li)).toContain('oi 10');
    expect(texto(li)).toContain('42 99999-0010');
    expect(texto(li)).toContain('16/10 09:00');
    expect(li.querySelector('a')!.getAttribute('href')).toBe('/atendimento/10');
    f.destroy();
  });

  it('selo tem rótulo para leitor de tela ("Estado:") e o ícone da tag é aria-hidden', async () => {
    const f = await abrir([conversa(1, { estado: 'ia' }), conversa(2, { estado: 'humano' }), conversa(3, { estado: 'silenciada' })]);
    const selos = itensDaLista(f).map((li) => li.querySelector('app-selo-estado')!);
    expect(selos.map((s) => texto(s))).toEqual(['Estado: IA', 'Estado: Colaborador', 'Estado: Silenciada']);
    expect(selos[0].querySelector('.otz-tag.otz-tag--concluido .pi-sparkles')).not.toBeNull();
    expect(selos[1].querySelector('.otz-tag.otz-tag--novo .pi-user')).not.toBeNull();
    expect(selos[2].querySelector('.otz-tag .pi-volume-off')).not.toBeNull();
    for (const s of selos) expect(s.querySelector('i.pi')!.getAttribute('aria-hidden')).toBe('true');
    f.destroy();
  });

  it('nome null: "Sem nome"; ultima_mensagem null e ultima_mensagem_em null: sem trecho nem hora', async () => {
    const f = await abrir([conversa(10, { nome: null, ultima_mensagem: null, ultima_mensagem_em: null })]);
    const [li] = itensDaLista(f);
    expect(texto(li)).toContain('Sem nome');
    expect(texto(li)).not.toContain('null');
    expect(texto(li)).not.toContain('oi 10');
    f.destroy();
  });

  it('estado fora do contrato ("transferida") aparece cru, sem quebrar a lista', async () => {
    const f = await abrir([conversa(10, { estado: 'transferida' as never }), conversa(11)]);
    expect(itensDaLista(f).length).toBe(2);
    expect(texto(itensDaLista(f)[0].querySelector('app-selo-estado'))).toContain('transferida');
    f.destroy();
  });

  it('unicode: emoji, RTL, \\x00 e nome enorme aparecem como texto (sem virar HTML)', async () => {
    const enorme = 'Á'.repeat(5000);
    const f = await abrir([
      conversa(1, { nome: 'Maria 🌸👩🏽‍💻', numero_apelido: 'Loja 🏪 Centro', ultima_mensagem: 'olá 😀 <b>x</b>' }),
      conversa(2, { nome: 'مرحبا بالعالم', ultima_mensagem: 'שלום' }),
      conversa(3, { nome: 'nul\x00l', ultima_mensagem: '<img src=x onerror=alert(1)>' }),
      conversa(4, { nome: enorme }),
    ]);
    const lis = itensDaLista(f);
    expect(texto(lis[0])).toContain('Maria 🌸👩🏽‍💻');
    expect(texto(lis[0])).toContain('Loja 🏪 Centro');
    expect(texto(lis[0])).toContain('olá 😀 <b>x</b>');
    expect(lis[0].querySelector('b')).toBeNull();
    expect(texto(lis[1])).toContain('مرحبا بالعالم');
    expect(lis[2].querySelector('img')).toBeNull();
    expect(texto(lis[3])).toContain(enorme);
    f.destroy();
  });

  it('apelido de número com emoji no seletor de número', async () => {
    const f = await abrir([]);
    const opcoes = Array.from(el(f).querySelectorAll('#atendimento-numero option')).map(texto);
    expect(opcoes).toEqual(['Todos', 'João - Vendas', 'Maria 🌸 Suporte']);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 lista: filtros', () => {
  it('número: pede com numero_id e mostra o atalho para a configuração do número', async () => {
    const f = await abrir();
    expect(el(f).querySelector('a[aria-label^="Configurar o número"]')).toBeNull();
    escolherNumero(f, '3');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.get('numero_id')).toBe('3');
    r.flush([conversa(20, { numero_id: 3 })]);
    await bombear(f);
    const cfg = el(f).querySelector('a[aria-label^="Configurar o número"]');
    expect(cfg?.getAttribute('href')).toBe('/numeros/3'); // Spec 38 (CA38.5)
    // Voltar a "Todos" tira o parâmetro e o atalho.
    escolherNumero(f, '');
    await bombear(f);
    const r2 = pedidoLista();
    expect(r2.request.params.has('numero_id')).toBe(false);
    r2.flush([]);
    await bombear(f);
    expect(el(f).querySelector('a[aria-label^="Configurar o número"]')).toBeNull();
    f.destroy();
  });

  it('número com valor que não é inteiro (option adulterada) conta como "Todos"', async () => {
    const f = await abrir();
    const s = el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!;
    const o = document.createElement('option');
    o.value = '2; DROP TABLE';
    s.appendChild(o);
    escolherNumero(f, '2; DROP TABLE');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.has('numero_id')).toBe(false);
    r.flush([]);
    f.destroy();
  });

  for (const [rotulo, valor] of [['IA', 'ia'], ['Colaborador', 'humano'], ['Silenciada', 'silenciada']] as const) {
    it(`estado ${rotulo}: pede estado=${valor} e marca o botão com aria-pressed`, async () => {
      const f = await abrir();
      botaoEstado(f, rotulo).click();
      await bombear(f);
      const r = pedidoLista();
      expect(r.request.params.get('estado')).toBe(valor);
      r.flush([]);
      await bombear(f);
      expect(botaoEstado(f, rotulo).getAttribute('aria-pressed')).toBe('true');
      expect(botaoEstado(f, 'Todos').getAttribute('aria-pressed')).toBe('false');
      f.destroy();
    });
  }

  it('busca só com espaços não manda busca; busca é aparada', async () => {
    const f = await abrir();
    buscar(f, '    ');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.has('busca')).toBe(false);
    r.flush([conversa(10)]);
    await bombear(f);
    buscar(f, '  Maria  ');
    await bombear(f);
    const r2 = pedidoLista();
    expect(r2.request.params.get('busca')).toBe('Maria');
    r2.flush([]);
    f.destroy();
  });

  it('busca com unicode e caracteres de URL vai codificada, sem quebrar a query', async () => {
    const f = await abrir();
    buscar(f, 'José & Cia + 🌸 #1 ?a=b');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.get('busca')).toBe('José & Cia + 🌸 #1 ?a=b');
    const url = r.request.urlWithParams;
    expect(url.startsWith(`${URL_LISTA}?limite=50&busca=`)).toBe(true);
    // O & e o # não podem aparecer crus (virariam outro parâmetro / fragmento).
    expect(url.slice(`${URL_LISTA}?limite=50&`.length)).not.toMatch(/[&#]/);
    r.flush([]);
    f.destroy();
  });

  it('filtros combinados vão juntos; vazio com filtro mostra "Limpar filtros", que zera tudo', async () => {
    const f = await abrir();
    escolherNumero(f, '2');
    await bombear(f);
    pedidoLista().flush([conversa(10)]);
    await bombear(f);
    botaoEstado(f, 'Silenciada').click();
    await bombear(f);
    pedidoLista().flush([]);
    await bombear(f);
    buscar(f, 'zé');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.get('numero_id')).toBe('2');
    expect(r.request.params.get('estado')).toBe('silenciada');
    expect(r.request.params.get('busca')).toBe('zé');
    r.flush([]);
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhuma conversa com esses filtros');
    const limpar = Array.from(el(f).querySelectorAll('button')).find((b) => texto(b) === 'Limpar filtros')!;
    limpar.click();
    await bombear(f);
    const r2 = pedidoLista();
    expect(r2.request.params.keys()).toEqual(['limite']);
    r2.flush([conversa(10)]);
    await bombear(f);
    expect(el(f).querySelector<HTMLInputElement>('#atendimento-busca')!.value).toBe('');
    expect(el(f).querySelector<HTMLSelectElement>('#atendimento-numero')!.value).toBe('');
    expect(botaoEstado(f, 'Todos').getAttribute('aria-pressed')).toBe('true');
    f.destroy();
  });

  it('resposta atrasada de um filtro antigo é descartada', async () => {
    const f = await abrir();
    botaoEstado(f, 'IA').click();
    await bombear(f);
    const antigo = pedidoLista();
    botaoEstado(f, 'Colaborador').click();
    await bombear(f);
    const novo = pedidoLista();
    novo.flush([conversa(30, { nome: 'Nova', estado: 'humano' })]);
    await bombear(f);
    antigo.flush([conversa(40, { nome: 'Antiga', estado: 'ia' })]);
    await bombear(f);
    expect(itensDaLista(f).map(texto).join()).toContain('Nova');
    expect(itensDaLista(f).map(texto).join()).not.toContain('Antiga');
    f.destroy();
  });

  it('erro atrasado de um filtro antigo não cobre a lista nova', async () => {
    const f = await abrir();
    botaoEstado(f, 'IA').click();
    await bombear(f);
    const antigo = pedidoLista();
    botaoEstado(f, 'Colaborador').click();
    await bombear(f);
    const novo = pedidoLista();
    novo.flush([conversa(30, { nome: 'Nova' })]);
    await bombear(f);
    antigo.flush({ detail: 'velho' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(itensDaLista(f).length).toBe(1);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 04 lista: polling de 10 s', () => {
  it('a cada 10 s pede de novo, com os filtros atuais, sem mostrar "Carregando"', async () => {
    const f = await abrir();
    botaoEstado(f, 'Colaborador').click();
    await bombear(f);
    pedidoLista().flush([conversa(10, { estado: 'humano' })]);
    await bombear(f);
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS - 1);
    expect(pedidosLista().length).toBe(0);
    vi.advanceTimersByTime(1);
    await bombear(f);
    expect(texto(el(f))).not.toContain('Carregando conversas');
    const r = pedidoLista();
    expect(r.request.params.get('estado')).toBe('humano');
    r.flush([conversa(10, { estado: 'humano' }), conversa(12, { nome: 'Chegou agora', estado: 'humano' })]);
    await bombear(f);
    expect(itensDaLista(f).length).toBe(2);
    f.destroy();
  });

  it('erro no polling com lista na tela mantém a lista, sem alerta', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    pedidoLista().flush({ detail: 'fora' }, { status: 503, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(itensDaLista(f).length).toBe(2);
    f.destroy();
  });

  it('polling para ao destruir a tela', async () => {
    const f = await abrir();
    f.destroy();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS * 5);
    expect(pedidosLista().length).toBe(0);
  });

  it('abrir, sair e abrir de novo não acumula dois pollings', async () => {
    const f1 = await abrir();
    f1.destroy();
    const f2 = await abrir();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f2);
    expect(pedidosLista().length).toBe(1);
    f2.destroy();
  });

  it('polling durante a carga de um filtro novo não deixa a tela presa em "Carregando"', async () => {
    const f = await abrir([]);
    botaoEstado(f, 'IA').click();
    await bombear(f);
    const doFiltro = pedidoLista();
    vi.advanceTimersByTime(INTERVALO_ATENDIMENTO_MS);
    await bombear(f);
    const doPolling = pedidoLista();
    doPolling.flush([conversa(10)]);
    doFiltro.flush([conversa(99, { nome: 'Velha' })]);
    await bombear(f);
    expect(TestBed.inject(AtendimentoService).carregando()).toBe(false);
    expect(texto(el(f))).not.toContain('Carregando conversas');
    expect(itensDaLista(f).length).toBe(1);
    f.destroy();
  });
});
