// Spec 05 (painel): tela "Modo sombra" (SombraPage + SombraService). Cartões com as mensagens do
// cliente, o que a empresa faria (responder, não responder, transferir ou falha, em tag) e o
// que o colaborador respondeu (spec 21: bolhas e tags do design system); avaliação Boa/Aceitável/Ruim com nota; filtros, resumo, paginação e
// respostas atrasadas. API sempre simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from '../app.routes';
import { Numero, ResumoSugestoes, Sugestao } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { Avisos } from '../shared/avisos';
import { SombraPage } from './sombra.page';
import { FILTRO_SOMBRA_VAZIO, PAGINA_SUGESTOES, SombraService } from './sombra.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/sugestoes';

function sugestao(id: number, extra: Partial<Sugestao> = {}): Sugestao {
  return {
    id,
    conversa_id: 10 + id,
    numero_id: 2,
    numero_apelido: 'João - Vendas',
    nome_cliente: `Cliente ${id}`,
    telefone: '5542999990001',
    mensagens_cliente: ['quero ver meu pedido'],
    acao: 'responder',
    mensagens: ['Olá! Já vejo isso.'],
    motivo: null,
    mensagem_cliente: null,
    erro: null,
    http_status: 200,
    duracao_ms: 4200,
    iniciado_em: '2026-10-16T14:30:00',
    concluido_em: '2026-10-16T14:30:04',
    resposta_atendente: null,
    respondida_em: null,
    avaliacao: null,
    avaliacao_nota: null,
    ...extra,
  };
}

function resumo(extra: Partial<ResumoSugestoes> = {}): ResumoSugestoes {
  return {
    total: 120,
    responder: 90,
    nao_responder: 10,
    transferir: 12,
    falhas: 8,
    avaliadas: 80,
    boa: 50,
    aceitavel: 20,
    ruim: 10,
    duracao_media_ms: 4200,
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
  return http.match((r) => r.method === 'GET' && r.url === BASE);
}

function pedidoLista(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === BASE);
}

