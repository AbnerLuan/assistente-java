import { inject } from '@angular/core';
import { CanActivateFn, RedirectCommand, Router } from '@angular/router';
import { AuthService } from './auth.service';

// Spec X, lote 2 (X9, DXL2.8): quem já tem sessão e abre /cadastro vai para o próprio painel (o mesmo destino do login com sessão: a raiz, que cada perfil resolve), em vez de ver o formulário de criar conta.
export const soSemSessaoGuard: CanActivateFn = () => {
  if (!inject(AuthService).autenticado()) return true;
  return new RedirectCommand(inject(Router).parseUrl('/'), { replaceUrl: true });
};
