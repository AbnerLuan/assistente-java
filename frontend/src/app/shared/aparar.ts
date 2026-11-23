// Apara como o servidor (pydantic strip_whitespace, que usa a propriedade Unicode White_Space): ao
// contrário do String.trim(), tira U+0085 (NEL) e mantém U+FEFF; U+001C a U+001F também ficam, como
// no servidor. Assim o limite contado no painel é o mesmo que a API aplica.
const ESPACO = '[\\t\\n\\v\\f\\r \\u0085\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000]';
const BORDAS = new RegExp(`^${ESPACO}+|${ESPACO}+$`, 'g');

export function apararComoServidor(texto: string): string {
  return texto.replace(BORDAS, '');
}

// Caracteres como o Python conta (code points), não unidades UTF-16.
export function caracteres(texto: string): number {
  return [...texto].length;
}
