// Spec 40, CA40.10 (D13): o guia mostra o sumário lateral a partir de 1024 px e o select "Ir para…" no celular,
// e o clique leva à âncora. Os títulos `##` vêm do markdown (fora de blocos de código). O jsdom não aplica
// media query: a visibilidade por largura é conferida pelas regras do CSS. API simulada; dados sintéticos.
import { ApplicationRef, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { provideMarkdown } from 'ngx-markdown';
import { authInterceptor } from '../core/auth.interceptor';
import { NAVEGAR_PARA_FORA } from '../core/auth.service';
import { Status } from '../core/api';
import { EuService } from '../core/eu.service';
import { StatusService } from '../core/status.service';
import { ancoraDoTitulo } from '../shared/ajuda/textos';
import { lerArquivo, master, sessaoGravada, texto } from '../test/spec40';
import { DocsPage, titulosDoGuia } from './docs.page';

@Component({ template: '' })
class Vazio {}

class StatusFalso {
  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);
  atualizar(): void {}
}

const GUIA = '# Guia de exemplo\n\n## Primeiros passos\n\nTexto.\n\n## Ligar o número\n\nOutro.\n\n## Perguntas e respostas\n\nFim.\n';

let http: HttpTestingController;

describe('CA40.10 titulosDoGuia', () => {
  it('lista só os ## com id e título, na ordem', () => {
    expect(titulosDoGuia(GUIA)).toEqual([
      { id: 'primeiros-passos', titulo: 'Primeiros passos' },
      { id: 'ligar-o-numero', titulo: 'Ligar o número' },
      { id: 'perguntas-e-respostas', titulo: 'Perguntas e respostas' },
    ]);
  });

  it('o id é o mesmo que a página dá ao título (ancoraDoTitulo)', () => {
    for (const t of titulosDoGuia(GUIA)) expect(t.id).toBe(ancoraDoTitulo(t.titulo));
  });

  it('ignora #, ###, #### e texto que só parece título', () => {
    const r = titulosDoGuia('# Um\n### Três\n#### Quatro\n##Sem espaço\n  texto ## no meio\n## Dois\n');
    expect(r.map((x) => x.titulo)).toEqual(['Dois']);
  });

  it('ignora ## dentro de blocos de código (``` e ~~~)', () => {
    const r = titulosDoGuia('## Antes\n```\n## falso\n```\n~~~sh\n## falso2\n~~~\n## Depois\n');
    expect(r.map((x) => x.titulo)).toEqual(['Antes', 'Depois']);
  });

  it('bloco de código sem fechar engole o resto sem lançar', () => {
    expect(titulosDoGuia('## A\n```\n## B\n## C').map((x) => x.titulo)).toEqual(['A']);
  });

  it('aceita CRLF, ## com # no fim, espaços sobrando e formatação no título', () => {
    const r = titulosDoGuia('## **Negrito** e `código` ##\r\n##   Com [link](https://example.com)   \r\n');
    expect(r.map((x) => x.titulo)).toEqual(['Negrito e código', 'Com link']);
  });

  it('vazio, só espaços, sem título, ## sozinho e título só de símbolos/emoji', () => {
    expect(titulosDoGuia('')).toEqual([]);
    expect(titulosDoGuia('   \n\n')).toEqual([]);
    expect(titulosDoGuia('## \n##\n## 🎉\n## ---\n')).toEqual([]);
  });

  it('unicode: acentos viram ASCII no id; árabe/CJK não geram item com id vazio', () => {
    const r = titulosDoGuia('## Configuração rápida\n## مرحبا\n## 日本語\n');
    expect(r).toEqual([{ id: 'configuracao-rapida', titulo: 'Configuração rápida' }]);
  });

  it('guia enorme (20 mil títulos) não trava', () => {
    const grande = Array.from({ length: 20_000 }, (_, i) => `## Título ${i}`).join('\n');
    expect(titulosDoGuia(grande).length).toBe(20_000);
  });

});

