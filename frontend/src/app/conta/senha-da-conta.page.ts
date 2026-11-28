import { ChangeDetectionStrategy, Component, DOCUMENT, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { ContaService } from './conta.service';
import { lerTokenDoLink } from './hash-do-link';

// Spec C, C2 (D6): sem token na barra é o "esqueci a senha" (pede o e-mail; a resposta é sempre a mesma); com o #t= do link é a redefinição. A redefinição não abre sessão: a
// pessoa entra pela tela de login.
@Component({
  selector: 'app-senha-da-conta-page',
  imports: [TelaEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada [titulo]="token ? 'Escolher nova senha' : 'Esqueci a senha'" subtitulo="Conta do Deu Retorno">
      <section class="otz-card">
        @if (pronto()) {
          <div class="otz-estado" role="status" data-pronto>
            <p class="otz-estado__titulo">{{ token ? 'Senha trocada' : 'Verifique seu e-mail' }}</p>
            <p class="otz-estado__texto">
              {{ token ? 'Entre com a senha nova.' : 'Se houver uma conta com esse e-mail, enviamos um link (vale por 1 hora).' }}
            </p>
            <a class="otz-botao" routerLink="/login">Ir para o login</a>
          </div>
        } @else {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()">
            @if (erro(); as mensagem) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><span>{{ mensagem }}</span></div>
            }
            <div class="otz-campo">
              @if (token) {
                <label class="otz-campo__rotulo" for="senha">Senha nova (de 10 a 128 caracteres)</label>
                <input class="otz-campo__controle" id="senha" name="senha" type="password" autocomplete="new-password" [value]="valorDoCampo()" (input)="valorDoCampo.set(valor($event))" />
              } @else {
                <label class="otz-campo__rotulo" for="email">E-mail</label>
                <input class="otz-campo__controle" id="email" name="email" type="email" autocomplete="email" autocapitalize="none" [value]="valorDoCampo()" (input)="valorDoCampo.set(valor($event))" />
              }
            </div>
            <div class="otz-secao__acoes">
              <button class="otz-botao" type="submit" [disabled]="enviando()">{{ token ? 'Trocar a senha' : 'Enviar o link' }}</button>
            </div>
          </form>
        }
      </section>
    </app-tela-entrada>
  `,
})
export class SenhaDaContaPage {
  private readonly conta = inject(ContaService);
  protected readonly token: string | null = lerTokenDoLink(inject(DOCUMENT));
  protected readonly valorDoCampo = signal('');
  protected readonly enviando = signal(false);
  protected readonly pronto = signal(false);
  protected readonly erro = signal<string | null>(null);

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected enviar(): void {
    if (this.enviando() || !this.valorDoCampo().trim()) return;
    this.enviando.set(true);
    this.erro.set(null);
    const pedido = this.token
      ? this.conta.redefinir(this.token, this.valorDoCampo())
      : this.conta.esqueci(this.valorDoCampo().trim());
    pedido.subscribe({
      next: () => {
        this.enviando.set(false);
        this.pronto.set(true);
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        const status = e instanceof HttpErrorResponse ? e.status : 0;
        this.erro.set(
          status === 410
            ? 'Link vencido ou já usado. Peça outro em "Esqueci a senha".'
            : status === 422
              ? 'Confira o dado informado (a senha tem de 10 a 128 caracteres).'
              : status === 429
                ? 'Muitas tentativas. Espere um pouco e tente de novo.'
                : 'Não foi possível concluir. Tente de novo em instantes.',
        );
      },
    });
  }
}
