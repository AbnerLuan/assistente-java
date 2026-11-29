// Spec H, CAH.2 e CAH.3 (tela): a lista de Atualizações por data, o filtro por público, o "O que fazer" em destaque, a etiqueta "Novo" e a marca de visto por membro no navegador. API simulada.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EuService } from '../core/eu.service';
import { master } from '../test/spec40';
import { AtualizacoesPage, dataDaAtualizacao } from './atualizacoes.page';
import { AtualizacoesService } from './atualizacoes.service';

let http: HttpTestingController;

const LISTA = {
  atualizacoes: [
    {
      data: '2026-11-29',
      titulo: 'Configuração por conversa',
      para: ['clientes'],
      linhas: ['Agora dá para desligar a IA numa conversa.', 'Fica na tela de Conversas.'],
      o_que_fazer: 'Avisar as clínicas que usam o WhatsApp para coisas pessoais.',
      pr: 93,
      numero: 3,
    },
    { data: '2026-11-28', titulo: 'Fila de cadastros', para: ['equipe'], linhas: ['A equipe aprova na tela Cadastros.'], o_que_fazer: null, pr: null, numero: 2 },
    { data: '2026-11-27', titulo: 'Para todos', para: ['clientes', 'equipe'], linhas: ['Uma linha.'], o_que_fazer: null, pr: 1, numero: 1 },
  ],
};

function configurar() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(EuService).eu.set(master());
}

function abrir(resposta: object = LISTA) {
  const f = TestBed.createComponent(AtualizacoesPage);
  f.detectChanges();
  http.expectOne('/api/equipe/atualizacoes').flush(resposta);
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const qa = (f: { nativeElement: HTMLElement }, s: string) => Array.from(f.nativeElement.querySelectorAll<HTMLElement>(s));
const titulos = (f: { nativeElement: HTMLElement }) => qa(f, '[data-atualizacao] [data-titulo]').map((e) => e.textContent!.trim());

beforeEach(() => {
  localStorage.clear();
  configurar();
});
afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('Spec H: tela Atualizações', () => {
  it('CAH.6: mostra "#N" antes do título, na ordem recebida, e o item tem id att-N', () => {
    const f = abrir();
    expect(qa(f, '[data-atualizacao] [data-numero]').map((e) => e.textContent!.trim())).toEqual(['#3', '#2', '#1']);
    expect(qa(f, '[data-atualizacao]').map((e) => e.id)).toEqual(['att-3', 'att-2', 'att-1']);
  });

  it('lista as entradas na ordem recebida, com a data legível, as linhas e o "O que fazer" em destaque', () => {
    const f = abrir();
    expect(titulos(f)).toEqual(['Configuração por conversa', 'Fila de cadastros', 'Para todos']);
    expect(qa(f, '[data-data]')[0].textContent).toContain('29/11/2026');
    expect(qa(f, '[data-atualizacao]')[0].querySelectorAll('[data-linha]').length).toBe(2);
    const destaque = qa(f, '[data-o-que-fazer]');
    expect(destaque.length).toBe(1);
    expect(destaque[0].textContent).toContain('O que fazer:');
    expect(destaque[0].textContent).toContain('Avisar as clínicas');
    expect(dataDaAtualizacao('2026-01-05')).toBe('05/01/2026');
  });

  it('o filtro mostra só as de clientes, só as da equipe ou todas (a de "clientes e equipe" entra nos dois)', () => {
    const f = abrir();
    q(f, '[data-filtro="clientes"]').click();
    f.detectChanges();
    expect(titulos(f)).toEqual(['Configuração por conversa', 'Para todos']);
    q(f, '[data-filtro="equipe"]').click();
    f.detectChanges();
    expect(titulos(f)).toEqual(['Fila de cadastros', 'Para todos']);
    q(f, '[data-filtro="todas"]').click();
    f.detectChanges();
    expect(titulos(f).length).toBe(3);
    expect(q(f, '[data-filtro="todas"]').getAttribute('aria-pressed')).toBe('true');
  });

  it('CAH.2: na primeira visita tudo é novo e fica com a etiqueta; ao abrir, o selo some e a visita seguinte não tem etiqueta', () => {
    const f = abrir();
    expect(qa(f, '[data-novo]').length).toBe(3);
    expect(TestBed.inject(AtualizacoesService).novas()).toBe(0);
    f.destroy();

    const g = abrir();
    expect(qa(g, '[data-novo]').length).toBe(0);
  });

  it('CAH.2: só as entradas depois da última visita são novas', () => {
    const servico = TestBed.inject(AtualizacoesService);
    servico.marcarComoVistas(LISTA.atualizacoes.slice(1) as never);
    const f = abrir();
    expect(qa(f, '[data-novo]').length).toBe(1);
    expect(qa(f, '[data-atualizacao]')[0].querySelector('[data-novo]')).not.toBeNull();
  });

  it('CAH.2: a marca de visto é por membro (outra chave no navegador)', () => {
    const servico = TestBed.inject(AtualizacoesService);
    servico.lista.set(LISTA.atualizacoes as never);
    expect(servico.novas()).toBe(3);
    servico.marcarComoVistas(LISTA.atualizacoes as never);
    expect(servico.novas()).toBe(0);
    const chaves = Object.keys(localStorage).filter((c) => c.startsWith('assistente.atualizacoes.vistas.'));
    expect(chaves.length).toBe(1);
    // outro membro no mesmo navegador, mesma lista: tudo novo de novo
    TestBed.inject(EuService).eu.set({ ...master(), tipo: 'usuario', id: 77, login: 'ju' });
    servico.acompanhar(false);
    servico.lista.set(LISTA.atualizacoes as never);
    expect(servico.novas()).toBe(3);
  });

  it('CAH.3: lista vazia mostra o estado vazio e erro de carga mostra "Tentar de novo"', () => {
    const f = abrir({ atualizacoes: [] });
    expect(q(f, '[data-vazia]')).not.toBeNull();
    f.destroy();

    const g = TestBed.createComponent(AtualizacoesPage);
    g.detectChanges();
    http.expectOne('/api/equipe/atualizacoes').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    g.detectChanges();
    expect(q(g, '[data-erro-carga]')).not.toBeNull();
    q(g, '[data-erro-carga] button').click();
    http.expectOne('/api/equipe/atualizacoes').flush(LISTA);
    g.detectChanges();
    expect(titulos(g).length).toBe(3);
  });
});
