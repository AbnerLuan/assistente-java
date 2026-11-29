// Spec Q2 (C12): o horário de atendimento da ativação escolhido por dias e faixas. O servidor guarda um texto livre (campo `horario_de_atendimento`, até 300 caracteres) e o contrato
// não muda: a tela monta esse texto ("Segunda a sexta, das 9h às 18h; sábado, das 9h às 13h") e, ao reabrir um rascunho, lê de volta o que ela mesma escreveu.

export const NOMES_DOS_DIAS = ['segunda', 'terça', 'quarta', 'quinta', 'sexta', 'sábado', 'domingo'] as const;
export const ABREVIACOES_DOS_DIAS = ['Seg', 'Ter', 'Qua', 'Qui', 'Sex', 'Sáb', 'Dom'] as const;
export const MAXIMO_DE_FAIXAS = 4;

export interface FaixaDeHorario {
  /** Marcação dos sete dias, de segunda a domingo */
  dias: boolean[];
  /** "HH:MM" */
  de: string;
  ate: string;
}

export function faixaVazia(): FaixaDeHorario {
  return { dias: Array.from({ length: 7 }, () => false), de: '09:00', ate: '18:00' };
}

export function comDias(indices: number[], de = '09:00', ate = '18:00'): FaixaDeHorario {
  const f = faixaVazia();
  for (const i of indices) f.dias[i] = true;
  return { ...f, de, ate };
}

const minutos = (hora: string): number | null => {
  const m = /^(\d{1,2}):(\d{2})$/.exec(hora);
  if (!m) return null;
  const h = Number(m[1]);
  const mi = Number(m[2]);
  return h > 23 || mi > 59 ? null : h * 60 + mi;
};

/** O que há de errado na faixa, ou null se ela está completa */
export function erroDaFaixa(f: FaixaDeHorario): string | null {
  if (!f.dias.some(Boolean)) return 'Marque os dias.';
  const de = minutos(f.de);
  const ate = minutos(f.ate);
  if (de === null || ate === null) return 'Escolha a hora de abrir e a de fechar.';
  if (ate <= de) return 'A hora de fechar precisa ser depois da de abrir.';
  return null;
}

const hora = (valor: string): string => {
  const [h, m] = valor.split(':');
  return `${Number(h)}h${m === '00' ? '' : m}`;
};

function frasesDosDias(dias: boolean[]): string[] {
  const grupos: [number, number][] = [];
  for (let i = 0; i < 7; i++) {
    if (!dias[i]) continue;
    const ultimo = grupos[grupos.length - 1];
    if (ultimo && ultimo[1] === i - 1) ultimo[1] = i;
    else grupos.push([i, i]);
  }
  return grupos.map(([a, b]) => (a === b ? NOMES_DOS_DIAS[a] : b === a + 1 ? `${NOMES_DOS_DIAS[a]} e ${NOMES_DOS_DIAS[b]}` : `${NOMES_DOS_DIAS[a]} a ${NOMES_DOS_DIAS[b]}`));
}

/** O texto gravado; vazio se alguma faixa está incompleta ou se não há faixa */
export function montarHorario(faixas: FaixaDeHorario[]): string {
  if (faixas.length === 0 || faixas.some((f) => erroDaFaixa(f) !== null)) return '';
  const partes = faixas.map((f) => `${frasesDosDias(f.dias).join(', ')}, das ${hora(f.de)} às ${hora(f.ate)}`);
  const texto = partes.join('; ');
  return texto.charAt(0).toUpperCase() + texto.slice(1);
}

const NOME_PARA_INDICE = new Map<string, number>(NOMES_DOS_DIAS.map((n, i) => [n, i]));

const paraHora = (h: string, m: string | undefined): string => `${h.padStart(2, '0')}:${m ?? '00'}`;

/** Lê de volta um texto montado por `montarHorario`; null se foi escrito de outro jeito (a tela cai no texto livre) */
export function lerHorario(texto: string): FaixaDeHorario[] | null {
  const faixas: FaixaDeHorario[] = [];
  for (const parte of texto.trim().split(';')) {
    const m = /^\s*(.+?), das (\d{1,2})h(\d{2})? às (\d{1,2})h(\d{2})?\s*$/i.exec(parte);
    if (!m) return null;
    const indices: number[] = [];
    for (const grupo of m[1].toLowerCase().split(', ')) {
      const par = /^(\S+) (a|e) (\S+)$/.exec(grupo);
      if (par) {
        const a = NOME_PARA_INDICE.get(par[1]);
        const b = NOME_PARA_INDICE.get(par[3]);
        if (a === undefined || b === undefined || b < a) return null;
        if (par[2] === 'e') indices.push(a, b);
        else for (let i = a; i <= b; i++) indices.push(i);
      } else {
        const unico = NOME_PARA_INDICE.get(grupo);
        if (unico === undefined) return null;
        indices.push(unico);
      }
    }
    const faixa = comDias(indices, paraHora(m[2], m[3]), paraHora(m[4], m[5]));
    if (erroDaFaixa(faixa) !== null) return null;
    faixas.push(faixa);
  }
  return faixas.length > 0 && faixas.length <= MAXIMO_DE_FAIXAS ? faixas : null;
}
