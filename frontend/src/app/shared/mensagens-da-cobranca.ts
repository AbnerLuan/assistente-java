import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from './erro';

// Spec AS3 (DAS3.4): a API devolve o código em "detail"; a frase mora aqui, num mapa só, para as telas de cobrança da equipe e do cliente.
export type QuemLe = 'equipe' | 'cliente';

export const FRASE_GENERICA_DA_COBRANCA = 'Não foi possível concluir. Tente de novo em instantes.';

const DA_EQUIPE = new Map<string, string>(Object.entries({
  dados_de_cobranca: 'Faltam dados de cobrança na ficha do cliente: preencha o documento e o e-mail fiscal em Dados cadastrais e tente de novo.',
  telefone_obrigatorio: 'Falta o telefone do responsável na ficha do cliente: preencha em Dados cadastrais (com DDD) e tente de novo.',
  asaas_indisponivel: 'O Asaas não respondeu agora. Tente de novo em instantes.',
  ligacao_em_curso: 'Já há uma ligação com o Asaas em andamento para este cliente. Aguarde um minuto e tente de novo.',
  assinatura_cancelada: 'A assinatura deste cliente está cancelada.',
  nao_e_mensal: 'O link do cartão só vale para assinatura mensal.',
  ja_ligada: 'A cobrança deste cliente já está ligada ao Asaas.',
  assinatura_sem_preco: 'A assinatura está sem preço vigente. Confira o preço do plano.',
  nao_ligado: 'Este cliente não está ligado ao Asaas.',
  checkout_em_aberto: 'Já existe um link do cartão em aberto para este cliente. Use o mesmo link até vencer, ou espere vencer para gerar outro.',
  plano_sem_parcelado: 'O plano deste cliente não tem o anual em 12x. Escolha outra periodicidade ou ative o parcelamento no plano.',
  parcelado_so_no_cartao: 'O anual em 12x só pode ser ligado no cartão. Escolha a forma Cartão.',
}));

const DO_CLIENTE = new Map<string, string>(Object.entries({
  dados_de_cobranca: 'Faltam dados de cobrança no seu cadastro. Fale com o suporte.',
  telefone_obrigatorio: 'Falta o telefone do responsável no seu cadastro. Fale com o suporte.',
  asaas_indisponivel: 'O serviço de pagamento não respondeu agora. Tente de novo em instantes.',
  ligacao_em_curso: 'Já estamos processando o seu pedido. Aguarde um minuto e tente de novo.',
  assinatura_cancelada: 'Sua assinatura está cancelada. Fale com o suporte.',
  nao_e_mensal: 'O cartão só pode ser cadastrado aqui na assinatura mensal. Fale com o suporte.',
  ja_ligada: 'O cartão já está cadastrado.',
  assinatura_sem_preco: 'Não foi possível concluir. Fale com o suporte.',
  nao_ligado: 'Não foi possível concluir. Fale com o suporte.',
}));

function codigoDoErro(erro: unknown): string | null {
  if (!(erro instanceof HttpErrorResponse)) return null;
  const corpo: unknown = erro.error;
  const detalhe = corpo && typeof corpo === 'object' ? (corpo as { detail?: unknown }).detail : undefined;
  return typeof detalhe === 'string' ? detalhe.trim() : null;
}

// A frase do erro das ações do Asaas (Ligar no Asaas e Gerar link do cartão, na equipe; Cadastrar cartão, no cliente). Só estas telas usam o mapa: as outras ações da equipe seguem
// mostrando o detail como antes. Código mapeado vira a sua frase; qualquer detail de uma palavra só que não esteja no mapa (inclusive maiúsculas, hífen, ponto, "__proto__") vira a frase genérica. Texto livre com espaços aparece como veio para a equipe; o cliente recebe sempre a frase do mapa ou a genérica.
// Sem detail em texto (lista de validação, corpo vazio, falha de rede) a equipe cai no erro comum e o cliente na genérica.
export function mensagemDaCobranca(erro: unknown, quem: QuemLe, padrao: string = FRASE_GENERICA_DA_COBRANCA): string {
  const codigo = codigoDoErro(erro);
  const mapa = quem === 'equipe' ? DA_EQUIPE : DO_CLIENTE;
  const frase = codigo === null ? undefined : mapa.get(codigo);
  if (frase !== undefined) return frase;
  if (quem === 'cliente') return FRASE_GENERICA_DA_COBRANCA;
  // Para a equipe: texto livre do servidor (com espaços, como "O cliente não tem assinatura") aparece como veio; uma palavra só que não está no mapa é código desconhecido
  if (codigo !== null && codigo !== '' && !/\s/.test(codigo)) return FRASE_GENERICA_DA_COBRANCA;
  return mensagemErro(erro, padrao);
}
