// Spec Q, entrega Q4 (CAQ4.1 a CAQ4.3 e os itens N6, N13 a N22): acabamento do painel do cliente. O ambiente de teste não calcula layout; a estrutura
// e as regras de CSS que produzem a medida estão aqui, a medida em si está nas capturas e em docs/pendencias.md ("Spec Q4"). Componentes reais, API simulada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { EuService } from '../core/eu.service';
import { Numero } from '../core/api';
import { estabilizar, lerArquivo, texto, usuario } from '../test/spec40';
import { InicioPage } from './inicio.page';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class VazioDoQ4 {}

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
  primeiros_passos: [
    { passo: 'termo', feito: false },
    { passo: 'conectar', feito: false },
    { passo: 'instrucoes', feito: false },
    { passo: 'teste', feito: false },
  ],
};

let original: typeof window.matchMedia | undefined;
let http: HttpTestingController;
let fixture: ComponentFixture<unknown>;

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

function preparar(painel: PainelDoCliente = PAINEL, pixels = 1280, comEu = true): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  simularLargura(pixels);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoQ4 }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  if (comEu) TestBed.inject(EuService).eu.set(usuario({}, 'ATENDIMENTO'));
}

async function abrirCasco(numeros: Numero[], pixels = 1280, comEu = true): Promise<HTMLElement> {
  preparar(PAINEL, pixels, comEu);
  fixture = TestBed.createComponent(ShellDoCliente);
  fixture.detectChanges();
  for (const r of http.match('/api/conta/cobranca')) r.flush({ estado: null });
  await estabilizar(fixture);
  for (const r of http.match('/api/numeros')) r.flush(numeros);
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

async function abrirInicio(): Promise<HTMLElement> {
  preparar();
  fixture = TestBed.createComponent(InicioPage);
  fixture.detectChanges();
  await estabilizar(fixture, 2);
  http.expectOne((r) => r.url === '/api/cliente/inicio').flush({
    periodo: { desde: '2026-10-09', ate: '2026-10-15' },
    atendidas: 0,
    fora_do_horario: 0,
    primeira_resposta_mediana_s: null,
    esperando_agora: 0,
    sem_resposta_agora: 0,
    passadas_para_a_equipe: 0,
    anterior: { atendidas: 0, fora_do_horario: 0, primeira_resposta_mediana_s: null },
    retomadas: null,
    proximos_passos: null,
  });
  await estabilizar(fixture);
  return fixture.nativeElement as HTMLElement;
}

function regra(css: string, seletor: string): string {
  const inicio = css.indexOf(`${seletor} {`);
  expect(inicio, `regra ${seletor}`).toBeGreaterThanOrEqual(0);
  return css.slice(inicio, css.indexOf('}', inicio));
}

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  fixture?.destroy();
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('CAQ4.1: menu do nome (N13) e Sair uma vez só (N14)', () => {
  it('Esc fecha o menu do nome e devolve o foco ao botão, mesmo com o foco fora do casco', async () => {
    const el = await abrirCasco([NUMERO]);
    const botao = el.querySelector('[data-pessoa]') as HTMLButtonElement;
    botao.click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-pessoa-menu]')).not.toBeNull();
    (el.querySelector('[data-pessoa-item="conta"]') as HTMLElement).focus();
    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(fixture);
    expect(el.querySelector('[data-pessoa-menu]')).toBeNull();
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(botao);
  });

  it('Esc com o menu fechado não mexe no foco', async () => {
    const el = await abrirCasco([NUMERO]);
    const botao = el.querySelector('[data-pessoa]') as HTMLButtonElement;
    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(fixture);
    expect(document.activeElement).not.toBe(botao);
  });

  it('na tela larga o "Sair" aparece uma vez (no menu do nome) e o pé do menu lateral fica só com "Fale com a gente"', async () => {
    const el = await abrirCasco([NUMERO]);
    (el.querySelector('[data-pessoa]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const sairs = Array.from(el.querySelectorAll('button, a')).filter((e) => texto(e) === 'Sair');
    expect(sairs).toHaveLength(1);
    expect(sairs[0].getAttribute('data-pessoa-item')).toBe('sair');
    const pe = el.querySelector('[data-menu="lateral"] [data-pe]')!;
    expect(Array.from(pe.querySelectorAll('[data-item]')).map((i) => texto(i))).toEqual(['Fale com a gente']);
  });

  it('sem /api/eu (sem nome) o botão do menu do nome continua, como "Minha conta", e o "Sair" fica ao alcance', async () => {
    const el = await abrirCasco([NUMERO], 1280, false);
    const botao = el.querySelector('[data-pessoa]') as HTMLButtonElement;
    expect(texto(el.querySelector('[data-pessoa-nome]'))).toBe('Minha conta');
    botao.click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-pessoa-item="sair"]')).not.toBeNull();
  });

  it('no celular não há menu do nome: o "Sair" continua no "Mais"', async () => {
    const el = await abrirCasco([NUMERO], 360);
    (el.querySelector('[data-item="mais"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais] [data-item="sair"]')).not.toBeNull();
  });
});

describe('CAQ4.2: a situação do WhatsApp no topo (N18)', () => {
  it('não conectado, desconectado e conectado têm situação, texto e cor de bolinha diferentes', async () => {
    const lidas: { id: string | null; texto: string }[] = [];
    for (const numeros of [[], [{ ...NUMERO, status: 'desconectado' as const }], [NUMERO]]) {
      const el = await abrirCasco(numeros);
      const s = el.querySelector('[data-whatsapp-situacao]')!;
      lidas.push({ id: s.getAttribute('data-situacao'), texto: texto(s) });
      fixture.destroy();
      TestBed.resetTestingModule();
    }
    expect(lidas.map((l) => l.id)).toEqual(['nenhum', 'desconectado', 'conectado']);
    expect(lidas[0].texto).toContain('não conectado');
    expect(lidas[1].texto).toContain('Desconectado');
    expect(lidas[2].texto).toContain('Conectado');

    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const cor = (situacao: string): string => {
      const m = css.match(
        new RegExp(`\\[data-situacao='${situacao}'\\] \\.cliente-whatsapp__ponto[^{]*\\{[^}]*background-color: ([^;]+);`),
      );
      expect(m, situacao).not.toBeNull();
      return m![1];
    };
    expect(cor('nenhum')).toBe('var(--otz-color-feedback-warning-text)');
    expect(cor('desconectado')).toBe('var(--otz-color-feedback-error-text)');
    expect(cor('conectado')).toBe('var(--otz-color-feedback-success-text)');
    expect(new Set([cor('nenhum'), cor('desconectado'), cor('conectado')]).size).toBe(3);
  });

  it('é um link com sublinhado ao passar o mouse', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    expect(css).toMatch(/\.cliente-whatsapp:hover[^{]*\{[^}]*text-decoration: underline/);
    const el = await abrirCasco([NUMERO]);
    expect(el.querySelector('a[data-whatsapp-situacao]')?.getAttribute('href')).toBe('/cliente/whatsapp');
  });
});

describe('CAQ4.3: os passos do Início (N15, N16, N17)', () => {
  it('a barra vazia tem trilho preenchido e sem contorno; o preenchimento segue coral', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    const trilho = css.slice(css.lastIndexOf('.cliente-progresso {'));
    const r = trilho.slice(0, trilho.indexOf('}'));
    expect(r).toContain('border: none');
    expect(r).toContain('background-color: var(--otz-color-border-divider)'); // Q1: o trilho é o cinza da linha (o creme do fundo não aparecia)
    const el = await abrirInicio();
    const barra = el.querySelector('progress.cliente-progresso') as HTMLProgressElement;
    expect(barra.value).toBe(0);
    expect(barra.max).toBe(4);
  });

  it('os botões dos passos têm a mesma largura (150 px) na tela larga', async () => {
    const ts = await lerArquivo('src/app/cliente/inicio.page.ts');
    // o botão do próximo passo e as linhas com seta dos demais (Q3) dividem a mesma coluna
    expect(ts).toMatch(/@media \(min-width: 45rem\) \{ \.inicio-passo \.otz-botao\.cliente-alvo, \.inicio-passo \.inicio-seta \{ flex: 0 0 9\.375rem; width: 9\.375rem;/);
    const el = await abrirInicio();
    const acoes = Array.from(el.querySelectorAll('[data-acao-do-passo]'));
    expect(acoes).toHaveLength(4);
    for (const a of acoes) expect(a.classList.contains('cliente-alvo') || a.classList.contains('inicio-seta')).toBe(true);
  });

  it('"Como testar" tem seta para baixo fechado e para cima aberto, e aria-expanded acompanha', async () => {
    const el = await abrirInicio();
    const botao = el.querySelector('[data-passo="teste"] button[data-acao-do-passo]') as HTMLButtonElement;
    expect(botao.getAttribute('aria-expanded')).toBe('false');
    expect(botao.querySelector('[data-seta]')?.classList.contains('pi-angle-down')).toBe(true);
    botao.click();
    await estabilizar(fixture);
    expect(botao.getAttribute('aria-expanded')).toBe('true');
    expect(botao.querySelector('[data-seta]')?.classList.contains('pi-angle-up')).toBe(true);
    expect(el.querySelector('[data-como-testar]')).not.toBeNull();
  });
});

describe('N6: aceite consciente do termo, só no aceite feito no painel', () => {
  const TERMO = { documento: TERMO_DE_RISCO, titulo: 'Termo de conexão do WhatsApp', versao: '1', sha256: 'abc', exige_novo_aceite: false };

  async function abrirWhatsapp(aceites: unknown[]): Promise<HTMLElement> {
    preparar();
    fixture = TestBed.createComponent(WhatsappPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([TERMO]);
    http.expectOne('/api/conta/aceites').flush(aceites);
    await estabilizar(fixture, 2);
    http.match(`/api/conta/termos/${TERMO_DE_RISCO}/1`).forEach((r) => r.flush('Texto sintético.'));
    await estabilizar(fixture, 2);
    return fixture.nativeElement as HTMLElement;
  }

  it('o botão "Aceitar e continuar" só habilita com a caixa marcada, e sem ela nada é enviado', async () => {
    const el = await abrirWhatsapp([]);
    expect(texto(el.querySelector('[data-entendi-rotulo]'))).toBe('Li e entendi que o WhatsApp pode bloquear o número');
    const botao = el.querySelector('[data-aceitar]') as HTMLButtonElement;
    expect(texto(botao)).toBe('Aceitar e continuar');
    expect(botao.disabled).toBe(true);
    botao.click();
    await estabilizar(fixture);
    http.expectNone('/api/conta/aceites');

    (el.querySelector('[data-entendi]') as HTMLInputElement).click();
    await estabilizar(fixture);
    expect(botao.disabled).toBe(false);
    botao.click();
    await estabilizar(fixture);
    expect(http.expectOne('/api/conta/aceites').request.method).toBe('POST');
  });

  it('quem aceitou na ativação (termo em dia) não vê a caixa nem o botão', async () => {
    const el = await abrirWhatsapp([{ documento: TERMO_DE_RISCO, versao: '1', aceito_em: '2026-10-15T09:00:00', origem: 'ativacao' }]);
    expect(el.querySelector('[data-termo]')).toBeNull();
    expect(el.querySelector('[data-entendi]')).toBeNull();
    expect(el.querySelector('[data-aceitar]')).toBeNull();
  });
});

describe('N19 a N22: Configurar sem número, Equipe e link', () => {
  it('N19: Configurar a IA sem número diz "Falta conectar o WhatsApp" e a frase nova, sem repetir', async () => {
    const ts = await lerArquivo('src/app/cliente/configurar.page.ts');
    expect(ts).toContain('Falta conectar o WhatsApp');
    expect(ts).toContain('Depois disso você ajusta aqui como a IA responde.');
    expect(ts).not.toContain('Conecte o WhatsApp da clínica primeiro');
  });

  it('N20: a última pessoa da Equipe não tem divisória embaixo', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    expect(regra(css, '.cliente-pessoa:last-child')).toContain('border-block-end: none');
  });

  it('N21: o formulário de convite não repete o subtítulo da página', async () => {
    const ts = await lerArquivo('src/app/cliente/equipe.page.ts');
    const subtitulo = ts.slice(ts.indexOf('data-explicacao>'), ts.indexOf('</p>', ts.indexOf('data-explicacao>')));
    expect(subtitulo).toContain('escolhe a');
    const convite = ts.slice(ts.indexOf('data-explicacao-convite>'), ts.indexOf('</p>', ts.indexOf('data-explicacao-convite>')));
    expect(convite).toContain('link para escolher a própria senha');
    expect(convite).not.toContain('primeiro acesso');
  });

  it('N22: o link em forma de botão tem o mesmo peso dos botões do painel, no casco e nas telas', async () => {
    for (const arquivo of ['cliente.css', 'shell-do-cliente.css']) {
      const css = await lerArquivo(`src/app/cliente/${arquivo}`);
      expect(regra(css, '.cliente-link'), arquivo).toContain('font-weight: 600');
    }
  });
});
