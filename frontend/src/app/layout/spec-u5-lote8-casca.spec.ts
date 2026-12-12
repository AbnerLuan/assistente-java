// Spec U5 (lote 8), U22 e U23: o primeiro desenho da equipe. O servidor escreve data-perfil no <html> do ATENDIMENTO; com ele (e sem /api/status nem /api/eu) a barra é neutra: sem
// "Assistente", sem o menu antigo e sem "Consultando status…". O PESSOAL não tem o atributo e não muda. A paleta da equipe guardada vale já na abertura.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { CHAVE_DO_TEMA_DA_EQUIPE } from '../cliente/tema.service';
import { Shell } from './shell';
import { abrirSistema, lerArquivo } from '../test/spec40';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const equipe = (): Eu => ({ tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} });
const html = () => document.documentElement;
const texto = (f: ComponentFixture<unknown>) => (f.nativeElement as HTMLElement).textContent ?? '';
const itens = (f: ComponentFixture<unknown>) => (f.nativeElement as HTMLElement).querySelectorAll('.shell__item').length;
let falso: StatusFalso;
let http: HttpTestingController;

beforeEach(() => {
  html().removeAttribute('data-perfil');
  html().removeAttribute('data-tema');
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useClass: AguardandoFalso },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  html().removeAttribute('data-perfil');
  html().removeAttribute('data-tema');
  localStorage.clear();
});

async function abrir(eu: Eu | null): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  await TestBed.inject(Router).navigateByUrl('/');
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
  return f;
}

describe('CAU5.22.3: ATENDIMENTO conhecido pelo <html>, sem status e sem /api/eu', () => {
  it('a barra é neutra: sem "Assistente", sem itens de menu e sem "Consultando status…"', async () => {
    html().setAttribute('data-perfil', 'ATENDIMENTO');
    const f = await abrir(null);
    const marca = (f.nativeElement as HTMLElement).querySelector('.otz-topbar__marca')?.textContent?.trim();
    expect(marca).toBe('');
    expect(texto(f)).not.toContain('Assistente');
    expect(texto(f)).not.toContain('Consultando status');
    expect(itens(f)).toBe(0);
    f.destroy();
  });

  it('com o /api/eu (e ainda sem status) a marca é "Deu Retorno" e o menu da equipe já está certo', async () => {
    html().setAttribute('data-perfil', 'ATENDIMENTO');
    const f = await abrir(equipe());
    http.match('/api/equipe/tema');
    expect((f.nativeElement as HTMLElement).querySelector('.otz-topbar__marca')?.textContent?.trim()).toBe('Deu Retorno');
    expect(texto(f)).not.toContain('Assistente');
    expect(texto(f)).not.toContain('Consultando status');
    abrirSistema(f);
    expect(texto(f)).toContain('Cadastros');
    f.destroy();
  });
});

describe('CAU5.22.3b: falha do /api/status e do /api/eu', () => {
  it('sai do estado neutro: marca "Deu Retorno" e menu de volta, em vez de ficar em branco', async () => {
    html().setAttribute('data-perfil', 'ATENDIMENTO');
    TestBed.inject(EuService).eu.set(null);
    TestBed.inject(EuService).falhou.set(true);
    falso.erro.set(true);
    const f = TestBed.createComponent(Shell);
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('.otz-topbar__marca')?.textContent?.trim()).toBe('Deu Retorno');
    expect(itens(f)).toBeGreaterThan(0);
    f.destroy();
  });
});

describe('CAU5.22.4b: paleta guardada com o /api/eu ainda desconhecido', () => {
  it('não aplica o padrão nem apaga o que estava guardado até saber quem entrou', async () => {
    html().setAttribute('data-perfil', 'ATENDIMENTO');
    localStorage.setItem(CHAVE_DO_TEMA_DA_EQUIPE, 'otimiza');
    TestBed.inject(EuService).eu.set(null);
    const f = TestBed.createComponent(Shell);
    f.detectChanges();
    await f.whenStable();
    expect(localStorage.getItem(CHAVE_DO_TEMA_DA_EQUIPE)).toBe('otimiza');
    expect(html().hasAttribute('data-tema')).toBe(false);
    f.destroy();
  });
});

describe('CAU5.22.5: o PESSOAL não muda', () => {
  it('sem o atributo: "Assistente", menu comum e "Consultando status…" como sempre', async () => {
    const f = await abrir(equipe());
    expect((f.nativeElement as HTMLElement).querySelector('.otz-topbar__marca')?.textContent?.trim()).toBe('Assistente');
    expect(texto(f)).toContain('Consultando status');
    expect(itens(f)).toBeGreaterThan(0);
    expect(html().hasAttribute('data-perfil')).toBe(false);
    f.destroy();
  });
});

describe('CAU5.22.4: a paleta da equipe guardada', () => {
  it('abre já na paleta guardada, grava a que o servidor responde e sai ao deixar de ser da equipe', async () => {
    localStorage.setItem(CHAVE_DO_TEMA_DA_EQUIPE, 'deu-retorno-escuro');
    falso.status.set({ evolution: { estado: 'open' }, conversas: { total: 1, autorizadas: 1, pendentes: 0 }, ultima_mensagem_em: null, perfil: 'ATENDIMENTO' } as Status);
    const f = await abrir(equipe());
    expect(html().getAttribute('data-tema')).toBe('deu-retorno-escuro');
    http.expectOne('/api/equipe/tema').flush({ tema: 'otimiza' });
    expect(html().getAttribute('data-tema')).toBe('otimiza');
    expect(localStorage.getItem(CHAVE_DO_TEMA_DA_EQUIPE)).toBe('otimiza');
    f.destroy();
  });

  it('um valor guardado que não é paleta é ignorado', async () => {
    localStorage.setItem(CHAVE_DO_TEMA_DA_EQUIPE, 'qualquer');
    falso.status.set({ evolution: { estado: 'open' }, conversas: { total: 1, autorizadas: 1, pendentes: 0 }, ultima_mensagem_em: null, perfil: 'ATENDIMENTO' } as Status);
    const f = await abrir(equipe());
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    http.match('/api/equipe/tema');
    f.destroy();
  });
});

describe('CAU5.23.1: o conteúdo é o bloco de referência dos .otz-sr-only', () => {
  it('shell.css e shell-do-cliente.css dão position: relative ao conteúdo', async () => {
    const shell = await lerArquivo('src/app/layout/shell.css');
    const cliente = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    expect(/\.shell__conteudo \{[^}]*position: relative/.test(shell)).toBe(true);
    expect(/\.cliente-conteudo \{[^}]*position: relative/.test(cliente)).toBe(true);
  });
});
