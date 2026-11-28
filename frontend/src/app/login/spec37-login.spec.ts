// Spec 37, CA37.13 (mudada pela spec X): o login mostra "Usuário" e "Senha"; o link "Entrar como administrador" saiu e o login sem usuário não envia. API simulada (HttpTestingController).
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

const resposta = { token: 'tok-exemplo', expira_em: new Date(Date.now() + 3_600_000).toISOString() };

describe('CA37.13 login: Usuário e senha (spec X)', () => {
  it('CAX.4 o campo se chama "Usuário" (sem "opcional") e o link do administrador não existe mais', async () => {
    const f = await abrir();
    expect((el(f).querySelector('label[for="usuario"]')?.textContent ?? '').trim()).toBe('Usuário');
    expect(q(f, '[data-alternar-administrador]')).toBeNull();
    expect(el(f).textContent).not.toContain('Entrar como administrador');
    expect(el(f).textContent).not.toContain('opcional');
  });

  it('CAX.4 o dono entra com usuário e senha e vai para / (tela inicial)', async () => {
    const f = await abrir();
    await digitar(f, '#usuario', 'dono');
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    const r = http.expectOne(LOGIN);
    expect(r.request.body).toEqual({ usuario: 'dono', senha: 'senha-exemplo-1' });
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

  it('CAX.4 sem usuário: não envia, marca o campo e pede o usuário', async () => {
    const f = await abrir();
    document.body.appendChild(el(f));
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    http.expectNone(LOGIN);
    expect(q(f, '#usuario')!.getAttribute('aria-invalid')).toBe('true');
    expect(el(f).textContent).toContain('Informe o usuário');
    expect(el(f).textContent).not.toContain('administrador.');
    el(f).remove();
  });

  it('CAX.4 o 401 mostra o texto de usuário ou senha incorretos', async () => {
    const f = await abrir();
    await digitar(f, '#usuario', 'dono');
    await digitar(f, '#senha', 'senha-exemplo-1');
    await enviar(f);
    http.expectOne(LOGIN).flush({ detail: 'x' }, { status: 401, statusText: 'x' });
    await estabilizar(f);
    expect((el(f).textContent ?? '')).toContain('Usuário ou senha incorretos');
  });
});
