// Spec D, entrega D2 (CAD2.1 a CAD2.9): Minha conta com os dados do negócio, do responsável e de cobrança, o aviso no Início e a linha em Plano e pagamento.
// Componentes reais, API simulada, dados sintéticos (nenhum CPF, CNPJ ou endereço real: os documentos abaixo têm só dígitos de teste válidos).
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Eu } from '../core/api';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { estabilizar, lerArquivo, texto } from '../test/spec40';
import { ContaPage } from './conta.page';
import {
  documentoEscondido,
  mascararCep,
  mascararDocumentoDoTipo,
  mascararTelefone,
} from './dados-cadastrais';
import { InicioPage } from './inicio.page';
import {
  PAINEL_DE_OPERACAO,
  PainelDoCliente,
  PainelDoClienteService,
} from './painel-do-cliente.service';
import { PlanoPage } from './plano.page';

@Component({ template: '' })
class Vazio {}

const CPF = '52998224725'; // válido (dígitos de teste)
const CNPJ = '11222333000181'; // válido (dígitos de teste)
const SUPORTE = { whatsapp: '5500000000000', link: 'https://wa.me/5500000000000' };

const RESPONSAVEL: PainelDoCliente = {
  ...PAINEL_DE_OPERACAO,
  modo: 'cliente',
  cliente: { nome: 'Negócio Exemplo', nome_exibicao: null, tem_logo: false },
  responsavel: true,
  menu: ['inicio', 'conversas', 'esperando', 'configurar', 'whatsapp', 'equipe', 'plano', 'conta'],
  suporte: SUPORTE,
};
const CONVIDADO: PainelDoCliente = { ...RESPONSAVEL, responsavel: false, menu: ['inicio', 'conversas', 'conta'] };

const VAZIA = {
  tipo_pessoa: null,
  nome_do_negocio: 'Studio Exemplo',
  nome_legal: null,
  documento: null,
  responsavel_nome: null,
  responsavel_papel: null,
  responsavel_telefone: null,
  responsavel_email: null,
  responsavel_cpf: null,
  cep: null,
  logradouro: null,
  numero: null,
  complemento: null,
  bairro: null,
  cidade: null,
  uf: null,
  codigo_ibge: null,
  email_fiscal: null,
};

const COMPLETA = {
  ...VAZIA,
  tipo_pessoa: 'juridica',
  nome_legal: 'Exemplo Serviços Ltda',
  documento: CNPJ,
  responsavel_nome: 'Ana Exemplo',
  responsavel_papel: 'dono',
  responsavel_telefone: '42999998888',
  responsavel_email: 'ana@example.com',
  responsavel_cpf: CPF,
  cep: '01001000',
  logradouro: 'Rua Exemplo',
  numero: '100',
  complemento: 'Sala 2',
  bairro: 'Centro',
  cidade: 'Cidade Exemplo',
  uf: 'SP',
  codigo_ibge: '3550308',
  email_fiscal: 'nota@example.com',
};

function visao(dados: Record<string, string | null>, extra: Record<string, unknown> = {}) {
  return {
    versao: 3,
    atualizado_em: '2026-11-28T10:00:00',
    dados,
    completo: true,
    faltando: [],
    pode_trocar_documento: true,
    somente_leitura: false,
    ...extra,
  };
}

const INCOMPLETA = visao(
  { ...VAZIA, tipo_pessoa: 'fisica', nome_legal: 'Ana Exemplo', documento: CPF },
  {
    completo: false,
    faltando: [
      'responsavel_nome',
      'responsavel_papel',
      'responsavel_telefone',
      'responsavel_email',
      'cep',
      'logradouro',
      'numero',
      'bairro',
      'cidade',
      'uf',
      'email_fiscal',
    ],
  },
);

function eu(): Eu {
  return {
    tipo: 'usuario',
    id: 1,
    login: 'ana@example.com',
    nome: 'Ana Exemplo',
    trocar_senha: false,
    perfil: 'ATENDIMENTO',
    permissoes: {},
  } as unknown as Eu;
}

function preparar(painel: PainelDoCliente): HttpTestingController {
  localStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [provideRouter([{ path: '**', component: Vazio }]), provideHttpClient(), provideHttpClientTesting()],
  });
  TestBed.inject(PainelDoClienteService).painel.set(painel);
  TestBed.inject(EuService).eu.set(eu());
  return TestBed.inject(HttpTestingController);
}

afterEach(() => localStorage.clear());

interface Tela {
  http: HttpTestingController;
  fixture: ComponentFixture<ContaPage>;
  el: HTMLElement;
}

async function abrirConta(painel: PainelDoCliente, ficha: object): Promise<Tela> {
  const http = preparar(painel);
  const fixture = TestBed.createComponent(ContaPage);
  fixture.detectChanges();
  http.expectOne('/api/conta/termos').flush([]);
  http.expectOne('/api/conta/aceites').flush([]);
  http.expectOne('/api/conta/dados-cadastrais').flush(ficha);
  for (const outro of http.match(() => true))
    outro.flush({ nome: 'Negócio', nome_exibicao: null, tem_logo: false, tema: 'deu-retorno' });
  await estabilizar(fixture);
  return { http, fixture, el: fixture.nativeElement as HTMLElement };
}

const bloco = (el: HTMLElement, nome: string): HTMLElement => el.querySelector(`[data-bloco="${nome}"]`)!;
const clicar = async (t: Tela, e: Element | null): Promise<void> => {
  (e as HTMLElement).click();
  await estabilizar(t.fixture);
};
const campo = (b: HTMLElement, nome: string): HTMLInputElement =>
  b.querySelector(`[data-campo="${nome}"] input, [data-campo="${nome}"] select`) as HTMLInputElement;
