import { CodigoDaEtapa, EstadoDaEtapa, EtapaDaAtivacao } from '../core/api';

// Spec X, lote 2 (DXL2.1, DXL2.4): o texto das seis etapas da ativação, na língua do cliente. O servidor manda só o código e o estado.
export interface TextoDaEtapa {
  titulo: string;
  tituloFeito: string;
  // O apoio de quem ainda não chegou na etapa (a equipe faz, ou o cliente age na conversa de ativação)
  apoio: string | null;
}

export const TEXTO_DAS_ETAPAS: Record<CodigoDaEtapa, TextoDaEtapa> = {
  cadastro_aprovado: { titulo: 'Cadastro em análise', tituloFeito: 'Cadastro aprovado', apoio: null },
  servicos_conferidos: {
    titulo: 'Serviços, preços e horários conferidos pela equipe',
    tituloFeito: 'Serviços, preços e horários conferidos pela equipe',
    apoio: 'A equipe confere o que você nos mandou no cadastro',
  },
  conversa_de_ativacao: {
    titulo: 'Conversa de ativação',
    tituloFeito: 'Conversa de ativação feita',
    apoio: 'Vamos te chamar no WhatsApp para marcar',
  },
  whatsapp_conectado: {
    titulo: 'WhatsApp conectado',
    tituloFeito: 'WhatsApp conectado',
    apoio: 'Você lê o código na conversa de ativação',
  },
  primeira_semana_acompanhada: {
    titulo: 'Primeira semana em modo acompanhado',
    tituloFeito: 'Primeira semana em modo acompanhado',
    apoio: 'A IA sugere e você aprova',
  },
  ia_respondendo: { titulo: 'IA respondendo', tituloFeito: 'IA respondendo', apoio: 'A IA passa a responder por você' },
};

// "Marcada para 10/12 às 14:30", sempre no horário de Brasília (o da clínica); data ilegível não vira texto
export function marcadaPara(iso: string | null | undefined): string | null {
  if (!iso) return null;
  const data = new Date(iso);
  if (Number.isNaN(data.getTime())) return null;
  const partes = new Intl.DateTimeFormat('pt-BR', {
    timeZone: 'America/Sao_Paulo',
    day: '2-digit',
    month: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(data);
  const p = (tipo: string) => partes.find((x) => x.type === tipo)?.value ?? '';
  return `Marcada para ${p('day')}/${p('month')} às ${p('hour')}:${p('minute')}`;
}

// A linha de apoio de uma etapa que ainda não está feita: a data combinada da conversa, quando houver
export function apoioDaEtapa(e: EtapaDaAtivacao): string | null {
  if (e.estado === 'feito') return null;
  if (e.etapa === 'conversa_de_ativacao') return marcadaPara(e.marcada_para) ?? TEXTO_DAS_ETAPAS.conversa_de_ativacao.apoio;
  return TEXTO_DAS_ETAPAS[e.etapa].apoio;
}

export function tituloDaEtapa(e: EtapaDaAtivacao): string {
  const t = TEXTO_DAS_ETAPAS[e.etapa];
  return e.estado === 'feito' ? t.tituloFeito : t.titulo;
}

export const LEITURA_DO_ESTADO: Record<EstadoDaEtapa, string> = {
  feito: ': feito',
  andamento: ': em andamento',
  falta: ': falta fazer',
};

// A ativação termina quando a IA responde (a última etapa); aí a lista some do Início e do cartão da ficha
export function ativacaoConcluida(etapas: EtapaDaAtivacao[] | null | undefined): boolean {
  return !!etapas && etapas.some((e) => e.etapa === 'ia_respondendo' && e.estado === 'feito');
}
