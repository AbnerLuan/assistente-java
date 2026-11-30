import { ChangeDetectionStrategy, Component, OnInit, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { AbasDaFicha } from '../abas-da-ficha';
import { EquipeService } from '../equipe.service';
import { VerComoService } from '../ver-como.service';

// Spec O, O3 (lote D): a aba "WhatsApp e IA" da ficha. A página do número do cliente (todas as abas dela) abre pelo "ver como" da F4, que leva o acesso da equipe (de ver, e de editar depois do
// motivo), então a aba só abre o acesso: nada do número é lido ou mudado aqui.
@Component({
  selector: 'app-whatsapp-e-ia-do-cliente',
  imports: [RouterLink, AbasDaFicha],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>WhatsApp e IA</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    <section class="otz-card" aria-labelledby="aba-whatsapp" data-bloco="whatsapp-e-ia">
      <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="aba-whatsapp">WhatsApp e IA</h2></div>
      <p>A página do número com todas as abas: resumo, conexão, quem responde, limites, horário, equipe, contatos e comandos, com desconectar, excluir, modo sombra e limites.</p>
      <div class="otz-secao__acoes">
        <button type="button" class="otz-botao" data-abrir-whatsapp [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId(), 'whatsapp')">
          Abrir WhatsApp e IA
        </button>
      </div>
      <p class="otz-campo__ajuda">Abre o "Ver como" do cliente nesta tela. Para mudar o que for do número, passe a editar na faixa do topo: cada ação fica na auditoria do cliente e as que apagam ou desconectam pedem confirmação.</p>
    </section>
  `,
})
export class WhatsappEIaDoCliente implements OnInit {
  protected readonly verComo = inject(VerComoService);
  private readonly equipe = inject(EquipeService);
  readonly clienteId = input.required<number>();

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
  }
}
