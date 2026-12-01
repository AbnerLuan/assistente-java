// Spec AG3, CAG3.6 (parte unitária): posição por minuto, sobreposição em colunas, faixa visível e a hora no fuso da agenda.
import {
  agoraNoFuso,
  colunasDeSobreposicao,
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
