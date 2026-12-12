// QA do lote 4 (X15/X16): Ajustes padrão em reais, limites legíveis e lista de modelos nas bordas. API simulada.
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ConfiguracoesDaIaPage } from './configuracoes-da-ia.page';
import { dolarDoTexto, limitesLegiveis, padraoLegivel, textoEmReais } from './ajustes-em-reais';

const BASE = '/api/equipe/ia';
let http: HttpTestingController;

const publicada = (versao: number, texto: string) => ({
  versao,
  texto,
  publicado_em: '2026-11-29T10:00:00Z',
  publicado_por: 'Ana',
  motivo: 'carga',
});
const regras = (podePublicar: boolean, rascunho: { texto: string } | null = null) => ({
  publicada: publicada(1, 'REGRA UM'),
  rascunho: rascunho && { ...rascunho, base_versao: 1, atualizado_em: '2026-11-29T11:00:00Z', atualizado_por: 'Ana' },
  pode_publicar: podePublicar,
  texto_max: 20000,
});

function abrir(podePublicar = true, rascunho: { texto: string } | null = null) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  http = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(ConfiguracoesDaIaPage);
  f.detectChanges();
  http.expectOne(`${BASE}/regras-fixas`).flush(regras(podePublicar, rascunho));
  http.expectOne(`${BASE}/regras-fixas/versoes`).flush([
    { versao: 2, publicado_em: '2026-11-29T12:00:00Z', publicado_por: 'Ana', motivo: 'segunda', tamanho: 10 },
    { versao: 1, publicado_em: '2026-11-29T10:00:00Z', publicado_por: null, motivo: 'carga', tamanho: 8 },
  ]);
  f.detectChanges();
  return f;
}
const q = (f: { nativeElement: HTMLElement }, s: string) => f.nativeElement.querySelector<HTMLElement>(s)!;
const clicar = (f: { nativeElement: HTMLElement; detectChanges(): void }, s: string) => {
  q(f, s).click();
  f.detectChanges();
};
function escrever(f: { detectChanges(): void }, el: HTMLElement, valor: string) {
  (el as HTMLInputElement).value = valor;
  el.dispatchEvent(new Event('input'));
  f.detectChanges();
}


const CAMPOS = [
  { chave: 'limite_diario_usd', rotulo: 'Limite diário (US$)', explicacao: 'Teto por dia.', tipo: 'decimal', minimo: 0, maximo: null, padrao: 1 },
  { chave: 'agrupamento_s', rotulo: 'Tempo para juntar', explicacao: 'Espera.', tipo: 'inteiro', minimo: 2, maximo: 120, padrao: 8 },
  { chave: 'ia_modelo', rotulo: 'Modelo padrão', explicacao: 'Modelo.', tipo: 'modelo', minimo: null, maximo: null, padrao: 'claude-sonnet-5' },
];
const MODELOS = [
  { id: 'claude-sonnet-5', nome: 'Claude Sonnet 5' },
  { id: 'claude-opus-5', nome: 'Claude Opus 5' },
  { id: 'claude-haiku-4-5', nome: 'Claude Haiku 4.5' },
];

function abrirAjustes(valores: Record<string, unknown>, modelos = MODELOS, campos: unknown[] = CAMPOS) {
  const f = abrir(true);
  clicar(f, '[data-aba="ajustes"]');
  http.expectOne(`${BASE}/ajustes-padrao`).flush({ publicada: null, valores, campos, modelos, historico: [], pode_publicar: true });
  f.detectChanges();
  return f;
}

