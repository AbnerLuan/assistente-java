import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { lerPerfilDaAjuda, visivelNoPerfil } from './perfil-da-ajuda';
import { entradaAjuda, textoDe } from './textos';

// Nível 2 da ajuda (spec 11): a linha fixa abaixo do campo. O id fica no próprio elemento
// (<app-apoio id="..." />) e o campo aponta para ele no aria-describedby, depois do erro de campo.
@Component({
  selector: 'app-apoio',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      font: var(--otz-typography-caption);
      color: var(--otz-color-text-secondary);
    }
  `,
  host: {
    '[attr.data-apoio]': 'chave()',
    '[hidden]': '!texto()',
  },
  template: `{{ texto() }}`,
})
export class Apoio {
  readonly chave = input.required<string>();

  private readonly perfil = lerPerfilDaAjuda();

  protected readonly texto = computed(() => {
    const entrada = entradaAjuda(this.chave());
    if (entrada && entrada.nivel !== 'apoio') {
      console.error(`Ajuda: "${this.chave()}" não é um texto de apoio`);
      return '';
    }
    return entrada && visivelNoPerfil(entrada, this.perfil) ? textoDe(entrada.texto) : '';
  });
}
