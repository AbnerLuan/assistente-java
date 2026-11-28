// Dinheiro do relatório (spec R, R3): o servidor guarda centavos inteiros e o painel nunca faz conta com ponto flutuante.
// A entrada é em reais no formato do Brasil (ponto separa milhar, vírgula separa os centavos) e vira centavos só com inteiros.

// O mesmo teto do servidor (V26): R$ 0,01 a R$ 100.000,00.
export const MINIMO_CENTAVOS = 1;
export const TETO_CENTAVOS = 10_000_000;

const FORMATO_BR = /^(\d{1,3}(\.\d{3})+|\d+)(,(\d{1,2}))?$/;

// "350", "350,00", "1.234,5" e "R$ 350,00" viram centavos; qualquer outra coisa (vazio, ponto como decimal, letra, negativo, fora do teto) vira null.
export function reaisParaCentavos(texto: string): number | null {
  const limpo = texto.replace(/^\s*R\$\s*/i, '').trim();
  const partes = FORMATO_BR.exec(limpo);
  if (!partes) return null;
  const inteiro = Number(partes[1].replace(/\./g, ''));
  const centavos = Number((partes[4] ?? '').padEnd(2, '0'));
  if (!Number.isSafeInteger(inteiro)) return null;
  const total = inteiro * 100 + centavos;
  return total >= MINIMO_CENTAVOS && total <= TETO_CENTAVOS ? total : null;
}

// Centavos inteiros em "1.234,50" (sem o "R$"), para o campo de edição.
export function centavosParaCampo(centavos: number): string {
  const reais = Math.trunc(centavos / 100);
  const resto = String(centavos % 100).padStart(2, '0');
  return `${String(reais).replace(/\B(?=(\d{3})+(?!\d))/g, '.')},${resto}`;
}

// Centavos inteiros em "R$ 2.450,00".
export function formatarReais(centavos: number): string {
  return `R$ ${centavosParaCampo(centavos)}`;
}
