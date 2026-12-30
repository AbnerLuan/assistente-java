// Spec P, P3 no front: Plano e pagamento (CAP.17 e CAP.19, D9 e D11), Ajuda (CAP.20, D13) e logo e nome (D15, CAP.18): o topo com o logo, o cartão do responsável em Minha conta e o menu.
// Componentes reais, API simulada, dados sintéticos (example.com).
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { estabilizar, texto } from '../test/spec40';
import { AjudaPage } from './ajuda.page';
import { topicosValidos, URL_DA_AJUDA } from './ajuda.service';
import { IdentidadeDoClienteCard, erroDoLogo } from './identidade-do-cliente';
import { IdentidadeService } from './identidade.service';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { PlanoPage } from './plano.page';
import { ShellDoCliente } from './shell-do-cliente';
import { faixaDoUso, mesPorExtenso } from './uso.service';

@Component({ template: '' })
class VazioDoPlano {}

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
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};
const DE_OUTRO_USUARIO: PainelDoCliente = { ...PAINEL, responsavel: false };

const USO = { mes: '2026-10', respostas_da_ia: 120, franquia: 3000, situacao: 'normal' };

let http: HttpTestingController;
let originalMatchMedia: typeof window.matchMedia | undefined;
let criarUrl: typeof URL.createObjectURL | undefined;
let revogarUrl: typeof URL.revokeObjectURL | undefined;

function preparar(painel: PainelDoCliente = PAINEL, extras: object[] = []): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoPlano }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
      ...extras,
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

function ajuda(): void {
  http.expectOne(URL_DA_AJUDA);
}

beforeEach(() => {
  originalMatchMedia = window.matchMedia;
  criarUrl = URL.createObjectURL;
  revogarUrl = URL.revokeObjectURL;
  URL.createObjectURL = vi.fn(() => 'blob:exemplo-1');
  URL.revokeObjectURL = vi.fn();
});
afterEach(() => {
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', {
    configurable: true,
    writable: true,
    value: originalMatchMedia,
  });
  URL.createObjectURL = criarUrl as typeof URL.createObjectURL;
  URL.revokeObjectURL = revogarUrl as typeof URL.revokeObjectURL;
});