async function digitar(t: Tela, c: HTMLInputElement, valor: string): Promise<void> {
  c.value = valor;
  c.dispatchEvent(new Event('input', { bubbles: true }));
  await estabilizar(t.fixture);
}
function salvarPedido(t: Tela): TestRequest {
  const pedidos = t.http.match((r) => r.method === 'PUT' && r.url === '/api/conta/dados-cadastrais');
  expect(pedidos).toHaveLength(1);
  return pedidos[0];
}

describe('CAD2.1: os blocos e a ordem', () => {
  it('Minha conta mostra Dados do negócio, Responsável e Dados de cobrança depois do acesso e antes dos documentos', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const titulos = Array.from(t.el.querySelectorAll('[data-secao] > h2')).map((h) => texto(h));
    expect(titulos).toEqual([
      'Seus dados',
      'Dados do negócio',
      'Responsável',
      'Dados de cobrança',
      'Seu negócio no painel',
      'Documentos',
    ]);
    // nenhum texto novo diz "clínica"
    for (const nome of ['negocio', 'responsavel', 'cobranca']) {
      expect(texto(t.el.querySelector(`[data-secao="${nome}"]`)).toLowerCase()).not.toContain('clínica');
    }
    t.fixture.destroy();
  });

  it('em leitura mostra os dados salvos, sem traços, e a data da última alteração', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const negocio = texto(bloco(t.el, 'negocio'));
    expect(negocio).toContain('Studio Exemplo');
    expect(negocio).toContain('Atualizado em 28/11/2026');
    const resp = texto(bloco(t.el, 'responsavel'));
    expect(resp).toContain('Ana Exemplo');
    expect(resp).toContain('Dono');
    expect(resp).toContain('(42) 99999-8888');
    expect(resp).toContain('529.982.247-25');
    const cobranca = texto(bloco(t.el, 'cobranca'));
    expect(cobranca).toContain('Usamos estes dados para emitir a sua nota fiscal.');
    expect(cobranca).toContain('Empresa');
    expect(cobranca).toContain('11.222.333/0001-81');
    expect(cobranca).toContain('01001-000');
    expect(cobranca).toContain('Rua Exemplo, 100, Sala 2');
    expect(cobranca).toContain('Cidade Exemplo/SP');
    expect(t.el.querySelector('[data-faltam]')).toBeNull();
    t.fixture.destroy();
  });

  it('o bloco incompleto mostra "Faltam: ..." com só os campos dele, em vez de traços', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    expect(texto(bloco(t.el, 'negocio'))).not.toContain('Faltam');
    expect(texto(bloco(t.el, 'responsavel').querySelector('[data-faltam]'))).toBe(
      'Faltam: nome do responsável, papel, telefone de contato, e-mail do responsável',
    );
    expect(texto(bloco(t.el, 'cobranca').querySelector('[data-faltam]'))).toBe(
      'Faltam: CEP, rua, número, bairro, cidade, UF, e-mail para a nota fiscal',
    );
    expect(texto(bloco(t.el, 'cobranca'))).not.toContain('—');
    t.fixture.destroy();
  });
});

describe('CAD2.2: Editar, Cancelar e Salvar', () => {
  it('"Editar" abre só aquele bloco; os outros esperam; "Cancelar" descarta o que foi digitado', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-editar]'));
    expect(bloco(t.el, 'negocio').querySelector('[data-edicao]')).not.toBeNull();
    expect(bloco(t.el, 'responsavel').querySelector('[data-edicao]')).toBeNull();
    // um aberto por vez: o "Editar" dos outros fica desligado
    expect((bloco(t.el, 'responsavel').querySelector('[data-editar]') as HTMLButtonElement).disabled).toBe(true);
    await digitar(t, campo(bloco(t.el, 'negocio'), 'nome_do_negocio'), 'Outro Nome');
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-cancelar]'));
    expect(bloco(t.el, 'negocio').querySelector('[data-edicao]')).toBeNull();
    expect(texto(bloco(t.el, 'negocio'))).toContain('Studio Exemplo');
    expect(texto(bloco(t.el, 'negocio'))).not.toContain('Outro Nome');
    t.http.expectNone((r) => r.method === 'PUT');
    // reaberto, volta ao salvo
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-editar]'));
    expect(campo(bloco(t.el, 'negocio'), 'nome_do_negocio').value).toBe('Studio Exemplo');
    t.fixture.destroy();
  });

  it('"Salvar" envia só os campos do bloco, mostra "Dados salvos." e a data nova', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-editar]'));
    await digitar(t, campo(bloco(t.el, 'negocio'), 'nome_do_negocio'), 'Outro Nome');
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-salvar]'));
    const pedido = salvarPedido(t);
    expect(pedido.request.body).toEqual({ nome_do_negocio: 'Outro Nome' });
    pedido.flush(
      visao({ ...COMPLETA, nome_do_negocio: 'Outro Nome' }, { versao: 4, atualizado_em: '2026-11-29T09:30:00' }),
    );
    await estabilizar(t.fixture);
    const b = bloco(t.el, 'negocio');
    expect(b.querySelector('[data-edicao]')).toBeNull();
    expect(texto(b.querySelector('[data-salvo]'))).toBe('Dados salvos.');
    expect(texto(b)).toContain('Outro Nome');
    expect(texto(b.querySelector('[data-atualizado]'))).toBe('Atualizado em 29/11/2026');
    t.fixture.destroy();
  });

  it('o Responsável envia só os campos dele (sem tipo nem documento)', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const b = bloco(t.el, 'responsavel');
    await clicar(t, b.querySelector('[data-editar]'));
    await digitar(t, campo(b, 'responsavel_telefone'), '(42) 3333-4444');
    await clicar(t, b.querySelector('[data-salvar]'));
    expect(salvarPedido(t).request.body).toEqual({
      responsavel_nome: 'Ana Exemplo',
      responsavel_papel: 'dono',
      responsavel_telefone: '4233334444',
      responsavel_email: 'ana@example.com',
      responsavel_cpf: CPF,
    });
    t.fixture.destroy();
  });

  it('erros 422 do servidor aparecem no campo certo, com o foco nele, e o bloco continua aberto', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    await clicar(t, b.querySelector('[data-salvar]'));
    salvarPedido(t).flush(
      {
        detail: [
          { loc: ['body', 'email_fiscal'], msg: 'Value error, e-mail inválido', type: 'value_error' },
          { loc: ['body', 'numero'], msg: 'String should have at most 20 characters', type: 'string_too_long' },
        ],
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await estabilizar(t.fixture);
    expect(b.querySelector('[data-edicao]')).not.toBeNull();
    expect(texto(b.querySelector('[data-campo="email_fiscal"] [data-erro-campo]'))).toBe('E-mail inválido.');
    expect(texto(b.querySelector('[data-campo="numero"] [data-erro-campo]'))).toBe('No máximo 20 caracteres.');
    expect(campo(b, 'email_fiscal').getAttribute('aria-invalid')).toBe('true');
    expect(b.querySelector('[data-salvo]')).toBeNull();
    t.fixture.destroy();
  });

  it('erro fora de campo (409 de conflito) aparece no topo do bloco', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const b = bloco(t.el, 'negocio');
    await clicar(t, b.querySelector('[data-editar]'));
    await clicar(t, b.querySelector('[data-salvar]'));
    salvarPedido(t).flush({ detail: 'conflito_de_versao' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(t.fixture);
    expect(texto(b.querySelector('[data-erro-geral]'))).toContain('Os dados mudaram em outro lugar');
    expect(b.querySelector('[data-edicao]')).not.toBeNull();
    t.fixture.destroy();
  });
});

