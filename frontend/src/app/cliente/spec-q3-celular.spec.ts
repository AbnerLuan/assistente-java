// Spec Q, entrega Q3 (CAQ3.1 a CAQ3.6): o painel do cliente no celular. O ambiente de teste não calcula layout: aqui se confere a estrutura
// (o que está no DOM, as classes, as regras de CSS que produzem a medida) com a media query estreita ligada. A medida (rolagem, alturas) está
// nas capturas e em docs/pendencias.md, "Spec Q3". Casco e páginas reais, API simulada, dados sintéticos.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { Numero } from '../core/api';
import { estabilizar, lerArquivo, texto } from '../test/spec40';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';
import { TERMO_DE_RISCO, WhatsappPage } from './whatsapp.page';

@Component({ template: '' })
class Vazio {}

class AguardandoFalso {
  readonly total = signal<number | null>(3);
  readonly temFila = signal(true);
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
  menu: ['inicio', 'conversas', 'esperando', 'relatorios', 'configurar', 'whatsapp', 'equipe', 'conta'],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};

let original: typeof window.matchMedia | undefined;
let http: HttpTestingController;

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

function preparar(painel: PainelDoCliente, pixels: number): void {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  simularLargura(pixels);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(painel);
}

beforeEach(() => (original = window.matchMedia));
afterEach(() => {
  localStorage.clear();
  Object.defineProperty(window, 'matchMedia', { configurable: true, writable: true, value: original });
});

