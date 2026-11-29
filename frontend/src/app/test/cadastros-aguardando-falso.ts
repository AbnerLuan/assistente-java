import { signal } from '@angular/core';

// O CadastrosAguardandoService dos specs do Shell: sem pedido HTTP; o contador (spec U3) é testado à parte.
export class CadastrosAguardandoFalso {
  readonly total = signal<number | null>(null);
  readonly temFila = signal(false);
  readonly acompanhar = vi.fn();
  fila(n: number | null): void {
    this.total.set(n);
    this.temFila.set((n ?? 0) > 0);
  }
}
