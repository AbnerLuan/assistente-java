// Spec Z, acessibilidade do casco do cliente: "Pular para o conteúdo" e aria-current="page" no item ativo do menu.
// Componente real, API simulada, dados sintéticos; a largura vem do matchMedia (o jsdom não calcula layout).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { Eu } from '../core/api';
import { EuService } from '../core/eu.service';
import { estabilizar, lerArquivo } from '../test/spec40';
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

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'configurar', 'whatsapp', 'equipe', 'conta'],
  suporte: null,
};

let original: typeof window.matchMedia | undefined;
function simularLargura(pixels: number): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      matches: pixels <= 44.999 * 16,
      media,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }),
  });
}

describe('o casco do cliente (Z): acessibilidade', () => {
  let fixture: ComponentFixture<ShellDoCliente>;

  async function abrir(pixels: number, url: string): Promise<HTMLElement> {
    simularLargura(pixels);
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Vazio }]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AguardandoService, useClass: AguardandoFalso },
      ],
    });
    TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
    TestBed.inject(EuService).eu.set({ tipo: 'usuario', id: 1, login: 'ana@example.com', nome: 'Ana Exemplo', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} } as unknown as Eu);
    const http = TestBed.inject(HttpTestingController);
    await TestBed.inject(Router).navigateByUrl(url);
    fixture = TestBed.createComponent(ShellDoCliente);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    for (const r of http.match(() => true)) r.flush(r.request.url === '/api/numeros' ? [] : { estado: null });
    await estabilizar(fixture);
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(() => (original = window.matchMedia));
  afterEach(() => {
    fixture?.destroy();
    document.body.replaceChildren();
    localStorage.clear();
    Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
  });

  it('CAZ.15: o primeiro item da tabulação é "Pular para o conteúdo", e ele leva o foco ao conteúdo principal', async () => {
    const el = await abrir(1280, '/cliente/conversas');
    const pular = el.querySelector<HTMLAnchorElement>('[data-pular]')!;
    expect(pular.textContent?.trim()).toBe('Pular para o conteúdo');
    // antes do topo e do menu, na ordem do documento
    expect(el.querySelector('a, button')).toBe(pular);
    const principal = el.querySelector<HTMLElement>('main#conteudo-principal')!;
    expect(principal.getAttribute('tabindex')).toBe('-1');
    expect(pular.getAttribute('href')).toBe('#conteudo-principal');
    pular.click();
    expect(document.activeElement).toBe(principal);
  });

  it('CAZ.15: o item ativo do menu lateral leva aria-current="page" e os outros não', async () => {
    const el = await abrir(1280, '/cliente/conversas');
    const ativos = Array.from(el.querySelectorAll('[data-menu="lateral"] a[aria-current="page"]'));
    expect(ativos.map((a) => a.getAttribute('data-item'))).toEqual(['conversas']);
    expect(el.querySelector('[data-menu="lateral"] [data-item="inicio"]')!.hasAttribute('aria-current')).toBe(false);
    expect(el.querySelector('[data-menu="lateral"] .cliente-item--ativo')).toBe(ativos[0]);
  });

  it('CAZ.15: o mesmo na barra de baixo do celular', async () => {
    const el = await abrir(375, '/cliente');
    const ativos = Array.from(el.querySelectorAll('[data-menu="barra"] a[aria-current="page"]'));
    expect(ativos.map((a) => a.getAttribute('data-item'))).toEqual(['inicio']);
  });

  it('CAZ.15: o link some da tela até receber o foco do teclado', async () => {
    const css = await lerArquivo('src/styles/pular-para-o-conteudo.css');
    expect(css).toMatch(/\.otz-pular \{[^}]*transform: translateY\(-200%\)/);
    expect(css).toMatch(/\.otz-pular:focus \{\s*transform: none/);
    expect(await lerArquivo('src/styles.css')).toContain("./styles/pular-para-o-conteudo.css");
  });
});
