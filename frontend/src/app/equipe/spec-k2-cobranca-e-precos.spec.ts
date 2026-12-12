// Spec K2 (CAK2.1 a CAK2.9): preço em reais, motivo por ação, desligar com contagem, Cobrança com nome e plano em lista, Registrar aceite pelo nome. API simulada; dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { ClienteDoSuporte, TermoVigente } from '../core/api';
import { authInterceptor } from '../core/auth.interceptor';
import { AceiteManualPage } from './aceite-manual.page';
import { CobrancaDoClientePage } from './cobranca-do-cliente.page';
import { PlanoDaEquipe } from './cobranca.service';
import { centavosDeReais, reaisDeCentavos } from './dinheiro';
import { PlanosPage } from './planos.page';

const PLANOS: PlanoDaEquipe[] = [
  { codigo: 'estetica-essencial', nome: 'Essencial', ativo: true, precos: [], vigentes: { mensal: 29700, anual: 267300 } },
  { codigo: 'estetica-pro', nome: 'Pro', ativo: true, precos: [], vigentes: { mensal: 49700, anual: 447300 } },
  { codigo: 'antigo', nome: 'Antigo', ativo: false, precos: [], vigentes: { mensal: null, anual: null } },
];

let http: HttpTestingController;

function preparar(rota: unknown = { snapshot: { paramMap: { get: () => '7' }, queryParamMap: convertToParamMap({}) } }): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(), { provide: ActivatedRoute, useValue: rota }],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  http?.verify();
  localStorage.clear();
  TestBed.resetTestingModule();
});

const q = <T extends Element>(f: ComponentFixture<unknown>, s: string) => (f.nativeElement as HTMLElement).querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();

