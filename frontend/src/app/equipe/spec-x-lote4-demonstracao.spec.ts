// Spec X, lote 4 (X16): a conta de demonstração (cliente 1, a instalação) na lista, na ficha, na cobrança e nos dados cadastrais; nome da lista x ficha;
// "do limite" no custo; situação do filtro com maiúscula. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { ClienteDoSuporte, DadosCadastraisDaEquipe, FichaDoCliente } from '../core/api';
import { ClientesPage } from './clientes.page';
import { CobrancaDoClientePage } from './cobranca-do-cliente.page';
import { DadosCadastraisDaEquipeComponent } from './dados-cadastrais-da-equipe';
import { FichaClientePage } from './ficha-cliente.page';

function cliente(extra: Partial<ClienteDoSuporte>): ClienteDoSuporte {
  return {
    id: 11,
    nome: 'Clínica Sintética',
    situacao: 'ativo',
    assinatura: 'sem_assinatura',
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
    inicio_do_teste: null,
    dia_do_teste: null,
    minutos_de_suporte_mes: 0,
    calculado_em: '2026-10-15T14:29:00',
    atualizado_ha_s: 30,
    erro_em: null,
    atencao: [],
    dados_completos: false,
    dados_faltando: ['nome_legal', 'cep'],
    ...extra,
  } as ClienteDoSuporte;
}

let http: HttpTestingController;
let f: ComponentFixture<unknown>;
const el = () => f.nativeElement as HTMLElement;
const texto = (e: Element | null | undefined) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function configurar(id = '1'): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id }) } } },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
  localStorage.clear();
});

describe('Spec X lote 4: CAX16.1 a lista trata a demonstração como demonstração', () => {
  beforeEach(() => {
    configurar();
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes').flush([cliente({ id: 1, nome: 'Cliente da instalação' }), cliente({ id: 11 })]);
    f.detectChanges();
  });

  it('sem "Sem assinatura" nem "Dados incompletos"; "Ver como" vira "Abrir demonstração"', () => {
    const demo = el().querySelector('[data-tabela] [data-cliente][data-id="1"]')!;
    const outro = el().querySelector('[data-tabela] [data-cliente][data-id="11"]')!;
    expect(texto(demo)).toContain('Deu Retorno (demonstração)');
    expect(demo.querySelector('[data-sem-assinatura]')).toBeNull();
    expect(demo.querySelector('[data-selo-dados]')).toBeNull();
    expect(texto(demo)).not.toContain('Sem assinatura');
    expect(demo.querySelector('[data-ver-como]')).toBeNull();
    const abrir = demo.querySelector<HTMLAnchorElement>('[data-abrir-demonstracao]')!;
    expect(texto(abrir)).toBe('Abrir demonstração');
    expect(abrir.getAttribute('href')).toBe('/');
    // um cliente de verdade segue com tudo
    expect(outro.querySelector('[data-sem-assinatura]')).not.toBeNull();
    expect(outro.querySelector('[data-selo-dados]')).not.toBeNull();
    expect(outro.querySelector('[data-ver-como]')).not.toBeNull();
  });

  it('o cartão do celular segue a mesma regra', () => {
    const cartoes = el().querySelectorAll('[data-cartoes] [data-cartao]');
    expect(cartoes[0].querySelector('[data-abrir-demonstracao]')).not.toBeNull();
    expect(cartoes[0].querySelector('[data-ver-como]')).toBeNull();
    expect(cartoes[0].querySelector('[data-sem-assinatura]')).toBeNull();
    expect(cartoes[0].querySelector('[data-selo-dados]')).toBeNull();
    expect(cartoes[1].querySelector('[data-ver-como]')).not.toBeNull();
  });
});

describe('Spec X lote 4: CAX16.5 custo "do limite" e situação com maiúscula no filtro', () => {
  it('"(85% do limite)" e o filtro lista Ativo, Pendente, Suspenso, Encerrado (o valor segue minúsculo)', () => {
    configurar('11');
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes').flush([cliente({ custo_ia_mes_usd: 17, custo_ia_percentual: 85 })]);
    f.detectChanges();
    expect(texto(el().querySelector('[data-tabela] [data-cliente]'))).toContain('(85% do limite)');
    expect(texto(el().querySelector('[data-tabela] [data-cliente]'))).not.toMatch(/\(85%\)/);
    const opcoes = Array.from(el().querySelectorAll<HTMLOptionElement>('#clientes-situacao option'));
    expect(opcoes.map((o) => texto(o))).toEqual(['Todas', 'Ativo', 'Pendente', 'Suspenso', 'Encerrado']);
    expect(opcoes.map((o) => o.value)).toEqual(['', 'ativo', 'pendente', 'suspenso', 'encerrado']);
  });
});

const FICHA = (id: number, nome: string, clinica: string | null): FichaDoCliente =>
  ({
    cliente: { id, nome, situacao: 'ativo', criado_em: '2026-09-01T10:00:00' },
    conta: null,
    assinatura: null,
    resumo: null,
    avisos: {},
    acessos: [],
    suporte: { minutos_mes: 0, ultimos: [] },
    cadastro: clinica ? { clinica, responsavel: { nome: 'Ana', telefone: null, whatsapp: null, telefone_origem: null } } : null,
  }) as unknown as FichaDoCliente;

