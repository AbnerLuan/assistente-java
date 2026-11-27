import { HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { of } from 'rxjs';

// Só para os testes das telas que montam o login: a consulta pública GET /api/conta/config (links "Criar conta" e "Esqueci a senha", spec C, C2) responde "cadastro fechado" sem
// passar pelo HttpTestingController, então os testes do login que conferem "nenhum pedido a mais" seguem valendo.
export const semCadastro: HttpInterceptorFn = (req, next) =>
  req.url === '/api/conta/config'
    ? of(new HttpResponse({ status: 200, body: { cadastro_aberto: false, google: false, email: false } }))
    : next(req);
