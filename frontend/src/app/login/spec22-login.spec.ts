// QA da spec 22 (painel): Login no design system do Otimiza (LoginPage, fora da casca).
// CA22.1 (só otz-/pi/tela-entrada/login__, host sem classe, sem hlm/brn/ng-icon/hlm-spinner),
// CA22.3 (normal e vazio), CA22.4 (carregando, duplo envio, corpo), CA22.5 (401 como erro de campo,
// foco na senha), CA22.6 (outros erros no topo do form, foco na mensagem, 503 fixo), CA22.7 (passe
// recusado com e sem sessão), CA22.17 (vocabulário e segredos), CA22.18 (status, ícones, nomes).
// Ataques: Enter com campos vazios, duplo envio, valor preenchido sem evento input (autofill),
// espaços nas bordas, unicode/emoji/RTL na senha, senha de 128 e 129, usuário de 60 com espaços,
// detail hostil (HTML, com variáveis, terminado em ponto), 401 seguido de 503 e de sucesso, resposta
// atrasada depois de sair da tela, senha nunca no DOM fora do value do input.
// API sempre simulada (HttpTestingController); dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { config as rxjsConfig } from 'rxjs';
import { RouterTestingHarness } from '@angular/router/testing';
import { semCadastro } from '../conta/sem-cadastro.testing';
import { authInterceptor } from '../core/auth.interceptor';
import { AuthService } from '../core/auth.service';
import { LoginPage } from './login.page';

@Component({ template: 'destino' })
class Destino {}

const LOGIN = '/api/auth/login';
const AVISO = 'Não foi possível entrar pelo outro painel; entre com a senha';
const TXT_503 = 'O painel não está configurado no servidor. Avise o administrador do painel.';
const TXT_5XX = 'O servidor não conseguiu concluir a entrada. Tente de novo em instantes.';
const TXT_0 ='Sem conexão com o servidor. Confira se o painel está no ar e tente de novo.';
// Spec X: o login sem usuário acabou; o 401 tem um texto só
const TXT_401 = 'Usuário ou senha incorretos. Confira com o administrador do painel.';
const TXT_401_USUARIO = 'Usuário ou senha incorretos. Confira com o administrador do painel.';
const SENHA = 'senhaexemplo1';

let http: HttpTestingController;
let anexados: HTMLElement[] = [];

function futuro(ms = 3_600_000): string {
  return new Date(Date.now() + ms).toISOString();
}

