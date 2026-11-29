// Spec Y (CAY.9): o login com a marca Deu Retorno só no ATENDIMENTO (onde GET /api/conta/config existe); no PESSOAL (404) fica o login de sempre.
// API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { LoginPage } from './login.page';

let http: HttpTestingController;

function abrir(config: { cadastro_aberto: boolean; google: boolean } | null) {
  localStorage.clear();
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(LoginPage);
  f.detectChanges();
  // o login, os links de conta e o botão do Google consultam a config pública
  for (const r of http.match('/api/conta/config')) {
    if (config) r.flush({ ...config, email: true });
    else r.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  }
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

afterEach(() => {
  http.match('/api/eu');
  http.verify();
  localStorage.clear();
});

describe('Login com a marca (Y)', () => {
  it('no ATENDIMENTO usa a moldura da marca, com o logo do kit, um só botão coral e os mesmos campos', () => {
    const { el } = abrir({ cadastro_aberto: true, google: false });
    expect(el.querySelector('app-moldura-de-entrada')).not.toBeNull();
    expect(el.querySelector('app-tela-entrada')).toBeNull();
    expect(el.querySelectorAll('main').length).toBe(1);
    expect(el.querySelectorAll('h1').length).toBe(1);
    expect(texto(el.querySelector('h1'))).toBe('Entrar');
    expect(el.querySelector('img.moldura__logo')?.getAttribute('src')).toBe('/admin/marca/deu-retorno-logo-horizontal-negativo.svg');
    expect(el.querySelector('label[for=usuario]')).not.toBeNull();
    expect(el.querySelector('label[for=senha]')).not.toBeNull();
    expect(el.querySelector<HTMLInputElement>('#senha')!.type).toBe('password');
    expect(el.querySelectorAll('.dr-botao:not(.dr-botao--contorno)').length).toBe(1);
    // com o cadastro aberto, "Ainda não tem conta? Criar conta" leva ao cadastro
    expect(texto(el.querySelector('[data-moldura-link]'))).toBe('Ainda não tem conta? Criar conta');
    expect(el.querySelector('[data-moldura-link] a')?.getAttribute('href')).toBe('/cadastro');
    // sem Google, nem botão nem divisor
    expect(el.querySelector('[data-entrar-google]')).toBeNull();
    expect(el.querySelector('[data-divisor-google]')).toBeNull();
  });

  it('com o cadastro fechado, sem o link para criar conta', () => {
    const { el } = abrir({ cadastro_aberto: false, google: false });
    expect(el.querySelector('app-moldura-de-entrada')).not.toBeNull();
    expect(el.querySelector('[data-moldura-link]')).toBeNull();
    expect(el.querySelector('[data-moldura-link-celular]')).toBeNull();
  });

  it('com Google, o botão e o divisor "ou com seu e-mail" (spec Z, E1)', () => {
    const { el } = abrir({ cadastro_aberto: true, google: true });
    expect(el.querySelector('[data-entrar-google]')?.getAttribute('href')).toBe('/api/conta/google/inicio');
    expect(texto(el.querySelector('[data-divisor-google]'))).toBe('ou com seu e-mail');
  });

  it('no PESSOAL (config 404) o login fica no layout de sempre', () => {
    const { el } = abrir(null);
    expect(el.querySelector('app-moldura-de-entrada')).toBeNull();
    expect(el.querySelector('app-tela-entrada')).not.toBeNull();
    expect(el.querySelector('section.otz-card')).not.toBeNull();
  });

  it('o envio, o "Entrando…" e o erro de senha funcionam igual na moldura', () => {
    const { f, el } = abrir({ cadastro_aberto: true, google: false });
    const usuario = el.querySelector<HTMLInputElement>('#usuario')!;
    const senha = el.querySelector<HTMLInputElement>('#senha')!;
    usuario.value = 'ana';
    usuario.dispatchEvent(new Event('input'));
    senha.value = 'segredo-de-teste';
    senha.dispatchEvent(new Event('input'));
    f.detectChanges();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    const botao = el.querySelector<HTMLButtonElement>('button[type=submit]')!;
    expect(botao.disabled).toBe(true);
    expect(botao.getAttribute('aria-busy')).toBe('true');
    expect(texto(botao)).toBe('Entrando…');
    const req = http.expectOne('/api/auth/login');
    expect(req.request.body).toEqual({ usuario: 'ana', senha: 'segredo-de-teste' });
    req.flush({ detail: 'x' }, { status: 401, statusText: 'Unauthorized' });
    f.detectChanges();
    expect(texto(el.querySelector('p#erro-login'))).toBe('Usuário ou senha incorretos. Confira com o administrador do painel.');
    expect(senha.getAttribute('aria-invalid')).toBe('true');
    expect(el.querySelector('.dr-campo--invalido #senha')).not.toBeNull();
  });
});
