// Spec AG3, CAG3.6 (parte unitária): posição por minuto, sobreposição em colunas, faixa visível e a hora no fuso da agenda.
import {
  agoraNoFuso,
  colunasDeSobreposicao,
  faixaDoIntervalo,
  diaFechado,
  faixaVisivel,
  inicioDaSemana,
  minutoAbsoluto,
  pedacoDoBloqueio,
  posicaoNaGrade,
  rotuloDoDia,
  somarDias,
} from './posicao-na-grade';

describe('posicao-na-grade (CAG3.6)', () => {
  it('posiciona por minuto na faixa visível, em porcentagem', () => {
    const faixa = { inicio: 9 * 60, fim: 18 * 60 };
    expect(posicaoNaGrade({ inicio: 9 * 60, fim: 10 * 60 }, faixa)).toEqual({ topo: 0, altura: (60 / 540) * 100 });
    const p = posicaoNaGrade({ inicio: 15 * 60, fim: 16 * 60 }, faixa);
    expect(p.topo).toBeCloseTo((6 / 9) * 100, 5);
    expect(p.altura).toBeCloseTo((1 / 9) * 100, 5);
  });

  it('dois compromissos sobrepostos dividem a largura; o que vem depois não herda a divisão', () => {
    const m = colunasDeSobreposicao([
      { id: 1, inicio: 900, fim: 960 },
      { id: 2, inicio: 900, fim: 960 },
      { id: 3, inicio: 960, fim: 1020 },
    ]);
    expect(m.get(1)).toEqual({ coluna: 0, colunas: 2 });
    expect(m.get(2)).toEqual({ coluna: 1, colunas: 2 });
    expect(m.get(3)).toEqual({ coluna: 0, colunas: 1 });
  });

  it('uma cadeia (A cruza B, B cruza C) usa as colunas de que precisa e reaproveita as livres', () => {
    const m = colunasDeSobreposicao([
      { id: 1, inicio: 600, fim: 700 },
      { id: 2, inicio: 650, fim: 750 },
      { id: 3, inicio: 700, fim: 800 },
    ]);
    expect(m.get(1)).toEqual({ coluna: 0, colunas: 2 });
    expect(m.get(2)).toEqual({ coluna: 1, colunas: 2 });
    expect(m.get(3)).toEqual({ coluna: 0, colunas: 2 });
  });

  it('a faixa vai do menor início ao maior fim do expediente; sem expediente, 07:00 a 20:00; cresce para caber compromisso fora dele', () => {
    const exp = { qui: [['09:00', '18:00']] } as never;
    expect(faixaVisivel([exp], '2026-12-10', [])).toEqual({ inicio: 540, fim: 1080 });
    expect(faixaVisivel([null], '2026-12-10', [])).toEqual({ inicio: 420, fim: 1200 });
    expect(faixaVisivel([exp], '2026-12-10', [{ inicio: 480, fim: 1140 }])).toEqual({ inicio: 480, fim: 1140 });
  });

  it('datas: semana começa na segunda, soma de dias atravessa o mês e o rótulo diz Hoje e Amanhã', () => {
    expect(inicioDaSemana('2026-12-10')).toBe('2026-12-07');
    expect(inicioDaSemana('2026-12-13')).toBe('2026-12-07');
    expect(somarDias('2026-12-30', 3)).toBe('2027-01-02');
    expect(rotuloDoDia('2026-12-10', '2026-12-10')).toBe('Hoje, quinta, 10/12');
    expect(rotuloDoDia('2026-12-11', '2026-12-10')).toBe('Amanhã, sexta, 11/12');
  });

  it('o bloqueio de vários dias dá um pedaço em cada dia e nenhum fora do período', () => {
    const b = { inicio: '2026-12-22T00:00:00-04:00', fim: '2027-01-03T00:00:00-04:00' };
    expect(pedacoDoBloqueio(b, '2026-12-25')).toEqual({ inicio: 0, fim: 1440 });
    expect(pedacoDoBloqueio(b, '2026-12-21')).toBeNull();
    expect(pedacoDoBloqueio(b, '2027-01-03')).toBeNull();
    expect(minutoAbsoluto('2026-12-10T08:30') - minutoAbsoluto('2026-12-10')).toBe(510);
  });

  it('a hora de agora vem do fuso da agenda, não do navegador', () => {
    const agora = new Date('2026-12-10T12:30:00Z');
    expect(agoraNoFuso('America/Manaus', agora)).toEqual({ data: '2026-12-10', minutos: 8 * 60 + 30 });
    expect(agoraNoFuso('America/Sao_Paulo', agora)).toEqual({ data: '2026-12-10', minutos: 9 * 60 + 30 });
    // virada de dia
    expect(agoraNoFuso('America/Manaus', new Date('2026-12-11T02:00:00Z'))).toEqual({ data: '2026-12-10', minutos: 22 * 60 });
  });
});

