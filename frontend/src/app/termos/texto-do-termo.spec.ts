// Q3, M1: o separador do cabeçalho e o componente do texto, que o painel e a leitura pública usam.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Bloco, separarCabecalho } from './markdown-de-termos';
import { TextoDoTermo } from './texto-do-termo';

describe('separarCabecalho', () => {
  it('tira o título e a linha "Versão", e devolve o título, a data e o resto em blocos', () => {
    const r = separarCabecalho('# Termo X\n\nVersão 2 · 25/11/2026\n\n## 1. Primeiro\n\nTexto **forte**.');
    expect(r.titulo).toBe('Termo X');
    expect(r.data).toBe('25/11/2026');
    expect(r.blocos.map((b) => b.tipo)).toEqual(['titulo', 'paragrafo']);
  });

  it('sem cabeçalho, devolve tudo como texto', () => {
    const r = separarCabecalho('Só um parágrafo.');
    expect(r.titulo).toBeNull();
    expect(r.data).toBeNull();
    expect(r.blocos).toHaveLength(1);
  });
});

@Component({ imports: [TextoDoTermo], template: '<app-texto-do-termo [blocos]="blocos" />' })
class Hospedeiro {
  blocos: Bloco[] = separarCabecalho('## Título\n\n- um\n- dois\n\n<script>x</script> e **negrito**').blocos;
}

describe('TextoDoTermo', () => {
  it('desenha os blocos como elementos e o HTML do texto fica como texto', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const f = TestBed.createComponent(Hospedeiro);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const raiz = el.querySelector('app-texto-do-termo')!;
    expect(raiz.hasAttribute('data-texto')).toBe(true);
    expect(raiz.querySelector('h2')?.textContent).toContain('Título');
    expect(raiz.querySelectorAll('li')).toHaveLength(2);
    expect(raiz.querySelector('strong')?.textContent).toBe('negrito');
    expect(raiz.querySelector('script')).toBeNull();
    expect(raiz.textContent).toContain('<script>x</script>');
  });
});
