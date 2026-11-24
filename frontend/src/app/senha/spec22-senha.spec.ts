// QA da spec 22 (painel): Trocar senha no design system do Otimiza (SenhaPage, fora da casca).
// CA22.1 (só otz-/pi/tela-entrada/senha__, host sem classe), CA22.9 (voluntário e vazio), CA22.10
// (provisória), CA22.11 (confirmação como erro de campo, sem role=alert), CA22.12 (carregando, duplo
// clique, corpo e Bearer, sucesso), CA22.13 (erro do envio com foco, 401 pelo interceptor), CA22.17
// (vocabulário e senhas fora do DOM), CA22.18 (status, ícones, nomes).
// Ataques: nova de 9, 10, 128 e 129 caracteres; caracteres de regex; acento/emoji/RTL e espaços nas
// pontas; nome com 120 caracteres, emoji e HTML; sem eu; Enter com campos vazios; resposta atrasada
// depois de sair da tela; erro seguido de nova tentativa.
// API sempre simulada (HttpTestingController); dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { config as rxjsConfig } from 'rxjs';
import { Eu } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { SenhaPage } from './senha.page';

@Component({ template: 'destino' })
class Destino {}

const URL = '/api/auth/senha';
const NOVA = 'Senha-Nova-2026';
const ATUAL = 'senhaexemplo1';

let http: HttpTestingController;
let anexados: HTMLElement[] = [];

function eu(trocar_senha: boolean, nome = 'Ana Exemplo'): Eu {
  return { tipo: 'usuario', id: 4, login: 'ana.exemplo', nome, trocar_senha, perfil: 'ATENDIMENTO', permissoes: {} };
}

function configurar(estado: Eu | null = eu(false)): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok-exemplo');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: '', component: Destino, pathMatch: 'full' },
        { path: 'login', component: Destino },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(estado);
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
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

const campo = (f: ComponentFixture<unknown>, id: string) => el(f).querySelector<HTMLInputElement>(`#${id}`)!;
const botao = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!;
const form = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLFormElement>('form')!;

async function abrir(anexar = false): Promise<ComponentFixture<SenhaPage>> {
  const f = TestBed.createComponent(SenhaPage);
  if (anexar) {
    document.body.appendChild(f.nativeElement);
    anexados.push(f.nativeElement);
  }
  await estabilizar(f);
  return f;
}

