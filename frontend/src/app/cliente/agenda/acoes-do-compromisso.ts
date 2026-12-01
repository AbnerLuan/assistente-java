import { AcaoDoCompromisso } from './agenda.tipos';

// Spec AG3, DAG3.10: o texto e o ícone de cada ação que o servidor diz que vale agora (a tela não recalcula a máquina de estados)
export const ROTULO_DA_ACAO: Record<AcaoDoCompromisso, { rotulo: string; icone: string; perigo?: boolean }> = {
  aprovar: { rotulo: 'Aprovar', icone: 'pi-check' },
  confirmar: { rotulo: 'Confirmar presença', icone: 'pi-check-circle' },
  mover: { rotulo: 'Mover', icone: 'pi-arrow-right-arrow-left' },
  cancelar: { rotulo: 'Cancelar', icone: 'pi-times', perigo: true },
  atendido: { rotulo: 'Atendido', icone: 'pi-check' },
  falta: { rotulo: 'Faltou', icone: 'pi-times-circle' },
};

// A ordem em que os botões aparecem, seja qual for a ordem em que o servidor mandou
export const ORDEM_DAS_ACOES: AcaoDoCompromisso[] = ['aprovar', 'confirmar', 'atendido', 'falta', 'mover', 'cancelar'];

export function acoesEmOrdem(acoes: AcaoDoCompromisso[]): AcaoDoCompromisso[] {
  return ORDEM_DAS_ACOES.filter((a) => acoes.includes(a));
}

export interface PedidoDeAcao {
  compromissoId: number;
  acao: AcaoDoCompromisso;
}
