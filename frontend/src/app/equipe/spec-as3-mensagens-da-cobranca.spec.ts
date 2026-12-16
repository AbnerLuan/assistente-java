// Spec AS3 (CAAS3.5): as frases das recusas da cobrança, nas telas da equipe e do cliente.
// (cabeçalho herdado) o cartão no teste e o anual em 12x no painel. "Plano e pagamento" do responsável (Cadastrar cartão, 12x de R$ 237,00 no cartão) e a ficha de cobrança da equipe
// (Gerar link do cartão, link da fatura da ligação, cartão confirmado, troca de periodicidade). Componentes reais, API simulada, dados sintéticos.
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import { AguardandoService } from '../atendimento/aguardando.service';
import { PAINEL_DE_OPERACAO, PainelDoCliente, PainelDoClienteService } from '../cliente/painel-do-cliente.service';
import { PlanoPage } from '../cliente/plano.page';
import { estabilizar, texto } from '../test/spec40';
import { CobrancaDoClientePage } from './cobranca-do-cliente.page';
import { FichaDaCobranca } from './cobranca.service';
import { FRASE_GENERICA_DA_COBRANCA, mensagemDaCobranca } from '../shared/mensagens-da-cobranca';
import { HttpErrorResponse } from '@angular/common/http';

@Component({ template: '' })
class Vazio {}

class AguardandoFalso {
  readonly total = () => 0;
  readonly temFila = () => false;
  readonly lista = () => [];
  readonly acompanhar = vi.fn();
}

const PAINEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Clínica Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'conta'],
  suporte: { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000?text=Ol%C3%A1' },
};

const COBRANCA = {
  estado: 'teste',
  teste_ate: '2099-12-05',
  dias_de_atraso: 0,
  suspensao_em: null,
  cortesia: false,
  cobranca_ativa: false,
  plano: 'Essencial',
  periodicidade: 'mensal',
  parcelas: null,
  parcela_centavos: null,
  cartao_confirmado: false,
  pode_cadastrar_cartao: true,
  valor_centavos: 29700,
  proximo_vencimento: '2099-12-05',
  historico: [],
};

let http: HttpTestingController;

function preparar(extra: object[] = []): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: AguardandoService, useClass: AguardandoFalso },
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: { get: () => '7' } } } },
      ...extra,
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http?.match((r) => r.url.endsWith('/dados-cadastrais'));
  localStorage.clear();
});

async function abrirPlano(cobranca: object, painel: PainelDoCliente = PAINEL): Promise<{ el: HTMLElement; fixture: ComponentFixture<PlanoPage> }> {
  preparar();
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  const fixture = TestBed.createComponent(PlanoPage);
  fixture.detectChanges();
  http.expectOne('/api/cliente/uso').flush({ mes: '2099-12', respostas_da_ia: 1, franquia: 3000, situacao: 'normal' });
  http.expectOne('/api/conta/cobranca').flush(cobranca);
  await estabilizar(fixture);
  return { el: fixture.nativeElement as HTMLElement, fixture };
}

const FICHA: FichaDaCobranca = {
  assinatura: {
    id: 5,
    estado: 'teste',
    estado_calculado: 'teste',
    plano: 'estetica-essencial',
    plano_nome: 'Essencial',
    periodicidade: 'mensal',
    teste_ate: '2099-12-05',
    suspensa_por: null,
    cancelar_em: null,
    dias_de_atraso: 0,
    cortesia: false,
    ligada_no_asaas: false,
    forma: null,
    cartao_confirmado: false,
    valor_hoje_centavos: 29700,
    proximo_vencimento: '2099-12-05',
    valor_proximo_vencimento_centavos: 29700,
  },
  condicoes: [],
  pagamentos: [],
  eventos: [],
  cortesias_no_mes: 0,
};

function abrirFicha(ficha: FichaDaCobranca): ComponentFixture<CobrancaDoClientePage> {
  preparar();
  const f = TestBed.createComponent(CobrancaDoClientePage);
  http.expectOne('/api/equipe/clientes/7/cobranca').flush(ficha);
  http.expectOne('/api/equipe/suporte/clientes/7').flush({ cliente: { id: 7, nome: 'Studio Aurora', situacao: 'ativo', criado_em: null } });
  http.expectOne('/api/equipe/planos').flush([]);
  f.detectChanges();
  return f;
}


const CODIGOS = ['checkout_em_aberto', 'plano_sem_parcelado', 'parcelado_so_no_cartao', 'dados_de_cobranca', 'telefone_obrigatorio', 'asaas_indisponivel', 'ligacao_em_curso', 'assinatura_cancelada', 'nao_e_mensal', 'ja_ligada', 'assinatura_sem_preco', 'nao_ligado'];

function erro(status: number, detail: unknown): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { detail } });
}