describe('CA40.10 sumário na tela', () => {
  beforeEach(() => {
    sessaoGravada(Date.now() + 3_600_000);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'login', component: Vazio },
          { path: 'docs', component: DocsPage },
          { path: '**', component: Vazio },
        ]),
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        provideMarkdown(),
        { provide: StatusService, useValue: new StatusFalso() },
        { provide: NAVEGAR_PARA_FORA, useValue: () => undefined },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(EuService).eu.set(master());
  });

  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
    document.querySelectorAll('app-docs-page').forEach((e) => e.remove());
  });

  async function bombear(h: RouterTestingHarness, voltas = 4): Promise<void> {
    const app = TestBed.inject(ApplicationRef);
    for (let i = 0; i < voltas; i++) {
      if (!h.fixture.componentRef.hostView.destroyed) h.detectChanges();
      app.tick();
      await h.fixture.whenStable();
      await new Promise((r) => setTimeout(r, 5));
    }
    h.detectChanges();
  }

  async function abrir(guia: string | null | ((r: import('@angular/common/http/testing').TestRequest) => void)): Promise<HTMLElement> {
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/docs');
    await bombear(h, 2);
    for (const r of http.match((q) => q.url === '/api/docs')) {
      if (typeof guia === 'function') guia(r);
      else r.flush(guia as string);
    }
    await bombear(h);
    const raiz = document.querySelector('app-docs-page') as HTMLElement;
    for (let i = 0; i < 20 && raiz.querySelector('article.docs__markdown') && !raiz.querySelector('article.docs__markdown markdown')?.innerHTML.trim(); i++) {
      await bombear(h, 1);
    }
    await bombear(h, 2);
    return raiz;
  }

  it('mostra o nav "Sumário do guia" com um link por título e o select "Ir para…" com as mesmas opções', async () => {
    const raiz = await abrir(GUIA);
    const nav = raiz.querySelector('nav[aria-label="Sumário do guia"]')!;
    expect(nav).not.toBeNull();
    const links = Array.from(nav.querySelectorAll('a'));
    expect(links.map((a) => texto(a))).toEqual(['Primeiros passos', 'Ligar o número', 'Perguntas e respostas']);
    expect(links.map((a) => a.getAttribute('href'))).toEqual(['#primeiros-passos', '#ligar-o-numero', '#perguntas-e-respostas']);
    const select = raiz.querySelector<HTMLSelectElement>('#docs-ir-para')!;
    expect(texto(raiz.querySelector('label[for="docs-ir-para"]'))).toBe('Ir para…');
    const opcoes = Array.from(select.options).map((o) => [o.value, texto(o)]);
    expect(opcoes).toEqual([
      ['', 'Ir para…'],
      ['primeiros-passos', 'Primeiros passos'],
      ['ligar-o-numero', 'Ligar o número'],
      ['perguntas-e-respostas', 'Perguntas e respostas'],
    ]);
  });

  it('os ids dos títulos renderizados existem para cada item do sumário', async () => {
    const raiz = await abrir(GUIA);
    for (const t of titulosDoGuia(GUIA)) {
      expect(raiz.querySelector(`.docs__markdown [id="${t.id}"]`), t.id).not.toBeNull();
    }
  });

  it('clicar num link do sumário rola até o título, leva o foco e grava o fragmento', async () => {
    const raiz = await abrir(GUIA);
    const alvo = raiz.querySelector<HTMLElement>('.docs__markdown [id="ligar-o-numero"]')!;
    const rolar = vi.fn();
    alvo.scrollIntoView = rolar;
    const evento = new MouseEvent('click', { bubbles: true, cancelable: true });
    raiz.querySelector('nav a[href="#ligar-o-numero"]')!.dispatchEvent(evento);
    await new Promise((r) => setTimeout(r, 20));
    expect(evento.defaultPrevented).toBe(true);
    expect(rolar).toHaveBeenCalledTimes(1);
    expect(document.activeElement).toBe(alvo);
    expect(TestBed.inject(Router).url).toContain('#ligar-o-numero');
  });

  it('escolher no select faz o mesmo; a opção vazia não faz nada', async () => {
    const raiz = await abrir(GUIA);
    const alvo = raiz.querySelector<HTMLElement>('.docs__markdown [id="perguntas-e-respostas"]')!;
    const rolar = vi.fn();
    alvo.scrollIntoView = rolar;
    const select = raiz.querySelector<HTMLSelectElement>('#docs-ir-para')!;
    select.value = '';
    select.dispatchEvent(new Event('change'));
    expect(rolar).not.toHaveBeenCalled();
    select.value = 'perguntas-e-respostas';
    select.dispatchEvent(new Event('change'));
    await new Promise((r) => setTimeout(r, 20));
    expect(rolar).toHaveBeenCalledTimes(1);
    expect(document.activeElement).toBe(alvo);
    expect(TestBed.inject(Router).url).toContain('#perguntas-e-respostas');
  });

  it('âncora que não existe na página (id forjado no select) é ignorada sem lançar', async () => {
    const raiz = await abrir(GUIA);
    const select = raiz.querySelector<HTMLSelectElement>('#docs-ir-para')!;
    const opcao = document.createElement('option');
    opcao.value = 'id-que-nao-existe';
    opcao.text = 'fantasma';
    select.appendChild(opcao);
    select.value = opcao.value;
    expect(() => select.dispatchEvent(new Event('change'))).not.toThrow();
    const antes = TestBed.inject(Router).url;
    await new Promise((r) => setTimeout(r, 20));
    expect(TestBed.inject(Router).url).toBe(antes);
  });

  it('guia sem nenhum ## não desenha o sumário nem o select', async () => {
    const raiz = await abrir('# Só título\n\nTexto sem seções.\n');
    expect(raiz.querySelector('[data-sumario]')).toBeNull();
    expect(raiz.querySelector('#docs-ir-para')).toBeNull();
  });

  it('guia só com espaços não desenha o sumário', async () => {
    const raiz = await abrir('   \n');
    expect(raiz.querySelector('[data-sumario]')).toBeNull();
  });

  it('erro 500 ao carregar o guia não desenha o sumário', async () => {
    const raiz = await abrir((r) => r.flush({ detail: 'x' }, { status: 500, statusText: 'x' }));
    expect(raiz.querySelector('[data-sumario]')).toBeNull();
    expect(raiz.querySelector('#docs-ir-para')).toBeNull();
  });

  it('título com HTML/script no markdown vira texto no sumário', async () => {
    const raiz = await abrir('## <img src=x onerror=alert(1)> Perigo\n\n## <script>alert(1)</script>\n');
    expect(raiz.querySelector('nav[data-sumario] img, nav[data-sumario] script')).toBeNull();
  });

  it('títulos repetidos não derrubam a tela', async () => {
    const raiz = await abrir('## Passos\n\nA\n\n## Passos\n\nB\n');
    expect(raiz.querySelectorAll('nav[data-sumario] a').length).toBe(2);
  });

  it('título com sublinhado no meio ("WEBHOOK_SECRET"): o link do sumário acha o título renderizado', async () => {
    const raiz = await abrir('## Variável WEBHOOK_SECRET\n\nTexto.\n\n## Outro\n\nFim.\n');
    const link = raiz.querySelector<HTMLAnchorElement>('nav[data-sumario] a')!;
    const id = link.getAttribute('href')!.slice(1);
    expect(raiz.querySelector(`.docs__markdown [id="${id}"]`), `id do sumário "${id}" sem título correspondente`).not.toBeNull();
  });
});

