import {
  ApplicationConfig,
  inject,
  provideAppInitializer,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { provideRouter, withComponentInputBinding, withRouterConfig } from '@angular/router';
import { provideMarkdown } from 'ngx-markdown';
import { provideSpartanHlm } from '@spartan-ng/helm/utils';
import { routes } from './app.routes';
import { authInterceptor } from './core/auth.interceptor';
import { AuthService } from './core/auth.service';
import { EuService } from './core/eu.service';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    // 'always' deixa as abas da memória receberem o :id da rota pai como input.
    provideRouter(
      routes,
      withComponentInputBinding(),
      withRouterConfig({ paramsInheritanceStrategy: 'always' }),
    ),
    provideHttpClient(withInterceptors([authInterceptor])),
    provideMarkdown(),
    // Overlay do CDK sem popover nativo (padrão antigo), que os componentes do spartan esperam.
    provideSpartanHlm(),
    // Spec 13: ao abrir com uma sessão guardada, quem está logado chega antes da primeira tela (as
    // rotas e os menus dependem das permissões). Sem sessão, ou com o /api/eu em erro, segue.
    provideAppInitializer(() => {
      if (!inject(AuthService).autenticado()) return;
      return inject(EuService).carregar();
    }),
  ],
};
