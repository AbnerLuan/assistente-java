// Spec K2, R1: o preço em reais que a equipe digita, convertido em centavos inteiros SEM ponto flutuante (só texto e BigInt-free aritmética de inteiros curtos).
// Aceita "297", "297,5", "297,50", "1.234,56" e o prefixo "R$"; o ponto só vale como separador de milhar (grupos de 3). Vazio, negativo, letras e mais de 2 casas dão null.
const LIMITE_DE_DIGITOS = 9;

export function centavosDeReais(texto: string): number | null {
  const limpo = texto.replace(/^\s*R\$\s*/i, '').trim();
  const achado = /^(\d{1,3}(?:\.\d{3})+|\d+)(?:,(\d{1,2}))?$/.exec(limpo);
  if (!achado) return null;
  const inteiro = achado[1].replaceAll('.', '');
  if (inteiro.length > LIMITE_DE_DIGITOS) return null;
  const fracao = (achado[2] ?? '').padEnd(2, '0');
  return Number(inteiro) * 100 + Number(fracao);
}

// "R$ 297,00" para os centavos, também sem divisão em ponto flutuante.
export function reaisDeCentavos(centavos: number): string {
  const inteiro = Math.trunc(centavos / 100);
  const fracao = String(centavos % 100).padStart(2, '0');
  return `R$ ${String(inteiro).replace(/\B(?=(\d{3})+(?!\d))/g, '.')},${fracao}`;
}
