import { ChangeDetectionStrategy, Component, effect, inject, signal, untracked } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { inteiro } from '../../atendimento/indicadores/formato';
import { EuService } from '../../core/eu.service';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AgendaService } from './agenda.service';
import { HojeNaAgenda } from './agenda.tipos';
import { IndicadoresDaAgendaService } from './indicadores-da-agenda.service';
import { FILTRO_INDICADORES_PADRAO, periodoDoFiltro } from '../../atendimento/indicadores/indicadores.service';

// Os números da agenda no Início (spec AG3, DAG3.13). Só existe com o item `agenda` no menu: sem ele não aparece nada e a rota não é chamada.
// A rota do Início não muda; esta é a /api/cliente/agenda/hoje.
@Component({
  selector: 'app-agenda-no-inicio',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './cal-pendentes.css'],
  template: `
    @if (hoje(); as h) {
      @if (!h.ativa) {
        <section class="otz-card cliente-caixa" aria-labelledby="ag-inicio-desligada" data-agenda-desligada>
          <h2 class="otz-secao__titulo" id="ag-inicio-desligada">A agenda não está ligada</h2>
          <p class="otz-kpi__referencia">A IA não marca horários. O que você marcar continua valendo.</p>
          @if (podeConfigurar()) {
            <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda/configurar" data-configurar>Configurar</a>
          }
        </section>
      } @else {
        <section class="cliente-grade" aria-label="Agenda" data-agenda-no-inicio>
          <article class="otz-card cliente-caixa" aria-labelledby="ag-inicio-hoje" data-cartao="hoje">
            <h2 class="otz-secao__titulo" id="ag-inicio-hoje">Hoje na agenda</h2>
            <p class="cliente-destaque__numero" data-total>{{ inteiro(h.total) }}</p>
            <p class="otz-kpi__referencia" data-confirmados>{{ inteiro(h.confirmados) }} confirmados</p>
            <p class="otz-kpi__referencia" data-sem-confirmacao>{{ inteiro(h.sem_confirmacao) }} sem confirmação</p>
            @if (h.modo_ia === 'desligada') {
              <!-- Spec AG9: ligada, mas a IA em "Não usar a agenda" -->
              <p class="otz-kpi__referencia" data-agenda-sem-ia>A IA não marca horários nesta agenda.</p>
            }
            <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda" data-ver-agenda>Ver a agenda</a>
          </article>
          <article class="otz-card cliente-caixa" aria-labelledby="ag-inicio-pendentes" data-cartao="pendentes">
            <h2 class="otz-secao__titulo" id="ag-inicio-pendentes">Pendentes de aprovação</h2>
            <p class="cliente-destaque__numero" data-total>{{ inteiro(h.pendentes.total) }}</p>
            @if (h.pendentes.itens.length) {
              <ul class="cal-pendentes">
                @for (p of h.pendentes.itens.slice(0, 5); track p.id) {
                  <li class="cal-pendentes__item" data-pendente>
                    <span>{{ diaMes(p.data_local) }} às {{ p.hora_local }}, {{ p.contato_nome }}{{ p.servico_nome ? ', ' + p.servico_nome : '' }}</span>
                    <a
                      class="otz-botao otz-botao--secundario cliente-alvo"
                      [routerLink]="['/cliente/agenda']"
                      [queryParams]="{ visao: 'lista', data: p.data_local }"
                      [attr.aria-label]="'Ver o pedido de ' + p.contato_nome + ' em ' + diaMes(p.data_local) + ' às ' + p.hora_local"
                      >Ver</a
                    >
                  </li>
                }
              </ul>
            }
          </article>
          <article class="otz-card cliente-caixa" aria-labelledby="ag-inicio-ia" data-cartao="ia">
            <h2 class="otz-secao__titulo" id="ag-inicio-ia">Marcados pela IA nos últimos 7 dias</h2>
            <p class="cliente-destaque__numero" data-total>{{ inteiro(h.marcados_pela_ia_7_dias) }}</p>
          </article>
          @if (foraDoHorario() !== null) {
            <article class="otz-card cliente-caixa" aria-labelledby="ag-inicio-fora" data-cartao="fora-do-horario">
              <h2 class="otz-secao__titulo" id="ag-inicio-fora">Marcados fora do horário nos últimos 7 dias</h2>
              <p class="cliente-destaque__numero" data-total>{{ inteiro(foraDoHorario() ?? 0) }}</p>
              <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/indicadores" data-ver-indicadores-da-agenda>Ver os indicadores</a>
            </article>
          }
        </section>
      }
    }
  `,
})
export class AgendaNoInicio {
  private readonly servico = inject(AgendaService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly eu = inject(EuService);
  private readonly indicadores = inject(IndicadoresDaAgendaService);
  private pedida = false;

  protected readonly inteiro = inteiro;
  protected readonly hoje = signal<HojeNaAgenda | null>(null);
  // Só com o item Indicadores no menu e a agenda ligada: sem ele, nenhum pedido e nenhum cartão
  protected readonly foraDoHorario = signal<number | null>(null);

  constructor() {
    effect(() => {
      if (!this.painel.temNoMenu('agenda') || this.pedida) return;
      this.pedida = true;
      untracked(() => this.carregar());
    });
  }

  protected podeConfigurar(): boolean {
    return this.eu.podeEditar('cliente_config');
  }

  protected diaMes(data: string): string {
    return data.split('-').reverse().slice(0, 2).join('/');
  }

  private carregar(): void {
    this.servico.hoje().subscribe({
      next: (h) => {
        this.hoje.set(h);
        if (h.ativa && this.painel.temNoMenu('indicadores')) this.carregarForaDoHorario();
      },
      // Chave desligada ou função tirada (404) ou qualquer falha: o Início segue sem os cartões
      error: (e: unknown) => {
        if (!(e instanceof HttpErrorResponse)) this.hoje.set(null);
      },
    });
  }

  private carregarForaDoHorario(): void {
    const periodo = periodoDoFiltro({ ...FILTRO_INDICADORES_PADRAO, preset: '7d' });
    if ('erro' in periodo) return;
    this.indicadores.buscar(periodo.desde, periodo.ate).subscribe({
      next: (d) => this.foraDoHorario.set(d ? d.fora_do_horario.total : null),
      error: () => this.foraDoHorario.set(null),
    });
  }
}