function pedidoResumo(): TestRequest {
  return http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/resumo`);
}

async function abrir(lista: Sugestao[] = [sugestao(1)], r: ResumoSugestoes | null = resumo()) {
  const f = TestBed.createComponent(SombraPage);
  await bombear(f);
  http.match((x) => x.url === '/api/numeros').forEach((x) => x.flush([numero(2, 'João - Vendas'), numero(3, 'Maria 🌸')]));
  pedidoLista().flush(lista);
  const rr = pedidoResumo();
  if (r) rr.flush(r);
  else rr.flush({ detail: 'erro' }, { status: 500, statusText: 'x' });
  await bombear(f);
  return f;
}

function cartoes(f: ComponentFixture<unknown>): HTMLElement[] {
  return Array.from(el(f).querySelectorAll<HTMLElement>('ul[aria-label="Sugestões"] > li > article'));
}

// Spec 21: as mensagens de cada coluna estão em app-bolha-mensagem.
function bolhas(dentro: ParentNode): string[] {
  return Array.from(dentro.querySelectorAll('app-bolha-mensagem .bolha-mensagem__conteudo')).map(texto);
}

// A referência abaixo do valor do KPI (spec 21: um otz-kpi por número).
function referencia(f: ComponentFixture<unknown>, chave: string): string {
  const kpi = el(f).querySelector('[data-resumo="' + chave + '"]')?.closest('.otz-kpi');
  return texto(kpi?.querySelector('.otz-kpi__referencia'));
}

function coluna(c: HTMLElement, nome: 'cliente' | 'empresa' | 'atendente'): HTMLElement {
  return c.querySelector<HTMLElement>(`[data-coluna="${nome}"]`)!;
}

function botaoEm(dentro: ParentNode, rotulo: string): HTMLButtonElement {
  const b = Array.from(dentro.querySelectorAll<HTMLButtonElement>('button')).find((x) => texto(x) === rotulo);
  if (!b) throw new Error(`botão "${rotulo}" não encontrado`);
  return b;
}

function escolher(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const s = el(f).querySelector<HTMLSelectElement>(seletor)!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
}

// Spec 21: "Sem avaliação" e "Com erro" são chips (button com aria-pressed), não checkbox.
function marcar(f: ComponentFixture<unknown>, seletor: string, valor: boolean): void {
  const c = el(f).querySelector<HTMLButtonElement>(seletor)!;
  expect(c.tagName).toBe('BUTTON');
  expect(c.getAttribute('aria-pressed')).toBe(String(!valor));
  c.click();
}

function avisos(): string[] {
  return TestBed.inject(Avisos)
    .lista()
    .map((a) => `${a.tipo}|${a.mensagem}`);
}

beforeEach(() => {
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
  // O serviço é root: cada teste começa com o filtro vazio
  TestBed.inject(SombraService).filtro.set(FILTRO_SOMBRA_VAZIO);
});

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 sombra: rota', () => {
  it('atendimento/sombra existe e vem antes de atendimento (senão viraria o :id)', () => {
    const pai = routes.find((r) => r.path === '' && r.children)!;
    const caminhos = pai.children!.map((r) => r.path);
    expect(caminhos).toContain('atendimento/sombra');
    expect(caminhos.indexOf('atendimento/sombra')).toBeLessThan(caminhos.indexOf('atendimento'));
  });
});

describe('Spec 05 sombra: carga e cartões', () => {
  it('pede a primeira página (limite 50) e o resumo, e mostra os totais', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    const lista = pedidoLista();
    expect(lista.request.params.get('limite')).toBe(String(PAGINA_SUGESTOES));
    expect(lista.request.params.keys()).toEqual(['limite']);
    expect(lista.request.headers.get('Authorization')).toBe('Bearer tok');
    lista.flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(texto(el(f).querySelector('[data-resumo="total"]'))).toBe('120');
    expect(texto(el(f).querySelector('[data-resumo="responder"]'))).toBe('90');
    expect(texto(el(f).querySelector('[data-resumo="nao_responder"]'))).toBe('10');
    expect(texto(el(f).querySelector('[data-resumo="transferir"]'))).toBe('12');
    expect(texto(el(f).querySelector('[data-resumo="falhas"]'))).toBe('8');
    expect(texto(el(f).querySelector('[data-resumo="avaliadas"]'))).toBe('80');
    expect(referencia(f, 'avaliadas')).toBe('Boa 50 · Aceitável 20 · Ruim 10');
    expect(texto(el(f).querySelector('[data-resumo="duracao"]'))).toBe('4,2 s');
    f.destroy();
  });

  it('resumo sem duração média e resumo que falha não quebram a tela', async () => {
    let f = await abrir([sugestao(1)], resumo({ total: 0, duracao_media_ms: null }));
    expect(texto(el(f).querySelector('[data-resumo="duracao"]'))).toBe('sem dados');
    f.destroy();
    f = await abrir([sugestao(1)], null);
    expect(el(f).querySelector('section[aria-label="Resumo"]')).toBeNull();
    expect(cartoes(f).length).toBe(1);
    f.destroy();
  });

  it('responder: as mensagens da empresa ao lado do cliente e do atendente', async () => {
    const f = await abrir([
      sugestao(1, {
        mensagens_cliente: ['Oi 😀', 'quero o *status*'],
        mensagens: ['Olá, Maria!', 'Me diga o CPF'],
        resposta_atendente: 'Oi Maria, um instante',
      }),
    ]);
    const [c] = cartoes(f);
    expect(bolhas(coluna(c, 'cliente'))).toEqual(['Oi 😀', 'quero o *status*']);
    expect(bolhas(coluna(c, 'empresa'))).toEqual(['Olá, Maria!', 'Me diga o CPF']);
    expect(texto(coluna(c, 'empresa'))).toContain('em 4,2 s');
    expect(texto(coluna(c, 'atendente'))).toContain('Oi Maria, um instante');
    expect(texto(c.querySelector('header'))).toContain('Cliente 1');
    expect(texto(c.querySelector('header'))).toContain('42 99999-0001');
    expect(texto(c.querySelector('header'))).toContain('João - Vendas');
    expect(c.querySelector('a[href="/atendimento/11"]')).not.toBeNull();
    f.destroy();
  });

  it('não responderia, transferiria (com e sem mensagem ao cliente) e falha em tag', async () => {
    const f = await abrir([
      sugestao(4, { acao: 'nao_responder', mensagens: [], motivo: 'pedido de dado sensível' }),
      sugestao(3, { acao: 'transferir', mensagens: [], motivo: 'quer cancelar', mensagem_cliente: 'Vou chamar alguém' }),
      sugestao(2, { acao: 'transferir', mensagens: [], motivo: '(sem motivo)' }),
      sugestao(1, { acao: null, mensagens: [], erro: 'http_5xx', http_status: 503, duracao_ms: null }),
    ]);
    const [nao, transf, transfSem, falha] = cartoes(f);
    const tag = (c: HTMLElement) => coluna(c, 'empresa').querySelector<HTMLElement>('.otz-tag')!;
    const paragrafos = (c: HTMLElement) => Array.from(coluna(c, 'empresa').querySelectorAll('p')).map(texto);
    expect(texto(tag(nao))).toBe('Não responderia');
    expect(paragrafos(nao)).toContain('Motivo: pedido de dado sensível');
    expect(texto(tag(transf))).toBe('Transferiria');
    expect(paragrafos(transf)).toContain('Motivo: quer cancelar');
    expect(bolhas(coluna(transf, 'empresa'))).toEqual(['Vou chamar alguém']);
    expect(texto(tag(transfSem))).toBe('Transferiria');
    expect(paragrafos(transfSem)).toContain('Motivo: (sem motivo)');
    expect(coluna(transfSem, 'empresa').querySelectorAll('app-bolha-mensagem').length).toBe(0);
    const erro = tag(falha);
    expect(texto(erro)).toBe('Falhou');
    expect(erro.classList).toContain('otz-tag--erro');
    expect(erro.querySelector('i.pi[aria-hidden="true"]')).not.toBeNull();
    expect(paragrafos(falha)).toContain('Falhou: http_5xx');
    expect(texto(coluna(falha, 'empresa'))).toContain('HTTP 503');
    f.destroy();
  });

  it('falha sem http_status (timeout) e sem resposta do atendente; mensagens apagadas', async () => {
    const f = await abrir([sugestao(1, { acao: null, mensagens: [], erro: 'timeout', http_status: null, mensagens_cliente: [], nome_cliente: null })]);
    const [c] = cartoes(f);
    expect(texto(coluna(c, 'empresa'))).toContain('Falhou: timeout');
    expect(texto(coluna(c, 'empresa'))).not.toContain('HTTP');
    expect(texto(coluna(c, 'atendente').querySelector('p'))).toBe('Sem resposta do colaborador');
    expect(texto(coluna(c, 'cliente'))).toContain('Mensagens já apagadas');
    expect(texto(c.querySelector('h2'))).toBe('Sem nome');
    f.destroy();
  });

  it('lista vazia sem filtro: diz o que fazer', async () => {
    const f = await abrir([]);
    expect(texto(el(f))).toContain('Nenhuma sugestão ainda');
    expect(texto(el(f))).toContain('configuração do número');
    f.destroy();
  });

  it('500 na lista: mensagem e "Tentar de novo" pede de novo', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    pedidoLista().flush({ detail: 'banco indisponível' }, { status: 500, statusText: 'x' });
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('banco indisponível');
    botaoEm(el(f), 'Tentar de novo').click();
    await bombear(f);
    pedidoLista().flush([sugestao(1)]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(cartoes(f).length).toBe(1);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 sombra: filtros e paginação', () => {
  it('número, ação, sem avaliação e com erro viram parâmetros; o resumo segue o número', async () => {
    const f = await abrir();
    escolher(f, '#sombra-numero', '3');
    await bombear(f);
    let r = pedidoLista();
    expect(r.request.params.get('numero_id')).toBe('3');
    r.flush([]);
    expect(pedidoResumo().request.params.get('numero_id')).toBe('3');
    escolher(f, '#sombra-acao', 'transferir');
    await bombear(f);
    r = pedidoLista();
    expect(r.request.params.get('acao')).toBe('transferir');
    r.flush([]);
    pedidoResumo().flush(resumo());
    marcar(f, '#sombra-sem-avaliacao', true);
    await bombear(f);
    r = pedidoLista();
    expect(r.request.params.get('sem_avaliacao')).toBe('true');
    r.flush([]);
    pedidoResumo().flush(resumo());
    marcar(f, '#sombra-com-erro', true);
    await bombear(f);
    r = pedidoLista();
    expect(r.request.params.get('com_erro')).toBe('true');
    expect(r.request.params.get('numero_id')).toBe('3');
    r.flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    expect(texto(el(f))).toContain('Nenhuma sugestão com esses filtros');
    botaoEm(el(f), 'Limpar filtros').click();
    await bombear(f);
    r = pedidoLista();
    expect(r.request.params.keys()).toEqual(['limite']);
    r.flush([sugestao(1)]);
    pedidoResumo().flush(resumo());
    f.destroy();
  });

  it('ação fora da lista no select vira "todas"', async () => {
    const f = await abrir();
    TestBed.inject(SombraService).filtrar({ acao: 'responder' });
    pedidoLista().flush([]);
    pedidoResumo().flush(resumo());
    await bombear(f);
    escolher(f, '#sombra-acao', '');
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.has('acao')).toBe(false);
    r.flush([]);
    pedidoResumo().flush(resumo());
    f.destroy();
  });

  it('resposta atrasada do filtro anterior é descartada', async () => {
    const f = TestBed.createComponent(SombraPage);
    await bombear(f);
    const primeira = pedidoLista();
    pedidoResumo().flush(resumo());
    TestBed.inject(SombraService).filtrar({ comErro: true });
    await bombear(f);
    const segunda = pedidosLista().find((x) => x.request.params.get('com_erro') === 'true')!;
    pedidoResumo().flush(resumo());
    segunda.flush([sugestao(2, { acao: null, erro: 'timeout', mensagens: [] })]);
    primeira.flush([sugestao(1)]);
    await bombear(f);
    expect(cartoes(f).length).toBe(1);
    expect(texto(cartoes(f)[0])).toContain('Falhou: timeout');
    f.destroy();
  });

  it('página cheia mostra "Carregar mais", que pede antes_de do último e acrescenta', async () => {
    const pagina = Array.from({ length: PAGINA_SUGESTOES }, (_, i) => sugestao(200 - i));
    const f = await abrir(pagina);
    expect(cartoes(f).length).toBe(PAGINA_SUGESTOES);
    botaoEm(el(f), 'Carregar mais').click();
    await bombear(f);
    const r = pedidoLista();
    expect(r.request.params.get('antes_de')).toBe(String(200 - PAGINA_SUGESTOES + 1));
    r.flush([sugestao(5), sugestao(4)]);
    await bombear(f);
    expect(cartoes(f).length).toBe(PAGINA_SUGESTOES + 2);
    expect(Array.from(el(f).querySelectorAll('button')).some((b) => texto(b) === 'Carregar mais')).toBe(false);
    f.destroy();
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 05 sombra: avaliação', () => {
  it('Boa: POST com nota nula, aplica a resposta (aria-pressed), recarrega o resumo e avisa', async () => {
    const f = await abrir();
    const [c] = cartoes(f);
    const boa = botaoEm(c, 'Boa');
    expect(boa.getAttribute('aria-pressed')).toBe('false');
    boa.click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === `${BASE}/1/avaliacao`);
    expect(r.request.body).toEqual({ avaliacao: 'boa', nota: null });
    expect(botaoEm(cartoes(f)[0], 'Ruim').disabled).toBe(true);
    r.flush(sugestao(1, { avaliacao: 'boa' }));
    await bombear(f);
    pedidoResumo().flush(resumo({ avaliadas: 81, boa: 51 }));
    await bombear(f);
    expect(botaoEm(cartoes(f)[0], 'Boa').getAttribute('aria-pressed')).toBe('true');
    expect(botaoEm(cartoes(f)[0], 'Ruim').disabled).toBe(false);
    expect(texto(el(f).querySelector('[data-resumo="avaliadas"]'))).toBe('81');
    expect(referencia(f, 'avaliadas')).toBe('Boa 51 · Aceitável 20 · Ruim 10');
    expect(avisos()).toContain('sucesso|Avaliação gravada: Boa.');
    f.destroy();
  });

  it('nota digitada (com emoji) vai aparada junto com a avaliação', async () => {
    const f = await abrir([sugestao(7, { avaliacao: 'boa', avaliacao_nota: 'antiga' })]);
    const campo = el(f).querySelector<HTMLInputElement>('#sugestao-7-nota')!;
    expect(campo.value).toBe('antiga');
    expect(el(f).querySelector('label[for="sugestao-7-nota"]')).not.toBeNull();
    campo.value = '  faltou pedir o CEP 📮  ';
    campo.dispatchEvent(new Event('input'));
    await bombear(f);
    botaoEm(cartoes(f)[0], 'Aceitável').click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST');
    expect(r.request.body).toEqual({ avaliacao: 'aceitavel', nota: 'faltou pedir o CEP 📮' });
    r.flush(sugestao(7, { avaliacao: 'aceitavel', avaliacao_nota: 'faltou pedir o CEP 📮' }));
    await bombear(f);
    pedidoResumo().flush(resumo());
    f.destroy();
  });

  it('nota acima de 1.000 caracteres: erro e botões desabilitados', async () => {
    const f = await abrir();
    const campo = el(f).querySelector<HTMLInputElement>('#sugestao-1-nota')!;
    campo.value = 'x'.repeat(1001);
    campo.dispatchEvent(new Event('input'));
    await bombear(f);
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    expect(texto(el(f).querySelector('#sugestao-1-nota-ajuda'))).toContain('1000');
    expect(botaoEm(cartoes(f)[0], 'Boa').disabled).toBe(true);
    http.expectNone((x) => x.method === 'POST');
    f.destroy();
  });

  it('duplo clique: um POST só', async () => {
    const f = await abrir();
    botaoEm(cartoes(f)[0], 'Ruim').click();
    botaoEm(cartoes(f)[0], 'Ruim').click();
    await bombear(f);
    expect(http.match((x) => x.method === 'POST').length).toBe(1);
    f.destroy();
  });

  it('erro ao avaliar: aviso com o detail e os botões voltam', async () => {
    const f = await abrir();
    botaoEm(cartoes(f)[0], 'Boa').click();
    await bombear(f);
    http.expectOne((x) => x.method === 'POST').flush({ detail: 'Sugestão não encontrada' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(avisos()).toContain('erro|Sugestão não encontrada');
    expect(botaoEm(cartoes(f)[0], 'Boa').disabled).toBe(false);
    expect(botaoEm(cartoes(f)[0], 'Boa').getAttribute('aria-pressed')).toBe('false');
    f.destroy();
  });
});
