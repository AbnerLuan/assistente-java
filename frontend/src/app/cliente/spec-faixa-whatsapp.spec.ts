// Spec P, P2, CAP.15 e D8 no front: a faixa "Seu WhatsApp está desconectado" do casco do cliente, com o botão de reconectar. O casco relê os números a cada 15 s (só para quem tem
// Meu WhatsApp no menu); a faixa some quando volta a conectar. Também: Configurar a IA e Meu WhatsApp no menu lateral e no "Mais". Casco real, API simulada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { Numero } from '../core/api';
import { estabilizar, texto } from '../test/spec40';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { INTERVALO_DO_WHATSAPP_MS, ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class VazioDaFaixa {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const NUMERO: Numero = {
  id: 7,
  instancia: 'atend-c2-1',
  apelido: 'WhatsApp da clínica',
  telefone: '5500000000007',
  status: 'conectado',
  status_em: '2026-10-15T10:00:00',
  principal: false,
  ativo: true,
  destino_padrao: null,
  conversas: 0,
};

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'configurar', 'whatsapp', 'conta'],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};

let original: typeof window.matchMedia | undefined;
let http: HttpTestingController;
let fixture: ComponentFixture<ShellDoCliente>;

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

async function abrir(
  numeros: Numero[] | 'falha',
  painel: PainelDoCliente = PAINEL,
  pixels = 1024,
  cobranca: object | 404 = 404,
): Promise<HTMLElement> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  simularLargura(pixels);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDaFaixa }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  fixture = TestBed.createComponent(ShellDoCliente);
  fixture.detectChanges();
  const req = http.expectOne('/api/conta/cobranca');
  if (cobranca === 404) req.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  else req.flush(cobranca);
  await estabilizar(fixture);
  if (painel.menu.includes('whatsapp')) {
    const pedido = http.expectOne('/api/numeros');
    if (numeros === 'falha') pedido.flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    else pedido.flush(numeros);
    await estabilizar(fixture);
  }
  return fixture.nativeElement as HTMLElement;
}

async function proximaLeitura(resposta: Numero[] | 'falha'): Promise<void> {
  await vi.advanceTimersByTimeAsync(INTERVALO_DO_WHATSAPP_MS);
  const pedido = http.expectOne('/api/numeros');
  if (resposta === 'falha') pedido.flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
  else pedido.flush(resposta);
  await estabilizar(fixture);
}

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  vi.useRealTimers();
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('CAP.15: a faixa "Seu WhatsApp está desconectado"', () => {
  it('número ativo desconectado: aparece a faixa com o aviso e o botão de reconectar para Meu WhatsApp', async () => {
    const el = await abrir([{ ...NUMERO, status: 'desconectado' }]);
    const faixa = el.querySelector('[data-faixa="whatsapp"]') as HTMLElement;
    expect(faixa).not.toBeNull();
    expect(texto(faixa)).toContain('Seu WhatsApp está desconectado');
    expect(faixa.getAttribute('role')).toBe('alert');
    const botao = faixa.querySelector('[data-reconectar]') as HTMLAnchorElement;
    expect(texto(botao)).toBe('Reconectar');
    expect(botao.getAttribute('href')).toBe('/cliente/whatsapp');
  });

  it('conectado, conectando e sem verificação: nada de faixa (só o desconectado alarma)', async () => {
    for (const status of ['conectado', 'conectando', 'desconhecido'] as const) {
      TestBed.resetTestingModule();
      const el = await abrir([{ ...NUMERO, status }]);
      expect(el.querySelector('[data-faixa="whatsapp"]'), status).toBeNull();
      fixture.destroy();
    }
  });

  it('número desligado pela equipe (inativo) ou sem número nenhum: sem faixa', async () => {
    const inativo = await abrir([{ ...NUMERO, status: 'desconectado', ativo: false }]);
    expect(inativo.querySelector('[data-faixa="whatsapp"]')).toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();
    const vazio = await abrir([]);
    expect(vazio.querySelector('[data-faixa="whatsapp"]')).toBeNull();
  });

  it('com dois números, basta um ativo desconectado', async () => {
    const el = await abrir([NUMERO, { ...NUMERO, id: 8, instancia: 'atend-c2-2', status: 'desconectado' }]);
    expect(el.querySelector('[data-faixa="whatsapp"]')).not.toBeNull();
  });

  it('relê a cada 15 s: a faixa some quando volta a conectar e volta se cair de novo', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const el = await abrir([{ ...NUMERO, status: 'desconectado' }]);
    expect(el.querySelector('[data-faixa="whatsapp"]')).not.toBeNull();
    await proximaLeitura([{ ...NUMERO, status: 'conectado' }]);
    expect(el.querySelector('[data-faixa="whatsapp"]')).toBeNull();
    await proximaLeitura([{ ...NUMERO, status: 'desconectado' }]);
    expect(el.querySelector('[data-faixa="whatsapp"]')).not.toBeNull();
  });

  it('uma leitura que falha não apaga nem inventa a faixa: fica o último estado conhecido', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const el = await abrir([{ ...NUMERO, status: 'desconectado' }]);
    await proximaLeitura('falha');
    expect(el.querySelector('[data-faixa="whatsapp"]')).not.toBeNull();
    await proximaLeitura([{ ...NUMERO, status: 'conectado' }]);
    expect(el.querySelector('[data-faixa="whatsapp"]')).toBeNull();
    await proximaLeitura('falha');
    expect(el.querySelector('[data-faixa="whatsapp"]')).toBeNull();
  });

  it('a primeira leitura falhando não mostra faixa nenhuma', async () => {
    const el = await abrir('falha');
    expect(el.querySelector('[data-faixa="whatsapp"]')).toBeNull();
  });

  it('a faixa do WhatsApp vem na frente da faixa da cobrança (uma faixa só)', async () => {
    const el = await abrir([{ ...NUMERO, status: 'desconectado' }], PAINEL, 1024, {
      estado: 'atrasada',
      link: 'https://pagamento.example.com/x',
      vencimento: '2026-10-10',
      dias_de_atraso: 5,
    });
    expect(el.querySelectorAll('[data-faixa]')).toHaveLength(1);
    expect(el.querySelector('[data-faixa="whatsapp"]')).not.toBeNull();
  });

  it('sem Meu WhatsApp no menu (função numeros ausente) o casco não lê os números e não mostra faixa', async () => {
    const el = await abrir([], { ...PAINEL, menu: ['inicio', 'conversas', 'conta'] });
    http.expectNone('/api/numeros');
    expect(el.querySelector('[data-faixa="whatsapp"]')).toBeNull();
  });

  it('quem não tem Meu WhatsApp não vê o botão de reconectar mesmo com a faixa vinda de outra fonte', async () => {
    // a faixa só existe se o casco leu os números, e ele só os lê com o item no menu: sem o item nada aparece
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    const el = await abrir([], { ...PAINEL, menu: ['inicio', 'conta'] });
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_WHATSAPP_MS * 3);
    http.expectNone('/api/numeros');
    expect(el.querySelector('[data-faixa="whatsapp"]')).toBeNull();
  });

  it('o casco destruído para de ler os números', async () => {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    await abrir([NUMERO]);
    fixture.destroy();
    await vi.advanceTimersByTimeAsync(INTERVALO_DO_WHATSAPP_MS * 2);
    http.expectNone('/api/numeros');
  });
});

