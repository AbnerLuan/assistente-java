// Spec 37, CA37.1 em Trocar senha: o Salvar fica habilitado com campo inválido; ao clicar nada é enviado,
// o foco vai ao primeiro campo inválido e aparece o aviso de erro. API simulada; dados sintéticos.
import { ApplicationRef, Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Eu } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { Avisos } from '../shared/avisos';
import { SenhaPage } from './senha.page';

@Component({ template: 'destino' })
class Destino {}

const URL = '/api/auth/senha';
const NOVA = 'Senha-Nova-2026';
const ATUAL = 'senhaexemplo1';

let http: HttpTestingController;
let anexados: HTMLElement[] = [];

beforeEach(() => {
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
  const eu: Eu = { tipo: 'usuario', id: 4, login: 'ana.exemplo', nome: 'Ana', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} };
  TestBed.inject(EuService).eu.set(eu);
});

afterEach(() => {
  anexados.forEach((e) => e.remove());
  anexados = [];
  localStorage.clear();
});

async function estabilizar(f: ComponentFixture<unknown>, voltas = 3): Promise<void> {
  const app = TestBed.inject(ApplicationRef);
  for (let i = 0; i < voltas; i++) {
    f.detectChanges();
    app.tick();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(): Promise<ComponentFixture<SenhaPage>> {
  const f = TestBed.createComponent(SenhaPage);
  document.body.appendChild(f.nativeElement);
  anexados.push(f.nativeElement);
  await estabilizar(f);
  return f;
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const campo = (f: ComponentFixture<unknown>, id: string) => el(f).querySelector<HTMLInputElement>(`#${id}`)!;
const botao = (f: ComponentFixture<unknown>) => el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!;
const erros = () =>
  TestBed.inject(Avisos)
    .lista()
    .filter((a) => a.tipo === 'erro')
    .map((a) => a.mensagem);

async function digitar(f: ComponentFixture<unknown>, id: string, valor: string): Promise<void> {
  const i = campo(f, id);
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await estabilizar(f, 1);
}

async function clicarSalvar(f: ComponentFixture<unknown>): Promise<void> {
  botao(f).focus();
  botao(f).click();
  await estabilizar(f);
}

describe('CA37.1 Senha: Salvar habilitado, foco e aviso', () => {
  it('CA37.1 tudo vazio: Salvar habilitado; clicar não envia, marca os campos e foca a senha atual', async () => {
    const f = await abrir();
    expect(botao(f).disabled).toBe(false);
    await clicarSalvar(f);
    http.expectNone(URL);
    expect(campo(f, 'senha-atual').getAttribute('aria-invalid')).toBe('true');
    expect(campo(f, 'senha-nova').getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(campo(f, 'senha-atual'));
    expect(erros().some((m) => m.startsWith('Corrija o campo'))).toBe(true);
  });

  it('CA37.1 antes do primeiro Salvar os campos vazios não ficam marcados', async () => {
    const f = await abrir();
    expect(el(f).querySelector('[aria-invalid="true"]')).toBeNull();
    expect(el(f).querySelector('.otz-campo--invalido')).toBeNull();
  });

  it('CA37.1 atual preenchida e nova curta (9): o foco vai à senha nova', async () => {
    const f = await abrir();
    await digitar(f, 'senha-atual', ATUAL);
    await digitar(f, 'senha-nova', 'abcdefgh9');
    await digitar(f, 'senha-confirmacao', 'abcdefgh9');
    await clicarSalvar(f);
    http.expectNone(URL);
    expect(document.activeElement).toBe(campo(f, 'senha-nova'));
    expect(campo(f, 'senha-atual').getAttribute('aria-invalid')).toBeNull();
    expect(erros().at(-1)).toBe('Corrija o campo Senha nova');
  });

  it('CA37.1 confirmação diferente: o foco vai à confirmação', async () => {
    const f = await abrir();
    await digitar(f, 'senha-atual', ATUAL);
    await digitar(f, 'senha-nova', NOVA);
    await digitar(f, 'senha-confirmacao', NOVA + 'x');
    await clicarSalvar(f);
    http.expectNone(URL);
    expect(document.activeElement).toBe(campo(f, 'senha-confirmacao'));
  });

  it('CA37.1 nova com exatamente 10 caracteres é válida (limite): envia', async () => {
    const f = await abrir();
    await digitar(f, 'senha-atual', ATUAL);
    await digitar(f, 'senha-nova', 'abcdefghi0');
    await digitar(f, 'senha-confirmacao', 'abcdefghi0');
    await clicarSalvar(f);
    const r = http.expectOne(URL);
    expect(botao(f).disabled).toBe(true);
    expect(botao(f).textContent).toContain('Trocando…');
    r.flush(null, { status: 401, statusText: 'x' });
  });

  it('CA37.1 corrigindo os campos, o mesmo botão envia', async () => {
    const f = await abrir();
    await clicarSalvar(f);
    http.expectNone(URL);
    await digitar(f, 'senha-atual', ATUAL);
    await digitar(f, 'senha-nova', NOVA);
    await digitar(f, 'senha-confirmacao', NOVA);
    await clicarSalvar(f);
    expect(http.expectOne(URL).request.body).toEqual({ senha_atual: ATUAL, senha_nova: NOVA });
  });

  it('CA37.1 Enter (submit do formulário) com erro tem o mesmo efeito do clique', async () => {
    const f = await abrir();
    el(f).querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }));
    await estabilizar(f);
    http.expectNone(URL);
    expect(document.activeElement).toBe(campo(f, 'senha-atual'));
  });
});
