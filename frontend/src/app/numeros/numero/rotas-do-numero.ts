import { Routes } from '@angular/router';
import { ExigenciaDaRota } from '../../core/permissao.guard';
import { alteracoesPendentesGuard } from '../../shared/alteracoes-pendentes.guard';

function exige(exigencia: ExigenciaDaRota): ExigenciaDaRota {
  return exigencia;
}

// Spec O, O3: as abas da página do número, as mesmas em Números (a instalação) e na ficha do cliente (o "ver como" da equipe). Cada uma pede a função da API dela; o servidor
// confere de novo (e o usuário do cliente nunca recebe as técnicas: 403).
export const ABAS_DO_NUMERO: Routes = [
  {
    path: '',
    pathMatch: 'full',
    loadComponent: () => import('./aba-resumo').then((m) => m.AbaResumo),
  },
  {
    path: 'conexao',
    data: exige({ funcoes: ['numeros'] }),
    loadComponent: () => import('./aba-conexao').then((m) => m.AbaConexao),
  },
  {
    path: 'quem-responde',
    data: exige({ funcoes: ['atendimento_config'] }),
    canDeactivate: [alteracoesPendentesGuard],
    loadComponent: () => import('./aba-quem-responde').then((m) => m.AbaQuemResponde),
  },
  {
    path: 'limites',
    data: exige({ funcoes: ['atendimento_config'] }),
    canDeactivate: [alteracoesPendentesGuard],
    loadComponent: () => import('./aba-limites').then((m) => m.AbaLimites),
  },
  {
    path: 'horario',
    data: exige({ funcoes: ['atendimento_config'] }),
    canDeactivate: [alteracoesPendentesGuard],
    loadComponent: () => import('./aba-horario').then((m) => m.AbaHorario),
  },
  {
    path: 'equipe',
    data: exige({ funcoes: ['atendimento_config'] }),
    canDeactivate: [alteracoesPendentesGuard],
    loadComponent: () => import('./aba-equipe').then((m) => m.AbaEquipe),
  },
  {
    path: 'contatos',
    data: exige({ funcoes: ['atendimento_bloqueios', 'atendimento_config'] }),
    loadComponent: () => import('./aba-contatos').then((m) => m.AbaContatos),
  },
  {
    path: 'comandos',
    data: exige({ funcoes: ['atendimento_config'] }),
    canDeactivate: [alteracoesPendentesGuard],
    loadComponent: () => import('./aba-comandos').then((m) => m.AbaComandos),
  },
];
