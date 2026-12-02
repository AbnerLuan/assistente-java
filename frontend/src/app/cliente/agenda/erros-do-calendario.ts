import { HttpErrorResponse } from '@angular/common/http';
import { ConflitoDaPrevia, HorarioSugerido } from './agenda.tipos';

export interface ConflitoDoServidor {
  detail: string;
  conflitos: ConflitoDaPrevia[];
  alternativas: HorarioSugerido[];
}

// O 409 "horario_ocupado" (spec AG3, DAG3.4): traz os mesmos conflitos da prévia e as alternativas do motor
export function conflitoDoServidor(erro: unknown): ConflitoDoServidor | null {
  if (!(erro instanceof HttpErrorResponse) || erro.status !== 409) return null;
  const corpo = erro.error as { detail?: unknown; codigo?: unknown; conflitos?: unknown; alternativas?: unknown } | null;
  if (!corpo || corpo.codigo !== 'horario_ocupado') return null;
  return {
    detail: typeof corpo.detail === 'string' ? corpo.detail : 'Esse horário já está ocupado.',
    conflitos: Array.isArray(corpo.conflitos) ? (corpo.conflitos as ConflitoDaPrevia[]) : [],
    alternativas: Array.isArray(corpo.alternativas) ? (corpo.alternativas as HorarioSugerido[]) : [],
  };
}

// 409/422 com `detail` em português (transicao_invalida, no_passado, recurso_invalido) ou o erro de rede
export function textoDoErro(erro: unknown, padrao: string): string {
  if (erro instanceof HttpErrorResponse) {
    const detalhe = (erro.error as { detail?: unknown } | null)?.detail;
    if (typeof detalhe === 'string' && detalhe.trim()) return detalhe;
    // 422 no formato {"detail": [{loc, msg}]}: as mensagens, em ordem
    if (Array.isArray(detalhe)) {
      const msgs = (detalhe as { msg?: unknown }[]).map((i) => (typeof i.msg === 'string' ? i.msg.trim() : '')).filter(Boolean);
      if (msgs.length) return msgs.join(' ');
    }
    if (erro.status === 0) return 'Sem conexão com o servidor.';
  }
  return padrao;
}

export const TEXTO_DO_AVISO: Record<string, string> = {
  fora_do_expediente: 'Fora do horário da agenda.',
  em_bloqueio: 'Horário bloqueado.',
  fora_do_expediente_de_quem_atende: 'Fora do horário de quem atende.',
};
