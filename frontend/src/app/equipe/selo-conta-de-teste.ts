import { ChangeDetectionStrategy, Component } from '@angular/core';

// Spec X, lote 6 (X20): o selo "Conta de teste" da lista e da ficha da equipe. Só a equipe o vê: nenhuma tela do cliente o usa (a API do cliente nem devolve a marca). O texto diz; a cor ajuda.
@Component({
  selector: 'app-selo-conta-de-teste',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: inline-block;
    }
    .selo-teste {
      margin-left: var(--otz-space-xs);
      font: var(--otz-typography-dense);
      vertical-align: middle;
    }
  `,
  template: `<span class="otz-tag otz-tag--neutra selo-teste" data-conta-de-teste title="Fora dos totais e dos dias de teste; continua funcionando normalmente">Conta de teste</span>`,
})
export class SeloContaDeTesteComponent {}
