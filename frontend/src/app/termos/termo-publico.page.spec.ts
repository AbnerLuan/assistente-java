// Spec U, U1 (CAU1.4): a tela pública de um termo. API simulada; texto sintético.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { authInterceptor } from '../core/auth.interceptor';
import { TermoPublicoPage } from './termo-publico.page';

let http: HttpTestingController;

const TEXTO =
  '# Política de privacidade — Deu Retorno\n\nVersão 2 · vigente desde 01/12/2026\n\n## 1. Quem somos\nTexto com **negrito** e [Termos de uso](/termos/termos-de-uso).\n\n- item <b>um</b>\n';

function abrir(params: Record<string, string>) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      {
        provide: ActivatedRoute,
        useValue: { paramMap: new BehaviorSubject(convertToParamMap(params)) },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(TermoPublicoPage);
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

afterEach(() => http.verify());

describe('Termo público (U1)', () => {
  it('CAU1.4: mostra título, versão, data e o texto, na moldura da marca, sem HTML do arquivo', () => {
    const { f, el } = abrir({ documento: 'privacidade', versao: '2' });
    http.expectOne('/api/conta/termos/privacidade/2').flush(TEXTO);
    f.detectChanges();
    expect(el.querySelector('.moldura.dr-tela')).not.toBeNull();
    expect(el.querySelector('[data-titulo]')?.textContent).toContain('Política de privacidade');
    expect(el.querySelector('[data-meta]')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Versão 2 · vigente desde 01/12/2026',
    );
    const texto = el.querySelector('[data-texto]')!;
    expect(texto.querySelector('h2')?.textContent).toContain('1. Quem somos');
    expect(texto.querySelector('strong')?.textContent).toBe('negrito');
    expect(texto.querySelector('a')?.getAttribute('href')).toBe('/termos/termos-de-uso');
    expect(texto.querySelector('li')?.textContent?.trim()).toBe('item <b>um</b>');
    expect(texto.querySelector('li b')).toBeNull();
  });

  it('desenha a tabela e não põe espaço entre o negrito e a pontuação', () => {
    const { f, el } = abrir({ documento: 'privacidade', versao: '2' });
    http
      .expectOne('/api/conta/termos/privacidade/2')
      .flush(
        [
          '# Política',
          '',
          'Como **Deu Retorno Ltda**, CNPJ.',
          '',
          '| Quem | Papel |',
          '|---|---|',
          '| Visitante | Controlador |',
        ].join('\n'),
      );
    f.detectChanges();
    const texto = el.querySelector('[data-texto]')!;
    expect(texto.querySelector('p')?.textContent).toContain('Deu Retorno Ltda, CNPJ.');
    const tabela = texto.querySelector('[data-tabela] table')!;
    expect([...tabela.querySelectorAll('th')].map((c) => c.textContent?.trim())).toEqual([
      'Quem',
      'Papel',
    ]);
    expect([...tabela.querySelectorAll('tbody td')].map((c) => c.textContent?.trim())).toEqual([
      'Visitante',
      'Controlador',
    ]);
    expect(texto.textContent).not.toContain('|');
  });

  it('sem versão na rota, lê a vigente da lista', () => {
    const { f, el } = abrir({ documento: 'privacidade' });
    http
      .expectOne('/api/conta/termos')
      .flush([
        {
          documento: 'privacidade',
          titulo: 'Política de privacidade',
          versao: '2',
          sha256: 'a',
          exige_novo_aceite: false,
        },
      ]);
    http.expectOne('/api/conta/termos/privacidade/2').flush(TEXTO);
    f.detectChanges();
    expect(el.querySelector('[data-meta]')?.textContent).toContain('Versão 2');
  });

  it('CAU1.4: documento ou versão inexistente mostra "Documento não encontrado"', () => {
    const a = abrir({ documento: 'privacidade', versao: '9' });
    http
      .expectOne('/api/conta/termos/privacidade/9')
      .flush('Not Found', { status: 404, statusText: 'Not Found' });
    a.f.detectChanges();
    expect(a.el.querySelector('[data-nao-encontrado]')?.textContent).toContain(
      'Documento não encontrado',
    );
    TestBed.resetTestingModule();
    const b = abrir({ documento: 'nao-existe' });
    http.expectOne('/api/conta/termos').flush([]);
    b.f.detectChanges();
    expect(b.el.querySelector('[data-nao-encontrado]')?.textContent).toContain(
      'Documento não encontrado',
    );
  });
});
