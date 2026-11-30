import { ChangeDetectionStrategy, Component, OnInit, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AtendimentoListaPage } from '../../atendimento/atendimento-lista.page';
import { AtendimentoService } from '../../atendimento/atendimento.service';
import { CONTEXTO_DA_FICHA, ContextoDaFicha } from '../../atendimento/contexto-da-ficha';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { AbasDaFicha } from '../abas-da-ficha';
import { EquipeService } from '../equipe.service';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';
import { AvisoDoAcesso } from './aviso-do-acesso';
import { NumerosDoCliente } from './numeros-do-cliente';

// Spec O, O4 (CAO4.1): o conteúdo da aba Conversas da ficha de UM cliente (a página recria este componente ao trocar o cliente da rota, e o acesso do antigo se encerra). É a tela de Atendimento de
// sempre (lista e conversa), composta com o contexto do cliente: os pedidos vão pelo acesso da equipe da F4 (só de ver, auditado), a lista traz só as conversas dele (o servidor filtra pelo cliente
// do acesso), o filtro "Esperando a equipe" vem com a aba e a conversa abre aqui mesmo, na ficha. A tela é de leitura: nada de responder, assumir, bloquear ou apagar.
@Component({
  selector: 'app-conversas-do-cliente',
  imports: [RouterLink, AbasDaFicha, AvisoDoAcesso, AtendimentoListaPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // O AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz): um acesso por visita, não por aba (spec U5 lote 3, U7)
  providers: [
    NumerosDoCliente,
    // Uma instância só desta aba: o serviço da tela leva o token do acesso (o do menu continua sem contexto)
    AtendimentoService,
    {
      provide: CONTEXTO_DA_FICHA,
      useFactory: (): ContextoDaFicha => {
        const acesso = inject(AcessoNaFicha);
        const numeros = inject(NumerosDoCliente);
        return {
          clienteId: acesso.clienteId,
          httpContext: () => acesso.httpContext(),
          numeros: numeros.numeros,
          baseDasConversas: computed(() => ['/equipe/clientes', acesso.clienteId() ?? 0, 'conversas']),
        };
      },
    },
  ],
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
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Conversas</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    <app-aviso-do-acesso [acesso]="acesso" />

    @if (acesso.modo()) {
      <app-atendimento-lista-page />
    }
  `,
})
export class ConversasDoCliente implements OnInit {
  protected readonly acesso = inject(AcessoNaFicha);
  private readonly numeros = inject(NumerosDoCliente);
  private readonly equipe = inject(EquipeService);
  readonly clienteId = input.required<number>();

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);

  constructor() {
    // Com o acesso aberto, carrega os números do cliente (o filtro por número da lista)
    let carregou = false;
    effect(() => {
      if (this.acesso.modo() === null) return;
      untracked(() => {
        if (!carregou) {
          carregou = true;
          this.numeros.carregar();
        }
      });
    });
  }

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
    this.acesso.abrir(this.clienteId());
  }
}