async function abrirPlano(
  painel: PainelDoCliente,
  uso: object | 'falha',
  cobranca: object | 404 = 404,
): Promise<{ el: HTMLElement; fixture: ComponentFixture<PlanoPage> }> {
  preparar(painel);
  const fixture = TestBed.createComponent(PlanoPage);
  fixture.detectChanges();
  const pedidoUso = http.expectOne('/api/cliente/uso');
  if (uso === 'falha')
    pedidoUso.flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
  else pedidoUso.flush(uso);
  const pedidoCobranca = http.expectOne('/api/conta/cobranca');
  if (cobranca === 404)
    pedidoCobranca.flush({ detail: 'Not Found' }, { status: 404, statusText: 'Not Found' });
  else pedidoCobranca.flush(cobranca);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

describe('CAP.17 e CAP.19: Plano e pagamento', () => {
  it('mostra as respostas do mês contra a franquia, sem dólar e sem o valor do limite', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, USO);
    expect(texto(el.querySelector('[data-respostas]'))).toBe('120');
    expect(texto(el.querySelector('[data-mes]'))).toContain('outubro');
    expect(texto(el.querySelector('[data-franquia]'))).toContain('3.000');
    expect((el.querySelector('[data-barra]') as HTMLProgressElement).value).toBe(120);
    expect(el.querySelector('[data-situacao]')).toBeNull();
    expect(texto(el)).not.toMatch(/US\$|\$|dólar|dolar|token/i);
    fixture.destroy();
  });

  it('sem franquia não mostra "de N incluídas" nem a barra', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, { ...USO, franquia: null });
    expect(el.querySelector('[data-franquia]')).toBeNull();
    expect(el.querySelector('[data-barra]')).toBeNull();
    fixture.destroy();
  });

  it('uso acima da franquia: a barra para no fim e o número real aparece', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, { ...USO, respostas_da_ia: 3500 });
    expect(texto(el.querySelector('[data-respostas]'))).toBe('3.500');
    expect((el.querySelector('[data-barra]') as HTMLProgressElement).value).toBe(3000);
    fixture.destroy();
  });

  it('situação "alto" e "no_limite" têm o texto da D9', async () => {
    const alto = await abrirPlano(PAINEL, { ...USO, situacao: 'alto' });
    expect(texto(alto.el.querySelector('[data-situacao="alto"]'))).toBe(
      'Seu uso está alto este mês.',
    );
    alto.fixture.destroy();
    TestBed.resetTestingModule();
    const limite = await abrirPlano(PAINEL, { ...USO, situacao: 'no_limite' });
    expect(texto(limite.el.querySelector('[data-situacao="no_limite"]'))).toContain(
      'A IA atingiu o limite do plano neste mês e está passando as conversas para a sua equipe. Fale com a gente',
    );
    limite.fixture.destroy();
  });

  it('erro ou resposta estranha no uso: aviso discreto, a tela não quebra', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, 'falha');
    expect(el.querySelector('[data-uso-indisponivel]')).not.toBeNull();
    fixture.destroy();
    TestBed.resetTestingModule();
    const estranho = await abrirPlano(PAINEL, { respostas_da_ia: 'muitas', situacao: 'caos' });
    expect(estranho.el.querySelector('[data-uso-indisponivel]')).not.toBeNull();
    estranho.fixture.destroy();
  });

  it('CAW1.9: sem cobrança ligada, o cartão "Minha assinatura" não aparece e não há "Em breve"', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, USO, 404);
    expect(el.querySelector('[data-assinatura]')).toBeNull();
    expect(texto(el)).not.toMatch(/em breve/i);
    fixture.destroy();
  });

  it('CAU5.21.1: com a cobrança ligada e a conta sem assinatura, o responsável lê "Seu plano ainda não foi ativado. Fale com a gente."', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, USO, { estado: null });
    expect(texto(el.querySelector('[data-sem-assinatura]'))).toContain('Seu plano ainda não foi ativado. Fale com a gente.');
    expect(el.querySelector('[data-sem-assinatura-fale]')?.getAttribute('href')).toBe('https://wa.me/5500000000000?text=Ol%C3%A1');
    expect(el.querySelector('[data-dados-da-assinatura]')).toBeNull();
    fixture.destroy();
  });

  it('CAU5.21.1: quem não é responsável não vê o aviso de plano não ativado', async () => {
    const { el, fixture } = await abrirPlano({ ...PAINEL, responsavel: false }, USO, { estado: null });
    expect(el.querySelector('[data-sem-assinatura]')).toBeNull();
    fixture.destroy();
  });

  it('com a cobrança da A1 em atraso, o responsável vê a situação e o botão Pagar com o link do Asaas', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, USO, {
      estado: 'atrasada',
      suspensao_em: '2026-10-20',
      link_pagamento: 'https://exemplo.invalid/fatura/1',
    });
    expect(texto(el.querySelector('[data-situacao-da-assinatura]'))).toContain(
      'Pagamento em atraso',
    );
    const pagar = el.querySelector('[data-pagar]') as HTMLAnchorElement;
    expect(pagar.getAttribute('href')).toBe('https://exemplo.invalid/fatura/1');
    expect(pagar.getAttribute('rel')).toContain('noopener');
    fixture.destroy();
  });

  it('com a assinatura (spec A, D19), o responsável vê plano, valor, próximo vencimento, aviso de reajuste e as faturas', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, USO, {
      estado: 'ativa',
      plano: 'Essencial',
      valor_centavos: 29700,
      proximo_vencimento: '2026-12-20',
      reajuste_em: '2027-01-20',
      reajuste_valor_centavos: 35000,
      condicao_ate: '2026-12-31',
      historico: [
        { vencimento: '2026-11-20', valor_centavos: 29700, forma: 'cartao', estado: 'pago', pago_em: '2026-11-20', link_fatura: 'https://exemplo.invalid/f/1' },
        { vencimento: '2026-12-20', valor_centavos: 29700, forma: 'cartao', estado: 'pendente', pago_em: null, link_fatura: 'https://exemplo.invalid/f/2' },
      ],
    });
    expect(texto(el.querySelector('[data-plano]'))).toBe('Essencial');
    expect(texto(el.querySelector('[data-valor]'))).toContain('297,00');
    expect(texto(el.querySelector('[data-vencimento]'))).toBe('20/12/2026');
    expect(texto(el.querySelector('[data-reajuste]'))).toContain('350,00');
    expect(texto(el.querySelector('[data-condicao]'))).toContain('31/12/2026');
    expect(el.querySelectorAll('[data-historico] li').length).toBe(2);
    expect(el.querySelectorAll('[data-historico] a').length).toBe(1);
    expect(el.querySelector('[data-em-breve]')).toBeNull();
    fixture.destroy();
  });

  it('outro usuário da clínica vê o uso e não vê a assinatura nem o Pagar', async () => {
    const { el, fixture } = await abrirPlano(DE_OUTRO_USUARIO, USO, {
      estado: 'atrasada',
      link_pagamento: 'https://exemplo.invalid/fatura/1',
    });
    expect(el.querySelector('[data-uso]')).not.toBeNull();
    expect(el.querySelector('[data-assinatura]')).toBeNull();
    expect(el.querySelector('[data-pagar]')).toBeNull();
    fixture.destroy();
  });

  it('não há botão de cancelar nem de trocar cartão: só "fale com a gente" com o contato do suporte', async () => {
    const { el, fixture } = await abrirPlano(PAINEL, USO);
    expect(texto(el)).toContain('Precisa mudar algo no plano?');
    expect(texto(el)).toContain('Para cancelar, mudar de plano ou trocar a forma de pagamento, fale com a gente');
    const botoes = Array.from(el.querySelectorAll('button, a.otz-botao')).map((b) =>
      texto(b).toLowerCase(),
    );
    expect(botoes.some((t) => /cancelar|trocar (o )?cart|mudar a forma/.test(t))).toBe(false);
    const suporte = el.querySelector('[data-fale-com-a-gente] a') as HTMLAnchorElement;
    // W3: é um link, não um botão coral
    expect(suporte.classList.contains('otz-botao')).toBe(false);
    expect(suporte.getAttribute('href')).toBe(PAINEL.suporte?.link);
    expect(suporte.getAttribute('rel')).toContain('noopener');
    fixture.destroy();
  });

  it('funções puras: faixa do uso, mês por extenso', () => {
    expect(faixaDoUso(null)).toBeNull();
    expect(faixaDoUso({ ...USO, situacao: 'normal' } as never)).toBeNull();
    expect(faixaDoUso({ ...USO, situacao: 'alto' } as never)?.tom).toBe('alerta');
    expect(faixaDoUso({ ...USO, situacao: 'no_limite' } as never)?.tom).toBe('erro');
    expect(mesPorExtenso('2026-03')).toBe('março de 2026');
    expect(mesPorExtenso('2026-13')).toBe('2026-13');
    expect(mesPorExtenso('lixo')).toBe('lixo');
  });
});