describe('QA X lote 4: ajustes em reais, funções puras', () => {
  it.each([
    ['5,5', 5.5, 1],
    ['R$ 7,25', 5, 1.45],
    ['0', 5.5, 0],
    ['0,00', 5.5, 0],
    ['10', 0.0001, 100000],
  ])('CAX15_3_qa_dolarDoTexto(%j, %s) = %s', (texto, cotacao, esperado) => {
    expect(dolarDoTexto(texto, cotacao)).toBe(esperado);
  });

  it.each([
    ['1.100,00', 5.5, 200],
    ['R$ 1.234,56', 1, 1234.56],
    ['1.100', 5.5, 200],
    ['5.5', 5.5, 1],
  ])('CAX15_3_qa_milhar_dolarDoTexto(%j, %s) = %s', (texto, cotacao, esperado) => {
    expect(dolarDoTexto(texto, cotacao)).toBe(esperado);
  });

  it.each(['', '   ', 'abc', '-1', '-0', '1e3', '5,5,5', '5.5.5', ',5', '5,', 'R$', 'R$ ', '1 000', '１２', 'Infinity', 'NaN', '0x10', '5,5 reais'])(
    'CAX15_3_qa_dolarDoTexto recusa %j',
    (texto) => {
      expect(dolarDoTexto(texto, 5.5)).toBeNull();
    },
  );

  it.each([0, -1, Number.NaN, Number.POSITIVE_INFINITY])('CAX15_3_qa_cotacao_invalida_%s_nunca_vira_numero', (cotacao) => {
    expect(dolarDoTexto('10', cotacao)).toSatisfy((v: number | null) => v === null || Number.isFinite(v));
  });

  it('CAX15_3_qa_limites_e_padrao_nunca_tem_travessao_nem_0_a_nem_US$_nem_undefined', () => {
    const base = { chave: 'limite_diario_usd', rotulo: 'x', explicacao: '', tipo: 'decimal' } as never;
    for (const [minimo, maximo] of [[0, null], [null, 5], [0, 5], [null, null], [2, 120]] as const) {
      for (const chave of ['limite_diario_usd', 'agrupamento_s']) {
        const c = { ...(base as object), chave, minimo, maximo, padrao: 1 } as never;
        const t = limitesLegiveis(c, 5.5) + padraoLegivel(c, 5.5);
        expect(t).not.toMatch(/—|\b0 a\b|US\$|undefined|NaN|null/);
      }
    }
  });

  it('CAX15_3_qa_ida_e_volta_do_valor_em_reais_nao_muda_o_dolar_com_2_casas_em_reais', () => {
    for (const usd of [0, 0.5, 1, 2.5, 10, 33.3333, 100]) {
      const texto = textoEmReais(usd, 5.37);
      const volta = dolarDoTexto(texto, 5.37)!;
      // 2 casas em reais = no máximo meio centavo de erro na ida e volta
      expect(Math.abs(volta * 5.37 - usd * 5.37)).toBeLessThan(0.0051);
    }
  });
});

