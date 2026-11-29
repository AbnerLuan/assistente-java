import { PainelDoCliente } from './painel-do-cliente.service';

// Spec G1: o próximo passo depois de conectar o WhatsApp. "Não configurada" = o passo "revisar as instruções" do Início
// existe e não está feito; sem o painel, ou sem o passo (já concluído), a IA conta como configurada.
export const TEXTO_IA_POR_CONFIGURAR = 'A IA ainda não está respondendo. Falta dizer como ela deve atender.';
export const TEXTO_IA_CONFIGURADA = 'Pronto. A IA volta a responder neste número.';
export const ROTA_CONFIGURAR_A_IA = '/cliente/configurar';
// Spec I, I4: o próximo passo depois de conectar leva direto à etapa "O que a IA sabe"
export const CONSULTA_DA_BASE = { etapa: 'sabe' };
export const URL_DA_BASE = `${ROTA_CONFIGURAR_A_IA}?etapa=sabe`;
export const ROTA_INICIO = '/cliente';

export function iaPorConfigurar(painel: PainelDoCliente | null): boolean {
  return painel?.primeiros_passos?.some((p) => (p.passo === 'instrucoes' || p.passo === 'base') && p.feito === false) ?? false;
}
