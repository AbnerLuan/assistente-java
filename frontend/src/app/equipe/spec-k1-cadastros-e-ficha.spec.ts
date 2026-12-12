// Spec K1 (painel da equipe: cadastros e ficha): a lista de aprovados, a ficha do cadastro, a ficha do cliente, o contador do menu, o destino do "Ver como" e a saudação do cliente.
// Componentes reais, API simulada, dados sintéticos. Nada lê o relógio: as datas vêm fixas e o fuso é o de São Paulo.
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { AprovadoDoCadastro, FichaDoCadastro, FichaDoCliente, ResumoDoCadastro } from '../core/api';
import { AuthService } from '../core/auth.service';
import { authInterceptor } from '../core/auth.interceptor';
import { EuService } from '../core/eu.service';
import { estabilizar } from '../test/spec40';
import { AcessoPage } from '../acesso/acesso.page';
import { InicioPage } from '../cliente/inicio.page';
import { PAINEL_DE_OPERACAO, PainelDoClienteService } from '../cliente/painel-do-cliente.service';
import {
  cotacaoDoDolar,
  dataHoraSp,
  documentoLegivel,
  horaSp,
  linkDoWhatsapp,
  rotuloDaOrigem,
  rotuloDoNicho,
  whatsappLegivel,
} from '../shared/formatos-da-equipe';
import { CadastrosAguardandoService, INTERVALO_CADASTROS_MS } from './cadastros-aguardando.service';
import { FichaClientePage } from './ficha-cliente.page';
import { FichaDoCadastroPage } from './ficha-do-cadastro.page';
import { FilaDeCadastrosPage } from './fila-de-cadastros.page';
import { VerComoService } from './ver-como.service';

@Component({ template: '' })
class Vazio {}

const texto = (e: Element | null) => (e?.textContent ?? '').replace(/\s+/g, ' ').trim();
let http: HttpTestingController;

function preparar(id = '7', extra: object[] = []): void {
  localStorage.clear();
  sessionStorage.clear();
  localStorage.setItem('assistente.token', 'tok');
  localStorage.setItem('assistente.expira_em', new Date(Date.now() + 3_600_000).toISOString());
  TestBed.configureTestingModule({
    providers: [
      provideRouter([{ path: '**', component: Vazio }]),
      provideHttpClient(withInterceptors([authInterceptor])),
      provideHttpClientTesting(),
      { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ id }) } } },
      ...extra,
    ],
  });
  http = TestBed.inject(HttpTestingController);
}

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
  sessionStorage.clear();
});

function resumo(id: number, extra: Partial<ResumoDoCadastro> = {}): ResumoDoCadastro {
  return {
    id,
    nome: 'Ana Souza',
    situacao: 'pendente',
    origem: 'autocadastro',
    nicho: 'estetica',
    criado_em: '2026-11-29 11:15:22+00',
    responsavel: { nome: 'Ana Souza', email: 'ana@clinica.example' },
    formulario: { estado: 'enviado', enviado_em: '2026-11-29 11:20:00+00', resumo: { nome_da_clinica: 'Clínica Aurora', cidade: 'Cidade de Teste', conversas_por_dia: '10_a_30' } },
    aceites_em_dia: true,
    abaixo_do_criterio: false,
    base_da_ia_preenchida: false,
    ...extra,
  };
}

function fichaDoCadastro(extra: Partial<FichaDoCadastro> = {}): FichaDoCadastro {
  return {
    ...resumo(7),
    aprovado_em: null,
    recusado_em: null,
    motivo_da_recusa: null,
    respostas: { nome_da_clinica: 'Clínica Aurora', documento: '11222333000181', whatsapp: '5542987654321' },
    aceites: [],
    aprovados_na_semana: 1,
    ...extra,
  };
}