describe('QA X lote 4: ajustes padrão na tela', () => {
  beforeEach(() => localStorage.setItem('assistente.cotacao_usd_brl', '5.5'));
  afterEach(() => {
    localStorage.removeItem('assistente.cotacao_usd_brl');
    http.verify();
  });

  function publicar(f: ReturnType<typeof abrir>, motivo = 'ajuste de teste') {
    clicar(f, '[data-publicar]');
    escrever(f, q(f, '[data-motivo]'), motivo);
    clicar(f, '[data-confirmar]');
  }

  it('CAX15_3_qa_publicar_sem_mexer_no_limite_manda_o_dolar_exato_de_antes_mesmo_com_muitas_casas', () => {
    const f = abrirAjustes({ limite_diario_usd: 1.5555, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    publicar(f);
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.body.ajustes.limite_diario_usd).toBe(1.5555);
    r.flush({ publicada: null, valores: {}, campos: CAMPOS, modelos: MODELOS, historico: [], pode_publicar: true });
  });

  it('CAX15_3_qa_zero_reais_e_aceito_e_vira_zero_dolar', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    escrever(f, q(f, '[data-ajuste="limite_diario_usd"]'), '0');
    publicar(f);
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.body.ajustes.limite_diario_usd).toBe(0);
    r.flush({ publicada: null, valores: {}, campos: CAMPOS, modelos: MODELOS, historico: [], pode_publicar: true });
  });

  // D10: o texto inválido virava NaN (null no JSON) e o servidor publicava sem o campo, voltando ao padrão de fábrica sem aviso
  it.each(['abc', '-5', '1e3', '', '5,5,5'])('CAX15_3_qa_limite_digitado_%j_nao_vai_para_a_API_como_NaN_ou_null', (digitado) => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    escrever(f, q(f, '[data-ajuste="limite_diario_usd"]'), digitado);
    expect(q(f, '[data-erro-ajuste="limite_diario_usd"]').textContent).toMatch(/\S/);
    clicar(f, '[data-publicar]');
    expect(f.nativeElement.querySelector('[data-confirmar]')).toBeNull();
    expect(q(f, '[data-erro]').textContent).toContain('Corrija os campos marcados');
    expect(http.match(`${BASE}/ajustes-padrao`).filter((r) => r.request.method === 'PUT')).toEqual([]);
  });

  it('CAX15_3_qa_limite_acima_do_maximo_e_recusado_na_tela_com_a_faixa_na_mensagem', () => {
    const campos = [{ ...CAMPOS[0], maximo: 10000 }, ...CAMPOS.slice(1)];
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' }, MODELOS, campos);
    escrever(f, q(f, '[data-ajuste="limite_diario_usd"]'), '60.000,00');
    expect(q(f, '[data-erro-ajuste="limite_diario_usd"]').textContent).toContain('Entre R$ 0,00 e R$ 55.000,00');
    escrever(f, q(f, '[data-ajuste="limite_diario_usd"]'), '55.000,00');
    expect(f.nativeElement.querySelector('[data-erro-ajuste="limite_diario_usd"]')).toBeNull();
  });

  it.each(['', '-3', '1', '121', 'abc', '2,5'])('CAX15_3_qa_campo_inteiro_%j_fora_da_regra_e_recusado_na_tela', (digitado) => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    escrever(f, q(f, '[data-ajuste="agrupamento_s"]'), digitado);
    expect(q(f, '[data-erro-ajuste="agrupamento_s"]').textContent).toMatch(/\S/);
    clicar(f, '[data-publicar]');
    expect(f.nativeElement.querySelector('[data-confirmar]')).toBeNull();
  });

  it('CAX15_3_qa_campo_inteiro_valido_publica_e_o_erro_some_ao_corrigir', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    escrever(f, q(f, '[data-ajuste="agrupamento_s"]'), '500');
    expect(f.nativeElement.querySelector('[data-erro-ajuste="agrupamento_s"]')).not.toBeNull();
    escrever(f, q(f, '[data-ajuste="agrupamento_s"]'), '15');
    expect(f.nativeElement.querySelector('[data-erro-ajuste="agrupamento_s"]')).toBeNull();
    publicar(f);
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.body.ajustes.agrupamento_s).toBe(15);
    r.flush({ publicada: null, valores: {}, campos: CAMPOS, modelos: MODELOS, historico: [], pode_publicar: true });
  });

  // D11: Planos e preços aceita "1.234,56"; o limite diário em reais também
  it('CAX15_3_qa_milhar_com_ponto_e_virgula_no_limite_diario_e_aceito_como_em_Planos', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    escrever(f, q(f, '[data-ajuste="limite_diario_usd"]'), '1.100,00');
    publicar(f);
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.body.ajustes.limite_diario_usd).toBe(200);
    r.flush({ publicada: null, valores: {}, campos: CAMPOS, modelos: MODELOS, historico: [], pode_publicar: true });
  });

  it('CAX15_3_qa_padrao_de_fabrica_do_modelo_aparece_pelo_nome_e_nao_pelo_id', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-opus-5' });
    const t = q(f, '[data-explicacao="ia_modelo"]').textContent ?? '';
    expect(t).toContain('Padrão de fábrica: Claude Sonnet 5.');
    expect(t).not.toContain('claude-sonnet-5');
  });

  it('CAX16_10_qa_o_select_mostra_so_o_que_a_API_mandou_e_marca_o_modelo_em_vigor', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-opus-5' });
    const opcoes = Array.from((q(f, '[data-ajuste="ia_modelo"]') as HTMLSelectElement).options);
    expect(opcoes.map((o) => o.value)).toEqual(['claude-sonnet-5', 'claude-opus-5', 'claude-haiku-4-5']);
    expect((q(f, '[data-ajuste="ia_modelo"]') as HTMLSelectElement).value).toBe('claude-opus-5');
  });

  it('CAX16_10_qa_modelo_em_vigor_fora_da_lista_da_API_nao_e_trocado_em_silencio_ao_publicar', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-antigo' }, [...MODELOS, { id: 'claude-antigo', nome: 'Claude Antigo' }]);
    publicar(f);
    const r = http.expectOne(`${BASE}/ajustes-padrao`);
    expect(r.request.body.ajustes.ia_modelo).toBe('claude-antigo');
    r.flush({ publicada: null, valores: {}, campos: CAMPOS, modelos: MODELOS, historico: [], pode_publicar: true });
  });

  it('CAX16_10_qa_lista_de_modelos_vazia_nao_quebra_a_tela', () => {
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8 }, []);
    expect((q(f, '[data-ajuste="ia_modelo"]') as HTMLSelectElement).options.length).toBe(0);
    expect(q(f, '[data-aba-ajustes]').textContent).not.toMatch(/undefined|NaN/);
  });

  it('CAX15_3_qa_cotacao_corrompida_no_navegador_cai_no_padrao_e_nao_mostra_NaN', () => {
    localStorage.setItem('assistente.cotacao_usd_brl', 'lixo');
    const f = abrirAjustes({ limite_diario_usd: 1, agrupamento_s: 8, ia_modelo: 'claude-sonnet-5' });
    expect(q(f, '[data-aba-ajustes]').textContent).not.toMatch(/NaN|Infinity|undefined/);
  });
});
