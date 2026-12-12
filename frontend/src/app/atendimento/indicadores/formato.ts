// Formatação dos indicadores (spec 14): tempos, porcentagens e o delta sobre o período anterior.

// Acima de 48 h a espera vira dias inteiros: "12 dias", não "311 h 51 min" (spec X, lote 4, X14).
const LIMITE_EM_DIAS_S = 48 * 3600;

// 45 s, 3 min, 1 h 5 min, 12 dias. Mediana em segundos (pode ter meio segundo); null é ausência.
export function tempoLegivel(segundos: number | null | undefined): string | null {
  if (segundos === null || segundos === undefined || !Number.isFinite(segundos)) return null;
  // A faixa se decide pelo valor de verdade, depois se arredonda: 47 h 59 min 45 s nunca vira "48 h" (48 h exatas são "2 dias").
  if (segundos >= LIMITE_EM_DIAS_S) return `${Math.floor(segundos / 86400)} dias`;
  const s = Math.round(segundos);
  if (s < 60) return `${s} s`;
  const minutos = Math.min(Math.round(s / 60), LIMITE_EM_DIAS_S / 60 - 1);
  if (minutos < 60) return `${minutos} min`;
  const horas = Math.floor(minutos / 60);
  const resto = minutos % 60;
  return resto ? `${horas} h ${resto} min` : `${horas} h`;
}

export function porcentagem(taxa: number | null | undefined): string | null {
  if (taxa === null || taxa === undefined || Number.isNaN(taxa)) return null;
  return `${Math.round(taxa * 100)}%`;
}

export function inteiro(valor: number): string {
  return new Intl.NumberFormat('pt-BR').format(valor);
}

// Uma casa decimal em pt-BR: 2,4 (a média de voltas, o percentual do servidor)
export function decimal(valor: number): string {
  return new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 }).format(valor);
}

// "2026-12-07" -> "07/12/2026", sem passar por Date
export function dataCompleta(dia: string): string {
  const [ano, mes, d] = dia.split('-');
  return `${d}/${mes}/${ano}`;
}

// "1 profissional", "2 profissionais", "1.012 horários"
export function plural(n: number, singular: string, pluralDe: string): string {
  return `${inteiro(n)} ${n === 1 ? singular : pluralDe}`;
}

// "os 7 dias anteriores", "o dia anterior".
export function periodoAnterior(dias: number): string {
  return dias === 1 ? 'o dia anterior' : `os ${dias} dias anteriores`;
}

// "Igual aos 7 dias anteriores", "Igual ao dia anterior": a contração de "a" com "os"/"o" (spec X, lote 4, X14).
export function igualAoAnterior(dias: number): string {
  return dias === 1 ? 'Igual ao dia anterior' : `Igual aos ${dias} dias anteriores`;
}

// Delta em texto, sem cor: "+12% que os 7 dias anteriores". Para taxas (pontos percentuais),
// "+5 pontos que...". Sem base no anterior, diz que não há com o que comparar.
export function delta(
  atual: number | null | undefined,
  anterior: number | null | undefined,
  dias: number,
  tipo: 'relativo' | 'pontos' = 'relativo',
): string {
  const quando = periodoAnterior(dias);
  if (atual === null || atual === undefined || anterior === null || anterior === undefined) {
    return `Sem dados para comparar com ${quando}`;
  }
  if (tipo === 'pontos') {
    const pontos = Math.round((atual - anterior) * 100);
    if (pontos === 0) return igualAoAnterior(dias);
    return `${pontos > 0 ? '+' : ''}${pontos} ${Math.abs(pontos) === 1 ? 'ponto' : 'pontos'} que ${quando}`;
  }
  if (anterior === 0) return atual === 0 ? igualAoAnterior(dias) : `Sem dados para comparar com ${quando}`;
  const pct = Math.round(((atual - anterior) / anterior) * 100);
  if (pct === 0) return igualAoAnterior(dias);
  return `${pct > 0 ? '+' : ''}${pct}% que ${quando}`;
}

// "2026-10-12" -> "12/10", sem passar por Date (que leria como UTC e poderia trocar o dia).
export function diaCurto(dia: string): string {
  const [, mes, d] = dia.split('-');
  return `${d}/${mes}`;
}

export const DIAS_DA_SEMANA = ['segunda', 'terça', 'quarta', 'quinta', 'sexta', 'sábado', 'domingo'];
export const DIAS_CURTOS = ['Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb', 'Dom'];

// Direção do delta para o otz-kpi__tendencia ("Maior"/"Menor"), com o mesmo arredondamento do
// texto: sem base para comparar ou igual, não há tendência.
export function tendencia(
  atual: number | null | undefined,
  anterior: number | null | undefined,
  tipo: 'relativo' | 'pontos' = 'relativo',
): 'alta' | 'baixa' | null {
  if (atual === null || atual === undefined || anterior === null || anterior === undefined) return null;
  const variacao =
    tipo === 'pontos'
      ? Math.round((atual - anterior) * 100)
      : anterior === 0
        ? 0
        : Math.round(((atual - anterior) / anterior) * 100);
  if (!variacao || Number.isNaN(variacao)) return null;
  return variacao > 0 ? 'alta' : 'baixa';
}

// A cor da variação segue o que é bom ou ruim para o indicador (spec X, lote 4, X14): tempo maior é ruim, taxa maior é boa e
// volume não é nem uma coisa nem outra. A seta e o texto "Maior"/"Menor" continuam: a cor nunca vai sozinha.
export type SentidoDoIndicador = 'maior-melhor' | 'menor-melhor' | 'neutro';

export function qualidadeDaVariacao(sentido: SentidoDoIndicador, direcao: 'alta' | 'baixa' | null): 'boa' | 'ruim' | null {
  if (direcao === null || sentido === 'neutro') return null;
  const subiu = direcao === 'alta';
  return subiu === (sentido === 'maior-melhor') ? 'boa' : 'ruim';
}

// "11 passagens em 5 conversas": o cartão conta passagens, e uma conversa pode passar mais de uma vez
export function fraseDasPassagens(passagens: number, conversas: number | null | undefined): string {
  if (conversas === null || conversas === undefined) return 'Neste período';
  const p = passagens === 1 ? '1 passagem' : `${passagens} passagens`;
  const c = conversas === 1 ? '1 conversa' : `${conversas} conversas`;
  return `${p} em ${c}`;
}
