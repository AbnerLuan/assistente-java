// QA do lote 4 (X16): demonstração, nome da lista e da ficha, custo do limite e filtro de situação nas bordas. API simulada.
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


describe('QA X lote 4: CAX16.1/CAX16.3 demonstração na lista', () => {
  function lista(clientes: ClienteDoSuporte[]): void {
    configurar();
    f = TestBed.createComponent(ClientesPage);
    f.detectChanges();
    http.expectOne('/api/equipe/suporte/clientes').flush(clientes);
    f.detectChanges();
  }

  it('CAX16_1_qa_so_o_id_1_e_demonstracao_ids_parecidos_e_nome_igual_nao_sao', () => {
    lista([
      cliente({ id: 1, nome: 'Cliente da instalação' }),
      cliente({ id: 10, nome: 'Cliente da instalação' }),
      cliente({ id: 11, nome: 'Deu Retorno (demonstração)' }),
      cliente({ id: 100, nome: 'Outro' }),
    ]);
    for (const id of [10, 11, 100]) {
      const l = el().querySelector(`[data-tabela] [data-cliente][data-id="${id}"]`)!;
      expect(l.querySelector('[data-abrir-demonstracao]'), `id ${id}`).toBeNull();
      expect(l.querySelector('[data-ver-como]'), `id ${id}`).not.toBeNull();
      expect(l.querySelector('[data-sem-assinatura]'), `id ${id}`).not.toBeNull();
      expect(l.querySelector('[data-selo-dados]'), `id ${id}`).not.toBeNull();
    }
    expect(el().querySelectorAll('[data-tabela] [data-abrir-demonstracao]').length).toBe(1);
  });

  it('CAX16_1_qa_demonstracao_com_assinatura_de_outro_estado_nunca_mostra_os_dois_avisos', () => {
    for (const assinatura of ['sem_assinatura', 'teste', 'ativa', 'inadimplente', null, undefined]) {
      lista([cliente({ id: 1, nome: 'Cliente da instalação', assinatura: assinatura as never, dados_completos: false, dados_faltando: ['cep'] })]);
      const l = texto(el().querySelector('[data-tabela] [data-cliente][data-id="1"]'));
      expect(l, String(assinatura)).not.toContain('Sem assinatura');
      expect(l, String(assinatura)).not.toContain('Dados incompletos');
      TestBed.resetTestingModule();
    }
  });

  it('CAX16_3_qa_abrir_demonstracao_nao_chama_a_rota_de_acesso_nao_abre_aba_nem_marca_abrindo', () => {
    lista([cliente({ id: 1, nome: 'Cliente da instalação' }), cliente({ id: 11 })]);
    const abrirAba = vi.spyOn(window, 'open').mockReturnValue(null);
    el().querySelector<HTMLAnchorElement>('[data-tabela] [data-abrir-demonstracao]')!.addEventListener('click', (e) => e.preventDefault());
    el().querySelector<HTMLAnchorElement>('[data-tabela] [data-abrir-demonstracao]')!.click();
    f.detectChanges();
    http.expectNone((r) => /acesso/i.test(r.url));
    expect(abrirAba).not.toHaveBeenCalled();
    // o "Ver como" do outro cliente não ficou travado por causa do clique na demonstração
    expect(el().querySelector<HTMLButtonElement>('[data-tabela] [data-cliente][data-id="11"] [data-ver-como]')!.disabled).toBe(false);
    abrirAba.mockRestore();
  });

  it('CAX16_3_qa_abrir_demonstracao_nao_toca_nos_acessos_guardados_no_navegador', () => {
    sessionStorage.setItem('assistente.acesso', 'token-falso-curto');
    localStorage.setItem('assistente.acesso_cliente', '11');
    lista([cliente({ id: 1, nome: 'Cliente da instalação' })]);
    const antesS = JSON.stringify(Object.entries(sessionStorage));
    const antesL = JSON.stringify(Object.entries(localStorage));
    const a = el().querySelector<HTMLAnchorElement>('[data-abrir-demonstracao]')!;
    a.addEventListener('click', (e) => e.preventDefault());
    a.click();
    expect(JSON.stringify(Object.entries(sessionStorage))).toBe(antesS);
    expect(JSON.stringify(Object.entries(localStorage))).toBe(antesL);
    sessionStorage.clear();
  });

  it('CAX16_4_qa_percentual_ausente_ou_nulo_nao_escreve_undefined_nem_NaN', () => {
    lista([
      cliente({ id: 11, custo_ia_mes_usd: 1, custo_ia_percentual: null as never }),
      cliente({ id: 12, custo_ia_mes_usd: 1, custo_ia_percentual: null as never, limite_custo_ia_usd: null as never }),
      cliente({ id: 13, custo_ia_mes_usd: 0, custo_ia_percentual: 0 }),
      cliente({ id: 14, custo_ia_mes_usd: 99, custo_ia_percentual: 450 }),
    ]);
    const t = el().textContent ?? '';
    expect(t).not.toMatch(/undefined|NaN/);
    expect(texto(el().querySelector('[data-cliente][data-id="13"]'))).toContain('(0% do limite)');
    expect(texto(el().querySelector('[data-cliente][data-id="14"]'))).toContain('(450% do limite)');
  });

  it('CAX16_5_qa_filtrar_por_situacao_manda_o_valor_em_minusculas_e_o_rotulo_nao_vaza', () => {
    lista([cliente({ id: 11, situacao: 'suspenso' })]);
    const sel = el().querySelector<HTMLSelectElement>('#clientes-situacao')!;
    sel.value = 'suspenso';
    sel.dispatchEvent(new Event('change'));
    const r = http.expectOne((x) => x.url === '/api/equipe/suporte/clientes' && x.params.get('situacao') === 'suspenso');
    r.flush([cliente({ id: 11, situacao: 'suspenso' })]);
    f.detectChanges();
    expect(sel.selectedOptions[0].textContent!.trim()).toBe('Suspenso');
    expect(texto(el().querySelector('[data-cliente][data-id="11"] [data-situacao]'))).toBe('Suspenso');
  });
});

