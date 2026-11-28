import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { ContaService } from './conta.service';

// Spec C, C3 (D15): o usuário de um cliente "pendente" não tem nenhuma função liberada e cairia em "Sem acesso". Na rota "sem-acesso", depois do guard de permissão, pergunta a
// situação da conta: pendente vai para "Aguardando ativação" (onde está o formulário e o que falta); qualquer outra resposta, ou erro (no PESSOAL a rota não existe), deixa a tela
// de sempre. O administrador (a equipe) e o PESSOAL (onde só existe o cliente da instalação e a rota não existe) não passam por aqui.
export const pendenteGuard: CanActivateFn = () => {
  const eu = inject(EuService).eu();
  if (!inject(AuthService).autenticado() || eu?.tipo !== 'usuario' || eu.perfil !== 'ATENDIMENTO') return true;
  const router = inject(Router);
  return inject(ContaService)
    .situacao()
    .pipe(
      map((s) => (s.situacao === 'pendente' ? router.createUrlTree(['/conta/aguardando']) : true)),
      catchError(() => of(true)),
    );
};
