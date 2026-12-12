// Spec X, lote 6 (X20; CAX20.12): o selo "Conta de teste" na lista e na ficha, o cartão que marca e desmarca com motivo, a lista sem "Dia N" para a conta marcada e a nota na cobrança.
// API simulada (HttpTestingController); só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ClienteDoSuporte, FichaDoCliente } from '../core/api';
import { ClientesPage } from './clientes.page';
import { FichaClientePage } from './ficha-cliente.page';

function cliente(extra: Partial<ClienteDoSuporte>): ClienteDoSuporte {
  return {
    id: 11,
    nome: 'Clínica Sintética A',
    situacao: 'ativo',
    assinatura: 'teste',
    numeros_total: 1,
    numeros_conectados: 1,
    numero_pior_status: null,
    numero_pior_status_em: null,
    ultima_recebida_em: null,
    falhas_24h: 0,
    esperando_agora: 0,
    custo_ia_mes_usd: 0,
    limite_custo_ia_usd: 20,
    custo_ia_percentual: 0,
    inicio_do_teste: '2026-10-12',
    dia_do_teste: 3,
    minutos_de_suporte_mes: 0,
    calculado_em: '2026-10-15T14:29:00',
    atualizado_ha_s: 30,
    erro_em: null,
    atencao: [],
    ...extra,
  };
}

const MARCADA = cliente({ id: 12, nome: 'Clínica Sintética Marcada', conta_de_teste: true, inicio_do_teste: null, dia_do_teste: null });
const COMUM = cliente({ id: 11, conta_de_teste: false });

const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function configurar(): HttpTestingController {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id: '12' }) } } },
    ],
  });
  return TestBed.inject(HttpTestingController);
}

describe('Lista de clientes: conta de teste (CAX20.12)', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<ClientesPage>;

  beforeEach(() => {
    http = configurar();
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
  });

  afterEach(() => {
    http.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
    http.verify();
    localStorage.clear();
  });

  it('só a conta marcada leva o selo "Conta de teste" e fica sem "Dia N de 30"', () => {
    http.expectOne('/api/equipe/suporte/clientes').flush([COMUM, MARCADA]);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const linhas = el.querySelectorAll('[data-tabela] [data-cliente]');
    expect(linhas.length).toBe(2);
    expect(linhas[0].querySelector('[data-conta-de-teste]')).toBeNull();
    expect(texto(linhas[0])).toContain('Dia 3 de 30');
    expect(texto(linhas[1].querySelector('[data-conta-de-teste]'))).toBe('Conta de teste');
    expect(texto(linhas[1])).not.toContain('Dia ');
    // os cartões do celular trazem o mesmo selo
    expect(el.querySelectorAll('[data-conta-de-teste]').length).toBe(2);
  });
});

