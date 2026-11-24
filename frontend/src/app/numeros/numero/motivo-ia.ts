import { MotivoIa, Numero, ResumoDoNumero } from '../../core/api';

// Spec 38, D5: a frase de "A IA está respondendo neste número?". A decisão é do servidor
// (modulos/atendimento/modos.py, motivo_da_resposta); aqui só o texto e o cruzamento com a conexão.
export function carenciaLegivel(segundos: number): string {
  if (segundos >= 60 && segundos % 60 === 0) return `${segundos / 60} min`;
  return `${segundos} s`;
}

export function textoDoMotivo(motivo: MotivoIa, carenciaS?: number | null): string {
  switch (motivo) {
    case 'inativo':
      return 'Não: o número está desativado';
    case 'desconectado':
      return 'Não: o número está desconectado';
    case 'comandos':
      return 'Não: é o número de comandos';
    case 'desligado':
      return 'Não: modo Desligado';
    case 'sombra':
      return 'Não: modo sombra, a IA só sugere';
    case 'sem_provedor':
      return 'Não: a IA não está configurada no servidor';
    case 'dentro_do_horario':
      return 'Não agora: dentro do horário comercial';
    case 'ia_primeiro':
      return 'Sim: IA primeiro';
    case 'humano_primeiro':
      return `Sim, se o colaborador não responder em ${typeof carenciaS === 'number' ? carenciaLegivel(carenciaS) : 'a carência'}`;
    case 'fora_do_horario':
      return 'Sim: fora do horário comercial';
    case 'fora_do_horario_sem_horario':
      return 'Sim, a qualquer hora: não há horário cadastrado';
    default:
      return motivo;
  }
}

// O servidor não consulta a Evolution: a conexão vem de /api/numeros e entra logo depois do "inativo".
export function motivoEfetivo(resumo: ResumoDoNumero, numero: Numero | null | undefined): MotivoIa {
  if (resumo.motivo === 'inativo') return resumo.motivo;
  if (numero && (numero.status === 'desconectado' || numero.status === 'conectando')) return 'desconectado';
  return resumo.motivo;
}

export function respondeDeVerdade(motivo: MotivoIa): boolean {
  return ['ia_primeiro', 'humano_primeiro', 'fora_do_horario', 'fora_do_horario_sem_horario'].includes(motivo);
}

export const ROTULO_HORARIO: Record<ResumoDoNumero['horario'], string> = {
  dentro: 'Aberto',
  fora: 'Fechado',
  sem_horario: 'Sem horário',
};
