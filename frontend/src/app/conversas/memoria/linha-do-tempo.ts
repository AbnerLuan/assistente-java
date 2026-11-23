import { Mensagem, PapelMensagem, TipoMensagem } from '../../core/api';

export const HISTORICO_IMPORTADO = 'Histórico importado';

// Os três lados de uma conversa: o contato (cliente), a IA e o atendente (só no atendimento).
export type LadoDaMensagem = 'contato' | 'ia' | 'atendente';

export function ladoDe(papel: PapelMensagem | string): LadoDaMensagem {
  if (papel === 'user') return 'contato';
  return papel === 'atendente' ? 'atendente' : 'ia';
}

// Uma mensagem como a aba Mensagens desenha: bolha de um lado, com o que vem antes dela
// (separador de dia, autor) e a hora só na última de uma sequência do mesmo autor.
export interface ItemDaConversa {
  mensagem: Mensagem;
  doUsuario: boolean;
  lado: LadoDaMensagem;
  tipo: TipoMensagem;
  texto: string;
  separador: string | null;
  autor: string | null;
  hora: string | null;
  /** criado_em, só se for uma data ISO válida; senão a mensagem conta como sem horário. */
  criadoEm: string | null;
  inicioDeSequencia: boolean;
}

const ISO = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?(?:Z|[+-]\d{2}:?\d{2})?$/;

/** A API grava hora local ("2026-09-30T10:00:00"); fuso, se vier, não é convertido. Qualquer
 * coisa fora de uma data ISO válida é desconhecida, como a mensagem sem horário. */
export function dataValida(criadoEm: string | null | undefined): string | null {
  const partes = criadoEm ? ISO.exec(criadoEm) : null;
  if (!partes) return null;
  const [a, m, d, h, min, s] = partes.slice(1).map((p) => Number(p ?? 0));
  // Em UTC só para conferir os campos: no fuso local, a hora pulada do horário de verão falharia.
  const data = new Date(Date.UTC(a, m - 1, d, h, min, s));
  const confere =
    data.getUTCFullYear() === a &&
    data.getUTCMonth() === m - 1 &&
    data.getUTCDate() === d &&
    data.getUTCHours() === h &&
    data.getUTCMinutes() === min &&
    data.getUTCSeconds() === s;
  return confere ? criadoEm! : null;
}

function dia(criadoEm: string | null): string | null {
  return criadoEm ? criadoEm.slice(0, 10) : null;
}

function diaLocal(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
}

export function rotuloDoDia(chave: string | null, agora = new Date()): string {
  if (chave === null || !/^\d{4}-\d{2}-\d{2}$/.test(chave)) return HISTORICO_IMPORTADO;
  if (chave === diaLocal(agora)) return 'Hoje';
  const ontem = new Date(agora.getFullYear(), agora.getMonth(), agora.getDate() - 1);
  if (chave === diaLocal(ontem)) return 'Ontem';
  const [a, m, d] = chave.split('-');
  return `${d}/${m}/${a}`;
}

/** Ordem cronológica (id crescente), qualquer que seja a ordem em que as páginas chegaram. */
export function montarLinhaDoTempo(mensagens: Mensagem[], agora = new Date()): ItemDaConversa[] {
  const ordenadas = [...mensagens].sort((a, b) => a.id - b.id);
  const datas = new Map(ordenadas.map((m) => [m.id, dataValida(m.criado_em)]));
  const diaDe = (m: Mensagem) => dia(datas.get(m.id) ?? null);
  // O jid é quem fala de fato: dois participantes com o mesmo nome são autores diferentes.
  // Sem número resolvido (@lid sem participantAlt) o backend manda autor_jid "": aí vale o nome.
  const autor = (m: Mensagem) => (m.autor_jid ? `jid:${m.autor_jid}` : `nome:${m.autor ?? ''}`);
  const chave = (m: Mensagem) => [ladoDe(m.papel), autor(m), diaDe(m) ?? 'sem'].join('|');
  return ordenadas.map((m, i) => {
    const anterior = ordenadas[i - 1];
    const proxima = ordenadas[i + 1];
    const doUsuario = m.papel === 'user';
    const criadoEm = datas.get(m.id) ?? null;
    const inicio = !anterior || chave(anterior) !== chave(m);
    const fim = !proxima || chave(proxima) !== chave(m);
    const novoDia = !anterior || diaDe(anterior) !== diaDe(m);
    // A hora local vem gravada sem fuso: cortar a string evita que o navegador a converta.
    const hora = fim && criadoEm ? criadoEm.slice(11, 16) : null;
    return {
      mensagem: m,
      doUsuario,
      lado: ladoDe(m.papel),
      tipo: m.tipo ?? 'texto',
      texto: m.texto ?? m.conteudo ?? '',
      separador: novoDia ? rotuloDoDia(diaDe(m), agora) : null,
      autor: doUsuario && inicio ? (m.autor ?? null) : null,
      hora: hora || null,
      criadoEm,
      inicioDeSequencia: inicio,
    };
  });
}
