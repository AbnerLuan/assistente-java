import { ChangeDetectionStrategy, Component, DOCUMENT, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { TermoVigente } from '../core/api';
import { ContaService } from './conta.service';
import { lerTokenDoLink } from './hash-do-link';

const DO_CADASTRO = ['termos-de-uso', 'privacidade'];

// Spec C, C2 (D5): o link do e-mail abre /admin/conta/verificar#t=<token>. Quem abre o link escolhe a senha: a conta nasce com a senha dela, nunca com a de quem só digitou o
// e-mail no cadastro. O token sai da barra de endereço na hora e vai por POST.
@Component({
  selector: 'app-verificar-page',
  imports: [MolduraDeEntrada, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .verificar__aceite {
      display: flex;
      align-items: flex-start;
      gap: var(--dr-esp-3);
      font-size: var(--dr-tx-14);
      line-height: var(--dr-lh-20);
      color: var(--dr-petroleo);
    }
    .verificar__aceite input {
      flex: none;
      width: 20px;
      height: 20px;
      margin: 0;
      accent-color: var(--dr-petroleo);
    }
  `,
  template: `
    <app-moldura-de-entrada>
      @if (vencido()) {
        <div class="dr-cabecalho" role="alert" data-link-vencido>
          <h1 class="dr-titulo">Link vencido ou já usado</h1>
          <p class="dr-subtitulo">Peça um novo link criando a conta de novo.</p>
        </div>
        <a class="dr-botao" routerLink="/cadastro">Criar conta</a>
      } @else {
        <div class="dr-cabecalho">
          <h1 class="dr-titulo">Confirmar e-mail</h1>
          <p class="dr-subtitulo">Escolha a senha da sua conta.</p>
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
          <label class="verificar__aceite" data-aceite>
            <input type="checkbox" [checked]="aceitou()" (change)="aceitou.set(marcado($event))" />
            <span>
              Li e aceito os
              @for (t of termosDoCadastro(); track t.documento; let ultimo = $last) {
                <a [href]="'/api/conta/termos/' + t.documento + '/' + t.versao" target="_blank" rel="noopener">{{ t.titulo }}</a>{{ ultimo ? '' : ' e a ' }}
              }
            </span>
          </label>
          <button class="dr-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">Confirmar e entrar</button>
        </form>
      }
    </app-moldura-de-entrada>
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
  protected readonly aceitou = signal(false);
  protected readonly termosDoCadastro = signal<TermoVigente[]>([]);

  constructor() {
    // Os termos são públicos; quem abre o link aceita aqui (o aceite é de quem escolhe a senha, com o IP e o momento desta tela)
    if (this.token) {
      inject(ContaService)
        .termos()
        .subscribe({
          next: (termos) => this.termosDoCadastro.set(termos.filter((t) => DO_CADASTRO.includes(t.documento))),
          error: () => this.erro.set('Não conseguimos carregar os termos. Tente de novo em instantes.'),
        });
    }
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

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
    if (!this.aceitou() || this.termosDoCadastro().length < DO_CADASTRO.length) {
      this.erro.set('Aceite os termos de uso e a política de privacidade para continuar.');
      return;
    }
    this.enviando.set(true);
    this.erro.set(null);
    const aceites = this.termosDoCadastro().map((t) => ({ documento: t.documento, versao: t.versao }));
    this.auth.verificarEmail(this.token, this.senha(), aceites).subscribe({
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