function configurar(sessao = false): void {
  localStorage.clear();
  if (sessao) {
    localStorage.setItem('assistente.token', 'tok-exemplo-antigo');
    localStorage.setItem('assistente.expira_em', futuro());
  }
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: LoginPage },
        { path: 'agentes', component: Destino },
        { path: '', component: Destino, pathMatch: 'full' },
      ]),
      provideHttpClient(withInterceptors([semCadastro, authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

async function estabilizar(f: { detectChanges(): void }, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function texto(e: Element | null | undefined): string {
  return (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

const senha = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLInputElement>('#senha')!;
const usuario = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLInputElement>('#usuario')!;
const botao = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!;
const form = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLFormElement>('form')!;

async function digitar(f: ComponentFixture<unknown>, campo: HTMLInputElement, valor: string): Promise<void> {
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

async function enviar(f: ComponentFixture<unknown>): Promise<void> {
  form(f).dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(f, 1);
}

// Spec X: o administrador entra com usuário e senha; por padrão os testes abrem com o usuário `dono` já digitado.
// `modoUsuario` deixa o campo Usuário em branco.
async function abrir(anexar = false, modoUsuario = false): Promise<ComponentFixture<LoginPage>> {
  const f = TestBed.createComponent(LoginPage);
  if (anexar) {
    document.body.appendChild(f.nativeElement);
    anexados.push(f.nativeElement);
  }
  await estabilizar(f);
  if (!modoUsuario) {
    await digitar(f, usuario(f), 'dono');
  }
  return f;
}

function responder(req: TestRequest, status: number, corpo: unknown): void {
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
  else req.flush(corpo as string | object | null, { status, statusText: 'x' });
}

async function falharCom(
  status: number,
  corpo: unknown,
  opcoes: { usuario?: string; anexar?: boolean } = {},
): Promise<ComponentFixture<LoginPage>> {
  const f = await abrir(opcoes.anexar ?? true, opcoes.usuario !== undefined);
  if (opcoes.usuario !== undefined) await digitar(f, usuario(f), opcoes.usuario);
  await digitar(f, senha(f), SENHA);
  await enviar(f);
  responder(http.expectOne(LOGIN), status, corpo);
  await estabilizar(f);
  return f;
}

// CA22.1: toda classe é otz-, pi, ou dos prefixos locais; nada de hlm/brn/ng-icon/hlm-spinner.
function classesForaDoDesignSystem(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  const host = raiz;
  if (host.classList.length) ruins.push(`host: ${host.className}`);
  for (const e of Array.from(raiz.querySelectorAll<HTMLElement>('*'))) {
    if (e.closest('app-apoio')) continue;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) {
      if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    }
    for (const c of Array.from(e.classList)) {
      if (!/^(otz-|pi$|pi-|tela-entrada|login__)/.test(c)) ruins.push(`${tag}.${c}`);
    }
  }
  return ruins;
}

const PROIBIDOS = [/assistente/i, /(?<![\p{L}])bot(?![\p{L}])/iu, /evolution|manager/i, /[A-Z]+_[A-Z_]+/, /\.env\b/];

// CA22.17: texto visível e title/aria-label/placeholder/alt fora do [data-marca].
function vocabularioRuim(raiz: HTMLElement): string[] {
  const clone = raiz.cloneNode(true) as HTMLElement;
  clone.querySelectorAll('[data-marca]').forEach((e) => e.remove());
  const textos = [clone.textContent ?? ''];
  for (const e of Array.from(clone.querySelectorAll('*'))) {
    for (const a of ['title', 'aria-label', 'placeholder', 'alt']) {
      const v = e.getAttribute(a);
      if (v) textos.push(v);
    }
  }
  const ruins: string[] = [];
  for (const t of textos) for (const re of PROIBIDOS) if (re.test(t)) ruins.push(`${re} em "${t.trim().slice(0, 120)}"`);
  return ruins;
}

// CA22.17: o segredo não aparece em texto nem em atributo (só na propriedade value dos input).
function segredoNoDom(raiz: HTMLElement, segredo: string): string[] {
  const achados: string[] = [];
  if ((raiz.textContent ?? '').includes(segredo)) achados.push('textContent');
  for (const e of [raiz, ...Array.from(raiz.querySelectorAll('*'))]) {
    for (const a of Array.from(e.attributes)) {
      if (a.value.includes(segredo)) achados.push(`${e.tagName.toLowerCase()}[${a.name}]`);
    }
  }
  return achados;
}

// CA22.18: ícones i.pi aria-hidden, botões e links com nome pelo texto, nada escondido esperando hover.
function problemasDeControles(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  for (const i of Array.from(raiz.querySelectorAll('i'))) {
    if (!i.classList.contains('pi')) ruins.push(`i sem pi: ${i.outerHTML}`);
    if (i.getAttribute('aria-hidden') !== 'true') ruins.push(`ícone sem aria-hidden: ${i.outerHTML}`);
  }
  for (const c of Array.from(raiz.querySelectorAll<HTMLElement>('button, a'))) {
    if (!texto(c)) ruins.push(`sem nome: ${c.outerHTML}`);
    if (c.hidden || c.style.opacity === '0' || c.style.display === 'none') ruins.push(`escondido: ${c.outerHTML}`);
    for (const k of Array.from(c.classList)) if (/opacity-0|hidden|invisible|sr-only/.test(k)) ruins.push(`${k}: ${texto(c)}`);
  }
  return ruins;
}

function focado(): Element | null {
  return document.activeElement;
}

afterEach(() => {
  // Spec X: o login é sempre com usuário, então todo login bem-sucedido pede as permissões ao /api/eu (o assunto de
  // spec13-eu-guard, não destes testes)
  http?.match('/api/eu');
  http?.verify();
  for (const a of anexados) a.remove();
  anexados = [];
  localStorage.clear();
  vi.restoreAllMocks();
});

// -------------------------------------------------------------------------------------------
describe('CA22.1 Login: só design system', () => {
  beforeEach(() => configurar());

  it('test_ca22_1_login_normal_carregando_e_erros: sem hlm/brn/ng-icon/hlm-spinner, host sem classe', async () => {
    const f = await abrir();
    expect(classesForaDoDesignSystem(el(f)), 'normal').toEqual([]);
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    expect(classesForaDoDesignSystem(el(f)), 'carregando').toEqual([]);
    responder(http.expectOne(LOGIN), 401, { detail: 'Senha errada' });
    await estabilizar(f);
    expect(classesForaDoDesignSystem(el(f)), '401').toEqual([]);
    await enviar(f);
    responder(http.expectOne(LOGIN), 503, { detail: 'x' });
    await estabilizar(f);
    expect(classesForaDoDesignSystem(el(f)), '503').toEqual([]);
    // Nem ng-untouched/ng-pristine (D16): o form não usa FormsModule
    expect(el(f).querySelector('[class*="ng-"]')).toBeNull();
  });

  it('test_ca22_1_login_aviso_com_sessao: o aviso e o Continuar também só com otz-', async () => {
    TestBed.resetTestingModule();
    configurar(true);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/login?motivo=outro-painel', LoginPage);
    await estabilizar(h, 2);
    const raiz = h.routeNativeElement as HTMLElement;
    expect(raiz.querySelector('[data-aviso="outro-painel"]')).not.toBeNull();
    expect(classesForaDoDesignSystem(raiz)).toEqual([]);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.3 Login: normal e vazio', () => {
  beforeEach(() => configurar());

  it('test_ca22_3_cabecalho_marca_e_tag', async () => {
    const f = await abrir();
    expect(el(f).querySelectorAll('main.tela-entrada').length).toBe(1);
    expect(texto(el(f).querySelector('h1.otz-cabecalho-pagina__titulo'))).toBe('Entrar');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe(
      'Entre com o seu usuário e senha para abrir o painel.',
    );
    const marca = el(f).querySelector('p.otz-secao__titulo#login-marca[data-marca]');
    expect(texto(marca)).toBe('Assistente');
    const secao = el(f).querySelector('section.otz-card')!;
    expect(secao.getAttribute('aria-labelledby')).toBe('login-marca');
    const tag = el(f).querySelector('.otz-tag')!;
    expect(texto(tag)).toBe('Painel');
    expect(tag.classList.contains('otz-tag--neutra')).toBe(true);
    expect(tag.classList.contains('otz-tag--pequena')).toBe(true);
    // Vazio: nenhuma mensagem de erro nem aviso
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
    expect(el(f).querySelector('#erro-login')).toBeNull();
  });

  it('test_ca22_3_campo_usuario', async () => {
    const f = await abrir(true, true);
    const u = usuario(f);
    expect(texto(el(f).querySelector('label[for="usuario"]'))).toBe('Usuário');
    expect(el(f).querySelector('label[for="usuario"]')!.classList.contains('otz-campo__rotulo')).toBe(true);
    expect(u.classList.contains('otz-campo__controle')).toBe(true);
    expect(u.type).toBe('text');
    expect(u.name).toBe('usuario');
    expect(u.getAttribute('autocomplete')).toBe('username');
    expect(u.getAttribute('autocapitalize')).toBe('none');
    expect(u.getAttribute('spellcheck')).toBe('false');
    expect(u.getAttribute('maxlength')).toBe('60');
    expect(u.getAttribute('aria-describedby')).toBe('apoio-usuario');
    const apoio = document.getElementById('apoio-usuario')!;
    expect(apoio.tagName.toLowerCase()).toBe('app-apoio');
    expect(apoio.getAttribute('data-apoio')).toBe('login.usuario');
    expect(texto(apoio)).not.toBe('');
    expect(u.closest('.otz-campo')).not.toBeNull();
  });

  it('test_ca22_3_campo_senha_sem_aria_invalid', async () => {
    const f = await abrir();
    const s = senha(f);
    expect(texto(el(f).querySelector('label[for="senha"]'))).toBe('Senha');
    expect(s.type).toBe('password');
    expect(s.name).toBe('senha');
    expect(s.getAttribute('autocomplete')).toBe('current-password');
    expect(s.required).toBe(true);
    expect(s.hasAttribute('aria-invalid')).toBe(false);
    expect(s.hasAttribute('aria-describedby')).toBe(false);
    expect(s.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
  });

  it('test_ca22_3_botao_entrar_submit_no_form_com_icone', async () => {
    const f = await abrir(false, true);
    const b = botao(f);
    expect(b.type).toBe('submit');
    expect(b.form).toBe(form(f));
    expect(senha(f).form).toBe(form(f));
    expect(usuario(f).form).toBe(form(f));
    expect(b.classList.contains('otz-botao')).toBe(true);
    expect(b.querySelector('i.pi.pi-sign-in')).not.toBeNull();
    expect(texto(b)).toBe('Entrar');
    expect(form(f).classList.contains('otz-grade')).toBe(true);
    expect(form(f).noValidate).toBe(true);
    // Spec X: sem o aviso, só o Entrar (o link "Entrar como administrador" acabou: o login é sempre com usuário)
    expect(el(f).querySelectorAll('button').length).toBe(1);
  });

  it('test_ca22_3_enter_com_campos_vazios_nao_faz_post', async () => {
    const f = await abrir();
    expect(botao(f).disabled).toBe(true);
    senha(f).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await enviar(f);
    await enviar(f);
    http.expectNone(LOGIN);
    expect(el(f).querySelector('[role="alert"]')).toBeNull();
  });

  it('test_ca22_3_so_usuario_sem_senha_nao_faz_post', async () => {
    const f = await abrir(false, true);
    await digitar(f, usuario(f), 'ana.exemplo');
    expect(botao(f).disabled).toBe(true);
    await enviar(f);
    http.expectNone(LOGIN);
  });

  it('test_ca22_3_senha_apagada_volta_a_desabilitar', async () => {
    const f = await abrir();
    await digitar(f, senha(f), SENHA);
    expect(botao(f).disabled).toBe(false);
    await digitar(f, senha(f), '');
    expect(botao(f).disabled).toBe(true);
    await enviar(f);
    http.expectNone(LOGIN);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.4 Login: carregando e corpo do POST', () => {
  beforeEach(() => configurar());

  it('test_ca22_4_em_voo_aria_busy_campos_e_botao_desabilitados', async () => {
    const f = await abrir(false, true);
    expect(form(f).hasAttribute('aria-busy')).toBe(false);
    await digitar(f, usuario(f), 'ana.exemplo');
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    const req = http.expectOne(LOGIN);
    expect(form(f).getAttribute('aria-busy')).toBe('true');
    expect(usuario(f).disabled).toBe(true);
    expect(senha(f).disabled).toBe(true);
    expect(botao(f).disabled).toBe(true);
    expect(texto(botao(f))).toBe('Entrando…');
    const icone = botao(f).querySelector('i.pi-spinner')!;
    expect(icone).not.toBeNull();
    expect(icone.getAttribute('aria-hidden')).toBe('true');
    expect(botao(f).hasAttribute('aria-label')).toBe(false);
    expect(el(f).querySelector('hlm-spinner')).toBeNull();
    // Os valores continuam nos campos durante o envio
    expect(usuario(f).value).toBe('ana.exemplo');
    expect(senha(f).value).toBe(SENHA);
    responder(req, 401, null);
    await estabilizar(f);
    expect(form(f).hasAttribute('aria-busy')).toBe(false);
    expect(usuario(f).disabled).toBe(false);
    expect(senha(f).disabled).toBe(false);
    expect(botao(f).disabled).toBe(false);
    expect(texto(botao(f))).toBe('Entrar');
    expect(botao(f).querySelector('i.pi-sign-in')).not.toBeNull();
    expect(botao(f).querySelector('i.pi-spinner')).toBeNull();
  });

  it('test_ca22_4_duplo_envio_faz_um_post', async () => {
    const f = await abrir();
    await digitar(f, senha(f), SENHA);
    form(f).dispatchEvent(new Event('submit', { cancelable: true }));
    form(f).dispatchEvent(new Event('submit', { cancelable: true }));
    botao(f).click();
    await estabilizar(f);
    form(f).dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(f);
    const reqs = http.match(LOGIN);
    expect(reqs.length).toBe(1);
    responder(reqs[0], 401, null);
    await estabilizar(f);
  });

  it('test_ca22_4_submit_cancela_o_envio_nativo (preventDefault)', async () => {
    const f = await abrir();
    await digitar(f, senha(f), SENHA);
    const ev = new Event('submit', { cancelable: true });
    form(f).dispatchEvent(ev);
    expect(ev.defaultPrevented).toBe(true);
    responder(http.expectOne(LOGIN), 401, null);
    await estabilizar(f);
  });

  // Spec 37 (D13): no modo comum, usuário só com espaços não entra como administrador: não envia.
  it('test_ca22_4_usuario_so_espacos_no_modo_comum_nao_envia', async () => {
    const f = await abrir(false, true);
    await digitar(f, usuario(f), '    ');
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    http.expectNone(LOGIN);
    expect(usuario(f).getAttribute('aria-invalid')).toBe('true');
  });

  it('test_ca22_4_corpo_do_dono_leva_usuario_e_senha', async () => {
    const f = await abrir();
    expect(el(f).querySelector('#usuario')).not.toBeNull();
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    const req = http.expectOne(LOGIN);
    expect(req.request.body).toEqual({ usuario: 'dono', senha: SENHA });
    expect(req.request.headers.has('Authorization')).toBe(false);
    req.flush({ token: 'tok-exemplo', expira_em: futuro() });
    await estabilizar(f);
    await TestBed.inject(Router).navigated;
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/');
    expect(localStorage.getItem('assistente.token')).toBe('tok-exemplo');
  });

  it('test_ca22_4_usuario_aparado_de_60_caracteres', async () => {
    const f = await abrir(false, true);
    const login = 'a'.repeat(30) + '.exemplo' + 'b'.repeat(22); // 60
    expect(login.length).toBe(60);
    await digitar(f, usuario(f), `  ${login}  `);
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    const req = http.expectOne(LOGIN);
    expect(req.request.body).toEqual({ usuario: login, senha: SENHA });
    responder(req, 401, null);
    await estabilizar(f);
  });

  for (const [nome, valor] of [
    ['acento', 'çãõéü-senha'],
    ['emoji', '🔐🙂senha👍🏽'],
    ['RTL', 'كلمة‮السر'],
    ['espaços nas pontas', '   senhaexemplo1   '],
    ['só espaços', '     '],
    ['128 caracteres', 'Ab1-'.repeat(32)],
    ['129 caracteres', 'Ab1-'.repeat(32) + 'z'],
    ['aspas e barra', `"'\\<>&`],
  ] as const) {
    it(`test_ca22_4_senha_sem_alteracao: ${nome}`, async () => {
      const f = await abrir();
      await digitar(f, senha(f), valor);
      expect(botao(f).disabled).toBe(false);
      await enviar(f);
      const req = http.expectOne(LOGIN);
      expect(req.request.body).toEqual({ usuario: 'dono', senha: valor });
      expect((req.request.body as { senha: string }).senha.length).toBe(valor.length);
      responder(req, 401, null);
      await estabilizar(f);
      // Depois do erro, o campo guarda a senha digitada (o usuário corrige em vez de redigitar)
      expect(senha(f).value).toBe(valor);
    });
  }

  it('test_ca22_4_sucesso_nao_deixa_token_nem_expira_no_dom', async () => {
    const f = await abrir();
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    const expira = futuro();
    http.expectOne(LOGIN).flush({ token: 'tok-exemplo-secreto', expira_em: expira });
    await estabilizar(f);
    expect(segredoNoDom(el(f), 'tok-exemplo-secreto')).toEqual([]);
    expect(segredoNoDom(el(f), expira)).toEqual([]);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.5 Login: 401 como erro de campo', () => {
  beforeEach(() => configurar());

  function verificar401(f: ComponentFixture<unknown>, esperado: string): void {
    const p = el(f).querySelector('p#erro-login')!;
    expect(p).not.toBeNull();
    expect(p.classList.contains('otz-campo__erro')).toBe(true);
    expect(p.getAttribute('role')).toBe('alert');
    expect(p.querySelector('i.pi.pi-exclamation-circle[aria-hidden="true"]')).not.toBeNull();
    expect(texto(p)).toBe(esperado);
    const campo = p.closest('.otz-campo')!;
    expect(campo.classList.contains('otz-campo--invalido')).toBe(true);
    expect(campo.contains(senha(f))).toBe(true);
    expect(senha(f).getAttribute('aria-invalid')).toBe('true');
    expect(senha(f).getAttribute('aria-describedby')).toBe('erro-login');
    // Só um #erro-login, e nenhuma mensagem de formulário junto
    expect(el(f).querySelectorAll('#erro-login').length).toBe(1);
    expect(el(f).querySelector('.otz-mensagem--erro')).toBeNull();
    // O usuário não fica marcado
    const u = el(f).querySelector<HTMLInputElement>('#usuario');
    if (u) {
      expect(u.hasAttribute('aria-invalid')).toBe(false);
      expect(u.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    }
  }

  it('test_ca22_5_com_o_dono: "Usuário ou senha incorretos" e foco na senha', async () => {
    const f = await falharCom(401, { detail: 'Senha errada <b>x</b>' });
    verificar401(f, TXT_401);
    expect(focado()).toBe(senha(f));
    // Spec 40: o sucesso agora navega para "/" (o guard escolhe a tela); sem sucesso, nada navegou
    expect(TestBed.inject(Router).navigated).toBe(false);
  });

  it('test_ca22_5_com_usuario: "Usuário ou senha incorretos" e foco na senha', async () => {
    const f = await falharCom(401, { detail: 'Usuário ou senha incorretos' }, { usuario: '  ana.exemplo ' });
    verificar401(f, TXT_401_USUARIO);
    expect(focado()).toBe(senha(f));
  });

  it('test_ca22_5_nao_limpa_a_sessao_que_ja_existia (com o aviso do passe recusado)', async () => {
    TestBed.resetTestingModule();
    configurar(true);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/login?motivo=outro-painel', LoginPage);
    await estabilizar(h, 2);
    const raiz = h.routeNativeElement as HTMLElement;
    const u = raiz.querySelector<HTMLInputElement>('#usuario')!;
    u.value = 'dono';
    u.dispatchEvent(new Event('input'));
    await estabilizar(h, 1);
    const s = raiz.querySelector<HTMLInputElement>('#senha')!;
    s.value = SENHA;
    s.dispatchEvent(new Event('input'));
    await estabilizar(h, 1);
    raiz.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(h, 1);
    http.expectOne(LOGIN).flush({ detail: 'Senha errada' }, { status: 401, statusText: 'x' });
    await estabilizar(h, 3);
    expect(localStorage.getItem('assistente.token')).toBe('tok-exemplo-antigo');
    expect(TestBed.inject(AuthService).autenticado()).toBe(true);
    expect(TestBed.inject(Router).url).toBe('/login?motivo=outro-painel');
    expect(texto(raiz.querySelector('p#erro-login'))).toBe(TXT_401);
    // O aviso continua junto
    expect(raiz.querySelector('[data-aviso="outro-painel"]')).not.toBeNull();
  });

  it('test_ca22_5_novo_envio_apaga_o_erro_e_tira_o_invalido; depois sucesso', async () => {
    const f = await falharCom(401, null);
    verificar401(f, TXT_401);
    await digitar(f, senha(f), 'Senha-Nova-2026');
    // Só digitar não apaga (o erro é do envio anterior)
    await enviar(f);
    expect(el(f).querySelector('#erro-login')).toBeNull();
    expect(senha(f).closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    expect(senha(f).hasAttribute('aria-invalid')).toBe(false);
    expect(senha(f).hasAttribute('aria-describedby')).toBe(false);
    http.expectOne(LOGIN).flush({ token: 'tok-exemplo', expira_em: futuro() });
    await estabilizar(f);
    await TestBed.inject(Router).navigated;
    await estabilizar(f);
    expect(TestBed.inject(Router).url).toBe('/');
  });

  it('test_ca22_5_401_depois_503: o erro sai do campo e vai para a mensagem, com o foco nela', async () => {
    const f = await falharCom(401, null);
    expect(focado()).toBe(senha(f));
    await enviar(f);
    responder(http.expectOne(LOGIN), 503, null);
    await estabilizar(f);
    const div = el(f).querySelector('div#erro-login')!;
    expect(div).not.toBeNull();
    expect(el(f).querySelector('p#erro-login')).toBeNull();
    expect(senha(f).hasAttribute('aria-invalid')).toBe(false);
    expect(senha(f).closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    expect(focado()).toBe(div);
    // E de volta ao 401: o foco volta à senha
    await enviar(f);
    responder(http.expectOne(LOGIN), 401, null);
    await estabilizar(f);
    expect(el(f).querySelector('div#erro-login')).toBeNull();
    expect(focado()).toBe(senha(f));
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.6 Login: outros erros no topo do formulário', () => {
  beforeEach(() => configurar());

  function verificarMensagem(f: ComponentFixture<unknown>): HTMLElement {
    const div = el(f).querySelector<HTMLElement>('div#erro-login')!;
    expect(div, 'div#erro-login').not.toBeNull();
    expect(div.classList.contains('otz-mensagem')).toBe(true);
    expect(div.classList.contains('otz-mensagem--erro')).toBe(true);
    expect(div.getAttribute('role')).toBe('alert');
    expect(div.getAttribute('tabindex')).toBe('-1');
    expect(div.querySelector('i.pi.pi-times-circle[aria-hidden="true"]')).not.toBeNull();
    // No topo do formulário: antes do primeiro campo
    expect(div.parentElement).toBe(form(f));
    const primeiroCampo = form(f).querySelector('.otz-campo')!;
    expect(div.compareDocumentPosition(primeiroCampo) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(senha(f).hasAttribute('aria-invalid')).toBe(false);
    expect(senha(f).hasAttribute('aria-describedby')).toBe(false);
    expect(el(f).querySelector('.otz-campo--invalido')).toBeNull();
    expect(el(f).querySelector('p#erro-login')).toBeNull();
    expect(focado()).toBe(div);
    return div;
  }

  function verificarTexto(msg: string, rotulo: string): void {
    expect(msg.length, rotulo).toBeGreaterThanOrEqual(20);
    expect(msg, rotulo).not.toMatch(/desculp|ops|algo deu errado/i);
    expect(msg, rotulo).not.toMatch(/\.\./);
    expect(msg, rotulo).not.toMatch(/[A-Z]+_[A-Z_]+/);
    expect(msg, rotulo).not.toMatch(/\.env/);
    expect(msg, rotulo).not.toMatch(/assistente/i);
  }

  it('test_ca22_6_429_com_detail', async () => {
    const f = await falharCom(429, { detail: 'Muitas tentativas erradas: espere um minuto' });
    const div = verificarMensagem(f);
    expect(texto(div)).toBe('Muitas tentativas erradas: espere um minuto');
    verificarTexto(texto(div), '429');
  });

  it('test_ca22_6_429_sem_detail', async () => {
    const f = await falharCom(429, null);
    const div = verificarMensagem(f);
    // O texto de hoje (mensagemErro) junta o "(HTTP 429)" ao padrão; a spec manda não mudar
    expect(texto(div)).toContain('Muitas tentativas erradas. Espere um minuto e tente de novo.');
    expect(texto(div)).not.toMatch(/\.\./);
  });

  for (const [nome, corpo] of [
    ['detail que cita as variáveis', { detail: 'ADMIN_PASSWORD e JWT_SECRET precisam estar no .env: a API fica desligada' }],
    ['detail terminado em ponto', { detail: 'JWT_SECRET curto.' }],
    ['detail com HTML', { detail: '<script>alert(1)</script> ADMIN_PASSWORD' }],
    ['sem corpo', null],
    ['corpo HTML', '<html><body>503 Service Unavailable</body></html>'],
    ['detail lista', { detail: [{ loc: ['body', 'x'], msg: 'JWT_SECRET' }] }],
  ] as const) {
    it(`test_ca22_6_503_texto_fixo: ${nome}`, async () => {
      const f = await falharCom(503, corpo);
      const div = verificarMensagem(f);
      expect(texto(div)).toBe(TXT_503);
      expect(el(f).textContent).not.toMatch(/ADMIN_PASSWORD|JWT_SECRET|\.env|<script|alert\(1\)/);
      verificarTexto(texto(div), '503');
    });
  }

  it('test_ca22_6_status_0_sem_conexao', async () => {
    const f = await falharCom(0, null);
    const div = verificarMensagem(f);
    expect(texto(div)).toBe(TXT_0);
    verificarTexto(texto(div), '0');
  });

  it('test_ca22_6_422_lista_legivel', async () => {
    const f = await falharCom(422, { detail: [{ loc: ['body', 'senha'], msg: 'Field required' }, 'outro motivo'] });
    const div = verificarMensagem(f);
    expect(texto(div)).toContain('senha: Field required');
    expect(texto(div)).toContain('outro motivo');
    expect(texto(div)).not.toContain('[object Object]');
    expect(texto(div)).not.toMatch(/\.\./);
  });

  it('test_ca22_6_500_corpo_html_nao_mostra_html (texto fixo dos 5xx, D18)', async () => {
    const f = await falharCom(500, '<html><body><h1>Internal Server Error</h1></body></html>');
    const div = verificarMensagem(f);
    expect(texto(div)).toBe(TXT_5XX);
    expect(el(f).textContent).not.toMatch(/<html|Internal Server Error|HTTP 500/);
    expect(div.querySelector('h1, html, body')).toBeNull();
    verificarTexto(texto(div), '500');
  });

  it('test_ca22_6_500_detail_terminado_em_ponto_sem_ponto_duplo (detail some, texto fixo)', async () => {
    const f = await falharCom(500, { detail: 'Banco indisponível.  ' });
    const div = verificarMensagem(f);
    expect(texto(div)).toBe(TXT_5XX);
    expect(el(f).textContent).not.toContain('Banco indisponível');
    expect(texto(div)).not.toMatch(/\.\./);
  });

  it('test_ca22_6_502_detail_com_html_nao_aparece', async () => {
    const f = await falharCom(502, { detail: '<b>x</b><img src=x onerror=alert(1)>' });
    const div = verificarMensagem(f);
    expect(div.querySelector('b, img')).toBeNull();
    expect(el(f).querySelector('img')).toBeNull();
    expect(texto(div)).toBe(TXT_5XX);
    expect(el(f).textContent).not.toMatch(/<b>|onerror|alert\(1\)/);
    // Só i.pi e o span do texto dentro da mensagem
    expect(Array.from(div.querySelectorAll('*')).map((e) => e.tagName.toLowerCase()).sort()).toEqual(['i', 'span']);
  });

  it('test_ca22_6_502_detail_so_espacos_usa_o_texto_fixo', async () => {
    const f = await falharCom(502, { detail: '   ' });
    const div = verificarMensagem(f);
    expect(texto(div)).toBe(TXT_5XX);
    expect(texto(div)).not.toContain('HTTP');
  });

  for (const [status, nome, corpo] of [
    [500, 'sem corpo', null],
    [500, 'detail com variáveis', { detail: 'sqlite3.OperationalError: JWT_SECRET em /app/.env' }],
    [500, 'detail lista', { detail: [{ loc: ['body', 'senha'], msg: 'ADMIN_PASSWORD' }] }],
    [501, 'detail string', { detail: 'Not Implemented.' }],
    [502, 'corpo texto do proxy', 'Bad Gateway'],
    [504, 'detail terminado em ponto', { detail: 'Tempo esgotado.' }],
    [504, 'detail com emoji e RTL', { detail: '‮טעות 🚨' }],
    [599, 'detail string', { detail: 'limite superior' }],
  ] as const) {
    it(`test_ca22_6_5xx_texto_fixo: ${status} ${nome}`, async () => {
      const f = await falharCom(status, corpo);
      const div = verificarMensagem(f);
      expect(texto(div)).toBe(TXT_5XX);
      expect(el(f).textContent).not.toMatch(
        /ADMIN_PASSWORD|JWT_SECRET|\.env|sqlite3|Not Implemented|Bad Gateway|Tempo esgotado|limite superior|טעות|HTTP \d/,
      );
      verificarTexto(texto(div), String(status));
    });
  }

  it('test_ca22_6_503_nao_usa_o_texto_dos_outros_5xx', async () => {
    const f = await falharCom(503, { detail: 'qualquer' });
    expect(texto(el(f).querySelector('#erro-login'))).toBe(TXT_503);
  });

  it('test_ca22_6_499_fora_da_faixa_5xx_nao_usa_o_texto_fixo', async () => {
    const f = await falharCom(499, null);
    const div = verificarMensagem(f);
    expect(texto(div)).not.toBe(TXT_5XX);
    expect(texto(div)).toBe('Não foi possível entrar (HTTP 499). Tente de novo em instantes.');
    verificarTexto(texto(div), '499');
  });

  it('test_ca22_6_600_fora_da_faixa_5xx_nao_usa_o_texto_fixo', async () => {
    const f = await falharCom(600, null);
    const div = verificarMensagem(f);
    expect(texto(div)).not.toBe(TXT_5XX);
    expect(texto(div)).toBe('Não foi possível entrar (HTTP 600). Tente de novo em instantes.');
    verificarTexto(texto(div), '600');
  });

  it('test_ca22_6_429_detail_so_espacos_mantem_http_429', async () => {
    const f = await falharCom(429, { detail: '  ' });
    const div = verificarMensagem(f);
    expect(texto(div)).toBe('Muitas tentativas erradas. Espere um minuto e tente de novo. (HTTP 429)');
    expect(texto(div)).not.toBe(TXT_5XX);
  });

  it('test_ca22_6_varredura_de_todos_os_status (sem desculpa, sem "..", sem variáveis, >= 20)', async () => {
    for (const [status, corpo] of [
      [401, null],
      [429, null],
      [503, { detail: 'ADMIN_PASSWORD e JWT_SECRET precisam estar no .env.' }],
      [0, null],
      [500, null],
      [500, '<html>x</html>'],
      [422, { detail: [{ loc: ['body', 'senha'], msg: 'Field required' }] }],
      [502, 'Bad Gateway'],
      [504, { detail: 'Tempo esgotado.' }],
      [599, { detail: 'x' }],
      [499, null],
    ] as const) {
      TestBed.resetTestingModule();
      configurar();
      const f = await falharCom(status, corpo);
      const msg = texto(el(f).querySelector('#erro-login'));
      verificarTexto(msg, `status ${status}`);
      http.verify();
      for (const a of anexados) a.remove();
      anexados = [];
    }
  }, 30_000);
});

// -------------------------------------------------------------------------------------------
describe('CA22.7 Login: passe recusado', () => {
  async function abrirRota(url: string): Promise<{ h: RouterTestingHarness; raiz: HTMLElement }> {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl(url, LoginPage);
    await estabilizar(h, 2);
    return { h, raiz: h.routeNativeElement as HTMLElement };
  }

  it('test_ca22_7_aviso_sem_sessao: alerta com ícone e texto, sem Continuar', async () => {
    configurar(false);
    const { raiz } = await abrirRota('/login?motivo=outro-painel');
    const aviso = raiz.querySelector('[data-aviso="outro-painel"]')!;
    expect(aviso).not.toBeNull();
    expect(aviso.classList.contains('otz-mensagem')).toBe(true);
    expect(aviso.classList.contains('otz-mensagem--alerta')).toBe(true);
    expect(aviso.getAttribute('role')).toBe('alert');
    expect(aviso.querySelector('i.pi.pi-exclamation-triangle[aria-hidden="true"]')).not.toBeNull();
    expect(texto(aviso)).toBe(AVISO);
    // Dentro do form, antes dos campos
    expect(aviso.parentElement!.tagName.toLowerCase()).toBe('form');
    expect(Array.from(raiz.querySelectorAll('button')).map(texto)).toEqual(['Entrar']);
    expect(TestBed.inject(Router).url).toBe('/login?motivo=outro-painel');
  });

  it('test_ca22_7_aviso_com_sessao: Continuar neste painel leva a / sem POST', async () => {
    configurar(true);
    const { h, raiz } = await abrirRota('/login?motivo=outro-painel');
    expect(texto(raiz.querySelector('[data-aviso="outro-painel"]'))).toBe(AVISO);
    const botoes = Array.from(raiz.querySelectorAll<HTMLButtonElement>('button'));
    expect(botoes.map(texto)).toEqual(['Continuar neste painel', 'Entrar']);
    const cont = botoes[0];
    expect(cont.type).toBe('button');
    expect(cont.classList.contains('otz-botao')).toBe(true);
    expect(cont.classList.contains('otz-botao--secundario')).toBe(true);
    cont.click();
    await estabilizar(h, 3);
    http.expectNone(LOGIN);
    expect(TestBed.inject(Router).url).toBe('/');
    expect(localStorage.getItem('assistente.token')).toBe('tok-exemplo-antigo');
  });

  it('test_ca22_7_aviso_e_erro_juntos: o aviso fica e o erro vem depois dele', async () => {
    configurar(false);
    const { h, raiz } = await abrirRota('/login?motivo=outro-painel');
    const u = raiz.querySelector<HTMLInputElement>('#usuario')!;
    u.value = 'dono';
    u.dispatchEvent(new Event('input'));
    await estabilizar(h, 1);
    const s = raiz.querySelector<HTMLInputElement>('#senha')!;
    s.value = SENHA;
    s.dispatchEvent(new Event('input'));
    await estabilizar(h, 1);
    raiz.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(h, 1);
    responder(http.expectOne(LOGIN), 0, null);
    await estabilizar(h, 3);
    const alertas = Array.from(raiz.querySelectorAll('[role="alert"]'));
    expect(alertas.map((a) => a.getAttribute('data-aviso') ?? a.id)).toEqual(['outro-painel', 'erro-login']);
  });

  it('test_ca22_7_motivo_desconhecido_nao_mostra_aviso', async () => {
    configurar(false);
    const { raiz } = await abrirRota('/login?motivo=<b>x</b>');
    expect(raiz.querySelector('[data-aviso]')).toBeNull();
    expect(raiz.querySelector('b')).toBeNull();
  });

  it('test_ca22_7_sem_aviso_com_sessao_vai_para_a_raiz', async () => {
    configurar(true);
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/login');
    TestBed.createComponent(LoginPage);
    for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r, 0));
    expect(router.url).toBe('/');
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.17 Login: vocabulário e segredos', () => {
  beforeEach(() => configurar());

  it('test_ca22_17_vocabulario_em_todos_os_estados', async () => {
    const estados: [string, () => Promise<HTMLElement>][] = [
      ['normal', async () => el(await abrir())],
      ['401 com usuário', async () => el(await falharCom(401, null, { usuario: 'ana.exemplo' }))],
      ['503 com detail', async () => el(await falharCom(503, { detail: 'ADMIN_PASSWORD e JWT_SECRET no .env' }))],
      ['sem conexão', async () => el(await falharCom(0, null))],
      ['429', async () => el(await falharCom(429, null))],
    ];
    for (const [nome, obter] of estados) {
      TestBed.resetTestingModule();
      configurar();
      const raiz = await obter();
      expect(vocabularioRuim(raiz), nome).toEqual([]);
      // A marca existe e é a única exceção
      expect(texto(raiz.querySelector('[data-marca]')), nome).toBe('Assistente');
      for (const a of anexados) a.remove();
      anexados = [];
    }
  });

  it('test_ca22_17_vocabulario_carregando_e_com_aviso', async () => {
    const f = await abrir();
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    expect(vocabularioRuim(el(f))).toEqual([]);
    responder(http.expectOne(LOGIN), 401, null);
    await estabilizar(f);
    TestBed.resetTestingModule();
    configurar(true);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/login?motivo=outro-painel', LoginPage);
    await estabilizar(h, 2);
    expect(vocabularioRuim(h.routeNativeElement as HTMLElement)).toEqual([]);
  });

  it('test_ca22_17_senha_e_usuario_digitados_nao_aparecem_em_texto_nem_atributo', async () => {
    const segredo = 'Çenha-🔐-Exemplo-9z';
    const f = await abrir(true, true);
    await digitar(f, usuario(f), 'ana.exemplo');
    await digitar(f, senha(f), segredo);
    expect(segredoNoDom(el(f), segredo), 'digitada').toEqual([]);
    await enviar(f);
    expect(segredoNoDom(el(f), segredo), 'carregando').toEqual([]);
    responder(http.expectOne(LOGIN), 401, { detail: 'nada' });
    await estabilizar(f);
    expect(segredoNoDom(el(f), segredo), '401').toEqual([]);
    // O value fica só como propriedade (o [value] do Angular não vira atributo)
    expect(senha(f).value).toBe(segredo);
    expect(senha(f).getAttribute('value')).toBeNull();
    await enviar(f);
    responder(http.expectOne(LOGIN), 500, { detail: 'erro' });
    await estabilizar(f);
    expect(segredoNoDom(el(f), segredo), '500').toEqual([]);
  });

  it('test_ca22_17_detail_do_servidor_ecoando_a_senha_nao_aparece_no_503', async () => {
    const f = await falharCom(503, { detail: `senha recebida: ${SENHA}` });
    expect(segredoNoDom(el(f), SENHA)).toEqual([]);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.18 Login: status, ícones e controles', () => {
  beforeEach(() => configurar());

  it('test_ca22_18_normal_carregando_401_e_503', async () => {
    const f = await abrir();
    expect(problemasDeControles(el(f)), 'normal').toEqual([]);
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    expect(problemasDeControles(el(f)), 'carregando').toEqual([]);
    responder(http.expectOne(LOGIN), 401, null);
    await estabilizar(f);
    expect(problemasDeControles(el(f)), '401').toEqual([]);
    await enviar(f);
    responder(http.expectOne(LOGIN), 503, null);
    await estabilizar(f);
    expect(problemasDeControles(el(f)), '503').toEqual([]);
    // Todo status com texto: a tag e a mensagem
    for (const s of Array.from(el(f).querySelectorAll('.otz-tag, .otz-mensagem, .otz-campo__erro'))) {
      expect(texto(s), s.outerHTML).not.toBe('');
    }
  });

  it('test_ca22_18_com_aviso_e_continuar', async () => {
    TestBed.resetTestingModule();
    configurar(true);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/login?motivo=outro-painel', LoginPage);
    await estabilizar(h, 2);
    expect(problemasDeControles(h.routeNativeElement as HTMLElement)).toEqual([]);
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 22 Login: ataques fora dos CAs diretos', () => {
  beforeEach(() => configurar());

  it('autofill sem evento input: o POST não sai com um valor diferente do que o campo mostra', async () => {
    const f = await abrir();
    await digitar(f, senha(f), 'digitada-antes');
    // O gerenciador de senhas troca o valor sem disparar input (Safari/iOS)
    senha(f).value = 'senhaexemplo1';
    await enviar(f);
    const reqs = http.match(LOGIN);
    for (const r of reqs) {
      expect((r.request.body as { senha: string }).senha, 'senha enviada x valor do campo').toBe(senha(f).value);
      responder(r, 401, null);
    }
    await estabilizar(f);
  });

  it('resposta de sucesso atrasada depois de sair da tela não quebra', async () => {
    const f = await abrir();
    await digitar(f, senha(f), SENHA);
    await enviar(f);
    const req = http.expectOne(LOGIN);
    f.destroy();
    expect(() => req.flush({ token: 'tok-exemplo', expira_em: futuro() })).not.toThrow();
    for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r, 0));
  });

  for (const status of [401, 500]) {
    it(`resposta de erro ${status} atrasada depois de sair da tela não lança (foco com a view destruída)`, async () => {
      // O rxjs manda para o onUnhandledError o que o error do subscribe lança; aqui fica preso no teste
      const erros: unknown[] = [];
      const anterior = rxjsConfig.onUnhandledError;
      rxjsConfig.onUnhandledError = (e) => erros.push(e);
      try {
        const f = await abrir();
        await digitar(f, senha(f), SENHA);
        await enviar(f);
        const req = http.expectOne(LOGIN);
        f.destroy();
        req.flush({ detail: 'x' }, { status, statusText: 'x' });
        TestBed.inject(ApplicationRef).tick();
        for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r, 0));
      } finally {
        rxjsConfig.onUnhandledError = anterior;
      }
      expect(erros.map((e) => String(e))).toEqual([]);
    });
  }
});
