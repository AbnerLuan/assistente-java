import { ChangeDetectionStrategy, Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CONTEXTO_DA_FICHA, ContextoDaFicha } from '../../atendimento/contexto-da-ficha';
import { IndicadoresPage } from '../../atendimento/indicadores/indicadores.page';
import { IndicadoresService } from '../../atendimento/indicadores/indicadores.service';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { AbasDaFicha } from '../abas-da-ficha';
import { EquipeService } from '../equipe.service';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';
import { AvisoDoAcesso } from './aviso-do-acesso';

// Spec O, O4: o conteúdo da aba Indicadores da ficha de UM cliente: a Visão geral de sempre (com a "Saúde do sistema", que só a equipe vê), composta com o contexto do cliente. Os pedidos vão pelo
// acesso da equipe da F4 (só de ver, auditado) e o servidor devolve só os números do cliente do acesso. A conversa citada em "Sem resposta agora" abre na aba Conversas da mesma ficha.
@Component({
  selector: 'app-indicadores-do-cliente',
  imports: [RouterLink, AbasDaFicha, AvisoDoAcesso, IndicadoresPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // O AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz): um acesso por visita, não por aba (spec U5 lote 3, U7)
  providers: [
    // Uma instância só desta aba: o serviço da Visão geral leva o token do acesso (o do menu continua sem contexto)
    IndicadoresService,
    {
      provide: CONTEXTO_DA_FICHA,
      useFactory: (): ContextoDaFicha => {
        const acesso = inject(AcessoNaFicha);
        return {
          clienteId: acesso.clienteId,
          httpContext: () => acesso.httpContext(),
          numeros: signal([]),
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
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Indicadores</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    <app-aviso-do-acesso [acesso]="acesso" />

    @if (acesso.modo()) {
      <app-indicadores-page />
    }
  `,
})
export class IndicadoresDoCliente implements OnInit {
  protected readonly acesso = inject(AcessoNaFicha);
  private readonly equipe = inject(EquipeService);
  readonly clienteId = input.required<number>();

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
    this.acesso.abrir(this.clienteId());
  }
}
