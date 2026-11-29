import { inject } from '@angular/core';
import { CanActivateFn, CanMatchFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

export const authGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  // Acesso da equipe encerrado (S3): a aba fica onde está, com a faixa "Acesso encerrado", em vez de ir ao login
  return auth.autenticado() || auth.acessoEncerrado() ? true : inject(Router).createUrlTree(['/login']);
};

// Spec Z, E14: o casco da operação só casa com o que é dele. Quem está sem sessão e abre um endereço que não existe cai na rota curinga pública ("Página não
// encontrada"); um endereço privado de verdade (/agentes, /atendimento...) continua casando aqui e vai ao login pelo authGuard, e a raiz também.
// Com sessão, tudo casa aqui: a curinga do casco ("Página não encontrada" dentro do painel) segue valendo.
export const cascoDaOperacaoGuard: CanMatchFn = (route, segmentos) => {
  const auth = inject(AuthService);
  if (auth.autenticado() || auth.acessoEncerrado()) return true;
  const primeiro = segmentos[0]?.path;
  if (!primeiro) return true;
  return (route.children ?? []).some((filha) => filha.path !== '**' && filha.path?.split('/')[0] === primeiro);
};
