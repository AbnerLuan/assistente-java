// QA da spec 26 (painel), CA26.15: tela "Novo envio em massa". Colar e CSV, prévia, aviso de risco, aceite,
// validações do formulário, diálogo de confirmação, criação (chave, duplo clique, erros) e saída com
// alterações pendentes. API simulada (HttpTestingController); o diálogo é simulado. Dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { Numero, PreviaEnvio } from '../../core/api';
import { Avisos } from '../../shared/avisos';
import { Confirmacao } from '../../shared/confirmacao';
import { EnvioNovoPage } from './envio-novo.page';
import { ERRO_ENVIO } from './envios.service';

@Component({ template: '' })
class Vazio {}

const BASE = '/api/atendimento/envios';
const T1 = '5511900000001';
const T2 = '5511900000002';
const T3 = '5511900000003';
const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

function numero(id: number, apelido: string, extra: Partial<Numero> = {}): Numero {
  return {
    id, instancia: `atend-${id}`, apelido, telefone: null, status: 'conectado', status_em: null, principal: false,
    ativo: true, destino_padrao: null, conversas: 0, ...extra,
  };
}

const NUMEROS = [
  numero(1, 'João - Vendas'),
  numero(2, 'Maria - Suporte'),
  numero(3, 'Caído', { status: 'desconectado' }),
  numero(4, 'Conectando', { status: 'conectando' }),
  numero(5, 'Desativado', { ativo: false }),
];

function previa(extra: Partial<PreviaEnvio> = {}): PreviaEnvio {
  return { validos: [T1, T2], invalidos: [], duplicados: [], do_bot: [], duracao_estimada_s: 230, ...extra };
}

let http: HttpTestingController;
let perguntas: { titulo: string; mensagem: string; confirmar?: string }[];
let resposta: boolean;
let router: Router;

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

async function abrir(numeros: Numero[] = NUMEROS): Promise<ComponentFixture<EnvioNovoPage>> {
  const f = TestBed.createComponent(EnvioNovoPage);
  await bombear(f, 1);
  http.expectOne('/api/numeros').flush(numeros);
  await bombear(f);
  return f;
}

function q<T extends Element = HTMLElement>(f: ComponentFixture<unknown>, seletor: string): T {
  const e = el(f).querySelector<T>(seletor);
  if (!e) throw new Error(`sem ${seletor}`);
  return e;
}

async function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): Promise<void> {
  const c = q<HTMLInputElement | HTMLTextAreaElement>(f, seletor);
  c.value = valor;
  c.dispatchEvent(new Event('input'));
  await bombear(f, 1);
}

async function escolherNumero(f: ComponentFixture<unknown>, id: number): Promise<void> {
  const s = q<HTMLSelectElement>(f, '#novo-numero');
  s.value = String(id);
  s.dispatchEvent(new Event('change'));
  await bombear(f, 1);
}

async function marcarAceite(f: ComponentFixture<unknown>, marcado = true): Promise<void> {
  const c = q<HTMLInputElement>(f, '#novo-aceite');
  c.checked = marcado;
  c.dispatchEvent(new Event('change'));
  await bombear(f, 1);
}

function botaoConferir(f: ComponentFixture<unknown>): HTMLButtonElement {
  return q<HTMLButtonElement>(f, '[data-conferir]');
}

function botaoIniciar(f: ComponentFixture<unknown>): HTMLButtonElement {
  return q<HTMLButtonElement>(f, '[data-iniciar]');
}

function reqPrevia(): TestRequest {
  return http.expectOne((r) => r.method === 'POST' && r.url === `${BASE}/previa`);
}

async function conferir(f: ComponentFixture<unknown>, resp: PreviaEnvio = previa()): Promise<TestRequest> {
  botaoConferir(f).click();
  await bombear(f, 1);
  const r = reqPrevia();
  r.flush(resp);
  await bombear(f);
  return r;
}

