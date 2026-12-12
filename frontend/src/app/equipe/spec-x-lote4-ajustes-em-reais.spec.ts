// Spec X, lote 4 (CAX15.3): o limite diário dos ajustes padrão em reais e os limites em frase. Dados sintéticos.
import { CampoDeAjuste } from './configuracoes-da-ia.service';
import { dolarDoTexto, emDolar, limitesLegiveis, padraoLegivel, rotuloDoAjuste, textoEmReais } from './ajustes-em-reais';

const LIMITE: CampoDeAjuste = { chave: 'limite_diario_usd', rotulo: 'Limite diário de custo (US$)', explicacao: 'x', tipo: 'decimal', minimo: 0, maximo: null, padrao: 1 };
const AGRUPAMENTO: CampoDeAjuste = { chave: 'agrupamento_s', rotulo: 'Tempo para juntar mensagens (segundos)', explicacao: 'x', tipo: 'inteiro', minimo: 2, maximo: 120, padrao: 8 };
const TURNOS: CampoDeAjuste = { chave: 'max_turnos_ia', rotulo: 'Turnos', explicacao: 'x', tipo: 'inteiro', minimo: null, maximo: 50, padrao: 12 };
const LIVRE: CampoDeAjuste = { chave: 'livre', rotulo: 'Livre', explicacao: 'x', tipo: 'inteiro', minimo: null, maximo: null, padrao: 1 };

describe('Spec X lote 4: CAX15.3 ajustes padrão em reais', () => {
  it('só o limite diário é em dólar e o rótulo sai com "R$"', () => {
    expect(emDolar('limite_diario_usd')).toBe(true);
    expect(emDolar('agrupamento_s')).toBe(false);
    expect(rotuloDoAjuste(LIMITE)).toBe('Limite diário de custo (R$)');
    expect(rotuloDoAjuste(AGRUPAMENTO)).toBe(AGRUPAMENTO.rotulo);
    expect(rotuloDoAjuste(LIMITE)).not.toContain('US$');
  });

  it('1 dólar a 5,50 aparece como 5,50 e volta como 1', () => {
    expect(textoEmReais(1, 5.5)).toBe('5,50');
    expect(dolarDoTexto('5,50', 5.5)).toBe(1);
    expect(dolarDoTexto('R$ 5,50', 5.5)).toBe(1);
  });

  it('o que se digita em reais vira dólar com 4 casas', () => {
    expect(dolarDoTexto('10', 5.5)).toBe(1.8182);
    expect(dolarDoTexto('0', 5.5)).toBe(0);
    expect(dolarDoTexto('2.75', 5.5)).toBe(0.5);
  });

  it.each(['', 'abc', '-1', '1,2,3', 'R$'])('%j não é valor', (texto) => {
    expect(dolarDoTexto(texto, 5.5)).toBeNull();
  });

  it('o padrão de fábrica em reais', () => {
    expect(padraoLegivel(LIMITE, 5.5)).toBe('R$ 5,50');
    expect(padraoLegivel(AGRUPAMENTO, 5.5)).toBe('8');
  });

  it('limites em frase, nunca "0 a —"', () => {
    expect(limitesLegiveis(LIMITE, 5.5)).toBe('Mínimo: R$ 0,00.');
    expect(limitesLegiveis(AGRUPAMENTO, 5.5)).toBe('Entre 2 e 120.');
    expect(limitesLegiveis(TURNOS, 5.5)).toBe('Máximo: 50.');
    expect(limitesLegiveis(LIVRE, 5.5)).toBe('');
    for (const c of [LIMITE, AGRUPAMENTO, TURNOS, LIVRE]) expect(limitesLegiveis(c, 5.5)).not.toMatch(/—|\b0 a\b/);
  });
});
