import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

export interface NumeroDaLista {
  id: number;
  apelido: string;
}

// Spec O, O7 (CAO7.2, CAO7.3): o seletor de número das telas que antes assumiam um só. Só aparece quando o cliente tem mais de um
// número; "comTodos" acrescenta a opção "Todos" (Conversas, Início, Relatórios); sem ela, a tela sempre trabalha com um número.
@Component({
  selector: 'app-seletor-de-numero',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (numeros().length > 1) {
      <div class="otz-campo">
        <label class="otz-campo__rotulo" [for]="idDoCampo()">{{ rotulo() }}</label>
        <select
          class="otz-campo__controle"
          [id]="idDoCampo()"
          data-seletor-numero
          [disabled]="desativado()"
          (change)="escolher.emit(paraNumero($any($event.target).value))"
        >
          @if (comTodos()) {
            <option value="" [selected]="valor() === null">Todos</option>
          }
          @for (n of numeros(); track n.id) {
            <option [value]="'' + n.id" [selected]="valor() === n.id">{{ n.apelido }}</option>
          }
        </select>
      </div>
    }
  `,
})
export class SeletorDeNumero {
  readonly numeros = input.required<NumeroDaLista[]>();
  readonly valor = input<number | null>(null);
  readonly comTodos = input(false);
  readonly rotulo = input('Número');
  readonly idDoCampo = input('seletor-de-numero');
  readonly desativado = input(false);
  readonly escolher = output<number | null>();

  protected paraNumero(texto: string): number | null {
    const n = Number(texto);
    return texto !== '' && Number.isSafeInteger(n) && n > 0 ? n : null;
  }
}
