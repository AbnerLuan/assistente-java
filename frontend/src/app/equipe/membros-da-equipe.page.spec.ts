// Spec I2, CAI2.5: a tela "Membros da equipe" (só o dono): lista os membros com a chave "Pode publicar a IA", liga e desliga com motivo e mostra o 403 "administrador" a quem não é o dono.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { MembrosDaEquipePage } from './membros-da-equipe.page';

let http: HttpTestingController;

const DONO = { id: 1, login: 'dono', nome: 'Administrador', papel: 'dono', publicar_ia: false, motivo: null, por: null, em: null };
const JU = { id: 2, login: 'ju', nome: 'Ju', papel: 'equipe', publicar_ia: false, motivo: null, por: null, em: null };

function abrir(lista: unknown[] | null = [DONO, JU]) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(MembrosDaEquipePage);
  f.detectChanges();
  const r = http.expectOne('/api/equipe/membros');
  if (lista) r.flush(lista);
  else r.flush({ detail: 'administrador' }, { status: 403, statusText: 'Forbidden' });
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const digitar = (f: { nativeElement: HTMLElement }, s: string, v: string) => {
  const el = q(f, s) as HTMLInputElement;
  el.value = v;
  el.dispatchEvent(new Event('input'));
};

afterEach(() => http.verify());

describe('CAI2.5: Membros da equipe', () => {
  it('lista os membros: o dono sem chave ("publica sempre") e o membro com a chave desligada por padrão', () => {
    const f = abrir();
    expect(q(f, '[data-membro="dono"] [data-dono]').textContent).toContain('publica sempre');
    expect(q(f, '[data-membro="dono"] [data-alternar]')).toBeNull();
    expect(q(f, '[data-membro="ju"] [data-estado]').textContent).toContain('Pode publicar a IA: não');
    expect(q(f, '[data-membro="ju"] [data-alternar]').textContent).toContain('Ligar');
  });

  it('ligar pede o motivo, chama o PUT com ligada e motivo e mostra quem e quando', () => {
    const f = abrir();
    q(f, '[data-membro="ju"] [data-alternar]').click();
    f.detectChanges();
    q(f, '[data-confirmar]').click();
    f.detectChanges();
    expect(q(f, '[data-erro-motivo]')).not.toBeNull();
    http.expectNone('/api/equipe/membros/2/publicar-ia');
    digitar(f, '[data-motivo]', 'Ela cuida dos modelos');
    q(f, '[data-confirmar]').click();
    const r = http.expectOne('/api/equipe/membros/2/publicar-ia');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ ligada: true, motivo: 'Ela cuida dos modelos' });
    r.flush({ ...JU, publicar_ia: true, motivo: 'Ela cuida dos modelos', por: 'Administrador', em: '2026-11-29T12:00:00Z' });
    f.detectChanges();
    expect(q(f, '[data-confirmacao]')).toBeNull();
    expect(q(f, '[data-ok]').textContent).toContain('Ju agora pode publicar a IA');
    const estado = q(f, '[data-membro="ju"] [data-estado]').textContent!;
    expect(estado).toContain('Pode publicar a IA: sim');
    expect(estado).toContain('por Administrador');
    expect(q(f, '[data-membro="ju"] [data-alternar]').textContent).toContain('Desligar');
  });

  it('desligar também pede motivo e manda ligada false', () => {
    const f = abrir([DONO, { ...JU, publicar_ia: true }]);
    q(f, '[data-membro="ju"] [data-alternar]').click();
    f.detectChanges();
    digitar(f, '[data-motivo]', 'Saiu da função');
    q(f, '[data-confirmar]').click();
    const r = http.expectOne('/api/equipe/membros/2/publicar-ia');
    expect(r.request.body).toEqual({ ligada: false, motivo: 'Saiu da função' });
    r.flush({ ...JU, publicar_ia: false });
    f.detectChanges();
    expect(q(f, '[data-ok]').textContent).toContain('não publica mais');
  });

  it('quem não é o dono recebe 403 administrador e vê a frase, sem lista', () => {
    const f = abrir(null);
    expect(q(f, '[data-erro]').textContent).toContain('Só o dono da equipe');
    expect(q(f, '[data-membro]')).toBeNull();
    expect(q(f, '[data-vazio]')).toBeNull();
  });
});