describe('máscaras, teclado e preenchimento automático (D2.4)', () => {
  it('CPF, CNPJ, CEP e telefone têm máscara e limite', () => {
    expect(mascararDocumentoDoTipo('52998224725999', 'fisica')).toBe('529.982.247-25');
    expect(mascararDocumentoDoTipo('11222333000181', 'juridica')).toBe('11.222.333/0001-81');
    expect(mascararDocumentoDoTipo('1122233', 'juridica')).toBe('11.222.33');
    expect(mascararCep('01001000')).toBe('01001-000');
    expect(mascararCep('0100')).toBe('0100');
    expect(mascararTelefone('4299999888877')).toBe('(42) 99999-8888');
    expect(mascararTelefone('4233334444')).toBe('(42) 3333-4444');
    expect(mascararTelefone('4')).toBe('(4');
    expect(documentoEscondido(CPF)).toBe('***.982.247-**');
    expect(documentoEscondido(CNPJ)).toBe('**.***.333/0001-**');
  });

  it('os campos do formulário trazem inputmode, autocomplete e limite certos, e a máscara age ao digitar', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const resp = bloco(t.el, 'responsavel');
    await clicar(t, resp.querySelector('[data-editar]'));
    const tel = campo(resp, 'responsavel_telefone');
    expect(tel.getAttribute('inputmode')).toBe('numeric');
    expect(tel.getAttribute('autocomplete')).toBe('tel');
    expect(tel.getAttribute('maxlength')).toBe('15');
    await digitar(t, tel, '42abc98887777');
    expect(tel.value).toBe('(42) 9888-7777');
    expect(campo(resp, 'responsavel_email').getAttribute('autocomplete')).toBe('email');
    expect(campo(resp, 'responsavel_nome').getAttribute('autocomplete')).toBe('name');
    const cpf = campo(resp, 'responsavel_cpf');
    expect(cpf.getAttribute('inputmode')).toBe('numeric');
    expect(cpf.getAttribute('maxlength')).toBe('14');
    expect(texto(resp.querySelector('[data-campo="responsavel_cpf"] label'))).toContain('opcional');
    expect(texto(resp)).toContain('Para a nossa equipe falar com você. Não é o número atendido pela IA.');
    await clicar(t, resp.querySelector('[data-cancelar]'));

    const cob = bloco(t.el, 'cobranca');
    await clicar(t, cob.querySelector('[data-editar]'));
    expect(campo(cob, 'cep').getAttribute('autocomplete')).toBe('postal-code');
    expect(campo(cob, 'cep').getAttribute('inputmode')).toBe('numeric');
    expect(campo(cob, 'cep').getAttribute('maxlength')).toBe('9');
    expect(campo(cob, 'nome_legal').getAttribute('autocomplete')).toBe('organization');
    expect(campo(cob, 'email_fiscal').getAttribute('autocomplete')).toBe('email');
    expect(campo(cob, 'documento').getAttribute('inputmode')).toBe('numeric');
    expect(texto(cob.querySelector('[data-campo="complemento"] label'))).toContain('opcional');
    await clicar(t, cob.querySelector('[data-cancelar]'));
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-editar]'));
    expect(campo(bloco(t.el, 'negocio'), 'nome_do_negocio').getAttribute('autocomplete')).toBe('organization');
    t.fixture.destroy();
  });
});

