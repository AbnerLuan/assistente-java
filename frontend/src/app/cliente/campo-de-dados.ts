import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';

// Spec D, D2: um campo de texto da Minha conta (rótulo, máscara, teclado, ajuda e erro). A máscara é aplicada ao digitar e o valor emitido já vai mascarado.
@Component({
  selector: 'app-campo-de-dados',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './dados-cadastrais.css',
  template: `
    <div class="otz-campo" [class.otz-campo--invalido]="!!erro()" [attr.data-campo]="campo()">
      <label class="otz-campo__rotulo" [for]="chave()">
        {{ rotulo() }}@if (opcional()) {
          <span class="otz-kpi__referencia"> (opcional)</span>
        }
      </label>
      <input
        class="otz-campo__controle"
        [id]="chave()"
        [attr.name]="campo()"
        type="text"
        [attr.inputmode]="modo()"
        [attr.autocomplete]="autocompletar()"
        [attr.maxlength]="maximo()"
        [attr.autocapitalize]="maiusculas() ? 'characters' : null"
        [readOnly]="somenteLeitura()"
        [attr.aria-invalid]="erro() ? 'true' : null"
        [attr.aria-describedby]="descricao()"
        [value]="valor()"
        (input)="digitou($event)"
      />
      @if (erro(); as e) {
        <p class="otz-campo__erro" [id]="chave() + '-erro'" data-erro-campo>
          <i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </p>
      }
      @if (ajuda(); as a) {
        <p class="otz-campo__ajuda" [id]="chave() + '-ajuda'">{{ a }}</p>
      }
    </div>
  `,
})
export class CampoDeDados {
  readonly chave = input.required<string>();
  readonly campo = input.required<string>();
  readonly rotulo = input.required<string>();
  readonly valor = input<string>('');
  readonly erro = input<string | null>(null);
  readonly ajuda = input<string | null>(null);
  readonly modo = input<'numeric' | 'text' | 'email' | 'tel' | null>(null);
  readonly autocompletar = input<string>('off');
  readonly maximo = input<number | null>(null);
  readonly opcional = input(false);
  readonly somenteLeitura = input(false);
  readonly maiusculas = input(false);
  readonly mascara = input<((texto: string) => string) | null>(null);
  readonly alterou = output<string>();

  protected descricao(): string | null {
    const ids = [this.erro() ? `${this.chave()}-erro` : '', this.ajuda() ? `${this.chave()}-ajuda` : ''].filter(Boolean);
    return ids.length ? ids.join(' ') : null;
  }

  protected digitou(evento: Event): void {
    const campo = evento.target as HTMLInputElement;
    const m = this.mascara();
    const texto = m ? m(campo.value) : campo.value;
    // O que a máscara recusou não fica na caixa (o [value] só reescreve quando o sinal muda)
    if (campo.value !== texto) campo.value = texto;
    this.alterou.emit(texto);
  }
}
