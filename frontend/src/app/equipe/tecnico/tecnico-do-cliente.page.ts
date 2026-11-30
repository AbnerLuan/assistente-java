import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { TecnicoDoCliente } from './tecnico-do-cliente';

// Spec O, O6: a rota da aba Técnico. Acompanha o `:id`: ao trocar de cliente o componente do cliente é recriado (o `track` pelo id), o acesso do antigo se encerra e o do novo se abre, com
// estado novo, então nenhuma resposta atrasada do anterior aparece no novo.
@Component({
  selector: 'app-tecnico-do-cliente-page',
  imports: [TecnicoDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-tecnico-do-cliente [clienteId]="id" />
    }
  `,
})
export class TecnicoDoClientePage {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });

  // A aba é só de leitura: não há o que descartar. O guarda de saída fica ligado para o dia em que a aba escrever (as outras abas da ficha o usam)
  alteracoesPendentes(): boolean {
    return false;
  }
}
