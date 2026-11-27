// Spec C, C1, item 7: a tela "Novo cliente" da equipe (D12). A senha temporária aparece uma vez e não fica guardada.
// API simulada (HttpTestingController); só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NovoClientePage } from './novo-cliente.page';

const CRIADO = { cliente_id: 7, usuario_id: 3, login: 'ana@clinica.example', senha_temporaria: 'Xk9mPq2LrT7vWz4B' };

let http: HttpTestingController;
let f: ComponentFixture<NovoClientePage>;

const el = () => f.nativeElement as HTMLElement;
const q = <T extends Element>(s: string) => el().querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(id: string, valor: string): void {
  const i = q<HTMLInputElement>('#' + id)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function preencher(): void {
  digitar('cliente-nome', 'Clínica Exemplo');
  digitar('cliente-responsavel', 'Ana Exemplo');
  digitar('cliente-email', 'Ana@Clinica.Example');
}

function enviar(): void {
  q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
  f.detectChanges();
}

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  f = TestBed.createComponent(NovoClientePage);
  f.detectChanges();
});

afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Novo cliente (C1)', () => {
  it('campo vazio ou e-mail com + não chama a API e marca os campos', () => {
    digitar('cliente-email', 'ana+x@clinica.example');
    enviar();
    http.expectNone('/api/equipe/clientes');
    expect(texto(q('[data-erro]'))).toContain('Corrija os campos marcados');
    expect(el().querySelectorAll('.otz-campo--invalido').length).toBe(3);
  });

  it('envia o corpo do contrato, com e-mail normalizado, e mostra a senha uma vez com copiar', async () => {
    preencher();
    enviar();
    const r = http.expectOne('/api/equipe/clientes');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({
      nome: 'Clínica Exemplo',
      nicho: 'estetica',
      responsavel: { nome: 'Ana Exemplo', email: 'ana@clinica.example' },
    });
    r.flush(CRIADO, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(texto(q('[data-senha]'))).toBe(CRIADO.senha_temporaria);
    expect(texto(q('[data-login]'))).toBe(CRIADO.login);
    expect(texto(q('[data-cliente-id]'))).toBe('7');

    const escrever = vi.fn(() => Promise.resolve());
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: escrever }, configurable: true });
    q<HTMLButtonElement>('[data-copiar]')!.click();
    await f.whenStable();
    f.detectChanges();
    expect(escrever).toHaveBeenCalledWith(CRIADO.senha_temporaria);
    expect(texto(q('[data-copiar]'))).toContain('Copiada');
  });

  it('a senha não vai para o armazenamento do navegador nem sobrevive a "Criar outro cliente"', () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush(CRIADO, { status: 201, statusText: 'Created' });
    f.detectChanges();
    const guardado = JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage });
    expect(guardado).not.toContain(CRIADO.senha_temporaria);
    q<HTMLButtonElement>('[data-outro]')!.click();
    f.detectChanges();
    expect(el().textContent).not.toContain(CRIADO.senha_temporaria);
    expect(q<HTMLInputElement>('#cliente-nome')!.value).toBe('');
  });

  it('o link de aceite leva o número do cliente', () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush(CRIADO, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(q<HTMLAnchorElement>('[data-aceite]')!.getAttribute('href')).toBe('/equipe/clientes/aceite?cliente=7');
  });

  it('409 diz que o e-mail já é login; 422 mostra a mensagem do servidor; a senha não aparece', () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush({ detail: 'x' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toContain('já é login de outro usuário');
    expect(q('[data-senha]')).toBeNull();

    enviar();
    http.expectOne('/api/equipe/clientes').flush({ detail: 'Nome inválido' }, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toBe('Nome inválido');
  });
});
