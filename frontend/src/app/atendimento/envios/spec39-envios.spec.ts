// Spec 39, envio em massa (D8, D9; CA39.9 e CA39.10): filtro de destinatários por estado e link para a conversa
// (só com a função atendimento_conversas); textos novos (Pausar, "N telefones colados", "Enviar só entre … e …");
// contagem de caracteres por pontos de código (a regra de modulos/atendimento/envio.py: len(texto.strip()) <= 10.000);
// ?numero=ID como filtro inicial da lista de envios. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { Routes } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { DetalheLoteEnvio, EstadoItemEnvio, ItemEnvio, LoteEnvio, Numero } from '../../core/api';
import { Confirmacao } from '../../shared/confirmacao';
import { EnvioDetalhePage } from './envio-detalhe.page';
import { EnvioNovoPage } from './envio-novo.page';
import { EnviosListaPage } from './envios-lista.page';
import { bombear, comoUsuario, el, limparBed, prepararBed, texto } from '../../test/spec39';

const BASE = '/api/atendimento/envios';
let http: HttpTestingController;

beforeEach(() => {
  http = prepararBed({
    extra: [{ provide: Confirmacao, useValue: { perguntar: vi.fn(() => of(true)) } }],
    rotas: [
      { path: 'atendimento/envios', component: EnviosListaPage },
      { path: '**', component: EnviosListaPage },
    ] as Routes,
  });
});
afterEach(() => limparBed());

function item(ordem: number, estado: EstadoItemEnvio, extra: Partial<ItemEnvio> = {}): ItemEnvio {
  return {
    ordem,
    telefone: `55119000000${String(ordem).padStart(2, '0')}`,
    estado,
    motivo: null,
    tentativas: 0,
    conversa_id: null,
    enviado_em: null,
    ...extra,
  };
}

function detalhe(itens: ItemEnvio[], extra: Partial<DetalheLoteEnvio> = {}): DetalheLoteEnvio {
  return {
    id: 5, numero_id: 1, numero_apelido: 'João - Vendas', nome: 'Promo de outubro', estado: 'em_andamento',
    pausa_motivo: null, proximo_envio_em: '2026-10-25T10:15:30', intervalo_min_s: 30, intervalo_max_s: 200,
    janela_inicio: '08:00', janela_fim: '20:00', falhas_seguidas: 0, login: 'maria', criado_em: '2026-10-25T09:00:00',
    encerrado_em: null, total: itens.length, contagens: {}, texto: 'Olá!', itens, proxima_pagina: null, ...extra,
  } as DetalheLoteEnvio;
}

const ITENS = [
  item(0, 'enviado', { conversa_id: 4, enviado_em: '2026-10-25T09:10:00' }),
  item(1, 'falhou', { motivo: 'erro_envio', conversa_id: 9 }),
  item(2, 'falhou', { motivo: 'erro_envio' }),
  item(3, 'pulado', { motivo: 'sem_whatsapp' }),
  item(4, 'pendente'),
  item(5, 'enviado', { conversa_id: 6, enviado_em: '2026-10-25T09:11:00' }),
  item(6, 'incerto'),
  item(7, 'cancelado'),
];

