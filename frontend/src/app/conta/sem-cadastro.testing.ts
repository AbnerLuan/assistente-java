import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { throwError } from 'rxjs';

// Só para os testes das telas que montam o login: a consulta pública GET /api/conta/config (links "Criar conta" e "Esqueci a senha", spec C, C2; marca Deu Retorno no login, spec Y)
// responde como no PESSOAL, onde a rota não existe (404), sem passar pelo HttpTestingController: os testes do login que conferem "nenhum pedido a mais" seguem valendo e o
// login fica no layout de sempre.
export const semCadastro: HttpInterceptorFn = (req, next) =>
  req.url === '/api/conta/config'
    ? throwError(() => new HttpErrorResponse({ status: 404, statusText: 'Not Found', url: req.url }))
    : next(req);
