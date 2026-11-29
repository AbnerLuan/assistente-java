import { ChangeDetectionStrategy, Component, DOCUMENT, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { ContaService } from './conta.service';
import { lerTokenDoLink } from './hash-do-link';

// Spec C, C2 (D6): sem token na barra é o "esqueci a senha" (pede o e-mail; a resposta é sempre a mesma); com o #t= do link é a redefinição. A redefinição não abre sessão: a
// pessoa entra pela tela de login.
@Component({
  selector: 'app-senha-da-conta-page',
  imports: [MolduraDeEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-moldura-de-entrada>
      @if (pronto()) {
        <div class="dr-cabecalho" role="status" data-pronto>
          <h1 class="dr-titulo">{{ token ? 'Senha trocada' : 'Verifique seu e-mail' }}</h1>
          <p class="dr-subtitulo">
            {{ token ? 'Entre com a senha nova.' : 'Se houver uma conta com esse e-mail, enviamos um link (vale por 1 hora).' }}
          </p>
        </div>
        <a class="dr-botao" routerLink="/login">Ir para o login</a>
      } @else {
        <div class="dr-cabecalho">
          <h1 class="dr-titulo">{{ token ? 'Escolher nova senha' : 'Esqueci a senha' }}</h1>
          <p class="dr-subtitulo">
            {{ token ? 'Escolha a senha nova da sua conta.' : 'Digite o e-mail da sua conta. Enviamos um link para você criar uma senha nova.' }}
          </p>
        </div>
        <form class="dr-form" novalidate (submit)="$event.preventDefault(); enviar()">
          @if (erro(); as mensagem) {
            <p class="dr-aviso dr-aviso--erro" role="alert" data-erro>{{ mensagem }}</p>
          }
          <div class="dr-campo">
            @if (token) {
              <label class="dr-campo__rotulo" for="senha">Senha nova (de 10 a 128 caracteres)</label>
              <input class="dr-campo__controle" id="senha" name="senha" type="password" autocomplete="new-password" [value]="valorDoCampo()" (input)="valorDoCampo.set(valor($event))" />
            } @else {
              <label class="dr-campo__rotulo" for="email">E-mail</label>
              <input class="dr-campo__controle" id="email" name="email" type="email" autocomplete="email" autocapitalize="none" [value]="valorDoCampo()" (input)="valorDoCampo.set(valor($event))" />
            }
          </div>
          <button class="dr-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">{{ token ? 'Trocar a senha' : 'Enviar o link' }}</button>
        </form>
        <p class="dr-nota dr-nota--centro"><a routerLink="/login">Voltar ao login</a></p>
      }
    </app-moldura-de-entrada>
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
