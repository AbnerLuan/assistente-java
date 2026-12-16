import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from './erro';

// Spec AS3 (DAS3.4): a API devolve o código em "detail"; a frase mora aqui, num mapa só, para as telas de cobrança da equipe e do cliente.
export type QuemLe = 'equipe' | 'cliente';

export const FRASE_GENERICA_DA_COBRANCA = 'Não foi possível concluir. Tente de novo em instantes.';

const DA_EQUIPE: Readonly<Record<string, string>> = {
  dados_de_cobranca: 'Faltam dados de cobrança na ficha do cliente: preencha o documento e o e-mail fiscal em Dados cadastrais e tente de novo.',
  telefone_obrigatorio: 'Falta o telefone do responsável na ficha do cliente: preencha em Dados cadastrais (com DDD) e tente de novo.',
  asaas_indisponivel: 'O Asaas não respondeu agora. Tente de novo em instantes.',
  ligacao_em_curso: 'Já há uma ligação com o Asaas em andamento para este cliente. Aguarde um minuto e tente de novo.',
  assinatura_cancelada: 'A assinatura deste cliente está cancelada.',
  nao_e_mensal: 'O link do cartão só vale para assinatura mensal.',
  ja_ligada: 'A cobrança deste cliente já está ligada ao Asaas.',
  assinatura_sem_preco: 'A assinatura está sem preço vigente. Confira o preço do plano.',
  nao_ligado: 'Este cliente não está ligado ao Asaas.',
};

const DO_CLIENTE: Readonly<Record<string, string>> = {
  dados_de_cobranca: 'Faltam dados de cobrança no seu cadastro. Fale com o suporte.',
  telefone_obrigatorio: 'Falta o telefone do responsável no seu cadastro. Fale com o suporte.',
  asaas_indisponivel: 'O serviço de pagamento não respondeu agora. Tente de novo em instantes.',
  ligacao_em_curso: 'Já estamos processando o seu pedido. Aguarde um minuto e tente de novo.',
  assinatura_cancelada: 'Sua assinatura está cancelada. Fale com o suporte.',
  nao_e_mensal: 'O cartão só pode ser cadastrado aqui na assinatura mensal. Fale com o suporte.',
  ja_ligada: 'O cartão já está cadastrado.',
  assinatura_sem_preco: 'Não foi possível concluir. Fale com o suporte.',
  nao_ligado: 'Não foi possível concluir. Fale com o suporte.',
};

const PARECE_CODIGO = /^[a-z][a-z0-9_]*$/;

function codigoDoErro(erro: unknown): string | null {
  if (!(erro instanceof HttpErrorResponse)) return null;
  const corpo: unknown = erro.error;
  const detalhe = corpo && typeof corpo === 'object' ? (corpo as { detail?: unknown }).detail : undefined;
  return typeof detalhe === 'string' ? detalhe.trim() : null;
}

// A frase do erro de uma ação de cobrança. Código mapeado vira a sua frase; qualquer outro código vira a frase genérica (nunca o código na tela).
// Texto livre do servidor (por exemplo "O cliente não tem assinatura") segue como antes para a equipe; o cliente sempre recebe a genérica.
export function mensagemDaCobranca(erro: unknown, quem: QuemLe, padrao: string = FRASE_GENERICA_DA_COBRANCA): string {
  const codigo = codigoDoErro(erro);
  const mapa = quem === 'equipe' ? DA_EQUIPE : DO_CLIENTE;
  if (codigo !== null && Object.prototype.hasOwnProperty.call(mapa, codigo)) return mapa[codigo];
  if (quem === 'cliente') return FRASE_GENERICA_DA_COBRANCA;
  if (codigo !== null && PARECE_CODIGO.test(codigo)) return FRASE_GENERICA_DA_COBRANCA;
  return mensagemErro(erro, padrao);
}