describe('CAD2.3: Pessoa física ou Empresa', () => {
  it('trocar o tipo troca rótulos, máscara e validação do documento', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    expect(texto(b.querySelector('[data-campo="nome_legal"] label'))).toBe('Nome completo');
    expect(texto(b.querySelector('[data-campo="documento"] label'))).toBe('CPF');
    expect(campo(b, 'documento').value).toBe('529.982.247-25');

    await clicar(t, b.querySelector('[data-tipo-opcao="juridica"]'));
    expect(texto(b.querySelector('[data-campo="nome_legal"] label'))).toBe('Razão social');
    expect(texto(b.querySelector('[data-campo="documento"] label'))).toBe('CNPJ');
    expect(campo(b, 'documento').getAttribute('maxlength')).toBe('18');
    expect(campo(b, 'documento').value).toBe('');
    await digitar(t, campo(b, 'documento'), '11222333000181');
    expect(campo(b, 'documento').value).toBe('11.222.333/0001-81');

    // CNPJ com dígito errado não sai da tela
    await digitar(t, campo(b, 'documento'), '11222333000182');
    await clicar(t, b.querySelector('[data-salvar]'));
    expect(texto(b.querySelector('[data-campo="documento"] [data-erro-campo]'))).toBe('CNPJ inválido.');
    t.http.expectNone((r) => r.method === 'PUT');

    // de volta a Pessoa física: CPF inválido também é barrado
    await clicar(t, b.querySelector('[data-tipo-opcao="fisica"]'));
    await digitar(t, campo(b, 'documento'), '52998224720');
    await clicar(t, b.querySelector('[data-salvar]'));
    expect(texto(b.querySelector('[data-campo="documento"] [data-erro-campo]'))).toBe('CPF inválido.');
    t.http.expectNone((r) => r.method === 'PUT');

    await digitar(t, campo(b, 'documento'), CPF);
    await clicar(t, b.querySelector('[data-salvar]'));
    const corpo = salvarPedido(t).request.body as Record<string, unknown>;
    expect(corpo['tipo_pessoa']).toBe('fisica');
    expect(corpo['documento']).toBe(CPF);
    t.fixture.destroy();
  });
});

describe('CAD2.4: "Sou eu o responsável"', () => {
  it('marcada, o nome e o e-mail vêm da conta; desmarcada, ficam editáveis e vazios', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    const b = bloco(t.el, 'responsavel');
    await clicar(t, b.querySelector('[data-editar]'));
    const caixa = b.querySelector('[data-sou-eu]') as HTMLInputElement;
    expect(caixa.checked).toBe(true);
    expect(campo(b, 'responsavel_nome').value).toBe('Ana Exemplo');
    expect(campo(b, 'responsavel_nome').readOnly).toBe(true);
    expect(campo(b, 'responsavel_email').value).toBe('ana@example.com');
    // pessoa física: não há CPF do responsável (é o próprio documento)
    expect(b.querySelector('[data-campo="responsavel_cpf"]')).toBeNull();

    await clicar(t, caixa);
    expect(caixa.checked).toBe(false);
    expect(campo(b, 'responsavel_nome').value).toBe('');
    expect(campo(b, 'responsavel_nome').readOnly).toBe(false);
    expect(campo(b, 'responsavel_email').value).toBe('');
    await digitar(t, campo(b, 'responsavel_nome'), 'Bia Exemplo');
    expect(campo(b, 'responsavel_nome').value).toBe('Bia Exemplo');

    await clicar(t, caixa);
    expect(campo(b, 'responsavel_nome').value).toBe('Ana Exemplo');
    t.fixture.destroy();
  });

  it('com outra pessoa já gravada, abre desmarcada e com os dados dela', async () => {
    const t = await abrirConta(
      RESPONSAVEL,
      visao({ ...COMPLETA, responsavel_nome: 'Caio Exemplo', responsavel_email: 'caio@example.com' }),
    );
    const b = bloco(t.el, 'responsavel');
    await clicar(t, b.querySelector('[data-editar]'));
    expect((b.querySelector('[data-sou-eu]') as HTMLInputElement).checked).toBe(false);
    expect(campo(b, 'responsavel_nome').value).toBe('Caio Exemplo');
    t.fixture.destroy();
  });
});

describe('CAD2.5: a busca do CEP', () => {
  async function abrirCobranca(): Promise<{ t: Tela; b: HTMLElement }> {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    return { t, b };
  }

  it('achado: preenche rua, bairro, cidade e UF, leva o foco ao Número e os campos seguem editáveis', async () => {
    const { t, b } = await abrirCobranca();
    await digitar(t, campo(b, 'cep'), '01001000');
    expect(campo(b, 'cep').value).toBe('01001-000');
    const busca = t.http.expectOne('/api/conta/cep/01001000');
    busca.flush({
      estado: 'achado',
      logradouro: 'Rua Exemplo',
      bairro: 'Centro',
      cidade: 'Cidade Exemplo',
      uf: 'SP',
      codigo_ibge: '3550308',
    });
    await estabilizar(t.fixture);
    expect(campo(b, 'logradouro').value).toBe('Rua Exemplo');
    expect(campo(b, 'bairro').value).toBe('Centro');
    expect(campo(b, 'cidade').value).toBe('Cidade Exemplo');
    expect(campo(b, 'uf').value).toBe('SP');
    expect(document.activeElement).toBe(campo(b, 'numero'));
    expect(campo(b, 'logradouro').readOnly).toBe(false);
    await digitar(t, campo(b, 'numero'), '10');
    await clicar(t, b.querySelector('[data-salvar]'));
    const corpo = salvarPedido(t).request.body as Record<string, unknown>;
    expect(corpo).toMatchObject({
      cep: '01001000',
      logradouro: 'Rua Exemplo',
      numero: '10',
      uf: 'SP',
      codigo_ibge: '3550308',
    });
    t.fixture.destroy();
  });

  it('não encontrado: mostra a mensagem, deixa os campos abertos e dá para salvar à mão', async () => {
    const { t, b } = await abrirCobranca();
    await digitar(t, campo(b, 'cep'), '99999999');
    t.http.expectOne('/api/conta/cep/99999999').flush({ estado: 'nao_encontrado' });
    await estabilizar(t.fixture);
    expect(texto(b.querySelector('[data-cep-estado="nao_encontrado"]'))).toBe(
      'Não encontramos este CEP. Confira ou preencha o endereço abaixo.',
    );
    expect(campo(b, 'logradouro').readOnly).toBe(false);
    await digitar(t, campo(b, 'logradouro'), 'Rua Feita à Mão');
    await digitar(t, campo(b, 'numero'), '5');
    await clicar(t, b.querySelector('[data-salvar]'));
    expect(salvarPedido(t).request.body).toMatchObject({
      cep: '99999999',
      logradouro: 'Rua Feita à Mão',
      codigo_ibge: null,
    });
    t.fixture.destroy();
  });

  it('indisponível (inclusive erro de rede): mostra a mensagem e deixa preencher abaixo', async () => {
    const { t, b } = await abrirCobranca();
    await digitar(t, campo(b, 'cep'), '01001000');
    t.http.expectOne('/api/conta/cep/01001000').flush(null, { status: 502, statusText: 'Bad Gateway' });
    await estabilizar(t.fixture);
    expect(texto(b.querySelector('[data-cep-estado="indisponivel"]'))).toBe(
      'Não conseguimos buscar o endereço agora. Preencha abaixo.',
    );
    expect(campo(b, 'cidade').readOnly).toBe(false);
    await digitar(t, campo(b, 'cidade'), 'Cidade Exemplo');
    expect(campo(b, 'cidade').value).toBe('Cidade Exemplo');
    t.fixture.destroy();
  });

  it('só busca com 8 dígitos, e a resposta de um CEP que já mudou não vale', async () => {
    const { t, b } = await abrirCobranca();
    await digitar(t, campo(b, 'cep'), '0100');
    t.http.expectNone((r) => r.url.startsWith('/api/conta/cep/'));
    await digitar(t, campo(b, 'cep'), '01001000');
    const velha = t.http.expectOne('/api/conta/cep/01001000');
    await digitar(t, campo(b, 'cep'), '0100');
    velha.flush({ estado: 'achado', logradouro: 'Rua Velha', bairro: 'B', cidade: 'C', uf: 'SP', codigo_ibge: null });
    await estabilizar(t.fixture);
    expect(campo(b, 'logradouro').value).toBe('');
    t.fixture.destroy();
  });
});

