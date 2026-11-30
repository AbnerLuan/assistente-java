// Spec U5, U2 (CAU5.2.1 a CAU5.2.4): a rolagem do <main> do casco ao trocar de página. Router real com localização simulada; <main> falso; só dados sintéticos.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Location } from '@angular/common';
import { provideLocationMocks } from '@angular/common/testing';
import { Router, provideRouter } from '@angular/router';
import { estabilizar } from '../test/spec40';
import { OpcoesDaRolagem, caminhoDaUrl, rolarAoNavegar } from './rolagem-ao-navegar';

@Component({ selector: 'app-vazio-rolagem', template: '' })
class Vazio {}

let main: HTMLElement;
let router: Router;

function montar(opcoes?: OpcoesDaRolagem): void {
  main = document.createElement('main');
  document.body.appendChild(main);
  TestBed.configureTestingModule({
    providers: [
      provideRouter([
        { path: 'inicio', component: Vazio },
        { path: 'conta', component: Vazio },
        { path: 'atendimento', component: Vazio, children: [{ path: ':id', component: Vazio }] },
        { path: 'atendimento/indicadores', component: Vazio },
      ]),
      provideLocationMocks(),
    ],
  });
  router = TestBed.inject(Router);
  router.setUpLocationChangeListener();
  TestBed.runInInjectionContext(() => rolarAoNavegar(() => main, opcoes));
}

async function ir(url: string): Promise<void> {
  await router.navigateByUrl(url);
  await estabilizar();
}

afterEach(() => {
  main?.remove();
  TestBed.resetTestingModule();
});

describe('Rolagem ao trocar de página (spec U5, U2)', () => {
  it('caminhoDaUrl tira query e fragmento', () => {
    expect(caminhoDaUrl('/cliente/conta?x=1#topo')).toBe('/cliente/conta');
    expect(caminhoDaUrl('/cliente')).toBe('/cliente');
  });

  it('CAU5.2.1: navegar para outro caminho leva o <main> ao topo', async () => {
    montar();
    await ir('/inicio');
    main.scrollTop = 600;
    await ir('/conta');
    expect(main.scrollTop).toBe(0);
  });

  it('CAU5.2.2: mudar só a query ou só o fragmento não mexe na rolagem', async () => {
    montar();
    await ir('/inicio');
    main.scrollTop = 600;
    await ir('/inicio?aba=2');
    expect(main.scrollTop).toBe(600);
    await ir('/inicio?aba=2#fim');
    expect(main.scrollTop).toBe(600);
  });

  it('CAU5.2.3: voltar do navegador restaura a posição que o <main> tinha ao sair; navegação nova nunca restaura', async () => {
    montar();
    await ir('/inicio');
    main.scrollTop = 450;
    await ir('/conta');
    expect(main.scrollTop).toBe(0);
    main.scrollTop = 120;
    TestBed.inject(Location).back();
    await estabilizar();
    expect(router.url).toBe('/inicio');
    expect(main.scrollTop).toBe(450);
    // seguir para uma página (não é popstate) abre no topo, mesmo já tendo estado nela antes
    await ir('/conta');
    expect(main.scrollTop).toBe(0);
  });

  // O navegador limita a rolagem à altura que a tela tem; a tela que ainda carrega os dados só ganha altura depois
  function limitarA(altura: { max: number }): void {
    let valor = 0;
    Object.defineProperty(main, 'scrollTop', {
      configurable: true,
      get: () => valor,
      set: (v: number) => (valor = Math.min(Math.max(v, 0), altura.max)),
    });
  }
  const esperar = (ms: number): Promise<void> => new Promise((r) => setTimeout(r, ms));

  it('CAU5.2.3: voltar para uma tela que ainda carrega insiste até a altura existir', async () => {
    montar();
    const altura = { max: 10_000 };
    limitarA(altura);
    await ir('/inicio');
    main.scrollTop = 450;
    await ir('/conta');
    altura.max = 100;
    TestBed.inject(Location).back();
    await estabilizar();
    expect(main.scrollTop).toBe(100);
    altura.max = 10_000;
    await esperar(300);
    expect(main.scrollTop).toBe(450);
  });

  it('CAU5.2.3: se a pessoa rolou enquanto a tela carregava, a restauração desiste', async () => {
    montar();
    const altura = { max: 10_000 };
    limitarA(altura);
    await ir('/inicio');
    main.scrollTop = 450;
    await ir('/conta');
    altura.max = 100;
    TestBed.inject(Location).back();
    await estabilizar();
    main.scrollTop = 20;
    altura.max = 10_000;
    await esperar(300);
    expect(main.scrollTop).toBe(20);
  });

  it('CAU5.2.4: a navegação que a tela já trata (ignorar) não é tocada; as outras do mesmo bloco seguem', async () => {
    montar({ ignorar: (de, para) => /^\/atendimento(\/\d+)?$/.test(de) && /^\/atendimento(\/\d+)?$/.test(para) });
    await ir('/atendimento');
    main.scrollTop = 300;
    await ir('/atendimento/15');
    expect(main.scrollTop).toBe(300);
    await ir('/atendimento');
    expect(main.scrollTop).toBe(300);
    await ir('/atendimento/indicadores');
    expect(main.scrollTop).toBe(0);
  });

  it('sem <main> (casco ainda não desenhou) a navegação segue sem erro', async () => {
    main = document.createElement('main');
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: 'a', component: Vazio }]), provideLocationMocks()] });
    TestBed.runInInjectionContext(() => rolarAoNavegar(() => null));
    await TestBed.inject(Router).navigateByUrl('/a');
    await estabilizar();
    expect(TestBed.inject(Router).url).toBe('/a');
  });
});
