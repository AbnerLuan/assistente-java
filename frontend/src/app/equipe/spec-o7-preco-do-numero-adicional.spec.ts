// Spec O, O7 (item 1): o preço de cada número de WhatsApp adicional é só cadastro em Planos e preços (sem cobrança automática). Campo em reais por plano, confirmação com motivo,
// centavos no corpo; vazio apaga; valor inválido não chama o servidor. Componente real, API simulada.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { PlanoDaEquipe } from './cobranca.service';
import { PlanosPage } from './planos.page';

const PLANOS: PlanoDaEquipe[] = [
  { codigo: 'essencial', nome: 'Essencial', ativo: true, precos: [], vigentes: { mensal: 29700, anual: null }, preco_numero_adicional_centavos: 9700 },
  { codigo: 'pro', nome: 'Pro', ativo: true, precos: [], vigentes: { mensal: 49700, anual: null }, preco_numero_adicional_centavos: null },
];

let http: HttpTestingController;

function abrir(): ComponentFixture<PlanosPage> {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(PlanosPage);
  http.expectOne('/api/equipe/planos').flush(PLANOS);
  f.detectChanges();
  return f;
}

afterEach(() => {
  http?.verify();
  localStorage.clear();
  TestBed.resetTestingModule();
});

const q = <T extends Element>(f: ComponentFixture<unknown>, s: string) => (f.nativeElement as HTMLElement).querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = q<HTMLInputElement>(f, seletor)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function clicar(f: ComponentFixture<unknown>, seletor: string): void {
  q<HTMLButtonElement>(f, seletor)!.click();
  f.detectChanges();
}

describe('O7: preço do número de WhatsApp adicional em Planos e preços', () => {
  it('mostra o preço já cadastrado em reais (ou vazio) e avisa que não há cobrança automática', () => {
    const f = abrir();
    expect(q<HTMLInputElement>(f, '[data-plano="essencial"] [data-adicional]')!.value).toBe('R$ 97,00');
    expect(q<HTMLInputElement>(f, '[data-plano="pro"] [data-adicional]')!.value).toBe('');
    expect(texto(q(f, '[data-plano="pro"] [data-adicional-ajuda]'))).toContain('Só fica cadastrado');
  });

  it('salva o preço em centavos com o motivo (nada é cobrado por ele)', () => {
    const f = abrir();
    digitar(f, '[data-plano="pro"] [data-adicional]', '120,00');
    clicar(f, '[data-plano="pro"] [data-salvar-adicional]');
    expect(texto(q(f, '[data-confirmacao]'))).toContain('R$ 120,00');
    expect(texto(q(f, '[data-confirmacao]'))).toContain('sem cobrança automática');
    http.expectNone('/api/equipe/planos/pro');
    digitar(f, '[data-motivo]', 'combinado com o cliente');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/pro');
    expect(r.request.method).toBe('PATCH');
    expect(r.request.body).toEqual({ preco_numero_adicional_centavos: 12000, motivo: 'combinado com o cliente' });
    r.flush({ codigo: 'pro' });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('campo vazio apaga o preço (null no corpo)', () => {
    const f = abrir();
    digitar(f, '[data-plano="essencial"] [data-adicional]', '');
    clicar(f, '[data-plano="essencial"] [data-salvar-adicional]');
    digitar(f, '[data-motivo]', 'tirei o preço');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/essencial');
    expect(r.request.body).toEqual({ preco_numero_adicional_centavos: null, motivo: 'tirei o preço' });
    r.flush({ codigo: 'essencial' });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('valor que não é dinheiro não chama o servidor', () => {
    const f = abrir();
    digitar(f, '[data-plano="pro"] [data-adicional]', 'abc');
    clicar(f, '[data-plano="pro"] [data-salvar-adicional]');
    expect(texto(q(f, '[data-erro]'))).toContain('Informe o preço em reais');
    expect(q(f, '[data-confirmacao]')).toBeNull();
    http.expectNone('/api/equipe/planos/pro');
  });
});
