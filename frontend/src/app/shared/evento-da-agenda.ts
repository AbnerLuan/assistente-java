// O evento "agenda" da linha do tempo da conversa (AG4, DG4.17): o backend grava só a ação, o horário e os ids; o texto sai daqui.
// Nada do contato aparece (o evento não leva nome nem mensagem).
export interface EventoDaAgendaMinimo {
  tipo: string;
  origem: string;
  dados?: Record<string, unknown>;
}

const VERBO: Record<string, string> = {
  criado: 'Marcado',
  aprovado: 'Aprovado',
  remarcado: 'Remarcado',
  cancelado: 'Cancelado',
  expirado: 'Venceu sem aprovação',
  confirmado: 'Presença confirmada',
};

const QUEM: Record<string, string> = {
  ia: 'pela IA',
  painel: 'pela equipe',
  grupo: 'pelo grupo da equipe',
  sistema: 'pelo sistema',
};

function quando(inicio: unknown): string {
  if (typeof inicio !== 'string') return '';
  const d = new Date(inicio);
  if (Number.isNaN(d.getTime())) return '';
  const dia = d.toLocaleDateString('pt-BR', { day: '2-digit', month: '2-digit' });
  const hora = d.toLocaleTimeString('pt-BR', { hour: '2-digit', minute: '2-digit' });
  return ` · ${dia} às ${hora}`;
}

// Null se o evento não é da agenda.
export function descricaoDoEventoDaAgenda(ev: EventoDaAgendaMinimo): string | null {
  if (ev.tipo !== 'agenda') return null;
  const acao = typeof ev.dados?.['acao'] === 'string' ? ev.dados['acao'] : '';
  const verbo = VERBO[acao] ?? 'Mudança na agenda';
  const quem = acao === 'expirado' ? '' : ` ${QUEM[ev.origem] ?? ''}`.trimEnd();
  return `📅 ${verbo}${quem}${quando(ev.dados?.['inicio'])}`;
}
