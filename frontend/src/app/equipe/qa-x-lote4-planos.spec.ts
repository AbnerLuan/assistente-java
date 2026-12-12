// QA do lote 4 (CAX16.6/CAX16.7): Planos e preços, anual no cartão, entradas malformadas e confirmação. API simulada.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { PlanoDaEquipe } from './cobranca.service';
import { PlanosPage } from './planos.page';

const PLANOS: PlanoDaEquipe[] = [
  { codigo: 'essencial', nome: 'Essencial', ativo: true, precos: [], vigentes: { mensal: 29700, anual: 267300 }, anual_no_cartao: { parcelas: 12, parcela_centavos: 23700, total_centavos: 284400 } },
  { codigo: 'pro', nome: 'Pro', ativo: true, precos: [], vigentes: { mensal: 49700, anual: 447300 }, anual_no_cartao: null },
];

let http: HttpTestingController;
let f: ComponentFixture<PlanosPage>;
const q = <T extends Element>(s: string) => (f.nativeElement as HTMLElement).querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(seletor: string, valor: string): void {
  const i = q<HTMLInputElement>(seletor)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function clicar(seletor: string): void {
  q<HTMLButtonElement>(seletor)!.click();
  f.detectChanges();
}

beforeEach(() => {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  f = TestBed.createComponent(PlanosPage);
  f.detectChanges();
  http.expectOne('/api/equipe/planos').flush(PLANOS);
  f.detectChanges();
});

afterEach(() => {
  http.verify();
  localStorage.clear();
});


describe('QA X lote 4: CAX16.7 anual no cartão, ataques', () => {
  const salvar = (codigo: string, parcelas: string, parcela: string) => {
    digitar(`[data-plano="${codigo}"] [data-anual-parcelas]`, parcelas);
    digitar(`[data-plano="${codigo}"] [data-anual-parcela]`, parcela);
    clicar(`[data-plano="${codigo}"] [data-salvar-anual]`);
  };

  it.each([
    ['2', '0,01', 2, 1],
    ['24', '999.999,99', 24, 99999999],
    ['012', '237', 12, 23700],
    [' 12 ', ' R$ 237,5 ', 12, 23750],
    ['12', '1.234,56', 12, 123456],
  ])('CAX16_7_qa_aceita_parcelas %j e parcela %j', (parcelas, parcela, p, c) => {
    salvar('pro', parcelas, parcela);
    expect(q('[data-confirmacao]')).not.toBeNull();
    digitar('[data-motivo]', 'combinado em reunião');
    clicar('[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/pro');
    expect(r.request.body.anual_no_cartao).toEqual({ parcelas: p, parcela_centavos: c });
    r.flush({});
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it.each([
    ['12.0', '10'],
    ['+12', '10'],
    ['-12', '10'],
    ['1e1', '10'],
    ['１２', '10'],
    ['12', '-10'],
    ['12', '10,999'],
    ['12', '1e3'],
    ['12', '12345678901'],
    ['12', '1.23,45'],
    ['12', 'dez reais'],
    ['0', '10'],
    ['12', '   '],
    ['99999999999999999999', '10'],
  ])('CAX16_7_qa_recusa_parcelas %j e parcela %j sem chamar a API', (parcelas, parcela) => {
    salvar('pro', parcelas, parcela);
    expect(q('[data-confirmacao]')).toBeNull();
    http.expectNone('/api/equipe/planos/pro');
  });

  it('CAX16_7_qa_so_um_dos_dois_campos_preenchido_e_recusado_nos_dois_sentidos', () => {
    salvar('pro', '12', '');
    expect(q('[data-confirmacao]')).toBeNull();
    salvar('pro', '', '237,00');
    expect(q('[data-confirmacao]')).toBeNull();
    http.expectNone('/api/equipe/planos/pro');
  });

  it('CAX16_7_qa_confirmar_duas_vezes_manda_uma_so_requisicao', () => {
    salvar('pro', '10', '470,50');
    digitar('[data-motivo]', 'combinado em reunião');
    const botao = q<HTMLButtonElement>('[data-confirmar]')!;
    botao.click();
    botao.click();
    f.detectChanges();
    const rs = http.match('/api/equipe/planos/pro');
    expect(rs.length).toBe(1);
    rs[0].flush({});
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('CAX16_7_qa_voltar_cancela_sem_chamar_a_API_e_sem_motivo_nao_envia', () => {
    salvar('pro', '10', '470,50');
    clicar('[data-confirmar]');
    http.expectNone('/api/equipe/planos/pro');
    clicar('[data-cancelar-confirmacao]');
    expect(q('[data-confirmacao]')).toBeNull();
    http.expectNone('/api/equipe/planos/pro');
  });

  it('CAX16_7_qa_erro_422_do_servidor_aparece_e_o_campo_nao_perde_o_que_foi_digitado', () => {
    salvar('pro', '10', '470,50');
    digitar('[data-motivo]', 'combinado em reunião');
    clicar('[data-confirmar]');
    http.expectOne('/api/equipe/planos/pro').flush({ detail: [{ loc: ['body', 'anual_no_cartao', 'parcelas'], msg: 'Input should be less than or equal to 24' }] }, { status: 422, statusText: 'x' });
    f.detectChanges();
    expect(q<HTMLInputElement>('[data-plano="pro"] [data-anual-parcelas]')!.value).toBe('10');
    expect(q<HTMLInputElement>('[data-plano="pro"] [data-anual-parcela]')!.value).toBe('470,50');
    expect(texto(f.nativeElement)).not.toMatch(/\[object Object\]|undefined/);
  });

  it('CAX16_7_qa_resumo_sem_preco_a_vista_e_sem_cartao_nao_escreve_nada_quebrado', () => {
    f.destroy();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(PlanosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/planos').flush([
      { codigo: 'x', nome: 'X', ativo: true, precos: [], vigentes: {}, anual_no_cartao: null },
      { codigo: 'y', nome: 'Y', ativo: true, precos: [], vigentes: { anual: 100000 } },
    ]);
    f.detectChanges();
    expect(q('[data-plano="x"] [data-anual-resumo]')).toBeNull();
    expect(texto(q('[data-plano="y"] [data-anual-resumo]'))).toBe('Anual: à vista R$ 1.000,00');
    expect(texto(f.nativeElement)).not.toMatch(/undefined|NaN|null/);
  });

  it('CAX16_6_qa_o_campo_do_numero_adicional_vem_sem_valor_e_o_exemplo_fica_no_placeholder', () => {
    const campo = q<HTMLInputElement>('[data-plano="pro"] [data-adicional]')!;
    expect(campo.value).toBe('');
    expect(campo.placeholder).not.toMatch(/R\$/);
    expect(texto(q('[data-plano="pro"]'))).not.toMatch(/R\$ 97,00/);
  });
});