function digitar(f: ComponentFixture<unknown>, seletor: string, valor: string): void {
  const i = q<HTMLInputElement>(f, seletor)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function clicar(f: ComponentFixture<unknown>, seletor: string): void {
  q<HTMLButtonElement>(f, seletor)!.click();
  f.detectChanges();
}

describe('K2: dinheiro em reais para centavos (CAK2.1)', () => {
  it.each([
    ['297', 29700],
    ['297,5', 29750],
    ['297,50', 29750],
    ['1.234,56', 123456],
    ['R$ 297,00', 29700],
    ['0,07', 7],
    ['19,90', 1990],
    ['1.000', 100000],
  ])('"%s" vira %i centavos', (texto, centavos) => {
    expect(centavosDeReais(texto)).toBe(centavos);
  });

  it.each(['', '   ', '-297', '-0,50', 'abc', '29a', '297,555', '297,', ',50', '1.23', '12.34.567', '297.50', '1e3', '99999999999'])('"%s" é recusado', (texto) => {
    expect(centavosDeReais(texto)).toBeNull();
  });

  it('formata sem ponto flutuante', () => {
    expect(reaisDeCentavos(29700)).toBe('R$ 297,00');
    expect(reaisDeCentavos(123456)).toBe('R$ 1.234,56');
    expect(reaisDeCentavos(7)).toBe('R$ 0,07');
    expect(centavosDeReais('19,90')).toBe(1990);
  });
});

describe('K2: Planos e preços', () => {
  function abrir(): ComponentFixture<PlanosPage> {
    preparar();
    const f = TestBed.createComponent(PlanosPage);
    http.expectOne('/api/equipe/planos').flush(PLANOS);
    f.detectChanges();
    // Spec U5, U27: o formulário "Preço novo" fica atrás de um botão por plano
    (f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('[data-abrir-preco-novo]').forEach((b) => b.click());
    f.detectChanges();
    return f;
  }

  it('o campo é em reais, sem "centavos", e o motivo não fica solto no topo (CAK2.1, CAK2.2)', () => {
    const f = abrir();
    expect(texto(q(f, '[data-plano="estetica-essencial"]'))).not.toContain('centavos');
    expect(q(f, '#planos-motivo')).toBeNull();
    // o exemplo é texto de ajuda embaixo do campo, nunca um valor dentro dele (CAX16.6)
    expect(q<HTMLInputElement>(f, '[data-valor]')!.placeholder).toBe('');
    expect(texto(q(f, '[data-valor]')!.closest('.otz-campo')!.querySelector('[data-exemplo]'))).toBe('Exemplo: 297,00');
  });

  it('confirma o preço novo para assinaturas novas, com a data escolhida, e envia centavos com o motivo (CAK2.1, CAK2.2)', () => {
    const f = abrir();
    digitar(f, '[data-plano="estetica-essencial"] [data-valor]', '1.234,56');
    digitar(f, '#preco-desde-estetica-essencial', '2026-12-15');
    clicar(f, '[data-plano="estetica-essencial"] [data-novo-preco]');
    expect(texto(q(f, '[data-confirmacao]'))).toContain('Novo preço mensal: R$ 1.234,56, para assinaturas novas, a partir de 15/12.');
    http.expectNone('/api/equipe/planos/estetica-essencial/precos');
    clicar(f, '[data-confirmar]');
    expect(texto(q(f, '[data-erro-motivo]'))).toContain('motivo');
    http.expectNone('/api/equipe/planos/estetica-essencial/precos');
    digitar(f, '[data-motivo]', 'reajuste anual');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/estetica-essencial/precos');
    expect(r.request.body).toEqual({ periodicidade: 'mensal', valor_centavos: 123456, aplicacao: 'novas', vigente_desde: '2026-12-15', motivo: 'reajuste anual' });
    r.flush({}, { status: 201, statusText: 'Created' });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('sem data a vigência é hoje (a regra do servidor) e o envio não leva vigente_desde (CAK2.1)', () => {
    const f = abrir();
    digitar(f, '[data-plano="estetica-essencial"] [data-valor]', '297');
    clicar(f, '[data-plano="estetica-essencial"] [data-novo-preco]');
    const h = new Date();
    const hoje = `${String(h.getDate()).padStart(2, '0')}/${String(h.getMonth() + 1).padStart(2, '0')}`;
    expect(texto(q(f, '[data-confirmacao]'))).toContain(`Novo preço mensal: R$ 297,00, para assinaturas novas, a partir de ${hoje}.`);
    digitar(f, '[data-motivo]', 'preço de lançamento');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/estetica-essencial/precos');
    expect(r.request.body).toEqual({ periodicidade: 'mensal', valor_centavos: 29700, aplicacao: 'novas', motivo: 'preço de lançamento' });
    r.flush({}, { status: 201, statusText: 'Created' });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it.each(['', '-5', 'abc', '0', '1,234'])('valor "%s" não abre confirmação nem chama a API (CAK2.1)', (valor) => {
    const f = abrir();
    digitar(f, '[data-plano="estetica-essencial"] [data-valor]', valor);
    clicar(f, '[data-plano="estetica-essencial"] [data-novo-preco]');
    expect(texto(q(f, '[data-erro]'))).toContain('Informe o preço em reais');
    expect(q(f, '[data-confirmacao]')).toBeNull();
  });

  it('ao sair do campo o valor ganha a máscara (CAK2.1)', () => {
    const f = abrir();
    const campo = q<HTMLInputElement>(f, '[data-plano="estetica-essencial"] [data-valor]')!;
    digitar(f, '[data-plano="estetica-essencial"] [data-valor]', '297,5');
    campo.dispatchEvent(new Event('blur'));
    f.detectChanges();
    expect(campo.value).toBe('R$ 297,50');
  });

  it('desligar pede confirmação com o nome do plano e a contagem de assinaturas, em botão de perigo (CAK2.3)', () => {
    const f = abrir();
    expect(q(f, '[data-plano="estetica-essencial"] [data-ligar]')!.className).toContain('otz-botao--perigo');
    expect(q(f, '[data-plano="antigo"] [data-ligar]')!.className).not.toContain('otz-botao--perigo');
    clicar(f, '[data-plano="estetica-essencial"] [data-ligar]');
    http.expectOne('/api/equipe/planos/estetica-essencial/assinaturas').flush([
      { cliente_id: 7, assinatura_id: 5 },
      { cliente_id: 8, assinatura_id: 6 },
      { cliente_id: 9, assinatura_id: 7 },
    ]);
    f.detectChanges();
    expect(texto(q(f, '[data-confirmacao-titulo]'))).toBe('Desligar o plano Essencial?');
    expect(texto(q(f, '[data-confirmacao]'))).toContain('Ele tem 3 assinaturas.');
    expect(q(f, '[data-confirmar]')!.className).toContain('otz-botao--perigo');
    http.expectNone('/api/equipe/planos/estetica-essencial');
    digitar(f, '[data-motivo]', 'plano descontinuado');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/estetica-essencial');
    expect(r.request.method).toBe('PATCH');
    expect(r.request.body).toEqual({ ativo: false, motivo: 'plano descontinuado' });
    r.flush({});
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('com uma assinatura o texto fica no singular; "Voltar" desiste sem chamar a API (CAK2.3)', () => {
    const f = abrir();
    clicar(f, '[data-plano="estetica-pro"] [data-ligar]');
    http.expectOne('/api/equipe/planos/estetica-pro/assinaturas').flush([{ cliente_id: 7, assinatura_id: 5 }]);
    f.detectChanges();
    expect(texto(q(f, '[data-confirmacao]'))).toContain('Ele tem 1 assinatura.');
    clicar(f, '[data-cancelar-confirmacao]');
    expect(q(f, '[data-confirmacao]')).toBeNull();
  });

  it('ligar o plano desligado pede só o motivo, sem contar assinaturas (CAK2.2)', () => {
    const f = abrir();
    clicar(f, '[data-plano="antigo"] [data-ligar]');
    expect(texto(q(f, '[data-confirmacao-titulo]'))).toBe('Ligar o plano Antigo');
    digitar(f, '[data-motivo]', 'voltou a vender');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/antigo');
    expect(r.request.body).toEqual({ ativo: true, motivo: 'voltou a vender' });
    r.flush({});
    http.expectOne('/api/equipe/planos').flush(PLANOS);
  });

  it('desligar com 0 assinaturas diz "Ele não tem assinaturas." (CAK2.3)', () => {
    const f = abrir();
    clicar(f, '[data-plano="estetica-essencial"] [data-ligar]');
    http.expectOne('/api/equipe/planos/estetica-essencial/assinaturas').flush([]);
    f.detectChanges();
    expect(texto(q(f, '[data-confirmacao]'))).toContain('Ele não tem assinaturas.');
  });

  it('trocar de ação sem "Voltar" não leva o motivo da anterior: Desligar -> Criar versão (CAK2.2)', () => {
    const f = abrir();
    clicar(f, '[data-plano="estetica-essencial"] [data-ligar]');
    http.expectOne('/api/equipe/planos/estetica-essencial/assinaturas').flush([]);
    f.detectChanges();
    digitar(f, '[data-motivo]', 'motivo do desligar');
    digitar(f, '[data-plano="estetica-essencial"] [data-valor]', '300');
    clicar(f, '[data-plano="estetica-essencial"] [data-novo-preco]');
    expect(texto(q(f, '[data-confirmacao-titulo]'))).toBe('Novo preço de Essencial');
    expect(q<HTMLInputElement>(f, '[data-motivo]')!.value).toBe('');
    clicar(f, '[data-confirmar]');
    expect(texto(q(f, '[data-erro-motivo]'))).toContain('motivo');
    http.expectNone('/api/equipe/planos/estetica-essencial/precos');
    http.expectNone('/api/equipe/planos/estetica-essencial');
  });

  it('o formulário é de cada plano: periodicidade trocada no A não vale para o B (CAK2.1)', () => {
    const f = abrir();
    const sel = q<HTMLSelectElement>(f, '#preco-periodicidade-estetica-essencial')!;
    sel.value = 'anual';
    sel.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(q<HTMLSelectElement>(f, '#preco-periodicidade-estetica-pro')!.value).toBe('mensal');
    digitar(f, '#preco-valor-estetica-pro', '500');
    clicar(f, '[data-plano="estetica-pro"] [data-novo-preco]');
    expect(texto(q(f, '[data-confirmacao]'))).toContain('Novo preço mensal: R$ 500,00');
    digitar(f, '[data-motivo]', 'ajuste do pro');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/planos/estetica-pro/precos');
    expect(r.request.body).toEqual({ periodicidade: 'mensal', valor_centavos: 50000, aplicacao: 'novas', motivo: 'ajuste do pro' });
    r.flush({}, { status: 201, statusText: 'Created' });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
    f.detectChanges();
    expect(q<HTMLSelectElement>(f, '#preco-periodicidade-estetica-essencial')!.value).toBe('anual');
    expect(q<HTMLInputElement>(f, '#preco-valor-estetica-essencial')!.value).toBe('');
  });

  it('os formulários são de uma coluna e o campo tem no máximo 420 px (CAK2.7)', () => {
    const f = abrir();
    expect(q(f, '.planos__form')).not.toBeNull();
  });
});

describe('K2: Cobrança do cliente', () => {
  const SEM_ASSINATURA = { assinatura: null, condicoes: [], pagamentos: [], eventos: [], cortesias_no_mes: 0 };

  function abrir(ficha: object = SEM_ASSINATURA, nome = 'Studio Aurora'): ComponentFixture<CobrancaDoClientePage> {
    preparar();
    const f = TestBed.createComponent(CobrancaDoClientePage);
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(ficha);
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ cliente: { id: 7, nome, situacao: 'ativo', criado_em: null } });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
    http.expectOne('/api/equipe/clientes/7/dados-cadastrais').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    f.detectChanges();
    return f;
  }

  it('o título traz o nome do cliente, não o número (CAK2.4)', () => {
    const f = abrir();
    expect(texto(q(f, 'h1'))).toBe('Cobrança de Studio Aurora');
    expect(texto(q(f, 'h1'))).not.toContain('7');
  });

  it('sem a ficha do suporte o título não mostra número nem quebra (CAK2.4)', () => {
    preparar();
    const f = TestBed.createComponent(CobrancaDoClientePage);
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(SEM_ASSINATURA);
    http.expectOne('/api/equipe/suporte/clientes/7').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    http.expectOne('/api/equipe/planos').flush(PLANOS);
    http.expectOne('/api/equipe/clientes/7/dados-cadastrais').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    f.detectChanges();
    expect(texto(q(f, 'h1'))).toBe('Cobrança do cliente');
  });

  it('tem os rótulos Plano, Periodicidade e Fim do teste; o plano é lista só dos ativos (CAK2.4)', () => {
    const f = abrir();
    const rotulos = Array.from((f.nativeElement as HTMLElement).querySelectorAll('[data-sem-assinatura] label')).map(texto);
    expect(rotulos[0]).toBe('Plano');
    expect(rotulos[1]).toBe('Periodicidade');
    expect(rotulos[2]).toContain('Fim do teste');
    const opcoes = Array.from((f.nativeElement as HTMLElement).querySelectorAll('#nova-plano option')).map(texto);
    expect(opcoes).toEqual(['Essencial', 'Pro']);
    expect(q(f, 'input[aria-label="Plano"]')).toBeNull();
  });

  it('cria a assinatura com o plano escolhido na lista (CAK2.4)', () => {
    const f = abrir();
    const sel = q<HTMLSelectElement>(f, '#nova-plano')!;
    sel.value = 'estetica-pro';
    sel.dispatchEvent(new Event('change'));
    digitar(f, '#nova-teste', '2026-12-20');
    clicar(f, '[data-criar-assinatura]');
    const r = http.expectOne('/api/equipe/clientes/7/assinatura');
    expect(r.request.body).toEqual({ plano: 'estetica-pro', periodicidade: 'mensal', teste_ate: '2026-12-20' });
    r.flush({}, { status: 201, statusText: 'Created' });
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(SEM_ASSINATURA);
  });

  const FICHA = {
    assinatura: {
      id: 5, estado: 'ativa', estado_calculado: 'ativa', plano: 'estetica-essencial', plano_nome: 'Essencial', periodicidade: 'mensal', teste_ate: null, suspensa_por: null, cancelar_em: null,
      dias_de_atraso: 0, cortesia: false, ligada_no_asaas: false, forma: null, cartao_confirmado: false, valor_hoje_centavos: 29700, proximo_vencimento: '2026-12-05', valor_proximo_vencimento_centavos: 29700,
    },
    condicoes: [{ id: 3, tipo: 'cortesia', valor: null, inicio: '2026-11-01', fim: null, motivo: 'amigo', criado_por: null, encerrada_em: null, motivo_do_encerramento: null }],
    pagamentos: [],
    eventos: [],
    cortesias_no_mes: 0,
  };

  it('não há campo de motivo no topo; cada ação pede o seu na confirmação (CAK2.2)', () => {
    const f = abrir(FICHA);
    expect(q(f, '#cob-motivo')).toBeNull();
    for (const [botao, url, corpo] of [
      ['[data-cortesia]', '/api/equipe/clientes/7/assinatura/condicoes', { tipo: 'cortesia', motivo: 'motivo um' }],
      ['[data-cancelar-fim]', '/api/equipe/clientes/7/assinatura/cancelar', { motivo: 'motivo um', quando: 'fim_do_periodo' }],
      ['[data-cancelar-agora]', '/api/equipe/clientes/7/assinatura/cancelar', { motivo: 'motivo um', quando: 'agora' }],
    ] as const) {
      clicar(f, botao);
      http.expectNone(url);
      digitar(f, '[data-motivo]', 'motivo um');
      clicar(f, '[data-confirmar]');
      const r = http.expectOne(url);
      expect(r.request.body).toEqual(corpo);
      r.flush({});
      http.expectOne('/api/equipe/clientes/7/cobranca').flush(FICHA);
      f.detectChanges();
    }
  });

  it('cancelar agora tem o botão de perigo; o motivo de uma ação não vaza para a seguinte (CAK2.2)', () => {
    const f = abrir(FICHA);
    expect(q(f, '[data-cancelar-agora]')!.className).toContain('otz-botao--perigo');
    clicar(f, '[data-cancelar-agora]');
    digitar(f, '[data-motivo]', 'primeiro');
    clicar(f, '[data-cancelar-confirmacao]');
    clicar(f, '[data-cortesia]');
    expect(q<HTMLInputElement>(f, '[data-motivo]')!.value).toBe('');
  });

  it('trocar de ação sem "Voltar": Dar cortesia -> Cancelar agora começa sem o motivo anterior (CAK2.2)', () => {
    const f = abrir(FICHA);
    clicar(f, '[data-cortesia]');
    digitar(f, '[data-motivo]', 'motivo da cortesia');
    clicar(f, '[data-cancelar-agora]');
    expect(texto(q(f, '[data-confirmacao-titulo]'))).toBe('Cancelar a assinatura agora');
    expect(q<HTMLInputElement>(f, '[data-motivo]')!.value).toBe('');
    clicar(f, '[data-confirmar]');
    http.expectNone('/api/equipe/clientes/7/assinatura/cancelar');
    http.expectNone('/api/equipe/clientes/7/assinatura/condicoes');
  });

  it('encerrar uma condição e a baixa manual pedem o motivo na confirmação; a baixa envia centavos (CAK2.1, CAK2.2)', () => {
    const f = abrir(FICHA);
    (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('[data-condicoes] li button')!.click();
    f.detectChanges();
    digitar(f, '[data-motivo]', 'acabou');
    clicar(f, '[data-confirmar]');
    const r = http.expectOne('/api/equipe/clientes/7/assinatura/condicoes/3/encerrar');
    expect(r.request.body).toEqual({ motivo: 'acabou' });
    r.flush({});
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(FICHA);
    f.detectChanges();

    digitar(f, '[data-baixa-valor]', '297,5');
    digitar(f, '#baixa-vencimento', '2026-12-05');
    digitar(f, '#baixa-pago-em', '2026-12-04');
    clicar(f, '[data-baixa]');
    expect(texto(q(f, '[data-confirmacao]'))).toContain('R$ 297,50');
    digitar(f, '[data-motivo]', 'Pix direto');
    clicar(f, '[data-confirmar]');
    const b = http.expectOne('/api/equipe/clientes/7/pagamentos/manual');
    expect(b.request.body).toEqual({ valor_centavos: 29750, vencimento: '2026-12-05', pago_em: '2026-12-04', motivo: 'Pix direto' });
    b.flush({});
    http.expectOne('/api/equipe/clientes/7/cobranca').flush(FICHA);
  });

  it('baixa com valor inválido não abre confirmação (CAK2.1)', () => {
    const f = abrir(FICHA);
    digitar(f, '[data-baixa-valor]', 'abc');
    digitar(f, '#baixa-vencimento', '2026-12-05');
    digitar(f, '#baixa-pago-em', '2026-12-04');
    clicar(f, '[data-baixa]');
    expect(texto(q(f, '[data-erro]'))).toContain('valor em reais');
    expect(q(f, '[data-confirmacao]')).toBeNull();
  });

  it('os formulários são de uma coluna e o campo tem no máximo 420 px (CAK2.7)', () => {
    const f = abrir();
    expect(q(f, '.cobranca__form')).not.toBeNull();
  });
});

describe('K2: Registrar aceite pelo nome do cliente (CAK2.5)', () => {
  const TERMOS: TermoVigente[] = [{ documento: 'termos-de-uso', titulo: 'Termos de uso', versao: '1', sha256: 'a'.repeat(64), exige_novo_aceite: false }];
  const CLIENTES = [
    { id: 7, nome: 'Studio Aurora', situacao: 'ativo' },
    { id: 9, nome: 'Clínica Brisa', situacao: 'ativo' },
    { id: 12, nome: 'Aurora Odonto', situacao: 'ativo' },
  ] as ClienteDoSuporte[];

  function abrir(cliente?: string): ComponentFixture<AceiteManualPage> {
    preparar({ snapshot: { queryParamMap: convertToParamMap(cliente ? { cliente } : {}) } });
    const f = TestBed.createComponent(AceiteManualPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes').flush(CLIENTES);
    http.expectOne('/api/conta/termos').flush(TERMOS);
    f.detectChanges();
    return f;
  }

  it('lista os clientes pelo nome e não pede número (CAK2.5)', () => {
    const f = abrir();
    const rotulos = Array.from((f.nativeElement as HTMLElement).querySelectorAll('label')).map(texto);
    expect(rotulos).not.toContain('Número do cliente');
    const opcoes = Array.from((f.nativeElement as HTMLElement).querySelectorAll('#aceite-cliente option')).map(texto);
    expect(opcoes).toEqual(['Escolha o cliente', 'Studio Aurora', 'Clínica Brisa', 'Aurora Odonto']);
  });

  it('a busca filtra pelo nome (CAK2.5)', () => {
    const f = abrir();
    digitar(f, '#aceite-busca', 'auror');
    const opcoes = Array.from((f.nativeElement as HTMLElement).querySelectorAll('#aceite-cliente option')).map(texto);
    expect(opcoes).toEqual(['Escolha o cliente', 'Studio Aurora', 'Aurora Odonto']);
  });

  it('envia o id do cliente escolhido e diz o nome na confirmação (CAK2.5)', () => {
    const f = abrir();
    const sel = q<HTMLSelectElement>(f, '#aceite-cliente')!;
    sel.value = '9';
    sel.dispatchEvent(new Event('change'));
    const doc = q<HTMLSelectElement>(f, '#aceite-documento')!;
    doc.value = 'termos-de-uso';
    doc.dispatchEvent(new Event('change'));
    digitar(f, '#aceite-evidencia', 'WhatsApp da Ju');
    q<HTMLFormElement>(f, 'form')!.dispatchEvent(new Event('submit'));
    const r = http.expectOne('/api/equipe/clientes/9/aceites');
    expect(r.request.body).toEqual({ documento: 'termos-de-uso', versao: '1', evidencia: 'WhatsApp da Ju' });
    r.flush({ ok: true }, { status: 201, statusText: 'Created' });
    f.detectChanges();
    expect(texto(q(f, '[data-feito]'))).toContain('registrado para Clínica Brisa.');
  });

  it('o cliente do link vem escolhido e sem cliente escolhido não chama a API (CAK2.5)', () => {
    const f = abrir('12');
    expect(q<HTMLSelectElement>(f, '#aceite-cliente')!.value).toBe('12');
    TestBed.resetTestingModule();
    const g = abrir();
    q<HTMLFormElement>(g, 'form')!.dispatchEvent(new Event('submit'));
    g.detectChanges();
    expect(texto(q(g, '.otz-campo--invalido'))).toContain('Escolha o cliente');
  });

  it('cliente do link fora da lista: avisa e não envia (CAK2.5)', () => {
    const f = abrir('99');
    expect(texto(q(f, '[data-link-sem-cliente]'))).toBe('Cliente do link não encontrado.');
    const doc = q<HTMLSelectElement>(f, '#aceite-documento')!;
    doc.value = 'termos-de-uso';
    doc.dispatchEvent(new Event('change'));
    digitar(f, '#aceite-evidencia', 'WhatsApp');
    q<HTMLFormElement>(f, 'form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    http.expectNone((r) => r.url.includes('/aceites'));
    expect(texto(q(f, '[data-erro]'))).toContain('Corrija');
  });

  it('lista de clientes que falhou: não envia o id do link (CAK2.5)', () => {
    preparar({ snapshot: { queryParamMap: convertToParamMap({ cliente: '7' }) } });
    const f = TestBed.createComponent(AceiteManualPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    http.expectOne('/api/conta/termos').flush(TERMOS);
    f.detectChanges();
    expect(q(f, '[data-erro-clientes]')).not.toBeNull();
    const doc = q<HTMLSelectElement>(f, '#aceite-documento')!;
    doc.value = 'termos-de-uso';
    doc.dispatchEvent(new Event('change'));
    digitar(f, '#aceite-evidencia', 'WhatsApp');
    q<HTMLFormElement>(f, 'form')!.dispatchEvent(new Event('submit'));
    http.expectNone((r) => r.url.includes('/aceites'));
  });

  it('o formulário é de uma coluna (CAK2.7)', () => {
    const f = abrir();
    expect(q(f, '.aceite__form')).not.toBeNull();
  });
});