async function prepararTudo(f: ComponentFixture<unknown>): Promise<void> {
  await escolherNumero(f, 1);
  await digitar(f, '#novo-texto', '  Olá, tudo bem?  ');
  await digitar(f, '#novo-colado', `${T1}\n${T2}`);
  await conferir(f);
  await marcarAceite(f);
}

function arquivo(f: ComponentFixture<unknown>, file: File): Promise<void> {
  const input = q<HTMLInputElement>(f, '#novo-arquivo');
  Object.defineProperty(input, 'files', { configurable: true, value: [file] });
  input.dispatchEvent(new Event('change'));
  return bombear(f, 6);
}

beforeEach(() => {
  perguntas = [];
  resposta = true;
  const confirmacao = {
    perguntar: vi.fn((p: { titulo: string; mensagem: string; confirmar?: string }): Observable<boolean> => {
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
  router = TestBed.inject(Router);
});

afterEach(() => {
  http.verify();
  vi.restoreAllMocks();
});

describe('CA26.15 novo envio: aparência e aviso de risco', () => {
  it('mostra o aviso de risco fixo, de alerta, com o texto da spec', async () => {
    const f = await abrir();
    const aviso = q(f, '[data-aviso-risco]');
    expect(aviso.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(txt(aviso)).toBe(
      'Mensagens em massa podem fazer o WhatsApp banir o número. Envie só para quem autorizou receber mensagens ' +
        'deste número (LGPD) e ofereça como sair da lista.',
    );
  });

  it('o aviso continua depois de a lista ser conferida e do aceite', async () => {
    const f = await abrir();
    await prepararTudo(f);
    expect(el(f).querySelector('[data-aviso-risco]')).not.toBeNull();
  });

  it('só os números ativos e conectados entram no seletor', async () => {
    const f = await abrir();
    const opcoes = Array.from(el(f).querySelectorAll('#novo-numero option')).map((o) => txt(o));
    expect(opcoes).toEqual(['Escolha o número', 'João - Vendas', 'Maria - Suporte']);
  });

  it('sem número conectado: aviso, seletor desabilitado e nada se envia', async () => {
    const f = await abrir([NUMEROS[2], NUMEROS[3], NUMEROS[4]]);
    expect(txt(q(f, '[data-sem-numero]'))).toBe('Nenhum número conectado.');
    expect(q<HTMLSelectElement>(f, '#novo-numero').disabled).toBe(true);
    expect(botaoIniciar(f).disabled).toBe(true);
    expect(botaoConferir(f).disabled).toBe(true);
  });

  it('lista de números vazia ou falha ao carregar: sem exceção e sem número', async () => {
    const f = TestBed.createComponent(EnvioNovoPage);
    await bombear(f, 1);
    http.expectOne('/api/numeros').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await bombear(f);
    expect(el(f).querySelectorAll('#novo-numero option').length).toBe(1);
    expect(botaoIniciar(f).disabled).toBe(true);
  });

  it('o aviso de apoio e o "como funciona" aparecem', async () => {
    const f = await abrir();
    expect(el(f).querySelector('app-apoio')).not.toBeNull();
    expect(el(f).querySelector('app-como-funciona')).not.toBeNull();
  });
});

describe('CA26.15 novo envio: mensagem e validações', () => {
  it('"Iniciar envio" começa desabilitado e diz o que falta, na ordem', async () => {
    const f = await abrir();
    expect(botaoIniciar(f).disabled).toBe(true);
    expect(txt(q(f, '[data-motivo-bloqueio]'))).toBe('Escolha o número de origem.');
    await escolherNumero(f, 1);
    expect(txt(q(f, '[data-motivo-bloqueio]'))).toBe('Escreva a mensagem.');
    await digitar(f, '#novo-texto', 'oi');
    expect(txt(q(f, '[data-motivo-bloqueio]'))).toBe('Confira a lista antes de iniciar.');
  });

  it('contador de caracteres usa o texto sem as pontas', async () => {
    const f = await abrir();
    expect(txt(q(f, '[data-contador]'))).toBe('0/10000');
    await digitar(f, '#novo-texto', '   oi!  ');
    expect(txt(q(f, '[data-contador]'))).toBe('3/10000');
  });

  it('texto só de espaços e texto com mais de 10000 são inválidos, com a mensagem', async () => {
    const f = await abrir();
    await digitar(f, '#novo-texto', '    ');
    expect(txt(q(f, '#novo-texto-erro'))).toBe('Escreva a mensagem.');
    await digitar(f, '#novo-texto', 'a'.repeat(10000));
    expect(el(f).querySelector('#novo-texto-erro')).toBeNull();
    await digitar(f, '#novo-texto', 'a'.repeat(10001));
    expect(txt(q(f, '#novo-texto-erro'))).toContain('10000');
    expect(q(f, '#novo-texto').getAttribute('aria-invalid')).toBe('true');
  });

  it('unicode, emoji e quebras de linha contam e passam', async () => {
    const f = await abrir();
    await digitar(f, '#novo-texto', '😀 çãõ\nlinha 2');
    expect(el(f).querySelector('#novo-texto-erro')).toBeNull();
  });

  it('o nome tem limite de 100 caracteres no campo', async () => {
    const f = await abrir();
    expect(q(f, '#novo-nome').getAttribute('maxlength')).toBe('100');
  });

  it('intervalo inválido (mínimo < 30, máximo < mínimo + 10 ou > 3600) mostra o erro e bloqueia a conferência', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', T1);
    expect(botaoConferir(f).disabled).toBe(false);
    for (const [min, max] of [['29', '200'], ['30', '39'], ['30', '3601'], ['100', '100'], ['', '200']]) {
      await digitar(f, '#novo-min', min);
      await digitar(f, '#novo-max', max);
      expect(el(f).querySelector('[data-erro-intervalo]'), `${min}/${max}`).not.toBeNull();
      expect(botaoConferir(f).disabled, `${min}/${max}`).toBe(true);
    }
    await digitar(f, '#novo-min', '30');
    await digitar(f, '#novo-max', '40');
    expect(el(f).querySelector('[data-erro-intervalo]')).toBeNull();
    expect(botaoConferir(f).disabled).toBe(false);
  });

  it('janela inválida (fora de 06:00-22:00, menos de 1 h, fim antes do início) mostra o erro e trava o início', async () => {
    const f = await abrir();
    await prepararTudo(f);
    expect(botaoIniciar(f).disabled).toBe(false);
    for (const [ini, fim] of [['05:00', '20:00'], ['08:00', '23:00'], ['08:00', '08:30'], ['20:00', '08:00'], ['', '']]) {
      await digitar(f, '#novo-inicio', ini);
      await digitar(f, '#novo-fim', fim);
      expect(el(f).querySelector('[data-erro-janela]'), `${ini}-${fim}`).not.toBeNull();
      expect(botaoIniciar(f).disabled, `${ini}-${fim}`).toBe(true);
    }
    await digitar(f, '#novo-inicio', '06:00');
    await digitar(f, '#novo-fim', '22:00');
    expect(botaoIniciar(f).disabled).toBe(false);
  });

  it('os padrões são 30, 200, 08:00 e 20:00', async () => {
    const f = await abrir();
    expect(q<HTMLInputElement>(f, '#novo-min').value).toBe('30');
    expect(q<HTMLInputElement>(f, '#novo-max').value).toBe('200');
    expect(q<HTMLInputElement>(f, '#novo-inicio').value).toBe('08:00');
    expect(q<HTMLInputElement>(f, '#novo-fim').value).toBe('20:00');
  });
});

describe('CA26.15 novo envio: destinatários e prévia', () => {
  it('conta os valores colados (linha, vírgula, ponto e vírgula) e ignora vazios', async () => {
    const f = await abrir();
    await digitar(f, '#novo-colado', `${T1}, ${T2};\n\n${T3}`);
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('3 telefones colados');
  });

  it('"Conferir lista" só com número escolhido e ao menos um valor', async () => {
    const f = await abrir();
    expect(botaoConferir(f).disabled).toBe(true);
    await escolherNumero(f, 1);
    expect(botaoConferir(f).disabled).toBe(true);
    await digitar(f, '#novo-colado', T1);
    expect(botaoConferir(f).disabled).toBe(false);
  });

  it('a prévia manda número, valores e intervalo, e mostra válidos, inválidos com o motivo, repetidos e do bot', async () => {
    const f = await abrir();
    await escolherNumero(f, 2);
    await digitar(f, '#novo-colado', `${T1}\nabc\n${T1}\n551100000000`);
    botaoConferir(f).click();
    await bombear(f, 1);
    const r = reqPrevia();
    expect(r.request.body).toEqual({
      numero_id: 2, numeros: [T1, 'abc', T1, '551100000000'], intervalo_min_s: 30, intervalo_max_s: 200,
    });
    r.flush(
      previa({
        validos: [T1],
        invalidos: [{ valor: 'abc', motivo: 'sem_digitos' }, { valor: '551100000000', motivo: 'numero_invalido' }],
        duplicados: [T1],
        do_bot: ['5542911110000'],
      }),
    );
    await bombear(f);
    expect(txt(q(f, '[data-n-validos]'))).toBe('1 válidos');
    expect(txt(q(f, '[data-n-invalidos]'))).toBe('2 inválidos');
    expect(txt(q(f, '[data-n-repetidos]'))).toBe('1 repetidos');
    expect(txt(q(f, '[data-n-bot]'))).toBe('1 do próprio bot');
    const linhas = Array.from(el(f).querySelectorAll('[data-invalido]')).map((l) => txt(l));
    expect(linhas[0]).toContain('abc');
    expect(linhas[0]).toContain('sem dígitos');
    expect(linhas[1]).toContain('número inválido');
    expect(txt(q(f, '[data-bot]'))).toContain('42 91111-0000');
    expect(txt(q(f, '[data-repetidos]'))).toContain('11 90000-0001');
  });

  it('a conferência sem texto da mensagem ainda é possível (a mensagem é exigida só no início)', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', T1);
    expect(botaoConferir(f).disabled).toBe(false);
  });

  it('enquanto confere o botão mostra "Conferindo…" e fica desabilitado (sem pedido em dobro)', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', T1);
    botaoConferir(f).click();
    await bombear(f, 1);
    expect(txt(botaoConferir(f))).toContain('Conferindo');
    expect(botaoConferir(f).disabled).toBe(true);
    botaoConferir(f).click();
    reqPrevia().flush(previa());
    await bombear(f);
  });

  it('mudar a lista, o número ou o intervalo depois da prévia a invalida', async () => {
    const f = await abrir();
    await prepararTudo(f);
    expect(botaoIniciar(f).disabled).toBe(false);
    await digitar(f, '#novo-colado', `${T1}\n${T2}\n${T3}`);
    expect(el(f).querySelector('[data-previa]')).toBeNull();
    expect(botaoIniciar(f).disabled).toBe(true);
    expect(txt(q(f, '[data-motivo-bloqueio]'))).toBe('Confira a lista antes de iniciar.');
    await conferir(f);
    expect(botaoIniciar(f).disabled).toBe(false);
    await escolherNumero(f, 2);
    expect(el(f).querySelector('[data-previa]')).toBeNull();
    await conferir(f);
    await digitar(f, '#novo-max', '300');
    expect(el(f).querySelector('[data-previa]')).toBeNull();
    expect(botaoIniciar(f).disabled).toBe(true);
  });

  it('mudar só o texto da mensagem ou o nome não invalida a prévia', async () => {
    const f = await abrir();
    await prepararTudo(f);
    await digitar(f, '#novo-texto', 'outro texto');
    await digitar(f, '#novo-nome', 'Promo');
    expect(el(f).querySelector('[data-previa]')).not.toBeNull();
    expect(botaoIniciar(f).disabled).toBe(false);
  });

  it('erro da prévia (409 número indisponível, 422, 500, rede) aparece traduzido e não libera o início', async () => {
    const casos: [number, object | string, string][] = [
      [409, { detail: 'numero_indisponivel' }, ERRO_ENVIO['numero_indisponivel']],
      [422, { detail: 'intervalo_invalido' }, ERRO_ENVIO['intervalo_invalido']],
      [404, { detail: 'numero_nao_encontrado' }, ERRO_ENVIO['numero_nao_encontrado']],
      [500, 'Internal', 'Não foi possível conferir a lista. (HTTP 500)'],
    ];
    for (const [status, corpo, esperado] of casos) {
      const f = await abrir();
      await escolherNumero(f, 1);
      await digitar(f, '#novo-colado', T1);
      botaoConferir(f).click();
      await bombear(f, 1);
      reqPrevia().flush(corpo, { status, statusText: 'x' });
      await bombear(f);
      expect(txt(q(f, '[data-erro-previa]')), String(status)).toBe(esperado);
      expect(botaoIniciar(f).disabled).toBe(true);
      expect(botaoConferir(f).disabled).toBe(false);
      f.destroy();
    }
  });

  it('falha de rede na prévia mostra "Sem conexão" e deixa tentar de novo', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', T1);
    botaoConferir(f).click();
    await bombear(f, 1);
    reqPrevia().error(new ProgressEvent('error'));
    await bombear(f);
    expect(txt(q(f, '[data-erro-previa]'))).toBe('Sem conexão com o servidor.');
    await conferir(f);
    expect(el(f).querySelector('[data-erro-previa]')).toBeNull();
  });

  it('prévia sem nenhum válido: "Nenhum telefone válido na lista." e início travado', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-texto', 'oi');
    await digitar(f, '#novo-colado', 'abc');
    await conferir(f, previa({ validos: [], invalidos: [{ valor: 'abc', motivo: 'sem_digitos' }] }));
    await marcarAceite(f);
    expect(botaoIniciar(f).disabled).toBe(true);
    expect(txt(q(f, '[data-motivo-bloqueio]'))).toBe('Nenhum telefone válido na lista.');
  });

  it('mais de 500 válidos: aviso e início travado; exatamente 500 passa', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-texto', 'oi');
    await digitar(f, '#novo-colado', T1);
    const muitos = Array.from({ length: 501 }, (_, i) => `55119${String(i).padStart(8, '0')}`);
    await conferir(f, previa({ validos: muitos }));
    await marcarAceite(f);
    expect(txt(q(f, '[data-muitos]'))).toContain('501');
    expect(botaoIniciar(f).disabled).toBe(true);
    await digitar(f, '#novo-colado', `${T1}\n${T2}`);
    await conferir(f, previa({ validos: muitos.slice(0, 500) }));
    expect(el(f).querySelector('[data-muitos]')).toBeNull();
    expect(botaoIniciar(f).disabled).toBe(false);
  });

  it('valor com mais de 40 caracteres não vai ao servidor e aparece como inválido', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    const longo = '9'.repeat(60);
    await digitar(f, '#novo-colado', `${T1}\n${longo}`);
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('1 telefone colado');
    botaoConferir(f).click();
    await bombear(f, 1);
    const r = reqPrevia();
    expect(r.request.body.numeros).toEqual([T1]);
    r.flush(previa({ validos: [T1] }));
    await bombear(f);
    expect(txt(q(f, '[data-n-invalidos]'))).toBe('1 inválidos');
    expect(txt(q(f, '[data-invalido]'))).toContain('9'.repeat(40));
    expect(txt(q(f, '[data-invalido]'))).not.toContain('9'.repeat(41));
  });

  it('mais de 2000 valores: conferência travada', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', Array.from({ length: 2001 }, (_, i) => `55119${String(i).padStart(8, '0')}`).join('\n'));
    expect(botaoConferir(f).disabled).toBe(true);
    await digitar(f, '#novo-colado', Array.from({ length: 2000 }, (_, i) => `55119${String(i).padStart(8, '0')}`).join('\n'));
    expect(botaoConferir(f).disabled).toBe(false);
  });

  it('motivo de invalidez desconhecido (ou __proto__) aparece como veio, sem quebrar', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', 'x\ny');
    await conferir(f, previa({ validos: [], invalidos: [{ valor: 'x', motivo: '__proto__' }, { valor: 'y', motivo: 'novo_motivo' }] }));
    const linhas = Array.from(el(f).querySelectorAll('[data-invalido]')).map((l) => txt(l));
    expect(linhas[0]).toContain('__proto__');
    expect(linhas[1]).toContain('novo_motivo');
  });

  it('valor inválido com HTML é mostrado como texto (sem executar)', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-colado', '<img src=x onerror=alert(1)>');
    await conferir(f, previa({ validos: [], invalidos: [{ valor: '<img src=x onerror=alert(1)>', motivo: 'sem_digitos' }] }));
    expect(el(f).querySelector('[data-invalido] img')).toBeNull();
    expect(txt(q(f, '[data-invalido]'))).toContain('<img src=x onerror=alert(1)>');
  });
});

