// CA42.15: a resposta da assistente nunca leva imagem nem HTML cru ao DOM. Testa o HTML produzido pelo
// renderer (antes de qualquer inserção, quando o navegador começaria a buscar a URL), não o DOM depois.
import { TestBed } from '@angular/core/testing';
import { provideMarkdown } from 'ngx-markdown';
import { DocsMarkdown, htmlDaIA } from './docs-markdown';

const EVIL = 'http://evil';

const ATAQUES: [string, string][] = [
  ['imagem markdown', `![x](${EVIL}/a.png)`],
  ['imagem sem alt', `![](${EVIL}/?d=dados)`],
  ['img em linha', `texto <img src="${EVIL}/a.png"> fim`],
  ['crases desbalanceadas antes da imagem', `use \`aqui e depois ![x](${EVIL}/a.png)`],
  ['img dentro de ~~~', `~~~\n<img src="${EVIL}/a.png">\n~~~\n\n![x](${EVIL}/b.png)`],
  ['img em bloco de html', `<div>\n<img src="${EVIL}/a.png">\n</div>\n\nfim`],
  ['imagem de referencia', `![x][r]\n\n[r]: ${EVIL}/a.png`],
  ['picture e source', `<picture><source srcset="${EVIL}/a.png"><img src="${EVIL}/b.png"></picture>`],
  ['codigo indentado seguido de imagem', `    codigo\n\n![x](${EVIL}/a.png)`],
  ['imagem dentro de link', `[![x](${EVIL}/a.png)](${EVIL}/pagina)`],
  ['imagem com alt malicioso', `![x" onerror="y()](${EVIL}/a.png "t\\" onload=\\"z()")`],
  ['autolink, entidades e IMG maiusculo', `<${EVIL}/a> &lt;img src=${EVIL}&gt; <IMG SRC=${EVIL}/a.png>`],
  ['tag maiuscula sem fechar', `<IMG SRC=${EVIL}/a.png onerror=x()`],
  ['link com titulo malicioso', `[a](${EVIL}/p "x\\" onmouseover=\\"y()")`],
  ['unicode, emoji e bidi com imagem', `ação \u{1F600} ![ü](${EVIL}/\u{1F600}.png) ‮`],
  ['video, iframe e svg', `<video src="${EVIL}/v"></video><iframe src="${EVIL}"></iframe><svg onload="x()"></svg>`],
];

describe('CA42.15: markdown da assistente sem recursos externos', () => {
  for (const [nome, texto] of ATAQUES) {
    it(`renderer: ${nome}`, () => {
      const html = htmlDaIA(texto);
      // Nenhuma tag perigosa nem atributo de carga: só texto escapado
      expect(html).not.toMatch(/<(img|picture|source|video|audio|iframe|object|embed|svg|div)\b/i);
      const doc = new DOMParser().parseFromString(html, 'text/html');
      expect(doc.querySelectorAll('img, picture, source, video, iframe, svg, [src], [srcset], [onload], [onerror]').length).toBe(0);
    });
  }

  it('link ganha rel e target seguros', () => {
    const html = htmlDaIA(`[doc](${EVIL}/pagina)`);
    expect(html).toContain('rel="noopener noreferrer"');
    expect(html).toContain('target="_blank"');
  });

  it('o markdown comum continua (negrito e lista)', () => {
    const html = htmlDaIA('**timeout**\n\n- um\n- dois');
    expect(html).toContain('<strong>timeout</strong>');
    expect(html.match(/<li>/g)?.length).toBe(2);
  });

  it('componente com daIA: nenhum elemento com URL externa no DOM; sem daIA, o comportamento antigo', async () => {
    TestBed.configureTestingModule({ providers: [provideMarkdown()] });
    const f = TestBed.createComponent(DocsMarkdown);
    f.componentRef.setInput('texto', `![x](${EVIL}/a.png) <img src="${EVIL}/b.png"> [l](${EVIL}/c)`);
    f.componentRef.setInput('daIA', true);
    f.detectChanges();
    await f.whenStable();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelectorAll('img, picture, source').length).toBe(0);
    expect(Array.from(el.querySelectorAll('[src], [srcset]')).length).toBe(0);
    const a = el.querySelector('a')!;
    expect(a.getAttribute('rel')).toBe('noopener noreferrer');
    expect(a.getAttribute('target')).toBe('_blank');
    expect(el.textContent).toContain('x');
  });

  it('link com javascript: nao ganha href executavel no DOM', async () => {
    TestBed.configureTestingModule({ providers: [provideMarkdown()] });
    const f = TestBed.createComponent(DocsMarkdown);
    f.componentRef.setInput('texto', '[clique](javascript:alert(1))');
    f.componentRef.setInput('daIA', true);
    f.detectChanges();
    await f.whenStable();
    const a = (f.nativeElement as HTMLElement).querySelector('a');
    expect(a?.getAttribute('href') ?? '').not.toMatch(/^\s*javascript:/i);
  });

  it('atributos de ataque no HTML do renderer nao viram atributos reais', () => {
    for (const texto of [`![x" onerror="y()](${EVIL}/a.png)`, `[a](${EVIL}/p "x\\" onmouseover=\\"y()")`]) {
      const doc = new DOMParser().parseFromString(htmlDaIA(texto), 'text/html');
      expect(doc.querySelectorAll('[onerror], [onmouseover], [onload]').length).toBe(0);
    }
  });

  it('texto vazio e so espacos nao quebram', () => {
    expect(htmlDaIA('')).toBe('');
    expect(htmlDaIA('   \n  ').trim()).toBe('');
  });

  it('sem daIA (mensagens que nao sao da IA) o markdown segue normal, via ngx-markdown', async () => {
    TestBed.configureTestingModule({ providers: [provideMarkdown()] });
    const f = TestBed.createComponent(DocsMarkdown);
    f.componentRef.setInput('texto', '# Titulo\n\n**forte** e `codigo`\n\n- a\n- b\n\n[l](http://exemplo.example.com/x)');
    f.detectChanges();
    await f.whenStable();
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(f.componentInstance.daIA()).toBe(false);
    expect(el.querySelector('markdown')).not.toBeNull();
    expect(el.querySelector('h1')?.textContent).toBe('Titulo');
    expect(el.querySelector('strong')?.textContent).toBe('forte');
    expect(el.querySelector('code')?.textContent).toBe('codigo');
    expect(el.querySelectorAll('li').length).toBe(2);
    expect(el.querySelector('a')?.getAttribute('href')).toBe('http://exemplo.example.com/x');
  });
});
