import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from '../shared/erro';

// O que o servidor devolve em código vira frase para a equipe.
export const FRASES: Record<string, string> = {
  administrador: 'Só o administrador, ou quem ele autorizar, grava e publica. Você pode ver tudo, mas não alterar.',
  master: 'Só a equipe acessa as configurações da IA.',
  motivo_obrigatorio: 'Informe o motivo (3 a 500 caracteres).',
  motivo_invalido: 'O motivo precisa ter de 3 a 500 caracteres.',
  texto_obrigatorio: 'Escreva o texto antes de continuar.',
  versao_mudou: 'Outra versão foi publicada depois que você abriu esta tela. Recarregue a página e confira antes de publicar.',
  texto_pendente: 'Há trechos entre colchetes ainda por escrever. Confirme a publicação para seguir assim mesmo.',
  nome_obrigatorio: 'Dê um nome ao modelo.',
  regras_obrigatorio: 'Escreva as regras do segmento.',
  mensagem_transferencia_obrigatorio: 'Escreva a mensagem de transferência.',
  tentativas_invalidas: 'As retomadas estão fora da regra (até 3, dias crescentes de 1 a 30, texto de até 500 caracteres).',
  link_na_retomada: 'A retomada não pode ter link.',
  base_secoes_invalido: 'Confira as seções da base: título, chave sem repetir e até 12 seções.',
  ajuste_invalido: 'Um dos ajustes está fora do limite permitido.',
  segmento_invalido: 'A chave do segmento usa só letras minúsculas, números e _ (até 40).',
};

export function erroDaIa(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const detalhe = (e.error as { detail?: unknown } | null)?.detail;
    if (typeof detalhe === 'string' && FRASES[detalhe]) return FRASES[detalhe];
  }
  return mensagemErro(e, 'Não foi possível concluir. Tente de novo.');
}
