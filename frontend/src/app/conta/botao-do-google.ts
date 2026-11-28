import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { ContaService } from './conta.service';

// Spec C, C4: "Entrar com Google" no login e no cadastro, só se GET /api/conta/config disser google: true (chave ligada e credenciais na VPS). É uma navegação de página inteira: o servidor
// começa o fluxo (state, nonce e PKCE no cookie) e leva ao Google. Se a consulta falha, o botão não aparece e a tela fica como sempre foi.
@Component({
  selector: 'app-botao-do-google',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (disponivel()) {
      <p class="otz-campo__apoio" data-botao-google>
        <a class="otz-botao otz-botao--secundario" href="/api/conta/google/inicio" data-entrar-google>
          <i class="pi pi-google" aria-hidden="true"></i>Entrar com Google
        </a>
      </p>
    }
  `,
})
export class BotaoDoGoogle {
  protected readonly disponivel = signal(false);

  constructor() {
    inject(ContaService)
      .config()
      .subscribe({ next: (c) => this.disponivel.set(c.google === true), error: () => this.disponivel.set(false) });
  }
}
