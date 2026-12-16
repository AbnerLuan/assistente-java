// Spec AS (CAAS.14): o cartão no teste e o anual em 12x no painel. "Plano e pagamento" do responsável (Cadastrar cartão, 12x de R$ 237,00 no cartão) e a ficha de cobrança da equipe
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
  http.match((r) => r.url.endsWith('/dados-cadastrais'));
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

describe('CAAS.14: Plano e pagamento', () => {
  it('o responsável vê "Cadastrar cartão" na mensal não ligada e o botão abre o link do Asaas em outra aba', async () => {
    const aberta = vi.spyOn(window, 'open').mockReturnValue({} as Window);
    const { el, fixture } = await abrirPlano(COBRANCA);
    const botao = el.querySelector('[data-cadastrar-cartao]') as HTMLButtonElement;
    expect(botao).not.toBeNull();
    expect(texto(el.querySelector('[data-cartao-no-teste]'))).toContain('31º dia');
    botao.click();
    http.expectOne({ method: 'POST', url: '/api/conta/cobranca/cartao' }).flush({ link: 'https://sandbox.asaas.test/checkoutSession/show?id=chk_1', expira_em: '2099-01-01T00:00:00Z' });
    await estabilizar(fixture);
    expect(aberta).toHaveBeenCalledWith('https://sandbox.asaas.test/checkoutSession/show?id=chk_1', '_blank');
    expect(texto(el.querySelector('[data-link-do-cartao]'))).toContain('abriu em outra aba');
    expect(el.querySelector('[data-link-do-cartao] a')?.getAttribute('href')).toBe('https://sandbox.asaas.test/checkoutSession/show?id=chk_1');
    aberta.mockRestore();
    fixture.destroy();
  });

  it('se o navegador bloqueia a nova aba (window.open devolve null) não diz que abriu: mostra o link para clicar', async () => {
    const aberta = vi.spyOn(window, 'open').mockReturnValue(null);
    const { el, fixture } = await abrirPlano(COBRANCA);
    (el.querySelector('[data-cadastrar-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/conta/cobranca/cartao' }).flush({ link: 'https://sandbox.asaas.test/checkoutSession/show?id=chk_1', expira_em: '2099-01-01T00:00:00Z' });
    await estabilizar(fixture);
    const aviso = texto(el.querySelector('[data-link-do-cartao]'));
    expect(aviso).not.toContain('abriu em outra aba');
    expect(aviso).toContain('Não foi possível abrir');
    expect(el.querySelector('[data-abrir-o-cartao]')?.getAttribute('href')).toBe('https://sandbox.asaas.test/checkoutSession/show?id=chk_1');
    aberta.mockRestore();
    fixture.destroy();
  });

  it('sem pode_cadastrar_cartao (já ligada ou anual) o botão não aparece, e o cartão confirmado é dito', async () => {
    const { el, fixture } = await abrirPlano({ ...COBRANCA, pode_cadastrar_cartao: false, cartao_confirmado: true, cobranca_ativa: true });
    expect(el.querySelector('[data-cadastrar-cartao]')).toBeNull();
    expect(texto(el.querySelector('[data-cartao-confirmado]'))).toBe('Cartão cadastrado.');
    expect(el.querySelector('[data-parcelado-no-teste]')).toBeNull();
    fixture.destroy();
  });

  it('no "Ver como" da equipe o botão não aparece (só leitura)', async () => {
    const { el, fixture } = await abrirPlano(COBRANCA, { ...PAINEL, responsavel: false, ver_como: { modo: 'ver' } } as unknown as PainelDoCliente);
    expect(el.querySelector('[data-cadastrar-cartao]')).toBeNull();
    fixture.destroy();
  });

  it('o anual parcelado mostra "12x de R$ 237,00 no cartão" no teste e na assinatura', async () => {
    const { el, fixture } = await abrirPlano({
      ...COBRANCA,
      periodicidade: 'anual_parcelado',
      parcelas: 12,
      parcela_centavos: 23700,
      valor_centavos: 284400,
      pode_cadastrar_cartao: false,
      cobranca_ativa: true,
    });
    expect(texto(el.querySelector('[data-teste-plano]'))).toContain('12x de R$ 237,00 no cartão');
    expect(texto(el.querySelector('[data-valor][data-parcelado]')).replace(/\s/g, ' ')).toContain('12x de R$ 237,00 no cartão');
    expect(texto(el)).not.toContain('2.844,00 por mês');
    // o anual em 12x pago antes do vencimento cobra no dia do pagamento (conferido no sandbox): a frase aparece perto da primeira cobrança
    expect(texto(el.querySelector('[data-parcelado-no-teste]'))).toContain('a compra no cartão é feita no dia do pagamento');
    expect(texto(el.querySelector('[data-parcelado-no-teste]'))).toContain('7 dias para desistir contam desse dia');
    fixture.destroy();
  });
});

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

