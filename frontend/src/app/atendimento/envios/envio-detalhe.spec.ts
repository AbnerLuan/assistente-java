// QA da spec 26 (painel), CA26.15: detalhe do envio em massa (progresso, ações, itens, atualização a cada 10 s,
// carregando, erro, paginação). API simulada; só o setInterval é falso. Dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { DetalheLoteEnvio, Eu, ItemEnvio } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { Avisos } from '../../shared/avisos';
import { Confirmacao } from '../../shared/confirmacao';
import { EnvioDetalhePage } from './envio-detalhe.page';
import { ERRO_ENVIO, INTERVALO_ENVIO_MS } from './envios.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/envios';
let http: HttpTestingController;
let resposta: boolean;
let perguntas: { titulo: string; mensagem: string; perigo?: boolean }[];

function item(ordem: number, extra: Partial<ItemEnvio> = {}): ItemEnvio {
  return {
    ordem, telefone: `55119000000${String(ordem).padStart(2, '0')}`, estado: 'pendente', motivo: null, tentativas: 0,
    conversa_id: null, enviado_em: null, ...extra,
  };
}

function detalhe(extra: Partial<DetalheLoteEnvio> = {}): DetalheLoteEnvio {
  return {
    id: 5, numero_id: 1, numero_apelido: 'João - Vendas', nome: 'Promo de outubro', estado: 'em_andamento',
    pausa_motivo: null, proximo_envio_em: '2026-10-25T10:15:30', intervalo_min_s: 30, intervalo_max_s: 200,
    janela_inicio: '08:00', janela_fim: '20:00', falhas_seguidas: 0, login: 'maria', criado_em: '2026-10-25T09:00:00',
    encerrado_em: null, total: 4, contagens: { enviado: 1, pulado: 1, pendente: 2 }, texto: 'Olá, MARCA26DETALHE!',
    itens: [
      item(0, { estado: 'enviado', enviado_em: '2026-10-25T09:10:00', conversa_id: 4 }),
      item(1, { estado: 'pulado', motivo: 'sem_whatsapp' }),
      item(2),
      item(3),
    ],
    proxima_pagina: null,
    ...extra,
  };
}