describe('CAP.20: Ajuda', () => {
  const CONTEUDO = {
    topicos: [
      { id: 'a', titulo: 'Conectar', texto: 'Texto A', video: 'https://example.com/v/a' },
      { id: 'b', titulo: 'Configurar', texto: 'Texto B', video: null },
    ],
  };

  async function abrirAjuda(corpo: object | 404, painel = PAINEL) {
    preparar(painel);
    const fixture = TestBed.createComponent(AjudaPage);
    fixture.detectChanges();
    const pedido = http.expectOne(URL_DA_AJUDA);
    if (corpo === 404) pedido.flush('x', { status: 404, statusText: 'Not Found' });
    else pedido.flush(corpo);
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('cada tópico aparece, com o vídeo abrindo em nova aba (noopener) e sem iframe', async () => {
    const { el, fixture } = await abrirAjuda(CONTEUDO);
    const topicos = Array.from(el.querySelectorAll('[data-topico]'));
    expect(topicos.map((t) => texto(t.querySelector('h2')))).toEqual(['Conectar', 'Configurar']);
    const video = topicos[0].querySelector('[data-video]') as HTMLAnchorElement;
    expect(video.getAttribute('href')).toBe('https://example.com/v/a');
    expect(video.getAttribute('target')).toBe('_blank');
    expect(video.getAttribute('rel')).toContain('noopener');
    expect(topicos[1].querySelector('[data-video]')).toBeNull();
    expect(el.querySelector('iframe, embed, object, video')).toBeNull();
    fixture.destroy();
  });

  it('o arquivo é conteúdo editável: só https vira link e o que não tem a forma esperada é ignorado', () => {
    const lista = topicosValidos({
      topicos: [
        { titulo: 'A', texto: 't', video: 'javascript:alert(1)' },
        { titulo: 'B', texto: 't', video: 'http://example.com/v' },
        { titulo: 'C', texto: 't', video: 'https://example.com/v' },
        { titulo: '', texto: 't' },
        { texto: 'sem título' },
        null,
        'x',
        { titulo: 'D', texto: 1 },
      ],
    });
    expect(lista.map((t) => [t.titulo, t.video])).toEqual([
      ['A', null],
      ['B', null],
      ['C', 'https://example.com/v'],
    ]);
    expect(new Set(lista.map((t) => t.id)).size).toBe(3);
    expect(topicosValidos(null)).toEqual([]);
    expect(topicosValidos({ topicos: 'x' })).toEqual([]);
    expect(topicosValidos([])).toEqual([]);
  });

  it('CAAJ.3: o arquivo publicado tem os quatro vídeos, sem texto de exemplo', async () => {
    const fs = (await import(/* @vite-ignore */ 'node:' + 'fs')) as {
      readFileSync(p: string, e: string): string;
    };
    const publicado = JSON.parse(fs.readFileSync('public/ajuda/cliente.json', 'utf8'));
    const lista = topicosValidos(publicado);
    expect(lista.map((t) => t.titulo)).toEqual([
      'Conectar o WhatsApp da clínica',
      'Configurar a IA',
      'Assumir uma conversa',
      'Ler o Início, Indicadores e Relatórios',
    ]);
    for (const t of lista)
      expect(t.video).toMatch(/^https:\/\/app\.deuretorno\.com\.br\/admin\/ajuda\/videos\/[a-z0-9-]+\.mp4$/);
    expect(JSON.stringify(publicado)).not.toMatch(/exemplo|example/i);
  });

  it('CAW1.6: arquivo ausente ou quebrado: só o cartão de contato, sem frase de erro', async () => {
    const { el, fixture } = await abrirAjuda(404);
    expect(el.querySelector('[data-sem-ajuda]')).toBeNull();
    expect(texto(el)).not.toContain('não está disponível');
    expect(el.querySelectorAll('[data-topico]').length).toBe(0);
    expect(el.querySelector('[data-suporte] a')?.getAttribute('href')).toBe(PAINEL.suporte?.link);
    fixture.destroy();
  });

  it('o texto do tópico entra como texto, nunca como HTML', async () => {
    const { el, fixture } = await abrirAjuda({
      topicos: [
        {
          id: 'x',
          titulo: '<img src=x onerror=alert(1)>',
          texto: '<script>alert(1)</script>',
          video: null,
        },
      ],
    });
    expect(el.querySelector('img, script')).toBeNull();
    expect(texto(el)).toContain('<script>alert(1)</script>');
    fixture.destroy();
  });
});

describe('D15: o topo do casco leva o logo e o nome', () => {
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

  async function abrirCasco(painel: PainelDoCliente, logo: 'ok' | 'falha' | 'tipo-ruim' = 'ok') {
    preparar(painel);
    simularLargura(1024);
    const fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    await estabilizar(fixture);
    http.expectOne('/api/conta/cobranca').flush({ estado: null });
    http.expectOne('/api/cliente/uso').flush(USO);
    if (painel.cliente?.tem_logo) {
      const pedido = http.expectOne('/api/cliente/identidade/logo');
      expect(pedido.request.responseType).toBe('blob');
      if (logo === 'falha') pedido.flush(new Blob(['x']), { status: 500, statusText: 'Server Error' });
      else pedido.flush(new Blob(['x'], { type: logo === 'ok' ? 'image/png' : 'image/svg+xml' }));
    }
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('com logo: baixa pelo token como arquivo e mostra a imagem ao lado do nome de exibição', async () => {
    const { el, fixture } = await abrirCasco({
      ...PAINEL,
      cliente: { nome: 'Clínica Exemplo', nome_exibicao: 'Aurora Estética', tem_logo: true },
    });
    expect(el.querySelector('[data-logo]')?.getAttribute('src')).toBe('blob:exemplo-1');
    expect(texto(el.querySelector('[data-clinica]'))).toBe('Aurora Estética');
    expect(texto(el.querySelector('[data-rodape]'))).toBe('Deu Retorno');
    fixture.destroy();
  });

  it('sem logo: só o nome, e nenhum pedido do logo', async () => {
    const { el, fixture } = await abrirCasco(PAINEL);
    expect(el.querySelector('[data-logo]')).toBeNull();
    expect(texto(el.querySelector('[data-clinica]'))).toBe('Clínica Exemplo');
    http.expectNone('/api/cliente/identidade/logo');
    fixture.destroy();
  });

  it('o logo que falha ou vem de tipo que não é imagem aceita não aparece (nunca um SVG)', async () => {
    const comLogo = {
      ...PAINEL,
      cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: true },
    };
    const falha = await abrirCasco(comLogo, 'falha');
    expect(falha.el.querySelector('[data-logo]')).toBeNull();
    falha.fixture.destroy();
    TestBed.resetTestingModule();
    const ruim = await abrirCasco(comLogo, 'tipo-ruim');
    expect(ruim.el.querySelector('[data-logo]')).toBeNull();
    ruim.fixture.destroy();
  });

  it('Plano e pagamento e Ajuda estão no menu lateral para qualquer usuário, sem depender de função', async () => {
    const { el, fixture } = await abrirCasco({ ...DE_OUTRO_USUARIO, menu: ['conta'] });
    expect(
      el.querySelector('[data-menu="lateral"] [data-item="plano"]')?.getAttribute('href'),
    ).toBe('/cliente/plano');
    expect(
      el.querySelector('[data-menu="lateral"] [data-item="ajuda"]')?.getAttribute('href'),
    ).toBe('/cliente/ajuda');
    fixture.destroy();
  });

  it('a faixa do uso aparece (uma só) quando o uso está alto e leva ao Plano', async () => {
    preparar();
    simularLargura(1024);
    const fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    await estabilizar(fixture);
    http.expectOne('/api/conta/cobranca').flush({ estado: null });
    http.expectOne('/api/cliente/uso').flush({ ...USO, situacao: 'alto' });
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-faixa="uso"]'))).toContain('Seu uso está alto este mês');
    expect(el.querySelector('[data-ver-uso]')?.getAttribute('href')).toBe('/cliente/plano');
    expect(el.querySelectorAll('[data-faixa]')).toHaveLength(1);
    fixture.destroy();
  });

  it('com a cobrança em atraso, a faixa de cobrança vem antes e a do uso não empilha', async () => {
    preparar();
    simularLargura(1024);
    const fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    await estabilizar(fixture);
    http.expectOne('/api/conta/cobranca').flush({ estado: 'suspensa' });
    http.expectOne('/api/cliente/uso').flush({ ...USO, situacao: 'no_limite' });
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-faixa="cobranca"]')).not.toBeNull();
    expect(el.querySelector('[data-faixa="uso"]')).toBeNull();
    fixture.destroy();
  });

  it('o uso com erro não vira faixa nenhuma', async () => {
    preparar();
    simularLargura(1024);
    const fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    await estabilizar(fixture);
    http.expectOne('/api/conta/cobranca').flush({ estado: null });
    http
      .expectOne('/api/cliente/uso')
      .flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    await estabilizar(fixture);
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-faixa]')).toBeNull();
    fixture.destroy();
  });
});

