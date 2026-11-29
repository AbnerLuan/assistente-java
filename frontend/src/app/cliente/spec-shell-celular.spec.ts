// Spec P, CAP.8, CAP.9 e parte do CAP.6 (painel do cliente, o casco): barra inferior a 360 px e menu lateral a 1024 px, alvos de toque de 44 px no mínimo,
// nenhuma rolagem horizontal, a faixa da cobrança (404, estado nulo e atrasada) e o "Sair" que apaga o token. Casco real, API simulada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { EuService } from '../core/eu.service';
import { estabilizar, lerArquivo, texto, usuario } from '../test/spec40';
import { faixaDaCobranca } from './faixa-de-cobranca.service';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class VazioDoCasco {}

class AguardandoFalso {
  readonly total = signal<number | null>(3);
  readonly temFila = signal(true);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};

let original: typeof window.matchMedia | undefined;

function simularLargura(pixels: number): void {
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: (media: string) => ({
      // "(max-width: 44.999rem)": estreita até 719 px (1 rem = 16 px)
      matches: pixels <= 44.999 * 16,
      media,
      addEventListener: () => undefined,
      removeEventListener: () => undefined,
    }),
  });
}

let http: HttpTestingController;
let fixture: ComponentFixture<ShellDoCliente>;

async function abrir(pixels: number, cobranca: object | 404 = 404): Promise<HTMLElement> {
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
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
  fixture = TestBed.createComponent(ShellDoCliente);
  fixture.detectChanges();
  const req = http.expectOne('/api/conta/cobranca');
  if (cobranca === 404)
    req.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  else req.flush(cobranca);
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: original,
  });
});

