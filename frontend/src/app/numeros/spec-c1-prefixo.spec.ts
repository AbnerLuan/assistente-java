// Spec C, C1, D14: a tela de Números preenche o identificador da conexão com atend-c<id>-N para o cliente que não é o
// da instalação. O prefixo vem de GET /api/conta (prefixo_conexao) e o próximo número, dos números que a conta já tem. API simulada; dados sintéticos.
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { JanelaRef } from '../atendimento/dialogo/janela-modal';
import { Numero, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { StatusService } from '../core/status.service';
import { NovoNumeroDialog, proximoComPrefixo } from './novo-numero.dialog';
import { NumerosService } from './numeros.service';

let http: HttpTestingController | undefined;

function criar(existentes: string[] = [], prefixo: string | null = 'atend-c7-'): ComponentFixture<NovoNumeroDialog> {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: { status: signal({ perfil: 'ATENDIMENTO' } as Status), atualizar: vi.fn() } },
      { provide: JanelaRef, useValue: { fechar: vi.fn() } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(NumerosService).lista.set(existentes.map((instancia, i) => ({ id: i + 1, instancia }) as Numero));
  const f = TestBed.createComponent(NovoNumeroDialog);
  f.detectChanges();
  if (prefixo !== null) http.expectOne('/api/conta').flush({ prefixo_conexao: prefixo });
  f.detectChanges();
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const instancia = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLInputElement>('#novo-numero-instancia')!;
const apelido = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLInputElement>('#novo-numero-apelido')!;
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(f: ComponentFixture<unknown>, i: HTMLInputElement, valor: string): void {
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

afterEach(() => {
  http?.verify();
  localStorage.clear();
});

describe('próximo número com o prefixo (função)', () => {
  it('é o maior número do prefixo mais um, ignorando nomes de outros padrões', () => {
    expect(proximoComPrefixo('atend-c7-', ['atend-c7-1', 'atend-c7-3', 'outro', 'atend-c8-9', 'atend-c7-x'])).toBe(4);
    expect(proximoComPrefixo('atend-c7-', [])).toBe(1);
  });
});

describe('Novo número com prefixo do cliente (C1)', () => {
  it('com número anterior, o identificador nasce atend-c<id>-<próximo> e não segue o apelido', () => {
    const f = criar(['atend-c7-1']);
    expect(instancia(f).value).toBe('atend-c7-2');
    digitar(f, apelido(f), 'Loja Centro');
    expect(instancia(f).value).toBe('atend-c7-2');
    expect(texto(el(f).querySelector('[data-instancia-gerada]'))).toContain('atend-c7-2');
  });

  it('a lista que chega depois da conta (ou muda) refaz o sufixo, enquanto o identificador não foi editado', () => {
    const f = criar([], 'atend-c7-');
    expect(instancia(f).value).toBe('atend-c7-1');
    TestBed.inject(NumerosService).lista.set([{ id: 1, instancia: 'atend-c7-1' } as Numero, { id: 2, instancia: 'atend-c7-2' } as Numero]);
    f.detectChanges();
    expect(instancia(f).value).toBe('atend-c7-3');
    digitar(f, instancia(f), 'atend-c7-9');
    TestBed.inject(NumerosService).lista.set([{ id: 3, instancia: 'atend-c7-5' } as Numero]);
    f.detectChanges();
    expect(instancia(f).value).toBe('atend-c7-9');
  });

  it('a conexão sai com o identificador preenchido', () => {
    const f = criar(['atend-c7-1']);
    digitar(f, apelido(f), 'Loja Centro');
    el(f).querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const r = http!.expectOne('/api/numeros/conectar-novo');
    expect(r.request.body).toEqual({ instancia: 'atend-c7-2', apelido: 'Loja Centro' });
    r.flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
  });

  it('na primeira conexão, o prefixo vem da rota da conta e o identificador nasce atend-c<id>-1', () => {
    const f = criar([], 'atend-c12-');
    expect(instancia(f).value).toBe('atend-c12-1');
    digitar(f, apelido(f), 'Loja Centro');
    expect(instancia(f).value).toBe('atend-c12-1');
    el(f).querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const r = http!.expectOne('/api/numeros/conectar-novo');
    expect(r.request.body.instancia).toBe('atend-c12-1');
    r.flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
  });

  it('o cliente da instalação (prefixo vazio) segue o apelido, e a recusa 422 não muda o identificador', () => {
    const f = criar([], '');
    digitar(f, apelido(f), 'Loja Centro');
    expect(instancia(f).value).toBe('atend-loja-centro');
    el(f).querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http!
      .expectOne('/api/numeros/conectar-novo')
      .flush({ detail: "O identificador da conexão começa por 'atend-c12-'" }, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    expect(instancia(f).value).toBe('atend-loja-centro');
  });

  it('se a rota da conta falha, o identificador segue o apelido', () => {
    const f = criar([], null);
    http!.expectOne('/api/conta').flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    digitar(f, apelido(f), 'Loja Centro');
    expect(instancia(f).value).toBe('atend-loja-centro');
  });

  it('409 aceite_pendente aponta para os Termos; 409 limite_de_numeros explica o limite', () => {
    const f = criar(['atend-c7-1']);
    digitar(f, apelido(f), 'Loja Centro');
    el(f).querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http!.expectOne('/api/numeros/conectar-novo').flush({ detail: 'aceite_pendente' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('Termos');

    el(f).querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http!.expectOne('/api/numeros/conectar-novo').flush({ detail: 'limite_de_numeros' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(el(f).querySelector('[role="alert"]'))).toContain('limite');
  });
});
