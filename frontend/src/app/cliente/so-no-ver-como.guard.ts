import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from '../core/auth.service';

// Spec I3: a tela "IA (avançado)" é da equipe e só existe na aba do "Ver como" (sessão de acesso). O usuário do cliente, e a equipe fora dessa aba, caem no Início
// (o servidor também recusa: as rotas do agente respondem 403 a quem não é da equipe).
export const soNoVerComoGuard: CanActivateFn = () => {
  return inject(AuthService).emModoAcesso() ? true : inject(Router).createUrlTree(['/cliente']);
};
