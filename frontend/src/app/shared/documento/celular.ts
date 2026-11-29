// Spec U, U2 (D8): celular brasileiro com máscara (DD) 9XXXX-XXXX enquanto digita. A mesma regra do servidor (base/whatsapp/Telefones.celular): DDD da lista da Anatel,
// 11 dígitos com o 9 depois do DDD, nove dígitos do número não todos iguais. O servidor grava 55 + os 11 dígitos.

const DDDS = new Set(
  '11 12 13 14 15 16 17 18 19 21 22 24 27 28 31 32 33 34 35 37 38 41 42 43 44 45 46 47 48 49 51 53 54 55 61 62 63 64 65 66 67 68 69 71 73 74 75 77 79 81 82 83 84 85 86 87 88 89 91 92 93 94 95 96 97 98 99'.split(
    ' ',
  ),
);

export const dddValido = (ddd: string): boolean => DDDS.has(ddd);

// Só os dígitos, no máximo 11; um 55 na frente de um número completo (13 dígitos, colado com +55) é tirado
export function celularSoDigitos(texto: string): string {
  let d = texto.replace(/[^0-9]/g, '');
  if (d.length === 13 && d.startsWith('55')) d = d.slice(2);
  return d.slice(0, 11);
}

export function mascararCelular(texto: string): string {
  const d = celularSoDigitos(texto);
  if (!d) return '';
  if (d.length <= 2) return `(${d}`;
  if (d.length <= 7) return `(${d.slice(0, 2)}) ${d.slice(2)}`;
  return `(${d.slice(0, 2)}) ${d.slice(2, 7)}-${d.slice(7)}`;
}

// null se vale (ou está vazio); senão o que está errado, em ordem: tamanho, DDD, o 9, sequência repetida
export function erroDoCelular(texto: string): string | null {
  const d = celularSoDigitos(texto);
  if (!d) return null;
  if (d.length < 11) return 'Falta dígito: use DDD e 9 números, como (11) 91234-5678';
  if (!dddValido(d.slice(0, 2))) return 'DDD inválido';
  if (d[2] !== '9') return 'O celular começa com 9 depois do DDD';
  if (new Set(d.slice(2)).size === 1) return 'Número inválido';
  return null;
}
