import { Component, effect, inject, untracked } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Router, RouterOutlet } from '@angular/router';
import { filter, map } from 'rxjs';
import { AuthService } from './core/auth.service';
import { EuService } from './core/eu.service';
import { ROTA_DA_CONTA_DO_CLIENTE as ROTA_DA_CONTA, ROTA_DO_CLIENTE } from './cliente/modo.guard';
import { PainelDoClienteService } from './cliente/painel-do-cliente.service';
import { AvisosComponent } from './shared/avisos';

// Rotas que valem em qualquer modo (spec P, D10): a entrada, o passe, a troca de senha de antes e a conta (/conta/termos, da C1).
const ROTAS_LIVRES = /^\/(?:cliente|conta|login|entrar|senha|sem-acesso)(?:[/?#]|$)/;

// O layout (sidebar e topo) é o Shell, rota pai das páginas autenticadas; o login fica fora dele. No modo "cliente" (spec P, D3 e D10) o servidor
// manda o painel do cliente: toda rota fora de /cliente/... (menos a entrada e a troca de senha) leva ao Início do cliente, e com a senha provisória
// só abre a troca da senha dentro dele. O modo vem do GET /api/cliente/painel, lido ao abrir o app e depois de cada login.
@Component({
  selector: 'app-root',
  imports: [RouterOutlet, AvisosComponent],
  host: { class: 'block h-full' },
  template: `<router-outlet /><app-avisos />`,
})
export class App {
  private readonly auth = inject(AuthService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly euService = inject(EuService);
  private readonly router = inject(Router);
  private readonly url = toSignal(
    this.router.events.pipe(
      filter((e) => e instanceof NavigationEnd),
      map(() => this.router.url),
    ),
    // Sem valor até a primeira navegação terminar: a URL de antes dela ('/') não é a que a pessoa abriu
    { initialValue: null },
  );

  constructor() {
    // Com sessão, lê o modo (sem sessão, esquece o de antes). Falha ou 404 (PESSOAL) vale "operacao".
    effect(() => {
      const autenticado = this.auth.autenticado();
      untracked(() => (autenticado ? this.painel.carregar().subscribe() : this.painel.limpar()));
    });
    effect(() => {
      const url = this.url();
      if (url === null) return;
      // D18: a equipe que pediu as telas dela no mesmo cliente fica nelas
      if (
        this.painel.modo() !== 'cliente' ||
        !this.auth.autenticado() ||
        this.painel.telasDaEquipe()
      )
        return;
      const alvo = this.euService.trocarSenha()
        ? ROTA_DA_CONTA
        : !ROTAS_LIVRES.test(url)
          ? ROTA_DO_CLIENTE
          : null;
      if (alvo && url !== alvo)
        untracked(() => void this.router.navigateByUrl(alvo, { replaceUrl: true }));
    });
  }
}
