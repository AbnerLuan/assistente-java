// Spec 40, CA40.9: o menu Conta funciona por teclado: o foco vai ao primeiro item ao abrir, as setas
// navegam, Esc fecha e devolve o foco ao botão. Shell real em tela estreita (matchMedia simulado);
// API simulada; dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CadastrosAguardandoService } from '../equipe/cadastros-aguardando.service';
import { CadastrosAguardandoFalso } from '../test/cadastros-aguardando-falso';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Eu, Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { master, sessaoGravada, texto, usuario } from '../test/spec40';
import { Shell } from './shell';

@Component({ template: '<p>tela</p>' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}
class AguardandoFalso {
  readonly temFila = signal(false);
  readonly total = signal(0);
  readonly acompanhar = vi.fn();
}

let ouvintes: ((e: { matches: boolean }) => void)[] = [];
let original: typeof window.matchMedia | undefined;

function simularLargura(estreita: boolean): void {
  ouvintes = [];
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      matches: estreita,
      media,
      addEventListener: (_t: string, f: (e: { matches: boolean }) => void) => ouvintes.push(f),
      removeEventListener: (_t: string, f: (e: { matches: boolean }) => void) => {
        ouvintes = ouvintes.filter((o) => o !== f);
      },
    }),
  });
}

let falso: StatusFalso;
let http: HttpTestingController;

const status = (perfil: string): Status =>
  ({ evolution: { estado: 'open' }, conversas: { total: 3, autorizadas: 2, pendentes: 1 }, ultima_mensagem_em: null, perfil }) as Status;

beforeEach(() => {
  original = window.matchMedia;
  sessaoGravada(Date.now() + 3_600_000);
  falso = new StatusFalso();
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: StatusService, useValue: falso },
      { provide: AguardandoService, useValue: new AguardandoFalso() },
      { provide: CadastrosAguardandoService, useValue: new CadastrosAguardandoFalso() },
      { provide: NAVEGAR_PARA_FORA, useValue: vi.fn() },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  simularLargura(true);
});

afterEach(() => {
  localStorage.clear();
  document.querySelectorAll('app-shell').forEach((e) => e.remove());
  if (original) Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
  else delete (window as unknown as Record<string, unknown>)['matchMedia'];
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    f.detectChanges();
    await f.whenStable();
    await new Promise((r) => setTimeout(r, 0));
  }
  f.detectChanges();
}

async function abrir(eu: Eu, perfil = 'PESSOAL'): Promise<ComponentFixture<Shell>> {
  TestBed.inject(EuService).eu.set(eu);
  falso.status.set(status(perfil));
  await TestBed.inject(Router).navigateByUrl('/');
  const f = TestBed.createComponent(Shell);
  document.body.appendChild(f.nativeElement as HTMLElement);
  await estabilizar(f);
  return f;
}

const raiz = (f: ComponentFixture<unknown>) => f.nativeElement as HTMLElement;
const botao = (f: ComponentFixture<unknown>) => raiz(f).querySelector<HTMLButtonElement>('[data-conta-botao]')!;
const painel = (f: ComponentFixture<unknown>) => raiz(f).querySelector<HTMLElement>('[data-conta-painel]');
const itens = (f: ComponentFixture<unknown>) =>
  Array.from(raiz(f).querySelectorAll<HTMLElement>('[data-conta-painel] a, [data-conta-painel] button'));

function tecla(alvo: EventTarget, key: string): KeyboardEvent {
  const e = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
  alvo.dispatchEvent(e);
  return e;
}

async function abrirMenu(f: ComponentFixture<Shell>): Promise<void> {
  botao(f).focus();
  botao(f).click();
  await estabilizar(f);
}

describe('CA40.9 foco ao abrir', () => {
  it('clicar em Conta abre o painel e leva o foco ao primeiro item', async () => {
    const f = await abrir(master());
    expect(painel(f)).toBeNull();
    expect(botao(f).getAttribute('aria-expanded')).toBe('false');
    await abrirMenu(f);
    expect(painel(f)).not.toBeNull();
    expect(botao(f).getAttribute('aria-expanded')).toBe('true');
    expect(document.activeElement).toBe(itens(f)[0]);
    expect(texto(itens(f)[0])).toBe('Usuários');
  });

  it('seta para baixo no botão fechado abre o menu com foco no primeiro item', async () => {
    const f = await abrir(master());
    botao(f).focus();
    const e = tecla(botao(f), 'ArrowDown');
    expect(e.defaultPrevented).toBe(true);
    await estabilizar(f);
    expect(painel(f)).not.toBeNull();
    expect(document.activeElement).toBe(itens(f)[0]);
  });

  it('seta para baixo no botão já aberto não fecha o menu', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    botao(f).focus();
    tecla(botao(f), 'ArrowDown');
    await estabilizar(f);
    expect(painel(f)).not.toBeNull();
  });

  it('clicar de novo em Conta fecha', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    botao(f).click();
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(botao(f).getAttribute('aria-expanded')).toBe('false');
  });

  it('usuário comum sem Logs: o primeiro item é "Trocar senha" e há "Sair"', async () => {
    const f = await abrir(usuario({ conversas: 'ver' }));
    await abrirMenu(f);
    expect(itens(f).map((i) => texto(i))).toEqual(['Trocar senha', 'Sair']);
    expect(document.activeElement).toBe(itens(f)[0]);
  });
});

