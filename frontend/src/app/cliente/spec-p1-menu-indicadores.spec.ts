// Spec P1 (CAP3.1): o item "Indicadores" do menu do cliente fica logo abaixo de Início, só quando o servidor o manda (quem tem a função atendimento_indicadores), e leva a /cliente/indicadores.
// Casco real, API simulada, dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { routes } from '../app.routes';
import { estabilizar, texto } from '../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class Vazio {}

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
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting(), { provide: AguardandoService, useClass: AguardandoFalso }],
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

describe('CAP3.1 Indicadores no menu do cliente', () => {
  it('com a função, o item aparece logo abaixo de Início, em "Dia a dia", e leva a /cliente/indicadores', async () => {
    const el = await abrir(['inicio', 'indicadores', 'conversas', 'esperando', 'conta']);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    const itens = rotulos(lateral);
    expect(itens.indexOf('Indicadores')).toBe(itens.indexOf('Início') + 1);
    const item = lateral.querySelector<HTMLAnchorElement>('[data-item="indicadores"]')!;
    expect(item.getAttribute('href')).toBe('/cliente/indicadores');
    expect(item.closest('[role="group"]')?.textContent).toContain('Dia a dia');
  });

  it('sem a função o servidor não manda o item e o menu não o mostra', async () => {
    const el = await abrir(['conversas', 'esperando', 'conta']);
    expect(el.querySelector('[data-item="indicadores"]')).toBeNull();
    expect(rotulos(el)).not.toContain('Indicadores');
  });

  it('a rota continua exigindo a mesma função do item', () => {
    const cliente = routes.find((r) => r.path === 'cliente')!;
    const indicadores = cliente.children!.find((r) => r.path === 'indicadores')!;
    expect(indicadores.data).toEqual({ funcao: 'atendimento_indicadores' });
  });
});
