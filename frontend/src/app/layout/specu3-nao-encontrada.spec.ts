// Spec U3, D11 e CAU3.7: endereço inexistente mostra "Página não encontrada" com o botão para o início, e as rotas curinga do app (casco da operação e painel do
// cliente) apontam para essa tela. Sem rede.
import { Component } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { MarcaService } from '../core/marca.service';
import { TestBed } from '@angular/core/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { routes } from '../app.routes';
import { NaoEncontradaPage } from './nao-encontrada.page';
import { NaoEncontradaPublicaPage } from './nao-encontrada-publica.page';

@Component({ template: '<p>inicio</p>' })
class Inicio {}

const el = (h: RouterTestingHarness) => h.routeNativeElement as HTMLElement;

async function abrir(data?: Record<string, unknown>) {
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: NaoEncontradaPage, ...(data ? { data } : {}) }])],
  });
  const h = await RouterTestingHarness.create();
  await h.navigateByUrl('/nada/aqui');
  return h;
}

describe('CAU3.7 página não encontrada', () => {
  it('mostra o título e o botão "Ir para o início", que leva a "/" (a tela inicial por perfil)', async () => {
    const h = await abrir();
    expect(el(h).querySelector('h1')!.textContent!.trim()).toBe('Página não encontrada');
    const botao = el(h).querySelector<HTMLAnchorElement>('[data-ir-para-o-inicio]')!;
    expect(botao.textContent!.trim()).toBe('Ir para o início');
    expect(botao.getAttribute('href')).toBe('/');
  });

  it('o painel do cliente passa o Início dele', async () => {
    const h = await abrir({ inicio: '/cliente' });
    expect(el(h).querySelector('[data-ir-para-o-inicio]')!.getAttribute('href')).toBe('/cliente');
  });

  it('o botão navega para o início e sai da tela de não encontrada', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: '', pathMatch: 'full', component: Inicio },
          { path: '**', component: NaoEncontradaPage },
        ]),
      ],
    });
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/nada');
    el(h).querySelector<HTMLAnchorElement>('[data-ir-para-o-inicio]')!.click();
    await h.fixture.whenStable();
    expect(TestBed.inject(Router).url).toBe('/');
  });
});

describe('CAU3.7 as curingas do app', () => {
  const curingas = (rs: Route[]): Route[] => rs.flatMap((r) => [...(r.path === '**' ? [r] : []), ...curingas(r.children ?? [])]);

  it('as curingas (operação, cliente e a pública, de quem está sem sessão) abrem a página não encontrada e nenhuma redireciona em silêncio', async () => {
    const lista = curingas(routes);
    expect(lista).toHaveLength(3);
    for (const r of lista) {
      expect(r.redirectTo).toBeUndefined();
      expect(r.canActivate ?? []).toEqual([]);
      expect(r.title).toBe('Página não encontrada');
      // a curinga pública (spec Z, E14) é a da marca, que no PESSOAL cai na mesma tela dos cascos
      expect(await r.loadComponent!()).toBe(lista.indexOf(r) === 2 ? NaoEncontradaPublicaPage : NaoEncontradaPage);
    }
    expect(lista.map((r) => r.data?.['inicio'] ?? '/')).toEqual(['/cliente', '/', '/']);
  });
});

describe('Spec Z, E14: a página não encontrada de quem está sem sessão', () => {
  async function abrirPublica(perfil: 'ATENDIMENTO' | 'PESSOAL') {
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: NaoEncontradaPublicaPage }]), provideHttpClient(), provideHttpClientTesting()] });
    TestBed.inject(MarcaService).definir(perfil);
    const h = await RouterTestingHarness.create();
    await h.navigateByUrl('/nada/aqui');
    return el(h);
  }

  it('no ATENDIMENTO sai na moldura da marca (cabeçalho curto com o logo) e o botão leva ao login', async () => {
    const e = await abrirPublica('ATENDIMENTO');
    expect(e.querySelector('.moldura--curta img.moldura__logo')).not.toBeNull();
    expect(e.querySelector('.moldura__chamada')).toBeNull();
    expect(e.querySelector('h1')!.textContent!.trim()).toBe('Página não encontrada');
    const botao = e.querySelector<HTMLAnchorElement>('[data-ir-para-o-inicio]')!;
    expect(botao.textContent!.trim()).toBe('Ir para o início');
    expect(botao.getAttribute('href')).toBe('/login');
    expect(e.querySelector('.otz-estado')).toBeNull();
  });

  it('no PESSOAL (sem a marca) é a tela de sempre dos cascos', async () => {
    const e = await abrirPublica('PESSOAL');
    expect(e.querySelector('.otz-estado')).not.toBeNull();
    expect(e.querySelector('app-moldura-de-entrada')).toBeNull();
    expect(e.querySelector('[data-ir-para-o-inicio]')!.getAttribute('href')).toBe('/');
  });
});
