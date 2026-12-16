// Spec X, lote 4 (CAX16.6 a CAX16.8): Planos e preços: placeholder sem "R$", "Desligar o plano" em perigo e separado, e o anual no cartão (parcelas x parcela) ao lado do à vista.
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

describe('Spec X lote 4: CAX16.6 Planos e preços', () => {
  it('CAX16.6: o exemplo dos campos vira texto de ajuda embaixo do campo ("Exemplo: 97,00"), sem placeholder com valor', () => {
    const cartao = q('[data-plano="essencial"]')!;
    for (const campo of ['[data-adicional]', '[data-anual-parcelas]', '[data-anual-parcela]']) {
      const entrada = cartao.querySelector<HTMLInputElement>(campo)!;
      expect(entrada.placeholder, campo).toBe('');
      if (campo === '[data-adicional]') expect(entrada.value, campo).toBe('');
      const ajuda = cartao.querySelector(`#${entrada.getAttribute('aria-describedby')}`)!;
      expect(ajuda.className).toContain('otz-campo__ajuda');
      expect(entrada.closest('.otz-campo')!.contains(ajuda)).toBe(true);
    }
    expect(Array.from(cartao.querySelectorAll('[data-exemplo]')).map((e) => texto(e))).toEqual(['Exemplo: 97,00', 'Exemplo: 12', 'Exemplo: 237,00']);
  });

  it('CAX16.6: o preço novo também traz o exemplo como ajuda, não como placeholder', () => {
    clicar('[data-plano="essencial"] [data-abrir-preco-novo]');
    const valor = q<HTMLInputElement>('[data-plano="essencial"] [data-preco-novo] [data-valor]')!;
    expect(valor.placeholder).toBe('');
    expect(texto(q('[data-plano="essencial"] [data-preco-novo] [data-exemplo]'))).toBe('Exemplo: 297,00');
  });

  it('a parcela do anual no cartão acima de R$ 100.000,00 é recusada na tela, como no servidor', () => {
    const parcelas = q<HTMLInputElement>('[data-plano="essencial"] [data-anual-parcelas]')!;
    const parcela = q<HTMLInputElement>('[data-plano="essencial"] [data-anual-parcela]')!;
    parcelas.value = '12';
    parcelas.dispatchEvent(new Event('input'));
    parcela.value = '100.000,01';
    parcela.dispatchEvent(new Event('input'));
    clicar('[data-plano="essencial"] [data-salvar-anual]');
    expect(texto(q('[data-erro]'))).toContain('R$ 100.000,00');
    expect(q('[data-confirmar]')).toBeNull();
  });

  it('"Desligar o plano" fica no fim do cartão, em perigo e separado do preço novo; pede confirmação com motivo', () => {
    const cartao = q('[data-plano="essencial"]')!;
    const desligar = cartao.querySelector<HTMLButtonElement>('[data-ligar]')!;
    expect(texto(desligar)).toBe('Desligar o plano');
    expect(desligar.className).toContain('otz-botao--perigo');
    expect(desligar.closest('.planos__fim')).not.toBeNull();
    expect(cartao.querySelector('[data-abrir-preco-novo]')!.closest('.planos__fim')).toBeNull();
    clicar('[data-plano="essencial"] [data-ligar]');
    http.expectOne('/api/equipe/planos/essencial/assinaturas').flush([]);
    f.detectChanges();
    expect(q('[data-confirmacao-titulo]')).not.toBeNull();
    // nada foi enviado ainda: a confirmação com motivo vem antes
    http.expectNone('/api/equipe/planos/essencial');
  });
});

describe('Spec X lote 4: CAX16.7 anual no cartão', () => {
  it('mostra as duas formas lado a lado: à vista e parcelado, com o total', () => {
    expect(texto(q('[data-plano="essencial"] [data-anual-resumo]'))).toBe('Anual: à vista R$ 2.673,00 · 12x de R$ 237,00 no cartão (R$ 2.844,00)');
    expect(texto(q('[data-plano="pro"] [data-anual-resumo]'))).toBe('Anual: à vista R$ 4.473,00');
    expect(q<HTMLInputElement>('[data-plano="essencial"] [data-anual-parcelas]')!.value).toBe('12');
    expect(q<HTMLInputElement>('[data-plano="essencial"] [data-anual-parcela]')!.value).toBe('R$ 237,00');
    expect(q<HTMLInputElement>('[data-plano="pro"] [data-anual-parcelas]')!.value).toBe('');
  });

  it('cadastra parcelas e valor da parcela com motivo; não cria cobrança parcelada', () => {
    digitar('[data-plano="pro"] [data-anual-parcelas]', '10');
    digitar('[data-plano="pro"] [data-anual-parcela]', '470,50');
    clicar('[data-plano="pro"] [data-salvar-anual]');
    expect(texto(q('[data-confirmacao]'))).toContain('10x de R$ 470,50 (R$ 4.705,00). O cliente paga pela fatura da 1ª parcela, no cartão.');
    http.expectNone('/api/equipe/planos/pro');
    digitar('[data-motivo]', 'combinado com a clínica');
    clicar('[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/pro');
    expect(r.request.method).toBe('PATCH');
    expect(r.request.body).toEqual({ anual_no_cartao: { parcelas: 10, parcela_centavos: 47050 }, motivo: 'combinado com a clínica' });
    r.flush({});
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('os dois campos vazios tiram o anual no cartão', () => {
    digitar('[data-plano="essencial"] [data-anual-parcelas]', '');
    digitar('[data-plano="essencial"] [data-anual-parcela]', '');
    clicar('[data-plano="essencial"] [data-salvar-anual]');
    expect(texto(q('[data-confirmacao]'))).toContain('fica sem anual no cartão');
    digitar('[data-motivo]', 'tirei do cartão');
    clicar('[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/essencial');
    expect(r.request.body).toEqual({ anual_no_cartao: null, motivo: 'tirei do cartão' });
    r.flush({});
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it.each([
    ['1', '100,00'],
    ['25', '100,00'],
    ['abc', '100,00'],
    ['12', ''],
    ['12', '0'],
    ['', '100,00'],
  ])('%j parcelas e parcela %j são recusadas antes de chamar a API', (parcelas, parcela) => {
    digitar('[data-plano="pro"] [data-anual-parcelas]', parcelas);
    digitar('[data-plano="pro"] [data-anual-parcela]', parcela);
    clicar('[data-plano="pro"] [data-salvar-anual]');
    expect(q('[data-confirmacao]')).toBeNull();
    expect(q('[data-erro], .otz-mensagem--erro')).not.toBeNull();
    http.expectNone('/api/equipe/planos/pro');
  });
});
