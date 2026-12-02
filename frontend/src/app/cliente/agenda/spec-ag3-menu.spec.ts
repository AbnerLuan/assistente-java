// Spec AG3, DAG3.2 e CAG3.16 no front: o item Agenda do menu lateral (logo depois de "Esperando você") e do "Mais" do celular só existe com `agenda` no menu;
// quem só tem cliente_config recebe o item de configurar; a rota exige a função agenda e o servidor dá 404 com ela desligada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../../atendimento/aguardando.service';
import { routes } from '../../app.routes';
import { estabilizar, texto } from '../../test/spec40';
import { abrirAgenda } from '../../test/ag3';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../painel-do-cliente.service';
import { ShellDoCliente } from '../shell-do-cliente';

@Component({ selector: 'app-vazio-menu-ag3', template: '' })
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

async function abrirCasco(menu: string[], estreita = false): Promise<HTMLElement> {
  TestBed.resetTestingModule();
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({ matches: estreita, media, addEventListener: () => undefined, removeEventListener: () => undefined }),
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

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('Agenda: menu e rota do calendário (DAG3.2, CAG3.16)', () => {
  it('com `agenda` no menu, o item Agenda fica logo depois de "Esperando você", com o endereço do calendário', async () => {
    const el = await abrirCasco(['inicio', 'conversas', 'esperando', 'agenda', 'configurar', 'conta']);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    const ids = Array.from(lateral.querySelectorAll('[data-item]')).map((i) => i.getAttribute('data-item'));
    expect(ids.indexOf('agenda')).toBe(ids.indexOf('esperando') + 1);
    const item = lateral.querySelector<HTMLAnchorElement>('[data-item="agenda"]')!;
    expect(texto(item)).toContain('Agenda');
    expect(item.getAttribute('href')).toBe('/cliente/agenda');
    expect(item.querySelector('.pi-calendar')).toBeTruthy();
  });

  it('quem só tem o item de configurar vê a Agenda de configurar, e quem tem o calendário não vê dois itens', async () => {
    let el = await abrirCasco(['inicio', 'conversas', 'configurar', 'agenda-configurar', 'conta']);
    expect(el.querySelector('[data-menu="lateral"] [data-item="agenda"]')).toBeNull();
    expect(el.querySelector('[data-menu="lateral"] [data-item="agenda-configurar"]')?.getAttribute('href')).toBe('/cliente/agenda/configurar');
    fixture.destroy();
    el = await abrirCasco(['inicio', 'conversas', 'agenda', 'configurar', 'conta']);
    expect(el.querySelectorAll('[data-menu="lateral"] [data-item^="agenda"]').length).toBe(1);
  });

  it('no celular a barra de baixo continua com 3 itens e o "Mais", e a Agenda fica no "Mais"', async () => {
    const el = await abrirCasco(['inicio', 'conversas', 'esperando', 'agenda', 'conta'], true);
    const barra = el.querySelector('[data-menu="barra"]')!;
    expect(Array.from(barra.querySelectorAll('[data-item]')).map((i) => i.getAttribute('data-item'))).toEqual(['inicio', 'conversas', 'esperando', 'mais']);
    expect(barra.querySelector('[data-item="agenda"]')).toBeNull();
    (barra.querySelector('[data-item="mais"]') as HTMLElement).click();
    await estabilizar(fixture);
    const mais = el.querySelector('[data-mais]')!;
    expect(mais.querySelector('[data-item="agenda"]')?.getAttribute('href')).toBe('/cliente/agenda');
  });

  it('sem `agenda` no menu (função ou chave desligada), o casco não mostra o calendário', async () => {
    const el = await abrirCasco(['inicio', 'conversas', 'esperando', 'conta']);
    expect(el.querySelector('[data-item="agenda"]')).toBeNull();
  });

  it('a rota cliente/agenda exige a função agenda', () => {
    const cliente = routes.find((r) => r.path === 'cliente')!;
    const rota = cliente.children!.find((r) => r.path === 'agenda')!;
    expect(rota.data).toEqual({ funcao: 'agenda' });
    expect(rota.title).toBe('Agenda');
  });

  it('com a chave geral ou a função desligada o servidor responde 404 e a tela diz "Página não encontrada"', async () => {
    const t = await abrirAgenda({ calendario: { status: 404 } });
    expect(t.el.querySelector('[data-nao-encontrada]')).toBeTruthy();
    expect(texto(t.el)).toContain('Página não encontrada');
    expect(t.el.querySelector('[data-marcar]')).toBeNull();
    expect(t.http.match((r) => r.url.includes('/compromissos')).length).toBe(0);
  });

  it('erro de rede (não 404) mostra o erro com "Tentar de novo", não "Página não encontrada"', async () => {
    const t = await abrirAgenda({ calendario: { status: 500, corpo: { detail: 'falhou' } } });
    expect(t.el.querySelector('[data-erro="carga"]')).toBeTruthy();
    expect(t.el.querySelector('[data-nao-encontrada]')).toBeNull();
  });
});
