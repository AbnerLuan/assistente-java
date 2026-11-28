import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { ConfigDaConta } from '../core/api';
import { ContaService } from './conta.service';

// Spec C, C4: "Continuar com o Google" no login e no cadastro, só se GET /api/conta/config disser google: true (chave ligada e credenciais na VPS). É uma navegação de página inteira:
// o servidor começa o fluxo (state, nonce e PKCE no cookie) e leva ao Google. Se a consulta falha, nem o botão nem o divisor aparecem e a tela fica só com o formulário.
// O "G" é a marca oficial do Google (diretrizes do Google Identity), não um desenho nosso.
@Component({
  selector: 'app-botao-do-google',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: contents;
    }
    .google__g {
      flex: none;
      width: 20px;
      height: 20px;
    }
  `,
  template: `
    @if (disponivel()) {
      <a class="dr-botao dr-botao--contorno" href="/api/conta/google/inicio" data-botao-google data-entrar-google>
        <svg class="google__g" viewBox="0 0 48 48" aria-hidden="true" focusable="false">
          <path fill="#EA4335" d="M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z" />
          <path fill="#4285F4" d="M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z" />
          <path fill="#FBBC05" d="M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z" />
          <path fill="#34A853" d="M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z" />
        </svg>
        Continuar com o Google
      </a>
      @if (divisor()) {
        <p class="dr-divisor" data-divisor-google>{{ divisor() }}</p>
      }
    }
  `,
})
export class BotaoDoGoogle implements OnInit {
  // Texto do divisor que separa o Google do formulário ("ou com seu e-mail"); vazio, sem divisor
  readonly divisor = input('');
  // A config que a tela já consultou (null: não há); sem ela, o botão consulta sozinho
  readonly config = input<ConfigDaConta | null | undefined>(undefined);
  private readonly conta = inject(ContaService);
  private readonly consultada = signal<ConfigDaConta | null>(null);
  protected readonly disponivel = computed(() => (this.config() !== undefined ? this.config() : this.consultada())?.google === true);

  ngOnInit(): void {
    if (this.config() !== undefined) return;
    this.conta.config().subscribe({ next: (c) => this.consultada.set(c), error: () => this.consultada.set(null) });
  }
}
