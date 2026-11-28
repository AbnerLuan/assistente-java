// Spec C, C4: "Entrar com Google" no login e no cadastro (só com google: true na config pública) e a tela conta/google (troca do código, termos para quem é novo). API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { LoginPage } from '../login/login.page';
import { BotaoDoGoogle } from './botao-do-google';
import { CadastroPage } from './cadastro.page';
import { GooglePage } from './google.page';

const CODIGO = 'C'.repeat(43);
const DOCUMENTOS = [
  { documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1' },
  { documento: 'privacidade', titulo: 'Política de privacidade', versao: '1' },
];

let http: HttpTestingController;

function preparar(): void {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http.verify();
  localStorage.clear();
  history.replaceState(null, '', '/');
});

const sessao = () => ({ token: 'tok', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
const flushEu = () =>
  http.match('/api/eu').forEach((p) => p.flush({ tipo: 'usuario', id: 1, login: 'x', nome: 'x', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} }));

describe('Botão "Continuar com o Google" (C4)', () => {
  it('só aparece com google: true na config pública, e é uma navegação para o início do fluxo no servidor', () => {
    preparar();
    const fechado = TestBed.createComponent(BotaoDoGoogle);
    fechado.detectChanges();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
    fechado.detectChanges();
    expect((fechado.nativeElement as HTMLElement).querySelector('[data-entrar-google]')).toBeNull();

    const aberto = TestBed.createComponent(BotaoDoGoogle);
    aberto.detectChanges();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: false, google: true, email: false });
    aberto.detectChanges();
    const botao = (aberto.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>('[data-entrar-google]');
    expect(botao?.getAttribute('href')).toBe('/api/conta/google/inicio');
    expect(botao?.textContent).toContain('Continuar com o Google');
  });

  it('se a consulta falha o botão não aparece', () => {
    preparar();
    const f = TestBed.createComponent(BotaoDoGoogle);
    f.detectChanges();
    http.expectOne('/api/conta/config').flush({}, { status: 500, statusText: 'Erro' });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-entrar-google]')).toBeNull();
  });

  it('o login e o cadastro mostram o botão com google: true', () => {
    preparar();
    const login = TestBed.createComponent(LoginPage);
    login.detectChanges();
    // o login consulta a config duas vezes (links de conta e botão do Google)
    http.match('/api/conta/config').forEach((r) => r.flush({ cadastro_aberto: true, google: true, email: true }));
    login.detectChanges();
    expect((login.nativeElement as HTMLElement).querySelector('[data-entrar-google]')).not.toBeNull();
    const cadastro = TestBed.createComponent(CadastroPage);
    cadastro.detectChanges();
    http.expectOne('/api/conta/termos').flush([]);
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: true, email: true });
    cadastro.detectChanges();
    expect((cadastro.nativeElement as HTMLElement).querySelector('[data-entrar-google]')).not.toBeNull();
    // no cadastro, o divisor "ou com seu e-mail" vem junto com o botão
    expect((cadastro.nativeElement as HTMLElement).querySelector('[data-divisor-google]')?.textContent).toContain('ou com seu e-mail');
  });

  it('o login mostra o erro genérico e limpa o fragmento quando o retorno volta com #erro=google', () => {
    history.replaceState(null, '', '/admin/login#erro=google');
    preparar();
    const f = TestBed.createComponent(LoginPage);
    f.detectChanges();
    http.match('/api/conta/config').forEach((r) => r.flush({ cadastro_aberto: false, google: false, email: false }));
    f.detectChanges();
    expect(location.hash).toBe('');
    expect((f.nativeElement as HTMLElement).textContent).toContain('Não foi possível entrar com o Google');
  });
});

describe('Tela conta/google (C4)', () => {
  function abrir(hash = '#c=' + CODIGO) {
    history.replaceState(null, '', '/admin/conta/google' + hash);
    preparar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const f = TestBed.createComponent(GooglePage);
    f.detectChanges();
    return { f, navegar, el: f.nativeElement as HTMLElement };
  }

  it('tira o código da barra, troca por POST e abre a sessão de quem já tem conta', () => {
    const { navegar } = abrir();
    expect(location.hash).toBe('');
    expect(location.search).toBe('');
    const r = http.expectOne('/api/conta/google/trocar');
    // sem aceites na primeira volta; nunca Bearer (a troca é uma entrada)
    expect(r.request.body).toEqual({ codigo: CODIGO });
    expect(r.request.headers.has('Authorization')).toBe(false);
    r.flush(sessao());
    flushEu();
    expect(localStorage.getItem('assistente.token')).toBe('tok');
    expect(navegar).toHaveBeenCalledWith('/');
  });

  it('usuário novo: 409 aceite_pendente mostra os termos, exige o aceite e repete a troca com eles rumo à tela de espera', () => {
    const { f, navegar, el } = abrir();
    http.expectOne('/api/conta/google/trocar').flush({ detail: 'aceite_pendente', documentos: DOCUMENTOS }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(el.querySelectorAll('[data-aceite] a').length).toBe(2);
    // sem marcar não envia
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.querySelector('[data-erro]')).not.toBeNull();
    http.expectNone('/api/conta/google/trocar');
    const caixa = el.querySelector<HTMLInputElement>('input[type=checkbox]')!;
    caixa.checked = true;
    caixa.dispatchEvent(new Event('change'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/conta/google/trocar');
    expect(r.request.body).toEqual({
      codigo: CODIGO,
      aceites: [
        { documento: 'termos-de-uso', versao: '1' },
        { documento: 'privacidade', versao: '1' },
      ],
    });
    r.flush(sessao());
    flushEu();
    expect(navegar).toHaveBeenCalledWith('/conta/aguardando');
  });

  const casos: [number, Record<string, string>, string][] = [
    [410, { detail: 'codigo_invalido' }, 'venceu ou já foi usado'],
    [409, { detail: 'conta_existente' }, 'Já existe uma conta com este e-mail'],
    [409, { detail: 'conta_existente' }, 'Entre com seu e-mail e senha'],
    [401, { detail: 'conta_indisponivel' }, 'não está disponível'],
    [429, { detail: 'Muitas tentativas' }, 'Muitas tentativas'],
  ];
  for (const [status, corpo, texto] of casos) {
    it(`mostra o motivo sem detalhe técnico no ${status} e leva de volta ao login`, () => {
      const { f, el } = abrir();
      http.expectOne('/api/conta/google/trocar').flush(corpo, { status, statusText: 'x' });
      f.detectChanges();
      expect(el.querySelector('[data-erro-google]')?.textContent).toContain(texto);
      expect(el.querySelector('[data-erro-google] a')?.getAttribute('href')).toBe('/login');
      // o 401 da troca não derruba nada nem manda para o login: a tela mostra o motivo
      expect(localStorage.getItem('assistente.token')).toBeNull();
    });
  }

  it('sem código no fragmento não pede nada e mostra o link vencido', () => {
    const { f, el } = abrir('');
    f.detectChanges();
    http.expectNone('/api/conta/google/trocar');
    expect(el.querySelector('[data-erro-google]')?.textContent).toContain('venceu ou já foi usado');
  });
});
