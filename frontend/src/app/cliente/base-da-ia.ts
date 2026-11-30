// Spec I, I4 (D8): a base da IA em seções guiadas. No servidor a base continua um texto só (informacoes): cada seção é um título "## Nome"
// seguido do texto, sempre na ordem abaixo. É o mesmo formato de SecoesDaBase.java: quem muda um muda o outro.

export type SecaoDaBase = 'servicos' | 'perguntas' | 'endereco' | 'pagamento' | 'outras';

export interface DescricaoDaSecao {
  id: SecaoDaBase;
  titulo: string;
  // O exemplo do segmento: aparece como dica dentro do campo (placeholder), nunca como texto preenchido
  exemplo: string;
}

export const LIMITE_DA_SECAO = 5000;

export const SECOES_DA_BASE: DescricaoDaSecao[] = [
  {
    id: 'servicos',
    titulo: 'Serviços e preços',
    exemplo: 'Limpeza de pele: R$ 150\nDepilação a laser: a partir de R$ 90 por sessão\nSe preferir não divulgar preço no WhatsApp, diga qual é a política.',
  },
  {
    id: 'perguntas',
    titulo: 'Perguntas frequentes',
    exemplo: 'A avaliação é gratuita? Sim.\nQuanto dura uma sessão? Cerca de 40 minutos.',
  },
  { id: 'endereco', titulo: 'Endereço e como chegar', exemplo: 'Rua das Flores, 100, sala 2. Estacionamento conveniado na esquina.' },
  { id: 'pagamento', titulo: 'Formas de pagamento', exemplo: 'Pix, cartão em até 6 vezes e dinheiro.' },
  { id: 'outras', titulo: 'Outras informações', exemplo: 'Horário de atendimento, políticas de remarcação, o que levar na primeira visita.' },
];

export type TextosDaBase = Record<SecaoDaBase, string>;

// Os títulos que valem como a seção (os do modelo do segmento e os curtos incluídos), sem acento e em minúsculas
const APELIDOS: Record<string, SecaoDaBase> = {
  'servicos e precos (a partir de)': 'servicos',
  'endereco e horario': 'endereco',
  servicos: 'servicos',
  perguntas: 'perguntas',
  endereco: 'endereco',
  pagamento: 'pagamento',
};

function semAcento(texto: string): string {
  return texto.normalize('NFD').replace(/\p{M}+/gu, '').replace(/\s+/g, ' ').toLowerCase();
}

// Mesma regra de SecoesDaBase.tituloDe: a linha inteira, sem as marcas (de 1 a 4 "#", "**", ":"), sem acento e sem diferença de caixa, é o título.
// Uma frase que só começa com a palavra não é título.
export function secaoDoTitulo(linha: string): SecaoDaBase | null {
  const limpa = linha.trim();
  if (/^\*\s/.test(limpa)) return null; // "* item" é lista, não título
  const nome = semAcento(limpa.replace(/^#{1,4}(?!#)/, '').replace(/^[\s*:]+|[\s*:]+$/g, ''));
  if (!nome) return null;
  return SECOES_DA_BASE.find((s) => semAcento(s.titulo) === nome)?.id ?? APELIDOS[nome] ?? null;
}

export function vazia(): TextosDaBase {
  return { servicos: '', perguntas: '', endereco: '', pagamento: '', outras: '' };
}

// O que vem antes do primeiro título conhecido, ou sob um título desconhecido, fica na seção em que está (no começo, "Outras informações")
export function lerBase(base: string | null | undefined): TextosDaBase {
  const partes: Record<SecaoDaBase, string[]> = { servicos: [], perguntas: [], endereco: [], pagamento: [], outras: [] };
  let atual: SecaoDaBase = 'outras';
  for (const linha of (base ?? '').replace(/\r\n/g, '\n').split('\n')) {
    const titulo = secaoDoTitulo(linha);
    if (titulo) atual = titulo;
    else partes[atual].push(linha);
  }
  const saida = vazia();
  for (const s of SECOES_DA_BASE) saida[s.id] = partes[s.id].join('\n').trim();
  return saida;
}

export function comporBase(textos: TextosDaBase): string {
  return SECOES_DA_BASE.filter((s) => textos[s.id].trim() !== '')
    .map((s) => `## ${s.titulo}\n${textos[s.id].trim()}`)
    .join('\n\n');
}

// "Escrita de verdade": nada de vazio nem de [A ESCREVER] do modelo
export function preenchida(texto: string): boolean {
  return texto.trim() !== '' && !/\[[^\[\]]{1,80}\]/.test(texto);
}
