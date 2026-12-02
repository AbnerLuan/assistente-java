// Spec AG4 (DG4.9, CAG4.16): a aba "Regras da agenda" de Configurações › IA. API simulada com HttpTestingController; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ConfiguracoesDaIaPage } from './configuracoes-da-ia.page';
import { RegrasDaAgendaAba } from './regras-da-agenda.aba';

const BASE = '/api/equipe/ia/regras-da-agenda';
let http: HttpTestingController;

const regras = (podePublicar: boolean, rascunho: { texto: string } | null = null) => ({
  publicada: { versao: 1, texto: '- Termine sempre com decidir.', publicado_em: '2026-12-01T10:00:00Z', publicado_por: null, motivo: 'Carga inicial: regras da agenda v1' },
  rascunho: rascunho && { ...rascunho, base_versao: 1, atualizado_em: '2026-12-01T11:00:00Z', atualizado_por: 'Ana' },
  pode_publicar: podePublicar,
  texto_max: 20000,
});

function abrir(podePublicar = true, rascunho: { texto: string } | null = null) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(RegrasDaAgendaAba);
  f.detectChanges();
  http.expectOne(BASE).flush(regras(podePublicar, rascunho));
  http.expectOne(`${BASE}/versoes`).flush([
    { versao: 2, publicado_em: '2026-12-02T12:00:00Z', publicado_por: 'Ana', motivo: 'segunda', tamanho: 10 },
    { versao: 1, publicado_em: '2026-12-01T10:00:00Z', publicado_por: null, motivo: 'carga', tamanho: 8 },
  ]);
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const clicar = (f: { nativeElement: HTMLElement; detectChanges(): void }, s: string) => {
  q(f, s).click();
  f.detectChanges();
};
function escrever(f: { detectChanges(): void }, el: HTMLElement, valor: string) {
  (el as HTMLInputElement).value = valor;
  el.dispatchEvent(new Event('input'));
  f.detectChanges();
}
afterEach(() => http.verify());

describe('CAG4.16 aba Regras da agenda', () => {
  it('mostra a versão publicada, o histórico e o texto no campo', () => {
    const f = abrir();
    expect(q(f, '#rag-titulo').textContent).toContain('versão 1');
    expect((q(f, '[data-texto]') as HTMLTextAreaElement).value).toBe('- Termine sempre com decidir.');
    expect(f.nativeElement.querySelectorAll('[data-versao]').length).toBe(2);
    expect(q(f, '[data-versao="2"] [data-voltar]')).not.toBeNull();
    expect(q(f, '[data-versao="1"] [data-voltar]')).toBeNull();
  });

  it('abre com o rascunho salvo e Salvar rascunho manda o texto com a versão de base', () => {
    const f = abrir(true, { texto: 'RASCUNHO' });
    expect((q(f, '[data-texto]') as HTMLTextAreaElement).value).toBe('RASCUNHO');
    expect(q(f, '[data-tem-rascunho]').textContent).toMatch(/por Ana\.$/);
    escrever(f, q(f, '[data-texto]'), 'RASCUNHO 2');
    clicar(f, '[data-salvar-rascunho]');
    const r = http.expectOne(`${BASE}/rascunho`);
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ texto: 'RASCUNHO 2', base_versao: 1 });
    r.flush(regras(true, { texto: 'RASCUNHO 2' }));
    f.detectChanges();
    expect(q(f, '[data-ok]').textContent).toContain('Rascunho salvo');
  });

  it('Ver prévia mostra os blocos que a IA recebe', () => {
    const f = abrir();
    clicar(f, '[data-ver-previa]');
    const r = http.expectOne(`${BASE}/previa`);
    expect(r.request.body).toEqual({ texto: '- Termine sempre com decidir.' });
    r.flush({ system: [{ type: 'text', text: 'Regras fixas' }, { type: 'text', text: '<regras_da_agenda>\n- x\n</regras_da_agenda>' }] });
    f.detectChanges();
    expect(q(f, '[data-previa]').textContent).toContain('<regras_da_agenda>');
  });

  it('Publicar exige o motivo e manda texto, motivo e a versão de base', () => {
    const f = abrir();
    escrever(f, q(f, '[data-texto]'), '- regra nova');
    clicar(f, '[data-publicar]');
    clicar(f, '[data-confirmar]');
    expect(q(f, '[data-erro-motivo]')).not.toBeNull();
    http.expectNone(`${BASE}/publicar`);
    escrever(f, q(f, '[data-motivo]'), 'ajuste de tom');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/publicar`);
    expect(r.request.body).toEqual({ texto: '- regra nova', motivo: 'ajuste de tom', base_versao: 1 });
    r.flush({ versao: 2 });
    http.expectOne(BASE).flush(regras(true));
    http.expectOne(`${BASE}/versoes`).flush([]);
    f.detectChanges();
    expect(q(f, '[data-ok]').textContent).toContain('publicadas');
  });

  it('o 409 de publicar vira a frase da equipe, não o código cru', () => {
    const f = abrir();
    escrever(f, q(f, '[data-texto]'), '- regra nova');
    clicar(f, '[data-publicar]');
    escrever(f, q(f, '[data-motivo]'), 'ajuste de tom');
    clicar(f, '[data-confirmar]');
    http.expectOne(`${BASE}/publicar`).flush({ detail: 'versao_mudou' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    const erro = q(f, '[data-erro]').textContent ?? '';
    expect(erro).toContain('Outra versão foi publicada');
    expect(erro).not.toContain('versao_mudou');
  });

  it('Voltar para esta versão pede motivo e chama o voltar da versão escolhida', () => {
    const f = abrir();
    clicar(f, '[data-versao="2"] [data-voltar]');
    escrever(f, q(f, '[data-motivo]'), 'a 2 piorou');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne(`${BASE}/versoes/2/voltar`);
    expect(r.request.body).toEqual({ motivo: 'a 2 piorou' });
    r.flush({ versao: 3 });
    http.expectOne(BASE).flush(regras(true));
    http.expectOne(`${BASE}/versoes`).flush([]);
  });

  it('quem não é administrador vê tudo e não vê gravar nem publicar', () => {
    const f = abrir(false);
    expect(q(f, '[data-somente-leitura]')).not.toBeNull();
    expect((q(f, '[data-texto]') as HTMLTextAreaElement).readOnly).toBe(true);
    for (const s of ['[data-salvar-rascunho]', '[data-publicar]', '[data-voltar]', '[data-descartar-rascunho]']) expect(q(f, s)).toBeNull();
    expect(q(f, '[data-ver-previa]')).not.toBeNull();
  });

  it('a aba aparece na tela Configurações da IA e abre sem pedir as regras fixas de novo', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ConfiguracoesDaIaPage);
    f.detectChanges();
    http.expectOne('/api/equipe/ia/regras-fixas').flush({ ...regras(true), publicada: { ...regras(true).publicada, versao: 1 } });
    http.expectOne('/api/equipe/ia/regras-fixas/versoes').flush([]);
    f.detectChanges();
    const aba = q(f, '[data-aba="agenda"]');
    expect(aba.textContent).toContain('Regras da agenda');
    aba.click();
    f.detectChanges();
    http.expectOne(BASE).flush(regras(true));
    http.expectOne(`${BASE}/versoes`).flush([]);
    f.detectChanges();
    expect(q(f, '[data-aba-agenda]')).not.toBeNull();
  });
});
