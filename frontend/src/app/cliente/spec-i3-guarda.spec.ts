// Spec I3: a tela "IA (avançado)" só abre na aba do "Ver como"; o usuário do cliente cai no Início.
import { TestBed } from '@angular/core/testing';
import { Router, UrlTree, provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from '../core/auth.service';
import { soNoVerComoGuard } from './so-no-ver-como.guard';

function rodar(): unknown {
  return TestBed.runInInjectionContext(() => soNoVerComoGuard({} as never, {} as never));
}

describe('Guarda da IA (avançado) (I3)', () => {
  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
  });

  afterEach(() => sessionStorage.clear());

  it('o usuário do cliente (fora do Ver como) vai para o Início', () => {
    const r = rodar();
    expect(r).toBeInstanceOf(UrlTree);
    expect(TestBed.inject(Router).serializeUrl(r as UrlTree)).toBe('/cliente');
  });

  it('na aba do Ver como a tela abre', () => {
    TestBed.inject(AuthService).entrarComAcesso('a.b.c');
    expect(rodar()).toBe(true);
  });
});
