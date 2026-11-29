// Spec G (G3): o número que a pessoa digita para a lista "a IA não responde". Brasil por padrão, com DDD obrigatório: "(42) 99999-8888".
// Começando com "+", vale o código do país e só os dígitos (sem máscara): "+1 4155551234".

export const LIMITE_DE_DIGITOS_BR = 11;
export const LIMITE_DE_DIGITOS_FORA = 15;

// A máscara enquanto a pessoa digita.
export function mascararTelefone(texto: string): string {
  const t = texto.trimStart();
  if (t.startsWith('+')) {
    const fora = t.replace(/\D/g, '').slice(0, LIMITE_DE_DIGITOS_FORA);
    return `+${fora}`;
  }
  const d = t.replace(/\D/g, '').slice(0, LIMITE_DE_DIGITOS_BR);
  if (!d) return '';
  if (d.length <= 2) return `(${d}`;
  const resto = d.slice(2);
  const corte = d.length <= 10 ? 4 : 5;
  const fim = resto.slice(corte);
  return `(${d.slice(0, 2)}) ${resto.slice(0, corte)}${fim ? `-${fim}` : ''}`;
}

// O que o campo diz de errado antes de chamar o servidor; null se está bom para enviar.
export function erroDoNumero(texto: string): string | null {
  const t = texto.trim();
  const digitos = t.replace(/\D/g, '');
  if (!digitos) return 'Informe o número com DDD.';
  if (t.startsWith('+'))
    return digitos.length < 8
      ? 'Número curto demais: confira o código do país e os dígitos.'
      : null;
  if (digitos.length < 10) return 'Informe o DDD junto com o número.';
  return null;
}

// O que vai para o servidor: o texto da máscara (ele separa o que é DDD, número e código do país).
export function numeroParaEnviar(texto: string): string {
  return texto.trim();
}

// O contato da lista como a pessoa lê: "(42) 99999-8888"; de fora do Brasil "+código número"; sem telefone, "Contato sem telefone".
export function contatoDaLista(contato: string): string {
  if (contato.endsWith('@lid')) return 'Contato sem telefone';
  if (!/^\d+$/.test(contato)) return contato;
  if (contato.startsWith('55') && (contato.length === 12 || contato.length === 13)) {
    return mascararTelefone(contato.slice(2));
  }
  return `+${contato}`;
}
