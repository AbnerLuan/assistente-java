import { inject } from '@angular/core';
import { CanDeactivateFn } from '@angular/router';
import { Observable } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { Confirmacao, PerguntaConfirmacao } from './confirmacao';

// Tela com formulário que pode ter edição não salva (o beforeunload fica na própria tela).
export interface ComAlteracoesPendentes {
  alteracoesPendentes(): boolean;
  // Spec 24a: a tela no design system pergunta com o diálogo dela; sem isso, o Confirmacao de hoje.
  perguntarDescarte?(pergunta: PerguntaConfirmacao): Observable<boolean>;
}

export const PERGUNTA_DESCARTE: PerguntaConfirmacao = {
  titulo: 'Descartar alterações?',
  mensagem: 'Há alterações que ainda não foram salvas. Se sair agora, elas se perdem.',
  confirmar: 'Descartar e sair',
  cancelar: 'Continuar editando',
};

// Vale também ao trocar de item na lista: /agentes/1 → /agentes/2 reaproveita o componente,
// e o router roda o canDeactivate quando o parâmetro muda.
export const alteracoesPendentesGuard: CanDeactivateFn<ComAlteracoesPendentes> = (
  tela,
  _rota,
  _estado,
  destino,
) => {
  if (!tela?.alteracoesPendentes()) return true;
  // Sessão encerrada (401 do interceptor, Sair): não há como salvar, então perguntar só prenderia
  // o usuário numa tela que não funciona mais.
  if (!inject(AuthService).autenticado()) return true;
  // Spec 40: "Continuar conectado" vai ao login com a sessão ainda viva e a edição aberta: aí pergunta
  if (destino && /^\/login(?:[/?#]|$)/.test(destino.url) && !destino.url.includes('motivo=renovar')) return true;
  if (tela.perguntarDescarte) return tela.perguntarDescarte(PERGUNTA_DESCARTE);
  return inject(Confirmacao).perguntar(PERGUNTA_DESCARTE);
};
