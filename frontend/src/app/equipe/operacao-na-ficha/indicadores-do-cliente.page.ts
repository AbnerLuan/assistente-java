import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { IndicadoresDoCliente } from './indicadores-do-cliente';

// Spec O, O4: a rota da aba Indicadores. Acompanha o `:id`: ao trocar de cliente o componente do cliente é recriado (o `track` pelo id), o acesso do antigo se encerra e o do novo se abre, com serviços
// novos, então nenhuma resposta atrasada do anterior aparece no novo.
@Component({
  selector: 'app-indicadores-do-cliente-page',
  imports: [IndicadoresDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-indicadores-do-cliente [clienteId]="id" />
    }
  `,
})
export class IndicadoresDoClientePage implements ComAlteracoesPendentes {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });

  // A aba é só de leitura: não há o que descartar (o guarda de saída fica ligado como nas outras abas da ficha)
  alteracoesPendentes(): boolean {
    return false;
  }
}
