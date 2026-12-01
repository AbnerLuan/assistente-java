// Spec U14: o aviso "Base em bloco único: distribuir nas seções" na ficha e a contagem de contas na lista de clientes. API simulada; só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { FichaDoCliente } from '../core/api';
import { FichaClientePage } from './ficha-cliente.page';
import { ClientesPage } from './clientes.page';

const FICHA: FichaDoCliente = {
  cliente: { id: 1, nome: 'Clínica Sintética A', situacao: 'ativo', criado_em: '2026-09-01T10:00:00' },
  conta: null,
  assinatura: null,
  resumo: null,
  avisos: {},
  acessos: [],
  suporte: { minutos_mes: 0, ultimos: [] },
};

let http: HttpTestingController;
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

beforeEach(() => {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }) } } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
});

afterEach(() => {
  http.match((r) => r.url.endsWith('/dados-cadastrais') || r.url.endsWith('/clientes'));
  http.verify();
  localStorage.clear();
});

function ficha(extra: Partial<FichaDoCliente>): { f: ComponentFixture<FichaClientePage>; el: HTMLElement } {
  const f = TestBed.createComponent(FichaClientePage);
  f.detectChanges();
  http.expectOne('/api/equipe/suporte/clientes/1').flush({ ...FICHA, ...extra });
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

describe('Aviso de base em bloco único na ficha (U14)', () => {
  it('CAU5.14.5 lista os números afetados e oferece abrir o Configurar a IA', () => {
    const { el } = ficha({ bases_em_bloco_unico: [{ numero_id: 11, apelido: 'Recepção' }, { numero_id: 12, apelido: null }] });
    const aviso = el.querySelector('[data-aviso-bloco-unico]')!;
    expect(texto(aviso)).toContain('Base em bloco único: distribuir nas seções');
    expect(Array.from(aviso.querySelectorAll('[data-numero-bloco-unico]')).map(texto)).toEqual(['Recepção', 'Número 12']);
    expect(aviso.querySelector('[data-abrir-configurar]')).not.toBeNull();
  });

  it('CAU5.14.5 sem número afetado (ou servidor antigo sem o campo) não há aviso', () => {
    expect(ficha({ bases_em_bloco_unico: [] }).el.querySelector('[data-aviso-bloco-unico]')).toBeNull();
    expect(ficha({}).el.querySelector('[data-aviso-bloco-unico]')).toBeNull();
  });
});

describe('Contagem de contas com base em bloco único na lista de clientes (U14)', () => {
  function lista(contagem: object): HTMLElement {
    const f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.match((r) => r.url === '/api/equipe/suporte/clientes').forEach((r) => r.flush([]));
    const r = http.expectOne('/api/equipe/suporte/bases-em-bloco-unico');
    r.flush(contagem);
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('CAU5.14.5 mostra a contagem e o nome de cada conta afetada', () => {
    const el = lista({ total: 2, contas: [{ cliente_id: 1, nome: 'Clínica A', numeros: 2 }, { cliente_id: 2, nome: 'Clínica B', numeros: 1 }], clientes_com_falha: 0 });
    expect(texto(el.querySelector('[data-contas-bloco-unico]'))).toBe('2');
    expect(texto(el.querySelector('[data-aviso-bloco-unico]'))).toContain('2 contas com a base em bloco único');
    expect(texto(el.querySelector('[data-aviso-bloco-unico]'))).toContain('Clínica B');
  });

  it('CAU5.14.5 total zero: sem aviso', () => {
    expect(lista({ total: 0, contas: [], clientes_com_falha: 0 }).querySelector('[data-aviso-bloco-unico]')).toBeNull();
  });
});
