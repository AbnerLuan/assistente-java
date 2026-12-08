// Spec X, lote 3 (CAX11.3): a aba Qualidade da IA mostra o término previsto do acompanhado ("termina em dd/mm") e, vencido, "venceu em dd/mm". API simulada.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { Confirmacao } from '../../shared/confirmacao';
import { bombear, el, limparBed, prepararBed, texto } from '../../test/spec39';
import { AcessoNaFicha } from './acesso-na-ficha';
import { QualidadeDaIaPage } from './qualidade-da-ia.page';

let http: HttpTestingController;

beforeEach(() => {
  TestBed.overrideComponent(QualidadeDaIaPage, { add: { providers: [AcessoNaFicha] } });
  http = prepararBed({
    relogio: false,
    extra: [
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: '2' }), queryParamMap: convertToParamMap({}) }, paramMap: new BehaviorSubject(convertToParamMap({ id: '2' })) } },
      { provide: Confirmacao, useValue: { perguntar: vi.fn(() => of(true)) } },
    ],
  });
});
afterEach(() => limparBed());

async function abrir(termino: string | null): Promise<ComponentFixture<QualidadeDaIaPage>> {
  const f = TestBed.createComponent(QualidadeDaIaPage);
  f.detectChanges();
  http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
  http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: 'ACESSO.VER.sintetico', expira_em: 'x', cliente_id: 2, modo: 'ver' });
  await bombear(f);
  for (const r of http.match((x) => x.url === '/api/numeros')) {
    r.flush([{ id: 201, instancia: 'i', apelido: 'Recepção', telefone: null, status: 'conectado', status_em: null, principal: true, ativo: true, destino_padrao: null, conversas: 0 }]);
  }
  for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) r.flush({ numero_id: 201, modo: 'sombra' });
  for (const r of http.match((x) => x.url === '/api/atendimento/modos')) r.flush([{ numero_id: 201, modo: 'sombra', papel: 'atendimento', acompanhado_ate: termino }]);
  await bombear(f);
  return f;
}

describe('Qualidade da IA: término do acompanhado (CAX11.3)', () => {
  it('data no futuro: "termina em dd/mm"', async () => {
    const f = await abrir('2999-12-20T10:00:00');
    expect(texto(el(f).querySelector('[data-termino]'))).toBe('termina em 20/12');
  });

  it('data vencida: "venceu em dd/mm", e o modo segue acompanhado', async () => {
    const f = await abrir('2020-01-02T10:00:00');
    expect(texto(el(f).querySelector('[data-termino]'))).toBe('venceu em 02/01');
    expect(el(f).querySelector('[data-acao="desligar-modo"]')).not.toBeNull();
  });
});

describe('Qualidade da IA: término que não carrega (CAX11.3)', () => {
  it('avisa em vez de engolir o erro, e o resto da aba segue', async () => {
    const f = TestBed.createComponent(QualidadeDaIaPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/2').flush({ cliente: { id: 2, nome: 'Cliente B' } });
    http.expectOne('/api/equipe/clientes/2/acesso').flush({ token: 'ACESSO.VER.sintetico', expira_em: 'x', cliente_id: 2, modo: 'ver' });
    await bombear(f);
    for (const r of http.match((x) => x.url === '/api/numeros')) {
      r.flush([{ id: 201, instancia: 'i', apelido: 'Recepção', telefone: null, status: 'conectado', status_em: null, principal: true, ativo: true, destino_padrao: null, conversas: 0 }]);
    }
    for (const r of http.match((x) => x.url === '/api/atendimento/numeros/201/config')) r.flush({ numero_id: 201, modo: 'sombra' });
    for (const r of http.match((x) => x.url === '/api/atendimento/modos')) r.flush({ detail: 'x' }, { status: 500, statusText: 'erro' });
    await bombear(f);
    expect(texto(el(f))).toContain('Não foi possível carregar o término do acompanhado.');
    expect(el(f).querySelector('[data-termino]')).toBeNull();
  });
});
