// Spec 13: tela Trocar senha e tela Sem acesso. Ataque: senha provisória (só Sair), botão
// desabilitado até a senha nova ter o mínimo e a confirmação conferir, confirmação diferente com
// erro ligado ao campo, 422 do servidor na tela sem derrubar a sessão, 401 (sessão derrubada) que
// leva ao login, duplo envio, e Sem acesso com Sair que limpa a sessão.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { Eu, Status } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { SemAcessoPage } from './sem-acesso.page';
import { SenhaPage } from './senha.page';

@Component({ template: 'destino' })
class Destino {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

let http: HttpTestingController;

function usuario(trocar_senha: boolean): Eu {
  return { tipo: 'usuario', id: 4, login: 'gestor', nome: 'Gestor da Loja', trocar_senha, perfil: 'ATENDIMENTO', permissoes: {} };
}

function configurar(trocar_senha = true): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok-antigo');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: '', component: Destino },
        { path: 'login', component: Destino },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: new StatusFalso() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(usuario(trocar_senha));
}

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

function raiz(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

async function digitar(f: ComponentFixture<unknown>, sel: string, valor: string): Promise<void> {
  const i = raiz(f).querySelector<HTMLInputElement>(sel)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

function enviar(f: ComponentFixture<unknown>): HTMLButtonElement {
  return raiz(f).querySelector<HTMLButtonElement>('button[type=submit]')!;
}

// Spec 37 (D1): o Salvar não desabilita por campo inválido; clicar não envia nada.
async function semEnvio(f: ComponentFixture<unknown>): Promise<void> {
  expect(enviar(f).disabled).toBe(false);
  raiz(f).querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(f, 1);
  http.expectNone('/api/auth/senha');
}

async function abrir(): Promise<ComponentFixture<SenhaPage>> {
  const f = TestBed.createComponent(SenhaPage);
  await estabilizar(f);
  return f;
}

async function preencher(f: ComponentFixture<unknown>, atual: string, nova: string, confirmacao = nova) {
  await digitar(f, '#senha-atual', atual);
  await digitar(f, '#senha-nova', nova);
  await digitar(f, '#senha-confirmacao', confirmacao);
}

afterEach(() => localStorage.clear());

describe('Spec 13: Trocar senha', () => {
  it('com a provisória: aviso e só Sair (sem Voltar para o painel)', async () => {
    configurar(true);
    const f = await abrir();
    expect(raiz(f).querySelector('[data-aviso=provisoria]')).not.toBeNull();
    const textos = Array.from(raiz(f).querySelectorAll('button, a')).map((b) => b.textContent?.trim());
    expect(textos).toContain('Sair');
    expect(textos).not.toContain('Voltar');
  });

  it('sem a provisória: o nome do usuário e Voltar', async () => {
    configurar(false);
    const f = await abrir();
    expect(raiz(f).textContent).toContain('Gestor da Loja');
    expect(Array.from(raiz(f).querySelectorAll('a')).map((a) => a.textContent?.trim())).toContain('Voltar');
  });

  it('as regras da senha estão no texto de apoio, ligado ao campo', async () => {
    configurar();
    const f = await abrir();
    const nova = raiz(f).querySelector('#senha-nova')!;
    expect(nova.getAttribute('aria-describedby')).toBe('apoio-senha');
    expect(document.getElementById('apoio-senha')?.textContent).toMatch(/10 a 128/);
    expect(nova.getAttribute('maxlength')).toBe('128');
    expect(nova.getAttribute('type')).toBe('password');
  });

  for (const [atual, nova, conf, motivo] of [
    ['', 'Senha-Nova-2026', 'Senha-Nova-2026', 'sem a atual'],
    ['Provisoria-1', 'curta-123', 'curta-123', 'nova com 9'],
    ['Provisoria-1', 'Senha-Nova-2026', 'Senha-Nova-2027', 'confirmação diferente'],
    ['Provisoria-1', '', '', 'nova vazia'],
  ]) {
    it(`Trocar senha desabilitado: ${motivo}`, async () => {
      configurar();
      const f = await abrir();
      await preencher(f, atual, nova, conf);
      expect(enviar(f).disabled).toBe(false);
      raiz(f).querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
      await estabilizar(f);
      http.expectNone('/api/auth/senha');
    });
  }

  // senha.page.ts (input#senha-confirmacao): desde a spec 22 o aria-invalid vem direto de naoConfere()
  it('confirmação diferente mostra o erro ligado ao campo (com aria-invalid)', async () => {
    configurar();
    const f = await abrir();
    await preencher(f, 'Provisoria-1', 'Senha-Nova-2026', 'Senha-Nova-2027');
    const conf = raiz(f).querySelector('#senha-confirmacao')!;
    expect(document.getElementById('erro-confirmacao')?.textContent).toContain('não são iguais');
    expect(conf.getAttribute('aria-describedby')).toBe('erro-confirmacao');
    expect(conf.getAttribute('aria-invalid')).toBe('true');
  });

  it('troca com sucesso: manda as duas, grava a sessão nova e vai para a tela inicial', async () => {
    configurar();
    const f = await abrir();
    await preencher(f, 'Provisoria-1', 'Senha-Nova-2026');
    expect(enviar(f).disabled).toBe(false);
    enviar(f).click();
    await estabilizar(f, 1);
    // Duplo clique durante o envio não manda outro
    enviar(f).click();
    await estabilizar(f, 1);
    const req = http.expectOne('/api/auth/senha');
    expect(req.request.body).toEqual({ senha_atual: 'Provisoria-1', senha_nova: 'Senha-Nova-2026' });
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok-antigo');
    req.flush({ token: 'tok-novo', expira_em: '2100-01-01T00:00:00Z' });
    await estabilizar(f);
    http.match('/api/eu').forEach((r) => r.flush(usuario(false)));
    await estabilizar(f);
    expect(localStorage.getItem('assistente.token')).toBe('tok-novo');
    expect(TestBed.inject(Router).url).toBe('/');
  });

  it('422 (senha atual errada): mostra o motivo, fica na tela e não derruba a sessão', async () => {
    configurar();
    const f = await abrir();
    await preencher(f, 'Errada-123', 'Senha-Nova-2026');
    enviar(f).click();
    await estabilizar(f, 1);
    http.expectOne('/api/auth/senha').flush({ detail: 'A senha atual não confere' }, { status: 422, statusText: 'x' });
    await estabilizar(f);
    expect(raiz(f).querySelector('[data-erro=senha]')?.textContent).toContain('A senha atual não confere');
    expect(localStorage.getItem('assistente.token')).toBe('tok-antigo');
    expect(enviar(f).disabled).toBe(false);
  });

  it('401 (sessão derrubada por outra troca): limpa a sessão e vai para o login', async () => {
    configurar();
    const f = await abrir();
    await preencher(f, 'Provisoria-1', 'Senha-Nova-2026');
    enviar(f).click();
    await estabilizar(f, 1);
    http.expectOne('/api/auth/senha').flush({ detail: 'Token inválido ou expirado' }, { status: 401, statusText: 'x' });
    await estabilizar(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login?motivo=sessao&volta=%2F');
  });

  it('Sair na troca obrigatória limpa a sessão e vai para o login', async () => {
    configurar(true);
    const f = await abrir();
    Array.from(raiz(f).querySelectorAll<HTMLButtonElement>('button')).find((b) => b.textContent?.trim() === 'Sair')!.click();
    await estabilizar(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(EuService).eu()).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login');
  });
});

// Volta 1: a confirmação era conferida por um validador pattern feito da senha nova escapada, e o
// Validators.pattern do Angular só põe o "$" do fim quando a string não termina em "$": senha nova
// terminada em "$" virava um padrão sem âncora no fim. Desde a spec 22 o aria-invalid vem de
// naoConfere() (comparação direta); os casos continuam valendo.
describe('Spec 13 volta 1: confirmação da senha com caracteres especiais de regex', () => {
  const longa = 'A1-'.repeat(42) + 'xy'; // 128
  const BS = String.fromCharCode(92);
  const DIFERENTES: [string, string, string][] = [
    ['termina em $ e a confirmação continua', 'abcdefghi$', 'abcdefghi$xyz'],
    ['termina em $$', 'abcdefgh$$', 'abcdefgh$$x'],
    ['começa com ^', '^abcdefghij', '^abcdefghijk'],
    ['.* no meio', 'abc.*defghi', 'abcXYZdefghi'],
    ['só .*', '.*.*.*.*.*', 'qualquer-coisa-123'],
    ['parêntese aberto', '(abcdefghi', '(abcdefghi)'],
    ['barra invertida', `abc${BS}defghij`, `abc${BS}defghijX`],
    ['barra invertida no fim', `abcdefghi${BS}`, `abcdefghi${BS}${BS}`],
    ['colchete aberto', '[abcdefghi', '[abcdefghiX'],
    ['alternativa |', 'abcde|fghij', 'abcde'],
    ['confirmação é prefixo', 'abcdefghij', 'abcdefghi'],
    ['128 com o último diferente', longa, longa.slice(0, -1) + 'z'],
  ];
  for (const [nome, nova, conf] of DIFERENTES) {
    it(`diferentes (${nome}): aria-invalid, erro visível e envio bloqueado`, async () => {
      configurar();
      const f = await abrir();
      await preencher(f, 'Provisoria-1', nova, conf);
      const campo = raiz(f).querySelector('#senha-confirmacao')!;
      expect(document.getElementById('erro-confirmacao'), 'mensagem de erro').not.toBeNull();
      expect(campo.getAttribute('aria-invalid'), 'aria-invalid').toBe('true');
      await semEnvio(f);
    });
  }

  const IGUAIS: [string, string][] = [
    ['termina em $', 'abcdefghi$'],
    ['começa com ^', '^abcdefghij'],
    ['.*', '.*.*.*.*.*'],
    ['parêntese', '(abcdefghi'],
    ['barra invertida', `abc${BS}defghij`],
    ['colchete', '[abcdefghi'],
    ['tudo junto', `^$.*+?()[]{}|${BS}`],
    ['128 caracteres', longa],
    ['emoji e acento', 'Çãõ-😀-senha'],
  ];
  for (const [nome, senha] of IGUAIS) {
    it(`iguais (${nome}): válida, sem erro e com envio liberado`, async () => {
      configurar();
      const f = await abrir();
      await preencher(f, 'Provisoria-1', senha, senha);
      const campo = raiz(f).querySelector('#senha-confirmacao')!;
      expect(document.getElementById('erro-confirmacao')).toBeNull();
      expect(campo.getAttribute('aria-invalid')).toBeNull();
      expect(enviar(f).disabled).toBe(false);
    });
  }

  it('mudar a senha nova depois da confirmação reavalia (igual -> diferente -> igual)', async () => {
    configurar();
    const f = await abrir();
    await preencher(f, 'Provisoria-1', 'abcdefghi$', 'abcdefghi$');
    const campo = raiz(f).querySelector('#senha-confirmacao')!;
    expect(campo.getAttribute('aria-invalid')).toBeNull();
    await digitar(f, '#senha-nova', 'abcdefghi$Z');
    expect(campo.getAttribute('aria-invalid')).toBe('true');
    await semEnvio(f);
    await digitar(f, '#senha-nova', 'abcdefghi$');
    expect(campo.getAttribute('aria-invalid')).toBeNull();
  });
});

describe('Spec 13: Sem acesso', () => {
  it('mostra o nome, Sair e Conferir de novo; Sair limpa a sessão', async () => {
    configurar(false);
    const f = TestBed.createComponent(SemAcessoPage);
    await estabilizar(f);
    expect(raiz(f).textContent).toContain('Gestor da Loja');
    const botoes = Array.from(raiz(f).querySelectorAll<HTMLButtonElement>('button'));
    expect(botoes.map((b) => b.textContent?.trim())).toEqual(['Sair', 'Conferir de novo']);
    botoes[1].click();
    await estabilizar(f);
    http.expectOne('/api/eu').flush(usuario(false));
    await estabilizar(f);
    botoes[0].click();
    await estabilizar(f);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(TestBed.inject(Router).url).toBe('/login');
  });
});
