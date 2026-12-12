// QA do lote 4 (CAX15.4): plural na fila de cadastros nas bordas. API simulada.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { FichaDoCadastro, ResumoDoCadastro } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { PlanoDaEquipe } from './cobranca.service';
import { FichaDoCadastroPage } from './ficha-do-cadastro.page';
import { FilaDeCadastrosPage } from './fila-de-cadastros.page';

function resumo(id: number, extra: Partial<ResumoDoCadastro> = {}): ResumoDoCadastro {
  return {
    id,
    nome: 'Ana',
    situacao: 'pendente',
    origem: 'autocadastro',
    nicho: 'estetica',
    criado_em: '2026-11-27 10:00:00+00',
    responsavel: { nome: 'Ana', email: 'ana@clinica.example' },
    formulario: { estado: 'enviado', enviado_em: '2026-11-27 11:00:00+00', resumo: { nome_da_clinica: 'Clínica Aurora', cidade: 'Cidade de Teste', conversas_por_dia: '10_a_30' } },
    aceites_em_dia: true,
    abaixo_do_criterio: false,
    base_da_ia_preenchida: false,
    ...extra,
  };
}

function ficha(extra: Partial<FichaDoCadastro> = {}): FichaDoCadastro {
  return {
    ...resumo(7),
    aprovado_em: null,
    recusado_em: null,
    motivo_da_recusa: null,
    respostas: { nome_da_clinica: 'Clínica Aurora', razao_social: 'Aurora Estética Ltda', documento: '11222333000181', conversas_por_dia: '10_a_30', servicos_e_precos: 'Limpeza: R$ 150' },
    aceites: [{ documento: 'termos-de-uso', versao: '1', aceito_em: '2026-11-27 10:05:00+00', origem: 'cadastro' }],
    aprovados_na_semana: 2,
    ...extra,
  };
}

let http: HttpTestingController;

function preparar(id?: string): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: { get: () => id ?? null } } } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}


afterEach(() => {
  http.verify();
  localStorage.clear();
});

describe('QA X lote 4: CAX15.4 plural de aprovados na fila', () => {
  function abrir(aprovados: number): HTMLElement {
    preparar();
    const f = TestBed.createComponent(FilaDeCadastrosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({ aprovados_na_semana: aprovados, cadastros: [resumo(7)] });
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }
  const ritmo = (el: HTMLElement) => (el.querySelector('[data-ritmo]')?.textContent ?? '').replace(/\s+/g, ' ').trim();

  it.each([
    [0, '0 aprovados nos últimos 7 dias.'],
    [1, '1 aprovado nos últimos 7 dias'],
    [2, '2 aprovados nos últimos 7 dias'],
    [4, '4 aprovados nos últimos 7 dias'],
    [1000, '1000 aprovados nos últimos 7 dias'],
  ])('CAX15_4_qa_%s_aprovados', (n, esperado) => {
    const el = abrir(n);
    expect(ritmo(el)).toContain(esperado);
    expect(ritmo(el)).not.toMatch(/\(s\)|undefined|NaN/);
  });

  it('CAX15_4_qa_o_aviso_de_5_por_semana_so_aparece_a_partir_de_5_e_zero_nao_vira_link', () => {
    expect(ritmo(abrir(4))).not.toContain('no máximo 5');
    TestBed.resetTestingModule();
    expect(ritmo(abrir(5))).toContain('no máximo 5');
    TestBed.resetTestingModule();
    const zero = abrir(0);
    expect(zero.querySelector('[data-ver-aprovados]')).toBeNull();
  });
});
