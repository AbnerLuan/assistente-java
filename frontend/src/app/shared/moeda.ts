// Valores em US$ no formato pt-BR. Abaixo de 1 dólar o gasto típico é de centavos e frações:
// até 4 casas ("US$ 0,0123"); a partir de 1, 2 casas ("US$ 12,50").
const ATE_4_CASAS = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 4 });
const DUAS_CASAS = new Intl.NumberFormat('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const INTEIRO = new Intl.NumberFormat('pt-BR');

export function formatarUsd(valor: number | null | undefined): string {
  if (typeof valor !== 'number' || !Number.isFinite(valor)) return '—';
  return 'US$ ' + (Math.abs(valor) < 1 ? ATE_4_CASAS : DUAS_CASAS).format(valor);
}

// Estimativa em reais (spec 40, D8): sempre 2 casas, "R$ 12,50".
export function formatarBrl(valor: number | null | undefined): string {
  if (typeof valor !== 'number' || !Number.isFinite(valor)) return '—';
  return 'R$ ' + DUAS_CASAS.format(valor);
}

export function formatarInteiro(valor: number | null | undefined): string {
  return typeof valor === 'number' && Number.isFinite(valor) ? INTEIRO.format(valor) : '—';
}

// Campo de valor em US$: aceita vírgula ou ponto como separador decimal, sem milhar
// ("0,50", "2", "1.5"). null quando não é um número >= 0.
export function lerUsd(texto: string): number | null {
  const limpo = texto.trim();
  if (!/^\d+([.,]\d+)?$/.test(limpo)) return null;
  const valor = Number(limpo.replace(',', '.'));
  return Number.isFinite(valor) ? valor : null;
}

// Para o campo: o valor gravado como o usuário escreveria ("0,5", "2"), sem perder casa nenhuma.
// É o inverso exato de lerUsd: arredondar faria a tela acusar alteração sem o usuário mexer, e
// 1e-7 viraria "0" (e salvar daria limite 0). String() devolve o menor texto que volta ao mesmo
// número, mas em notação exponencial fora de 1e-7..1e21: aí os dígitos são reescritos por extenso.
export function usdParaCampo(valor: number | null | undefined): string {
  if (typeof valor !== 'number' || !Number.isFinite(valor)) return '';
  return semExpoente(String(valor)).replace('.', ',');
}

function semExpoente(texto: string): string {
  const achado = /^(-?)(\d+)(?:\.(\d+))?e([+-]\d+)$/.exec(texto);
  if (!achado) return texto;
  const [, sinal, inteiro, fracao = '', expoente] = achado;
  const digitos = inteiro + fracao;
  // Posição da vírgula contada a partir do começo dos dígitos
  const ponto = inteiro.length + Number(expoente);
  if (ponto <= 0) return `${sinal}0.${'0'.repeat(-ponto)}${digitos}`;
  if (ponto >= digitos.length) return sinal + digitos + '0'.repeat(ponto - digitos.length);
  return `${sinal}${digitos.slice(0, ponto)}.${digitos.slice(ponto)}`;
}
