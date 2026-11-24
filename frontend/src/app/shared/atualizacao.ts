import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { DatePipe } from '@angular/common';

// Spec 37, D2: "Atualizado às HH:mm" e, quando a atualização automática falha com dados na tela, o alerta
// "Sem conexão com o servidor desde HH:mm. Tentando de novo…" até a próxima dar certo.
@Component({
  selector: 'app-atualizacao',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host { display: block; }
    .atualizacao__texto { margin: 0; font-size: var(--otz-font-size-sm); color: var(--otz-color-text-secondary); }
  `,
  template: `
    @if (falhaDesde(); as desde) {
      <div class="otz-mensagem otz-mensagem--alerta" role="status" data-sem-conexao>
        <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
        <span>Sem conexão com o servidor desde {{ desde | date: 'HH:mm' }}. Tentando de novo…</span>
      </div>
    } @else if (atualizadoEm(); as quando) {
      <p class="atualizacao__texto" data-atualizado>Atualizado às {{ quando | date: 'HH:mm' }}</p>
    }
  `,
})
export class AtualizacaoComponent {
  readonly atualizadoEm = input<Date | null>(null);
  readonly falhaDesde = input<Date | null>(null);
}
