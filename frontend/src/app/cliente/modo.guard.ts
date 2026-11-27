import { inject } from '@angular/core';
import { CanActivateChildFn, RedirectCommand, Router } from '@angular/router';
import { Observable, map, of, switchMap } from 'rxjs';
import { FuncaoPainel, NivelPermissao } from '../core/api';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { PainelDoCliente, PainelDoClienteService } from './painel-do-cliente.service';

export const ROTA_DO_CLIENTE = '/cliente';
export const ROTA_DA_CONTA_DO_CLIENTE = '/cliente/conta';

// O que cada tela do cliente pede (o servidor confere de novo na API: aqui é só para não abrir a tela que daria 403).
export interface ExigenciaDoCliente {
  funcao?: FuncaoPainel;
  nivel?: NivelPermissao;
}

function para(router: Router, url: string): RedirectCommand {
  return new RedirectCommand(router.parseUrl(url), { replaceUrl: true });
}

// A primeira tela do menu que o servidor diz que existe: o Início, ou a primeira que sobrar.
export function inicialDoCliente(painel: PainelDoCliente): string {
  const primeiro = painel.menu.find((item) => item !== 'conta') ?? 'conta';
  return primeiro === 'inicio'
    ? ROTA_DO_CLIENTE
    : primeiro === 'conta'
      ? ROTA_DA_CONTA_DO_CLIENTE
      : `${ROTA_DO_CLIENTE}/${primeiro}`;
}

// Spec P, D10: as rotas /cliente/... só abrem no modo "cliente" (ou na equipe que pediu as telas dela, D18 — esta, ao contrário, sai do cliente).
// Em "operacao" voltam para a tela inicial de hoje.
export const soNoModoClienteGuard: CanActivateChildFn = (rota) => {
  const auth = inject(AuthService);
  if (!auth.autenticado()) return true;
  const router = inject(Router);
  const painelService = inject(PainelDoClienteService);
  const euService = inject(EuService);
  const decidir = (painel: PainelDoCliente): true | RedirectCommand => {
    if (painel.modo !== 'cliente') return para(router, '/');
    const caminho =
      '/' +
      rota.pathFromRoot
        .flatMap((r) => r.url.map((s) => s.path))
        .filter(Boolean)
        .join('/');
    // Senha provisória: só a troca da senha abre, dentro do painel do cliente (CAP.10)
    if (euService.trocarSenha())
      return caminho === ROTA_DA_CONTA_DO_CLIENTE ? true : para(router, ROTA_DA_CONTA_DO_CLIENTE);
    const exigencia = [...rota.pathFromRoot]
      .reverse()
      .map((r) => r.routeConfig?.data as ExigenciaDoCliente | undefined)
      .find((d) => d?.funcao);
    if (exigencia?.funcao && !euService.pode(exigencia.funcao, exigencia.nivel ?? 'ver')) {
      const inicial = inicialDoCliente(painel);
      return caminho === inicial ? true : para(router, inicial);
    }
    return true;
  };
  const eu$: Observable<unknown> =
    euService.eu() || euService.falhou() ? of(null) : euService.carregar();
  return eu$.pipe(
    switchMap(() => painelService.carregar()),
    map(decidir),
  );
};
