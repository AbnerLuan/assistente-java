import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { WhatsappEIaDoCliente } from './whatsapp-e-ia-do-cliente';

// Spec O, O3 (lote D): a rota da aba WhatsApp e IA. Acompanha o `:id`: ao trocar de cliente o componente do cliente é recriado (o `track` pelo id) e o nome do novo é lido, com serviços
// novos, então nenhuma resposta atrasada do anterior aparece no novo.
@Component({
  selector: 'app-whatsapp-e-ia-do-cliente-page',
  imports: [WhatsappEIaDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-whatsapp-e-ia-do-cliente [clienteId]="id" />
    }
  `,
})
export class WhatsappEIaDoClientePage implements ComAlteracoesPendentes {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });

  // Nada a descartar: a aba só abre o "ver como" (o guarda de saída fica ligado como nas outras abas da ficha)
  alteracoesPendentes(): boolean {
    return false;
  }
}