describe('CAD2.6: com pagamento confirmado', () => {
  it('tipo e CPF/CNPJ ficam só leitura, com a frase e o atalho do suporte, e não seguem no pedido', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA, { pode_trocar_documento: false }));
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    expect(b.querySelector('[data-tipo]')).toBeNull();
    expect(b.querySelector('[data-campo="documento"]')).toBeNull();
    const trava = b.querySelector('[data-documento-travado]')!;
    expect(texto(trava)).toContain('Empresa');
    expect(texto(trava)).toContain('11.222.333/0001-81');
    const frase = b.querySelector('[data-trava-documento]')!;
    expect(texto(frase)).toContain('Para trocar o CPF ou CNPJ, fale com a gente.');
    expect(frase.querySelector('a')?.getAttribute('href')).toBe(SUPORTE.link);
    await digitar(t, campo(b, 'numero'), '200');
    await clicar(t, b.querySelector('[data-salvar]'));
    const corpo = salvarPedido(t).request.body as Record<string, unknown>;
    expect(Object.keys(corpo)).not.toContain('tipo_pessoa');
    expect(Object.keys(corpo)).not.toContain('documento');
    expect(corpo['numero']).toBe('200');
    t.fixture.destroy();
  });

  it('se mesmo assim o servidor responde 409 documento_bloqueado, mostra a frase', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    await clicar(t, b.querySelector('[data-salvar]'));
    salvarPedido(t).flush({ detail: 'documento_bloqueado' }, { status: 409, statusText: 'Conflict' });
    await estabilizar(t.fixture);
    expect(texto(b.querySelector('[data-erro-geral]'))).toBe('Para trocar o CPF ou CNPJ, fale com a gente.');
    t.fixture.destroy();
  });
});

describe('CAD2.8: convidado e "Ver como"', () => {
  it('o usuário convidado vê só Dados do negócio, sem Editar, sem Responsável e sem cobrança', async () => {
    const t = await abrirConta(CONVIDADO, {
      versao: 3,
      atualizado_em: '2026-11-28T10:00:00',
      dados: { nome_do_negocio: 'Studio Exemplo' },
      somente_leitura: true,
    });
    expect(t.el.querySelector('[data-secao="negocio"]')).not.toBeNull();
    expect(texto(bloco(t.el, 'negocio'))).toContain('Studio Exemplo');
    expect(t.el.querySelector('[data-secao="responsavel"]')).toBeNull();
    expect(t.el.querySelector('[data-secao="cobranca"]')).toBeNull();
    expect(t.el.querySelector('[data-editar]')).toBeNull();
    expect(t.el.querySelector('[data-faltam]')).toBeNull();
    t.fixture.destroy();
  });

  it('no "Ver como" os três blocos aparecem só para leitura', async () => {
    const t = await abrirConta(
      { ...RESPONSAVEL, ver_como: { modo: 'editar' } },
      visao(COMPLETA, { somente_leitura: true }),
    );
    expect(t.el.querySelector('[data-secao="negocio"]')).not.toBeNull();
    expect(t.el.querySelector('[data-secao="responsavel"]')).not.toBeNull();
    expect(t.el.querySelector('[data-secao="cobranca"]')).not.toBeNull();
    expect(t.el.querySelector('[data-editar]')).toBeNull();
    t.fixture.destroy();
  });

  it('mesmo com a ficha liberando a edição, o "Ver como" não mostra Editar', async () => {
    const t = await abrirConta({ ...RESPONSAVEL, ver_como: { modo: 'ver' } }, visao(COMPLETA));
    expect(t.el.querySelector('[data-editar]')).toBeNull();
    t.fixture.destroy();
  });

  it('falha ao ler a ficha mostra um aviso e nada de Editar', async () => {
    const t = await abrirConta(RESPONSAVEL, { erro: true });
    expect(t.el.querySelector('[data-dados-indisponiveis]')).not.toBeNull();
    expect(t.el.querySelector('[data-editar]')).toBeNull();
    t.fixture.destroy();
  });
});

