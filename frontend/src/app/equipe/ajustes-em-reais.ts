import { formatarBrl } from '../shared/moeda';
import { CampoDeAjuste } from './configuracoes-da-ia.service';

// Spec X, lote 4 (X15): os ajustes padrão da IA mostram o limite diário em reais, pela cotação da ficha (a API segue em dólar: `limite_diario_usd`),
// e os limites do campo em frase ("Mínimo: R$ 0,00", "Entre 2 e 120"), nunca "0 a —".
const CAMPO_EM_DOLAR = 'limite_diario_usd';
const CASAS_DO_DOLAR = 4;

export function emDolar(chave: string): boolean {
  return chave === CAMPO_EM_DOLAR;
}

export function rotuloDoAjuste(c: Pick<CampoDeAjuste, 'chave' | 'rotulo'>): string {
  return emDolar(c.chave) ? 'Limite diário de custo (R$)' : c.rotulo;
}

// 1 (dólar) a 5,5 de cotação: "5,50", o que vai no campo
export function textoEmReais(usd: number, cotacao: number): string {
  return (usd * cotacao).toLocaleString('pt-BR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

// O que se digitou em reais ("5,5", "10", "R$ 7,25") vira dólar com 4 casas; null quando não é um número >= 0
export function dolarDoTexto(texto: string, cotacao: number): number | null {
  const limpo = texto.replace(/^\s*R\$\s*/, '').trim();
  if (!/^\d+([.,]\d+)?$/.test(limpo)) return null;
  const reais = Number(limpo.replace(',', '.'));
  if (!Number.isFinite(reais) || !(cotacao > 0)) return null;
  const fator = 10 ** CASAS_DO_DOLAR;
  return Math.round((reais / cotacao) * fator) / fator;
}

function valorLegivel(chave: string, valor: number | string, cotacao: number): string {
  return emDolar(chave) && typeof valor === 'number' ? formatarBrl(valor * cotacao) : String(valor);
}

export function padraoLegivel(c: CampoDeAjuste, cotacao: number): string {
  return valorLegivel(c.chave, c.padrao, cotacao);
}

// "Entre 2 e 120.", "Mínimo: R$ 0,00.", "Máximo: 50."; sem limite nenhum, nada
export function limitesLegiveis(c: CampoDeAjuste, cotacao: number): string {
  const min = c.minimo === null ? null : valorLegivel(c.chave, c.minimo, cotacao);
  const max = c.maximo === null ? null : valorLegivel(c.chave, c.maximo, cotacao);
  if (min !== null && max !== null) return `Entre ${min} e ${max}.`;
  if (min !== null) return `Mínimo: ${min}.`;
  if (max !== null) return `Máximo: ${max}.`;
  return '';
}