describe('CA40.9 setas, Home e End', () => {
  it('ArrowDown percorre os itens e volta ao primeiro no fim', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    const todos = itens(f);
    expect(todos.length).toBeGreaterThanOrEqual(3);
    for (let i = 1; i < todos.length; i++) {
      const e = tecla(document.activeElement!, 'ArrowDown');
      expect(e.defaultPrevented).toBe(true);
      expect(document.activeElement).toBe(todos[i]);
    }
    tecla(document.activeElement!, 'ArrowDown');
    expect(document.activeElement).toBe(todos[0]);
  });

  it('ArrowUp sobe e, no primeiro, vai ao último', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    const todos = itens(f);
    tecla(document.activeElement!, 'ArrowUp');
    expect(document.activeElement).toBe(todos[todos.length - 1]);
    tecla(document.activeElement!, 'ArrowUp');
    expect(document.activeElement).toBe(todos[todos.length - 2]);
  });

  it('Home vai ao primeiro, End ao último', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    const todos = itens(f);
    tecla(document.activeElement!, 'End');
    expect(document.activeElement).toBe(todos[todos.length - 1]);
    tecla(document.activeElement!, 'Home');
    expect(document.activeElement).toBe(todos[0]);
  });

  it('outras teclas (letras, Enter, Tab) não são engolidas', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    for (const k of ['a', 'Enter', 'Tab', ' ', 'ArrowLeft', 'ArrowRight', 'PageDown']) {
      const e = tecla(document.activeElement!, k);
      expect(e.defaultPrevented, k).toBe(false);
    }
  });

  it('foco fora dos itens (botão) e seta: não lança', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    botao(f).focus();
    expect(() => tecla(painel(f)!, 'ArrowDown')).not.toThrow();
  });
});

describe('CA40.9 Esc e clique fora', () => {
  it('Esc fecha e devolve o foco ao botão Conta', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    expect(document.activeElement).toBe(itens(f)[0]);
    tecla(document, 'Escape');
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(botao(f).getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(botao(f));
  });

  it('Esc com o menu fechado não rouba o foco de outro controle', async () => {
    const f = await abrir(master());
    const outro = document.createElement('input');
    document.body.appendChild(outro);
    outro.focus();
    tecla(document, 'Escape');
    await estabilizar(f);
    expect(document.activeElement).toBe(outro);
    outro.remove();
  });

  it('Esc com o foco num item do meio ainda devolve o foco ao botão', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    tecla(document.activeElement!, 'ArrowDown');
    tecla(document, 'Escape');
    await estabilizar(f);
    expect(document.activeElement).toBe(botao(f));
  });

  it('clicar fora fecha o menu', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    document.body.click();
    await estabilizar(f);
    expect(painel(f)).toBeNull();
  });

  it('clicar dentro do painel (área sem ação) não fecha', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    painel(f)!.click();
    await estabilizar(f);
    expect(painel(f)).not.toBeNull();
  });

  it('abrir, fechar e abrir de novo repete o foco no primeiro item', async () => {
    const f = await abrir(master());
    for (let i = 0; i < 3; i++) {
      await abrirMenu(f);
      expect(document.activeElement).toBe(itens(f)[0]);
      tecla(document, 'Escape');
      await estabilizar(f);
    }
  });

  it('navegar para outra rota fecha o menu', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    await TestBed.inject(Router).navigateByUrl('/docs');
    await estabilizar(f);
    expect(painel(f)).toBeNull();
  });

  it('crescer a janela (deixa de ser estreita) fecha o menu e some o botão', async () => {
    const f = await abrir(master());
    await abrirMenu(f);
    ouvintes.forEach((o) => o({ matches: false }));
    await estabilizar(f);
    expect(painel(f)).toBeNull();
    expect(botao(f)).toBeNull();
  });
});

describe('CA40.9 acessibilidade do botão', () => {
  it('o botão tem aria-haspopup, aria-controls para o painel e o painel existe com esse id', async () => {
    const f = await abrir(master());
    expect(botao(f).getAttribute('aria-haspopup')).toBe('true');
    await abrirMenu(f);
    const id = botao(f).getAttribute('aria-controls')!;
    expect(raiz(f).querySelector('#' + id)).toBe(painel(f));
  });

  it('em tela larga não existe o botão Conta (a sessão fica no topo)', async () => {
    simularLargura(false);
    const f = await abrir(master());
    expect(botao(f)).toBeNull();
  });

  it('http.verify: o Shell não faz chamadas inesperadas', async () => {
    await abrir(master());
    http.verify();
  });
});