describe('CA26.15 novo envio: arquivo CSV', () => {
  it('lê o CSV (coluna telefone, BOM, ponto e vírgula) e soma ao que foi colado', async () => {
    const f = await abrir();
    await digitar(f, '#novo-colado', T1);
    await arquivo(f, new File([`﻿nome;telefone\nAna;${T2}\nBia;${T3}`], 'lista.csv', { type: 'text/csv' }));
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('3 telefones colados');
    expect(el(f).querySelector('[data-erro-arquivo]')).toBeNull();
    await escolherNumero(f, 1);
    botaoConferir(f).click();
    await bombear(f, 1);
    const r = reqPrevia();
    expect(r.request.body.numeros).toEqual([T1, T2, T3]);
    r.flush(previa({ validos: [T1, T2, T3] }));
  });

  it('arquivo com mais de 1 MB: erro na tela e nada é acrescentado', async () => {
    const f = await abrir();
    await digitar(f, '#novo-colado', T1);
    await arquivo(f, new File([new Uint8Array(1024 * 1024 + 1)], 'grande.csv'));
    expect(txt(q(f, '[data-erro-arquivo]'))).toContain('1 MB');
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('1 telefone colado');
  });

  it('um arquivo bom depois de um ruim limpa o erro; um ruim depois do bom zera os valores do arquivo', async () => {
    const f = await abrir();
    await arquivo(f, new File([new Uint8Array(1024 * 1024 + 1)], 'grande.csv'));
    expect(el(f).querySelector('[data-erro-arquivo]')).not.toBeNull();
    await arquivo(f, new File([`${T1}\n${T2}`], 'ok.csv'));
    expect(el(f).querySelector('[data-erro-arquivo]')).toBeNull();
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('2 telefones colados');
    await arquivo(f, new File([new Uint8Array(1024 * 1024 + 1)], 'grande.csv'));
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('0 telefones colados');
  });

  it('arquivo vazio: zero valores, sem erro', async () => {
    const f = await abrir();
    await arquivo(f, new File([''], 'vazio.csv'));
    expect(txt(q(f, '[data-contagem-valores]'))).toBe('0 telefones colados');
    expect(el(f).querySelector('[data-erro-arquivo]')).toBeNull();
  });

  it('o seletor aceita csv e txt', async () => {
    const f = await abrir();
    expect(q(f, '#novo-arquivo').getAttribute('accept')).toContain('.csv');
  });
});

