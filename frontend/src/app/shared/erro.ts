import { HttpErrorResponse } from '@angular/common/http';

interface ErroValidacao {
  loc?: unknown;
  msg?: unknown;
}

// Item da lista de validação: string entra como está, objeto vira "campo: msg";
// qualquer outra coisa (null, número) é ignorada.
function itemDeValidacao(item: unknown): string | null {
  if (typeof item === 'string') return item.trim() ? item : null;
  if (!item || typeof item !== 'object') return null;
  const { loc, msg } = item as ErroValidacao;
  const texto = typeof msg === 'string' && msg.trim() ? msg : 'valor inválido';
  // O primeiro item de loc é "body"/"query"/"path", que não diz nada ao usuário.
  const campo = Array.isArray(loc) ? loc.slice(1).join('.') : '';
  return campo ? `${campo}: ${texto}` : texto;
}

// Extrai uma mensagem legível do erro da API: {"detail": string} ou a lista de validação do FastAPI.
export function mensagemErro(erro: unknown, padrao = 'Erro inesperado.'): string {
  if (!(erro instanceof HttpErrorResponse)) {
    return erro instanceof Error && erro.message ? erro.message : padrao;
  }
  if (erro.status === 0) return 'Sem conexão com o servidor.';

  const corpo: unknown = erro.error;
  const detalhe =
    corpo && typeof corpo === 'object' ? (corpo as { detail?: unknown }).detail : undefined;
  if (typeof detalhe === 'string' && detalhe.trim()) return detalhe;
  if (Array.isArray(detalhe)) {
    const mensagens = detalhe.map(itemDeValidacao).filter((m): m is string => m !== null);
    if (mensagens.length) return mensagens.join('; ');
  }
  return `${padrao} (HTTP ${erro.status})`;
}