describe('QA X lote 4: CAX16.2 e CAX16.4 ficha nas bordas', () => {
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

  function abrirFicha(id: number, ficha: FichaDoCliente): void {
    configurar(String(id));
    f = TestBed.createComponent(FichaClientePage);
    f.detectChanges();
    http.expectOne(`/api/equipe/suporte/clientes/${id}`).flush(ficha);
    http.match((r) => r.url.includes('/dados-cadastrais') || r.url.endsWith('/bases-em-bloco-unico'));
    f.detectChanges();
  }

  it('CAX16_2_qa_nome_do_formulario_com_espacos_e_caixa_diferentes_so_diferem_se_o_texto_difere', () => {
    abrirFicha(7, FICHA(7, 'Aurora Estética', '  Aurora Estética  '));
    expect(el().querySelector('[data-nome-no-formulario]')).toBeNull();
  });

  it('CAX16_2_qa_nome_do_formulario_com_html_e_unicode_aparece_como_texto', () => {
    abrirFicha(7, FICHA(7, 'Clínica Sintética', '<b>Ñandú</b> 🚀'));
    const linha = el().querySelector('[data-nome-no-formulario]')!;
    expect(linha.querySelector('b')).toBeNull();
    expect(texto(linha)).toContain('<b>Ñandú</b> 🚀');
  });

  it('CAX16_2_qa_cadastro_nulo_ou_clinica_vazia_nao_cria_linha', () => {
    abrirFicha(7, FICHA(7, 'Clínica Sintética', null));
    expect(el().querySelector('[data-nome-no-formulario]')).toBeNull();
    TestBed.resetTestingModule();
    abrirFicha(7, FICHA(7, 'Clínica Sintética', ''));
    expect(el().querySelector('[data-nome-no-formulario]')).toBeNull();
  });

  it('CAX16_2_qa_demonstracao_com_formulario_diferente_mantem_o_titulo_da_demonstracao', () => {
    abrirFicha(1, FICHA(1, 'Cliente da instalação', 'Qualquer nome'));
    expect(texto(el().querySelector('[data-titulo]'))).toBe('Deu Retorno (demonstração)');
  });
});
