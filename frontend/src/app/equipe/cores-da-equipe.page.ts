import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { mensagemErro } from '../shared/erro';
import {
  OPCOES_DE_TEMA,
  TEMA_PADRAO,
  TemaDoPainel,
  TemaService,
  temaValido,
} from '../cliente/tema.service';
import { EquipeService } from './equipe.service';

// O que o servidor respondeu à troca de cores (403 só a equipe, 422 valor fora das três paletas).
export function erroDoTemaDaEquipe(e: unknown): string {
  const status = e instanceof HttpErrorResponse ? e.status : 0;
  if (status === 403) return 'Só a equipe troca as cores do painel.';
  if (status === 422) return 'Escolha uma das três opções de cores.';
  return mensagemErro(e, 'Não foi possível salvar as cores. Tente de novo.');
}

// Spec T2, D5: a paleta do painel da equipe, uma só para a instalação (vale para toda a equipe). Mesmo estilo do seletor do cliente.
@Component({
  selector: 'app-cores-da-equipe-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente/cliente.css', '../cliente/cores-do-painel.css'],
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .cores-equipe__form {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
    }
    .cores-equipe__form > button {
      align-self: flex-start;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Cores do painel</h1>
        <p class="otz-cabecalho-pagina__subtitulo">A escolha vale para toda a equipe.</p>
      </div>
    </header>
    <section class="otz-card" aria-labelledby="cores-equipe-titulo" data-cores-equipe>
      <h2 class="otz-secao__titulo" id="cores-equipe-titulo">Escolha as cores</h2>
      <form
        class="cores-equipe__form"
        novalidate
        (submit)="$event.preventDefault(); salvar()"
        data-form-cores
      >
        @if (erro()) {
          <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="cores">
            <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span>
          </div>
        }
        @if (salvo()) {
          <div class="otz-mensagem otz-mensagem--info" role="status" data-salvo-cores>
            <i class="pi pi-check-circle" aria-hidden="true"></i><span>Cores salvas.</span>
          </div>
        }
        <fieldset class="cliente-cores" data-grupo-cores>
          <legend class="otz-campo__rotulo">Cores do painel da equipe</legend>
          @for (opcao of opcoes; track opcao.id) {
            <label class="cliente-cor" [class.cliente-cor--escolhida]="escolhido() === opcao.id">
              <input
                class="cliente-cor__radio"
                type="radio"
                name="tema-da-equipe"
                [value]="opcao.id"
                [checked]="escolhido() === opcao.id"
                [disabled]="salvando()"
                (change)="escolher(opcao.id)"
                [attr.data-tema-opcao]="opcao.id"
              />
              <span class="cliente-previa" [attr.data-tema-previa]="opcao.id" aria-hidden="true">
                <span class="cliente-previa__texto">Aa</span>
                <span class="cliente-previa__acao"></span>
              </span>
              <span class="cliente-cor__nome">{{ opcao.rotulo }}</span>
              <span class="otz-kpi__referencia">{{ opcao.descricao }}</span>
            </label>
          }
        </fieldset>
        <button
          type="submit"
          class="otz-botao cliente-alvo"
          [disabled]="salvando() || !mudou()"
          data-salvar-cores
        >
          {{ salvando() ? 'Salvando…' : 'Salvar cores' }}
        </button>
      </form>
    </section>
  `,
})
export class CoresDaEquipePage {
  private readonly equipe = inject(EquipeService);
  private readonly temaDoPainel = inject(TemaService);

  protected readonly opcoes = OPCOES_DE_TEMA;
  private readonly gravado = signal<TemaDoPainel>(TEMA_PADRAO);
  private readonly marcado = signal<TemaDoPainel | null>(null);
  protected readonly escolhido = computed(() => this.marcado() ?? this.gravado());
  protected readonly mudou = computed(() => this.escolhido() !== this.gravado());
  protected readonly erro = signal<string | null>(null);
  protected readonly salvo = signal(false);
  protected readonly salvando = signal(false);

  constructor() {
    this.equipe.tema().subscribe({
      next: (r) => this.gravado.set(temaValido(r?.tema) ? r.tema : TEMA_PADRAO),
      error: (e: unknown) => this.erro.set(erroDoTemaDaEquipe(e)),
    });
  }

  protected escolher(tema: TemaDoPainel): void {
    this.marcado.set(tema);
    this.salvo.set(false);
    this.erro.set(null);
  }

  protected salvar(): void {
    if (this.salvando() || !this.mudou()) return;
    const tema = this.escolhido();
    this.salvando.set(true);
    this.erro.set(null);
    this.salvo.set(false);
    this.equipe.gravarTema(tema).subscribe({
      next: (r) => {
        const valido = temaValido(r?.tema) ? r.tema : tema;
        this.salvando.set(false);
        this.salvo.set(true);
        this.gravado.set(valido);
        this.marcado.set(null);
        this.temaDoPainel.aplicarSeAtivo(valido);
      },
      error: (e: unknown) => {
        this.salvando.set(false);
        this.erro.set(erroDoTemaDaEquipe(e));
      },
    });
  }
}
