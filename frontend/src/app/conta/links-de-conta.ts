import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ContaService } from './conta.service';

// Spec C, C2: "Criar conta" e "Esqueci a senha" na tela de login, só com a chave cadastro-aberto ligada (GET /api/conta/config, público). Com a chave desligada, ou se a consulta
// falha, não aparece nada e a tela de login fica como sempre foi.
@Component({
  selector: 'app-links-de-conta',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (aberto()) {
      <p class="otz-campo__apoio" data-links-de-conta>
        <a routerLink="/cadastro" data-criar-conta>Criar conta</a> ·
        <a routerLink="/conta/senha" data-esqueci-senha>Esqueci a senha</a>
      </p>
    }
  `,
})
export class LinksDeConta {
  protected readonly aberto = signal(false);

  constructor() {
    inject(ContaService)
      .config()
      .subscribe({ next: (c) => this.aberto.set(c.cadastro_aberto), error: () => this.aberto.set(false) });
  }
}