describe('CAD2.7: o aviso no Início e a linha em Plano e pagamento', () => {
  const PASSOS = [
    { passo: 'termo', feito: true },
    { passo: 'conectar', feito: false },
  ];

  async function abrirInicio(painel: PainelDoCliente, ficha: object) {
    const http = preparar(painel);
    const fixture = TestBed.createComponent(InicioPage);
    fixture.detectChanges();
    await estabilizar(fixture);
    for (const r of http.match((x) => x.url === '/api/conta/dados-cadastrais')) r.flush(ficha);
    for (const r of http.match(() => true)) r.flush({}, { status: 500, statusText: 'x' });
    await estabilizar(fixture);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('com dados incompletos o Início mostra o item e ele leva a Minha conta', async () => {
    const { el, fixture } = await abrirInicio({ ...RESPONSAVEL, primeiros_passos: PASSOS as never }, INCOMPLETA);
    const item = el.querySelector('[data-passo="dados"]')!;
    expect(texto(item)).toContain('Complete os dados para a nota fiscal');
    expect(item.querySelector('a')?.getAttribute('href')).toBe('/cliente/conta');
    // o progresso dos passos do servidor não muda
    expect(texto(el.querySelector('[data-progresso]'))).toBe('1 de 2');
    fixture.destroy();
  });

  it('o item aparece mesmo sem os outros passos, e some quando os dados estão completos', async () => {
    const sozinho = await abrirInicio({ ...RESPONSAVEL, primeiros_passos: null }, INCOMPLETA);
    expect(sozinho.el.querySelector('[data-passo="dados"]')).not.toBeNull();
    expect(sozinho.el.querySelector('[data-progresso]')).toBeNull();
    sozinho.fixture.destroy();
    TestBed.resetTestingModule();

    const completo = await abrirInicio({ ...RESPONSAVEL, primeiros_passos: PASSOS as never }, visao(COMPLETA));
    expect(completo.el.querySelector('[data-passo="dados"]')).toBeNull();
    expect(completo.el.querySelector('[data-passo="conectar"]')).not.toBeNull();
    completo.fixture.destroy();
    TestBed.resetTestingModule();

    const tudo = await abrirInicio({ ...RESPONSAVEL, primeiros_passos: null }, visao(COMPLETA));
    expect(tudo.el.querySelector('[data-primeiros-passos]')).toBeNull();
    tudo.fixture.destroy();
  });

  it('quem não é o responsável não recebe o aviso e o "Ver como" também não', async () => {
    const convidado = await abrirInicio({ ...CONVIDADO, primeiros_passos: PASSOS as never }, INCOMPLETA);
    expect(convidado.el.querySelector('[data-passo="dados"]')).toBeNull();
    convidado.fixture.destroy();
    TestBed.resetTestingModule();
    const verComo = await abrirInicio(
      { ...RESPONSAVEL, ver_como: { modo: 'editar' }, primeiros_passos: PASSOS as never },
      INCOMPLETA,
    );
    expect(verComo.el.querySelector('[data-passo="dados"]')).toBeNull();
    verComo.fixture.destroy();
  });

  async function abrirPlano(painel: PainelDoCliente, ficha: object) {
    const http = preparar(painel);
    const fixture = TestBed.createComponent(PlanoPage);
    fixture.detectChanges();
    for (const r of http.match((x) => x.url === '/api/conta/dados-cadastrais')) r.flush(ficha);
    for (const r of http.match(() => true)) r.flush({}, { status: 500, statusText: 'x' });
    await estabilizar(fixture);
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('Plano e pagamento: incompleto pede para completar; completo mostra o nome e o documento escondido', async () => {
    const incompleto = await abrirPlano(RESPONSAVEL, INCOMPLETA);
    expect(texto(incompleto.el.querySelector('[data-nota-linha]'))).toBe(
      'Faltam dados para a sua nota fiscal. Completar em Minha conta',
    );
    expect(incompleto.el.querySelector('[data-nota-completar]')?.getAttribute('href')).toBe('/cliente/conta');
    incompleto.fixture.destroy();
    TestBed.resetTestingModule();

    const completo = await abrirPlano(RESPONSAVEL, visao(COMPLETA));
    expect(texto(completo.el.querySelector('[data-nota-linha]'))).toBe(
      'Nota fiscal em nome de Exemplo Serviços Ltda, **.***.333/0001-**. Alterar',
    );
    expect(texto(completo.el)).not.toContain('11222333000181');
    expect(completo.el.querySelector('[data-nota-alterar]')?.getAttribute('href')).toBe('/cliente/conta');
    completo.fixture.destroy();
    TestBed.resetTestingModule();

    const convidado = await abrirPlano(CONVIDADO, {
      versao: 1,
      atualizado_em: null,
      dados: { nome_do_negocio: 'X' },
      somente_leitura: true,
    });
    expect(convidado.el.querySelector('[data-nota-fiscal]')).toBeNull();
    convidado.fixture.destroy();
  });
});

describe('CAD2.9: celular (360 a 400 px)', () => {
  it('os campos são de 16 px e 44 px, em uma coluna, sem larguras fixas que passem da tela', async () => {
    const css = await lerArquivo('src/app/cliente/dados-cadastrais.css');
    expect(css).toMatch(/input\.otz-campo__controle[\s\S]*?min-height:\s*2\.75rem/);
    expect(css).toMatch(/input\.otz-campo__controle[\s\S]*?font-size:\s*1rem/);
    expect(css).toMatch(/\.dados-opcao[\s\S]*?min-height:\s*2\.75rem/);
    expect(css).not.toMatch(/(?<!max-|min-)width:\s*\d+(\.\d+)?px/);
    // nenhum campo, rótulo ou botão novo fixa o tamanho em pixels
    for (const arquivo of ['dados-do-negocio', 'dados-do-responsavel', 'dados-de-cobranca', 'campo-de-dados']) {
      const fonte = await lerArquivo(`src/app/cliente/${arquivo}.ts`);
      expect(fonte).not.toMatch(/font-size:\s*\d+px/);
      expect(fonte).not.toMatch(/\bwidth:\s*\d+px/);
    }
  });

  it('o formulário é uma coluna só (otz-grade), com um campo por linha e botões de 44 px', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    for (const nome of ['negocio', 'responsavel', 'cobranca']) {
      const b = bloco(t.el, nome);
      await clicar(t, b.querySelector('[data-editar]'));
      const form = b.querySelector('[data-edicao]')!;
      expect(form.classList.contains('otz-grade')).toBe(true);
      expect(form.querySelector('[data-salvar]')?.classList.contains('cliente-alvo')).toBe(true);
      await clicar(t, b.querySelector('[data-cancelar]'));
    }
    t.fixture.destroy();
  });
});

describe('achados do revisor da D2', () => {
  it('voltar ao tipo salvo traz o documento salvo de volta e nunca manda documento nulo', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    await clicar(t, b.querySelector('[data-tipo-opcao="juridica"]'));
    expect(campo(b, 'documento').value).toBe('');
    await clicar(t, b.querySelector('[data-tipo-opcao="fisica"]'));
    expect(campo(b, 'documento').value).toBe('529.982.247-25');
    await clicar(t, b.querySelector('[data-salvar]'));
    const corpo = salvarPedido(t).request.body as Record<string, unknown>;
    expect(corpo['documento']).toBe(CPF);
    expect(corpo['tipo_pessoa']).toBe('fisica');
    t.fixture.destroy();
  });

  it('a UF é uma lista com as 27 siglas', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    const select = b.querySelector('[data-campo="uf"] select') as HTMLSelectElement;
    expect(select).not.toBeNull();
    expect(Array.from(select.options).filter((o) => o.value)).toHaveLength(27);
    select.value = 'SP';
    select.dispatchEvent(new Event('change', { bubbles: true }));
    await estabilizar(t.fixture);
    await clicar(t, b.querySelector('[data-salvar]'));
    expect((salvarPedido(t).request.body as Record<string, unknown>)['uf']).toBe('SP');
    t.fixture.destroy();
  });

  it('o código do IBGE sai sempre que o CEP muda e só volta com a busca achada', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const b = bloco(t.el, 'cobranca');
    await clicar(t, b.querySelector('[data-editar]'));
    // CEP apagado: o código de antes não segue
    await digitar(t, campo(b, 'cep'), '');
    await clicar(t, b.querySelector('[data-salvar]'));
    expect((salvarPedido(t).request.body as Record<string, unknown>)['codigo_ibge']).toBeNull();
    t.fixture.destroy();
    TestBed.resetTestingModule();

    const u = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const c = bloco(u.el, 'cobranca');
    await clicar(u, c.querySelector('[data-editar]'));
    // sem mexer no CEP, o código salvo segue
    await clicar(u, c.querySelector('[data-salvar]'));
    expect((salvarPedido(u).request.body as Record<string, unknown>)['codigo_ibge']).toBe('3550308');
    u.fixture.destroy();
    TestBed.resetTestingModule();

    const v = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const d = bloco(v.el, 'cobranca');
    await clicar(v, d.querySelector('[data-editar]'));
    await digitar(v, campo(d, 'cep'), '99999999');
    v.http.expectOne('/api/conta/cep/99999999').flush({ estado: 'nao_encontrado' });
    await estabilizar(v.fixture);
    await clicar(v, d.querySelector('[data-salvar]'));
    expect((salvarPedido(v).request.body as Record<string, unknown>)['codigo_ibge']).toBeNull();
    v.fixture.destroy();
  });

  it('trocar de sessão durante a leitura descarta a resposta antiga e lê de novo; sair limpa a ficha', async () => {
    const http = preparar(RESPONSAVEL);
    const auth = TestBed.inject(AuthService);
    const servico = TestBed.inject(DadosCadastraisService);
    const token = vi.spyOn(auth, 'token').mockReturnValue('antigo');
    servico.carregar();
    token.mockReturnValue('novo');
    http.expectOne('/api/conta/dados-cadastrais').flush(visao({ ...VAZIA, nome_do_negocio: 'Da sessão antiga' }));
    expect(servico.visao()).toBeNull();
    http.expectOne('/api/conta/dados-cadastrais').flush(visao({ ...VAZIA, nome_do_negocio: 'Da sessão nova' }));
    expect(servico.visao()?.dados.nome_do_negocio).toBe('Da sessão nova');
    token.mockRestore();
    auth.limpar();
    await estabilizar();
    expect(servico.visao()).toBeNull();
  });

  it('erros de tipo de pessoa e de papel ficam ligados ao campo (aria-invalid e aria-describedby)', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    const cob = bloco(t.el, 'cobranca');
    await clicar(t, cob.querySelector('[data-editar]'));
    await clicar(t, cob.querySelector('[data-salvar]'));
    salvarPedido(t).flush(
      { detail: [{ loc: ['body', 'tipo_pessoa'], msg: "Input should be 'fisica' or 'juridica'" }] },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await estabilizar(t.fixture);
    const radio = cob.querySelector('[data-tipo-opcao="fisica"]') as HTMLInputElement;
    expect(radio.getAttribute('aria-invalid')).toBe('true');
    expect(radio.getAttribute('aria-describedby')).toBe('cobranca-tipo-erro');
    expect(cob.querySelector('#cobranca-tipo-erro')).not.toBeNull();
    expect(document.activeElement).toBe(radio);
    await clicar(t, cob.querySelector('[data-cancelar]'));

    const resp = bloco(t.el, 'responsavel');
    await clicar(t, resp.querySelector('[data-editar]'));
    await clicar(t, resp.querySelector('[data-salvar]'));
    salvarPedido(t).flush(
      { detail: [{ loc: ['body', 'responsavel_papel'], msg: "Input should be 'dono'" }] },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await estabilizar(t.fixture);
    const papel = resp.querySelector('#responsavel-papel')!;
    expect(papel.getAttribute('aria-invalid')).toBe('true');
    expect(papel.getAttribute('aria-describedby')).toBe('responsavel-papel-erro');
    expect(resp.querySelector('#responsavel-papel-erro')).not.toBeNull();
    t.fixture.destroy();
  });

  it('"Dados salvos." some do bloco quando outro é salvo', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-editar]'));
    await clicar(t, bloco(t.el, 'negocio').querySelector('[data-salvar]'));
    salvarPedido(t).flush(visao(COMPLETA));
    await estabilizar(t.fixture);
    expect(bloco(t.el, 'negocio').querySelector('[data-salvo]')).not.toBeNull();
    await clicar(t, bloco(t.el, 'responsavel').querySelector('[data-editar]'));
    expect(bloco(t.el, 'negocio').querySelector('[data-salvo]')).toBeNull();
    await clicar(t, bloco(t.el, 'responsavel').querySelector('[data-salvar]'));
    salvarPedido(t).flush(visao(COMPLETA));
    await estabilizar(t.fixture);
    expect(bloco(t.el, 'negocio').querySelector('[data-salvo]')).toBeNull();
    expect(bloco(t.el, 'responsavel').querySelector('[data-salvo]')).not.toBeNull();
    t.fixture.destroy();
  });

  it('no "Ver como" a linha da nota fiscal não leva a Minha conta', async () => {
    const painel = { ...RESPONSAVEL, ver_como: { modo: 'ver' as const } };
    const http = preparar(painel);
    const fixture = TestBed.createComponent(PlanoPage);
    fixture.detectChanges();
    for (const r of http.match((x) => x.url === '/api/conta/dados-cadastrais')) r.flush(visao(COMPLETA));
    for (const r of http.match(() => true)) r.flush({}, { status: 500, statusText: 'x' });
    await estabilizar(fixture);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('[data-nota-linha]')).not.toBeNull();
    expect(el.querySelector('[data-nota-alterar]')).toBeNull();
    fixture.destroy();
  });
});

