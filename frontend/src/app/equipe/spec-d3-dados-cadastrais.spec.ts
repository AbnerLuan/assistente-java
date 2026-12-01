// Spec D, D3: dados cadastrais na ficha da equipe, histórico com antes → depois, selo "Dados incompletos" e aviso do Asaas. API simulada (HttpTestingController); só dados sintéticos.
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { authInterceptor } from '../core/auth.interceptor';
import {
  ClienteDoSuporte,
  DadosCadastrais,
  DadosCadastraisDaEquipe,
  FichaDoCliente,
} from '../core/api';
import { dataDeSaoPaulo, textoDoQueFalta } from '../shared/dados-cadastrais';
import { ClientesPage } from './clientes.page';
import { CobrancaDoClientePage } from './cobranca-do-cliente.page';
import { DadosCadastraisDaEquipeComponent } from './dados-cadastrais-da-equipe';
import { FichaClientePage } from './ficha-cliente.page';

const VAZIO: DadosCadastrais = {
  tipo_pessoa: null,
  nome_do_negocio: null,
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
const V1: DadosCadastrais = {
  ...VAZIO,
  tipo_pessoa: 'fisica',
  nome_do_negocio: 'Negócio Sintético',
  nome_legal: 'Fulana Sintética',
  documento: '52998224725',
};
const V2: DadosCadastrais = { ...V1, responsavel_telefone: '11912345678' };
const V3: DadosCadastrais = {
  ...V2,
  responsavel_telefone: '11987654321',
  nome_legal: 'Fulana Sintética Silva',
};

function visao(extra: Partial<DadosCadastraisDaEquipe> = {}): DadosCadastraisDaEquipe {
  return {
    versao: 3,
    atualizado_em: '2026-11-29 16:50:00+00',
    dados: V3,
    completo: false,
    faltando: ['responsavel_nome', 'cep', 'email_fiscal'],
    pode_trocar_documento: false,
    somente_leitura: false,
    asaas: { ligado: true, pendente: false },
    historico: [
      {
        versao: 3,
        criado_em: '2026-11-29 16:50:00+00',
        alterado_por_tipo: 'equipe',
        alterado_por_id: 9,
        alterado_por_login: 'ju',
        origem: 'equipe',
        campos_alterados: ['nome_legal', 'responsavel_telefone'],
        dados: V3,
      },
      {
        versao: 2,
        criado_em: '2026-11-20 12:00:00+00',
        alterado_por_tipo: 'cliente',
        alterado_por_id: 4,
        alterado_por_login: null,
        origem: 'painel',
        campos_alterados: ['responsavel_telefone'],
        dados: V2,
      },
      {
        versao: 1,
        criado_em: '2026-11-01 03:30:00+00',
        alterado_por_tipo: 'sistema',
        alterado_por_id: null,
        alterado_por_login: null,
        origem: 'aprovacao',
        campos_alterados: ['tipo_pessoa', 'nome_do_negocio', 'nome_legal', 'documento'],
        dados: V1,
      },
    ],
    ...extra,
  };
}

let http: HttpTestingController;
let f: ComponentFixture<unknown>;

const el = () => f.nativeElement as HTMLElement;
const q = <T extends Element>(s: string) => el().querySelector<T>(s);
const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
const URL_DADOS = '/api/equipe/clientes/1/dados-cadastrais';

function digitar(id: string, valor: string): void {
  const i = q<HTMLInputElement>('#' + id)!;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
  f.detectChanges();
}

function escolher(id: string, valor: string): void {
  const s = q<HTMLSelectElement>('#' + id)!;
  s.value = valor;
  s.dispatchEvent(new Event('change'));
  f.detectChanges();
}

function clicar(seletor: string): void {
  q<HTMLElement>(seletor)!.click();
  f.detectChanges();
}

function configurar(): void {
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      {
        provide: ActivatedRoute,
        useValue: { snapshot: { paramMap: convertToParamMap({ id: '1' }) } },
      },
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

// O bloco sozinho: a leitura vigente + histórico já respondida
function bloco(v: DadosCadastraisDaEquipe = visao()): void {
  configurar();
  const fx = TestBed.createComponent(DadosCadastraisDaEquipeComponent);
  fx.componentRef.setInput('clienteId', 1);
  f = fx;
  f.detectChanges();
  http.expectOne(URL_DADOS).flush(v);
  f.detectChanges();
}

function abrirGrupo(id: string): void {
  clicar(`[data-grupo=${id}] [data-editar]`);
}

function salvar(id: string): TestRequest | null {
  q<HTMLFormElement>(`[data-grupo=${id}]`)!.dispatchEvent(new Event('submit'));
  f.detectChanges();
  const pedidos = http.match((r) => r.method === 'PUT');
  return pedidos[0] ?? null;
}

afterEach(() => {
  // Spec U14: a lista pede também a contagem de bases em bloco único; esta spec não a exercita
  http.match((r) => r.url.endsWith('/bases-em-bloco-unico'));
  http.verify();
  localStorage.clear();
});

describe('D3 — dados cadastrais na ficha da equipe', () => {
  // CAU5.13.3: sem telefone nos dados, só o do formulário de ativação aparece (sem o traço na frente)
  it('sem telefone cadastrado mostra só o do formulário, dito como tal', () => {
    configurar();
    const fx = TestBed.createComponent(DadosCadastraisDaEquipeComponent);
    fx.componentRef.setInput('clienteId', 1);
    fx.componentRef.setInput('telefoneDoFormulario', '5542987654321');
    f = fx;
    f.detectChanges();
    http.expectOne(URL_DADOS).flush(visao({ dados: { ...V1, responsavel_telefone: null } }));
    f.detectChanges();
    const dd = texto(q('[data-grupo=responsavel] [data-campo=responsavel_telefone]'));
    expect(dd).toBe('(42) 98765-4321 (do formulário de ativação)');
    expect(dd).not.toContain('—');
  });

  it('CAD3.1: mostra os três grupos com os valores formatados e o selo com o que falta', () => {
    bloco();
    expect(el().querySelectorAll('[data-grupo]').length).toBe(3);
    expect(texto(q('[data-grupo=negocio]'))).toContain('Dados do negócio');
    expect(texto(q('[data-grupo=cobranca] [data-campo=documento]'))).toBe('529.982.247-25');
    expect(texto(q('[data-grupo=cobranca] [data-campo=tipo_pessoa]'))).toBe('Pessoa física');
    expect(texto(q('[data-grupo=cobranca] [data-campo=nome_legal]'))).toBe(
      'Fulana Sintética Silva',
    );
    expect(q('[data-grupo=negocio] [data-campo=documento]')).toBeNull();
    expect(texto(q('[data-grupo=responsavel] [data-campo=responsavel_telefone]'))).toBe(
      '(11) 98765-4321',
    );
    expect(texto(q('[data-grupo=cobranca]'))).toContain('Dados de cobrança');
    expect(texto(el())).not.toMatch(/clínica/i);
    const selo = q('[data-selo-dados]')!;
    expect(selo.getAttribute('title')).toBe(
      'Faltam: Nome do responsável, CEP, E-mail para a nota fiscal',
    );
  });

  it('CAD3.1: a equipe troca o tipo e o CPF/CNPJ mesmo com pagamento confirmado, e a gravação é do grupo', () => {
    bloco(visao({ pode_trocar_documento: false }));
    abrirGrupo('cobranca');
    expect(q<HTMLSelectElement>('#dc-tipo_pessoa')!.disabled).toBe(false);
    escolher('dc-tipo_pessoa', 'juridica');
    digitar('dc-documento', '11222333000181');
    expect(q<HTMLInputElement>('#dc-documento')!.value).toBe('11.222.333/0001-81');
    expect(texto(q('label[for=dc-documento]'))).toBe('CNPJ');
    expect(texto(q('label[for=dc-nome_legal]'))).toBe('Razão social');
    const put = salvar('cobranca')!;
    expect(put.request.url).toBe(URL_DADOS);
    expect(put.request.body).toEqual(
      expect.objectContaining({
        tipo_pessoa: 'juridica',
        nome_legal: 'Fulana Sintética Silva',
        documento: '11222333000181',
      }),
    );
    expect(put.request.body).not.toHaveProperty('responsavel_cpf');
    put.flush({});
    http
      .expectOne(URL_DADOS)
      .flush(visao({ dados: { ...V3, tipo_pessoa: 'juridica', documento: '11222333000181' } }));
    f.detectChanges();
    expect(texto(q('[data-dados-salvos]'))).toBe('Dados salvos.');
    expect(q('[data-grupo=cobranca] [data-editar]')).not.toBeNull();
    expect(texto(q('[data-grupo=cobranca] [data-campo=documento]'))).toBe('11.222.333/0001-81');
  });

  it('só um grupo abre por vez; Cancelar descarta o que foi digitado', () => {
    bloco();
    abrirGrupo('responsavel');
    expect(q<HTMLButtonElement>('[data-grupo=negocio] [data-editar]')!.disabled).toBe(true);
    digitar('dc-responsavel_nome', 'Alguém');
    clicar('[data-grupo=responsavel] [data-cancelar]');
    expect(q('#dc-responsavel_nome')).toBeNull();
    expect(texto(q('[data-grupo=responsavel] [data-campo=responsavel_nome]'))).toBe('—');
  });

  it('documento inválido para o tipo e telefone curto não chamam a API e marcam os campos', () => {
    bloco();
    abrirGrupo('cobranca');
    digitar('dc-documento', '11144477700');
    expect(salvar('cobranca')).toBeNull();
    expect(texto(q('[data-erro-grupo]'))).toBe('Corrija os campos marcados.');
    expect(texto(q('[data-grupo=cobranca] .otz-campo__erro'))).toContain('CPF inválido');
    // acessibilidade: o campo fica aria-invalid, ligado ao erro por id, e recebe o foco
    const doc = q<HTMLInputElement>('#dc-documento')!;
    expect(doc.getAttribute('aria-invalid')).toBe('true');
    expect(doc.getAttribute('aria-describedby')).toBe('dc-erro-documento');
    expect(q('#dc-erro-documento')).not.toBeNull();
    expect(document.activeElement).toBe(doc);
    clicar('[data-grupo=cobranca] [data-cancelar]');
    abrirGrupo('responsavel');
    digitar('dc-responsavel_telefone', '1191');
    digitar('dc-responsavel_email', 'sem-arroba');
    expect(salvar('responsavel')).toBeNull();
    expect(texto(q('[data-grupo=responsavel]'))).toContain('Telefone com DDD');
    expect(texto(q('[data-grupo=responsavel]'))).toContain('E-mail inválido');
  });

  it('o 422 do servidor marca o campo indicado em loc', () => {
    bloco();
    abrirGrupo('cobranca');
    digitar('dc-email_fiscal', 'fiscal@exemplo.test');
    const put = salvar('cobranca')!;
    put.flush(
      { detail: [{ loc: ['body', 'email_fiscal'], msg: 'Value error, e-mail inválido' }] },
      { status: 422, statusText: 'Unprocessable' },
    );
    f.detectChanges();
    expect(texto(q('[data-grupo=cobranca] .otz-campo__erro'))).toBe('e-mail inválido');
    expect(q('#dc-email_fiscal')!.getAttribute('aria-invalid')).toBe('true');
  });

  it('CEP achado preenche o endereço e leva o foco ao número; o código do IBGE vai no corpo', () => {
    bloco();
    abrirGrupo('cobranca');
    digitar('dc-cep', '01001000');
    expect(q<HTMLInputElement>('#dc-cep')!.value).toBe('01001-000');
    http.expectOne('/api/equipe/cep/01001000').flush({
      estado: 'achado',
      logradouro: 'Praça Sintética',
      bairro: 'Centro',
      cidade: 'São Paulo',
      uf: 'SP',
      codigo_ibge: '3550308',
    });
    f.detectChanges();
    expect(q<HTMLInputElement>('#dc-logradouro')!.value).toBe('Praça Sintética');
    expect(q<HTMLSelectElement>('#dc-uf')!.value).toBe('SP');
    const put = salvar('cobranca')!;
    expect(put.request.body).toEqual(
      expect.objectContaining({ cep: '01001000', cidade: 'São Paulo', codigo_ibge: '3550308' }),
    );
    put.flush({});
    http.expectOne(URL_DADOS).flush(visao());
  });

  it('CEP não encontrado ou busca indisponível mostram a mensagem e deixam salvar à mão', () => {
    bloco();
    abrirGrupo('cobranca');
    digitar('dc-cep', '99999999');
    http.expectOne('/api/equipe/cep/99999999').flush({ estado: 'nao_encontrado' });
    f.detectChanges();
    expect(texto(q('[data-cep-estado]'))).toContain('não encontrado');
    digitar('dc-cep', '88888888');
    http.expectOne('/api/equipe/cep/88888888').flush({ estado: 'indisponivel' });
    f.detectChanges();
    expect(texto(q('[data-cep-estado]'))).toContain('indisponível');
    expect(q<HTMLInputElement>('#dc-logradouro')!.disabled).toBe(false);
    const put = salvar('cobranca')!;
    expect(put.request.body).toEqual(expect.objectContaining({ cep: '88888888', codigo_ibge: '' }));
    put.flush({});
    http.expectOne(URL_DADOS).flush(visao());
  });

  it('o select de tipo também marca aria-invalid quando o servidor recusa o campo', () => {
    bloco();
    abrirGrupo('cobranca');
    const put = salvar('cobranca')!;
    put.flush(
      { detail: [{ loc: ['body', 'tipo_pessoa'], msg: 'Input should be fisica' }] },
      { status: 422, statusText: 'Unprocessable' },
    );
    f.detectChanges();
    const tipo = q<HTMLSelectElement>('#dc-tipo_pessoa')!;
    expect(tipo.getAttribute('aria-invalid')).toBe('true');
    expect(tipo.getAttribute('aria-describedby')).toBe('dc-erro-tipo_pessoa');
  });

  it('o CPF do responsável só aparece para Empresa e não é enviado para pessoa física', () => {
    bloco();
    expect(q('[data-grupo=responsavel] [data-campo=responsavel_cpf]')).toBeNull();
    abrirGrupo('responsavel');
    expect(q('#dc-responsavel_cpf')).toBeNull();
    const put = salvar('responsavel')!;
    expect(put.request.body).not.toHaveProperty('responsavel_cpf');
    put.flush({});
    http.expectOne(URL_DADOS).flush(visao());
  });

  it('para Empresa mostra o CPF do responsável (opcional) e o envia', () => {
    bloco(visao({ dados: { ...V3, tipo_pessoa: 'juridica', documento: '11222333000181' } }));
    abrirGrupo('responsavel');
    expect(texto(q('label[for=dc-responsavel_cpf]'))).toBe('CPF do responsável (opcional)');
    digitar('dc-responsavel_cpf', '52998224725');
    const put = salvar('responsavel')!;
    expect(put.request.body).toEqual(expect.objectContaining({ responsavel_cpf: '52998224725' }));
    put.flush({});
    http.expectOne(URL_DADOS).flush(visao());
  });

  it('os rótulos seguem o tipo: Nome completo/CPF para pessoa física', () => {
    bloco();
    expect(texto(q('[data-grupo=cobranca] dl'))).toContain('Nome completo');
    expect(texto(q('[data-grupo=cobranca] dl'))).toContain('CPF');
  });

  it('o código do IBGE é limpo quando o CEP muda ou é apagado', () => {
    bloco();
    abrirGrupo('cobranca');
    digitar('dc-cep', '01001000');
    http.expectOne('/api/equipe/cep/01001000').flush({
      estado: 'achado',
      logradouro: 'Praça Sintética',
      bairro: 'Centro',
      cidade: 'São Paulo',
      uf: 'SP',
      codigo_ibge: '3550308',
    });
    f.detectChanges();
    digitar('dc-cep', '');
    const put = salvar('cobranca')!;
    expect(put.request.body).toEqual(expect.objectContaining({ cep: '', codigo_ibge: '' }));
    put.flush({});
    http.expectOne(URL_DADOS).flush(visao());
  });

  it('409 de versão: a mensagem fica visível, o grupo continua aberto e o digitado é preservado', () => {
    bloco();
    abrirGrupo('responsavel');
    digitar('dc-responsavel_nome', 'Nome Digitado');
    const put = salvar('responsavel')!;
    put.flush({ detail: 'conflito_de_versao' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(q('[data-erro-grupo]'))).toContain('Os dados mudaram enquanto você editava');
    http.expectOne(URL_DADOS).flush(visao());
    f.detectChanges();
    expect(q<HTMLInputElement>('#dc-responsavel_nome')!.value).toBe('Nome Digitado');
    expect(texto(q('[data-erro-grupo]'))).toContain('Os dados mudaram');
  });

  it('CAD3.2: lista as versões da mais nova para a mais antiga, com quem, quando (São Paulo) e origem', () => {
    bloco();
    const itens = Array.from(el().querySelectorAll('[data-versao]')).map((i) => texto(i));
    expect(itens.length).toBe(3);
    expect(itens[0]).toBe('Versão 3 · 29/11/2026 13:50 · por ju (equipe) · origem: equipe');
    expect(itens[1]).toBe('Versão 2 · 20/11/2026 09:00 · pelo cliente · origem: painel do cliente');
    expect(itens[2]).toBe(
      'Versão 1 · 01/11/2026 00:30 · pelo sistema · origem: aprovação do cadastro',
    );
  });

  it('CAD3.2: ao abrir uma versão mostra antes → depois, com os dados da versão anterior', () => {
    bloco();
    expect(q('[data-alteracoes]')).toBeNull();
    clicar('[data-numero="3"] [data-abrir-versao]');
    expect(texto(q('[data-alterado=responsavel_telefone]'))).toBe(
      '(11) 91234-5678 → (11) 98765-4321',
    );
    expect(texto(q('[data-alterado=nome_legal]'))).toBe(
      'Fulana Sintética → Fulana Sintética Silva',
    );
    clicar('[data-numero="1"] [data-abrir-versao]');
    expect(q('[data-numero="3"] [data-alteracoes]')).toBeNull();
    expect(texto(q('[data-alterado=documento]'))).toBe('— → 529.982.247-25');
    clicar('[data-numero="1"] [data-abrir-versao]');
    expect(q('[data-alteracoes]')).toBeNull();
  });

  it('CAD3.4: com a atualização pendente no Asaas mostra o aviso e "Tentar de novo" resolve', () => {
    bloco(visao({ asaas: { ligado: true, pendente: true } }));
    expect(texto(q('[data-asaas-pendente]'))).toContain('Não atualizado no Asaas');
    clicar('[data-tentar-de-novo]');
    const post = http.expectOne(`${URL_DADOS}/asaas`);
    expect(post.request.method).toBe('POST');
    post.flush({ atualizado: true });
    http.expectOne(URL_DADOS).flush(visao());
    f.detectChanges();
    expect(q('[data-asaas-pendente]')).toBeNull();
    expect(texto(q('[data-dados-salvos]'))).toBe('Atualizado no Asaas.');
  });

  it('CAD3.4: se o Asaas continua fora do ar, o aviso fica e a mensagem do servidor aparece', () => {
    bloco(visao({ asaas: { ligado: true, pendente: true } }));
    clicar('[data-tentar-de-novo]');
    http
      .expectOne(`${URL_DADOS}/asaas`)
      .flush({ detail: 'asaas_indisponivel' }, { status: 502, statusText: 'Bad Gateway' });
    f.detectChanges();
    expect(q('[data-asaas-pendente]')).not.toBeNull();
    expect(texto(q('[data-erro-dados]'))).toBe(
      'O Asaas não respondeu agora. Tente de novo em alguns minutos.',
    );
  });

  it('CAD3.4: cliente não ligado ao Asaas (409) mostra a mensagem em português', () => {
    bloco(visao({ asaas: { ligado: false, pendente: true } }));
    clicar('[data-tentar-de-novo]');
    http
      .expectOne(`${URL_DADOS}/asaas`)
      .flush({ detail: 'nao_ligado' }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(texto(q('[data-erro-dados]'))).toBe('Este cliente não está ligado ao Asaas.');
  });

  it('sem versão nenhuma mostra o vazio; cliente completo não tem selo', () => {
    bloco(visao({ historico: [], versao: null, completo: true, faltando: [] }));
    expect(q('[data-sem-historico]')).not.toBeNull();
    expect(q('[data-selo-dados]')).toBeNull();
  });

  it('só a equipe: o bloco só existe na ficha da equipe (nenhuma rota do cliente é chamada)', () => {
    bloco();
    expect(http.match((r) => r.url.startsWith('/api/conta/')).length).toBe(0);
  });
});

describe('D3 — a ficha traz o bloco', () => {
  it('a ficha do cliente carrega o bloco "Dados cadastrais" depois da ficha', () => {
    configurar();
    f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/1').flush({
      cliente: {
        id: 1,
        nome: 'Negócio Sintético',
        situacao: 'ativo',
        criado_em: '2026-09-01T10:00:00',
      },
      conta: null,
      assinatura: null,
      resumo: null,
      avisos: {},
      acessos: [],
      suporte: { minutos_mes: 0, ultimos: [] },
    } as FichaDoCliente);
    f.detectChanges();
    http.expectOne(URL_DADOS).flush(visao());
    f.detectChanges();
    expect(texto(q('[data-bloco=dados]'))).toContain('Dados cadastrais');
    expect(el().querySelectorAll('[data-versao]').length).toBe(3);
  });
});

describe('D3 — selo "Dados incompletos"', () => {
  function cliente(extra: Partial<ClienteDoSuporte>): ClienteDoSuporte {
    return {
      id: 1,
      nome: 'Negócio A',
      situacao: 'ativo',
      assinatura: 'ativa',
      numeros_total: 1,
      numeros_conectados: 1,
      numero_pior_status: 'conectado',
      numero_pior_status_em: null,
      ultima_recebida_em: null,
      falhas_24h: 0,
      esperando_agora: 0,
      custo_ia_mes_usd: 0,
      limite_custo_ia_usd: null,
      custo_ia_percentual: null,
      inicio_do_teste: null,
      dia_do_teste: null,
      minutos_de_suporte_mes: 0,
      calculado_em: null,
      atualizado_ha_s: 60,
      erro_em: null,
      atencao: [],
      ...extra,
    };
  }

  it('CAD3.3: a lista mostra o selo só de quem tem dado faltando, com os campos no title, sem pedido por cliente e sem bloquear as ações', () => {
    configurar();
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http
      .expectOne('/api/equipe/suporte/clientes')
      .flush([
        cliente({ id: 1, dados_completos: false, dados_faltando: ['nome_legal', 'cep'] }),
        cliente({ id: 2, nome: 'Negócio B', dados_completos: true, dados_faltando: [] }),
      ]);
    f.detectChanges();
    const linhaA = q('[data-cliente][data-id="1"]')!;
    const linhaB = q('[data-cliente][data-id="2"]')!;
    const selo = linhaA.querySelector('[data-selo-dados]')!;
    expect(texto(selo)).toBe('Dados incompletos');
    expect(selo.getAttribute('title')).toBe('Faltam: Nome legal, CEP');
    expect(selo.getAttribute('aria-label')).toContain('Faltam: Nome legal, CEP');
    expect(linhaB.querySelector('[data-selo-dados]')).toBeNull();
    expect((linhaA.querySelector('[data-ficha]') as HTMLAnchorElement).getAttribute('href')).toBe(
      '/equipe/clientes/1',
    );
    expect((linhaA.querySelector('[data-ver-como]') as HTMLButtonElement).disabled).toBe(false);
    expect(el().querySelectorAll('[data-cartao] [data-selo-dados]').length).toBe(1);
  });

  it('CAD3.3: a cobrança do cliente mostra o selo e as ações continuam à mão', () => {
    configurar();
    f = TestBed.createComponent(CobrancaDoClientePage);
    f.detectChanges();
    http
      .expectOne('/api/equipe/clientes/1/cobranca')
      .flush({ assinatura: null, condicoes: [], pagamentos: [], eventos: [], cortesias_no_mes: 0 });
    http.expectOne('/api/equipe/suporte/clientes/1').flush({ cliente: { id: 1, nome: 'Studio', situacao: 'ativo', criado_em: null } });
    http.expectOne('/api/equipe/planos').flush([]);
    http.expectOne(URL_DADOS).flush(visao());
    f.detectChanges();
    expect(q('[data-selo-dados]')!.getAttribute('title')).toContain('CEP');
    expect(q('[data-criar-assinatura]')).not.toBeNull();
  });

  it('a cobrança segue sem o selo se a leitura dos dados falhar', () => {
    configurar();
    f = TestBed.createComponent(CobrancaDoClientePage);
    f.detectChanges();
    http
      .expectOne('/api/equipe/clientes/1/cobranca')
      .flush({ assinatura: null, condicoes: [], pagamentos: [], eventos: [], cortesias_no_mes: 0 });
    http.expectOne('/api/equipe/suporte/clientes/1').flush({ cliente: { id: 1, nome: 'Studio', situacao: 'ativo', criado_em: null } });
    http.expectOne('/api/equipe/planos').flush([]);
    http.expectOne(URL_DADOS).flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    f.detectChanges();
    expect(q('[data-selo-dados]')).toBeNull();
    expect(q('[data-erro]')).toBeNull();
  });
});

describe('D3 — formatos', () => {
  it('data no fuso de São Paulo, com e sem fuso no texto', () => {
    expect(dataDeSaoPaulo('2026-11-29 16:50:00.123456+00')).toBe('29/11/2026 13:50');
    expect(dataDeSaoPaulo('2026-11-29T16:50:00Z')).toBe('29/11/2026 13:50');
    expect(dataDeSaoPaulo('2026-11-29T16:50:00-03:00')).toBe('29/11/2026 16:50');
    expect(dataDeSaoPaulo(null)).toBe('—');
    expect(dataDeSaoPaulo('lixo')).toBe('—');
  });

  it('o texto do que falta usa os rótulos', () => {
    expect(textoDoQueFalta(['uf', 'documento'])).toBe('Faltam: UF, CPF ou CNPJ');
  });
});
