import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { EnvioEmMassaDoCliente } from './envio-em-massa-do-cliente';

// Spec O, O5: a rota da aba Envio em massa. Acompanha o `:id`: ao trocar de cliente o componente do cliente é recriado (o `track` pelo id), o acesso do antigo se encerra e o do novo se abre,
// com serviços novos, então nenhuma resposta atrasada do anterior aparece no novo. As telas da aba (lista, novo, detalhe) são as rotas filhas, no `router-outlet` do componente do cliente.
@Component({
  selector: 'app-envio-em-massa-page',
  imports: [EnvioEmMassaDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-envio-em-massa-do-cliente [clienteId]="id" />
    }
  `,
})
export class EnvioEmMassaPage {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });
}