// Spec U5, lote 7 (U21b): ao lado de "Faltam: ...", o responsável tem "Completar" (abre a edição do bloco); no "Ver como" o botão dá lugar ao motivo
describe('CAU5.21.2: Completar ao lado de "Faltam"', () => {
  it('o responsável vê "Completar" nos blocos incompletos e ele abre o formulário do bloco', async () => {
    const t = await abrirConta(RESPONSAVEL, INCOMPLETA);
    for (const nome of ['responsavel', 'cobranca']) {
      expect(bloco(t.el, nome).querySelector('[data-faltam] + [data-completar]'), nome).not.toBeNull();
    }
    expect(bloco(t.el, 'negocio').querySelector('[data-completar]')).toBeNull();
    await clicar(t, bloco(t.el, 'responsavel').querySelector('[data-completar]'));
    expect(bloco(t.el, 'responsavel').querySelector('[data-edicao]')).not.toBeNull();
    expect(bloco(t.el, 'cobranca').querySelector('[data-completar]')?.hasAttribute('disabled')).toBe(true);
    t.fixture.destroy();
  });

  it('bloco completo não tem "Completar"', async () => {
    const t = await abrirConta(RESPONSAVEL, visao(COMPLETA));
    expect(t.el.querySelector('[data-completar]')).toBeNull();
    t.fixture.destroy();
  });

  it('no "Ver como" (leitura ou edição) não há botão: uma frase por quadro, para a equipe (spec X, lote 2)', async () => {
    for (const modo of ['ver', 'editar'] as const) {
      const t = await abrirConta({ ...RESPONSAVEL, ver_como: { modo } }, INCOMPLETA);
      expect(t.el.querySelector('[data-completar]'), modo).toBeNull();
      expect(t.el.querySelector('[data-editar]'), modo).toBeNull();
      for (const nome of ['cobranca', 'responsavel']) {
        expect(bloco(t.el, nome).querySelector('[data-faltam-equipe]'), nome).toBeNull();
        expect(bloco(t.el, nome).querySelectorAll('[data-sem-edicao]').length, nome).toBe(1);
        expect(texto(bloco(t.el, nome).querySelector('[data-sem-edicao]'))).toBe('Para editar pela equipe, use os dados cadastrais na ficha');
      }
      expect(t.el.textContent).not.toContain('ficha do cliente');
      t.fixture.destroy();
      TestBed.resetTestingModule();
    }
  });

  it('ficha só para leitura fora do "Ver como": nem o botão nem a frase da equipe', async () => {
    const t = await abrirConta(CONVIDADO, { ...INCOMPLETA, somente_leitura: true });
    expect(t.el.querySelector('[data-completar]')).toBeNull();
    expect(t.el.querySelector('[data-faltam-equipe]')).toBeNull();
    // quem não é o responsável lê o motivo, sem nada da equipe
    expect(texto(bloco(t.el, 'cobranca').querySelector('[data-sem-edicao]'))).toBe('Só o responsável pela conta edita estes dados.');
    expect(t.el.textContent).not.toContain('ficha');
    t.fixture.destroy();
  });
});
