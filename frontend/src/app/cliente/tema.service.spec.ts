// Spec T, CAT.9: o TemaService põe o tema do painel do cliente em <html data-tema>. Abre em deu-retorno, troca para o tema da identidade quando ela chega, volta ao padrão se a
// leitura falhar e some ao sair. API simulada.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { OPCOES_DE_TEMA, TEMA_PADRAO, TemaService, temaValido } from './tema.service';

const html = () => document.documentElement;
let http: HttpTestingController;
let servico: TemaService;

beforeEach(() => {
  html().removeAttribute('data-tema');
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  servico = TestBed.inject(TemaService);
});

afterEach(() => html().removeAttribute('data-tema'));

describe('CAT.9: o tema no <html>', () => {
  it('sem o casco do cliente aberto, não há data-tema (PESSOAL, operação, login e cadastro seguem no otz)', () => {
    expect(html().hasAttribute('data-tema')).toBe(false);
    expect(servico.tema()).toBeNull();
  });

  it('ao abrir, deu-retorno na hora; depois o tema do cliente assim que a identidade chega', () => {
    servico.iniciar();
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
    http
      .expectOne('/api/cliente/identidade')
      .flush({
        nome: 'Clínica Exemplo',
        nome_exibicao: null,
        tem_logo: false,
        tema: 'deu-retorno-escuro',
      });
    expect(html().getAttribute('data-tema')).toBe('deu-retorno-escuro');
    expect(servico.tema()).toBe('deu-retorno-escuro');
  });

  it('cada um dos três temas é aplicado como vem do servidor', () => {
    for (const opcao of OPCOES_DE_TEMA) {
      servico.limpar();
      servico.iniciar();
      http
        .expectOne('/api/cliente/identidade')
        .flush({ nome: 'C', nome_exibicao: null, tem_logo: false, tema: opcao.id });
      expect(html().getAttribute('data-tema'), opcao.id).toBe(opcao.id);
    }
  });

  it('se a leitura falhar, fica em deu-retorno', () => {
    servico.iniciar();
    http
      .expectOne('/api/cliente/identidade')
      .flush({ detail: 'x' }, { status: 500, statusText: 'Server Error' });
    expect(html().getAttribute('data-tema')).toBe(TEMA_PADRAO);
  });

  it('tema que o front não conhece (resposta estranha) vira deu-retorno: nunca uma paleta livre', () => {
    servico.iniciar();
    http
      .expectOne('/api/cliente/identidade')
      .flush({ nome: 'C', nome_exibicao: null, tem_logo: false, tema: 'rosa-choque' });
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
  });

  it('sem tema na resposta (servidor antigo), deu-retorno', () => {
    servico.iniciar();
    http
      .expectOne('/api/cliente/identidade')
      .flush({ nome: 'C', nome_exibicao: null, tem_logo: false });
    expect(html().getAttribute('data-tema')).toBe('deu-retorno');
  });

  it('ao sair do casco o atributo some e a leitura em curso é cancelada', () => {
    servico.iniciar();
    const pedido = http.expectOne('/api/cliente/identidade');
    servico.limpar();
    expect(html().hasAttribute('data-tema')).toBe(false);
    expect(servico.tema()).toBeNull();
    expect(pedido.cancelled).toBe(true);
  });

  it('aplicarSeAtivo só age com o casco aberto', () => {
    servico.aplicarSeAtivo('otimiza');
    expect(html().hasAttribute('data-tema')).toBe(false);
    servico.iniciar();
    http.expectOne('/api/cliente/identidade').flush({ tema: 'deu-retorno' });
    servico.aplicarSeAtivo('otimiza');
    expect(html().getAttribute('data-tema')).toBe('otimiza');
  });

  it('a lista são exatamente as três paletas prontas', () => {
    expect(OPCOES_DE_TEMA.map((o) => o.id)).toEqual([
      'deu-retorno',
      'deu-retorno-escuro',
      'otimiza',
    ]);
    expect(temaValido('otimiza')).toBe(true);
    for (const ruim of ['', 'Otimiza', 'azul', null, undefined, 1, {}])
      expect(temaValido(ruim)).toBe(false);
  });
});
