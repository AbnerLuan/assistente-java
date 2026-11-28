// Spec T, CAT.9: o casco do cliente liga o tema do painel (deu-retorno na abertura, o tema da identidade quando ela chega) e o desliga ao sair. Casco real, API simulada.
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AguardandoService } from '../atendimento/aguardando.service';
import { estabilizar } from '../test/spec40';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { ShellDoCliente } from './shell-do-cliente';

@Component({ template: '' })
class VazioDoTema {}

class AguardandoFalso {
  readonly total = signal<number | null>(0);
  readonly temFila = signal(false);
  readonly lista = signal([]);
  readonly acompanhar = vi.fn();
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'conta'],
};

const html = () => document.documentElement;
let http: HttpTestingController;
let fixture: ComponentFixture<ShellDoCliente>;

async function abrir(): Promise<void> {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: VazioDoTema }]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
    ],
  });
  http = TestBed.inject(HttpTestingController);
  TestBed.inject(PainelDoClienteService).painel.set(PAINEL);
  fixture = TestBed.createComponent(ShellDoCliente);
  fixture.detectChanges();
  http.expectOne('/api/conta/cobranca').flush({ detail: 'x' }, { status: 404, statusText: 'x' });
  await estabilizar(fixture);
}

beforeEach(() => html().removeAttribute('data-tema'));
afterEach(() => {
  fixture?.destroy();
  html().removeAttribute('data-tema');
  localStorage.clear();
});

describe('CAT.9: o casco do cliente e o tema do painel', () => {
  it('abre em deu-retorno antes da identidade chegar e passa para o tema do cliente quando ela chega', async () => {
    await abrir();
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    http
      .expectOne('/api/cliente/identidade')
      .flush({ nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false, tema: 'otimiza' });
    await estabilizar(fixture);
    expect(html().getAttribute('data-tema')).toBe('otimiza');
  });

  it('a identidade com erro deixa o painel em deu-retorno', async () => {
    await abrir();
    http
      .expectOne('/api/cliente/identidade')
      .flush({ detail: 'x' }, { status: 500, statusText: 'x' });
    await estabilizar(fixture);
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
  });

  it('ao sair do casco do cliente o atributo some (o otz volta para o resto do app)', async () => {
    await abrir();
    http.expectOne('/api/cliente/identidade').flush({ tema: 'deu-retorno-escuro' });
    await estabilizar(fixture);
    expect(html().getAttribute('data-tema')).toBe('deu-retorno-escuro');
    fixture.destroy();
    expect(html().hasAttribute('data-tema')).toBe(false);
  });
});
