import { inject } from '@angular/core';
import {
  ActivatedRouteSnapshot,
  CanActivateChildFn,
  RedirectCommand,
  Router,
} from '@angular/router';
import { Observable, map } from 'rxjs';
import { Eu, FuncaoPainel, PerfilInstalacao } from './api';
import { Avisos } from '../shared/avisos';
import { AuthService } from './auth.service';
import { EuService } from './eu.service';

// Spec 13. As rotas do painel dizem no `data` o que pedem:
// - `funcoes`: basta ver uma delas (a tela de Atendimento, por exemplo, é das conversas do atendimento);
// - `editar`: com `funcoes`, pede editar em vez de ver (as telas de criar, como /agentes/novo);
// - `master`: só o administrador (Usuários e Auditoria);
// - `semFuncao`: qualquer sessão (Documentação, Trocar senha, Sem acesso).
// O servidor confere de novo em cada rota da API: aqui é só para não abrir a tela que daria 403.
export interface ExigenciaDaRota {
  funcoes?: FuncaoPainel[];
  editar?: boolean;
  master?: boolean;
}

export const ROTA_SEM_ACESSO = '/sem-acesso';
export const ROTA_TROCAR_SENHA = '/senha';

// A primeira tela de cada perfil que o usuário pode ver, na ordem do menu.
const TELAS: Record<PerfilInstalacao, { rota: string; funcao: FuncaoPainel }[]> = {
  ATENDIMENTO: [
    // Spec 14: a Visão geral é a tela inicial de quem pode vê-la
    { rota: '/atendimento/indicadores', funcao: 'atendimento_indicadores' },
    { rota: '/atendimento', funcao: 'atendimento_conversas' },
    { rota: '/atendimento/aguardando', funcao: 'atendimento_fila' },
    { rota: '/atendimento/sombra', funcao: 'atendimento_sombra' },
    { rota: '/numeros', funcao: 'numeros' },
    { rota: '/logs', funcao: 'logs' },
  ],
  PESSOAL: [
    // Spec 40, D4: o uso diário primeiro; depois Agentes e Custos, e as demais na ordem do menu
    { rota: '/conversas', funcao: 'conversas' },
    { rota: '/agentes', funcao: 'agentes' },
    { rota: '/custos', funcao: 'custos' },
    { rota: '/servicos', funcao: 'servicos' },
    { rota: '/numeros', funcao: 'numeros' },
    { rota: '/logs', funcao: 'logs' },
  ],
};

// A tela inicial do usuário: a primeira permitida, ou "Sem acesso". Para o administrador (e sem o
// /api/eu) é a tela principal do perfil, como antes.
export function telaInicialDe(
  eu: Eu | null,
  perfil: PerfilInstalacao | null,
  pode: (f: FuncaoPainel) => boolean,
): string {
  const telas = TELAS[perfil === 'ATENDIMENTO' ? 'ATENDIMENTO' : 'PESSOAL'];
  if (!eu || eu.tipo === 'master') return telas[0].rota;
  if (eu.trocar_senha) return ROTA_TROCAR_SENHA;
  return telas.find((t) => pode(t.funcao))?.rota ?? ROTA_SEM_ACESSO;
}

function exigenciaDe(rota: ActivatedRouteSnapshot): ExigenciaDaRota {
  // A exigência vale para as filhas: /agentes/novo pede o que /agentes pede.
  const exigencia: ExigenciaDaRota = {};
  for (const r of rota.pathFromRoot) {
    const data = r.routeConfig?.data as ExigenciaDaRota | undefined;
    if (data?.funcoes) exigencia.funcoes = data.funcoes;
    if (data?.editar) exigencia.editar = true;
    if (data?.master) exigencia.master = true;
  }
  return exigencia;
}

function caminhoDe(rota: ActivatedRouteSnapshot): string {
  return (
    '/' +
    rota.pathFromRoot
      .flatMap((r) => r.url.map((s) => s.path))
      .filter(Boolean)
      .join('/')
  );
}

// O nome da tela que a pessoa tentou abrir: o título da rota mais interna que tem um.
function nomeDaTela(rota: ActivatedRouteSnapshot): string {
  for (const r of [...rota.pathFromRoot].reverse()) {
    const titulo = r.routeConfig?.title;
    if (typeof titulo === 'string' && titulo) return titulo;
  }
  return caminhoDe(rota);
}

function decidir(
  rota: ActivatedRouteSnapshot,
  euService: EuService,
  router: Router,
  avisos: Avisos,
): true | RedirectCommand {
  const eu = euService.eu();
  if (!eu && euService.bloqueado()) {
    // Sessão de usuário sem o /api/eu: nenhuma tela abre; Sem acesso mostra o erro e "Tentar de novo"
    return caminhoDe(rota) === ROTA_SEM_ACESSO ? true : redirecionar(router, ROTA_SEM_ACESSO);
  }
  if (!eu || eu.tipo === 'master') {
    // A tela de troca de senha é só de usuário (o dono troca pela API; a tela dele fica para outra spec, spec X)
    return eu && caminhoDe(rota) === ROTA_TROCAR_SENHA ? redirecionar(router, '/') : true;
  }
  const caminho = caminhoDe(rota);
  if (eu.trocar_senha) {
    return caminho === ROTA_TROCAR_SENHA ? true : redirecionar(router, ROTA_TROCAR_SENHA);
  }
  if (caminho === ROTA_SEM_ACESSO) {
    const inicial = telaInicialDe(eu, eu.perfil ?? null, (f) => euService.pode(f));
    return inicial === ROTA_SEM_ACESSO ? true : redirecionar(router, inicial);
  }
  const exigencia = exigenciaDe(rota);
  const permitida =
    !exigencia.master &&
    (!exigencia.funcoes ||
      exigencia.funcoes.some((f) => euService.pode(f, exigencia.editar ? 'editar' : 'ver')));
  if (permitida) return true;
  // Spec 37, D14: a pessoa é levada para outra tela; o aviso diz por quê.
  avisos.erro(new Error(`Você não tem acesso a ${nomeDaTela(rota)}`));
  const inicial = telaInicialDe(eu, eu.perfil ?? null, (f) => euService.pode(f));
  // Já na tela inicial (ou nela sem permissão): "Sem acesso", nunca um laço de redirects
  return redirecionar(router, inicial === caminho ? ROTA_SEM_ACESSO : inicial);
}

function redirecionar(router: Router, url: string): RedirectCommand {
  return new RedirectCommand(router.parseUrl(url), { replaceUrl: true });
}

// No canActivateChild do Shell: vale para todas as telas do painel. Sem sessão deixa passar (o
// authGuard leva ao login); sem o /api/eu, também (o servidor confere).
export const permissaoGuard: CanActivateChildFn = (rota) => {
  if (!inject(AuthService).autenticado()) return true;
  const euService = inject(EuService);
  const router = inject(Router);
  const avisos = inject(Avisos);
  if (!euService.carregando()) return decidir(rota, euService, router, avisos);
  const espera: Observable<true | RedirectCommand> = euService
    .carregar()
    .pipe(map(() => decidir(rota, euService, router, avisos)));
  return espera;
};
