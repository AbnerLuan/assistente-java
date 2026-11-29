import { ChangeDetectionStrategy, Component, inject, viewChild } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { QualidadeDaIaDoCliente } from './qualidade-da-ia-do-cliente';

// Spec O, O2: a rota da aba Qualidade da IA. Acompanha o `:id`: ao trocar de cliente o componente do cliente é recriado (o `track` pelo id), o acesso do antigo se encerra e o do novo se abre,
// com serviços novos, então nenhuma resposta atrasada do anterior aparece no novo.
@Component({
  selector: 'app-qualidade-da-ia-page',
  imports: [QualidadeDaIaDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-qualidade-da-ia-do-cliente [clienteId]="id" />
    }
  `,
})
export class QualidadeDaIaPage implements ComAlteracoesPendentes {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });
  private readonly doCliente = viewChild(QualidadeDaIaDoCliente);

  alteracoesPendentes(): boolean {
    return this.doCliente()?.alteracoesPendentes() ?? false;
  }
}
