// Spec X, lote 4 (X14): o formato dos números da Visão geral. CAX14.5 (contração do "Igual"), CAX14.6 (dias acima de 48 h) e CAX14.7 (cor segue bom ou ruim).
import { delta, igualAoAnterior, qualidadeDaVariacao, tempoLegivel, tendencia } from './formato';

describe('Spec X lote 4: CAX14.5 "Igual aos 7 dias anteriores"', () => {
  it('contrai "a" com "os" e "o", nunca "Igual a os"', () => {
    expect(igualAoAnterior(7)).toBe('Igual aos 7 dias anteriores');
    expect(igualAoAnterior(30)).toBe('Igual aos 30 dias anteriores');
    expect(igualAoAnterior(1)).toBe('Igual ao dia anterior');
  });

  it.each([
    ['relativo', 90, 90, 7, 'Igual aos 7 dias anteriores'],
    ['relativo', 90.2, 90, 7, 'Igual aos 7 dias anteriores'],
    ['relativo', 0, 0, 1, 'Igual ao dia anterior'],
    ['pontos', 0.25, 0.25, 7, 'Igual aos 7 dias anteriores'],
  ] as const)('delta %s (%s x %s, %s dias)', (tipo, atual, anterior, dias, esperado) => {
    expect(delta(atual, anterior, dias, tipo)).toBe(esperado);
  });

  it('as outras frases continuam: "+34% que os 7 dias anteriores" e "Sem dados para comparar com ..."', () => {
    expect(delta(134, 100, 7)).toBe('+34% que os 7 dias anteriores');
    expect(delta(5, 0, 7)).toBe('Sem dados para comparar com os 7 dias anteriores');
    expect(delta(null, 3, 1)).toBe('Sem dados para comparar com o dia anterior');
  });
});

describe('Spec X lote 4: CAX14.6 espera acima de 48 h em dias', () => {
  it.each([
    [45, '45 s'],
    [180, '3 min'],
    [3900, '1 h 5 min'],
    [47 * 3600 + 59 * 60, '47 h 59 min'],
    [48 * 3600, '2 dias'],
    [311 * 3600 + 51 * 60, '12 dias'],
    [90 * 86400, '90 dias'],
  ])('%s s = %s', (segundos, esperado) => {
    expect(tempoLegivel(segundos)).toBe(esperado);
  });

  it('ausência continua nula', () => {
    expect(tempoLegivel(null)).toBeNull();
    expect(tempoLegivel(Number.NaN)).toBeNull();
  });
});

describe('Spec X lote 4: CAX14.7 a cor segue bom ou ruim', () => {
  it('tempo: maior é ruim, menor é bom', () => {
    expect(qualidadeDaVariacao('menor-melhor', 'alta')).toBe('ruim');
    expect(qualidadeDaVariacao('menor-melhor', 'baixa')).toBe('boa');
  });

  it('taxa: maior é boa, menor é ruim', () => {
    expect(qualidadeDaVariacao('maior-melhor', 'alta')).toBe('boa');
    expect(qualidadeDaVariacao('maior-melhor', 'baixa')).toBe('ruim');
  });

  it('volume e "sem variação" não têm cor', () => {
    expect(qualidadeDaVariacao('neutro', 'alta')).toBeNull();
    expect(qualidadeDaVariacao('neutro', 'baixa')).toBeNull();
    expect(qualidadeDaVariacao('menor-melhor', null)).toBeNull();
  });

  it('a resposta mais lenta do pedido (5 min contra 3 min 44 s) é "alta" e vira alerta', () => {
    const dir = tendencia(300, 224);
    expect(dir).toBe('alta');
    expect(qualidadeDaVariacao('menor-melhor', dir)).toBe('ruim');
  });
});

describe('Spec X lote 4: tempoLegivel nas bordas (QA D3 e D5)', () => {
  it('D3: infinito não vira "Infinity dias": é ausência', () => {
    expect(tempoLegivel(Number.POSITIVE_INFINITY)).toBeNull();
    expect(tempoLegivel(Number.NEGATIVE_INFINITY)).toBeNull();
    expect(tempoLegivel(Number.NaN)).toBeNull();
  });

  it('D5: a faixa se decide antes de arredondar: 47 h 59 min 45 s não vira "48 h"; 48 h exatas são "2 dias"', () => {
    expect(tempoLegivel(48 * 3600 - 15)).toBe('47 h 59 min');
    expect(tempoLegivel(48 * 3600 - 0.4)).toBe('47 h 59 min');
    expect(tempoLegivel(48 * 3600)).toBe('2 dias');
    expect(tempoLegivel(3585)).toBe('1 h');
  });
});
