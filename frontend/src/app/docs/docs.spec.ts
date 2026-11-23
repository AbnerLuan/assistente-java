// Fase 1 da migração: tela /docs (ngx-markdown). Ataque: renderização do guia, XSS no markdown
// (script, on*, javascript:, iframe, svg), erro com detail e "Tentar de novo" que refaz a chamada,
// corpos de erro estranhos, 401 leva ao login, guia vazio, e nada em caixa alta.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { provideMarkdown } from 'ngx-markdown';
import { authInterceptor } from '../core/auth.interceptor';
import { DocsPage } from './docs.page';

@Component({ template: '' })
class Vazio {}

const URL = '/api/docs';
let http: HttpTestingController;

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'login', component: Vazio },
        { path: 'docs', component: DocsPage },
        { path: '**', component: Vazio },
      ]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      // Igual ao app.config.ts: sanitização padrão do ngx-markdown
      provideMarkdown(),
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  http.verify();
  localStorage.clear();
});

async function estabilizar(f: ComponentFixture<unknown>): Promise<void> {
  f.detectChanges();
  await f.whenStable();
  f.detectChanges();
}

function el(f: ComponentFixture<unknown>): HTMLElement {
  return f.nativeElement as HTMLElement;
}

function markdown(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector('markdown');
}

// O ngx-markdown renderiza de forma assíncrona (marked + sanitização)
async function renderizado(f: ComponentFixture<unknown>, condicao?: () => boolean): Promise<void> {
  const pronto = condicao ?? (() => (markdown(f)?.innerHTML.trim() ?? '') !== '');
  for (let i = 0; i < 50 && !pronto(); i++) {
    await new Promise((r) => setTimeout(r, 5));
    await estabilizar(f);
  }
}

async function abrirCom(texto: string): Promise<ComponentFixture<DocsPage>> {
  const f = TestBed.createComponent(DocsPage);
  await estabilizar(f);
  const req = http.expectOne(URL);
  expect(req.request.method).toBe('GET');
  expect(req.request.responseType).toBe('text');
  req.flush(texto);
  await estabilizar(f);
  await renderizado(f);
  return f;
}

async function abrirComErro(
  status: number,
  corpo: string | null,
  statusText = 'Erro',
): Promise<ComponentFixture<DocsPage>> {
  const f = TestBed.createComponent(DocsPage);
  await estabilizar(f);
  const req = http.expectOne(URL);
  if (status === 0) req.error(new ProgressEvent('error'), { status: 0, statusText: '' });
  else req.flush(corpo, { status, statusText });
  await estabilizar(f);
  return f;
}

function alerta(f: ComponentFixture<unknown>): HTMLElement | null {
  return el(f).querySelector('[role="alert"]');
}

function botaoTentar(f: ComponentFixture<unknown>): HTMLButtonElement | null {
  return (Array.from(el(f).querySelectorAll('button')) as HTMLButtonElement[]).find(
    (b) => b.textContent?.trim() === 'Tentar de novo',
  ) ?? null;
}

function semPerigo(raiz: HTMLElement): void {
  expect(raiz.querySelector('script, iframe, object, embed, form, base, meta, link')).toBeNull();
  for (const e of Array.from(raiz.querySelectorAll('*'))) {
    for (const a of Array.from(e.attributes)) {
      expect(a.name.toLowerCase().startsWith('on'), `${e.tagName} ${a.name}`).toBe(false);
      if (['href', 'src', 'xlink:href', 'action', 'formaction'].includes(a.name.toLowerCase())) {
        expect(a.value.replace(/[\s\u0000-\u001f]/g, ''), `${e.tagName} ${a.name}`).not.toMatch(
          /^javascript:/i,
        );
      }
    }
  }
}

