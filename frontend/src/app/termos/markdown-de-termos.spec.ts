// Spec U, U1 (D5): o conversor de markdown dos termos. Só estrutura, nunca HTML.
import { describe, expect, it } from 'vitest';
import { blocosDe, trechosDe } from './markdown-de-termos';

describe('markdown dos termos', () => {
  it('tabela: cabeçalho, separadora e linhas viram células com negrito; linha a menos completa com vazio', () => {
    const b = blocosDe(
      'Antes\n| Quem | Papel |\n|---|:--:|\n| **Visitante** | Controlador |\n| Equipe |\nDepois',
    );
    expect(b.map((x) => x.tipo)).toEqual(['paragrafo', 'tabela', 'paragrafo']);
    expect(b[1]).toEqual({
      tipo: 'tabela',
      cabecalho: [[{ tipo: 'texto', texto: 'Quem' }], [{ tipo: 'texto', texto: 'Papel' }]],
      linhas: [
        [[{ tipo: 'negrito', texto: 'Visitante' }], [{ tipo: 'texto', texto: 'Controlador' }]],
        [[{ tipo: 'texto', texto: 'Equipe' }], []],
      ],
    });
  });

  it('linhas com barra sem a separadora continuam texto', () => {
    expect(blocosDe('| só uma linha |').map((x) => x.tipo)).toEqual(['paragrafo']);
  });

  it('títulos, parágrafo com negrito e itálico, lista, citação e linha', () => {
    const b = blocosDe(
      '# T\n\n## 1. Uso\nTexto **forte** e *leve*\ncontinua.\n\n- a\n- b\n\n> 1. x\n> 2. y\n\n---\n*Fim*',
    );
    expect(b.map((x) => x.tipo)).toEqual([
      'titulo',
      'titulo',
      'paragrafo',
      'lista',
      'citacao',
      'linha',
      'paragrafo',
    ]);
    expect(b[2]).toEqual({
      tipo: 'paragrafo',
      trechos: [
        { tipo: 'texto', texto: 'Texto ' },
        { tipo: 'negrito', texto: 'forte' },
        { tipo: 'texto', texto: ' e ' },
        { tipo: 'italico', texto: 'leve' },
        { tipo: 'texto', texto: ' continua.' },
      ],
    });
    expect(b[3]).toMatchObject({ tipo: 'lista', itens: [[{ texto: 'a' }], [{ texto: 'b' }]] });
    expect(b[4]).toMatchObject({
      tipo: 'citacao',
      linhas: [[{ texto: '1. x' }], [{ texto: '2. y' }]],
    });
  });

  it('link do app, https e mailto viram link; o resto vira texto', () => {
    expect(trechosDe('[Termos](/termos/termos-de-uso)')).toEqual([
      { tipo: 'link', texto: 'Termos', href: '/termos/termos-de-uso', interno: true },
    ]);
    expect(trechosDe('[x](https://a.com.br/p)')[0]).toMatchObject({ tipo: 'link', interno: false });
    expect(trechosDe('[x](mailto:a@b.com)')[0]).toMatchObject({ tipo: 'link' });
    for (const ruim of ['javascript:void0', '//evil.com', 'data:text/html,x', 'http://a.com']) {
      expect(trechosDe(`[x](${ruim})`)).toEqual([{ tipo: 'texto', texto: 'x' }]);
    }
  });

  it('HTML no texto fica como texto (a tela nunca o interpreta)', () => {
    const b = blocosDe('<script>alert(1)</script> e <b>x</b> <img src=x onerror=y>');
    expect(b).toEqual([
      {
        tipo: 'paragrafo',
        trechos: [
          { tipo: 'texto', texto: '<script>alert(1)</script> e <b>x</b> <img src=x onerror=y>' },
        ],
      },
    ]);
  });
});
