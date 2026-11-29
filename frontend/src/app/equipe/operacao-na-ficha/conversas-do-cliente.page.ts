import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { map } from 'rxjs';
import { ComAlteracoesPendentes } from '../../shared/alteracoes-pendentes.guard';
import { ConversasDoCliente } from './conversas-do-cliente';

// Spec O, O4: a rota da aba Conversas. Acompanha o `:id`: ao trocar de cliente o componente do cliente é recriado (o `track` pelo id), o acesso do antigo se encerra e o do novo se abre, com serviços
// novos, então nenhuma resposta atrasada do anterior aparece no novo. A conversa abre na rota filha (`:id` da conversa), dentro da própria lista.
@Component({
  selector: 'app-conversas-do-cliente-page',
  imports: [ConversasDoCliente],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
  `,
  template: `
    @for (id of [clienteId()]; track id) {
      <app-conversas-do-cliente [clienteId]="id" />
    }
  `,
})
export class ConversasDoClientePage implements ComAlteracoesPendentes {
  private readonly rota = inject(ActivatedRoute);
  protected readonly clienteId = toSignal(this.rota.paramMap.pipe(map((p) => Number(p.get('id')))), {
    initialValue: Number(this.rota.snapshot.paramMap.get('id')),
  });

  // A aba é só de leitura: não há o que descartar. O guarda de saída fica ligado para o dia em que a aba escrever (as outras abas da ficha o usam)
  alteracoesPendentes(): boolean {
    return false;
  }
}
