import { DiaSemana, FaixaHorario, HorarioComercial } from '../core/api';

// Horário comercial do número (atendimento_config.horario_json): o mesmo formato e as mesmas regras
// do servidor (modulos/atendimento/horario.py), para avisar no campo antes de salvar.

export const DIAS: { dia: DiaSemana; rotulo: string }[] = [
  { dia: 'seg', rotulo: 'Segunda' },
  { dia: 'ter', rotulo: 'Terça' },
  { dia: 'qua', rotulo: 'Quarta' },
  { dia: 'qui', rotulo: 'Quinta' },
  { dia: 'sex', rotulo: 'Sexta' },
  { dia: 'sab', rotulo: 'Sábado' },
  { dia: 'dom', rotulo: 'Domingo' },
];

export type FaixasPorDia = Record<DiaSemana, FaixaHorario[]>;

export interface HorarioEditavel {
  faixas: FaixasPorDia;
  feriados: string[];
}

const HORA = /^([01]\d|2[0-3]):[0-5]\d$/;
const DATA = /^\d{4}-\d{2}-\d{2}$/;

export function semFaixas(): FaixasPorDia {
  return { seg: [], ter: [], qua: [], qui: [], sex: [], sab: [], dom: [] };
}

// O que veio do servidor; texto que não é o objeto esperado vira horário vazio (sempre fora).
export function lerHorario(json: string | null | undefined): HorarioEditavel {
  const faixas = semFaixas();
  let feriados: string[] = [];
  let dados: unknown = null;
  try {
    dados = JSON.parse(json || '{}');
  } catch {
    dados = null;
  }
  if (dados && typeof dados === 'object' && !Array.isArray(dados)) {
    const obj = dados as Record<string, unknown>;
    for (const { dia } of DIAS) {
      const lista = obj[dia];
      if (!Array.isArray(lista)) continue;
      faixas[dia] = lista
        .filter((f): f is [string, string] => Array.isArray(f) && f.length === 2 && f.every((h) => typeof h === 'string'))
        .map(([inicio, fim]) => [inicio, fim] as FaixaHorario);
    }
    if (Array.isArray(obj['feriados'])) {
      feriados = obj['feriados'].filter((d): d is string => typeof d === 'string');
    }
  }
  return { faixas, feriados };
}

export function dataValida(data: string): boolean {
  if (!DATA.test(data)) return false;
  const [a, m, d] = data.split('-').map(Number);
  const dt = new Date(Date.UTC(a, m - 1, d));
  return dt.getUTCFullYear() === a && dt.getUTCMonth() === m - 1 && dt.getUTCDate() === d;
}

// null se as faixas do dia estão boas; senão, o motivo, como o servidor diria.
export function erroDoDia(faixas: FaixaHorario[]): string | null {
  for (const [inicio, fim] of faixas) {
    if (!HORA.test(inicio) || !HORA.test(fim)) return 'Preencha início e fim, de 00:00 a 23:59.';
    if (inicio >= fim) return `A faixa ${inicio}–${fim} termina antes de começar.`;
  }
  const ordenadas = [...faixas].sort((x, y) => (x[0] < y[0] ? -1 : x[0] > y[0] ? 1 : 0));
  for (let i = 1; i < ordenadas.length; i++) {
    const [a, b] = [ordenadas[i - 1], ordenadas[i]];
    if (b[0] < a[1]) return `As faixas ${a[0]}–${a[1]} e ${b[0]}–${b[1]} se sobrepõem.`;
  }
  return null;
}

// O objeto que vai no PUT: só os dias com faixas (em ordem) e os feriados, sem repetição.
export function montarHorario(horario: HorarioEditavel): HorarioComercial {
  const saida: HorarioComercial = {};
  for (const { dia } of DIAS) {
    const faixas = horario.faixas[dia];
    if (faixas.length) {
      saida[dia] = [...faixas]
        .map(([i, f]) => [i, f] as FaixaHorario)
        .sort((x, y) => (x[0] < y[0] ? -1 : x[0] > y[0] ? 1 : 0));
    }
  }
  const feriados = [...new Set(horario.feriados)].sort();
  if (feriados.length) saida.feriados = feriados;
  return saida;
}