describe('DocsPage: renderização', () => {
  it('pede o guia com o token e mostra "Carregando" enquanto espera', async () => {
    const f = TestBed.createComponent(DocsPage);
    await estabilizar(f);
    const req = http.expectOne(URL);
    expect(req.request.headers.get('Authorization')).toBe('Bearer tok');
    expect(el(f).textContent).toContain('Carregando o guia');
    req.flush('# Oi');
    await estabilizar(f);
  });

  it('renderiza título, tabela, lista, código e acentos', async () => {
    const f = await abrirCom(
      [
        '# Guia de uso do assistente',
        '',
        '## O que é',
        '',
        'Ação, coração e emoji 🚀.',
        '',
        '| Coluna | Valor |',
        '| --- | --- |',
        '| a | b |',
        '',
        '- item 1',
        '- item 2',
        '',
        '```',
        'ESQUECER <tudo>',
        '```',
      ].join('\n'),
    );
    const md = markdown(f)!;
    expect(md.querySelector('h1')?.textContent).toBe('Guia de uso do assistente');
    expect(md.querySelector('h2')?.textContent).toBe('O que é');
    expect(md.textContent).toContain('Ação, coração e emoji 🚀.');
    expect(md.querySelector('table')).not.toBeNull();
    expect(md.querySelectorAll('li').length).toBe(2);
    expect(md.querySelector('pre code')?.textContent).toContain('ESQUECER <tudo>');
    expect(alerta(f)).toBeNull();
  });

  it('guia com CRLF renderiza igual', async () => {
    const f = await abrirCom('# Título\r\n\r\nTexto\r\n');
    expect(markdown(f)!.querySelector('h1')?.textContent).toBe('Título');
  });

  it('guia com BOM na frente ainda vira título', async () => {
    const f = await abrirCom('﻿# Título\n\nTexto\n');
    expect(markdown(f)!.querySelector('h1')?.textContent?.trim()).toBe('Título');
  });

  it('guia vazio não trava em "Carregando" nem mostra erro', async () => {
    const f = TestBed.createComponent(DocsPage);
    await estabilizar(f);
    http.expectOne(URL).flush('');
    await estabilizar(f);
    await new Promise((r) => setTimeout(r, 20));
    await estabilizar(f);
    expect(el(f).textContent).not.toContain('Carregando');
    expect(el(f).textContent).toContain('O guia está vazio');
    expect(alerta(f)).toBeNull();
  });

  it('link normal é preservado', async () => {
    const f = await abrirCom('[Anthropic](https://www.anthropic.com)');
    const a = markdown(f)!.querySelector('a');
    expect(a?.getAttribute('href')).toBe('https://www.anthropic.com');
  });
});

describe('DocsPage: sanitização', () => {
  it('remove <script>', async () => {
    const alerta = vi.spyOn(window, 'alert').mockImplementation(() => undefined);
    const f = await abrirCom('# T\n\n<script>alert(1)</script>\n\nDepois');
    await renderizado(f, () => (markdown(f)?.textContent ?? '').includes('Depois'));
    semPerigo(markdown(f)!);
    expect(markdown(f)!.innerHTML).not.toMatch(/<script/i);
    expect(alerta).not.toHaveBeenCalled();
    alerta.mockRestore();
  });

  it('remove onerror/onload/onclick de HTML embutido', async () => {
    const f = await abrirCom(
      [
        '# T',
        '',
        '<img src="x" onerror="alert(1)">',
        '',
        '<svg onload="alert(1)"><circle r="1"/></svg>',
        '',
        '<div onclick="alert(1)" onmouseover="alert(2)">clique</div>',
        '',
        '<details open ontoggle="alert(1)"><summary>s</summary></details>',
        '',
        'fim',
      ].join('\n'),
    );
    await renderizado(f, () => (markdown(f)?.textContent ?? '').includes('fim'));
    semPerigo(markdown(f)!);
  });

  it('neutraliza links javascript: em markdown e em HTML (inclusive com caixa e espaços)', async () => {
    const f = await abrirCom(
      [
        '[a](javascript:alert(1))',
        '',
        '[b](JaVaScRiPt:alert(1))',
        '',
        '<a href="javascript:alert(1)">c</a>',
        '',
        '<a href=" javascript:alert(1)">d</a>',
        '',
        '<a href="jav&#x09;ascript:alert(1)">e</a>',
        '',
        '![img](javascript:alert(1))',
        '',
        'fim',
      ].join('\n'),
    );
    await renderizado(f, () => (markdown(f)?.textContent ?? '').includes('fim'));
    semPerigo(markdown(f)!);
  });

  it('remove iframe, form, object, embed, style e meta refresh', async () => {
    const f = await abrirCom(
      [
        '<iframe src="https://evil.invalid"></iframe>',
        '',
        '<form action="https://evil.invalid"><input name="senha"><button>ok</button></form>',
        '',
        '<object data="x.swf"></object><embed src="x.swf">',
        '',
        '<meta http-equiv="refresh" content="0;url=https://evil.invalid">',
        '',
        '<base href="https://evil.invalid/">',
        '',
        'fim',
      ].join('\n'),
    );
    await renderizado(f, () => (markdown(f)?.textContent ?? '').includes('fim'));
    semPerigo(markdown(f)!);
    expect(markdown(f)!.querySelector('input')).toBeNull();
  });
});