describe('CA40.10 CSS: sumário a partir de 1024 px, select abaixo', () => {
  it('por padrão o sumário some e o select aparece; a partir de 64rem (1024 px) inverte', async () => {
    const css = await lerArquivo('src/app/docs/docs.page.css');
    const base = css.slice(0, css.indexOf('@media'));
    expect(base).toMatch(/\.docs__sumario\s*\{[^}]*display:\s*none/);
    expect(base).not.toMatch(/\.docs__sumario-select\s*\{[^}]*display:\s*none/);
    const m = /@media\s*\(min-width:\s*64rem\)\s*\{([\s\S]*)\}\s*$/.exec(css)!;
    expect(m, '@media (min-width: 64rem)').not.toBeNull();
    expect(m[1]).toMatch(/\.docs__sumario\s*\{[^}]*display:\s*block/);
    expect(m[1]).toMatch(/\.docs__sumario\s*\{[^}]*position:\s*sticky/);
    expect(m[1]).toMatch(/\.docs__sumario-select\s*\{[^}]*display:\s*none/);
  });

  it('o link do sumário tem alvo de pelo menos 24 px e quebra título comprido', async () => {
    const css = await lerArquivo('src/app/docs/docs.page.css');
    const bloco = /\.docs__sumario-link\s*\{([^}]*)\}/.exec(css)![1];
    expect(bloco).toMatch(/min-height:\s*1\.5rem/);
    expect(bloco).toMatch(/overflow-wrap:\s*anywhere/);
  });
});
