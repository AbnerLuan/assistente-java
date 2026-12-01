// Spec A (cobrança): as telas da equipe (cobrança do cliente, planos e preços, prévia da régua). API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { CobrancaDoClientePage } from './cobranca-do-cliente.page';
import { FichaDaCobranca, PlanoDaEquipe } from './cobranca.service';
import { PlanosPage } from './planos.page';
import { PreviaDaReguaPage } from './previa-da-regua.page';

const FICHA: FichaDaCobranca = {
  assinatura: {
    id: 5,
    estado: 'teste',
    estado_calculado: 'teste',
    plano: 'estetica-essencial',
    plano_nome: 'Essencial',
    periodicidade: 'mensal',
    teste_ate: '2026-12-05',
    suspensa_por: null,
    cancelar_em: null,
    dias_de_atraso: 0,
    cortesia: false,
    ligada_no_asaas: false,
    forma: null,
    cartao_confirmado: false,
    valor_hoje_centavos: 29700,
    proximo_vencimento: '2026-12-05',
    valor_proximo_vencimento_centavos: 29700,
  },
  condicoes: [],
  pagamentos: [],
  eventos: [],
  cortesias_no_mes: 3,
};

const PLANOS: PlanoDaEquipe[] = [
  {
    codigo: 'estetica-essencial',
    nome: 'Essencial',
    ativo: true,
    precos: [
      { id: 1, periodicidade: 'mensal', valor_centavos: 29700, vigente_desde: '2026-11-01T00:00:00-03:00', aplicacao: 'novas', dias_para_existentes: null, existentes_a_partir_de: null, motivo: 'preço de teste', criado_por: null },
    ],
    vigentes: { mensal: 29700, anual: 267300 },
  },
];

let http: HttpTestingController;

function preparar(id = '7'): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: { get: () => id } } } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  // Spec D, D3: a leitura dos dados cadastrais (bloco da ficha e selo da cobrança) tem spec própria; aqui só se descarta
  http.match((r) => r.url.endsWith('/dados-cadastrais'));
  http.verify();
  localStorage.clear();
});

// Spec K2: a tela lê também o nome do cliente (ficha do suporte) e os planos ativos (lista do plano na criação).
function abrirCobranca(ficha: FichaDaCobranca): ComponentFixture<CobrancaDoClientePage> {
  const f = TestBed.createComponent(CobrancaDoClientePage);
  http.expectOne('/api/equipe/clientes/7/cobranca').flush(ficha);
  http.expectOne('/api/equipe/suporte/clientes/7').flush({ cliente: { id: 7, nome: 'Studio Aurora', situacao: 'ativo', criado_em: null } });
  http.expectOne('/api/equipe/planos').flush(PLANOS);
  f.detectChanges();
  return f;
}

describe('spec A: a tela Cobrança do cliente', () => {
  it('mostra o estado, o valor, o aviso da quarta cortesia e as ações', () => {
    preparar();
    const f = abrirCobranca(FICHA);
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-estado]')?.textContent).toContain('teste');
    expect(el.querySelector('[data-valor-hoje]')?.textContent).toContain('297,00');
    expect(el.querySelector('[data-aviso-cortesias]')?.textContent).toContain('3 cortesias');
    expect(el.querySelector('[data-suspender]')).not.toBeNull();
    expect(el.querySelector('[data-reativar]')).toBeNull();
    expect(el.querySelector('[data-ligar-cartao]')).not.toBeNull();
  });

  it('suspender pede o motivo na confirmação: sem motivo não chama a API, com motivo faz o POST e relê', () => {
    preparar();
    const f = abrirCobranca(FICHA);
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('[data-suspender]') as HTMLButtonElement).click();
    f.detectChanges();
    (el.querySelector('[data-confirmar]') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.querySelector('[data-erro-motivo]')?.textContent).toContain('motivo');
    http.expectNone('/api/equipe/clientes/7/assinatura/suspender');
    const campo = el.querySelector('[data-motivo]') as HTMLInputElement;
    campo.value = 'pedido do cliente';
    campo.dispatchEvent(new Event('input'));
    (el.querySelector('[data-confirmar]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/equipe/clientes/7/assinatura/suspender');
    expect(pedido.request.body).toEqual({ motivo: 'pedido do cliente' });
    pedido.flush({ estado: 'suspensa' });
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(FICHA);
  });

  it('sem assinatura mostra o formulário de criação', () => {
    preparar();
    const f = abrirCobranca({ assinatura: null, condicoes: [], pagamentos: [], eventos: [], cortesias_no_mes: 0 });
    expect((f.nativeElement as HTMLElement).querySelector('[data-sem-assinatura]')).not.toBeNull();
  });

  it('o 403 master e outros erros aparecem sem quebrar a tela', () => {
    preparar();
    const f = TestBed.createComponent(CobrancaDoClientePage);
    http.expectOne('/api/equipe/clientes/7/cobranca').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    http.expectOne('/api/equipe/planos').flush({ detail: 'master' }, { status: 403, statusText: 'Forbidden' });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-erro]')?.textContent).toContain('master');
  });
});

describe('spec A: planos e preços e a prévia da régua', () => {
  it('lista as versões com motivo e o vigente; criar versão exige o preço', () => {
    preparar();
    const f = TestBed.createComponent(PlanosPage);
    http.expectOne('/api/equipe/planos').flush(PLANOS);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-vigentes]')?.textContent).toContain('297,00');
    expect(el.textContent).toContain('preço de teste');
    (el.querySelector('[data-abrir-preco-novo]') as HTMLButtonElement).click();
    f.detectChanges();
    (el.querySelector('[data-novo-preco]') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.querySelector('[data-erro]')?.textContent).toContain('preço');
    http.expectNone('/api/equipe/planos/estetica-essencial/precos');
  });

  it('a prévia lista o que a régua faria e diz quando não há nada', () => {
    preparar();
    const f = TestBed.createComponent(PreviaDaReguaPage);
    http.expectOne('/api/equipe/cobranca/previa').flush([{ cliente_id: 7, assinatura_id: 5, de: 'atrasada', para: 'suspensa', dias_de_atraso: 5 }]);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-previa]')?.textContent).toContain('atrasada → suspensa');
    TestBed.resetTestingModule();
    preparar();
    const vazia = TestBed.createComponent(PreviaDaReguaPage);
    http.expectOne('/api/equipe/cobranca/previa').flush([]);
    vazia.detectChanges();
    expect((vazia.nativeElement as HTMLElement).querySelector('[data-vazia]')).not.toBeNull();
  });
});
