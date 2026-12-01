// Spec U, CAU2.1 e CAU2.2: a marca por perfil (nome, título da aba e troca dos ícones). API simulada.
import { TestBed } from '@angular/core/testing';
import { DOCUMENT } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ARQUIVO_EXISTE, MarcaService, nomeDaMarca } from './marca.service';

function preparar(existentes: string[]) {
  const consultados: string[] = [];
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(),
      provideHttpClientTesting(),
      {
        provide: ARQUIVO_EXISTE,
        useValue: (url: string) => {
          consultados.push(url);
          return Promise.resolve(existentes.includes(url));
        },
      },
    ],
  });
  const doc = TestBed.inject(DOCUMENT);
  doc.title = 'Assistente - Painel';
  doc.head.querySelectorAll('link[data-teste]').forEach((l) => l.remove());
  for (const [rel, tipo, href] of [
    ['icon', 'image/svg+xml', 'favicon.svg'],
    ['icon', 'image/x-icon', 'favicon.ico'],
    ['apple-touch-icon', '', 'apple-touch-icon.png'],
  ]) {
    const l = doc.createElement('link');
    l.setAttribute('data-teste', '');
    l.rel = rel;
    if (tipo) l.type = tipo;
    l.setAttribute('href', href);
    doc.head.appendChild(l);
  }
  return { doc, http: TestBed.inject(HttpTestingController), marca: TestBed.inject(MarcaService), consultados };
}
const href = (doc: Document, seletor: string) => doc.head.querySelector(`link[data-teste]${seletor}`)?.getAttribute('href');
const ICONES = ['marca/favicon.svg', 'marca/favicon.ico', 'marca/apple-touch-icon.png'];

afterEach(() => {
  document.head.querySelectorAll('link[data-teste]').forEach((l) => l.remove());
  document.title = '';
});

describe('CAU2.1 marca por perfil', () => {
  it('o nome é Deu Retorno só no ATENDIMENTO', () => {
    expect(nomeDaMarca('ATENDIMENTO')).toBe('Deu Retorno');
    expect(nomeDaMarca('PESSOAL')).toBe('Assistente');
    expect(nomeDaMarca(null)).toBe('Assistente');
  });

  it('config respondeu (ATENDIMENTO): nome Deu Retorno; o título da aba não é dele (é do TituloDaPagina)', () => {
    const { doc, http, marca } = preparar([]);
    expect(marca.nome()).toBe('Assistente');
    marca.iniciar();
    http.expectOne('/api/conta/config').flush({ cadastro_aberto: true, google: false, email: true });
    expect(marca.perfil()).toBe('ATENDIMENTO');
    expect(marca.nome()).toBe('Deu Retorno');
    expect(doc.title).not.toContain('Tela');
  });

  it('config 404 (PESSOAL): nada muda, nem o título nem os ícones', async () => {
    const { doc, http, marca, consultados } = preparar(ICONES);
    marca.iniciar();
    http.expectOne('/api/conta/config').flush({}, { status: 404, statusText: 'Not Found' });
    await Promise.resolve();
    expect(marca.perfil()).toBe('PESSOAL');
    expect(marca.nome()).toBe('Assistente');
    expect(doc.title).toBe('Assistente - Painel');
    expect(consultados).toEqual([]);
    expect(href(doc, '[type="image/svg+xml"]')).toBe('favicon.svg');
  });
});

describe('CAU2.2 favicon por perfil', () => {
  it('com os arquivos da marca no repo, o ATENDIMENTO troca os três ícones', async () => {
    const { doc, marca } = preparar(ICONES);
    marca.definir('ATENDIMENTO');
    await new Promise((r) => setTimeout(r));
    expect(href(doc, '[type="image/svg+xml"]')).toBe('marca/favicon.svg');
    expect(href(doc, '[type="image/x-icon"]')).toBe('marca/favicon.ico');
    expect(href(doc, '[rel="apple-touch-icon"]')).toBe('marca/apple-touch-icon.png');
  });

  it('sem os arquivos, o ícone de antes continua', async () => {
    const { doc, marca } = preparar([]);
    marca.definir('ATENDIMENTO');
    await new Promise((r) => setTimeout(r));
    expect(href(doc, '[type="image/svg+xml"]')).toBe('favicon.svg');
    expect(href(doc, '[type="image/x-icon"]')).toBe('favicon.ico');
    expect(href(doc, '[rel="apple-touch-icon"]')).toBe('apple-touch-icon.png');
  });

  it('troca só o que existe', async () => {
    const { doc, marca } = preparar(['marca/favicon.svg']);
    marca.definir('ATENDIMENTO');
    await new Promise((r) => setTimeout(r));
    expect(href(doc, '[type="image/svg+xml"]')).toBe('marca/favicon.svg');
    expect(href(doc, '[type="image/x-icon"]')).toBe('favicon.ico');
  });
});

describe('CAU5.22.6 ATENDIMENTO conhecido pelo <html>', () => {
  afterEach(() => document.documentElement.removeAttribute('data-perfil'));

  it('com data-perfil, o /api/conta/config em erro não desfaz o perfil e os ícones da marca trocam mesmo assim', async () => {
    document.documentElement.setAttribute('data-perfil', 'ATENDIMENTO');
    const { doc, http, marca } = preparar(ICONES);
    expect(marca.perfil()).toBe('ATENDIMENTO');
    marca.iniciar();
    http.expectOne('/api/conta/config').flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await new Promise((r) => setTimeout(r));
    expect(marca.perfil()).toBe('ATENDIMENTO');
    expect(href(doc, '[type="image/svg+xml"]')).toBe('marca/favicon.svg');
  });
});
