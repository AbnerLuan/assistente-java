import { ChangeDetectionStrategy, Component, DOCUMENT, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { lerTokenDoLink } from './hash-do-link';

// Spec E: o link do convite da Equipe abre /admin/conta/convite#t=<token>. A pessoa escolhe a própria senha (as mesmas regras de sempre) e já entra no painel, com a função que o
// responsável da clínica escolheu. O token sai da barra de endereço na hora e vai por POST. Link vencido, usado ou cancelado: "Peça um novo convite ao responsável".
@Component({
  selector: 'app-convite-page',
  imports: [MolduraDeEntrada],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-moldura-de-entrada>
      @if (vencido()) {
        <div class="dr-cabecalho" role="alert" data-link-vencido>
          <h1 class="dr-titulo">Link vencido ou já usado</h1>
          <p class="dr-subtitulo">Peça um novo convite ao responsável.</p>
        </div>
      } @else {
        <div class="dr-cabecalho">
          <h1 class="dr-titulo">Escolha a sua senha</h1>
          <p class="dr-subtitulo">Você foi convidado para o painel. Com a senha escolhida, você já entra.</p>
        </div>
        <form class="dr-form" novalidate (submit)="$event.preventDefault(); enviar()">
          @if (erro(); as mensagem) {
            <p class="dr-aviso dr-aviso--erro" role="alert" data-erro>{{ mensagem }}</p>
          }
          <div class="dr-campo">
            <label class="dr-campo__rotulo" for="senha">Senha (de 10 a 128 caracteres)</label>
            <input class="dr-campo__controle" id="senha" name="senha" type="password" autocomplete="new-password" [value]="senha()" (input)="senha.set(valor($event))" />
          </div>
          <div class="dr-campo">
            <label class="dr-campo__rotulo" for="confirmar">Repita a senha</label>
            <input class="dr-campo__controle" id="confirmar" name="confirmar" type="password" autocomplete="new-password" [value]="confirmar()" (input)="confirmar.set(valor($event))" />
          </div>
          <button class="dr-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">Entrar no painel</button>
        </form>
      }
    </app-moldura-de-entrada>
  `,
})
export class ConvitePage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly token: string | null = lerTokenDoLink(inject(DOCUMENT));
  protected readonly senha = signal('');
  protected readonly confirmar = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly vencido = signal(this.token === null);

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected enviar(): void {
    if (this.enviando() || !this.token) return;
    if (this.senha().length < 10 || this.senha().length > 128) {
      this.erro.set('A senha precisa ter de 10 a 128 caracteres.');
      return;
    }
    if (this.senha() !== this.confirmar()) {
      this.erro.set('As senhas não são iguais.');
      return;
    }
    this.enviando.set(true);
    this.erro.set(null);
    this.auth.aceitarConvite(this.token, this.senha()).subscribe({
      next: () => void this.router.navigateByUrl('/'),
      error: (e: unknown) => {
        this.enviando.set(false);
        if (e instanceof HttpErrorResponse && e.status === 410) this.vencido.set(true);
        else if (e instanceof HttpErrorResponse && e.status === 422)
          this.erro.set('Essa senha não serve: use de 10 a 128 caracteres, diferente do seu e-mail.');
        else this.erro.set('Não foi possível entrar. Tente de novo em instantes.');
      },
    });
  }
}