describe('Spec X lote 4: CAX16.2 a ficha', () => {
  function abrir(id: number, ficha: FichaDoCliente): void {
    configurar(String(id));
    f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http.expectOne(`/api/equipe/suporte/clientes/${id}`).flush(ficha);
    http.match((r) => r.url.includes('/dados-cadastrais') || r.url.endsWith('/bases-em-bloco-unico'));
    f.detectChanges();
  }

  it('a demonstração abre direto: sem "Ver como" no cabeçalho e sem "Sem assinatura"', () => {
    abrir(1, FICHA(1, 'Cliente da instalação', null));
    expect(texto(el().querySelector('[data-titulo]'))).toBe('Deu Retorno (demonstração)');
    expect(el().querySelector('.otz-cabecalho-pagina__acoes [data-ver-como]')).toBeNull();
    expect(texto(el().querySelector('[data-abrir-demonstracao]'))).toBe('Abrir demonstração');
    expect(el().querySelector('[data-sem-assinatura]')).toBeNull();
    expect(texto(el().querySelector('[data-demonstracao-sem-cobranca]'))).toBe('Conta de demonstração: sem cobrança');
  });

  it('um cliente comum segue com "Ver como" e "Sem assinatura"', () => {
    abrir(7, FICHA(7, 'Clínica Sintética', null));
    expect(el().querySelector('.otz-cabecalho-pagina__acoes [data-ver-como]')).not.toBeNull();
    expect(el().querySelector('[data-sem-assinatura]')).not.toBeNull();
  });

  it('CAX16.2: o título é o nome da lista e o nome do formulário vai numa linha à parte quando difere', () => {
    abrir(7, FICHA(7, 'Clínica Sintética', 'Aurora Estética'));
    expect(texto(el().querySelector('[data-titulo]'))).toBe('Clínica Sintética');
    expect(texto(el().querySelector('[data-nome-no-formulario]'))).toBe('Nome no formulário de cadastro: Aurora Estética');
  });

  it('D7 (CAX16.4): o custo de IA da ficha também diz "do limite"', () => {
    abrir(7, { ...FICHA(7, 'Clínica Sintética', null), resumo: { custo_ia_mes_usd: 1, limite_custo_ia_usd: 20, custo_ia_percentual: 5 } } as never);
    expect(texto(el().querySelector('[data-custo]'))).toContain('(5% do limite)');
  });

  it('D8: a lista de Clientes sem o percentual na resposta não escreve "undefined"', () => {
    configurar('11');
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes').flush([cliente({ custo_ia_mes_usd: 1, custo_ia_percentual: undefined as never })]);
    f.detectChanges();
    expect(el().textContent).not.toMatch(/undefined|NaN/);
  });

  it('CAX16.2: nomes iguais, nenhuma linha extra', () => {
    abrir(7, FICHA(7, 'Aurora Estética', 'Aurora Estética'));
    expect(texto(el().querySelector('[data-titulo]'))).toBe('Aurora Estética');
    expect(el().querySelector('[data-nome-no-formulario]')).toBeNull();
  });
});

describe('Spec X lote 4: CAX16.3 cobrança e dados cadastrais da demonstração', () => {
  const dados = (): DadosCadastraisDaEquipe =>
    ({ versao: 1, atualizado_em: null, dados: {}, completo: false, faltando: ['nome_legal', 'cep'], historico: [], asaas: { pendente: false } }) as unknown as DadosCadastraisDaEquipe;

  function cobranca(id: string): void {
    configurar(id);
    f = TestBed.createComponent(CobrancaDoClientePage);
    f.detectChanges();
    http.expectOne(`/api/equipe/clientes/${id}/cobranca`).flush({ assinatura: null, condicoes: [], pagamentos: [], eventos: [], cortesias_no_mes: 0 });
    http.expectOne(`/api/equipe/suporte/clientes/${id}`).flush({ cliente: { id: Number(id), nome: 'Cliente da instalação', situacao: 'ativo', criado_em: null } });
    http.match((r) => r.url === '/api/equipe/planos').forEach((r) => r.flush([]));
    http.expectOne(`/api/equipe/clientes/${id}/dados-cadastrais`).flush(dados());
    f.detectChanges();
  }

  it('a cobrança da demonstração não tem selo nem o título "Sem assinatura"', () => {
    cobranca('1');
    expect(el().querySelector('[data-selo-dados]')).toBeNull();
    expect(texto(el().querySelector('#cob-nova'))).toBe('Conta de demonstração');
    expect(texto(el().querySelector('[data-demonstracao-sem-cobranca]'))).toBe('Conta de demonstração: sem cobrança');
    expect(el().textContent).not.toContain('Sem assinatura');
  });

  it('a cobrança de um cliente comum segue com selo e "Sem assinatura"', () => {
    cobranca('7');
    expect(el().querySelector('[data-selo-dados]')).not.toBeNull();
    expect(texto(el().querySelector('#cob-nova'))).toBe('Sem assinatura');
  });

  it('o bloco de dados cadastrais da demonstração não mostra o selo', () => {
    configurar();
    const fx = TestBed.createComponent(DadosCadastraisDaEquipeComponent);
    fx.componentRef.setInput('clienteId', 1);
    f = fx;
    f.detectChanges();
    http.expectOne('/api/equipe/clientes/1/dados-cadastrais').flush(dados());
    f.detectChanges();
    expect(el().querySelector('[data-selo-dados]')).toBeNull();
  });
});