describe('Formatos da equipe (K1)', () => {
  it('CAK1.4: a data vem no fuso de São Paulo; sem deslocamento fica como está; sem data, traço', () => {
    expect(dataHoraSp('2026-11-29 11:15:22+00')).toBe('29/11/2026 08:15');
    expect(dataHoraSp('2026-11-29T11:15:22Z')).toBe('29/11/2026 08:15');
    expect(dataHoraSp('2026-11-29T08:15:22-03:00')).toBe('29/11/2026 08:15');
    expect(dataHoraSp('2026-11-29 08:15:22.123456-03')).toBe('29/11/2026 08:15');
    expect(dataHoraSp('2026-11-29T08:15:22')).toBe('29/11/2026 08:15');
    expect(dataHoraSp('2026-11-30 01:30:00+00')).toBe('29/11/2026 22:30');
    expect(horaSp('2026-11-29T12:00:00Z')).toBe('09:00');
    expect(dataHoraSp(null)).toBe('—');
    expect(dataHoraSp('quando der')).toBe('—');
  });

  it('CAK1.4: WhatsApp formatado e com link; documento com máscara; nicho e origem em português', () => {
    expect(whatsappLegivel('5542987654321')).toBe('(42) 98765-4321');
    expect(whatsappLegivel('(42) 98765-4321')).toBe('(42) 98765-4321');
    expect(whatsappLegivel('554233334444')).toBe('(42) 3333-4444');
    expect(linkDoWhatsapp('5542987654321')).toBe('https://wa.me/5542987654321');
    expect(linkDoWhatsapp('42987654321')).toBe('https://wa.me/5542987654321');
    expect(linkDoWhatsapp('123')).toBeNull();
    expect(whatsappLegivel('123')).toBe('123');
    expect(documentoLegivel('11222333000181')).toBe('11.222.333/0001-81');
    expect(documentoLegivel('12345678909')).toBe('123.456.789-09');
    expect(documentoLegivel(null)).toBe('—');
    expect(rotuloDoNicho('estetica')).toBe('Estética');
    expect(rotuloDoNicho('odonto')).toBe('Odonto');
    expect(rotuloDaOrigem('autocadastro')).toBe('Cadastro pelo site');
    expect(rotuloDaOrigem('equipe')).toBe('Criado pela equipe');
  });

  it('CAK1.5: a cotação é a que a tela Custos guarda, ou a padrão (sem rede)', () => {
    localStorage.clear();
    expect(cotacaoDoDolar()).toBe(5.5);
    localStorage.setItem('assistente.cotacao_usd_brl', '6.1');
    expect(cotacaoDoDolar()).toBe(6.1);
    localStorage.setItem('assistente.cotacao_usd_brl', 'abc');
    expect(cotacaoDoDolar()).toBe(5.5);
  });
});

