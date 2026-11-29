// Spec U, U2 (D7): CPF e CNPJ (inclusive o alfanumérico da IN RFB 2.229/2024) com máscara enquanto digita e dígito verificador. A mesma regra do servidor
// (FormularioDeAtivacao + DocumentosFiscais): se mudar aqui, muda lá.

export const TAMANHO_DO_CPF = 11;
export const TAMANHO_DO_CNPJ = 14;

// Só letras e números, em maiúsculas, no máximo 14: o valor sem pontuação que o servidor grava
export function documentoSemPontuacao(texto: string): string {
  return texto
    .replace(/[^0-9A-Za-z]/g, '')
    .toUpperCase()
    .slice(0, TAMANHO_DO_CNPJ);
}

// Até 11 caracteres a máscara é a do CPF (000.000.000-00); a partir do 12º vira a do CNPJ (AA.AAA.AAA/AAAA-00)
export function mascararDocumento(texto: string): string {
  const d = documentoSemPontuacao(texto);
  if (d.length <= TAMANHO_DO_CPF) {
    return aplicar(d, [3, 3, 3, 2], ['.', '.', '-']);
  }
  return aplicar(d, [2, 3, 3, 4, 2], ['.', '.', '/', '-']);
}

function aplicar(d: string, grupos: number[], separadores: string[]): string {
  let saida = '';
  let pos = 0;
  for (let i = 0; i < grupos.length && pos < d.length; i++) {
    if (i > 0) saida += separadores[i - 1];
    saida += d.slice(pos, pos + grupos[i]);
    pos += grupos[i];
  }
  return saida;
}

const valor = (c: string): number => c.charCodeAt(0) - 48;
const repetido = (d: string): boolean => new Set(d).size === 1;

function digito(d: string, n: number, pesoDe: (i: number) => number): number {
  let soma = 0;
  for (let i = 0; i < n; i++) soma += valor(d[i]) * pesoDe(i);
  const resto = soma % 11;
  return resto < 2 ? 0 : 11 - resto;
}

export function cpfValido(cpf: string): boolean {
  if (!/^[0-9]{11}$/.test(cpf) || repetido(cpf)) return false;
  return digito(cpf, 9, (i) => 10 - i) === valor(cpf[9]) && digito(cpf, 10, (i) => 11 - i) === valor(cpf[10]);
}

// Pesos de 2 a 9 da direita para a esquerda, repetindo; o valor da letra é o código ASCII menos 48 (A = 17)
const pesosDoCnpj = (n: number) => (i: number) => ((n - 1 - i) % 8) + 2;

export function cnpjValido(cnpj: string): boolean {
  if (!/^[0-9A-Z]{12}[0-9]{2}$/.test(cnpj) || repetido(cnpj)) return false;
  return digito(cnpj, 12, pesosDoCnpj(12)) === valor(cnpj[12]) && digito(cnpj, 13, pesosDoCnpj(13)) === valor(cnpj[13]);
}

// null se o documento vale (ou está vazio: "obrigatório" é outra regra); senão "CPF inválido" ou "CNPJ inválido"
export function erroDoDocumento(texto: string): string | null {
  const d = documentoSemPontuacao(texto);
  if (!d) return null;
  if (d.length <= TAMANHO_DO_CPF) return cpfValido(d) ? null : 'CPF inválido';
  return cnpjValido(d) ? null : 'CNPJ inválido';
}
