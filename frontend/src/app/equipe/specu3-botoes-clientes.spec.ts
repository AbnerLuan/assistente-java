// Spec U3, D12: "Novo cliente" e "Registrar aceite" viram botões no cabeçalho da tela de Clientes (saíram do menu). API simulada; sem dados reais.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ClientesPage } from './clientes.page';

describe('Clientes: botões da equipe', () => {
  it('o cabeçalho tem "Novo cliente" e "Registrar aceite", cada um na rota que já existe', async () => {
    localStorage.clear();
    localStorage.setItem('assistente.token', 'tok');
    localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()],
    });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.expectOne((r) => r.url === '/api/equipe/suporte/clientes').flush([]);
    await f.whenStable();
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const novo = el.querySelector<HTMLAnchorElement>('header [data-novo-cliente]')!;
    const aceite = el.querySelector<HTMLAnchorElement>('header [data-registrar-aceite]')!;
    expect(novo.textContent!.trim()).toBe('Novo cliente');
    expect(novo.getAttribute('href')).toBe('/equipe/clientes/novo');
    expect(aceite.textContent!.trim()).toBe('Registrar aceite');
    expect(aceite.getAttribute('href')).toBe('/equipe/clientes/aceite');
    // Spec U14: a lista pede também a contagem de bases em bloco único; estas specs não a exercitam
    http.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
    http.verify();
    localStorage.clear();
  });
});
