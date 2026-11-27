import { ChangeDetectionStrategy, Component, DOCUMENT, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { lerTokenDoLink } from './hash-do-link';

// Spec C, C2 (D5): o link do e-mail abre /admin/conta/verificar#t=<token>. Quem abre o link escolhe a senha: a conta nasce com a senha dela, nunca com a de quem só digitou o
// e-mail no cadastro. O token sai da barra de endereço na hora e vai por POST.
@Component({
  selector: 'app-verificar-page',
  imports: [TelaEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-tela-entrada titulo="Confirmar e-mail" subtitulo="Escolha a senha da sua conta.">
      <section class="otz-card">
        @if (vencido()) {
          <div class="otz-estado" role="alert" data-link-vencido>
            <p class="otz-estado__titulo">Link vencido ou já usado</p>
            <p class="otz-estado__texto">Peça um novo link criando a conta de novo.</p>
            <a class="otz-botao" routerLink="/cadastro">Criar conta</a>
          </div>
        } @else {
          <form class="otz-grade" novalidate (submit)="$event.preventDefault(); enviar()">
            @if (erro(); as mensagem) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><span>{{ mensagem }}</span></div>
            }
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="senha">Senha (de 10 a 128 caracteres)</label>
              <input class="otz-campo__controle" id="senha" name="senha" type="password" autocomplete="new-password" [value]="senha()" (input)="senha.set(valor($event))" />
            </div>
            <div class="otz-campo">
              <label class="otz-campo__rotulo" for="confirmar">Repita a senha</label>
              <input class="otz-campo__controle" id="confirmar" name="confirmar" type="password" autocomplete="new-password" [value]="confirmar()" (input)="confirmar.set(valor($event))" />
            </div>
            <div class="otz-secao__acoes">
              <button class="otz-botao" type="submit" [disabled]="enviando()">Confirmar e entrar</button>
            </div>
          </form>
        }
      </section>
    </app-tela-entrada>
  `,
})
export class VerificarPage {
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
    this.auth.verificarEmail(this.token, this.senha()).subscribe({
      next: () => void this.router.navigateByUrl('/conta/aguardando'),
      error: (e: unknown) => {
        this.enviando.set(false);
        if (e instanceof HttpErrorResponse && e.status === 410) this.vencido.set(true);
        else if (e instanceof HttpErrorResponse && e.status === 422) this.erro.set('Essa senha não serve: use de 10 a 128 caracteres, diferente do e-mail.');
        else this.erro.set('Não foi possível confirmar. Tente de novo em instantes.');
      },
    });
  }
}
