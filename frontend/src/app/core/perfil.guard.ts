import { computed, inject } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { CanActivateFn, RedirectCommand, Router } from '@angular/router';
import { Observable, filter, map, take } from 'rxjs';
import { PerfilInstalacao } from './api';
import { AuthService } from './auth.service';
import { telaInicialDe } from './permissao.guard';
import { EuService } from './eu.service';
import { StatusService, perfilDoStatus } from './status.service';

// Spec 10. O perfil assim que o /api/status responder, em vez de decidir pelo PESSOAL enquanto
// carrega. Com o status em erro vem null (vale o comportamento do PESSOAL nas rotas).
function perfilQuandoSouber(): Observable<PerfilInstalacao | null> {
  const statusService = inject(StatusService);
  const respondeu = computed(() => statusService.status() !== null || statusService.erro());
  return toObservable(respondeu).pipe(
    filter(Boolean),
    take(1),
    map(() => perfilDoStatus(statusService.status())),
  );
}

// Só na primeira navegação (deep link, favorito, URL digitada) a URL barrada está no histórico e
// é substituída; numa navegação interna ela nunca foi gravada, e substituir apagaria a tela anterior.
function substituirNoHistorico(router: Router): boolean {
  return !router.navigated;
}

// Rotas que só existem no PESSOAL (o soPessoalGuard está nelas em app.routes.ts).
export const ROTAS_SO_PESSOAL = ['agentes', 'servicos', 'custos'];

// Sem sessão os dois deixam passar: o authGuard da rota pai já leva ao login (e sem sessão o
// status nunca responderia).

// Agentes, Serviços e Custos não têm efeito no ATENDIMENTO: deep link e favorito caem no atendimento.
export const soPessoalGuard: CanActivateFn = () => {
  if (!inject(AuthService).autenticado()) return true;
  const router = inject(Router);
  return perfilQuandoSouber().pipe(
    map((perfil) =>
      perfil === 'ATENDIMENTO'
        ? new RedirectCommand(router.parseUrl('/atendimento'), { replaceUrl: substituirNoHistorico(router) })
        : true,
    ),
  );
};

// Spec 38: a página de um número (e as abas dela) só existe no ATENDIMENTO; no PESSOAL, Números é só a lista.
export const soAtendimentoGuard: CanActivateFn = () => {
  if (!inject(AuthService).autenticado()) return true;
  const router = inject(Router);
  return perfilQuandoSouber().pipe(
    map((perfil) =>
      perfil === 'ATENDIMENTO'
        ? true
        : new RedirectCommand(router.parseUrl('/numeros'), { replaceUrl: substituirNoHistorico(router) }),
    ),
  );
};

// Rota inicial e URL inexistente: a tela principal de cada perfil. No ATENDIMENTO, a Visão geral
// para quem pode vê-la (spec 14); sem a permissão, a lista do atendimento, como antes.
export const telaInicialGuard: CanActivateFn = () => {
  if (!inject(AuthService).autenticado()) return true;
  const router = inject(Router);
  const euService = inject(EuService);
  return perfilQuandoSouber().pipe(
    map((perfil) => {
      // Spec 40, D4: no PESSOAL, Conversas; sem a função, a primeira que a pessoa puder ver (Agentes, Custos...)
      const inicial =
        perfil !== 'ATENDIMENTO'
          ? telaInicialDe(euService.eu(), perfil, (f) => euService.pode(f))
          : euService.pode('atendimento_indicadores')
            ? '/atendimento/indicadores'
            : '/atendimento';
      return new RedirectCommand(router.parseUrl(inicial), { replaceUrl: true });
    }),
  );
};
