import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { LIMITES_SENHA } from '../core/api';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { Apoio } from '../shared/ajuda/apoio';
import { MarcaService } from '../core/marca.service';
import { TelaEntrada } from '../shared/entrada/tela-entrada';
import { Avisos } from '../shared/avisos';
import { mensagemErro } from '../shared/erro';
import { avisarPrimeiroErro } from '../shared/foco-erro';

// Spec 13: o usuário do painel troca a própria senha. Com a senha provisória (trocar_senha), é a
// única tela que abre, e o painel volta para ela até a troca.
@Component({
  selector: 'app-senha-page',
  imports: [RouterLink, Apoio, TelaEntrada],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './senha.page.css',
  template: `
    <app-tela-entrada titulo="Trocar senha" subtitulo="Crie uma senha nova para entrar no painel.">
      <section class="otz-card" aria-labelledby="senha-marca">
        <div class="otz-secao__cabecalho">
          <p class="otz-secao__titulo" id="senha-marca" data-marca>{{ marca.nome() }}</p>
          @if (euService.trocarSenha()) {
            <span class="otz-tag otz-tag--externo otz-tag--pequena senha__tag">
              <i class="pi pi-clock" aria-hidden="true"></i>Senha provisória
            </span>
          } @else if (euService.eu(); as eu) {
            <span class="otz-tag otz-tag--neutra otz-tag--pequena senha__tag">
              <i class="pi pi-user" aria-hidden="true"></i><span>{{ eu.nome }}</span>
            </span>
          }
        </div>
        <!-- Sem FormsModule: o ngModel poria classes ng-* fora do design system -->
        <form
          class="otz-grade"
          novalidate
          [attr.aria-busy]="enviando() ? 'true' : null"
          (submit)="$event.preventDefault(); trocar()"
        >
          @if (euService.trocarSenha()) {
            <div class="otz-mensagem otz-mensagem--info" role="status" data-aviso="provisoria">
              <i class="pi pi-info-circle" aria-hidden="true"></i>
              <span>Você entrou com uma senha provisória. Crie a sua para continuar.</span>
            </div>
          }
          @if (erro()) {
            <div #caixaErro class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="senha" tabindex="-1">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
            </div>
          }
          <div class="otz-campo" [class.otz-campo--invalido]="atualInvalida()">
            <label class="otz-campo__rotulo" for="senha-atual">Senha atual</label>
            <input
              #campoAtual
              class="otz-campo__controle"
              id="senha-atual"
              type="password"
              name="senha-atual"
              autocomplete="current-password"
              [attr.aria-invalid]="atualInvalida() ? true : null"
              [attr.aria-describedby]="atualInvalida() ? 'erro-atual' : null"
              [attr.disabled]="enviando() ? '' : null"
              [value]="atual()"
              (input)="atual.set(valorDe($event))"
              (change)="atual.set(valorDe($event))"
              required
            />
            @if (atualInvalida()) {
              <p class="otz-campo__erro" id="erro-atual">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>Informe a senha atual.</span>
              </p>
            }
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="novaInvalida()">
            <label class="otz-campo__rotulo" for="senha-nova">Senha nova</label>
            <input
              #campoNova
              class="otz-campo__controle"
              id="senha-nova"
              type="password"
              name="senha-nova"
              autocomplete="new-password"
              [attr.maxlength]="limites.maximo"
              [attr.aria-invalid]="novaInvalida() ? true : null"
              [attr.aria-describedby]="novaInvalida() ? 'erro-nova apoio-senha' : 'apoio-senha'"
              [attr.disabled]="enviando() ? '' : null"
              [value]="nova()"
              (input)="nova.set(valorDe($event))"
              (change)="nova.set(valorDe($event))"
              required
            />
            @if (novaInvalida()) {
              <p class="otz-campo__erro" id="erro-nova">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>A senha nova precisa de pelo menos {{ limites.minimo }} caracteres.</span>
              </p>
            }
            <app-apoio id="apoio-senha" chave="senha.regras" />
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="confirmacaoInvalida()">
            <label class="otz-campo__rotulo" for="senha-confirmacao">Repita a senha nova</label>
            <input
              #campoConfirmacao
              class="otz-campo__controle"
              id="senha-confirmacao"
              type="password"
              name="senha-confirmacao"
              autocomplete="new-password"
              [attr.maxlength]="limites.maximo"
              [attr.aria-invalid]="confirmacaoInvalida() ? true : null"
              [attr.aria-describedby]="confirmacaoInvalida() ? 'erro-confirmacao' : null"
              [attr.disabled]="enviando() ? '' : null"
              [value]="confirmacao()"
              (input)="confirmacao.set(valorDe($event))"
              (change)="confirmacao.set(valorDe($event))"
              required
            />
            <!-- Sem role="alert": a confirmação fica diferente já na primeira tecla -->
            @if (confirmacaoInvalida()) {
              <p class="otz-campo__erro" id="erro-confirmacao">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>As duas senhas novas não são iguais.</span>
              </p>
            }
          </div>
          <div class="otz-secao__acoes senha__acoes">
            @if (euService.trocarSenha()) {
              <button class="otz-botao otz-botao--secundario" type="button" (click)="auth.sair()">
                <i class="pi pi-sign-out" aria-hidden="true"></i>Sair
              </button>
            } @else {
              <a class="otz-botao otz-botao--secundario" routerLink="/">Voltar</a>
            }
            <button class="otz-botao" type="submit" [disabled]="enviando()">
              @if (enviando()) {
                <i class="pi pi-spin pi-spinner" aria-hidden="true"></i>Trocando…
              } @else {
                <i class="pi pi-key" aria-hidden="true"></i>Trocar senha
              }
            </button>
          </div>
        </form>
      </section>
    </app-tela-entrada>
  `,
})
export class SenhaPage {
  protected readonly marca = inject(MarcaService);
  protected readonly auth = inject(AuthService);
  protected readonly euService = inject(EuService);
  private readonly router = inject(Router);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);
  private readonly avisos = inject(Avisos);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  protected readonly limites = LIMITES_SENHA;
  protected readonly atual = signal('');
  protected readonly nova = signal('');
  protected readonly confirmacao = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);
  private readonly caixaErro = viewChild<ElementRef<HTMLElement>>('caixaErro');
  private readonly campoAtual = viewChild<ElementRef<HTMLInputElement>>('campoAtual');
  private readonly campoNova = viewChild<ElementRef<HTMLInputElement>>('campoNova');
  private readonly campoConfirmacao = viewChild<ElementRef<HTMLInputElement>>('campoConfirmacao');

  protected readonly naoConfere = computed(
    () => !!this.confirmacao() && this.confirmacao() !== this.nova(),
  );
  // Spec 37, D1: depois de um envio com erro, os campos vazios ou curtos também ficam marcados.
  private readonly tentou = signal(false);
  protected readonly atualInvalida = computed(() => this.tentou() && !this.atual());
  protected readonly novaInvalida = computed(
    () => this.tentou() && this.nova().length < LIMITES_SENHA.minimo,
  );
  protected readonly confirmacaoInvalida = computed(
    () => this.naoConfere() || (this.tentou() && this.confirmacao() !== this.nova()),
  );
  protected readonly podeEnviar = computed(
    () =>
      !this.enviando() &&
      !!this.atual() &&
      this.nova().length >= LIMITES_SENHA.minimo &&
      this.nova() === this.confirmacao(),
  );

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  trocar(): void {
    // O gerenciador de senhas pode preencher sem disparar input nem change: vale o que o campo mostra
    const atual = this.campoAtual()?.nativeElement;
    const nova = this.campoNova()?.nativeElement;
    const confirmacao = this.campoConfirmacao()?.nativeElement;
    if (atual) this.atual.set(atual.value);
    if (nova) this.nova.set(nova.value);
    if (confirmacao) this.confirmacao.set(confirmacao.value);
    if (this.enviando()) return;
    if (!this.podeEnviar()) {
      this.tentou.set(true);
      afterNextRender(
        { write: () => avisarPrimeiroErro(this.avisos, null, this.host.nativeElement) },
        { injector: this.injector },
      );
      return;
    }
    this.enviando.set(true);
    this.erro.set(null);
    this.auth.trocarSenha(this.atual(), this.nova()).subscribe({
      next: () => {
        this.enviando.set(false);
        // O guard espera o /api/eu novo e leva à primeira tela permitida
        void this.router.navigateByUrl('/');
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível trocar a senha. Tente de novo.'));
        // A resposta pode chegar depois de sair da tela (sem view, o afterNextRender lança NG0911)
        if (this.destroyRef.destroyed) return;
        // O botão desabilitado durante o envio perdeu o foco: ele vai para a mensagem
        afterNextRender(
          { write: () => this.caixaErro()?.nativeElement.focus() },
          { injector: this.injector },
        );
      },
    });
  }
}
