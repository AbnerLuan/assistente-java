import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { NgIcon, provideIcons } from '@ng-icons/core';
import { lucideCircleHelp } from '@ng-icons/lucide';
import { HlmTooltip } from '@spartan-ng/helm/tooltip';
import { lerPerfilDaAjuda, visivelNoPerfil } from './perfil-da-ajuda';
import { EntradaDica, entradaAjuda, textoDe } from './textos';

let proximoId = 0;

// Depois de soltar o dedo, o clique chega em seguida; passado este prazo, o toque não virou clique.
const PRAZO_DO_CLIQUE_MS = 600;

// Nível 1 da ajuda (spec 11): ícone de ajuda com tooltip. Abre no hover, no foco por Tab e no
// toque (o segundo toque fecha); fecha com Esc e ao tirar o foco.
//
// O tooltip do brain fica num invólucro, não no botão: ele troca e depois remove o
// aria-describedby do gatilho, e o botão precisa apontar sempre para o texto (um span oculto, que o
// leitor de tela lê como descrição, sem repetir o rótulo). O brain ignora toque de propósito; aqui o
// toque e o foco do botão chegam a ele como focus/blur no invólucro.
@Component({
  selector: 'app-ajuda',
  imports: [NgIcon, HlmTooltip],
  providers: [provideIcons({ lucideCircleHelp })],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[attr.data-ajuda]': 'chave()' },
  // Spec 40, D11: só tokens do design system; o alvo de toque tem 24 px no mínimo (WCAG 2.5.8)
  styles: `
    :host {
      display: inline-flex;
      flex-shrink: 0;
      align-items: center;
      vertical-align: middle;
    }
    .otz-ajuda__rotulo {
      margin-right: var(--otz-space-2xs);
    }
    .otz-ajuda__involucro {
      display: inline-flex;
    }
    .otz-ajuda__botao {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: 1.5rem;
      min-height: 1.5rem;
      padding: 0;
      border: 0;
      background: transparent;
      color: var(--otz-color-icon-default);
      cursor: pointer;
    }
    .otz-ajuda__botao:hover {
      color: var(--otz-color-text-link-strong);
    }
  `,
  template: `
    @if (dica(); as d) {
      @if (comRotulo()) {
        <span class="otz-ajuda__rotulo" aria-hidden="true">{{ d.rotulo }}</span>
      }
      <span
        #involucro
        class="otz-ajuda__involucro"
        [hlmTooltip]="texto()"
        (show)="aberta.set(true)"
        (hide)="aoFechar()"
      >
        <button
          type="button"
          class="otz-ajuda__botao"
          [attr.aria-label]="'Ajuda: ' + d.rotulo"
          [attr.aria-describedby]="idTexto"
          (pointerdown)="aoEncostar($event)"
          (pointercancel)="toque = false"
          (pointerup)="aoSoltar()"
          (focus)="aoFocar()"
          (blur)="avisar('blur')"
          (click)="aoClicar()"
        >
          <ng-icon name="lucideCircleHelp" size="16" aria-hidden="true" />
        </button>
      </span>
      <span [id]="idTexto" hidden>{{ texto() }}</span>
    }
  `,
})
export class Ajuda {
  readonly chave = input.required<string>();
  // Mostra o rótulo do catálogo antes do ícone, para quando não há outro rótulo na tela.
  readonly comRotulo = input(false);

  protected readonly idTexto = `ajuda-${++proximoId}`;
  protected readonly aberta = signal(false);
  protected toque = false;
  private pedidaPorToque = false;
  private prazoDoClique?: ReturnType<typeof setTimeout>;

  private readonly involucro = viewChild<ElementRef<HTMLElement>>('involucro');
  private readonly perfil = lerPerfilDaAjuda();

  protected readonly dica = computed(() => {
    const entrada = entradaAjuda(this.chave());
    if (entrada && entrada.nivel !== 'dica') {
      console.error(`Ajuda: "${this.chave()}" não é uma dica`);
      return null;
    }
    return visivelNoPerfil(entrada, this.perfil) ? (entrada as EntradaDica) : null;
  });
  protected readonly texto = computed(() => {
    const d = this.dica();
    return d ? textoDe(d.texto) : '';
  });

  // Foco pelo teclado (ou programático) abre; o foco que vem de um toque espera o clique decidir.
  protected aoFocar(): void {
    if (!this.toque) this.avisar('focus');
  }

  // Toque que não vira clique (rolagem que começa no ícone, ou o pointerup sem click que alguns
  // navegadores mandam): o próximo foco pelo teclado não pode ficar esperando um clique que não vem.
  protected aoSoltar(): void {
    if (!this.toque) return;
    clearTimeout(this.prazoDoClique);
    this.prazoDoClique = setTimeout(() => (this.toque = false), PRAZO_DO_CLIQUE_MS);
  }

  protected aoEncostar(evento: PointerEvent): void {
    clearTimeout(this.prazoDoClique);
    this.toque = evento.pointerType === 'touch';
  }

  protected aoClicar(): void {
    if (!this.toque) return;
    this.toque = false;
    this.pedidaPorToque = !(this.aberta() || this.pedidaPorToque);
    this.avisar(this.pedidaPorToque ? 'focus' : 'blur');
  }

  // Fechou por Esc, rolagem ou tirando o mouse: o próximo toque volta a abrir.
  protected aoFechar(): void {
    this.aberta.set(false);
    this.pedidaPorToque = false;
  }

  protected avisar(evento: 'focus' | 'blur'): void {
    if (evento === 'blur') this.pedidaPorToque = false;
    this.involucro()?.nativeElement.dispatchEvent(new FocusEvent(evento));
  }
}