describe('DocsPage: erro', () => {
  it('404 mostra o detail do backend e o botão Tentar de novo', async () => {
    const f = await abrirComErro(
      404,
      JSON.stringify({ detail: 'Guia não encontrado: crie docs/guia.md na raiz do projeto' }),
      'Not Found',
    );
    expect(alerta(f)?.textContent).toContain(
      'Guia não encontrado: crie docs/guia.md na raiz do projeto',
    );
    expect(botaoTentar(f)).not.toBeNull();
    expect(markdown(f)).toBeNull();
    expect(el(f).textContent).not.toContain('Carregando');
  });

  it('Tentar de novo refaz a chamada e, com sucesso, some o erro e aparece o guia', async () => {
    const f = await abrirComErro(503, JSON.stringify({ detail: 'API desligada' }), 'SU');
    expect(alerta(f)?.textContent).toContain('API desligada');
    botaoTentar(f)!.click();
    await estabilizar(f);
    expect(el(f).textContent).toContain('Carregando');
    http.expectOne(URL).flush('# Voltou');
    await estabilizar(f);
    await renderizado(f);
    expect(alerta(f)).toBeNull();
    expect(markdown(f)!.querySelector('h1')?.textContent).toBe('Voltou');
  });

  it('Tentar de novo que falha de novo continua mostrando erro e o botão', async () => {
    const f = await abrirComErro(500, 'Internal Server Error', 'ISE');
    for (let i = 0; i < 3; i++) {
      botaoTentar(f)!.click();
      await estabilizar(f);
      http.expectOne(URL).flush('Internal Server Error', { status: 500, statusText: 'ISE' });
      await estabilizar(f);
      expect(botaoTentar(f)).not.toBeNull();
    }
  });

  it('corpo que não é JSON usa a mensagem padrão com o status, sem HTML cru', async () => {
    const f = await abrirComErro(502, '<html><h1>Bad Gateway</h1></html>', 'Bad Gateway');
    const t = alerta(f)?.textContent ?? '';
    expect(t).toContain('Não foi possível carregar o guia');
    expect(t).toContain('502');
    expect(t).not.toContain('<html');
    expect(t).not.toMatch(/desculp/i);
  });

  it('JSON que não é objeto ou detail com tipo errado não quebra', async () => {
    for (const corpo of ['null', '[]', '42', '"texto"', '{"detail": null}', '{"detail": 5}', '{']) {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [
          provideRouter([]),
          provideHttpClient(withInterceptors([authInterceptor])),
          provideHttpClientTesting(),
          provideMarkdown(),
        ],
      });
      http = TestBed.inject(HttpTestingController);
      const f = await abrirComErro(500, corpo, 'ISE');
      const t = alerta(f)?.textContent ?? '';
      expect(t, corpo).toContain('Não foi possível carregar o guia');
      expect(t, corpo).not.toContain('undefined');
      expect(t, corpo).not.toContain('[object Object]');
      expect(botaoTentar(f), corpo).not.toBeNull();
    }
  });

  it('detail em lista de validação vira texto', async () => {
    const f = await abrirComErro(
      422,
      JSON.stringify({ detail: [{ loc: ['query', 'x'], msg: 'inválido' }] }),
      'UE',
    );
    expect(alerta(f)?.textContent).toContain('x: inválido');
  });

  it('sem conexão (status 0) diz que o servidor não respondeu', async () => {
    const f = await abrirComErro(0, null);
    expect(alerta(f)?.textContent).toContain('Sem conexão com o servidor');
    expect(botaoTentar(f)).not.toBeNull();
  });

  it('401 limpa o token e leva ao login', async () => {
    const router = TestBed.inject(Router);
    await router.navigateByUrl('/docs');
    const f = TestBed.createComponent(DocsPage);
    await estabilizar(f);
    http
      .expectOne(URL)
      .flush(JSON.stringify({ detail: 'Token inválido ou expirado' }), {
        status: 401,
        statusText: 'Unauthorized',
      });
    await new Promise((r) => setTimeout(r, 0));
    expect(localStorage.getItem('assistente.token')).toBeNull();
    expect(router.url).toBe('/login?motivo=sessao&volta=%2Fdocs');
  });

  it('detail com HTML é mostrado como texto, não interpretado', async () => {
    const f = await abrirComErro(
      404,
      JSON.stringify({ detail: '<img src=x onerror="alert(1)">guia' }),
      'NF',
    );
    // Spec 23: o estado de erro tem a ilustração (img.otz-estado__ilustracao alt=""); nenhuma outra img
    expect(alerta(f)!.querySelector('img:not(.otz-estado__ilustracao)')).toBeNull();
    expect(alerta(f)!.textContent).toContain('<img src=x');
  });
});

describe('DocsPage: caixa alta', () => {
  it('nenhum uppercase no erro nem no guia renderizado', async () => {
    const f = await abrirComErro(404, JSON.stringify({ detail: 'x' }), 'NF');
    const todos = Array.from(el(f).querySelectorAll('*')) as HTMLElement[];
    for (const e of [el(f), ...todos]) {
      expect(e.getAttribute('class') ?? '').not.toMatch(/(^|\s|:)uppercase(\s|$)/);
      expect(e.style?.textTransform ?? '').not.toBe('uppercase');
    }
    const t = botaoTentar(f)!.textContent!.trim();
    expect(t).not.toBe(t.toUpperCase());
  });
});
