import { HorarioDoCliente } from '../configurar.service';
import { BloqueioOut, CompromissoOut } from './agenda.tipos';

// Spec AG3, DAG3.15: funções puras da grade. Tudo em minutos do fuso da agenda; o fuso do navegador nunca entra (DAG3.3):
// a hora vem das strings que o servidor já mandou no fuso da agenda.

const DIAS = ['dom', 'seg', 'ter', 'qua', 'qui', 'sex', 'sab'] as const;
export const FAIXA_PADRAO = { inicio: 7 * 60, fim: 20 * 60 };

export interface Faixa {
  inicio: number;
  fim: number;
}

export function minutosDe(hora: string): number {
  const [h, m] = hora.split(':');
  return Number(h) * 60 + Number(m);
}

export function horaDe(minutos: number): string {
  const h = Math.floor(minutos / 60);
  const m = minutos % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

// Os minutos corridos desde 1970 de um "AAAA-MM-DD[THH:MM...]" tratado como relógio de parede (sem fuso)
export function minutoAbsoluto(local: string): number {
  const [a, m, d] = local.slice(0, 10).split('-').map(Number);
  const hora = local.length >= 16 ? minutosDe(local.slice(11, 16)) : 0;
  return Date.UTC(a, m - 1, d) / 60000 + hora;
}

export function somarDias(data: string, dias: number): string {
  const [a, m, d] = data.split('-').map(Number);
  return new Date(Date.UTC(a, m - 1, d + dias)).toISOString().slice(0, 10);
}

export function diaDaSemana(data: string): (typeof DIAS)[number] {
  const [a, m, d] = data.split('-').map(Number);
  return DIAS[new Date(Date.UTC(a, m - 1, d)).getUTCDay()];
}

// Segunda-feira da semana da data
export function inicioDaSemana(data: string): string {
  const dia = new Date(`${data}T00:00:00Z`).getUTCDay();
  return somarDias(data, -((dia + 6) % 7));
}

export function expedienteDoDia(expediente: HorarioDoCliente | null | undefined, data: string): Faixa[] {
  const faixas = expediente?.[diaDaSemana(data)] ?? [];
  return faixas.map(([ini, fim]) => ({ inicio: minutosDe(ini), fim: minutosDe(fim) }));
}

// O pedaço de [inicio, fim) (ISO local) que cai em `data`, em minutos do dia; null se não toca o dia
export function pedacoDoDia(inicio: string, fim: string, data: string): Faixa | null {
  const base = minutoAbsoluto(data);
  const ini = Math.max(minutoAbsoluto(inicio) - base, 0);
  const f = Math.min(minutoAbsoluto(fim) - base, 24 * 60);
  return f > ini ? { inicio: ini, fim: f } : null;
}

export function pedacoDoCompromisso(c: Pick<CompromissoOut, 'inicio' | 'fim'>, data: string): Faixa | null {
  return pedacoDoDia(c.inicio, c.fim, data);
}

export function pedacoDoBloqueio(b: Pick<BloqueioOut, 'inicio' | 'fim'>, data: string): Faixa | null {
  return pedacoDoDia(b.inicio, b.fim, data);
}

// Do menor início ao maior fim do expediente do dia (agenda e recursos); 07:00 a 20:00 sem expediente; ampliada para caber compromisso fora dele
export function faixaVisivel(expedientes: (HorarioDoCliente | null | undefined)[], data: string, ocupados: Faixa[]): Faixa {
  const faixas = expedientes.flatMap((e) => expedienteDoDia(e, data));
  let inicio = faixas.length ? Math.min(...faixas.map((f) => f.inicio)) : FAIXA_PADRAO.inicio;
  let fim = faixas.length ? Math.max(...faixas.map((f) => f.fim)) : FAIXA_PADRAO.fim;
  for (const o of ocupados) {
    inicio = Math.min(inicio, o.inicio);
    fim = Math.max(fim, o.fim);
  }
  // Linhas inteiras de hora
  inicio = Math.floor(inicio / 60) * 60;
  fim = Math.min(Math.ceil(fim / 60) * 60, 24 * 60);
  return { inicio, fim };
}

// Spec X lote 3 (DXL3.9): o dia sem nenhuma faixa de expediente (agenda e recurso) é dia fechado
export function diaFechado(expedientes: (HorarioDoCliente | null | undefined)[], data: string): boolean {
  return expedientes.every((e) => expedienteDoDia(e, data).length === 0);
}

// A faixa de um intervalo de dias (a visão Semana ou o dia): a união só dos dias COM expediente, mais o que estiver ocupado em qualquer dia. Dia fechado
// não alarga a grade. Se nenhum dia do intervalo tem expediente, parte do padrão 07:00 a 20:00 e só então amplia pelos ocupados (DXL3.9).
export function faixaDoIntervalo(
  dias: { expedientes: (HorarioDoCliente | null | undefined)[]; data: string; ocupados: Faixa[] }[],
): Faixa {
  const doExpediente = dias.flatMap((d) => d.expedientes.flatMap((e) => expedienteDoDia(e, d.data)));
  let inicio = doExpediente.length ? Math.min(...doExpediente.map((f) => f.inicio)) : FAIXA_PADRAO.inicio;
  let fim = doExpediente.length ? Math.max(...doExpediente.map((f) => f.fim)) : FAIXA_PADRAO.fim;
  for (const o of dias.flatMap((d) => d.ocupados)) {
    inicio = Math.min(inicio, o.inicio);
    fim = Math.max(fim, o.fim);
  }
  return {
    inicio: Math.floor(inicio / 60) * 60,
    fim: Math.min(Math.ceil(fim / 60) * 60, 24 * 60),
  };
}

// O topo e a altura em porcentagem da faixa visível (minuto → posição)
export function posicaoNaGrade(item: Faixa, faixa: Faixa): { topo: number; altura: number } {
  const total = faixa.fim - faixa.inicio;
  const topo = ((Math.max(item.inicio, faixa.inicio) - faixa.inicio) / total) * 100;
  const altura = ((Math.min(item.fim, faixa.fim) - Math.max(item.inicio, faixa.inicio)) / total) * 100;
  return { topo, altura };
}

export interface ColunaDeSobreposicao {
  coluna: number;
  colunas: number;
}

// Itens que se sobrepõem na mesma coluna (encaixe) dividem a largura: cada grupo de itens ligados por sobreposição usa tantas
// faixas quantas precisar, e cada item fica na primeira livre.
export function colunasDeSobreposicao(itens: { id: number; inicio: number; fim: number }[]): Map<number, ColunaDeSobreposicao> {
  const ordenados = [...itens].sort((a, b) => a.inicio - b.inicio || a.fim - b.fim || a.id - b.id);
  const saida = new Map<number, ColunaDeSobreposicao>();
  let grupo: { id: number; coluna: number }[] = [];
  let fimDoGrupo = -1;
  let fins: number[] = [];
  const fechar = (): void => {
    const colunas = Math.max(1, fins.length);
    for (const g of grupo) saida.set(g.id, { coluna: g.coluna, colunas });
    grupo = [];
    fins = [];
  };
  for (const item of ordenados) {
    if (grupo.length && item.inicio >= fimDoGrupo) fechar();
    let coluna = fins.findIndex((f) => f <= item.inicio);
    if (coluna < 0) coluna = fins.length;
    fins[coluna] = item.fim;
    grupo.push({ id: item.id, coluna });
    fimDoGrupo = Math.max(fimDoGrupo, item.fim);
    if (grupo.length === 1) fimDoGrupo = item.fim;
  }
  fechar();
  return saida;
}

// A hora de parede do fuso da agenda agora (só a linha do "agora" usa Intl, com o fuso da agenda)
export function agoraNoFuso(fuso: string, agora: Date): { data: string; minutos: number } {
  const partes = new Intl.DateTimeFormat('en-CA', {
    timeZone: fuso,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(agora);
  const v = (tipo: string): string => partes.find((p) => p.type === tipo)?.value ?? '00';
  return { data: `${v('year')}-${v('month')}-${v('day')}`, minutos: Number(v('hour')) * 60 + Number(v('minute')) };
}

// "AAAA-MM-DDTHH:MM" → ["AAAA-MM-DD", "HH:MM"]: o relógio de parede que o servidor mandou
export function partesLocais(iso: string): { data: string; hora: string } {
  return { data: iso.slice(0, 10), hora: iso.slice(11, 16) };
}

const DIAS_POR_EXTENSO = ['domingo', 'segunda', 'terça', 'quarta', 'quinta', 'sexta', 'sábado'];
export function rotuloDoDia(data: string, hoje: string): string {
  const [, m, d] = data.split('-');
  const nome = DIAS_POR_EXTENSO[new Date(`${data}T00:00:00Z`).getUTCDay()];
  const base = `${nome}, ${d}/${m}`;
  if (hoje && data === hoje) return `Hoje, ${base}`;
  if (hoje && data === somarDias(hoje, 1)) return `Amanhã, ${base}`;
  return base;
}

export function rotuloCurtoDoDia(data: string): string {
  const [, m, d] = data.split('-');
  return `${DIAS_POR_EXTENSO[new Date(`${data}T00:00:00Z`).getUTCDay()].slice(0, 3)} ${d}/${m}`;
}
