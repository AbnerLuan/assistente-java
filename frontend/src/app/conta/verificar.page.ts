import { ChangeDetectionStrategy, Component, DOCUMENT, ElementRef, inject, signal, viewChild } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../core/auth.service';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { TermoVigente } from '../core/api';
import { MedicaoService } from '../core/medicao.service';
import { AvisoDeCookies } from './aviso-de-cookies';
import { ContaService } from './conta.service';
import { lerTokenDoLink } from './hash-do-link';

const DO_CADASTRO = ['termos-de-uso', 'privacidade'];
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

// Spec C, C2 (D5): o link do e-mail abre /admin/conta/verificar#t=<token>. Quem abre o link escolhe a senha: a conta nasce com a senha dela, nunca com a de quem só digitou o
// e-mail no cadastro. O token sai da barra de endereço na hora e vai por POST.
@Component({
  selector: 'app-verificar-page',
  imports: [MolduraDeEntrada, RouterLink, AvisoDeCookies],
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
          <p class="dr-subtitulo">Se você já confirmou o e-mail, é só entrar. Se o link venceu, peça outro.</p>
        </div>
        <a class="dr-botao" routerLink="/login" data-ja-confirmei>Já confirmei: Entrar</a>
        <p class="dr-divisor">ou</p>
        @if (reenviado()) {
          <p class="dr-aviso dr-aviso--info" role="status" data-link-reenviado>
            <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path d="M12 11v6M12 7.5v.5" /></svg>
            <span>Se esse e-mail tem um cadastro esperando confirmação, enviamos um novo link. Olhe também a caixa de spam.</span>
          </p>
        } @else {
          <form class="dr-form" novalidate [attr.aria-busy]="reenviando() ? 'true' : null" (submit)="$event.preventDefault(); reenviar()">
            <div class="dr-campo" [class.dr-campo--invalido]="erroDoEmail()">
              <label class="dr-campo__rotulo" for="email-novo-link">E-mail do cadastro</label>
              <input
                #campoEmail
                class="dr-campo__controle"
                id="email-novo-link"
                name="email"
                type="email"
                inputmode="email"
                maxlength="60"
                autocomplete="email"
                autocapitalize="none"
                spellcheck="false"
                [attr.aria-invalid]="erroDoEmail() ? 'true' : null"
                [attr.aria-describedby]="erroDoEmail() ? 'erro-email-novo-link' : null"
                [value]="email()"
                (input)="email.set(valor($event)); erroDoEmail.set(null)"
              />
              @if (erroDoEmail(); as mensagem) {
                <p class="dr-campo__erro" id="erro-email-novo-link" data-erro-email>
                  <svg class="dr-icone" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" aria-hidden="true"><circle cx="12" cy="12" r="9" /><path d="M12 7.5v5.5M12 16.5v.5" /></svg>
                  <span>{{ mensagem }}</span>
                </p>
              }
            </div>
            @if (erroDoReenvio(); as mensagem) {
              <p class="dr-aviso dr-aviso--erro" role="alert" data-erro-reenvio>{{ mensagem }}</p>
            }
            <button class="dr-botao dr-botao--contorno" type="submit" [disabled]="reenviando()" [attr.aria-busy]="reenviando() ? 'true' : null" data-enviar-outro-link>
              {{ reenviando() ? 'Enviando…' : 'Enviar outro link' }}
            </button>
          </form>
        }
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
                <a [routerLink]="['/termos', t.documento, t.versao]" target="_blank" rel="noopener">{{ t.titulo }}</a>{{ ultimo ? '' : ' e a ' }}
              }
            </span>
          </label>
          <button class="dr-botao" type="submit" [disabled]="enviando()" [attr.aria-busy]="enviando() ? 'true' : null">Confirmar e entrar</button>
        </form>
      }
      <app-aviso-de-cookies />
    </app-moldura-de-entrada>
  `,
})
export class VerificarPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly medicao = inject(MedicaoService);
  private readonly token: string | null = lerTokenDoLink(inject(DOCUMENT));
  protected readonly senha = signal('');
  protected readonly confirmar = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly vencido = signal(this.token === null);
  protected readonly aceitou = signal(false);
  protected readonly termosDoCadastro = signal<TermoVigente[]>([]);
  // Spec Z, E5: "Enviar outro link" no link vencido; a resposta é sempre a mesma (a tela nunca diz se o e-mail tem cadastro)
  protected readonly email = signal('');
  protected readonly erroDoEmail = signal<string | null>(null);
  protected readonly erroDoReenvio = signal<string | null>(null);
  protected readonly reenviando = signal(false);
  protected readonly reenviado = signal(false);
  private readonly campoEmail = viewChild<ElementRef<HTMLInputElement>>('campoEmail');
  private readonly conta = inject(ContaService);

  constructor() {
    // Os termos são públicos; quem abre o link aceita aqui (o aceite é de quem escolhe a senha, com o IP e o momento desta tela)
    if (this.token) {
      this.conta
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

  protected reenviar(): void {
    if (this.reenviando()) return;
    const campo = this.campoEmail()?.nativeElement;
    if (campo) this.email.set(campo.value);
    const email = this.email().trim();
    if (!email || !EMAIL.test(email)) {
      this.erroDoEmail.set(email ? 'Falta o final do e-mail, como em nome@empresa.com.br.' : 'Digite seu e-mail.');
      campo?.focus();
      return;
    }
    this.reenviando.set(true);
    this.erroDoReenvio.set(null);
    this.conta.reenviar(email).subscribe({
      next: () => {
        this.reenviando.set(false);
        this.reenviado.set(true);
      },
      error: (e: unknown) => {
        this.reenviando.set(false);
        const status = e instanceof HttpErrorResponse ? e.status : 0;
        // O servidor recusou o e-mail (422): o erro fica sob o campo, como no cadastro
        if (status === 422) {
          this.erroDoEmail.set('Confira o e-mail: sem acento nem +, até 60 caracteres.');
          this.campoEmail()?.nativeElement.focus();
          return;
        }
        this.erroDoReenvio.set(
          status === 429
            ? 'Muitas tentativas. Espere um pouco e tente de novo.'
            : status === 404
              ? 'O cadastro está fechado no momento.'
              : 'Não deu para enviar agora. Tente de novo em instantes.',
        );
      },
    });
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
      next: () => {
        this.medicao.registrar('email_confirmado');
        void this.router.navigateByUrl('/conta/aguardando');
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        if (e instanceof HttpErrorResponse && e.status === 410) this.vencido.set(true);
        else if (e instanceof HttpErrorResponse && e.status === 422) this.erro.set('Essa senha não serve: use de 10 a 128 caracteres, diferente do e-mail.');
        else this.erro.set('Não foi possível confirmar. Tente de novo em instantes.');
      },
    });
  }
}