// Spec X lote 3, CAX13.5 (DXL3.9): a grade segue o expediente; dia fechado não alarga a faixa e leva a marca "Fechado"
describe('faixaDoIntervalo e diaFechado (CAX13.5)', () => {
  const SEMANA = ['2026-12-07', '2026-12-08', '2026-12-09', '2026-12-10', '2026-12-11', '2026-12-12', '2026-12-13'];
  const SEG_A_SAB = Object.fromEntries(['seg', 'ter', 'qua', 'qui', 'sex', 'sab'].map((d) => [d, [['06:00', '17:00']]])) as never;

  it('expediente de segunda a sábado, 06 a 17: a semana vai de 06 a 17 e o domingo é fechado', () => {
    const dias = SEMANA.map((data) => ({ expedientes: [SEG_A_SAB], data, ocupados: [] }));
    expect(faixaDoIntervalo(dias)).toEqual({ inicio: 6 * 60, fim: 17 * 60 });
    expect(diaFechado([SEG_A_SAB], '2026-12-13')).toBe(true);
    expect(diaFechado([SEG_A_SAB], '2026-12-08')).toBe(false);
  });

  it('um compromisso às 18:00 de terça leva a grade até as 19:00', () => {
    const dias = SEMANA.map((data) => ({
      expedientes: [SEG_A_SAB],
      data,
      ocupados: data === '2026-12-08' ? [{ inicio: 18 * 60, fim: 18 * 60 + 30 }] : [],
    }));
    expect(faixaDoIntervalo(dias)).toEqual({ inicio: 6 * 60, fim: 19 * 60 });
  });

  it('agenda sem expediente nenhum usa 07 a 20 e todos os dias são fechados', () => {
    const dias = SEMANA.map((data) => ({ expedientes: [{}, null], data, ocupados: [] }));
    expect(faixaDoIntervalo(dias)).toEqual({ inicio: 7 * 60, fim: 20 * 60 });
    for (const d of SEMANA) expect(diaFechado([{}, null], d)).toBe(true);
  });
});

// Spec X lote 3, CAX13.5, volta 1 da revisão: sem expediente em nenhum dia, o padrão 07 a 20 é a base e os compromissos só ampliam
describe('faixaDoIntervalo sem expediente (CAX13.5)', () => {
  it('sem expediente e com compromisso às 10:00: continua 07 a 20', () => {
    const dias = [{ expedientes: [{}, null], data: '2026-12-08', ocupados: [{ inicio: 10 * 60, fim: 10 * 60 + 30 }] }];
    expect(faixaDoIntervalo(dias)).toEqual({ inicio: 7 * 60, fim: 20 * 60 });
  });

  it('domingo fechado com compromisso às 21:00 no Dia: 07 a 20 ampliado até as 22:00', () => {
    const seg = Object.fromEntries(['seg', 'ter', 'qua', 'qui', 'sex', 'sab'].map((d) => [d, [['06:00', '17:00']]])) as never;
    const dias = [{ expedientes: [seg], data: '2026-12-13', ocupados: [{ inicio: 21 * 60, fim: 21 * 60 + 30 }] }];
    expect(diaFechado([seg], '2026-12-13')).toBe(true);
    expect(faixaDoIntervalo(dias)).toEqual({ inicio: 7 * 60, fim: 22 * 60 });
  });
});