describe('P2: Configurar a IA e Meu WhatsApp no menu', () => {
  it('a 1024 px o menu lateral traz as duas telas novas, com os destinos certos', async () => {
    const el = await abrir([NUMERO], PAINEL, 1024);
    const lateral = el.querySelector('[data-menu="lateral"]')!;
    const itens = Array.from(lateral.querySelectorAll('[data-item]')).map((i) => i.getAttribute('data-item'));
    expect(itens).toEqual(expect.arrayContaining(['configurar', 'whatsapp', 'conta']));
    expect(lateral.querySelector('[data-item="configurar"]')?.getAttribute('href')).toBe('/cliente/configurar');
    expect(lateral.querySelector('[data-item="whatsapp"]')?.getAttribute('href')).toBe('/cliente/whatsapp');
    expect(texto(lateral.querySelector('[data-item="configurar"]'))).toBe('Configurar a IA');
    expect(texto(lateral.querySelector('[data-item="whatsapp"]'))).toBe('Meu WhatsApp');
  });

  it('a 360 px as duas entram no "Mais", não na barra de baixo (que fica com quatro itens)', async () => {
    const el = await abrir([NUMERO], PAINEL, 360);
    const barra = el.querySelector('[data-menu="barra"]')!;
    expect(barra.querySelector('[data-item="configurar"]')).toBeNull();
    expect(barra.querySelectorAll('[data-item]')).toHaveLength(4);
    (el.querySelector('[data-item="mais"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const mais = el.querySelector('[data-mais]')!;
    expect(Array.from(mais.querySelectorAll('[data-item]')).map((i) => i.getAttribute('data-item'))).toEqual([
      'configurar',
      'whatsapp',
      'plano',
      'conta',
      'ajuda',
      'suporte',
      'sair',
    ]);
  });

  it('só aparece o que o servidor mandou no menu: sem "configurar", nada de Configurar a IA', async () => {
    const el = await abrir([NUMERO], { ...PAINEL, menu: ['inicio', 'whatsapp', 'conta'] }, 1024);
    expect(el.querySelector('[data-item="configurar"]')).toBeNull();
    expect(el.querySelector('[data-item="whatsapp"]')).not.toBeNull();
  });

  it('item de menu desconhecido que o servidor mande é ignorado sem erro', async () => {
    const el = await abrir([NUMERO], { ...PAINEL, menu: ['inicio', 'whatsapp', 'conta', 'coisa_nova', '<img src=x>'] }, 1024);
    expect(el.querySelector('img')).toBeNull();
    expect(el.querySelector('[data-item="coisa_nova"]')).toBeNull();
  });
});