function comoEu(nivel: 'ver' | 'editar' | null): void {
  TestBed.inject(EuService).eu.set(
    nivel === null
      ? { tipo: 'master', id: null, login: null, nome: 'Admin', trocar_senha: false, permissoes: {} }
      : ({ tipo: 'usuario', id: 7, login: 'maria', nome: 'Maria', trocar_senha: false, permissoes: { atendimento_envio_massa: nivel } } as Eu),
  );
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function txt(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

async function bombear(f: ComponentFixture<unknown>, vezes = 3): Promise<void> {
  for (let i = 0; i < vezes; i++) {
    f.detectChanges();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function gets(): TestRequest[] {
  return http.match((r) => r.method === 'GET' && r.url === `${BASE}/5`);
}

async function abrir(d: DetalheLoteEnvio = detalhe(), id = '5'): Promise<ComponentFixture<EnvioDetalhePage>> {
  const f = TestBed.createComponent(EnvioDetalhePage);
  f.componentRef.setInput('id', id);
  await bombear(f, 1);
  const r = gets();
  expect(r.length).toBe(1);
  expect(r[0].request.params.get('limite')).toBe('200');
  expect(r[0].request.params.get('depois_de')).toBe('-1');
  r[0].flush(d);
  await bombear(f);
  return f;
}

function botao(f: ComponentFixture<unknown>, marca: string): HTMLButtonElement | null {
  return el(f).querySelector<HTMLButtonElement>(`[${marca}]`);
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  resposta = true;
  perguntas = [];
  const confirmacao = {
    perguntar: vi.fn((p: { titulo: string; mensagem: string; perigo?: boolean }): Observable<boolean> => {
      perguntas.push(p);
      return of(resposta);
    }),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: Confirmacao, useValue: confirmacao },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  comoEu('editar');
});

afterEach(() => {
  http.verify();
  vi.useRealTimers();
  vi.restoreAllMocks();
});

describe('CA26.15 detalhe: o que mostra', () => {
  it('carregando mostra o estado ocupado', async () => {
    const f = TestBed.createComponent(EnvioDetalhePage);
    f.componentRef.setInput('id', '5');
    await bombear(f, 1);
    expect(el(f).querySelector('[aria-busy="true"]')).not.toBeNull();
    expect(txt(el(f))).toContain('Carregando o envio');
    gets()[0].flush(detalhe());
  });

  it('título, quem criou, estado com texto e ícone, progresso e contagens por estado', async () => {
    const f = await abrir();
    expect(txt(el(f).querySelector('h1'))).toBe('Promo de outubro');
    expect(txt(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toContain('João - Vendas');
    expect(txt(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toContain('maria');
    expect(txt(el(f).querySelector('[data-estado-lote]'))).toBe('Em andamento');
    expect(el(f).querySelector('[data-estado-lote] i.pi')).not.toBeNull();
    const barra = el(f).querySelector<HTMLProgressElement>('[data-barra]')!;
    expect(barra.max).toBe(4);
    expect(barra.value).toBe(2);
    expect(txt(el(f).querySelector('[data-progresso]'))).toBe('2 de 4 com desfecho');
    expect(txt(el(f).querySelector('[data-contagem="enviado"]'))).toContain('1');
    expect(txt(el(f).querySelector('[data-contagem="pendente"]'))).toContain('2');
    expect(txt(el(f).querySelector('[data-contagem="pulado"]'))).toContain('1');
    expect(el(f).querySelector('[data-contagem="falhou"]')).toBeNull();
  });

  it('sem nome o título é "Envio em massa"', async () => {
    const f = await abrir(detalhe({ nome: null }));
    expect(txt(el(f).querySelector('h1'))).toBe('Envio em massa');
  });

  it('a mensagem aparece como texto, com HTML sem executar', async () => {
    const f = await abrir(detalhe({ texto: '<script>x()</script> <b>oi</b>' }));
    expect(el(f).querySelector('[data-texto] b')).toBeNull();
    expect(txt(el(f).querySelector('[data-texto]'))).toBe('<script>x()</script> <b>oi</b>');
  });

  it('próximo envio, intervalo e janela só em andamento', async () => {
    const f = await abrir();
    const proximo = txt(el(f).querySelector('[data-proximo]'));
    expect(proximo).toContain('25/10 10:15:30');
    expect(proximo).toContain('30 a 200 s');
    expect(proximo).toContain('08:00');
    f.destroy();
    for (const estado of ['pausado', 'concluido', 'cancelado'] as const) {
      const g = TestBed.createComponent(EnvioDetalhePage);
      g.componentRef.setInput('id', '5');
      await bombear(g, 1);
      gets()[0].flush(detalhe({ estado }));
      await bombear(g);
      expect(el(g).querySelector('[data-proximo]'), estado).toBeNull();
      g.destroy();
    }
  });

  it.each([
    ['manual', 'Pausado por uma pessoa.'],
    ['numero_desconectado', 'O número desconectou. Reconecte o número e retome.'],
    ['falhas_seguidas', 'Cinco envios seguidos falharam. Confira o número e retome.'],
    ['qualquer_outro', 'Envio pausado.'],
    ['__proto__', 'Envio pausado.'],
  ])('motivo da pausa %s em texto', async (motivo, esperado) => {
    const f = await abrir(detalhe({ estado: 'pausado', pausa_motivo: motivo }));
    expect(txt(el(f).querySelector('[data-pausa]'))).toBe(esperado);
  });

  it('pausado sem motivo e em andamento não mostram o quadro de pausa', async () => {
    const f = await abrir(detalhe({ estado: 'pausado', pausa_motivo: null }));
    expect(el(f).querySelector('[data-pausa]')).toBeNull();
  });

  it('tabela de itens: telefone formatado, estado em texto, motivo em texto, horário do envio', async () => {
    const f = await abrir();
    const linhas = Array.from(el(f).querySelectorAll('[data-item]'));
    expect(linhas.length).toBe(4);
    expect(txt(linhas[0])).toContain('11 90000-0000');
    expect(txt(linhas[0])).toContain('Enviado');
    expect(txt(linhas[0])).toContain('25/10 09:10:00');
    expect(txt(linhas[1])).toContain('Pulado');
    expect(txt(linhas[1])).toContain('o telefone não tem WhatsApp');
    expect(txt(linhas[2])).toContain('Pendente');
    expect(linhas[2].querySelector('time')).toBeNull();
    for (const l of linhas) expect(l.querySelector('i.pi')).not.toBeNull();
  });

  it.each([
    ['bloqueado', 'contato bloqueado neste número'],
    ['silenciada', 'conversa silenciada'],
    ['tentativas', 'sem conexão após 3 tentativas'],
    ['recusado', 'o WhatsApp recusou o envio'],
    ['interrompido', 'o bot reiniciou no meio do envio; confira no celular (não é refeito)'],
    ['cancelado', 'o envio foi cancelado'],
    ['conversa_indisponivel', 'a conversa deste telefone não aceita envio'],
    ['texto da Evolution 500 com 5511900000099', ''],
    ['__proto__', ''],
  ])('motivo do item %s', async (motivo, esperado) => {
    const f = await abrir(detalhe({ itens: [item(0, { estado: 'falhou', motivo })], total: 1, contagens: { falhou: 1 } }));
    const celulas = el(f).querySelectorAll('[data-item="0"] td');
    expect(txt(celulas[2])).toBe(esperado);
  });

  it('estado de item desconhecido aparece como veio', async () => {
    const f = await abrir(detalhe({ itens: [item(0, { estado: 'novo' as never })], total: 1, contagens: {} }));
    expect(txt(el(f).querySelector('[data-item="0"]'))).toContain('novo');
  });

  it('lote com zero itens e contagens vazias não quebra', async () => {
    const f = await abrir(detalhe({ itens: [], total: 0, contagens: {} }));
    expect(el(f).querySelector('[data-barra]')).not.toBeNull();
    expect(txt(el(f).querySelector('[data-progresso]'))).toBe('0 de 0 com desfecho');
    expect(el(f).querySelectorAll('[data-item]').length).toBe(0);
  });
});

describe('CA26.15 detalhe: erro e carga', () => {
  it('erro de carga: mensagem, Tentar de novo e a nova carga', async () => {
    const f = TestBed.createComponent(EnvioDetalhePage);
    f.componentRef.setInput('id', '5');
    await bombear(f, 1);
    gets()[0].flush({ detail: 'lote_nao_encontrado' }, { status: 404, statusText: 'x' });
    await bombear(f);
    expect(txt(el(f).querySelector('[role="alert"]'))).toContain(ERRO_ENVIO['lote_nao_encontrado']);
    Array.from(el(f).querySelectorAll('button')).find((b) => txt(b) === 'Tentar de novo')!.click();
    await bombear(f, 1);
    gets()[0].flush(detalhe());
    await bombear(f);
    expect(txt(el(f).querySelector('h1'))).toBe('Promo de outubro');
  });

  it('id inválido na rota: "Envio não encontrado." sem chamar a API', async () => {
    const f = TestBed.createComponent(EnvioDetalhePage);
    f.componentRef.setInput('id', 'abc');
    await bombear(f);
    expect(txt(el(f))).toContain('Envio não encontrado.');
    http.expectNone((r) => r.url.startsWith(BASE));
  });

  it('mais de 200 itens: pede a página seguinte e junta', async () => {
    const f = TestBed.createComponent(EnvioDetalhePage);
    f.componentRef.setInput('id', '5');
    await bombear(f, 1);
    const primeira = Array.from({ length: 200 }, (_, i) => item(i));
    gets()[0].flush(detalhe({ itens: primeira, total: 250, proxima_pagina: 199, contagens: { pendente: 250 } }));
    await bombear(f, 1);
    const seg = gets();
    expect(seg.length).toBe(1);
    expect(seg[0].request.params.get('depois_de')).toBe('199');
    seg[0].flush(detalhe({ itens: Array.from({ length: 50 }, (_, i) => item(200 + i)), total: 250, proxima_pagina: null }));
    await bombear(f);
    expect(el(f).querySelectorAll('[data-item]').length).toBe(250);
  });

  it('trocar de envio (id novo) descarta o anterior e a resposta atrasada não vale', async () => {
    const f = TestBed.createComponent(EnvioDetalhePage);
    f.componentRef.setInput('id', '5');
    await bombear(f, 1);
    const antigo = gets()[0];
    f.componentRef.setInput('id', '6');
    await bombear(f, 1);
    const novo = http.expectOne((r) => r.url === `${BASE}/6`);
    novo.flush(detalhe({ id: 6, nome: 'Seis' }));
    await bombear(f);
    antigo.flush(detalhe({ id: 5, nome: 'Cinco' }));
    await bombear(f);
    expect(txt(el(f).querySelector('h1'))).toBe('Seis');
  });
});

describe('CA26.15 detalhe: ações', () => {
  it('só vê: nenhum botão de ação', async () => {
    comoEu('ver');
    const f = await abrir();
    expect(botao(f, 'data-pausar')).toBeNull();
    expect(botao(f, 'data-retomar')).toBeNull();
    expect(botao(f, 'data-cancelar')).toBeNull();
  });

  it('editor em andamento: Pausar e Cancelar, sem Retomar', async () => {
    const f = await abrir();
    expect(botao(f, 'data-pausar')).not.toBeNull();
    expect(botao(f, 'data-cancelar')).not.toBeNull();
    expect(botao(f, 'data-retomar')).toBeNull();
  });

  it('editor pausado: Retomar e Cancelar, sem Pausar', async () => {
    const f = await abrir(detalhe({ estado: 'pausado', pausa_motivo: 'manual' }));
    expect(botao(f, 'data-retomar')).not.toBeNull();
    expect(botao(f, 'data-cancelar')).not.toBeNull();
    expect(botao(f, 'data-pausar')).toBeNull();
  });

  it('concluído e cancelado: nenhuma ação', async () => {
    for (const estado of ['concluido', 'cancelado'] as const) {
      const f = await abrir(detalhe({ estado }));
      expect(botao(f, 'data-pausar'), estado).toBeNull();
      expect(botao(f, 'data-retomar'), estado).toBeNull();
      expect(botao(f, 'data-cancelar'), estado).toBeNull();
      f.destroy();
    }
  });

  it('Pausar: POST, aviso de sucesso e recarrega', async () => {
    const f = await abrir();
    botao(f, 'data-pausar')!.click();
    await bombear(f, 1);
    http.expectOne({ method: 'POST', url: `${BASE}/5/pausar` }).flush(detalhe({ estado: 'pausado' }));
    await bombear(f, 1);
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Envio pausado.');
    gets()[0].flush(detalhe({ estado: 'pausado', pausa_motivo: 'manual' }));
    await bombear(f);
    expect(botao(f, 'data-retomar')).not.toBeNull();
    expect(txt(el(f).querySelector('[data-estado-lote]'))).toBe('Pausado');
  });

  it('Retomar: POST e recarrega', async () => {
    const f = await abrir(detalhe({ estado: 'pausado', pausa_motivo: 'numero_desconectado' }));
    botao(f, 'data-retomar')!.click();
    await bombear(f, 1);
    http.expectOne({ method: 'POST', url: `${BASE}/5/retomar` }).flush(detalhe());
    await bombear(f, 1);
    gets()[0].flush(detalhe());
    await bombear(f);
    expect(botao(f, 'data-pausar')).not.toBeNull();
  });

  it('Retomar com o número desconectado (409): mostra a mensagem e recarrega', async () => {
    const f = await abrir(detalhe({ estado: 'pausado', pausa_motivo: 'numero_desconectado' }));
    botao(f, 'data-retomar')!.click();
    await bombear(f, 1);
    http.expectOne({ method: 'POST', url: `${BASE}/5/retomar` }).flush({ detail: 'numero_indisponivel' }, { status: 409, statusText: 'x' });
    await bombear(f, 1);
    gets()[0].flush(detalhe({ estado: 'pausado', pausa_motivo: 'numero_desconectado' }));
    await bombear(f);
    expect(txt(el(f).querySelector('[data-erro-acao]'))).toBe(ERRO_ENVIO['numero_indisponivel']);
  });

  it('transição inválida (409): mensagem traduzida e a tela recarrega para o estado real', async () => {
    const f = await abrir();
    botao(f, 'data-pausar')!.click();
    await bombear(f, 1);
    http.expectOne({ method: 'POST', url: `${BASE}/5/pausar` }).flush({ detail: 'transicao_invalida' }, { status: 409, statusText: 'x' });
    await bombear(f, 1);
    gets()[0].flush(detalhe({ estado: 'concluido' }));
    await bombear(f);
    expect(txt(el(f).querySelector('[data-estado-lote]'))).toBe('Concluído');
    expect(botao(f, 'data-pausar')).toBeNull();
  });

  it('enquanto uma ação está no ar os botões ficam desabilitados e não há segundo POST', async () => {
    const f = await abrir();
    botao(f, 'data-pausar')!.click();
    await bombear(f, 1);
    expect(botao(f, 'data-pausar')!.disabled).toBe(true);
    expect(botao(f, 'data-cancelar')!.disabled).toBe(true);
    botao(f, 'data-pausar')!.click();
    expect(http.match({ method: 'POST', url: `${BASE}/5/pausar` }).length).toBe(1);
  });

  it('Cancelar pede confirmação (perigo); "Voltar" não cancela', async () => {
    const f = await abrir();
    resposta = false;
    botao(f, 'data-cancelar')!.click();
    await bombear(f);
    expect(perguntas.length).toBe(1);
    expect(perguntas[0].titulo).toBe('Cancelar envio');
    expect(perguntas[0].perigo).toBe(true);
    expect(perguntas[0].mensagem).toContain('o envio em curso termina');
    http.expectNone({ method: 'POST', url: `${BASE}/5/cancelar` });
  });

  it('Cancelar confirmado: POST, aviso e recarrega', async () => {
    const f = await abrir();
    botao(f, 'data-cancelar')!.click();
    await bombear(f, 1);
    http.expectOne({ method: 'POST', url: `${BASE}/5/cancelar` }).flush(detalhe({ estado: 'cancelado' }));
    await bombear(f, 1);
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Envio cancelado.');
    gets()[0].flush(detalhe({ estado: 'cancelado', proximo_envio_em: null, itens: [item(0, { estado: 'cancelado', motivo: 'cancelado' })] }));
    await bombear(f);
    expect(botao(f, 'data-cancelar')).toBeNull();
    expect(txt(el(f).querySelector('[data-item="0"]'))).toContain('o envio foi cancelado');
  });
});

describe('CA26.15 detalhe: atualização a cada 10 s', () => {
  it('em andamento recarrega a cada 10 s, sem mostrar "carregando" e mantendo a tela', async () => {
    const f = await abrir();
    expect(INTERVALO_ENVIO_MS).toBe(10_000);
    vi.advanceTimersByTime(9_999);
    expect(gets().length).toBe(0);
    vi.advanceTimersByTime(1);
    const r = gets();
    expect(r.length).toBe(1);
    await bombear(f, 1);
    expect(el(f).querySelector('[aria-busy="true"]')).toBeNull();
    r[0].flush(detalhe({ contagens: { enviado: 3, pendente: 1 } }));
    await bombear(f);
    expect(txt(el(f).querySelector('[data-contagem="enviado"]'))).toContain('3');
    vi.advanceTimersByTime(10_000);
    expect(gets().length).toBe(1);
  });

  it('para de atualizar quando o lote deixa de estar em andamento', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(10_000);
    gets()[0].flush(detalhe({ estado: 'concluido', proximo_envio_em: null }));
    await bombear(f);
    vi.advanceTimersByTime(30_000);
    expect(gets().length).toBe(0);
  });

  it('pausado não atualiza sozinho', async () => {
    await abrir(detalhe({ estado: 'pausado', pausa_motivo: 'manual' }));
    vi.advanceTimersByTime(60_000);
    expect(gets().length).toBe(0);
  });

  it('falha na atualização silenciosa mantém o que já estava na tela', async () => {
    const f = await abrir();
    vi.advanceTimersByTime(10_000);
    gets()[0].flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(txt(el(f).querySelector('h1'))).toBe('Promo de outubro');
    expect(el(f).querySelectorAll('[data-item]').length).toBe(4);
  });

  it('ao sair da tela a atualização para', async () => {
    const f = await abrir();
    f.destroy();
    vi.advanceTimersByTime(60_000);
    expect(gets().length).toBe(0);
  });

  it('não atualiza enquanto uma ação está no ar', async () => {
    const f = await abrir();
    botao(f, 'data-pausar')!.click();
    await bombear(f, 1);
    vi.advanceTimersByTime(10_000);
    expect(gets().length).toBe(0);
    http.expectOne({ method: 'POST', url: `${BASE}/5/pausar` }).flush(detalhe());
    await bombear(f, 1);
    // Terminada a ação, a tela recarrega uma vez
    const recarga = gets();
    expect(recarga.length).toBe(1);
    recarga[0].flush(detalhe());
  });
});
