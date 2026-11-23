import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { EstadoAtendimento } from '../core/api';
import { DESCRICAO_ESTADO, ROTULO_ESTADO } from './atendimento.service';

// Variante e ícone do otz-tag por estado: o texto ao lado diz o estado (nunca só a cor).
export const TAG_ESTADO: Record<EstadoAtendimento, { classe: string; icone: string }> = {
  ia: { classe: 'otz-tag--concluido', icone: 'pi-sparkles' },
  humano: { classe: 'otz-tag--novo', icone: 'pi-user' },
  silenciada: { classe: '', icone: 'pi-volume-off' },
};

// Estado fora do contrato aparece cru, como a tag padrão
const TAG_DESCONHECIDA = { classe: '', icone: 'pi-circle' };

// Estado da conversa como tag com ícone e texto (spec 20).
@Component({
  selector: 'app-selo-estado',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // position: o "Estado:" escondido (otz-sr-only, absoluto) fica preso ao selo, e não escapa da
  // rolagem da tabela. inline-flex: o host não ganha a altura da linha de texto, e a tag ao lado,
  // esticada pelo flex do pai, fica da mesma altura do selo.
  styles: `
    :host {
      position: relative;
      display: inline-flex;
      flex-shrink: 0;
      vertical-align: middle;
    }
  `,
  template: `
    <span
      class="otz-tag"
      [class]="tag().classe"
      [class.otz-tag--pequena]="pequena()"
      [attr.data-estado]="estado()"
      [title]="descricao[estado()] ?? ''"
    >
      <i class="pi" [class]="tag().icone" aria-hidden="true"></i>
      <span class="otz-sr-only">Estado:</span> {{ rotulo[estado()] ?? estado() }}
    </span>
  `,
})
export class SeloEstado {
  readonly estado = input.required<EstadoAtendimento>();
  // A tag pequena é a das tabelas e da legenda; o card Situação usa a normal.
  readonly pequena = input(true);
  protected readonly rotulo = ROTULO_ESTADO;
  protected readonly descricao = DESCRICAO_ESTADO;

  protected tag(): { classe: string; icone: string } {
    return TAG_ESTADO[this.estado()] ?? TAG_DESCONHECIDA;
  }
}
