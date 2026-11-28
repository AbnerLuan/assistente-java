import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

export const authGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  // Acesso da equipe encerrado (S3): a aba fica onde está, com a faixa "Acesso encerrado", em vez de ir ao login
  return auth.autenticado() || auth.acessoEncerrado() ? true : inject(Router).createUrlTree(['/login']);
};
