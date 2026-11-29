import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { ConfigDaConta } from '../core/api';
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
        @if (comCriar()) {
          <a routerLink="/cadastro" data-criar-conta>Criar conta</a> ·
        }
        <a routerLink="/conta/senha" data-esqueci-senha>Esqueci a senha</a>
      </p>
    }
  `,
})
export class LinksDeConta implements OnInit {
  // A config que a tela já consultou (null: não há); sem ela, os links consultam sozinhos
  readonly config = input<ConfigDaConta | null | undefined>(undefined);
  // Spec Z, E13: na moldura da marca o "Criar conta" já está no topo; abaixo do botão fica só o "Esqueci a senha"
  readonly comCriar = input(true);
  private readonly conta = inject(ContaService);
  private readonly consultada = signal<ConfigDaConta | null>(null);
  protected readonly aberto = computed(() => (this.config() !== undefined ? this.config() : this.consultada())?.cadastro_aberto === true);

  ngOnInit(): void {
    if (this.config() !== undefined) return;
    this.conta.config().subscribe({ next: (c) => this.consultada.set(c), error: () => this.consultada.set(null) });
  }
}
