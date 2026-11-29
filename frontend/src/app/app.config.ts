import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import {
  TitleStrategy,
  provideRouter,
  withComponentInputBinding,
  withRouterConfig,
} from '@angular/router';
import { forkJoin } from 'rxjs';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth.interceptor';
import { AuthService } from './core/auth.service';
import { EuService } from './core/eu.service';
import { TituloDaPagina } from './core/titulo-da-pagina';
import { PainelDoClienteService } from './cliente/painel-do-cliente.service';
import { MarcaService } from './core/marca.service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // 'always' deixa as abas da memória receberem o :id da rota pai como input.
    provideRouter(
      routes,
      withComponentInputBinding(),
      withRouterConfig({ paramsInheritanceStrategy: 'always' }),
    ),
    // W1, D12: o título da aba leva a marca no ATENDIMENTO
    { provide: TitleStrategy, useExisting: TituloDaPagina },
    provideHttpClient(withInterceptors([authInterceptor])),
    provideMarkdown(),
    // Overlay do CDK sem popover nativo (padrão antigo), que os componentes do spartan esperam.
    provideSpartanHlm(),
    // Spec 13: ao abrir com uma sessão guardada, quem está logado chega antes da primeira tela (as
    // rotas e os menus dependem das permissões). Sem sessão, ou com o /api/eu em erro, segue.
    // Spec U, U2 (D6): o perfil para a marca (título e nome); não espera a resposta
    provideAppInitializer(() => inject(MarcaService).iniciar()),
    provideAppInitializer(() => {
      if (!inject(AuthService).autenticado()) return;
      // O modo do painel (spec P, D3) chega junto: o cliente não vê, nem por um instante, a tela da operação
      return forkJoin([inject(EuService).carregar(), inject(PainelDoClienteService).carregar()]);
    }),
  ],
};