describe('CAAS.14: a ficha de cobrança da equipe', () => {
  it('"Gerar link do cartão" pede o link, mostra e copia', () => {
    const escrever = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: escrever } });
    const f = abrirFicha(FICHA);
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('[data-gerar-link-do-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/equipe/clientes/7/assinatura/asaas/cartao' }).flush({ link: 'https://sandbox.asaas.test/checkoutSession/show?id=chk_1', expira_em: '2099-01-01T00:00:00Z' });
    f.detectChanges();
    expect(texto(el.querySelector('[data-link-do-cartao]'))).toContain('https://sandbox.asaas.test/checkoutSession/show?id=chk_1');
    expect(escrever).toHaveBeenCalledWith('https://sandbox.asaas.test/checkoutSession/show?id=chk_1');
  });

  it('o link da fatura da ligação aparece (não é mais descartado) e o cartão confirmado é dito', () => {
    const f = abrirFicha(FICHA);
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('[data-ligar-cartao]') as HTMLButtonElement).click();
    http.expectOne({ method: 'POST', url: '/api/equipe/clientes/7/assinatura/asaas' }).flush({ asaas_assinatura_id: 'sub_1', link_fatura: 'https://sandbox.asaas.test/i/pay_1' });
    http.expectOne('/api/equipe/clientes/7/cobranca').flush({ ...FICHA, assinatura: { ...FICHA.assinatura!, ligada_no_asaas: true, forma: 'cartao', cartao_confirmado: true } });
    f.detectChanges();
    expect(el.querySelector('[data-link-da-fatura] a')?.getAttribute('href')).toBe('https://sandbox.asaas.test/i/pay_1');
    expect(texto(el.querySelector('[data-cartao-confirmado]'))).toBe('cartão confirmado');
    expect(el.querySelector('[data-gerar-link-do-cartao]')).toBeNull();
  });

  it('o anual 12x tem só o cartão, a troca de periodicidade e o nome certo', () => {
    const f = abrirFicha({ ...FICHA, assinatura: { ...FICHA.assinatura!, periodicidade: 'anual_parcelado' } });
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-periodicidade]'))).toContain('anual 12x no cartão');
    expect(el.querySelector('[data-ligar-boleto]')).toBeNull();
    expect(texto(el.querySelector('[data-ligar-cartao]'))).toContain('anual 12x');
    expect(el.querySelector('[data-gerar-link-do-cartao]')).toBeNull();
    const select = el.querySelector('#troca-periodicidade') as HTMLSelectElement;
    select.value = 'mensal';
    select.dispatchEvent(new Event('change'));
    (el.querySelector('[data-trocar]') as HTMLButtonElement).click();
    const r = http.expectOne({ method: 'PATCH', url: '/api/equipe/clientes/7/assinatura' });
    expect(r.request.body).toEqual({ periodicidade: 'mensal' });
    r.flush({});
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(FICHA);
  });

  it('sem assinatura, "Criar assinatura" oferece "Anual 12x no cartão"', () => {
    const f = abrirFicha({ ...FICHA, assinatura: null });
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('#nova-periodicidade'))).toContain('Anual 12x no cartão');
  });
});
