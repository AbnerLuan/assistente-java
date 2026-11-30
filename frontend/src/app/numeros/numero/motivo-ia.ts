import { MotivoIa, ResumoDoNumero } from '../../core/api';

// Spec 38, D5: a frase de "A IA está respondendo neste número?". A decisão é do servidor
// (atendimento/RespostaDaIa, a regra única); aqui só o texto.
export function carenciaLegivel(segundos: number): string {
  if (segundos >= 60 && segundos % 60 === 0) return `${segundos / 60} min`;
  return `${segundos} s`;
}

// A frase do motivo é uma só: a do servidor (regra única, U5 lote 2). O texto abaixo só vale para um servidor que ainda não a manda.
export function textoDoMotivo(motivo: MotivoIa, carenciaS?: number | null, frase?: string | null): string {
  if (frase) return frase;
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
      return 'Não: modo acompanhado, a IA só sugere';
    case 'sem_servicos':
      return 'Não: faltam os Serviços e preços';
    case 'sem_provedor':
      return 'Não: a IA não está configurada no servidor';
    case 'limite_hora':
      return 'Não: o limite de respostas por hora foi atingido';
    case 'limite':
      return 'Não: o limite de uso da IA foi atingido';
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

export function respondeDeVerdade(motivo: MotivoIa): boolean {
  return ['ia_primeiro', 'humano_primeiro', 'fora_do_horario', 'fora_do_horario_sem_horario'].includes(motivo);
}

export const ROTULO_HORARIO: Record<ResumoDoNumero['horario'], string> = {
  dentro: 'Aberto',
  fora: 'Fechado',
  sem_horario: 'Sem horário',
};
