// Spec 31, CA31.12: textoDeEspera.
import { textoDeEspera } from './aguardando.page';

describe('CA31.12 textoDeEspera', () => {
  const casos: [number, string][] = [
    [0, 'menos de 1 min'],
    [45, '45 min'],
    [60, '1 h'],
    [1350, '22 h 30 min'],
    [1440, '1 dia'],
    [1500, '1 dia 1 h'],
    [4320, '3 dias'],
  ];
  for (const [min, esperado] of casos) {
    it(`CA31.12_${min}_min_vira_${esperado.replace(/\W+/g, '_')}`, () => {
      expect(textoDeEspera(min)).toBe(esperado);
    });
  }

  it('CA31.12_limites', () => {
    expect(textoDeEspera(1)).toBe('1 min');
    expect(textoDeEspera(59)).toBe('59 min');
    expect(textoDeEspera(61)).toBe('1 h 1 min');
    expect(textoDeEspera(1439)).toBe('23 h 59 min');
    expect(textoDeEspera(1499)).toBe('1 dia');
    expect(textoDeEspera(2879)).toBe('1 dia 23 h');
    expect(textoDeEspera(2880)).toBe('2 dias');
    expect(textoDeEspera(2939)).toBe('2 dias');
    expect(textoDeEspera(525_600)).toBe('365 dias');
  });

  it('CA31.12_negativo_e_fracao_nao_quebram', () => {
    expect(textoDeEspera(-5)).toBe('menos de 1 min');
    expect(textoDeEspera(0.4)).toBe('menos de 1 min');
  });
});
