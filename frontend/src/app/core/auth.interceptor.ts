import { HttpErrorResponse, HttpEvent, HttpHandlerFn, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, catchError, switchMap, throwError } from 'rxjs';
import { TOKEN_DO_CONTEXTO } from './token-do-contexto';
import { AuthService, MOTIVO_SESSAO, URL_TROCAR_PASSE, voltaInterna } from './auth.service';

export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  // Spec U5 lote 3, U6: a aba recarregada (ou copiada) ainda não sabe se é a dona do acesso (trava); até o veredito ela não faz pedido nenhum com o token. Sem conferência em curso, passa direto
  return auth.aguardarConferencia().pipe(switchMap(() => processar(req, next, auth, router)));
};

function processar(req: HttpRequest<unknown>, next: HttpHandlerFn, auth: AuthService, router: Router): Observable<HttpEvent<unknown>> {
  // A troca do passe (spec 09) é um login: sem Bearer, e o 401 é passe recusado, que a tela
  // /entrar trata sem derrubar uma sessão que já exista neste painel.
  // A troca do código do Google (spec C, C4) também é uma entrada: sem Bearer, e o 401 é da própria tela.
  const ehLogin =
    req.url.endsWith('/api/auth/login') ||
    req.url.endsWith(URL_TROCAR_PASSE) ||
    req.url.endsWith('/api/conta/google/trocar');
  // Spec Suporte, S3 (CAS.14): acesso da equipe encerrado, o painel não pede mais nada ao servidor
  if (auth.acessoEncerrado()) {
    return throwError(
      () => new HttpErrorResponse({ url: req.url, status: 0, statusText: 'Acesso encerrado' }),
    );
  }
  // Spec O, O2: o pedido da aba de um cliente na ficha leva o token do acesso (F4) e nunca derruba a sessão da equipe
  const doContexto = req.context.get(TOKEN_DO_CONTEXTO);
  const token = doContexto ?? auth.token();

  const pedido =
    token && !ehLogin ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;

  return next(pedido).pipe(
    catchError((erro: unknown) => {
      if (doContexto) return throwError(() => erro);
      // 401 no login é senha errada, não sessão expirada: quem trata é a tela de login.
      if (erro instanceof HttpErrorResponse && erro.status === 401 && !ehLogin && auth.emModoAcesso()) {
        // O acesso venceu ou foi encerrado: a faixa diz "Acesso encerrado"; nada de login, e o storage da outra aba não é tocado
        auth.encerrarAcesso();
        return throwError(() => erro);
      }
      if (erro instanceof HttpErrorResponse && erro.status === 401 && !ehLogin) {
        // Spec 40, D1: o login diz que a sessão expirou e volta para a tela de origem
        const volta = voltaInterna(router.url);
        auth.limpar();
        // Vários 401 seguidos: só o primeiro navega (os outros já estão no login)
        if (!/^\/login(?:[/?#]|$)/.test(router.url)) {
          void router.navigate(['/login'], {
            queryParams: token ? { motivo: MOTIVO_SESSAO, ...(volta ? { volta } : {}) } : {},
          });
        }
      }
      return throwError(() => erro);
    }),
  );
}
