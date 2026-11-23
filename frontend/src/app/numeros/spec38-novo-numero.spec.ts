// Spec 38, CA38.12: novo número no ATENDIMENTO: o apelido "Loja Centro" gera o identificador atend-loja-centro,
// editável em "Opções avançadas"; a regra do prefixo segue no servidor. No PESSOAL o identificador continua
// um campo comum. API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { JanelaRef } from '../atendimento/dialogo/janela-modal';
import { Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { StatusService } from '../core/status.service';
import { NovoNumeroDialog, instanciaDoApelido } from './novo-numero.dialog';

let http: HttpTestingController;
let ref: { fechar: ReturnType<typeof vi.fn> };

function criar(perfil: 'ATENDIMENTO' | 'PESSOAL' = 'ATENDIMENTO'): ComponentFixture<NovoNumeroDialog> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  ref = { fechar: vi.fn() };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: { status: signal({ perfil } as Status), atualizar: vi.fn() } },
      { provide: JanelaRef, useValue: ref },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(NovoNumeroDialog);
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const apelido = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLInputElement>('#novo-numero-apelido')!;
const instancia = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLInputElement>('#novo-numero-instancia')!;

function digitar(f: ComponentFixture<unknown>, i: HTMLInputElement, valor: string): void {
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

afterEach(() => localStorage.clear());

describe('CA38.12 a função que gera o identificador', () => {
  const casos: [string, string][] = [
    ['Loja Centro', 'atend-loja-centro'],
    ['  Loja   Centro  ', 'atend-loja-centro'],
    ['LOJA CENTRO', 'atend-loja-centro'],
    ['Açaí & Café', 'atend-acai-cafe'],
    ['João - Vendas', 'atend-joao-vendas'],
    ['Pão de Açúcar #2', 'atend-pao-de-acucar-2'],
    ['Loja_Centro', 'atend-loja-centro'],
    ['Loja---Centro', 'atend-loja-centro'],
    ['-Loja-', 'atend-loja'],
    ['Setor 3', 'atend-setor-3'],
    ['Zé 🎉 Vendas', 'atend-ze-vendas'],
    ['Ünïcödé', 'atend-unicode'],
    ['مرحبا Loja', 'atend-loja'],
  ];
  for (const [entrada, saida] of casos) {
    it(`CA38.12 "${entrada}" gera ${saida}`, () => {
      expect(instanciaDoApelido(entrada)).toBe(saida);
    });
  }

  it('CA38.12 apelido sem nenhuma letra ou número (só símbolos, emoji, espaços ou vazio) não gera nada', () => {
    for (const vazio of ['', '   ', '🎉🎉', '---', '!!!', 'مرحبا']) expect(instanciaDoApelido(vazio), vazio).toBe('');
  });

  it('CA38.12 apelido enorme: no máximo 40 caracteres e sem hífen no fim', () => {
    const longo = instanciaDoApelido('a'.repeat(200));
    expect(longo.length).toBeLessThanOrEqual(40);
    expect(longo.startsWith('atend-')).toBe(true);
    const cortaNoHifen = instanciaDoApelido(`${'a'.repeat(33)} ${'b'.repeat(20)}`); // "atend-" + 33 a's = 39; o hífen cairia no 40
    expect(cortaNoHifen.endsWith('-')).toBe(false);
    expect(cortaNoHifen.length).toBeLessThanOrEqual(40);
  });

  it('CA38.12 o resultado sempre casa com o padrão do identificador (minúsculas, números, - e _)', () => {
    for (const [entrada] of casos) {
      const r = instanciaDoApelido(entrada);
      if (r) expect(r, entrada).toMatch(/^[a-z0-9][a-z0-9_-]{0,39}$/);
    }
  });
});

describe('CA38.12 diálogo de novo número (ATENDIMENTO)', () => {
  it('CA38.12 "Loja Centro" gera atend-loja-centro e mostra o identificador fora das opções avançadas', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    expect(instancia(f).value).toBe('atend-loja-centro');
    expect(texto(el(f).querySelector('[data-instancia-gerada]'))).toContain('atend-loja-centro');
    f.destroy();
  });

  it('CA38.12 o identificador acompanha o apelido enquanto ninguém mexe nele', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja');
    digitar(f, apelido(f), 'Loja Centro');
    digitar(f, apelido(f), 'Loja Norte');
    expect(instancia(f).value).toBe('atend-loja-norte');
    f.destroy();
  });

  it('CA38.12 o identificador fica dentro de "Opções avançadas" (recolhido, com aria-expanded) e abre pelo botão', () => {
    const f = criar();
    const botao = el(f).querySelector<HTMLButtonElement>('[data-opcoes-avancadas]')!;
    expect(texto(botao)).toContain('Opções avançadas');
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    expect(el(f).querySelector<HTMLElement>('#novo-numero-avancado')!.hidden).toBe(true);
    botao.click();
    f.detectChanges();
    expect(botao.getAttribute('aria-expanded')).toBe('true');
    expect(el(f).querySelector<HTMLElement>('#novo-numero-avancado')!.hidden).toBe(false);
    f.destroy();
  });

  it('CA38.12 editar o identificador em Opções avançadas trava o automático: mudar o apelido depois não o sobrescreve', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    digitar(f, instancia(f), 'atend-centro-1');
    digitar(f, apelido(f), 'Outro Nome');
    expect(instancia(f).value).toBe('atend-centro-1');
    f.destroy();
  });

  it('CA38.12 enviar com o gerado manda instancia atend-loja-centro e o apelido aparado', () => {
    const f = criar();
    digitar(f, apelido(f), '  Loja Centro  ');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    const req = http.expectOne((r) => r.method === 'POST' && r.url === '/api/numeros/conectar-novo');
    expect(req.request.body).toEqual({ instancia: 'atend-loja-centro', apelido: 'Loja Centro' });
    req.flush({ numero: { id: 9, status: 'conectando' }, qr: null });
    expect(ref.fechar).toHaveBeenCalledTimes(1);
    f.destroy();
  });

  it('CA38.12 enviar com o identificador editado manda o editado', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    digitar(f, instancia(f), 'atend-matriz');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.method === 'POST');
    expect(req.request.body.instancia).toBe('atend-matriz');
    req.flush({ numero: { id: 9, status: 'conectando' }, qr: null });
    f.destroy();
  });

  it('CA38.12 apelido só com símbolos: identificador vazio; enviar abre as opções avançadas, foca o identificador e não envia', async () => {
    vi.useFakeTimers();
    const f = criar();
    digitar(f, apelido(f), '🎉🎉');
    expect(instancia(f).value).toBe('');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    vi.advanceTimersByTime(10);
    f.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    expect(el(f).querySelector('[data-opcoes-avancadas]')!.getAttribute('aria-expanded')).toBe('true');
    expect(texto(el(f).querySelector('[role="alert"]'))).toBe('Corrija o campo Identificador da conexão');
    vi.useRealTimers();
    f.destroy();
  });

  it('CA38.12 sem apelido: não envia e avisa qual campo corrigir', () => {
    const f = criar();
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Corrija o campo');
    f.destroy();
  });

  it('CA38.12 apelido só com espaços não vale', () => {
    const f = criar();
    digitar(f, apelido(f), '     ');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    f.destroy();
  });

  it('CA38.12 identificador duplicado (409): mensagem clara e a janela continua aberta para escolher outro', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'Conexão já existe' }, { status: 409, statusText: 'x' });
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Já existe uma conexão com esse identificador');
    expect(ref.fechar).not.toHaveBeenCalled();
    f.destroy();
  });

  it('CA38.12 o servidor recusa o prefixo (422) e o motivo aparece na janela', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    digitar(f, instancia(f), 'loja-sem-prefixo');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    http
      .expectOne((r) => r.method === 'POST')
      .flush({ detail: 'No atendimento, o identificador deve começar com atend-' }, { status: 422, statusText: 'x' });
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('deve começar com atend-');
    f.destroy();
  });

  it('CA38.12 duplo envio: um POST só', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    const form = el(f).querySelector('form')!;
    form.dispatchEvent(new Event('submit'));
    form.dispatchEvent(new Event('submit'));
    expect(http.match((r) => r.method === 'POST').length).toBe(1);
    f.destroy();
  });

  it('CA38.12 identificador editado com caracteres inválidos é recusado antes de enviar', () => {
    const f = criar();
    digitar(f, apelido(f), 'Loja Centro');
    digitar(f, instancia(f), 'Atend Loja!');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    f.destroy();
  });
});

describe('CA38.12 no PESSOAL nada é gerado', () => {
  it('CA38.12 PESSOAL: identificador e apelido são dois campos comuns e o apelido não preenche o identificador', () => {
    const f = criar('PESSOAL');
    expect(el(f).querySelector('[data-opcoes-avancadas]')).toBeNull();
    digitar(f, apelido(f), 'Loja Centro');
    expect(instancia(f).value).toBe('');
    f.destroy();
  });
});
