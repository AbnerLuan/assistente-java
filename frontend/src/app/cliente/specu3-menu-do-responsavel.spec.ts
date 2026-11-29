// Spec U3, CAU3.3: o responsável de um cliente recém-aprovado (grade padrão de PropriedadesDaConta; o menu que o servidor monta para ela está em
// MenuDoResponsavelTest, no Java) vê no menu tudo o que pode usar: no computador (1024 px ou mais) nada fica atrás do "Mais"; no celular, o "Mais"
// guarda o resto. Casco real, API simulada, dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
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

// O que o servidor devolve para a grade padrão do responsável, com a chave dos relatórios ligada
const MENU_DO_RESPONSAVEL = ['inicio', 'conversas', 'esperando', 'configurar', 'whatsapp', 'relatorios', 'equipe', 'conta'];

function painel(menu: string[]): PainelDoCliente {
  return {
    ...PAINEL_DE_OPERACAO,
    modo: 'cliente',
    cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
    responsavel: true,
    menu,
  };
}

// O que a tela mostra, na ordem, para o menu acima
const TUDO = ['Início', 'Conversas', 'Esperando você', 'Configurar a IA', 'Meu WhatsApp', 'Relatórios', 'Equipe', 'Plano e pagamento', 'Ajuda', 'Minha conta'];

let original: typeof window.matchMedia | undefined;
let fixture: ComponentFixture<ShellDoCliente>;

function simularLargura(pixels: number): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      // "(max-width: 63.999rem)": estreita até 1023 px (1 rem = 16 px)
      matches: pixels <= 63.999 * 16,
      media,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }),
  });
}

async function abrir(pixels: number, menu = MENU_DO_RESPONSAVEL): Promise<HTMLElement> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  simularLargura(pixels);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoCasco }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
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

describe('CAU3.3 menu do responsável de um cliente recém-aprovado', () => {
  for (const largura of [1024, 1366, 1920]) {
    it(`a ${largura} px (computador): todos os itens no menu lateral e nenhum atrás do "Mais"`, async () => {
      const el = await abrir(largura);
      expect(el.querySelector('[data-item="mais"]')).toBeNull();
      expect(el.querySelector('[data-mais]')).toBeNull();
      expect(el.querySelector('[data-menu="barra"]')).toBeNull();
      const lateral = rotulos(el.querySelector('[data-menu="lateral"]')!);
      for (const rotulo of TUDO) expect(lateral, rotulo).toContain(rotulo);
      expect(lateral.filter((r) => r === 'Relatórios')).toHaveLength(1);
    });
  }

  it('a 360 px (celular): a barra tem o essencial e o "Mais" guarda o resto, sem faltar nenhum item', async () => {
    const el = await abrir(360);
    const barra = rotulos(el.querySelector('[data-menu="barra"]')!);
    expect(barra).toEqual(['Início', 'Conversas', 'Esperando', 'Mais']);
    (el.querySelector('[data-item="mais"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const mais = rotulos(el.querySelector('[data-mais]')!);
    // Q3, M3: na barra o rótulo é curto ("Esperando"); o item é o mesmo
    const visiveis = [...barra.filter((r) => r !== 'Mais').map((r) => (r === 'Esperando' ? 'Esperando você' : r)), ...mais];
    for (const rotulo of TUDO) expect(visiveis, rotulo).toContain(rotulo);
  });

  it('sem a chave dos relatórios o servidor não manda "relatorios" e o item não aparece (nem link que daria 404)', async () => {
    const el = await abrir(1366, MENU_DO_RESPONSAVEL.filter((i) => i !== 'relatorios'));
    expect(rotulos(el.querySelector('[data-menu="lateral"]')!)).not.toContain('Relatórios');
  });

  it('o menu só tem o que o servidor mandou: sem função de configurar, não há "Configurar a IA"', async () => {
    const el = await abrir(1366, ['inicio', 'conversas', 'conta']);
    const lateral = rotulos(el.querySelector('[data-menu="lateral"]')!);
    expect(lateral).not.toContain('Configurar a IA');
    expect(lateral).not.toContain('Equipe');
    expect(lateral).toContain('Plano e pagamento');
    expect(lateral).toContain('Ajuda');
  });
});
