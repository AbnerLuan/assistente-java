// Spec 37, CA37.13: o login mostra "Usuário" e o link "Entrar como administrador", que esconde o campo.
// Os dois caminhos fazem login. API simulada (HttpTestingController).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { semCadastro } from '../conta/sem-cadastro.testing';
import { authInterceptor } from '../core/auth.interceptor';
import { LoginPage } from './login.page';

@Component({ template: 'agentes' })
class Destino {}

const LOGIN = '/api/auth/login';
let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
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
});

afterEach(() => {
  http.match('/api/eu'); // o guard da tela inicial consulta o /api/eu depois do login
  http.verify();
  localStorage.clear();
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

const el = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const q = <T extends HTMLElement>(f: ComponentFixture<unknown>, s: string) => el(f).querySelector<T>(s);

async function digitar(f: ComponentFixture<unknown>, sel: string, valor: string): Promise<void> {
  const i = q<HTMLInputElement>(f, sel)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  await estabilizar(f);
}

async function enviar(f: ComponentFixture<unknown>): Promise<void> {
  q<HTMLFormElement>(f, 'form')!.dispatchEvent(new Event('submit', { cancelable: true }));
  await estabilizar(f);
}

async function abrir(): Promise<ComponentFixture<LoginPage>> {
  const f = TestBed.createComponent(LoginPage);
  await estabilizar(f);
  return f;
}

const alternar = (f: ComponentFixture<unknown>) => q<HTMLButtonElement>(f, '[data-alternar-administrador]')!;
const resposta = { token: 'tok-exemplo', expira_em: new Date(Date.now() + 3_600_000).toISOString() };

describe('CA37.13 login: Usuário e Entrar como administrador', () => {
  it('CA37.13 o campo se chama "Usuário" (sem "opcional") e o link do administrador existe', async () => {
    const f = await abrir();
    expect((el(f).querySelector('label[for="usuario"]')?.textContent ?? '').trim()).toBe('Usuário');
    expect((alternar(f).textContent ?? '').trim()).toBe('Entrar como administrador');
    expect(el(f).textContent).not.toContain('opcional');
  });

  it('CA37.13 o link esconde o campo Usuário, vira "Entrar com usuário" e volta a mostrar', async () => {
    const f = await abrir();
    alternar(f).click();
    await estabilizar(f);
    expect(q(f, '#usuario')).toBeNull();
    expect((alternar(f).textContent ?? '').trim()).toBe('Entrar com usuário');
    alternar(f).click();
    await estabilizar(f);
    expect(q(f, '#usuario')).not.toBeNull();
  });

  it('CA37.13 administrador: entra só com a senha (corpo sem usuário) e vai para / (tela inicial)', async () => {
    const f = await abrir();
    alternar(f).click();
    await estabilizar(f);
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    const r = http.expectOne(LOGIN);
    expect(r.request.body).toEqual({ senha: 'senha-exemplo-1' });
    r.flush(resposta);
    await estabilizar(f);
    await TestBed.inject(Router).navigated;
    expect(TestBed.inject(Router).url).toBe('/');
  });

  it('CA37.13 usuário comum: entra com usuário e senha (corpo com usuário aparado)', async () => {
    const f = await abrir();
    await digitar(f, '#usuario', '  ana.exemplo ');
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    const r = http.expectOne(LOGIN);
    expect(r.request.body.senha).toBe('senha-exemplo-1');
    expect(String(r.request.body.usuario).trim()).toBe('ana.exemplo');
    r.flush(resposta);
    await estabilizar(f);
    await TestBed.inject(Router).navigated;
    expect(TestBed.inject(Router).url).toBe('/');
  });

  it('CA37.13 modo comum sem usuário: não envia, marca o campo e foca nele (nunca entra como administrador)', async () => {
    const f = await abrir();
    document.body.appendChild(el(f));
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    http.expectNone(LOGIN);
    expect(q(f, '#usuario')!.getAttribute('aria-invalid')).toBe('true');
    expect(el(f).textContent).toContain('Informe o usuário');
    el(f).remove();
  });

  it('CA37.13 voltar de administrador para usuário não reaproveita o usuário digitado antes', async () => {
    const f = await abrir();
    await digitar(f, '#usuario', 'ana.exemplo');
    alternar(f).click();
    await estabilizar(f);
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    // no modo administrador o corpo não leva usuário, mesmo com um digitado antes
    const r = http.expectOne(LOGIN);
    expect(r.request.body).toEqual({ senha: 'senha-exemplo-1' });
    r.flush({ detail: 'x' }, { status: 401, statusText: 'x' });
    await estabilizar(f);
    expect((el(f).textContent ?? '')).toContain('Senha incorreta');
  });

  it('CA37.13 o texto de ajuda do Usuário cita o administrador pelo botão', async () => {
    const f = await abrir();
    expect(el(f).querySelector('[data-apoio="login.usuario"]')?.textContent).toContain('Entrar como administrador');
  });
});