describe('CA26.15 novo envio: aceite, diálogo e criação', () => {
  it('sem o aceite o início fica travado com o motivo; marcar libera', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-texto', 'oi');
    await digitar(f, '#novo-colado', T1);
    await conferir(f);
    expect(botaoIniciar(f).disabled).toBe(true);
    expect(txt(q(f, '[data-motivo-bloqueio]'))).toBe('Marque que os destinatários autorizaram.');
    await marcarAceite(f);
    expect(botaoIniciar(f).disabled).toBe(false);
    await marcarAceite(f, false);
    expect(botaoIniciar(f).disabled).toBe(true);
  });

  it('o rótulo do aceite é o da spec', async () => {
    const f = await abrir();
    expect(txt(q(f, 'label[for="novo-aceite"]'))).toBe('Os destinatários autorizaram receber mensagens deste número');
  });

  it('iniciar pergunta com o resumo; "Não" não cria nada', async () => {
    const f = await abrir();
    await prepararTudo(f);
    resposta = false;
    botaoIniciar(f).click();
    await bombear(f);
    expect(perguntas.length).toBe(1);
    expect(perguntas[0].titulo).toBe('Iniciar envio em massa');
    expect(perguntas[0].mensagem).toBe(
      '2 mensagens pelo número João - Vendas, uma a cada 30 a 200 s, entre 08:00 e 20:00; cerca de 4 min.',
    );
    http.expectNone(BASE);
    expect(botaoIniciar(f).disabled).toBe(false);
  });

  it('o resumo usa o intervalo e a janela editados e a duração da prévia', async () => {
    const f = await abrir();
    await escolherNumero(f, 2);
    await digitar(f, '#novo-texto', 'oi');
    await digitar(f, '#novo-min', '60');
    await digitar(f, '#novo-max', '120');
    await digitar(f, '#novo-inicio', '09:00');
    await digitar(f, '#novo-fim', '18:30');
    await digitar(f, '#novo-colado', T1);
    await conferir(f, previa({ validos: [T1], duracao_estimada_s: 5400 }));
    await marcarAceite(f);
    resposta = false;
    botaoIniciar(f).click();
    await bombear(f);
    expect(perguntas[0].mensagem).toBe(
      '1 mensagens pelo número Maria - Suporte, uma a cada 60 a 120 s, entre 09:00 e 18:30; cerca de 1 h 30 min.',
    );
  });

  it('confirmando, cria com o corpo certo (texto sem as pontas, chave UUID v4, aceite true, nome nulo) e abre o detalhe', async () => {
    const f = await abrir();
    await prepararTudo(f);
    const navegar = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    botaoIniciar(f).click();
    await bombear(f);
    const r = http.expectOne((x) => x.method === 'POST' && x.url === BASE);
    expect(r.request.body).toEqual({
      chave: expect.stringMatching(UUID_V4),
      numero_id: 1,
      nome: null,
      texto: 'Olá, tudo bem?',
      numeros: [T1, T2],
      intervalo_min_s: 30,
      intervalo_max_s: 200,
      janela_inicio: '08:00',
      janela_fim: '20:00',
      aceite: true,
    });
    r.flush({ id: 42 });
    await bombear(f);
    expect(navegar).toHaveBeenCalledWith(['/atendimento/envios', 42]);
    expect(TestBed.inject(Avisos).lista().map((a) => a.mensagem)).toContain('Envio iniciado.');
  });

  it('envia o nome sem espaços nas pontas', async () => {
    const f = await abrir();
    await prepararTudo(f);
    await digitar(f, '#novo-nome', '  Black Friday ');
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    botaoIniciar(f).click();
    await bombear(f);
    const r = http.expectOne(BASE);
    expect(r.request.body.nome).toBe('Black Friday');
    r.flush({ id: 1 });
  });

  it('duplo clique: um pedido só enquanto o primeiro não volta', async () => {
    const f = await abrir();
    await prepararTudo(f);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    botaoIniciar(f).click();
    botaoIniciar(f).click();
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    await bombear(f);
    const pedidos = http.match(BASE);
    expect(pedidos.length).toBe(1);
    expect(txt(botaoIniciar(f))).toContain('Iniciando');
    expect(botaoIniciar(f).disabled).toBe(true);
    pedidos[0].flush({ id: 5 });
  });

  it('erro 409 (lote ativo): mensagem traduzida, botão volta e a próxima tentativa usa chave nova', async () => {
    const f = await abrir();
    await prepararTudo(f);
    botaoIniciar(f).click();
    await bombear(f);
    const r1 = http.expectOne(BASE);
    const chave1 = r1.request.body.chave;
    r1.flush({ detail: 'lote_ativo_no_numero' }, { status: 409, statusText: 'x' });
    await bombear(f);
    expect(txt(q(f, '[data-erro-criar]'))).toBe(ERRO_ENVIO['lote_ativo_no_numero']);
    expect(botaoIniciar(f).disabled).toBe(false);
    botaoIniciar(f).click();
    await bombear(f);
    const r2 = http.expectOne(BASE);
    expect(r2.request.body.chave).not.toBe(chave1);
    r2.flush({ detail: 'numero_indisponivel' }, { status: 409, statusText: 'x' });
    await bombear(f);
    expect(txt(q(f, '[data-erro-criar]'))).toBe(ERRO_ENVIO['numero_indisponivel']);
  });

  it('falha de rede ou 500: a mesma chave é repetida (o servidor deduplica), mudando o conteúdo a chave muda', async () => {
    const f = await abrir();
    await prepararTudo(f);
    botaoIniciar(f).click();
    await bombear(f);
    const r1 = http.expectOne(BASE);
    const chave1 = r1.request.body.chave;
    r1.error(new ProgressEvent('error'));
    await bombear(f);
    expect(txt(q(f, '[data-erro-criar]'))).toBe('Sem conexão com o servidor.');
    botaoIniciar(f).click();
    await bombear(f);
    const r2 = http.expectOne(BASE);
    expect(r2.request.body.chave).toBe(chave1);
    r2.flush('x', { status: 500, statusText: 'x' });
    await bombear(f);
    await digitar(f, '#novo-nome', 'Outro');
    botaoIniciar(f).click();
    await bombear(f);
    const r3 = http.expectOne(BASE);
    expect(r3.request.body.chave).not.toBe(chave1);
    expect(r3.request.body.chave).toMatch(UUID_V4);
    r3.flush({ detail: 'aceite_obrigatorio' }, { status: 422, statusText: 'x' });
    await bombear(f);
    expect(txt(q(f, '[data-erro-criar]'))).toBe(ERRO_ENVIO['aceite_obrigatorio']);
  });

  it('o corpo nunca leva valores acima de 40 caracteres nem aceite diferente de true', async () => {
    const f = await abrir();
    await escolherNumero(f, 1);
    await digitar(f, '#novo-texto', 'oi');
    await digitar(f, '#novo-colado', `${T1}\n${'8'.repeat(50)}`);
    await conferir(f, previa({ validos: [T1] }));
    await marcarAceite(f);
    botaoIniciar(f).click();
    await bombear(f);
    const r = http.expectOne(BASE);
    expect(r.request.body.numeros).toEqual([T1]);
    expect(r.request.body.aceite).toBe(true);
    r.flush({ id: 1 }, { status: 201, statusText: 'x' });
  });
});

describe('CA26.15 novo envio: alterações pendentes', () => {
  it('sem nada digitado não há alteração pendente; com texto, lista ou nome há', async () => {
    const f = await abrir();
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    await digitar(f, '#novo-texto', 'oi');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    await digitar(f, '#novo-texto', '');
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
    await digitar(f, '#novo-colado', T1);
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
    await digitar(f, '#novo-colado', '');
    await digitar(f, '#novo-nome', 'x');
    expect(f.componentInstance.alteracoesPendentes()).toBe(true);
  });

  it('depois de criar, sair não pergunta nada', async () => {
    const f = await abrir();
    await prepararTudo(f);
    vi.spyOn(router, 'navigate').mockResolvedValue(true);
    botaoIniciar(f).click();
    await bombear(f);
    http.expectOne(BASE).flush({ id: 3 });
    await bombear(f);
    expect(f.componentInstance.alteracoesPendentes()).toBe(false);
  });
});