async function abrirDetalhe(d = detalhe(ITENS)): Promise<ComponentFixture<EnvioDetalhePage>> {
  const f = TestBed.createComponent(EnvioDetalhePage);
  f.componentRef.setInput('id', '5');
  await bombear(f, 1);
  http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/5`).flush(d);
  await bombear(f);
  return f;
}

const linhas = (f: ComponentFixture<unknown>) =>
  Array.from(el(f).querySelectorAll<HTMLElement>('tbody tr[data-item]')).map((tr) => Number(tr.getAttribute('data-item')));
const filtro = (f: ComponentFixture<unknown>, v: string) => el(f).querySelector<HTMLButtonElement>(`[data-filtro-item="${v}"]`)!;
const marcado = (f: ComponentFixture<unknown>) =>
  Array.from(el(f).querySelectorAll<HTMLButtonElement>('[data-filtro-item]'))
    .filter((b) => b.getAttribute('aria-pressed') === 'true')
    .map(texto);

describe('CA39.9 detalhe do envio: filtro dos destinatários', () => {
  it('CA39.9 os quatro filtros existem com os rótulos da spec; "Todos" vem marcado e mostra todos os itens', async () => {
    const f = await abrirDetalhe();
    expect(Array.from(el(f).querySelectorAll('[data-filtro-item]')).map(texto)).toEqual([
      'Todos',
      'Só falhas',
      'Pulados',
      'Enviados',
    ]);
    expect(marcado(f)).toEqual(['Todos']);
    expect(linhas(f)).toEqual([0, 1, 2, 3, 4, 5, 6, 7]);
  });

  it('CA39.9 "Só falhas" mostra só os itens que falharam', async () => {
    const f = await abrirDetalhe();
    filtro(f, 'falhou').click();
    await bombear(f);
    expect(linhas(f)).toEqual([1, 2]);
    expect(marcado(f)).toEqual(['Só falhas']);
  });

  it('CA39.9 "Pulados" e "Enviados" filtram cada um pelo seu estado; voltar a "Todos" devolve tudo', async () => {
    const f = await abrirDetalhe();
    filtro(f, 'pulado').click();
    await bombear(f);
    expect(linhas(f)).toEqual([3]);
    filtro(f, 'enviado').click();
    await bombear(f);
    expect(linhas(f)).toEqual([0, 5]);
    filtro(f, 'todos').click();
    await bombear(f);
    expect(linhas(f)).toHaveLength(8);
  });

  it('CA39.9 filtro sem nenhum item: linha "Nenhum destinatário neste filtro." (sem tabela quebrada)', async () => {
    const f = await abrirDetalhe(detalhe([item(0, 'enviado'), item(1, 'pendente')]));
    filtro(f, 'falhou').click();
    await bombear(f);
    expect(linhas(f)).toEqual([]);
    expect(texto(el(f).querySelector('[data-sem-itens]'))).toBe('Nenhum destinatário neste filtro.');
  });

  it('CA39.9 lote sem nenhum item: a tela abre e o filtro não quebra', async () => {
    const f = await abrirDetalhe(detalhe([]));
    filtro(f, 'falhou').click();
    await bombear(f);
    expect(linhas(f)).toEqual([]);
  });

  it('CA39.9 a atualização automática (10 s) mantém o filtro escolhido', async () => {
    const f = await abrirDetalhe();
    filtro(f, 'falhou').click();
    await bombear(f);
    vi.advanceTimersByTime(10_000);
    http.expectOne((r) => r.method === 'GET' && r.url === `${BASE}/5`).flush(detalhe(ITENS));
    await bombear(f);
    expect(marcado(f)).toEqual(['Só falhas']);
    expect(linhas(f)).toEqual([1, 2]);
  });

  it('CA39.9 "Ver conversa" só nos itens com conversa_id, apontando para /atendimento/:id', async () => {
    const f = await abrirDetalhe();
    const links = Array.from(el(f).querySelectorAll<HTMLAnchorElement>('[data-ver-conversa]'));
    expect(links.map((a) => a.getAttribute('href'))).toEqual(['/atendimento/4', '/atendimento/9', '/atendimento/6']);
    expect(links.map(texto)).toEqual(['Ver conversa', 'Ver conversa', 'Ver conversa']);
    const semConversa = el(f).querySelector('tbody tr[data-item="2"]')!;
    expect(semConversa.querySelector('a')).toBeNull();
  });

  it('CA39.9 o link também aparece com o filtro "Só falhas" (a coluna acompanha as linhas filtradas)', async () => {
    const f = await abrirDetalhe();
    filtro(f, 'falhou').click();
    await bombear(f);
    expect(Array.from(el(f).querySelectorAll<HTMLAnchorElement>('[data-ver-conversa]')).map((a) => a.getAttribute('href'))).toEqual([
      '/atendimento/9',
    ]);
  });

  it('CA39.9 sem a função atendimento_conversas, nenhum "Ver conversa" (a rota exigiria a permissão)', async () => {
    comoUsuario({ atendimento_envio_massa: 'editar' });
    const f = await abrirDetalhe();
    expect(el(f).querySelectorAll('[data-ver-conversa]')).toHaveLength(0);
    expect(linhas(f)).toHaveLength(8);
  });

  it('CA39.9 com atendimento_conversas "ver" o link aparece', async () => {
    comoUsuario({ atendimento_envio_massa: 'ver', atendimento_conversas: 'ver' });
    const f = await abrirDetalhe();
    expect(el(f).querySelectorAll('[data-ver-conversa]')).toHaveLength(3);
  });

  it('CA39.9 "Pausar" ganha a explicação "O lote para depois da mensagem em curso e retoma de onde parou"', async () => {
    const f = await abrirDetalhe();
    expect(texto(el(f).querySelector('[data-explica-pausar]'))).toBe(
      'O lote para depois da mensagem em curso e retoma de onde parou',
    );
    expect(el(f).querySelector('[data-pausar]')).not.toBeNull();
  });

  it('CA39.9 pausado: aparece "Retomar" e a explicação do Pausar some', async () => {
    const f = await abrirDetalhe(detalhe(ITENS, { estado: 'pausado' }));
    expect(el(f).querySelector('[data-retomar]')).not.toBeNull();
    expect(el(f).querySelector('[data-explica-pausar]')).toBeNull();
  });
});

const numero = (id: number, apelido: string): Numero =>
  ({ id, instancia: `atend-${id}`, apelido, telefone: null, status: 'conectado', status_em: null, principal: false, ativo: true, destino_padrao: null, conversas: 0 }) as Numero;

async function abrirNovo(): Promise<ComponentFixture<EnvioNovoPage>> {
  const f = TestBed.createComponent(EnvioNovoPage);
  await bombear(f, 1);
  http.expectOne('/api/numeros').flush([numero(1, 'João - Vendas'), numero(2, 'Maria - Suporte')]);
  await bombear(f);
  return f;
}

const digitar = async (f: ComponentFixture<unknown>, seletor: string, valor: string) => {
  const c = el(f).querySelector<HTMLInputElement | HTMLTextAreaElement>(seletor)!;
  c.value = valor;
  c.dispatchEvent(new Event('input'));
  await bombear(f, 1);
};

describe('CA39.9 novo envio: os textos da D8', () => {
  it('CA39.9 a contagem diz "N telefones colados" (singular com 1, plural com 0 e 2)', async () => {
    const f = await abrirNovo();
    const contagem = () => texto(el(f).querySelector('[data-contagem-valores]'));
    expect(contagem()).toBe('0 telefones colados');
    await digitar(f, '#novo-colado', '5511900000001');
    expect(contagem()).toBe('1 telefone colado');
    await digitar(f, '#novo-colado', '5511900000001\n5511900000002');
    expect(contagem()).toBe('2 telefones colados');
    expect(el(f).textContent).not.toContain('valor(es)');
  });

  it('CA39.9 a janela diz "Enviar só entre … e …" e não "Janela: início/fim"; os campos continuam ligados aos rótulos', async () => {
    const f = await abrirNovo();
    const rotulo = (id: string) => texto(el(f).querySelector(`label[for="${id}"]`));
    expect(rotulo('novo-inicio')).toBe('Enviar só entre');
    expect(rotulo('novo-fim')).toMatch(/^e\b/);
    expect(el(f).textContent).not.toContain('Janela: início');
    expect(el(f).textContent).not.toContain('Janela: fim');
    expect(el(f).querySelector('#novo-inicio')).not.toBeNull();
    expect(el(f).querySelector('#novo-fim')).not.toBeNull();
  });
});

describe('CA39.10 contagem de caracteres no envio em massa (a mesma regra da conversa e do servidor)', () => {
  const contador = (f: ComponentFixture<unknown>) => texto(el(f).querySelector('[data-contador]'));
  const invalido = (f: ComponentFixture<unknown>) => el(f).querySelector('#novo-texto-erro') !== null;

  const casos: [string, string, number][] = [
    ['emoji simples', '😀😀😀', 3],
    ['família com ZWJ', '👨‍👩‍👧', 5],
    ['bandeira', '🇧🇷', 2],
    ['e + acento combinante', 'é', 2],
    ['acentos e RTL', 'ação مرحبا', 10],
  ];
  for (const [nome, valor, esperado] of casos) {
    it(`CA39.10 ${nome}: ${esperado}/10000, igual ao da conversa e ao len() do servidor`, async () => {
      const f = await abrirNovo();
      await digitar(f, '#novo-texto', valor);
      expect(contador(f)).toBe(`${esperado}/10000`);
    });
  }

  it('CA39.10 10.000 emojis cabem (20.000 unidades UTF-16): 10000/10000 e sem erro', async () => {
    const f = await abrirNovo();
    await digitar(f, '#novo-texto', '😀'.repeat(10000));
    expect(contador(f)).toBe('10000/10000');
    expect(invalido(f)).toBe(false);
  });

  it('CA39.10 10.001 emojis passam do limite: mensagem de erro de tamanho', async () => {
    const f = await abrirNovo();
    await digitar(f, '#novo-texto', '😀'.repeat(10001));
    expect(contador(f)).toBe('10001/10000');
    expect(texto(el(f).querySelector('#novo-texto-erro'))).toBe('A mensagem passa de 10000 caracteres.');
  });

  it('CA39.10 só espaços: "Escreva a mensagem."', async () => {
    const f = await abrirNovo();
    await digitar(f, '#novo-texto', '   \n ');
    expect(texto(el(f).querySelector('#novo-texto-erro'))).toBe('Escreva a mensagem.');
  });

  it('CA39.10 o servidor faz strip() do Python: 10.000 letras + U+0085 (NEL) são aceitas e contam 10000', async () => {
    const f = await abrirNovo();
    await digitar(f, '#novo-texto', 'a'.repeat(10000) + '\u0085');
    expect(contador(f)).toBe('10000/10000');
    expect(invalido(f)).toBe(false);
  });

  it('CA39.10 o servidor NÃO tira U+FEFF: 10.000 letras + BOM são 10001 e o servidor recusa; o painel deve avisar', async () => {
    const f = await abrirNovo();
    await digitar(f, '#novo-texto', 'a'.repeat(10000) + '﻿');
    expect(contador(f)).toBe('10001/10000');
    expect(invalido(f)).toBe(true);
  });
});

const lote = (id: number, numeroId: number, apelido: string): LoteEnvio =>
  ({
    id, numero_id: numeroId, numero_apelido: apelido, nome: `Lote ${id}`, estado: 'concluido', pausa_motivo: null,
    proximo_envio_em: null, intervalo_min_s: 30, intervalo_max_s: 200, janela_inicio: '08:00', janela_fim: '20:00',
    falhas_seguidas: 0, login: 'master', criado_em: '2026-10-25T09:00:00', encerrado_em: null, total: 3, contagens: {},
  }) as LoteEnvio;

describe('?numero=ID nos Envios', () => {
  const abrirLista = async (url: string, lotes: LoteEnvio[]): Promise<ComponentFixture<unknown>> => {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl(url);
    const r: TestRequest = http.expectOne((x) => x.method === 'GET' && x.url === BASE);
    r.flush(lotes);
    const f = h.fixture as ComponentFixture<unknown>;
    await bombear(f);
    return f;
  };
  const ids = (f: ComponentFixture<unknown>) =>
    Array.from(el(f).querySelectorAll('tbody tr[data-lote]')).map((tr) => Number(tr.getAttribute('data-lote')));
  const lotes = [lote(1, 1, 'João - Vendas'), lote(2, 2, 'Maria - Suporte'), lote(3, 1, 'João - Vendas')];

  it('?numero=1 mostra só os lotes do número 1, com a marca "Só o número João - Vendas" e "Ver todos"', async () => {
    const f = await abrirLista('/atendimento/envios?numero=1', lotes);
    expect(ids(f)).toEqual([1, 3]);
    expect(texto(el(f).querySelector('[data-filtro-numero]'))).toContain('Só o número João - Vendas');
    el(f).querySelector<HTMLAnchorElement>('[data-filtro-numero] a')!.click();
    await bombear(f);
    expect(ids(f)).toEqual([1, 2, 3]);
  });

  it('sem ?numero mostra todos e nenhuma marca', async () => {
    const f = await abrirLista('/atendimento/envios', lotes);
    expect(ids(f)).toEqual([1, 2, 3]);
    expect(el(f).querySelector('[data-filtro-numero]')).toBeNull();
  });

  it('?numero de um número sem envios: estado vazio do número, com "Ver todos os envios"', async () => {
    const f = await abrirLista('/atendimento/envios?numero=9', lotes);
    expect(ids(f)).toEqual([]);
    expect(texto(el(f).querySelector('[data-vazio-numero]'))).toContain('Nenhum envio pelo número');
  });

  for (const ruim of ['abc', '0', '-1', '2.5', '']) {
    it(`?numero=${JSON.stringify(ruim)} é ignorado: mostra todos`, async () => {
      const f = await abrirLista(`/atendimento/envios?numero=${encodeURIComponent(ruim)}`, lotes);
      expect(ids(f)).toEqual([1, 2, 3]);
    });
  }

  it('lista de envios vazia com ?numero: mostra um estado vazio (do número ou geral), sem quebrar', async () => {
    const f = await abrirLista('/atendimento/envios?numero=1', []);
    expect(el(f).querySelector('[data-vazio], [data-vazio-numero]')).not.toBeNull();
    expect(ids(f)).toEqual([]);
  });
});