describe('Ficha do cadastro (K1)', () => {
  function abrir(f0: FichaDoCadastro) {
    preparar('7');
    const f = TestBed.createComponent(FichaDoCadastroPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros/7').flush(f0);
    if (f0.situacao === 'pendente') http.expectOne('/api/equipe/planos').flush([]);
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('CAK1.4: datas legíveis, WhatsApp clicável, documento com máscara e "Voltar para a fila" como botão-link', () => {
    const el = abrir(fichaDoCadastro());
    expect(texto(el.querySelector('[data-criado-em]'))).toBe('29/11/2026 08:15');
    expect(texto(el.querySelector('[data-estado-do-formulario]'))).toBe('Enviado em 29/11/2026 08:20');
    const zap = el.querySelector<HTMLAnchorElement>('[data-whatsapp] a')!;
    expect(zap.getAttribute('href')).toBe('https://wa.me/5542987654321');
    expect(zap.getAttribute('rel')).toContain('noopener');
    expect(texto(zap)).toBe('(42) 98765-4321');
    expect(texto(el.querySelector('[data-resposta="documento"]'))).toContain('11.222.333/0001-81');
    const voltar = el.querySelector<HTMLAnchorElement>('[data-voltar]')!;
    expect(voltar.tagName).toBe('A');
    expect(voltar.getAttribute('href')).toBe('/equipe/cadastros');
    expect(el.querySelector('[data-aprovado]')).toBeNull();
    expect(el.querySelector('[data-proximo-passo]')).toBeNull();
  });

  it('CAK1.2 e CAK1.3: aprovada, diz quem aprovou e quando e mostra o próximo passo com o botão do "Ver como"', () => {
    const el = abrir(
      fichaDoCadastro({ situacao: 'ativo', aprovado_em: '2026-11-29 12:00:00+00', aprovado_por: 'Ju', proximo_passo: 'aplicar_modelo' }),
    );
    expect(texto(el.querySelector('[data-aprovado]'))).toBe('por Ju em 29/11/2026 09:00');
    expect(texto(el.querySelector('[data-passo-titulo]'))).toBe('Aplicar o modelo de estética e colar os serviços');
    const configuracao = el.querySelector<HTMLButtonElement>('[data-abrir-configuracao]')!;
    const abrirComo = vi.spyOn(TestBed.inject(VerComoService), 'abrir').mockImplementation(() => undefined);
    configuracao.click();
    expect(abrirComo).toHaveBeenCalledWith(7, 'configurar');
    expect(el.querySelector('[data-ficha-do-cliente]')?.getAttribute('href')).toBe('/equipe/clientes/7');
  });

  it('CAK1.3: com o passo feito (proximo_passo nulo) o aviso some', () => {
    const el = abrir(fichaDoCadastro({ situacao: 'ativo', aprovado_em: '2026-11-29 12:00:00+00', aprovado_por: 'Ju', proximo_passo: null }));
    expect(el.querySelector('[data-proximo-passo]')).toBeNull();
    expect(texto(el.querySelector('[data-aprovado]'))).toContain('por Ju');
  });
});

describe('Fila de cadastros (K1)', () => {
  const aprovado = (id: number, extra: Partial<AprovadoDoCadastro> = {}): AprovadoDoCadastro => ({
    ...resumo(id, { situacao: 'ativo' }),
    aprovado_em: '2026-11-29 12:00:00+00',
    aprovado_por: 'Ju',
    ...extra,
  });

  it('CAK1.1: "N aprovado(s) nos últimos 7 dias" abre a aba Aprovados, com quem aprovou, quando e o link das respostas', () => {
    preparar();
    const f = TestBed.createComponent(FilaDeCadastrosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({ aprovados_na_semana: 2, cadastros: [resumo(8)] });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(texto(el.querySelector('[data-cadastro]'))).toContain('29/11/2026 08:15');
    el.querySelector<HTMLButtonElement>('[data-ver-aprovados]')!.click();
    http.expectOne('/api/equipe/cadastros/aprovados').flush({
      aprovados_na_semana: 2,
      cadastros: [aprovado(5), aprovado(4, { aprovado_por: null, formulario: { ...resumo(4).formulario, resumo: { nome_da_clinica: null, cidade: null, conversas_por_dia: null } } })],
    });
    f.detectChanges();
    const linhas = el.querySelectorAll('[data-aprovado]');
    expect(linhas.length).toBe(2);
    expect(texto(linhas[0].querySelector('[data-aprovado-em]'))).toBe('Aprovado por Ju em 29/11/2026 09:00');
    expect(texto(linhas[1].querySelector('[data-aprovado-em]'))).toBe('Aprovado em 29/11/2026 09:00');
    expect(linhas[0].querySelector('[data-abrir]')?.getAttribute('href')).toBe('/equipe/cadastros/5');
    expect(linhas[0].querySelector('[data-abrir-cliente]')?.getAttribute('href')).toBe('/equipe/clientes/5');
    expect(el.querySelector('[data-cadastro]')).toBeNull();
    // voltar para a fila
    el.querySelector<HTMLButtonElement>('[data-aba="fila"]')!.click();
    f.detectChanges();
    expect(el.querySelectorAll('[data-cadastro]').length).toBe(1);
  });

  it('CAK1.1: sem aprovados a aba diz isso; erro da API aparece; zero aprovados não vira link', () => {
    preparar();
    const f = TestBed.createComponent(FilaDeCadastrosPage);
    f.detectChanges();
    http.expectOne('/api/equipe/cadastros').flush({ aprovados_na_semana: 0, cadastros: [] });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-ver-aprovados]')).toBeNull();
    el.querySelector<HTMLButtonElement>('[data-aba="aprovados"]')!.click();
    http.expectOne('/api/equipe/cadastros/aprovados').flush({ aprovados_na_semana: 0, cadastros: [] });
    f.detectChanges();
    expect(el.querySelector('[data-vazia-aprovados]')).not.toBeNull();
    el.querySelector<HTMLButtonElement>('[data-aba="aprovados"]')!.click();
    http.expectOne('/api/equipe/cadastros/aprovados').flush({ detail: 'x' }, { status: 500, statusText: 'Erro' });
    f.detectChanges();
    expect(el.querySelector('[data-erro-aprovados]')).not.toBeNull();
  });
});

describe('Contador de cadastros do menu (K1)', () => {
  it('CAK1.8: conta só os cadastros com o formulário enviado', () => {
    vi.useFakeTimers();
    try {
      preparar();
      const servico = TestBed.inject(CadastrosAguardandoService);
      servico.acompanhar(true);
      vi.advanceTimersByTime(1);
      http.expectOne('/api/equipe/cadastros').flush({
        aprovados_na_semana: 0,
        cadastros: [
          resumo(1),
          resumo(2, { formulario: { estado: 'rascunho', enviado_em: null, resumo: { nome_da_clinica: null, cidade: null, conversas_por_dia: null } } }),
          resumo(3, { formulario: { estado: 'nenhum', enviado_em: null, resumo: { nome_da_clinica: null, cidade: null, conversas_por_dia: null } } }),
          resumo(4),
        ],
      });
      expect(servico.total()).toBe(2);
      expect(servico.temFila()).toBe(true);
      servico.acompanhar(false);
      expect(INTERVALO_CADASTROS_MS).toBeGreaterThan(0);
    } finally {
      vi.useRealTimers();
    }
  });
});

const FICHA_DO_CLIENTE: FichaDoCliente = {
  cliente: { id: 7, nome: 'ana souza', situacao: 'ativo', criado_em: '2026-11-29 11:15:22+00' },
  cadastro: {
    clinica: 'Clínica Aurora',
    responsavel: { nome: 'Ana Souza', email: 'ana@clinica.example', whatsapp: '5542987654321' },
    formulario_estado: 'enviado',
    aprovado_por: 'Ju',
  },
  proximo_passo: 'aplicar_modelo',
  conta: {
    razao_social: 'Aurora Estética Ltda',
    documento: '11222333000181',
    email_cobranca: 'financeiro-da-clinica-aurora@dominio-bem-comprido.example',
    nicho: 'estetica',
    origem: 'autocadastro',
    aprovado_em: '2026-11-29 12:00:00+00',
    criado_em: '2026-11-29 11:15:22+00',
  },
  assinatura: null,
  resumo: {
    assinatura: 'teste',
    numeros_total: 1,
    numeros_conectados: 1,
    numero_pior_status: 'conectado',
    numero_pior_status_em: null,
    ultima_recebida_em: null,
    falhas_24h: 0,
    esperando_agora: 0,
    custo_ia_mes_usd: 2,
    limite_custo_ia_usd: 20,
    custo_ia_percentual: 10,
    inicio_do_teste: null,
    dia_do_teste: null,
    minutos_de_suporte_mes: 0,
    calculado_em: '2026-11-29T12:00:00Z',
    atualizado_ha_s: 10,
    erro_em: null,
    atencao: [],
  },
  avisos: {},
  acessos: [],
  suporte: { minutos_mes: 0, ultimos: [] },
};

describe('Ficha do cliente (K1)', () => {
  function abrir(ficha: FichaDoCliente, cotacao?: string) {
    preparar('7');
    if (cotacao) localStorage.setItem('assistente.cotacao_usd_brl', cotacao);
    const f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(ficha);
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('CAK1.5 (CAX16.2): o título é o nome da lista; o nome do formulário vem numa linha à parte; o responsável embaixo, com o WhatsApp e o botão "Abrir conversa"', () => {
    const el = abrir(FICHA_DO_CLIENTE);
    expect(texto(el.querySelector('[data-titulo]'))).toBe('ana souza');
    expect(texto(el.querySelector('[data-nome-no-formulario]'))).toBe('Nome no formulário de cadastro: Clínica Aurora');
    expect(texto(el.querySelector('[data-responsavel]'))).toContain('Responsável: Ana Souza');
    expect(texto(el.querySelector('[data-responsavel] [data-whatsapp]'))).toBe('(42) 98765-4321');
    const conversa = el.querySelector<HTMLAnchorElement>('[data-abrir-conversa]')!;
    expect(conversa.getAttribute('href')).toBe('https://wa.me/5542987654321');
    expect(conversa.getAttribute('rel')).toContain('noopener');
    expect(texto(conversa)).toBe('Abrir conversa');
    expect(el.querySelector('[data-respostas-do-cadastro]')?.getAttribute('href')).toBe('/equipe/cadastros/7');
  });

  it('CAK1.5: sem cadastro (cliente da instalação) o título é o nome, sem responsável nem link das respostas', () => {
    const el = abrir({ ...FICHA_DO_CLIENTE, cadastro: null, proximo_passo: null });
    expect(texto(el.querySelector('[data-titulo]'))).toBe('ana souza');
    expect(el.querySelector('[data-nome-no-formulario]')).toBeNull();
    expect(el.querySelector('[data-responsavel]')).toBeNull();
    expect(el.querySelector('[data-respostas-do-cadastro]')).toBeNull();
    expect(el.querySelector('[data-proximo-passo]')).toBeNull();
  });

  it('CAK1.5: documento com máscara, nicho e origem traduzidos, e-mail sem quebra no meio e cobrança em botão', () => {
    const el = abrir(FICHA_DO_CLIENTE);
    expect(texto(el.querySelector('[data-documento]'))).toBe('11.222.333/0001-81');
    expect(texto(el.querySelector('[data-nicho]'))).toBe('Estética');
    expect(texto(el.querySelector('[data-origem]'))).toBe('Cadastro pelo site');
    expect(el.querySelector('[data-email]')?.classList.contains('ficha__email')).toBe(true);
    const cobranca = el.querySelector<HTMLAnchorElement>('[data-abrir-cobranca]')!;
    expect(texto(cobranca)).toBe('Abrir cobrança');
    expect(cobranca.classList.contains('otz-botao')).toBe(true);
    expect(cobranca.getAttribute('href')).toBe('/equipe/clientes/7/cobranca');
  });

  it('CAK1.5: "Situação da conexão", "Atualizado às" e o custo de IA em reais pela cotação configurada', () => {
    const el = abrir(FICHA_DO_CLIENTE, '5');
    const t = texto(el);
    expect(t).toContain('Situação da conexão');
    expect(t).not.toContain('Pior status');
    expect(t).not.toContain('Fotografia de');
    expect(texto(el.querySelector('[data-atualizado]'))).toBe('Atualizado às 09:00 de 29/11/2026.');
    expect(texto(el.querySelector('[data-custo]'))).toBe('R$ 10,00 de R$ 100,00 (10% do limite)');
    expect(t).not.toContain('US$');
    expect(texto(el.querySelector('[data-cotacao]'))).toContain('R$ 5,00 por dólar');
  });

  it('CAK1.3: o próximo passo abre a configuração da IA pelo "Ver como" e some quando o servidor não o manda', () => {
    const el = abrir(FICHA_DO_CLIENTE);
    expect(texto(el.querySelector('[data-passo-titulo]'))).toBe('Aplicar o modelo de estética e colar os serviços');
    const abrirComo = vi.spyOn(TestBed.inject(VerComoService), 'abrir').mockImplementation(() => undefined);
    el.querySelector<HTMLButtonElement>('[data-abrir-configuracao]')!.click();
    expect(abrirComo).toHaveBeenCalledWith(7, 'configurar');
    // Spec U5, U26: "Respostas do cadastro" uma vez só na ficha (o botão do cabeçalho); o cartão do próximo passo não o repete
    expect(el.querySelector('[data-ver-respostas]')).toBeNull();
    expect(el.querySelector('[data-respostas-do-cadastro]')?.getAttribute('href')).toBe('/equipe/cadastros/7');
    TestBed.resetTestingModule();
    const feito = abrir({ ...FICHA_DO_CLIENTE, proximo_passo: null });
    expect(feito.querySelector('[data-proximo-passo]')).toBeNull();
  });
});

describe('Telefone do responsável e próximo passo (U13)', () => {
  function abrir(ficha: FichaDoCliente): HTMLElement {
    preparar('7');
    const f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes/7').flush(ficha);
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }
  const comResponsavel = (responsavel: Record<string, unknown>): FichaDoCliente => ({
    ...FICHA_DO_CLIENTE,
    cadastro: { ...FICHA_DO_CLIENTE.cadastro!, responsavel: { nome: 'Ana Souza', email: 'ana@clinica.example', whatsapp: '5542987654321', ...responsavel } },
  });

  // CAU5.13.3: o topo e Dados cadastrais leem a mesma fonte: o servidor manda o telefone e de onde ele veio
  it('o topo mostra o telefone dos dados cadastrais, sem o aviso do formulário', () => {
    const el = abrir(comResponsavel({ telefone: '21988887777', telefone_origem: 'dados_cadastrais' }));
    expect(texto(el.querySelector('[data-responsavel] [data-whatsapp]'))).toBe('(21) 98888-7777');
    expect(el.querySelector('[data-origem-telefone]')).toBeNull();
  });

  it('sem telefone nos dados cadastrais, o topo mostra o do formulário e diz que veio dele', () => {
    const el = abrir(comResponsavel({ telefone: '5542987654321', telefone_origem: 'formulario' }));
    expect(texto(el.querySelector('[data-responsavel] [data-whatsapp]'))).toBe('(42) 98765-4321');
    expect(texto(el.querySelector('[data-origem-telefone]'))).toBe('(do formulário de ativação)');
  });

  // CAU5.13.1 e CAU5.13.2: o texto do cartão depende do passo; sem passo, sem cartão
  it('o passo "preencher_servicos" pede "Serviços e preços" e não fala do modelo', () => {
    const el = abrir({ ...FICHA_DO_CLIENTE, proximo_passo: 'preencher_servicos' });
    expect(texto(el.querySelector('[data-passo-titulo]'))).toBe('Preencher "Serviços e preços"');
    expect(texto(el.querySelector('[data-passo-ajuda]'))).toContain('a base ainda não tem "Serviços e preços"');
    expect(texto(el.querySelector('[data-passo-ajuda]'))).not.toContain('ainda não tem o modelo');
  });
});

describe('"Ver como" com destino (K1)', () => {
  it('CAK1.3: o endereço da aba leva o destino no fragmento, ao lado do token', () => {
    preparar();
    const aba = { location: { href: '' }, opener: 'x', close: vi.fn() };
    vi.spyOn(window, 'open').mockImplementation(() => aba as unknown as Window);
    TestBed.inject(VerComoService).abrir(7, 'configurar');
    http.expectOne('/api/equipe/clientes/7/acesso').flush({ token: 'TOK.EN', expira_em: 'x', cliente_id: 7, modo: 'ver' });
    expect(aba.location.href).toContain('/acesso#acesso=TOK.EN&ir=configurar&cliente=7');
  });

  it('CAK1.3: sem destino o endereço leva só o token e o cliente', () => {
    preparar();
    const aba = { location: { href: '' }, opener: 'x', close: vi.fn() };
    vi.spyOn(window, 'open').mockImplementation(() => aba as unknown as Window);
    TestBed.inject(VerComoService).abrir(7);
    http.expectOne('/api/equipe/clientes/7/acesso').flush({ token: 'TOK.EN', expira_em: 'x', cliente_id: 7, modo: 'ver' });
    expect(aba.location.href).toMatch(/\/acesso#acesso=TOK\.EN&cliente=7$/);
  });

  it('CAK1.3: a aba lê o destino da lista fechada e cai no Início para qualquer outro valor', () => {
    for (const [hash, esperado] of [
      ['#acesso=tok&ir=configurar', '/cliente/configurar'],
      ['#acesso=tok&ir=ia', '/cliente/ia-avancada'],
      ['#acesso=tok&ir=constructor', '/cliente'],
      ['#acesso=tok&ir=//outro.site', '/cliente'],
      ['#acesso=tok', '/cliente'],
    ] as const) {
      TestBed.resetTestingModule();
      preparar();
      window.history.replaceState(null, '', '/admin/acesso' + hash);
      const entrar = vi.spyOn(TestBed.inject(AuthService), 'entrarComAcesso').mockImplementation(() => undefined);
      const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      TestBed.createComponent(AcessoPage);
      expect(entrar).toHaveBeenCalledWith('tok', { clienteId: null, modo: 'ver' });
      expect(navegar).toHaveBeenCalledWith(esperado, { replaceUrl: true });
    }
  });
});

describe('Saudação do Início no "Ver como" (K1)', () => {
  it('CAK1.9: em acesso da equipe a saudação é a do cliente, nunca "Administrador"', async () => {
    preparar();
    TestBed.inject(PainelDoClienteService).painel.set({
      ...PAINEL_DE_OPERACAO,
      modo: 'cliente',
      cliente: { nome: 'Clínica Aurora', nome_exibicao: null, tem_logo: false },
      responsavel: true,
      menu: ['inicio'],
      primeiros_passos: [
        { passo: 'termo', feito: true },
        { passo: 'conectar', feito: false },
        { passo: 'instrucoes', feito: false },
        { passo: 'teste', feito: false },
      ],
    });
    TestBed.inject(EuService).eu.set({ tipo: 'master', id: null, login: null, nome: 'Administrador', trocar_senha: false, permissoes: {} } as never);
    vi.spyOn(TestBed.inject(AuthService), 'emModoAcesso').mockReturnValue(true);
    const f = TestBed.createComponent(InicioPage);
    f.detectChanges();
    await estabilizar(f, 2);
    http.expectOne((r) => r.url === '/api/cliente/inicio').flush({
      periodo: { desde: '2026-11-22', ate: '2026-11-28' },
      atendidas: 0,
      fora_do_horario: 0,
      primeira_resposta_mediana_s: null,
      esperando_agora: 0,
      sem_resposta_agora: 0,
      passadas_para_a_equipe: 0,
      anterior: { atendidas: 0, fora_do_horario: 0, primeira_resposta_mediana_s: null },
      retomadas: null,
      proximos_passos: null,
    });
    await estabilizar(f);
    const saudacao = texto((f.nativeElement as HTMLElement).querySelector('[data-saudacao]'));
    expect(saudacao).toBe('Olá, Clínica Aurora. Faltam 3 passos para a IA começar a atender.');
    expect(saudacao).not.toContain('Administrador');
  });
});
