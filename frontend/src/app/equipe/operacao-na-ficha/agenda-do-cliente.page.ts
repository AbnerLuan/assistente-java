import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { AgendaDoCliente } from './agenda-do-cliente';

// Spec AG8 (DAG8.6): a rota da aba Agenda da ficha. Acompanha o `:id` como as outras abas: ao trocar de cliente o componente é recriado, com o acesso novo.
@Component({
  selector: 'app-agenda-do-cliente-page',
  imports: [AgendaDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-agenda-do-cliente [clienteId]="id" />
    }
  `,
})
export class AgendaDoClientePage implements ComAlteracoesPendentes {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });

  // A aba é só de leitura: não há o que descartar
  alteracoesPendentes(): boolean {
    return false;
  }
}