describe('CAAS3.5: o mapa das frases', () => {
  it.each(CODIGOS)('o código %s vira frase para a equipe e para o cliente, nunca o código', (codigo) => {
    for (const quem of ['equipe', 'cliente'] as const) {
      const frase = mensagemDaCobranca(erro(422, codigo), quem);
      expect(frase).not.toContain(codigo);
      expect(frase.length).toBeGreaterThan(10);
    }
  });

  it('a equipe é dita qual campo preencher; o cliente é mandado ao suporte', () => {
    expect(mensagemDaCobranca(erro(422, 'telefone_obrigatorio'), 'equipe')).toContain('telefone do responsável');
    expect(mensagemDaCobranca(erro(422, 'telefone_obrigatorio'), 'equipe')).toContain('Dados cadastrais');
    expect(mensagemDaCobranca(erro(422, 'dados_de_cobranca'), 'equipe')).toContain('Dados cadastrais');
    expect(mensagemDaCobranca(erro(422, 'telefone_obrigatorio'), 'cliente')).toContain('suporte');
    expect(mensagemDaCobranca(erro(422, 'dados_de_cobranca'), 'cliente')).toContain('suporte');
  });

  it('código desconhecido vira a frase genérica, nunca o código', () => {
    for (const quem of ['equipe', 'cliente'] as const) {
      const frase = mensagemDaCobranca(erro(409, 'codigo_que_nao_existe'), quem);
      expect(frase).toBe(FRASE_GENERICA_DA_COBRANCA);
      expect(frase).not.toContain('codigo_que_nao_existe');
    }
    expect(FRASE_GENERICA_DA_COBRANCA).toBe('Não foi possível concluir. Tente de novo em instantes.');
  });

  it('código desconhecido (maiúsculas, hífen, ponto, protótipo) vira a genérica; texto livre aparece como veio para a equipe e vira genérica para o cliente', () => {
    for (const d of ['ABC', 'codigo-novo', 'a.b', '__proto__', 'constructor']) {
      for (const quem of ['equipe', 'cliente'] as const) expect(mensagemDaCobranca(erro(404, d), quem)).toBe(FRASE_GENERICA_DA_COBRANCA);
    }
    expect(mensagemDaCobranca(erro(404, 'O cliente não tem assinatura'), 'equipe')).toBe('O cliente não tem assinatura');
    expect(mensagemDaCobranca(erro(404, 'O cliente não tem assinatura'), 'cliente')).toBe(FRASE_GENERICA_DA_COBRANCA);
  });
});

describe('CAAS3.5: nas telas', () => {
  it('"Gerar link do cartão" da equipe mostra a frase do telefone, não o código', () => {
    const f = abrirFicha(FICHA);
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('[data-gerar-link-do-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/equipe/clientes/7/assinatura/asaas/cartao' }).flush({ detail: 'telefone_obrigatorio' }, { status: 422, statusText: 'Unprocessable' });
    f.detectChanges();
    const erroNaTela = texto(el.querySelector('[data-erro]'));
    expect(erroNaTela).toContain('telefone do responsável');
    expect(erroNaTela).not.toContain('telefone_obrigatorio');
  });

  it('as outras ações da equipe (sincronizar) seguem mostrando o detail como antes da AS3', () => {
    const f = abrirFicha(FICHA);
    const el = f.nativeElement as HTMLElement;
    (f.componentInstance as unknown as { sincronizar(): void }).sincronizar();
    http.expectOne({ method: 'POST', url: '/api/equipe/clientes/7/assinatura/asaas/sincronizar' }).flush({ detail: 'nao_ligado' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro]'))).toBe('nao_ligado');
  });

  it('a equipe vê a frase do Asaas fora do ar em vez de asaas_indisponivel', () => {
    const f = abrirFicha(FICHA);
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('[data-gerar-link-do-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/equipe/clientes/7/assinatura/asaas/cartao' }).flush({ detail: 'asaas_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-erro]'))).not.toContain('asaas_indisponivel');
    expect(texto(el.querySelector('[data-erro]'))).toContain('Asaas');
  });

  it('"Cadastrar cartão" do cliente mostra a frase do suporte para dados_de_cobranca e a genérica para código novo', async () => {
    const { el, fixture } = await abrirPlano(COBRANCA);
    (el.querySelector('[data-cadastrar-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/conta/cobranca/cartao' }).flush({ detail: 'telefone_obrigatorio' }, { status: 422, statusText: 'Unprocessable' });
    await estabilizar(fixture);
    expect(texto(el)).toContain('Fale com o suporte');
    expect(texto(el)).not.toContain('telefone_obrigatorio');
    (el.querySelector('[data-cadastrar-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/conta/cobranca/cartao' }).flush({ detail: 'algo_novo' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(fixture);
    expect(texto(el)).toContain(FRASE_GENERICA_DA_COBRANCA);
    expect(texto(el)).not.toContain('algo_novo');
    fixture.destroy();
  });
});