describe('Q3, o casco no celular (400 px)', () => {
  let fixture: ComponentFixture<ShellDoCliente>;

  async function abrirCasco(numeros: Numero[] = [NUMERO]): Promise<HTMLElement> {
    preparar(PAINEL, 400);
    fixture = TestBed.createComponent(ShellDoCliente);
    fixture.detectChanges();
    http.expectOne('/api/conta/cobranca').flush({ detail: 'x' }, { status: 404, statusText: 'Not Found' });
    await estabilizar(fixture);
    http.expectOne('/api/numeros').flush(numeros);
    await estabilizar(fixture);
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => fixture?.destroy());

  it('CAQ3.2: nenhum rótulo da barra tem duas linhas ("Esperando" com o contador) e a regra do CSS proíbe a quebra', async () => {
    const el = await abrirCasco();
    const barra = Array.from(el.querySelectorAll('[data-menu="barra"] [data-item]'));
    expect(barra.map((i) => texto(i))).toEqual(['Início', 'Conversas', 'Esperando3', 'Mais']);
    for (const item of barra) expect(texto(item.querySelector('span:not([data-contador])'))).not.toMatch(/\s/);
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const i = css.indexOf('.cliente-item--barra {');
    expect(css.slice(i, css.indexOf('}', i))).toContain('white-space: nowrap');
    // o menu lateral continua com o nome inteiro
    expect(await lerArquivo('src/app/cliente/shell-do-cliente.ts')).toContain("rotulo: 'Esperando você'");
  });

  it.each([
    '/cliente/configurar',
    '/cliente/whatsapp',
    '/cliente/equipe',
    '/cliente/plano',
    '/cliente/ajuda',
    '/cliente/conta',
    '/cliente/relatorios',
  ])('CAQ3.2: em %s o "Mais" está marcado e nenhum outro item da barra', async (rota) => {
    const el = await abrirCasco();
    const mais = el.querySelector('[data-menu="barra"] [data-item="mais"]')!;
    expect(mais.classList.contains('cliente-item--ativo')).toBe(false);
    await TestBed.inject(Router).navigateByUrl(rota);
    await estabilizar(fixture);
    expect(mais.classList.contains('cliente-item--ativo')).toBe(true);
    expect(mais.getAttribute('aria-current')).toBe('page');
    expect(el.querySelectorAll('[data-menu="barra"] .cliente-item--ativo')).toHaveLength(1);
  });

  it('CAQ3.2: nas telas da própria barra o "Mais" não fica marcado', async () => {
    const el = await abrirCasco();
    await TestBed.inject(Router).navigateByUrl('/cliente/conversas');
    await estabilizar(fixture);
    expect(el.querySelector('[data-item="mais"]')?.classList.contains('cliente-item--ativo')).toBe(false);
  });

  it('CAQ3.3: o "Mais" abre em blocos (Ajustes, Conta), com o fundo escurecido; o toque fora fecha', async () => {
    const el = await abrirCasco();
    expect(el.querySelector('[data-mais-fundo]')).toBeNull();
    (el.querySelector('[data-item="mais"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    const mais = el.querySelector('[data-mais]')!;
    expect(Array.from(mais.querySelectorAll('[data-bloco-titulo]')).map((t) => texto(t))).toEqual([
      'Dia a dia',
      'Ajustes',
      'Conta',
    ]);
    const blocos = Array.from(mais.querySelectorAll('.cliente-bloco')).map((b) =>
      Array.from(b.querySelectorAll('[data-item]')).map((i) => i.getAttribute('data-item')),
    );
    expect(blocos).toEqual([['relatorios'], ['configurar', 'whatsapp', 'equipe'], ['plano', 'conta', 'ajuda']]);
    expect(mais.querySelector('[data-item="inicio"]')).toBeNull();
    // o fundo escurece com o token de máscara, abaixo da folha e da barra
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const f = css.indexOf('.cliente-mais-fundo {');
    expect(css.slice(f, css.indexOf('}', f))).toContain('background-color: var(--otz-color-bg-mask)');
    (el.querySelector('[data-mais-fundo]') as HTMLElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais]')).toBeNull();
    expect(el.querySelector('[data-mais-fundo]')).toBeNull();
  });

  it('CAQ3.3: Esc fecha o "Mais" e devolve o foco ao botão', async () => {
    const el = await abrirCasco();
    const botao = el.querySelector('[data-item="mais"]') as HTMLButtonElement;
    botao.click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais]')).not.toBeNull();
    el.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais]')).toBeNull();
    expect(document.activeElement).toBe(botao);
  });

  it('CAQ3.3: escolher um item fecha o "Mais"', async () => {
    const el = await abrirCasco();
    (el.querySelector('[data-item="mais"]') as HTMLButtonElement).click();
    await estabilizar(fixture);
    (el.querySelector('[data-mais] [data-item="plano"]') as HTMLElement).click();
    await estabilizar(fixture);
    expect(el.querySelector('[data-mais]')).toBeNull();
  });

  it('M2: o topo do celular mostra a situação do WhatsApp, curta, com a bolinha, e leva a Meu WhatsApp', async () => {
    const el = await abrirCasco();
    const situacao = el.querySelector('.cliente-topo [data-whatsapp-situacao]') as HTMLAnchorElement;
    expect(texto(situacao)).toBe('Conectado');
    expect(situacao.getAttribute('data-situacao')).toBe('conectado');
    expect(situacao.getAttribute('aria-label')).toBe('WhatsApp: Conectado');
    expect(situacao.querySelector('.cliente-whatsapp__ponto')).not.toBeNull();
    expect(situacao.getAttribute('href')).toBe('/cliente/whatsapp');
    // o menu da pessoa continua só no computador
    expect(el.querySelector('[data-pessoa]')).toBeNull();
  });

  it('M2: sem número ativo o topo diz "Não conectado"', async () => {
    const el = await abrirCasco([]);
    expect(texto(el.querySelector('[data-whatsapp-situacao]'))).toBe('Não conectado');
  });

  it('M14: o rodapé tem 16 px de respiro da barra de baixo no celular', async () => {
    const css = await lerArquivo('src/app/cliente/shell-do-cliente.css');
    const m = css.indexOf('@media (max-width: 44.999rem)');
    expect(m).toBeGreaterThanOrEqual(0);
    expect(css.slice(m, css.indexOf('\n}\n', m))).toMatch(/\.cliente-rodape \{\s*padding-bottom: var\(--otz-space-md\)/);
  });
});

describe('Q3, Meu WhatsApp com o termo pendente (400 px)', () => {
  const TERMO = {
    documento: TERMO_DE_RISCO,
    titulo: 'Termo de conexão do WhatsApp',
    versao: '1',
    sha256: 'abc',
    exige_novo_aceite: false,
  };
  const MARKDOWN = [
    '# Termo de conexão do WhatsApp',
    '',
    'Versão 1 · 25/11/2026',
    '',
    '## 1. O que você aceita',
    '',
    'O WhatsApp **pode bloquear** o número.',
    '',
    '- item um',
    '- item dois',
  ].join('\n');

  async function abrir(): Promise<{ el: HTMLElement; fixture: ComponentFixture<WhatsappPage> }> {
    preparar(
      { ...PAINEL, menu: ['inicio', 'whatsapp', 'conta'] },
      400,
    );
    const fixture = TestBed.createComponent(WhatsappPage);
    fixture.detectChanges();
    await estabilizar(fixture, 2);
    http.expectOne('/api/numeros').flush([]);
    http.expectOne('/api/conta').flush({ prefixo_conexao: 'atend-c2-' });
    http.expectOne('/api/conta/termos').flush([TERMO]);
    http.expectOne('/api/conta/aceites').flush([]);
    await estabilizar(fixture, 2);
    http.expectOne(`/api/conta/termos/${TERMO_DE_RISCO}/1`).flush(MARKDOWN);
    await estabilizar(fixture, 2);
    return { el: fixture.nativeElement as HTMLElement, fixture };
  }

  it('CAQ3.1: o termo aparece renderizado na página (sem # nem **), sem caixa com rolagem, e o aceite ("Aceitar e continuar") fica no pé (fixo no celular), depois do texto', async () => {
    const { el, fixture } = await abrir();
    const termo = el.querySelector('[data-termo-texto]')!;
    expect(termo.tagName.toLowerCase()).toBe('app-texto-do-termo');
    expect(termo.querySelector('h2')?.textContent).toContain('1. O que você aceita');
    expect(termo.querySelector('strong')?.textContent).toBe('pode bloquear');
    expect(termo.querySelectorAll('li')).toHaveLength(2);
    expect(texto(termo)).not.toMatch(/#|\*\*/);
    // o título e a linha "Versão" já estão no cartão: não repetem no texto
    expect(texto(termo)).not.toContain('Versão 1');
    expect(el.querySelector('pre')).toBeNull();
    // nada com rolagem própria dentro da página
    const dela = (await lerArquivo('src/app/termos/texto-do-termo.ts')) + (await lerArquivo('src/app/numeros/numero/aba-conexao.ts'));
    expect(dela).not.toMatch(/overflow(-x|-y)?:\s*(auto|scroll)/);
    const cliente = await lerArquivo('src/app/cliente/cliente.css');
    expect(cliente).not.toContain('cliente-termo');
    expect(cliente).not.toContain('max-height: 18rem');
    // o aceite fica no pé: colado à parte de baixo da área de leitura, acima da barra de baixo
    const aceite = el.querySelector('[data-aceite]')!;
    expect(aceite.querySelector('[data-aceitar]')).not.toBeNull();
    // Q4, N6: a caixa "Li e entendi..." vem antes do botão, e os dois ficam no pé
    expect(texto(aceite.querySelector('[data-aceitar]'))).toBe('Aceitar e continuar');
    expect(texto(aceite.querySelector('[data-entendi-rotulo]'))).toContain('Li e entendi');
    expect(termo.compareDocumentPosition(aceite) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    // O Meu WhatsApp é a aba Conexão da página do número (spec O, O3): o estilo mora nela
    const whats = await lerArquivo('src/app/numeros/numero/aba-conexao.ts');
    // no celular a faixa é fixa, acima da barra de baixo, e deixa a vaga no cartão; no computador vem depois do texto
    expect(whats).toMatch(/max-width: 44\.999rem\) \{[^@]*\.wa-aceite \{ position: fixed;[^}]*bottom: calc\(var\(--otz-control-height-lg\)/);
    expect(whats).toContain('.wa-aceite-vaga { min-height:');
    fixture.destroy();
  });

  it('CAQ3.1: o texto do painel e o da leitura pública saem do mesmo componente e do mesmo conversor', async () => {
    const publica = await lerArquivo('src/app/termos/termo-publico.page.ts');
    const painel = await lerArquivo('src/app/numeros/numero/aba-conexao.ts');
    const conta = await lerArquivo('src/app/cliente/conta.page.ts');
    for (const ts of [publica, painel]) {
      expect(ts).toContain("from '../termos/texto-do-termo'".replace('../termos', ts === publica ? '.' : '../../termos'));
      expect(ts).toContain('separarCabecalho');
    }
    // Minha conta (Spec Z, N1): "Ler" leva à leitura pública do documento, em vez de abrir o texto na linha
    expect(conta).toContain("[routerLink]=\"['/termos', d.documento, d.versao]\"");
  });
});

describe('Q3, Minha conta e campos (estrutura e CSS)', () => {
  it('CAQ3.5: o documento é uma linha (nome, versão e data, "Ler"); sem cartão dentro de cartão e sem campo de arquivo do navegador à vista', async () => {
    const conta = await lerArquivo('src/app/cliente/conta.page.ts');
    const secao = conta.slice(conta.indexOf('data-secao="documentos"'));
    expect(secao).toContain('class="conta-documentos"');
    expect(secao).not.toContain('otz-card');
    expect(secao).not.toContain('cliente-linha');
    expect(secao).toContain('>Ler</a');
    const css = await lerArquivo('src/app/cliente/conta.page.css');
    expect(css).toMatch(/\.conta-documento \{\s*display: grid;\s*grid-template-columns: minmax\(0, 1fr\) auto;/);
    // o campo de arquivo fica escondido: quem aparece é o botão
    const identidade = await lerArquivo('src/app/cliente/identidade-do-cliente.ts');
    expect(identidade).toMatch(/<input\s+#arquivo\s+hidden\s+type="file"/);
    expect(identidade).toContain('Escolher logo');
    expect(identidade).toContain("'Trocar'");
    expect(identidade).toContain('Remover');
    expect(identidade).not.toContain("'Enviar o logo'");
    expect(identidade).not.toContain("'Salvar o nome'");
  });

  it('CAQ3.6: todo campo de texto do painel do cliente usa o estilo de caixa (borda inteira, canto, 48 px), em input, select e textarea', async () => {
    const css = await lerArquivo('src/app/cliente/cliente.css');
    const i = css.indexOf('input.otz-campo__controle,\nselect.otz-campo__controle,\ntextarea.otz-campo__controle {');
    expect(i).toBeGreaterThanOrEqual(0);
    const regra = css.slice(i, css.indexOf('}', i));
    expect(regra).toContain('border-width: var(--otz-border-width-thin)');
    expect(regra).toContain('border-color: var(--otz-color-border-control)');
    expect(regra).toContain('border-radius: var(--otz-radius-card)');
    expect(regra).toContain('min-height: var(--otz-control-height-lg)');
    // toda tela do painel que tem campo carrega esse CSS
    for (const tela of ['configurar.page.ts', 'conta.page.ts', 'equipe.page.ts', 'identidade-do-cliente.ts', 'conversa.page.ts']) {
      const ts = await lerArquivo(`src/app/cliente/${tela}`);
      expect(ts, tela).toMatch(/styleUrls?: .*'\.\/cliente\.css'/);
    }
  });
});
