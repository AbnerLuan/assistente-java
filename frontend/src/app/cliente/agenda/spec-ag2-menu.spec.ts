// Spec AG2, CAG2.3 e CAG2.4 no front: o item Agenda só existe com `agenda-configurar` no menu; a rota exige cliente_config; sem a função a página diz "Página não encontrada".
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../../atendimento/aguardando.service';
import { routes } from '../../app.routes';
import { abrir } from '../../test/ag2';
import { estabilizar, texto } from '../../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../painel-do-cliente.service';
import { ShellDoCliente } from '../shell-do-cliente';

@Component({ selector: 'app-vazio-menu-ag2', template: '' })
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

async function abrirCasco(menu: string[]): Promise<HTMLElement> {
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

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('Agenda: menu e rota (CAG2.3, CAG2.4)', () => {
  it('com agenda-configurar no menu, o item Agenda aparece em "Ajustes", com o ícone e o endereço certos', async () => {
    const el = await abrirCasco(['inicio', 'conversas', 'configurar', 'agenda-configurar', 'conta']);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    const item = lateral.querySelector<HTMLAnchorElement>('[data-item="agenda-configurar"]')!;
    expect(texto(item)).toContain('Agenda');
    expect(item.getAttribute('href')).toBe('/cliente/agenda/configurar');
    expect(item.querySelector('.pi-calendar')).toBeTruthy();
    expect(item.closest('[role="group"]')?.textContent).toContain('Ajustes');
  });

  it('sem o item no menu (função ou chave desligada, ou Recepção), o casco não mostra nada de Agenda', async () => {
    const el = await abrirCasco(['inicio', 'conversas', 'configurar', 'conta']);
    expect(el.querySelector('[data-item="agenda-configurar"]')).toBeNull();
    expect(texto(el.querySelector('[data-menu="lateral"]'))).not.toContain('Agenda');
  });

  it('a rota cliente/agenda/configurar exige cliente_config e pergunta antes de descartar', () => {
    const cliente = routes.find((r) => r.path === 'cliente')!;
    const rota = cliente.children!.find((r) => r.path === 'agenda/configurar')!;
    expect(rota.data).toEqual({ funcao: 'cliente_config' });
    expect(rota.title).toBe('Agenda');
    expect(rota.canDeactivate?.length).toBe(1);
  });

  it('com a função desligada o servidor responde 404 e a tela mostra "Página não encontrada"', async () => {
    const t = await abrir({ status: 404 });
    expect(t.el.querySelector('[data-nao-encontrada]')).toBeTruthy();
    expect(texto(t.el)).toContain('Página não encontrada');
    expect(t.el.querySelector('form')).toBeNull();
  });

  it('erro de rede (não 404) mostra o erro com "Tentar de novo", não "Página não encontrada"', async () => {
    const t = await abrir({ status: 500, corpo: { detail: 'falhou' } });
    expect(t.el.querySelector('[data-erro="carga"]')).toBeTruthy();
    expect(t.el.querySelector('[data-nao-encontrada]')).toBeNull();
  });
});
