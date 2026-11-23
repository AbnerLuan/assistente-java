import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

// Menor largura de uma barra com valor, para ela não sumir ao lado de um valor muito maior.
const LARGURA_MINIMA_PCT = 2;

// TODO(design-system): barra horizontal proporcional na célula
// Barra na cor da série 1 (--otz-color-chart-1), proporcional ao maior valor da tabela. É só
// visual: o número fica na própria tabela, na coluna ao lado.
export function larguraProporcional(valor: number, maximo: number): string {
  if (!Number.isFinite(valor) || !Number.isFinite(maximo) || valor <= 0 || maximo <= 0) return '0%';
  const pct = Math.min(100, Math.max(LARGURA_MINIMA_PCT, (valor / maximo) * 100));
  return `${Math.round(pct * 100) / 100}%`;
}

@Component({
  selector: 'app-barra-proporcional',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './barra-proporcional.css',
  host: { 'aria-hidden': 'true' },
  template: `<span class="barra__preenchimento" [style.width]="largura()"></span>`,
})
export class BarraProporcional {
  readonly valor = input.required<number>();
  readonly maximo = input.required<number>();

  protected readonly largura = computed(() => larguraProporcional(this.valor(), this.maximo()));
}