describe('D15 e CAP.18: o cartão de logo e nome em Minha conta', () => {
  async function abrirCartao(painel: PainelDoCliente) {
    preparar(painel);
    const fixture = TestBed.createComponent(IdentidadeDoClienteCard);
    fixture.detectChanges();
    await estabilizar(fixture);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  function escolherArquivo(el: HTMLElement, arquivo: File): void {
    const entrada = el.querySelector('[data-arquivo]') as HTMLInputElement;
    Object.defineProperty(entrada, 'files', { configurable: true, value: [arquivo] });
    entrada.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function png(bytes = 8): File {
    return new File([new Uint8Array(bytes).fill(1)], 'logo.png', { type: 'image/png' });
  }

  it('o responsável vê o formulário; outro usuário só lê', async () => {
    const dono = await abrirCartao(PAINEL);
    expect(dono.el.querySelector('[data-form-identidade]')).not.toBeNull();
    expect(dono.el.querySelector('[data-so-leitura]')).toBeNull();
    dono.fixture.destroy();
    TestBed.resetTestingModule();
    const outro = await abrirCartao(DE_OUTRO_USUARIO);
    expect(outro.el.querySelector('[data-form-identidade]')).toBeNull();
    expect(outro.el.querySelector('[data-so-leitura]')).not.toBeNull();
    outro.fixture.destroy();
  });

  it('o arquivo aceita só PNG, JPEG e WebP e o campo não deixa o nome passar de 60', async () => {
    const { el, fixture } = await abrirCartao(PAINEL);
    expect(el.querySelector('[data-arquivo]')?.getAttribute('accept')).toBe(
      'image/png,image/jpeg,image/webp',
    );
    expect(el.querySelector('#identidade-nome')?.getAttribute('maxlength')).toBe('60');
    fixture.destroy();
  });

  it('SVG ou arquivo acima de 256 KB é recusado na tela, sem chamar o servidor', async () => {
    const { el, fixture } = await abrirCartao(PAINEL);
    escolherArquivo(el, new File(['<svg/>'], 'logo.svg', { type: 'image/svg+xml' }));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="identidade"]'))).toContain('PNG, JPEG ou WebP');
    escolherArquivo(el, png(256 * 1024 + 1));
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="identidade"]'))).toContain('até 256 KB');
    http.expectNone('/api/cliente/identidade');
    fixture.destroy();
  });

  it('salvar o nome manda só o nome; o logo tem o envio dele e manda só o logo em base64', async () => {
    const { el, fixture } = await abrirCartao(PAINEL);
    const campo = el.querySelector('#identidade-nome') as HTMLInputElement;
    campo.value = '  Aurora Estética  ';
    campo.dispatchEvent(new Event('input', { bubbles: true }));
    (el.querySelector('[data-form-identidade]') as HTMLFormElement).dispatchEvent(
      new Event('submit', { cancelable: true }),
    );
    const so = http.expectOne('/api/cliente/identidade');
    expect(so.request.method).toBe('PUT');
    expect(so.request.body).toEqual({ nome_exibicao: 'Aurora Estética' });
    so.flush({ nome: 'Clínica Exemplo', nome_exibicao: 'Aurora Estética', tem_logo: false });
    http.expectOne('/api/cliente/painel').flush({
      ...PAINEL,
      cliente: { nome: 'Clínica Exemplo', nome_exibicao: 'Aurora Estética', tem_logo: false },
    });
    await estabilizar(fixture);
    // Q3, M10: o aviso é "Salvo" (e o campo não tem botão "Salvar o nome")
    expect(texto(el.querySelector('[data-salvo]'))).toBe('Salvo');
    expect(el.querySelector('[data-salvar-identidade]')).toBeNull();

    // Q3, M9: não há botão "Enviar o logo": o arquivo escolhido já é enviado, com a miniatura na tela
    expect(el.querySelector('[data-enviar-logo]')).toBeNull();
    escolherArquivo(el, png(4));
    await estabilizar(fixture);
    expect(el.querySelector('[data-logo-previa]')?.getAttribute('src')).toBe('blob:exemplo-1');
    const com = http.expectOne('/api/cliente/identidade');
    expect(com.request.body).toEqual({ logo_base64: btoa('') });
    com.flush({ nome: 'Clínica Exemplo', nome_exibicao: 'Aurora Estética', tem_logo: true });
    http.expectOne('/api/cliente/painel').flush({
      ...PAINEL,
      cliente: { nome: 'Clínica Exemplo', nome_exibicao: 'Aurora Estética', tem_logo: true },
    });
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-salvo-logo]'))).toContain('Logo salvo');
    fixture.destroy();
  });

  it('nome vazio manda null (volta ao nome do cadastro) e "Remover o logo" tira o logo na hora, com logo_base64 null', async () => {
    const { el, fixture } = await abrirCartao({
      ...PAINEL,
      cliente: { nome: 'Clínica Exemplo', nome_exibicao: 'Antigo', tem_logo: true },
    });
    TestBed.inject(IdentidadeService).logoUrl.set('blob:atual');
    await estabilizar(fixture);
    const campo = el.querySelector('#identidade-nome') as HTMLInputElement;
    expect(campo.value).toBe('Antigo');
    campo.value = '   ';
    campo.dispatchEvent(new Event('input', { bubbles: true }));
    (el.querySelector('[data-form-identidade]') as HTMLFormElement).dispatchEvent(
      new Event('submit', { cancelable: true }),
    );
    expect(http.expectOne('/api/cliente/identidade').request.body).toEqual({ nome_exibicao: null });

    (el.querySelector('[data-remover-logo]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-logo-previa]')).toBeNull();
    const remocao = http.expectOne('/api/cliente/identidade');
    expect(remocao.request.body).toEqual({ logo_base64: null });
    fixture.destroy();
  });

  it('o erro do servidor vira frase do dono do negócio e o botão volta', async () => {
    const e = (status: number, corpo: unknown) => new HttpErrorResponse({ status, error: corpo });
    expect(erroDoLogo(e(413, { detail: 'logo_grande_demais' }))).toContain('até 256 KB');
    expect(erroDoLogo(e(415, { detail: 'formato_nao_suportado' }))).toContain('PNG, JPEG ou WebP');
    expect(erroDoLogo(e(403, { detail: 'responsavel' }))).toContain('responsável');
    expect(
      erroDoLogo(
        e(422, {
          detail: [
            {
              loc: ['body', 'logo_base64'],
              msg: 'Image dimensions should be between 1x1 and 1024x1024 pixels',
            },
          ],
        }),
      ),
    ).toContain('1024 x 1024');
    expect(
      erroDoLogo(
        e(422, {
          detail: [
            { loc: ['body', 'nome_exibicao'], msg: 'String should not contain control characters' },
          ],
        }),
      ),
    ).toContain('caracteres de controle');
    expect(
      erroDoLogo(
        e(422, {
          detail: [
            { loc: ['body', 'nome_exibicao'], msg: 'String should have at most 60 characters' },
          ],
        }),
      ),
    ).toContain('até 60');
    expect(erroDoLogo(e(500, { detail: 'erro interno' }))).toBe('erro interno');

    const { el, fixture } = await abrirCartao(PAINEL);
    escolherArquivo(el, png(4));
    await estabilizar(fixture);
    http
      .expectOne('/api/cliente/identidade')
      .flush(
        { detail: 'formato_nao_suportado' },
        { status: 415, statusText: 'Unsupported Media Type' },
      );
    await estabilizar(fixture);
    expect(texto(el.querySelector('[data-erro="identidade"]'))).toContain('PNG, JPEG ou WebP');
    expect((el.querySelector('[data-escolher-logo]') as HTMLButtonElement).disabled).toBe(false);
    expect(el.querySelector('[data-logo-previa]')).toBeNull();
    fixture.destroy();
  });
});
