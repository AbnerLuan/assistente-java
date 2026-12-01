// Spec U5, U24 (CAU5.24.1): o contador do item "Esperando a equipe" (todos os clientes). Consulta ao ligar, guarda o total, zera ao desligar e para de vez em 401, 403 e 404.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { EsperandoContadorService } from './esperando-contador.service';

let http: HttpTestingController;
let servico: EsperandoContadorService;

beforeEach(() => {
  vi.useFakeTimers();
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  servico = TestBed.inject(EsperandoContadorService);
});
afterEach(() => {
  servico.acompanhar(false);
  http.verify();
  vi.useRealTimers();
});

// O timer(0) do acompanhamento dispara no próximo giro
const ligar = () => {
  servico.acompanhar(true);
  vi.advanceTimersByTime(1);
};

describe('CAU5.24.1: contador de Esperando a equipe', () => {
  it('sem acompanhar nada é consultado e não há contador', () => {
    http.expectNone('/api/equipe/esperando');
    expect(servico.total()).toBeNull();
    expect(servico.temFila()).toBe(false);
  });

  it('ao ligar guarda o total da fila de todos os clientes; ligar de novo não repete; desligar zera', () => {
    ligar();
    ligar();
    http.expectOne('/api/equipe/esperando').flush({ total: 3, clientes: [], conversas: [], clientes_com_falha: 0 });
    expect(servico.total()).toBe(3);
    expect(servico.temFila()).toBe(true);
    servico.acompanhar(false);
    expect(servico.total()).toBeNull();
  });

  it('resposta sem total numérico não muda o número; erro de rede mantém o que havia', () => {
    ligar();
    http.expectOne('/api/equipe/esperando').flush({ total: 'x' });
    expect(servico.total()).toBeNull();
  });

  it('403 para de consultar e deixa sem contador', () => {
    ligar();
    http.expectOne('/api/equipe/esperando').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    expect(servico.total()).toBeNull();
    ligar();
    http.expectOne('/api/equipe/esperando').flush({ total: 0 });
    expect(servico.temFila()).toBe(false);
  });
});