describe('CAP.9: o casco do cliente no celular e no computador', () => {
  it('a 360 px: barra inferior com Início, Conversas, Esperando você (com contador) e Mais; sem menu lateral', async () => {
    const el = await abrir(360);
    expect(el.querySelector('[data-menu="lateral"]')).toBeNull();
    const barra = el.querySelector('[data-menu="barra"]')!;
    const itens = Array.from(barra.querySelectorAll('[data-item]')).map((i) => texto(i));
    expect(itens).toEqual(['Início', 'Conversas', 'Esperando você3', 'Mais']);
    expect(texto(barra.querySelector('[data-contador="esperando"]'))).toBe('3');
  });

  it('"Mais" abre Minha conta, Fale com a gente (link do WhatsApp da configuração, em outra aba) e Sair', async () => {
    const el = await abrir(360);
    expect(el.querySelector('[data-mais]')).toBeNull();
    (el.querySelector('[data-item="mais"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const mais = el.querySelector('[data-mais]')!;
    expect(Array.from(mais.querySelectorAll('[data-item]')).map((i) => texto(i))).toEqual([
      'Plano e pagamento',
      'Ajuda',
      'Minha conta',
      'Fale com a gente',
      'Sair',
    ]);
    const suporte = mais.querySelector('[data-item="suporte"]') as HTMLAnchorElement;
    expect(suporte.getAttribute('href')).toBe('https://wa.me/5500000000000?text=Ol%C3%A1');
    expect(suporte.getAttribute('target')).toBe('_blank');
    expect(suporte.getAttribute('rel')).toContain('noopener');
  });

  it('a 1024 px: menu lateral com os mesmos itens e sem a barra de baixo', async () => {
    const el = await abrir(1024);
    expect(el.querySelector('[data-menu="barra"]')).toBeNull();
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    expect(Array.from(lateral.querySelectorAll('[data-item]')).map((i) => texto(i))).toEqual([
      'Início',
      'Conversas',
      'Esperando você3',
      'Plano e pagamento',
      'Minha conta',
      'Ajuda',
      'Fale com a gente',
    ]);
  });

  it('o logo da clínica vem primeiro: o nome no topo; "Deu Retorno" aparece só pequeno no rodapé', async () => {
    const el = await abrir(360);
    expect(texto(el.querySelector('[data-clinica]'))).toBe('Clínica Exemplo');
    expect(texto(el.querySelector('[data-rodape]'))).toBe('Deu Retorno');
    expect(el.querySelector('.cliente-topo')?.textContent).not.toContain('Deu Retorno');
  });

  it('os alvos de toque têm 44 px no mínimo e nada rola na horizontal (pelas regras do design system)', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const tokens = await lerArquivo('src/styles/otz/tokens.css');
    // a altura que o item de menu e o botão do casco usam é a grande do design system: 48 px (3rem)
    expect(tokens).toMatch(/--otz-p-size-48:\s*48px/);
    expect(tokens).toMatch(/--otz-control-height-lg:\s*var\(--otz-p-size-48\)/);
    expect(css).toMatch(/\.cliente-item\s*{[^}]*min-height:\s*var\(--otz-control-height-lg\)/);
    expect(css).toMatch(/\.cliente-item\s*{[^}]*min-width:\s*var\(--otz-control-height-lg\)/);
    expect(css).toMatch(/\.cliente-conteudo\s*{[^}]*overflow-x:\s*hidden/);
    const telas = await lerArquivo('src/app/cliente/cliente.css');
    expect(telas).toMatch(/\.cliente-alvo\s*{[^}]*min-height:\s*var\(--otz-control-height-lg\)/);
    // nada de largura fixa em pixel nem de rolagem horizontal declarada
    for (const arquivo of [css, telas]) {
      expect(arquivo).not.toMatch(/overflow-x:\s*(auto|scroll)/);
      expect(arquivo).not.toMatch(/width:\s*\d+px/);
    }
  });
});

describe('CAP.8: a faixa da cobrança no casco do cliente', () => {
  it('sem a rota (404): nenhuma faixa e nenhum erro na tela', async () => {
    const el = await abrir(360, 404);
    expect(el.querySelector('[data-faixa="cobranca"]')).toBeNull();
    expect(el.querySelector('[role="alert"]')).toBeNull();
  });

  it('com {"estado": null}: nenhuma faixa', async () => {
    const el = await abrir(360, { estado: null });
    expect(el.querySelector('[data-faixa="cobranca"]')).toBeNull();
  });

  it('assinatura atrasada: a faixa aparece com o link de pagamento', async () => {
    const el = await abrir(360, {
      estado: 'atrasada',
      dias_de_atraso: 2,
      suspensao_em: '2026-10-20T00:00:00',
      link_pagamento: 'https://pagar.example.com/fatura',
    });
    const faixa = el.querySelector('[data-faixa="cobranca"]')!;
    expect(texto(faixa)).toContain('Pagamento em atraso: a IA pausa em 20/10.');
    const pagar = faixa.querySelector('a') as HTMLAnchorElement;
    expect(pagar.getAttribute('href')).toBe('https://pagar.example.com/fatura');
    expect(pagar.getAttribute('rel')).toContain('noopener');
  });

  it('as faixas por estado, sem link que não é https e sem faixa no teste fora dos 3 últimos dias', () => {
    const agora = new Date(2026, 9, 15, 10, 0, 0);
    expect(
      faixaDaCobranca({ estado: 'suspensa', link_pagamento: 'http://inseguro.example.com' }, agora),
    ).toEqual({
      tom: 'erro',
      texto: 'IA pausada; as mensagens continuam guardadas. Pague para reativar.',
      pagar: null,
    });
    expect(faixaDaCobranca({ estado: 'cancelada' }, agora)?.texto).toBe(
      'Assinatura cancelada. Fale com a gente.',
    );
    expect(faixaDaCobranca({ estado: 'teste', teste_ate: '2026-10-30' }, agora)).toBeNull();
    expect(faixaDaCobranca({ estado: 'teste', teste_ate: '2026-10-17' }, agora)?.texto).toBe(
      'Seu teste vai até 17/10.',
    );
    expect(faixaDaCobranca({ estado: 'ativa' }, agora)).toBeNull();
    expect(faixaDaCobranca(null, agora)).toBeNull();
  });
});

describe('CAP.6: Sair apaga o token', () => {
  it('"Sair" do menu apaga a sessão guardada no navegador', async () => {
    const el = await abrir(1024);
    expect(localStorage.getItem('assistente.token')).toBe('tok');
    // Q4, N14: na tela larga o "Sair" mora no menu do nome
    TestBed.inject(EuService).eu.set(usuario({}, 'ATENDIMENTO'));
    await estabilizar(fixture);
    (el.querySelector('[data-pessoa]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-pessoa-item="sair"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(localStorage.getItem('assistente.expira_em')).toBeNull();
  });
});
