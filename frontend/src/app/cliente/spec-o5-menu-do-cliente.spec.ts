// Spec O, O5 (CAO5.2): o item Envio em massa do painel do cliente só existe quando o servidor o manda no menu (a equipe liberou a função para aquele cliente); as rotas do cliente
// exigem a função. Casco real, API simulada, dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Route, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { CONTEXTO_DOS_ENVIOS, ContextoDosEnvios } from '../atendimento/envios/contexto-dos-envios';
import { routes } from '../app.routes';
import { estabilizar, texto } from '../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class VazioDoCasco {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

function painel(menu: string[]): PainelDoCliente {
  return { ...PAINEL_DE_OPERACAO, modo: 'cliente', cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false }, responsavel: true, menu };
}

let original: typeof window.matchMedia | undefined;
let fixture: ComponentFixture<ShellDoCliente>;

async function abrir(menu: string[]): Promise<HTMLElement> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({ matches: false, media, addEventListener: () => undefined, removeEventListener: () => undefined }),
  });
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: VazioDoCasco }]), provideHttpClient(), provideHttpClientTesting(), { provide: AguardandoService, useClass: AguardandoFalso }],
  });
  const http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel(menu));
  fixture = TestBed.createComponent(ShellDoCliente);
  fixture.detectChanges();
  http.expectOne('/api/conta/cobranca').flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

const rotulos = (e: Element) => Array.from(e.querySelectorAll('[data-item]')).map((i) => texto(i));

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('CAO5.2 menu do painel do cliente', () => {
  it('com a função liberada o servidor manda o item e ele aparece em "Dia a dia", com o endereço do cliente', async () => {
    const el = await abrir(['inicio', 'conversas', 'esperando', 'relatorios', 'envio-em-massa', 'conta']);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    expect(rotulos(lateral)).toContain('Envio em massa');
    const item = lateral.querySelector<HTMLAnchorElement>('[data-item="envio-em-massa"]')!;
    expect(item.getAttribute('href')).toBe('/cliente/envio-em-massa');
    expect(item.closest('[role="group"]')?.textContent).toContain('Dia a dia');
  });

  it('desligada, o servidor não manda o item e o menu não o mostra', async () => {
    const el = await abrir(['inicio', 'conversas', 'esperando', 'relatorios', 'conta']);
    expect(rotulos(el.querySelector('[data-menu="lateral"]')!)).not.toContain('Envio em massa');
    expect(el.querySelector('[data-item="envio-em-massa"]')).toBeNull();
  });
});

describe('CAO5.2 rotas do envio em massa no painel do cliente', () => {
  it('a rota do cliente exige a função atendimento_envio_massa (criar pede editar) e leva o contexto com a base do cliente', () => {
    const cliente = routes.find((r) => r.path === 'cliente')!;
    const envio = cliente.children!.find((r) => r.path === 'envio-em-massa')!;
    expect(envio.data).toEqual({ funcao: 'atendimento_envio_massa' });
    const contexto = envio.providers!.find((p) => (p as { provide?: unknown }).provide === CONTEXTO_DOS_ENVIOS) as { useValue: ContextoDosEnvios };
    expect(contexto.useValue.base).toBe('/cliente/envio-em-massa');
    expect(contexto.useValue.conversas).toBe('/cliente/conversas');
    const novo = envio.children!.find((r) => r.path === 'novo')!;
    expect(novo.data).toEqual({ funcao: 'atendimento_envio_massa', nivel: 'editar' });
    expect(envio.children!.map((r) => r.path)).toEqual(['', 'novo', ':id']);
  });

  it('a ficha da equipe e a Administração têm as rotas novas, só para a equipe', () => {
    const achar = (lista: Route[], caminho: string): Route | undefined =>
      lista.find((r) => r.path === caminho) ?? lista.map((r) => achar(r.children ?? [], caminho)).find((r) => !!r);
    const doEquipe = (caminho: string) => achar(routes, caminho)!;
    for (const caminho of ['equipe/clientes/:id/envio-em-massa', 'equipe/acessos', 'equipe/acessos/:id']) {
      expect((doEquipe(caminho).data as { master?: boolean }).master, caminho).toBe(true);
    }
    expect(doEquipe('equipe/clientes/:id/envio-em-massa').children!.map((r) => r.path)).toEqual(['', 'novo', ':id']);
  });
});
