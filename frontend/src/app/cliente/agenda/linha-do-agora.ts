import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { Faixa, horaDe, posicaoNaGrade } from './posicao-na-grade';

// A linha do "agora" (spec AG3, DAG3.15): a hora de parede do fuso da agenda, calculada por quem a usa; só aparece dentro da faixa visível.
@Component({
  selector: 'app-linha-do-agora',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './calendario.css',
  host: { class: 'cal-agora', '[style.top.%]': 'topo()', '[hidden]': 'topo() === null', 'aria-hidden': 'true', '[attr.data-agora]': 'hora()' },
  template: '',
})
export class LinhaDoAgora {
  readonly minutos = input.required<number>();
  readonly faixa = input.required<Faixa>();

  protected readonly topo = computed<number | null>(() => {
    const m = this.minutos();
    const f = this.faixa();
    return m < f.inicio || m > f.fim ? null : posicaoNaGrade({ inicio: m, fim: m }, f).topo;
  });
  protected readonly hora = computed(() => horaDe(this.minutos()));
}
