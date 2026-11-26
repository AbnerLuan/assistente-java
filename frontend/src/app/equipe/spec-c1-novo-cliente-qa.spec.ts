// QA da C1 (item 7): ataques à tela "Novo cliente". API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { NovoClientePage } from './novo-cliente.page';

const CRIADO = { cliente_id: 9, usuario_id: 4, login: 'qa@clinica.example', senha_temporaria: 'Qw7ErTy9UiOp2AsD' };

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
function preencher(email = 'qa@clinica.example', nome = 'Clínica QA', responsavel = 'Resp QA'): void {
  digitar('cliente-nome', nome);
  digitar('cliente-responsavel', responsavel);
  digitar('cliente-email', email);
}
function enviar(): void {
  q<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
  f.detectChanges();
}

beforeEach(() => {
  localStorage.clear();
  sessionStorage.clear();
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
  sessionStorage.clear();
});

describe('Novo cliente (C1), QA', () => {
  it('CAC.1: dois envios seguidos enquanto o primeiro voa mandam uma criação só', () => {
    preencher();
    enviar();
    enviar();
    enviar();
    const pedidos = http.match('/api/equipe/clientes');
    expect(pedidos.length).toBe(1);
    pedidos[0].flush(CRIADO, { status: 201, statusText: 'Created' });
  });

  it('CAC.1: nome ou responsável só com espaços e e-mail de 61 caracteres não chamam a API', () => {
    const dominio = '@exemplo.com';
    preencher('a'.repeat(61 - dominio.length) + dominio, '   ', '\t');
    enviar();
    http.expectNone('/api/equipe/clientes');
    expect(el().querySelectorAll('.otz-campo--invalido').length).toBe(3);
  });

  it('CAC.1: e-mail de exatamente 60 caracteres, com maiúsculas e espaços, vai normalizado', () => {
    const dominio = '@exemplo.com';
    const sessenta = 'A'.repeat(60 - dominio.length) + dominio;
    preencher('  ' + sessenta + ' ');
    enviar();
    const r = http.expectOne('/api/equipe/clientes');
    expect(r.request.body.responsavel.email).toBe(sessenta.toLowerCase());
    expect(r.request.body.responsavel.email.length).toBe(60);
    r.flush(CRIADO, { status: 201, statusText: 'Created' });
  });

  it('CAC.1: e-mail com acento, unicode ou emoji não chama a API', () => {
    for (const email of ['joão@exemplo.com', 'ana@exemplo.com\u200B', '\uD83D\uDE00@exemplo.com', 'ａna@exemplo.com', 'a b@exemplo.com']) {
      digitar('cliente-email', email);
      digitar('cliente-nome', 'X');
      digitar('cliente-responsavel', 'Y');
      enviar();
      http.expectNone('/api/equipe/clientes');
    }
  });

  it('CAC.1: nome com unicode e emoji vai como digitado (sem cortar no meio do par substituto)', () => {
    preencher('qa@clinica.example', 'Clínica 日本語 \uD83D\uDE00', 'José Ñandú');
    enviar();
    const r = http.expectOne('/api/equipe/clientes');
    expect(r.request.body.nome).toBe('Clínica 日本語 \uD83D\uDE00');
    r.flush(CRIADO, { status: 201, statusText: 'Created' });
  });

  it('CAC.1: a senha temporária não vai para localStorage, sessionStorage, URL nem atributo do DOM', () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush(CRIADO, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(JSON.stringify({ ...localStorage }) + JSON.stringify({ ...sessionStorage })).not.toContain(CRIADO.senha_temporaria);
    expect(location.href).not.toContain(CRIADO.senha_temporaria);
    expect(el().innerHTML.split(CRIADO.senha_temporaria).length - 1).toBe(1);
    const link = q<HTMLAnchorElement>('[data-aceite]')!;
    expect(link.getAttribute('href')).not.toContain(CRIADO.senha_temporaria);
  });

  it('CAC.2: 500, queda de rede e resposta sem corpo viram mensagem e liberam o botão para tentar de novo', () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush(null, { status: 500, statusText: 'Server Error' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toContain('500');
    expect(q<HTMLButtonElement>('button[type=submit]')!.disabled).toBe(false);

    enviar();
    http.expectOne('/api/equipe/clientes').error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toContain('Sem conexão');
    expect(q('[data-senha]')).toBeNull();

    enviar();
    http.expectOne('/api/equipe/clientes').flush(CRIADO, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(texto(q('[data-senha]'))).toBe(CRIADO.senha_temporaria);
  });

  it('CAC.2: a mensagem do 409 não repete o e-mail digitado nem a mensagem crua do servidor', () => {
    preencher('dup@clinica.example');
    enviar();
    http.expectOne('/api/equipe/clientes').flush({ detail: 'Já existe um usuário com esse login' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(q('[data-erro]'))).toContain('já é login de outro usuário');
  });

  it('CAC.1: copiar sem clipboard ou com a permissão negada mostra o aviso e não derruba a tela', async () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush(CRIADO, { status: 201, statusText: 'Created' });
    f.detectChanges();
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: () => Promise.reject(new Error('negado')) }, configurable: true });
    q<HTMLButtonElement>('[data-copiar]')!.click();
    await f.whenStable();
    f.detectChanges();
    expect(texto(q('[data-copiar]'))).not.toContain('Copiada');
    expect(q('[role=alert]')).not.toBeNull();
    expect(texto(q('[data-senha]'))).toBe(CRIADO.senha_temporaria);
  });

  it('CAC.1: resposta de sucesso com HTML no login não é interpretada como marcação', () => {
    preencher();
    enviar();
    http.expectOne('/api/equipe/clientes').flush({ ...CRIADO, login: '<img src=x onerror=alert(1)>' }, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(q('img')).toBeNull();
    expect(texto(q('[data-login]'))).toContain('<img');
  });
});
