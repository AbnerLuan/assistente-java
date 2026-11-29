// Spec T2, CAT2.10: a tela "Cores do painel" da equipe mostra as três paletas com prévia, grava pelo PUT /api/equipe/tema e aplica na hora. API simulada.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TemaService } from '../cliente/tema.service';
import { CoresDaEquipePage } from './cores-da-equipe.page';

let http: HttpTestingController;
const html = () => document.documentElement;

function abrir(gravado: string | null = 'deu-retorno') {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(CoresDaEquipePage);
  f.detectChanges();
  if (gravado) http.expectOne('/api/equipe/tema').flush({ tema: gravado });
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) =>
  f.nativeElement.querySelector<HTMLElement>(s)!;

beforeEach(() => html().removeAttribute('data-tema'));
afterEach(() => {
  http.verify();
  html().removeAttribute('data-tema');
});

describe('CAT2.10: Cores do painel da equipe', () => {
  it('mostra as três paletas com prévia e marca a gravada', () => {
    const f = abrir('deu-retorno-escuro');
    for (const id of ['deu-retorno', 'deu-retorno-escuro', 'otimiza']) {
      expect(q(f, `[data-tema-opcao="${id}"]`), id).not.toBeNull();
      expect(q(f, `[data-tema-previa="${id}"]`), id).not.toBeNull();
    }
    expect((q(f, '[data-tema-opcao="deu-retorno-escuro"]') as HTMLInputElement).checked).toBe(true);
    expect(q(f, '[data-salvar-cores]')).toBeNull();
  });

  it('CAK3.8: escolher já salva, sem botão: chama o PUT e aplica o tema na hora (casco da equipe aberto)', () => {
    const f = abrir();
    TestBed.inject(TemaService).aplicar('deu-retorno');
    (q(f, '[data-tema-opcao="otimiza"]') as HTMLInputElement).click();
    const r = http.expectOne('/api/equipe/tema');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ tema: 'otimiza' });
    r.flush({ tema: 'otimiza' });
    f.detectChanges();
    expect(html().getAttribute('data-tema')).toBe('otimiza');
    expect(q(f, '[data-salvo-cores]').textContent).toContain('Cores salvas');
  });

  it('erro do servidor aparece e o tema da tela não muda', () => {
    const f = abrir();
    TestBed.inject(TemaService).aplicar('deu-retorno');
    (q(f, '[data-tema-opcao="otimiza"]') as HTMLInputElement).click();
    f.detectChanges();
    http.expectOne('/api/equipe/tema').flush({ detail: 'x' }, { status: 422, statusText: 'x' });
    f.detectChanges();
    expect(q(f, '[data-erro="cores"]').textContent).toContain('três opções');
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    expect((q(f, '[data-tema-opcao="deu-retorno"]') as HTMLInputElement).checked).toBe(true);
  });
});