async function digitar(f: ComponentFixture<unknown>, id: string, valor: string): Promise<void> {
  const i = campo(f, id);
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

async function preencher(f: ComponentFixture<unknown>, atual: string, nova: string, conf = nova): Promise<void> {
  await digitar(f, 'senha-atual', atual);
  await digitar(f, 'senha-nova', nova);
  await digitar(f, 'senha-confirmacao', conf);
}

async function enviar(f: ComponentFixture<unknown>): Promise<void> {
  form(f).dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(f, 1);
}

// Spec 37 (D1): o Salvar não desabilita por campo inválido; clicar não envia nada.
async function semEnvio(f: ComponentFixture<unknown>): Promise<void> {
  expect(botao(f).disabled).toBe(false);
  await enviar(f);
  http.expectNone(URL);
}

function classesForaDoDesignSystem(raiz: HTMLElement): string[] {
  const ruins: string[] = [];
  if (raiz.classList.length) ruins.push(`host: ${raiz.className}`);
  for (const e of Array.from(raiz.querySelectorAll<HTMLElement>('*'))) {
    if (e.closest('app-apoio')) continue;
    const tag = e.tagName.toLowerCase();
    if (tag === 'ng-icon' || tag === 'hlm-spinner' || tag.startsWith('hlm-') || tag.startsWith('brn-')) ruins.push(tag);
    for (const a of Array.from(e.attributes)) if (/^(hlm|brn)/i.test(a.name)) ruins.push(`${tag}[${a.name}]`);
    for (const c of Array.from(e.classList)) if (!/^(otz-|pi$|pi-|tela-entrada|senha__)/.test(c)) ruins.push(`${tag}.${c}`);
  }
  return ruins;
}

const PROIBIDOS = [/assistente/i, /\bbot\b/i, /evolution|manager/i, /[A-Z]+_[A-Z_]+/, /\.env\b/];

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

function segredoNoDom(raiz: HTMLElement, segredo: string): string[] {
  const achados: string[] = [];
  if ((raiz.textContent ?? '').includes(segredo)) achados.push('textContent');
  for (const e of [raiz, ...Array.from(raiz.querySelectorAll('*'))]) {
    for (const a of Array.from(e.attributes)) if (a.value.includes(segredo)) achados.push(`${e.tagName.toLowerCase()}[${a.name}]`);
  }
  return achados;
}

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

afterEach(() => {
  http?.verify();
  for (const a of anexados) a.remove();
  anexados = [];
  localStorage.clear();
});

// -------------------------------------------------------------------------------------------
describe('CA22.1 Trocar senha: só design system', () => {
  it('test_ca22_1_senha_todos_os_estados', async () => {
    configurar(eu(false));
    const f = await abrir();
    expect(classesForaDoDesignSystem(el(f)), 'voluntário').toEqual([]);
    await preencher(f, ATUAL, NOVA, NOVA + 'x');
    expect(classesForaDoDesignSystem(el(f)), 'confirmação diferente').toEqual([]);
    await digitar(f, 'senha-confirmacao', NOVA);
    await enviar(f);
    expect(classesForaDoDesignSystem(el(f)), 'carregando').toEqual([]);
    http.expectOne(URL).flush({ detail: 'A senha atual não confere' }, { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(classesForaDoDesignSystem(el(f)), 'erro').toEqual([]);
    expect(el(f).querySelector('[class*="ng-"]')).toBeNull();
  });

  it('test_ca22_1_senha_provisoria_e_sem_eu', async () => {
    configurar(eu(true));
    expect(classesForaDoDesignSystem(el(await abrir())), 'provisória').toEqual([]);
    TestBed.resetTestingModule();
    configurar(null);
    expect(classesForaDoDesignSystem(el(await abrir())), 'sem eu').toEqual([]);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.9 Trocar senha: voluntário e vazio', () => {
  it('test_ca22_9_cabecalho_tag_com_nome_e_campos', async () => {
    configurar(eu(false));
    const f = await abrir(true);
    expect(el(f).querySelectorAll('main.tela-entrada').length).toBe(1);
    expect(texto(el(f).querySelector('h1.otz-cabecalho-pagina__titulo'))).toBe('Trocar senha');
    expect(texto(el(f).querySelector('.otz-cabecalho-pagina__subtitulo'))).toBe('Crie uma senha nova para entrar no painel.');
    expect(el(f).querySelector('section.otz-card')!.getAttribute('aria-labelledby')).toBe('senha-marca');
    const marca = el(f).querySelector('#senha-marca')!;
    expect(marca.hasAttribute('data-marca')).toBe(true);
    expect(texto(marca)).toBe('Assistente');
    const tags = Array.from(el(f).querySelectorAll('.otz-tag'));
    expect(tags.length).toBe(1);
    expect(texto(tags[0])).toBe('Ana Exemplo');
    expect(tags[0].classList.contains('otz-tag--neutra')).toBe(true);
    expect(tags[0].classList.contains('otz-tag--pequena')).toBe(true);
    expect(tags[0].querySelector('i.pi.pi-user[aria-hidden="true"]')).not.toBeNull();
    // Sem a provisória: nenhum aviso
    expect(el(f).querySelector('[data-aviso="provisoria"]')).toBeNull();

    const esperado: [string, string, string, string][] = [
      ['senha-atual', 'Senha atual', 'current-password', 'senha-atual'],
      ['senha-nova', 'Senha nova', 'new-password', 'senha-nova'],
      ['senha-confirmacao', 'Repita a senha nova', 'new-password', 'senha-confirmacao'],
    ];
    for (const [id, rotulo, auto, nome] of esperado) {
      const i = campo(f, id);
      expect(texto(el(f).querySelector(`label[for="${id}"]`)), id).toBe(rotulo);
      expect(i.type, id).toBe('password');
      expect(i.getAttribute('autocomplete'), id).toBe(auto);
      expect(i.name, id).toBe(nome);
      expect(i.required, id).toBe(true);
      expect(i.form, id).toBe(form(f));
      expect(i.hasAttribute('aria-invalid'), id).toBe(false);
    }
    expect(campo(f, 'senha-atual').hasAttribute('maxlength')).toBe(false);
    expect(campo(f, 'senha-nova').getAttribute('maxlength')).toBe('128');
    expect(campo(f, 'senha-confirmacao').getAttribute('maxlength')).toBe('128');
    expect(campo(f, 'senha-nova').getAttribute('aria-describedby')).toBe('apoio-senha');
    const apoio = document.getElementById('apoio-senha')!;
    expect(apoio.tagName.toLowerCase()).toBe('app-apoio');
    expect(apoio.getAttribute('data-apoio')).toBe('senha.regras');
    expect(texto(apoio)).toMatch(/10 a 128/);
    expect(campo(f, 'senha-confirmacao').hasAttribute('aria-describedby')).toBe(false);
  });

  it('test_ca22_9_botoes_voltar_e_trocar', async () => {
    configurar(eu(false));
    const f = await abrir();
    const voltar = Array.from(el(f).querySelectorAll<HTMLAnchorElement>('a')).find((a) => texto(a) === 'Voltar')!;
    expect(voltar).toBeDefined();
    expect(voltar.classList.contains('otz-botao')).toBe(true);
    expect(voltar.classList.contains('otz-botao--secundario')).toBe(true);
    expect(voltar.getAttribute('href')).toBe('/');
    const b = botao(f);
    expect(texto(b)).toBe('Trocar senha');
    expect(b.classList.contains('otz-botao')).toBe(true);
    expect(b.querySelector('i.pi.pi-key[aria-hidden="true"]')).not.toBeNull();
    expect(b.form).toBe(form(f));
    expect(form(f).noValidate).toBe(true);
    expect(form(f).classList.contains('otz-grade')).toBe(true);
    // Sem a provisória: nenhum Sair
    expect(Array.from(el(f).querySelectorAll('button')).map(texto)).toEqual(['Trocar senha']);
    // Ordem dos botões do rodapé: Voltar antes de Trocar senha
    expect(voltar.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  it('test_ca22_9_voltar_navega_para_a_raiz', async () => {
    configurar(eu(false));
    const f = await abrir();
    Array.from(el(f).querySelectorAll<HTMLAnchorElement>('a')).find((a) => texto(a) === 'Voltar')!.click();
    await estabilizar(f, 4);
    expect(TestBed.inject(Router).url).toBe('/');
    http.expectNone(URL);
  });

  it('test_ca22_9_sem_eu_e_sem_provisoria_nenhuma_tag', async () => {
    configurar(null);
    const f = await abrir();
    expect(el(f).querySelectorAll('.otz-tag').length).toBe(0);
    expect(texto(el(f).querySelector('h1'))).toBe('Trocar senha');
    expect(Array.from(el(f).querySelectorAll('a')).map(texto)).toEqual(['Voltar']);
  });

  for (const [motivo, atual, nova, conf] of [
    ['tudo vazio', '', '', ''],
    ['sem a atual', '', NOVA, NOVA],
    ['atual só com a nova vazia', ATUAL, '', ''],
    ['nova com 9', ATUAL, 'abcdefgh9', 'abcdefgh9'],
    ['confirmação diferente', ATUAL, NOVA, 'Senha-Nova-2027'],
    ['confirmação vazia', ATUAL, NOVA, ''],
    ['confirmação com espaço a mais', ATUAL, NOVA, NOVA + ' '],
  ] as const) {
    it(`test_ca22_9_desabilitado_e_sem_post: ${motivo}`, async () => {
      configurar(eu(false));
      const f = await abrir();
      await preencher(f, atual, nova, conf);
      expect(botao(f).disabled).toBe(false);
      campo(f, 'senha-confirmacao').dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      await enviar(f);
      await enviar(f);
      http.expectNone(URL);
    });
  }

  for (const [nome, nova] of [
    ['10 caracteres', 'abcdefgh10'],
    ['128 caracteres', 'Ab1-'.repeat(32)],
    ['acento, emoji e RTL', 'Çãõ-🔐-كلمة‮-senha'],
    ['espaços nas pontas', '  senha nova 2026  '],
    ['caracteres de regex', '^$.*+?()[]{}|\\'],
    ['HTML', '<b>x</b><img src=x>'],
  ] as const) {
    it(`test_ca22_9_habilitado_e_envia_sem_alteracao: ${nome}`, async () => {
      configurar(eu(false));
      const f = await abrir();
      await preencher(f, `  ${ATUAL}  `, nova);
      expect(botao(f).disabled).toBe(false);
      await enviar(f);
      const req = http.expectOne(URL);
      expect(req.request.body).toEqual({ senha_atual: `  ${ATUAL}  `, senha_nova: nova });
      req.flush({ detail: 'x' }, { status: 422, statusText: 'x' });
      await estabilizar(f);
    });
  }

  it('test_ca22_9_nova_de_129_sem_o_maxlength_do_navegador: o servidor decide (corpo sem corte)', async () => {
    // O maxlength só barra a digitação; colado por script, o valor vai inteiro e o 422 aparece
    configurar(eu(false));
    const f = await abrir();
    const nova = 'Ab1-'.repeat(32) + 'z';
    await preencher(f, ATUAL, nova);
    await enviar(f);
    const req = http.expectOne(URL);
    expect((req.request.body as { senha_nova: string }).senha_nova.length).toBe(129);
    req.flush({ detail: 'A senha nova precisa ter de 10 a 128 caracteres' }, { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(texto(el(f).querySelector('[data-erro="senha"]'))).toBe('A senha nova precisa ter de 10 a 128 caracteres');
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.10 Trocar senha: provisória', () => {
  it('test_ca22_10_tag_aviso_sair_e_sem_voltar', async () => {
    configurar(eu(true));
    const f = await abrir();
    const tags = Array.from(el(f).querySelectorAll('.otz-tag'));
    expect(tags.map(texto)).toEqual(['Senha provisória']);
    expect(tags[0].classList.contains('otz-tag--externo')).toBe(true);
    expect(tags[0].classList.contains('otz-tag--pequena')).toBe(true);
    expect(tags[0].querySelector('i.pi.pi-clock[aria-hidden="true"]')).not.toBeNull();
    // Com a provisória, o nome não aparece como tag
    expect(el(f).querySelector('i.pi-user')).toBeNull();
    const aviso = el(f).querySelector('[data-aviso="provisoria"]')!;
    expect(aviso.classList.contains('otz-mensagem')).toBe(true);
    expect(aviso.classList.contains('otz-mensagem--info')).toBe(true);
    expect(aviso.getAttribute('role')).toBe('status');
    expect(aviso.querySelector('i.pi.pi-info-circle[aria-hidden="true"]')).not.toBeNull();
    expect(texto(aviso)).toBe('Você entrou com uma senha provisória. Crie a sua para continuar.');
    expect(aviso.parentElement).toBe(form(f));
    expect(el(f).querySelectorAll('a').length).toBe(0);
    expect(Array.from(el(f).querySelectorAll('button')).map(texto)).toEqual(['Sair', 'Trocar senha']);
    const sair = el(f).querySelector<HTMLButtonElement>('button[type="button"]')!;
    expect(texto(sair)).toBe('Sair');
    expect(sair.classList.contains('otz-botao--secundario')).toBe(true);
    expect(sair.querySelector('i.pi.pi-sign-out[aria-hidden="true"]')).not.toBeNull();
  });

  it('test_ca22_10_sair_limpa_a_sessao_sem_post', async () => {
    configurar(eu(true));
    const f = await abrir();
    await preencher(f, ATUAL, NOVA);
    el(f).querySelector<HTMLButtonElement>('button[type="button"]')!.click();
    await estabilizar(f, 4);
    http.expectNone(URL);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(EuService).eu()).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login');
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.11 Trocar senha: confirmação', () => {
  function verificarDiferente(f: ComponentFixture<unknown>): void {
    const c = campo(f, 'senha-confirmacao');
    const caixa = c.closest('.otz-campo')!;
    expect(caixa.classList.contains('otz-campo--invalido')).toBe(true);
    expect(c.getAttribute('aria-invalid')).toBe('true');
    expect(c.getAttribute('aria-describedby')).toBe('erro-confirmacao');
    const p = el(f).querySelector('p#erro-confirmacao')!;
    expect(p).not.toBeNull();
    expect(p.classList.contains('otz-campo__erro')).toBe(true);
    expect(p.hasAttribute('role')).toBe(false);
    expect(p.closest('[role="alert"]')).toBeNull();
    expect(p.querySelector('i.pi.pi-exclamation-circle[aria-hidden="true"]')).not.toBeNull();
    expect(texto(p)).toBe('As duas senhas novas não são iguais.');
    expect(caixa.contains(p)).toBe(true);
    // Só a confirmação fica marcada
    expect(el(f).querySelectorAll('.otz-campo--invalido').length).toBe(1);
    expect(campo(f, 'senha-nova').hasAttribute('aria-invalid')).toBe(false);
  }

  function verificarSemErro(f: ComponentFixture<unknown>): void {
    const c = campo(f, 'senha-confirmacao');
    expect(c.closest('.otz-campo')!.classList.contains('otz-campo--invalido')).toBe(false);
    expect(c.hasAttribute('aria-invalid')).toBe(false);
    expect(c.hasAttribute('aria-describedby')).toBe(false);
    expect(el(f).querySelector('#erro-confirmacao')).toBeNull();
  }

  it('test_ca22_11_diferente_igual_e_vazia', async () => {
    configurar(eu(false));
    const f = await abrir();
    await preencher(f, ATUAL, NOVA, '');
    verificarSemErro(f);
    await digitar(f, 'senha-confirmacao', 'S');
    verificarDiferente(f);
    await digitar(f, 'senha-confirmacao', NOVA);
    verificarSemErro(f);
    await digitar(f, 'senha-confirmacao', '');
    verificarSemErro(f);
  });

  it('test_ca22_11_reavalia_quando_a_nova_muda', async () => {
    configurar(eu(false));
    const f = await abrir();
    await preencher(f, ATUAL, NOVA);
    verificarSemErro(f);
    await digitar(f, 'senha-nova', NOVA + '!');
    verificarDiferente(f);
    expect(botao(f).disabled).toBe(false); // Spec 37 (D1): o Salvar não desabilita por campo inválido
    await digitar(f, 'senha-nova', NOVA);
    verificarSemErro(f);
    expect(botao(f).disabled).toBe(false);
    // Nova apagada com a confirmação preenchida: diferente
    await digitar(f, 'senha-nova', '');
    verificarDiferente(f);
  });

  const BS = String.fromCharCode(92);
  for (const [nome, nova, conf] of [
    ['termina em $', 'abcdefghi$', 'abcdefghi$xyz'],
    ['.* no meio', 'abc.*defghi', 'abcXYZdefghi'],
    ['só .*', '.*.*.*.*.*', 'qualquer-coisa-123'],
    ['barra invertida', `abc${BS}defghij`, `abc${BS}defghijX`],
    ['alternativa |', 'abcde|fghij', 'abcde'],
    ['NFC x NFD', 'café-senha-1', 'café-senha-1'],
  ] as const) {
    it(`test_ca22_11_regex_diferentes (${nome})`, async () => {
      configurar(eu(false));
      const f = await abrir();
      await preencher(f, ATUAL, nova, conf);
      verificarDiferente(f);
      await semEnvio(f);
    });
  }

  for (const [nome, s] of [
    ['tudo junto', `^$.*+?()[]{}|${BS}`],
    ['emoji', '😀😀😀😀😀😀'],
  ] as const) {
    it(`test_ca22_11_regex_iguais (${nome})`, async () => {
      configurar(eu(false));
      const f = await abrir();
      await preencher(f, ATUAL, s, s);
      verificarSemErro(f);
    });
  }
});

// -------------------------------------------------------------------------------------------
describe('CA22.12 Trocar senha: carregando e sucesso', () => {
  it('test_ca22_12_em_voo_duplo_clique_corpo_e_bearer', async () => {
    configurar(eu(false));
    const f = await abrir();
    await preencher(f, ATUAL, NOVA);
    expect(form(f).hasAttribute('aria-busy')).toBe(false);
    botao(f).click();
    await estabilizar(f, 1);
    botao(f).click();
    form(f).dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(f, 1);
    const reqs = http.match(URL);
    expect(reqs.length).toBe(1);
    const req = reqs[0];
    expect(form(f).getAttribute('aria-busy')).toBe('true');
    for (const id of ['senha-atual', 'senha-nova', 'senha-confirmacao']) expect(campo(f, id).disabled, id).toBe(true);
    expect(botao(f).disabled).toBe(true);
    expect(texto(botao(f))).toBe('Trocando…');
    expect(botao(f).querySelector('i.pi.pi-spin.pi-spinner[aria-hidden="true"]')).not.toBeNull();
    expect(botao(f).hasAttribute('aria-label')).toBe(false);
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ senha_atual: ATUAL, senha_nova: NOVA });
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok-exemplo');
    req.flush({ token: 'tok-exemplo-novo', expira_em: '2100-01-01T00:00:00Z' });
    await estabilizar(f);
    http.match('/api/eu').forEach((r) => r.flush(eu(false)));
    await estabilizar(f);
    expect(localStorage.getItem('assistente.token')).toBe('tok-exemplo-novo');
    expect(TestBed.inject(Router).url).toBe('/');
    expect(segredoNoDom(el(f), 'tok-exemplo-novo')).toEqual([]);
  });

  it('test_ca22_12_ao_responder_com_erro_tudo_volta_habilitado', async () => {
    configurar(eu(false));
    const f = await abrir();
    await preencher(f, ATUAL, NOVA);
    await enviar(f);
    http.expectOne(URL).flush({ detail: 'A senha atual não confere' }, { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(form(f).hasAttribute('aria-busy')).toBe(false);
    for (const id of ['senha-atual', 'senha-nova', 'senha-confirmacao']) expect(campo(f, id).disabled, id).toBe(false);
    expect(texto(botao(f))).toBe('Trocar senha');
    expect(botao(f).disabled).toBe(false);
    // Os valores ficam nos campos para corrigir
    expect(campo(f, 'senha-nova').value).toBe(NOVA);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.13 Trocar senha: erro do envio', () => {
  async function falhar(status: number, corpo: unknown): Promise<ComponentFixture<SenhaPage>> {
    configurar(eu(false));
    const f = await abrir(true);
    await preencher(f, ATUAL, NOVA);
    await enviar(f);
    const req = http.expectOne(URL);
    if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: 'x' });
    else req.flush(corpo as string | object | null, { status, statusText: 'x' });
    await estabilizar(f);
    return f;
  }

  function verificarErro(f: ComponentFixture<unknown>): HTMLElement {
    const m = el(f).querySelector<HTMLElement>('[data-erro="senha"]')!;
    expect(m).not.toBeNull();
    expect(m.classList.contains('otz-mensagem')).toBe(true);
    expect(m.classList.contains('otz-mensagem--erro')).toBe(true);
    expect(m.getAttribute('role')).toBe('alert');
    expect(m.getAttribute('tabindex')).toBe('-1');
    expect(m.querySelector('i.pi.pi-times-circle[aria-hidden="true"]')).not.toBeNull();
    expect(m.parentElement).toBe(form(f));
    const primeiro = form(f).querySelector('.otz-campo')!;
    expect(m.compareDocumentPosition(primeiro) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(document.activeElement).toBe(m);
    return m;
  }

  it('test_ca22_13_422_detail_foco_e_sessao_mantida', async () => {
    const f = await falhar(422, { detail: 'A senha atual não confere' });
    const m = verificarErro(f);
    expect(texto(m)).toBe('A senha atual não confere');
    expect(localStorage.getItem('assistente.token')).toBe('tok-exemplo');
    expect(botao(f).disabled).toBe(false);
    expect(TestBed.inject(Router).url).not.toBe('/login');
    // Nenhum campo vira inválido pelo 422 (D7)
    expect(el(f).querySelector('.otz-campo--invalido')).toBeNull();
  });

  it('test_ca22_13_sem_detail_texto_de_hoje_com_http', async () => {
    const f = await falhar(500, null);
    expect(texto(verificarErro(f))).toBe('Não foi possível trocar a senha. Tente de novo. (HTTP 500)');
  });

  it('test_ca22_13_corpo_html_nao_aparece', async () => {
    const f = await falhar(502, '<html><body><h1>Bad Gateway</h1></body></html>');
    const m = verificarErro(f);
    expect(texto(m)).not.toContain('<html');
    expect(m.querySelector('h1, html, body')).toBeNull();
  });

  it('test_ca22_13_detail_com_html_vira_texto', async () => {
    const f = await falhar(422, { detail: '<b>x</b><img src=x onerror=alert(1)>' });
    const m = verificarErro(f);
    expect(texto(m)).toBe('<b>x</b><img src=x onerror=alert(1)>');
    expect(m.querySelector('b, img')).toBeNull();
  });

  it('test_ca22_13_status_0_texto_compartilhado (D13)', async () => {
    const f = await falhar(0, null);
    expect(texto(verificarErro(f))).toBe('Sem conexão com o servidor.');
  });

  it('test_ca22_13_nova_tentativa_apaga_o_erro', async () => {
    const f = await falhar(422, { detail: 'A senha atual não confere' });
    await digitar(f, 'senha-atual', 'outra-atual');
    expect(el(f).querySelector('[data-erro="senha"]'), 'digitar não apaga').not.toBeNull();
    await enviar(f);
    expect(el(f).querySelector('[data-erro="senha"]')).toBeNull();
    http.expectOne(URL).flush({ detail: 'A senha nova é igual à atual' }, { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(texto(verificarErro(f))).toBe('A senha nova é igual à atual');
  });

  it('test_ca22_13_401_limpa_a_sessao_e_vai_ao_login', async () => {
    const f = await falhar(401, { detail: 'Token inválido ou expirado' });
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
    void f;
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.17 Trocar senha: vocabulário e segredos', () => {
  it('test_ca22_17_vocabulario_nos_estados', async () => {
    for (const [nome, estado] of [
      ['voluntário', eu(false)],
      ['provisória', eu(true)],
      ['sem eu', null],
    ] as const) {
      TestBed.resetTestingModule();
      configurar(estado);
      const f = await abrir();
      expect(vocabularioRuim(el(f)), nome).toEqual([]);
      await preencher(f, ATUAL, NOVA, 'diferente-123');
      expect(vocabularioRuim(el(f)), `${nome}, confirmação`).toEqual([]);
      await digitar(f, 'senha-confirmacao', NOVA);
      await enviar(f);
      expect(vocabularioRuim(el(f)), `${nome}, carregando`).toEqual([]);
      http.expectOne(URL).flush({ detail: 'A senha atual não confere' }, { status: 422, statusText: 'x' });
      await estabilizar(f);
      expect(vocabularioRuim(el(f)), `${nome}, erro`).toEqual([]);
    }
  });

  it('test_ca22_17_senhas_digitadas_nao_aparecem_em_texto_nem_atributo', async () => {
    configurar(eu(false));
    const f = await abrir();
    const atual = 'Atual-Ç🔐-Exemplo';
    const nova = 'Nova-Ç🔐-Exemplo-2026';
    await preencher(f, atual, nova, nova + 'X');
    for (const s of [atual, nova, nova + 'X']) expect(segredoNoDom(el(f), s), s).toEqual([]);
    await digitar(f, 'senha-confirmacao', nova);
    await enviar(f);
    for (const s of [atual, nova]) expect(segredoNoDom(el(f), s), `carregando ${s}`).toEqual([]);
    http.expectOne(URL).flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(f);
    for (const s of [atual, nova]) expect(segredoNoDom(el(f), s), `erro ${s}`).toEqual([]);
    for (const id of ['senha-atual', 'senha-nova', 'senha-confirmacao']) expect(campo(f, id).getAttribute('value'), id).toBeNull();
  });

  it('test_ca22_17_nome_hostil_120_caracteres_emoji_e_html_aparece_como_texto', async () => {
    const nome = ('<b>x</b> Ana 🌸 مرحبا ' + 'n'.repeat(120)).slice(0, 120);
    expect(nome.length).toBe(120);
    configurar(eu(false, nome));
    const f = await abrir();
    const tag = el(f).querySelector('.otz-tag')!;
    expect(texto(tag)).toBe(nome.replace(/\s+/g, ' ').trim());
    expect(el(f).querySelector('b, img, script')).toBeNull();
    // Só i.pi como <i>
    for (const i of Array.from(el(f).querySelectorAll('i'))) expect(i.classList.contains('pi'), i.outerHTML).toBe(true);
    // O nome não vai para atributo (title/aria-label)
    expect(tag.hasAttribute('title')).toBe(false);
    expect(tag.hasAttribute('aria-label')).toBe(false);
  });
});

// -------------------------------------------------------------------------------------------
describe('CA22.18 Trocar senha: status, ícones e controles', () => {
  it('test_ca22_18_estados', async () => {
    for (const [nome, estado] of [
      ['voluntário', eu(false)],
      ['provisória', eu(true)],
    ] as const) {
      TestBed.resetTestingModule();
      configurar(estado);
      const f = await abrir();
      expect(problemasDeControles(el(f)), nome).toEqual([]);
      await preencher(f, ATUAL, NOVA, 'x');
      expect(problemasDeControles(el(f)), `${nome} confirmação`).toEqual([]);
      await digitar(f, 'senha-confirmacao', NOVA);
      await enviar(f);
      expect(problemasDeControles(el(f)), `${nome} carregando`).toEqual([]);
      http.expectOne(URL).flush({ detail: 'x' }, { status: 422, statusText: 'x' });
      await estabilizar(f);
      expect(problemasDeControles(el(f)), `${nome} erro`).toEqual([]);
      for (const s of Array.from(el(f).querySelectorAll('.otz-tag, .otz-mensagem, .otz-campo__erro'))) {
        expect(texto(s), s.outerHTML).not.toBe('');
      }
    }
  });
});

// -------------------------------------------------------------------------------------------
describe('Spec 22 Trocar senha: resposta atrasada', () => {
  for (const status of [422, 500]) {
    it(`erro ${status} depois de sair da tela não lança (foco com a view destruída)`, async () => {
      const erros: unknown[] = [];
      const anterior = rxjsConfig.onUnhandledError;
      rxjsConfig.onUnhandledError = (e) => erros.push(e);
      try {
        configurar(eu(false));
        const f = await abrir();
        await preencher(f, ATUAL, NOVA);
        await enviar(f);
        const req = http.expectOne(URL);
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
