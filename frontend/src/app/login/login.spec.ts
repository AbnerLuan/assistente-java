// Fase 1 da migração: tela de login com spartan. Ataque: mensagens por status (401/429/503/0/500),
// botão desabilitado durante o envio e com campo vazio, duplo envio, Enter (submit do form),
// 401 do login não é tratado como sessão expirada, e nada de label em caixa alta.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { semCadastro } from '../conta/sem-cadastro.testing';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService } from '../core/auth.service';
import { LoginPage } from './login.page';

@Component({ template: 'agentes' })
class Destino {}

const LOGIN = '/api/auth/login';

let http: HttpTestingController;

function configurar(token?: string): void {
  localStorage.clear();
  if (token) {
    localStorage.setItem('assistente.token', token);
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  }
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: LoginPage },
        { path: 'agentes', component: Destino },
      ]),
      provideHttpClient(withInterceptors([semCadastro, authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function campo(f: ComponentFixture<unknown>): HTMLInputElement {
  return el(f).querySelector('input#senha') as HTMLInputElement;
}

function botao(f: ComponentFixture<unknown>): HTMLButtonElement {
  return el(f).querySelector('button[type="submit"]') as HTMLButtonElement;
}

function form(f: ComponentFixture<unknown>): HTMLFormElement {
  return el(f).querySelector('form') as HTMLFormElement;
}

function erro(f: ComponentFixture<unknown>): string {
  return (el(f).querySelector('[role="alert"]')?.textContent ?? '').trim();
}

async function digitar(f: ComponentFixture<unknown>, valor: string): Promise<void> {
  const input = campo(f);
  input.value = valor;
  input.dispatchEvent(new Event('input'));
  await estabilizar(f);
}

async function enviar(f: ComponentFixture<unknown>): Promise<void> {
  form(f).dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(f);
}

async function abrir(): Promise<ComponentFixture<LoginPage>> {
  const f = TestBed.createComponent(LoginPage);
  await estabilizar(f);
  // Spec X: o administrador entra com usuário e senha (o formulário só com a senha acabou)
  const usuario = el(f).querySelector('input#usuario') as HTMLInputElement;
  usuario.value = 'dono';
  usuario.dispatchEvent(new Event('input'));
  await estabilizar(f);
  return f;
}

async function falharCom(
  status: number,
  corpo: unknown,
  statusText = 'Erro',
): Promise<ComponentFixture<LoginPage>> {
  const f = await abrir();
  await digitar(f, 'senha-errada');
  await enviar(f);
  const req = http.expectOne(LOGIN);
  if (status === 0) {
    req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  } else {
    req.flush(corpo as string | object | null, { status, statusText });
  }
  await estabilizar(f);
  return f;
}

afterEach(() => {
  // Spec X: o login é sempre com usuário, então todo login bem-sucedido pede as permissões ao /api/eu (o assunto de
  // spec13-eu-guard, não destes testes)
  http?.match('/api/eu');
  http?.verify();
  localStorage.clear();
});

describe('LoginPage: envio', () => {
  beforeEach(() => configurar());

  it('sucesso grava o token e redireciona para / (o guard leva à tela inicial)', async () => {
    const f = await abrir();
    const router = TestBed.inject(Router);
    await digitar(f, 'senha-certa');
    await enviar(f);
    const req = http.expectOne(LOGIN);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ usuario: 'dono', senha: 'senha-certa' });
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ token: 'tok-novo', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
    await estabilizar(f);
    await TestBed.inject(Router).navigated;
    await f.whenStable();
    expect(router.url).toBe('/');
    expect(localStorage.getItem('assistente.token')).toBe('tok-novo');
    expect(TestBed.inject(AuthService).autenticado()).toBe(true);
  });

  it('senha com acento, emoji e espaços nas pontas vai sem alteração', async () => {
    const f = await abrir();
    const senha = '  çãõ 🔐 ע‮  ';
    await digitar(f, senha);
    await enviar(f);
    const req = http.expectOne(LOGIN);
    expect(req.request.body).toEqual({ usuario: 'dono', senha });
    req.flush({ token: 't', expira_em: new Date(Date.now() + 60_000).toISOString() });
    await estabilizar(f);
  });

  it('botão fica desabilitado e mostra "Entrando" durante o envio', async () => {
    const f = await abrir();
    await digitar(f, 'x');
    expect(botao(f).disabled).toBe(false);
    await enviar(f);
    const req = http.expectOne(LOGIN);
    expect(botao(f).disabled).toBe(true);
    expect(botao(f).textContent).toContain('Entrando');
    req.flush({ detail: 'Senha errada' }, { status: 401, statusText: 'Unauthorized' });
    await estabilizar(f);
    expect(botao(f).disabled).toBe(false);
    expect(botao(f).textContent).toContain('Entrar');
    expect(botao(f).textContent).not.toContain('Entrando');
  });

  it('duplo envio (submit duas vezes) faz uma requisição só', async () => {
    const f = await abrir();
    await digitar(f, 'x');
    form(f).dispatchEvent(new Event('submit', { cancelable: true }));
    form(f).dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(f);
    const reqs = http.match(LOGIN);
    expect(reqs.length).toBe(1);
    reqs[0].flush({ detail: 'Senha errada' }, { status: 401, statusText: 'Unauthorized' });
    await estabilizar(f);
  });

  it('Enter envia: campo e botão submit estão no mesmo form, e o submit do form dispara o login', async () => {
    const f = await abrir();
    // Envio implícito do navegador exige input dentro de <form> com um botão type=submit
    expect(campo(f).form).toBe(form(f));
    expect(botao(f).form).toBe(form(f));
    expect(botao(f).type).toBe('submit');
    await digitar(f, 'x');
    // jsdom não faz envio implícito por teclado: o Enter chega ao Angular como submit do form
    campo(f).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await enviar(f);
    http.expectOne(LOGIN).flush({ token: 't', expira_em: new Date(Date.now() + 60_000).toISOString() });
    await estabilizar(f);
  });

  it('campo vazio: botão desabilitado e submit não chama a API', async () => {
    const f = await abrir();
    expect(botao(f).disabled).toBe(true);
    await enviar(f);
    http.expectNone(LOGIN);
    expect(erro(f)).toBe('');
  });

  it('apagar o que digitou volta a desabilitar o botão', async () => {
    const f = await abrir();
    await digitar(f, 'abc');
    expect(botao(f).disabled).toBe(false);
    await digitar(f, '');
    expect(botao(f).disabled).toBe(true);
    await enviar(f);
    http.expectNone(LOGIN);
  });

  it('campo é type=password e tem label associada', async () => {
    const f = await abrir();
    expect(campo(f).type).toBe('password');
    const label = el(f).querySelector('label[for="senha"]');
    expect(label?.textContent?.trim()).toBe('Senha');
  });
});

describe('LoginPage: mensagens de erro', () => {
  beforeEach(() => configurar());

  it('401: senha incorreta sem detalhe do servidor, sem limpar sessão nem navegar', async () => {
    const f = await falharCom(401, { detail: 'Senha errada' }, 'Unauthorized');
    expect(erro(f)).toBe(
      'Usuário ou senha incorretos. Confira com o administrador do painel.',
    );
    // Spec 40: o sucesso agora navega para "/" (o guard escolhe a tela); sem sucesso, nada navegou
    expect(TestBed.inject(Router).navigated).toBe(false);
    expect(campo(f).getAttribute('aria-invalid')).toBe('true');
    expect(campo(f).getAttribute('aria-describedby')).toBe('erro-login');
    expect(el(f).querySelector('#erro-login')).not.toBeNull();
  });

  it('429 usa o detail do backend', async () => {
    const f = await falharCom(
      429,
      { detail: 'Muitas tentativas erradas: espere um minuto' },
      'Too Many Requests',
    );
    expect(erro(f)).toBe('Muitas tentativas erradas: espere um minuto');
  });

  it('429 sem detail usa a mensagem padrão', async () => {
    const f = await falharCom(429, null, 'Too Many Requests');
    expect(erro(f)).toContain('Muitas tentativas erradas');
    expect(erro(f)).toContain('Espere um minuto');
  });

  // Spec 22: a tela é pública; o detail do 503 cita variáveis e o .env e não aparece mais.
  it('503 com detail que cita variáveis mostra o texto fixo, sem o detail', async () => {
    const f = await falharCom(
      503,
      { detail: 'ADMIN_PASSWORD e JWT_SECRET precisam estar no .env: a API fica desligada' },
      'Service Unavailable',
    );
    expect(erro(f)).toBe(
      'O painel não está configurado no servidor. Avise o administrador do painel.',
    );
    expect(erro(f)).not.toContain('ADMIN_PASSWORD');
    expect(erro(f)).not.toContain('.env');
  });

  // O semPonto agora só vale no ramo "outros" (5xx/422 com detail); aqui sobra o texto fixo.
  it('503 com detail terminando em ponto mostra o texto fixo, sem ponto duplo', async () => {
    const f = await falharCom(503, { detail: 'JWT_SECRET curto.  ' }, 'Service Unavailable');
    expect(erro(f)).toBe(
      'O painel não está configurado no servidor. Avise o administrador do painel.',
    );
    expect(erro(f)).not.toContain('JWT_SECRET');
    expect(erro(f)).not.toContain('..');
  });

  it('503 sem corpo ainda diz o que fazer', async () => {
    const f = await falharCom(503, null, 'Service Unavailable');
    expect(erro(f)).toContain('Avise o administrador do painel.');
  });

  it('status 0: sem conexão com o servidor', async () => {
    const f = await falharCom(0, null);
    expect(erro(f)).toBe(
      'Sem conexão com o servidor. Confira se o painel está no ar e tente de novo.',
    );
  });

  it('500 com corpo HTML não mostra o HTML e diz para tentar de novo', async () => {
    const f = await falharCom(500, '<html><body>Internal Server Error</body></html>', 'ISE');
    expect(erro(f)).not.toContain('<html');
    expect(erro(f)).toContain('Tente de novo em instantes.');
    expect(erro(f)).not.toMatch(/desculp/i);
  });

  it('422 com lista de validação vira texto legível', async () => {
    const f = await falharCom(
      422,
      { detail: [{ loc: ['body', 'senha'], msg: 'Field required' }] },
      'Unprocessable',
    );
    expect(erro(f)).toContain('senha: Field required');
    expect(erro(f)).not.toContain('[object Object]');
  });

  it('nova tentativa apaga a mensagem de erro anterior', async () => {
    const f = await falharCom(401, { detail: 'Senha errada' }, 'Unauthorized');
    expect(erro(f)).not.toBe('');
    await digitar(f, 'outra');
    await enviar(f);
    expect(erro(f)).toBe('');
    http.expectOne(LOGIN).flush({ token: 't', expira_em: new Date(Date.now() + 60_000).toISOString() });
    await estabilizar(f);
  });

  it('erro não pede desculpa e não é vago em nenhum status', async () => {
    for (const [status, corpo] of [
      [401, null],
      [429, null],
      [503, null],
      [0, null],
      [500, null],
      [502, 'Bad Gateway'],
    ] as const) {
      TestBed.resetTestingModule();
      configurar();
      const f = await falharCom(status, corpo);
      const msg = erro(f);
      expect(msg.length, `status ${status}`).toBeGreaterThan(20);
      expect(msg, `status ${status}`).not.toMatch(/desculp|ops|algo deu errado/i);
      expect(msg, `status ${status}`).not.toMatch(/\.\./);
      http.verify();
    }
  });
});

describe('LoginPage: sessão já aberta', () => {
  it('com token válido, abrir /login manda para / (o guard leva à tela inicial)', async () => {
    configurar('tok-valido');
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/login');
    // Sem router-outlet no TestBed: a página é criada à mão, como o outlet faria
    TestBed.createComponent(LoginPage);
    await new Promise((r) => setTimeout(r, 0));
    expect(router.url).toBe('/');
  });
});

describe('LoginPage: caixa alta', () => {
  beforeEach(() => configurar());

  it('nenhum elemento usa a classe uppercase nem text-transform inline', async () => {
    const f = await falharCom(401, null, 'Unauthorized');
    const todos = Array.from(el(f).querySelectorAll('*')) as HTMLElement[];
    for (const e of [el(f), ...todos]) {
      expect(e.className?.toString() ?? '').not.toMatch(/(^|\s|:)uppercase(\s|$)/);
      expect(e.style?.textTransform ?? '').not.toBe('uppercase');
    }
  });

  it('título, label e botão estão em sentence case', async () => {
    const f = await abrir();
    const textos = ['h1', 'label', 'button'].map(
      (s) => el(f).querySelector(s)?.textContent?.trim() ?? '',
    );
    for (const t of textos) {
      expect(t).not.toBe('');
      expect(t, t).not.toBe(t.toUpperCase());
      expect(t[0], t).toBe(t[0].toUpperCase());
      expect(t.slice(1), t).toBe(t.slice(1).toLowerCase());
    }
  });
});
