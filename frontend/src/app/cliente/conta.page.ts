import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { LIMITES_SENHA } from '../core/api';
import { AuthService } from '../core/auth.service';
import { EuService } from '../core/eu.service';
import { mensagemErro } from '../shared/erro';
import { IdentidadeDoClienteCard } from './identidade-do-cliente';
import { PainelDoClienteService } from './painel-do-cliente.service';

// Minha conta (spec P, D4): quem sou, a troca da própria senha e o contato do suporte. Com a senha provisória (trocar_senha) é a única tela que abre,
// dentro do painel do cliente; depois da troca, cai no Início.
@Component({
  selector: 'app-conta-do-cliente',
  imports: [IdentidadeDoClienteCard],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Minha conta</h1>
    <section class="otz-card" aria-labelledby="conta-quem" data-quem>
      <h2 class="otz-secao__titulo" id="conta-quem">{{ euService.eu()?.nome }}</h2>
      @if (euService.eu()?.login; as login) {
        <p class="otz-kpi__referencia">Entra com: {{ login }}</p>
      }
    </section>

    @if (!painel.painel()?.ver_como) {
      <section class="otz-card" aria-labelledby="conta-senha">
        <h2 class="otz-secao__titulo" id="conta-senha">Trocar a senha</h2>
        @if (euService.trocarSenha()) {
          <div class="otz-mensagem otz-mensagem--info" role="status" data-aviso="provisoria">
            <i class="pi pi-info-circle" aria-hidden="true"></i>
            <span>Você entrou com uma senha provisória. Crie a sua para continuar.</span>
          </div>
        }
        <form class="otz-grade" novalidate (submit)="$event.preventDefault(); trocar()" data-senha>
          @if (erro()) {
            <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="senha">
              <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
            </div>
          }
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="conta-atual">Senha atual</label>
            <input
              class="otz-campo__controle"
              id="conta-atual"
              type="password"
              autocomplete="current-password"
              [value]="atual()"
              (input)="atual.set(valorDe($event))"
            />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="conta-nova">Senha nova</label>
            <input
              class="otz-campo__controle"
              id="conta-nova"
              type="password"
              autocomplete="new-password"
              [maxLength]="limites.maximo"
              [value]="nova()"
              (input)="nova.set(valorDe($event))"
            />
            <p class="otz-kpi__referencia">Pelo menos {{ limites.minimo }} caracteres.</p>
          </div>
          <div class="otz-campo" [class.otz-campo--invalido]="naoConfere()">
            <label class="otz-campo__rotulo" for="conta-confirmacao">Repita a senha nova</label>
            <input
              class="otz-campo__controle"
              id="conta-confirmacao"
              type="password"
              autocomplete="new-password"
              [maxLength]="limites.maximo"
              [value]="confirmacao()"
              (input)="confirmacao.set(valorDe($event))"
            />
            @if (naoConfere()) {
              <p class="otz-campo__erro">
                <i class="pi pi-exclamation-circle" aria-hidden="true"></i
                ><span>As duas senhas novas não são iguais.</span>
              </p>
            }
          </div>
          <button
            type="submit"
            class="otz-botao cliente-alvo"
            [disabled]="!podeEnviar() || enviando()"
            data-trocar
          >
            {{ enviando() ? 'Trocando…' : 'Trocar senha' }}
          </button>
        </form>
      </section>
    }

    <app-identidade-do-cliente />

    <section class="otz-card" aria-labelledby="conta-termo" data-termo>
      <h2 class="otz-secao__titulo" id="conta-termo">Termo de risco da conexão</h2>
      <p>
        O termo aparece aqui assim que a sua conta estiver liberada para conectar o WhatsApp da
        clínica.
      </p>
    </section>

    @if (painel.painel()?.suporte; as s) {
      <section class="otz-card" aria-labelledby="conta-suporte" data-suporte>
        <h2 class="otz-secao__titulo" id="conta-suporte">Precisa de ajuda?</h2>
        <p>Fale com a gente pelo WhatsApp.</p>
        <a class="otz-botao cliente-alvo" [href]="s.link" target="_blank" rel="noopener noreferrer"
          ><i class="pi pi-whatsapp" aria-hidden="true"></i>Fale com a gente</a
        >
      </section>
    }
    <button
      type="button"
      class="otz-botao otz-botao--secundario cliente-alvo"
      data-sair
      (click)="auth.sair()"
    >
      <i class="pi pi-sign-out" aria-hidden="true"></i>Sair
    </button>
  `,
})
export class ContaPage {
  protected readonly auth = inject(AuthService);
  protected readonly euService = inject(EuService);
  protected readonly painel = inject(PainelDoClienteService);
  private readonly router = inject(Router);

  protected readonly limites = LIMITES_SENHA;
  protected readonly atual = signal('');
  protected readonly nova = signal('');
  protected readonly confirmacao = signal('');
  protected readonly enviando = signal(false);
  protected readonly erro = signal<string | null>(null);

  protected readonly naoConfere = computed(
    () => !!this.confirmacao() && this.confirmacao() !== this.nova(),
  );
  protected readonly podeEnviar = computed(
    () =>
      !!this.atual() &&
      this.nova().length >= LIMITES_SENHA.minimo &&
      this.nova() === this.confirmacao(),
  );

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected trocar(): void {
    if (!this.podeEnviar() || this.enviando()) return;
    this.enviando.set(true);
    this.erro.set(null);
    this.auth.trocarSenha(this.atual(), this.nova()).subscribe({
      next: () => {
        this.enviando.set(false);
        this.atual.set('');
        this.nova.set('');
        this.confirmacao.set('');
        // Com a senha nova, o guard espera o /api/eu novo e leva ao Início do cliente
        void this.router.navigateByUrl('/cliente');
      },
      error: (e: unknown) => {
        this.enviando.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível trocar a senha. Tente de novo.'));
      },
    });
  }
}
