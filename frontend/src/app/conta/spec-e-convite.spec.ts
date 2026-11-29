// Spec E (CAE.13): a tela do link do convite da Equipe. A pessoa escolhe a senha (as mesmas regras de sempre), o token sai da barra e vai por POST, e a sessão aberta leva ao painel;
// link ausente, vencido ou usado mostra "Peça um novo convite ao responsável". API simulada; dados sintéticos.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter, Router } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ConvitePage } from './convite.page';

let http: HttpTestingController;

function abrir(hash = '#t=' + 'A'.repeat(43)) {
  history.replaceState(null, '', '/admin/conta/convite' + hash);
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
  });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(ConvitePage);
  f.detectChanges();
  return f;
}

const digitar = (el: HTMLElement, seletor: string, valor: string) => {
  const campo = el.querySelector<HTMLInputElement>(seletor)!;
  campo.value = valor;
  campo.dispatchEvent(new Event('input'));
};

afterEach(() => {
  http.verify();
  localStorage.clear();
  history.replaceState(null, '', '/');
});

describe('CAE.13: a tela do link do convite', () => {
  it('tira o token da barra, manda token e senha por POST e leva ao painel com a sessão aberta', () => {
    const f = abrir();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    expect(location.hash).toBe('');
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#senha', 'a-senha-que-eu-escolhi-1');
    digitar(el, '#confirmar', 'a-senha-que-eu-escolhi-1');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/conta/convite/aceitar');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ token: 'A'.repeat(43), senha: 'a-senha-que-eu-escolhi-1' });
    r.flush({ token: 'tok', expira_em: new Date(Date.now() + 3_600_000).toISOString() });
    http.match('/api/eu').forEach((p) => p.flush({ tipo: 'usuario', id: 1, login: 'x', nome: 'x', trocar_senha: false, perfil: 'ATENDIMENTO', permissoes: {} }));
    expect(localStorage.getItem('assistente.token')).toBe('tok');
    expect(navegar).toHaveBeenCalledWith('/');
  });

  it('senha curta ou diferente da confirmação não envia nada', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#senha', 'curta');
    digitar(el, '#confirmar', 'curta');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('10 a 128');
    digitar(el, '#senha', 'senha-bem-longa-123');
    digitar(el, '#confirmar', 'senha-bem-longa-124');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('não são iguais');
    http.expectNone('/api/conta/convite/aceitar');
  });

  it('link vencido ou já usado (410) mostra o aviso com "Peça um novo convite ao responsável"', () => {
    const f = abrir('#t=' + 'B'.repeat(43));
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#senha', 'senha-bem-longa-123');
    digitar(el, '#confirmar', 'senha-bem-longa-123');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/conta/convite/aceitar').flush({ detail: 'link_vencido' }, { status: 410, statusText: 'Gone' });
    f.detectChanges();
    const aviso = el.querySelector('[data-link-vencido]');
    expect(aviso?.textContent).toContain('Link vencido ou já usado');
    expect(aviso?.textContent).toContain('Peça um novo convite ao responsável');
    expect(el.querySelector('form')).toBeNull();
  });

  it('sem token na barra mostra o link vencido direto e não pede senha', () => {
    const f = abrir('');
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-link-vencido]')?.textContent).toContain('Peça um novo convite ao responsável');
    expect(el.querySelector('form')).toBeNull();
  });

  it('o servidor recusando a senha (422) ou caindo mostra a frase certa e deixa tentar de novo', () => {
    const f = abrir();
    const el = f.nativeElement as HTMLElement;
    digitar(el, '#senha', 'senha-bem-longa-123');
    digitar(el, '#confirmar', 'senha-bem-longa-123');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/conta/convite/aceitar').flush({ detail: [] }, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Essa senha não serve');
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne('/api/conta/convite/aceitar').flush({}, { status: 500, statusText: 'Server Error' });
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('Tente de novo');
    expect(el.querySelector('form')).not.toBeNull();
  });
});
