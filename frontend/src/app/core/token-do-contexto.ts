import { HttpContextToken } from '@angular/common/http';

// Spec O, O2 (D7): a ficha do cliente opera o cliente pela sessão de acesso da F4. O token do acesso nunca vira o token deste painel (AuthService): ele vai só no contexto de cada
// pedido da aba, e o interceptor o usa no lugar do token da equipe. Um 401 desse pedido é do acesso (venceu ou foi encerrado), não da sessão da equipe: ela não cai.
export const TOKEN_DO_CONTEXTO = new HttpContextToken<string | null>(() => null);