describe('Ficha do cliente: conta de teste (CAX20.12)', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<FichaClientePage>;
  const el = () => f.nativeElement as HTMLElement;

  const FICHA = (marcada: boolean): FichaDoCliente => ({
    cliente: {
      id: 12,
      nome: 'Clínica Sintética Marcada',
      situacao: 'ativo',
      criado_em: '2026-09-01T10:00:00',
      conta_de_teste: marcada,
      conta_de_teste_marca: marcada ? { marcada: true, motivo: 'conta de demonstração', em: '2026-12-12T10:00:00-03:00', por: 'Abner' } : null,
    },
    conta: null,
    assinatura: {
      estado: 'teste',
      plano: 'basico',
      plano_nome: 'Básico',
      preco_mensal_centavos: 29700,
      periodicidade: 'mensal',
      cortesia: false,
      teste_ate: '2026-10-30T12:00:00-03:00',
      criado_em: '2026-09-01T10:00:00',
      cobrancas: [],
    },
    resumo: null,
    avisos: {},
    acessos: [],
    suporte: { minutos_mes: 0, ultimos: [] },
  });

  beforeEach(() => {
    http = configurar();
    f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
  });

  afterEach(() => {
    http.match((r) => r.url.endsWith('/dados-cadastrais'));
    http.verify();
    localStorage.clear();
  });

  it('conta comum: o cartão oferece marcar, sem selo e com o "teste até" de sempre', () => {
    http.expectOne('/api/equipe/suporte/clientes/12').flush(FICHA(false));
    f.detectChanges();
    expect(el().querySelector('h1 ~ p [data-conta-de-teste], header [data-conta-de-teste]')).toBeNull();
    expect(texto(el().querySelector('[data-alternar-conta-de-teste]'))).toBe('Marcar como conta de teste');
    expect(texto(el().querySelector('[data-bloco=cobranca]'))).toContain('30/10');
  });

  it('conta marcada: selo no cabeçalho, motivo e quem marcou, e "não vence" no lugar do fim do teste', () => {
    http.expectOne('/api/equipe/suporte/clientes/12').flush(FICHA(true));
    f.detectChanges();
    expect(el().querySelector('header [data-conta-de-teste]')).not.toBeNull();
    expect(texto(el().querySelector('[data-marca]'))).toContain('conta de demonstração');
    expect(texto(el().querySelector('[data-marca]'))).toContain('Abner');
    expect(texto(el().querySelector('[data-alternar-conta-de-teste]'))).toBe('Tirar a marca de conta de teste');
    expect(texto(el().querySelector('[data-bloco=cobranca]'))).toContain('Não vence: conta de teste');
    expect(texto(el().querySelector('[data-explicacao]'))).toContain('continua funcionando normalmente');
  });

  it('marcar pede o motivo, envia o PUT e relê a ficha', () => {
    http.expectOne('/api/equipe/suporte/clientes/12').flush(FICHA(false));
    f.detectChanges();
    (el().querySelector('[data-alternar-conta-de-teste]') as HTMLButtonElement).click();
    f.detectChanges();
    // sem motivo não envia
    (el().querySelector('[data-confirmar]') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el().querySelector('[data-erro-motivo]')).not.toBeNull();
    http.expectNone('/api/equipe/clientes/12/conta-de-teste');

    const campo = el().querySelector('[data-motivo]') as HTMLInputElement;
    campo.value = 'conta de demonstração';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    (el().querySelector('[data-confirmar]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/equipe/clientes/12/conta-de-teste');
    expect(pedido.request.method).toBe('PUT');
    expect(pedido.request.body).toEqual({ conta_de_teste: true, motivo: 'conta de demonstração' });
    pedido.flush({ conta_de_teste: true, marca: { marcada: true, motivo: 'conta de demonstração', em: '2026-12-12T10:00:00-03:00', por: 'Abner' } });
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/12').flush(FICHA(true));
    f.detectChanges();
    expect(el().querySelector('header [data-conta-de-teste]')).not.toBeNull();
    expect(texto(el().querySelector('[data-ok]'))).toContain('marcada como teste');
  });

  it('tirar a marca também pede o motivo e mostra o erro do servidor sem perder a tela', () => {
    http.expectOne('/api/equipe/suporte/clientes/12').flush(FICHA(true));
    f.detectChanges();
    (el().querySelector('[data-alternar-conta-de-teste]') as HTMLButtonElement).click();
    f.detectChanges();
    const campo = el().querySelector('[data-motivo]') as HTMLInputElement;
    campo.value = 'virou cliente de verdade';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    (el().querySelector('[data-confirmar]') as HTMLButtonElement).click();
    const pedido = http.expectOne('/api/equipe/clientes/12/conta-de-teste');
    expect(pedido.request.body).toEqual({ conta_de_teste: false, motivo: 'virou cliente de verdade' });
    pedido.flush({ detail: 'Cliente não encontrado' }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(texto(el().querySelector('[data-erro-conta-de-teste]'))).toContain('Cliente não encontrado');
    expect(el().querySelector('[data-bloco="conta-de-teste"]')).not.toBeNull();
  });
});
