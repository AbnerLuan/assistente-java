import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { textoDoQueFalta } from '../shared/dados-cadastrais';

// Spec D, D3: o selo "Dados incompletos" (lista de clientes, ficha e cobrança). Só avisa: nunca bloqueia nada (D7). Os campos que faltam vão no title (mouse) e no aria-label (leitor de tela e teclado).
@Component({
  selector: 'app-selo-dados-incompletos',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .selo {
      display: inline-block;
      padding: 0 var(--otz-space-sm);
      border: var(--otz-border-width-thin) solid var(--otz-color-feedback-warning-border);
      border-radius: var(--otz-radius-lg, 999px);
      background-color: var(--otz-color-feedback-warning-bg);
      color: var(--otz-color-feedback-warning-text);
      font: var(--otz-typography-dense);
      cursor: help;
    }
  `,
  template: `
    @if (faltando()?.length) {
      <span
        class="selo"
        data-selo-dados
        tabindex="0"
        role="note"
        [attr.title]="texto()"
        [attr.aria-label]="'Dados incompletos. ' + texto()"
        >Dados incompletos</span
      >
    }
  `,
})
export class SeloDadosIncompletosComponent {
  readonly faltando = input<readonly string[] | null | undefined>(undefined);
  protected readonly texto = computed(() => textoDoQueFalta(this.faltando() ?? []));
}
