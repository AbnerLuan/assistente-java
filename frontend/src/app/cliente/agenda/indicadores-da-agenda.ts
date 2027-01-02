import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, effect, inject, input, signal, untracked } from '@angular/core';
import { inteiro, plural } from '../../atendimento/indicadores/formato';
import { mensagemErro } from '../../shared/erro';
import { IndicadoresDaAgenda, IndicadoresDaAgendaService } from './indicadores-da-agenda.service';

// O servidor já entrega o percentual de 0 a 100 com uma casa (66,7): aqui só vira texto
export function percentual(valor: number | null | undefined): string | null {
  if (valor === null || valor === undefined || Number.isNaN(valor)) return null;
  return `${new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 }).format(valor)}%`;
}

// Spec AG8 (DAG8.4, CAG8.4): a seção "Agenda" dos indicadores, no painel do cliente e na aba Agenda da ficha da equipe. Some sem a função da agenda (404). O destaque é o do
// pitch: quantos horários a IA marcou fora do horário de atendimento. Só números; nenhum nome de contato.
@Component({
  selector: 'app-indicadores-da-agenda',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    /* Os quatro números em grade, como na O4 (o cliente.css não chega a este componente) */
    .agenda-kpis {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--otz-space-sm);
    }
    /* Só o número leva o tamanho de KPI; a frase quebra linha normalmente */
    .agenda-destaque__numero {
      font: var(--otz-typography-kpi-value);
      font-variant-numeric: tabular-nums;
    }
  `,
  template: `
    @if (erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-indicadores-agenda>
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }
    @if (dados(); as d) {
      <section class="otz-card" aria-labelledby="ind-agenda" data-bloco="agenda">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ind-agenda">Agenda</h2></div>
        @if (d.fora_do_horario.total) {
          <p data-destaque-fora-do-horario>A IA marcou <strong class="agenda-destaque__numero">{{ inteiro(d.fora_do_horario.total) }}</strong> {{ d.fora_do_horario.total === 1 ? 'horário' : 'horários' }} fora do horário de atendimento{{ parteDoPercentual(d) }}</p>
          <p class="otz-campo__ajuda" data-fora-do-horario-detalhe>
            {{ inteiro(d.fora_do_horario.noite) }} à noite, {{ inteiro(d.fora_do_horario.fim_de_semana) }} em
            {{ d.fora_do_horario.fim_de_semana === 1 ? 'fim de semana' : 'fins de semana' }} e {{ inteiro(d.fora_do_horario.feriado) }} em
            {{ d.fora_do_horario.feriado === 1 ? 'feriado' : 'feriados' }}.
          </p>
        } @else {
          <p data-sem-fora-do-horario>A IA não marcou horários fora do horário de atendimento neste período.</p>
        }
        <div class="agenda-kpis">
          <section class="otz-kpi" data-cartao="agenda-marcados">
            <p class="otz-kpi__rotulo">Horários marcados</p>
            <p class="otz-kpi__valor">{{ inteiro(d.marcados.total) }}</p>
            <p class="otz-kpi__referencia">{{ inteiro(d.marcados.ia) }} pela IA, {{ inteiro(d.marcados.painel) }} pelo painel, {{ inteiro(d.marcados.grupo) }} pelo grupo</p>
          </section>
          <section class="otz-kpi" data-cartao="agenda-confirmacao">
            <p class="otz-kpi__rotulo">Confirmaram presença</p>
            <p class="otz-kpi__valor">{{ porcentagem(d.confirmacao.taxa) ?? '—' }}</p>
            <p class="otz-kpi__referencia">{{ confirmacoes(d) }}</p>
          </section>
          <section class="otz-kpi" data-cartao="agenda-faltas">
            <p class="otz-kpi__rotulo">Faltas</p>
            <p class="otz-kpi__valor">{{ porcentagem(d.faltas.taxa) ?? '—' }}</p>
            <p class="otz-kpi__referencia">{{ faltas(d) }}</p>
          </section>
          <section class="otz-kpi" data-cartao="agenda-espera">
            <p class="otz-kpi__rotulo">Recuperados pela lista de espera</p>
            <p class="otz-kpi__valor">{{ inteiro(d.recuperados_pela_espera) }}</p>
          </section>
        </div>
        @if (d.ocupacao.length) {
          <div class="otz-tabela-rolagem">
            <table role="table" [attr.data-lista-no-celular]="portal() ? '' : null" class="otz-tabela otz-tabela--compacta" aria-label="Ocupação por profissional">
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader" scope="col">Profissional</th>
                  <th role="columnheader" scope="col" class="otz-num">Ocupação</th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                @for (o of d.ocupacao; track o.recurso_id) {
                  <tr role="row" data-ocupacao [attr.data-recurso]="o.recurso_id">
                    <td role="cell">{{ o.nome }}</td>
                    <td role="cell" data-rotulo="Ocupação" class="otz-num">{{ porcentagem(o.percentual) ?? '—' }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
      </section>
    }
  `,
})
export class IndicadoresDaAgendaSecao {
  private readonly servico = inject(IndicadoresDaAgendaService);

  readonly desde = input.required<string>();
  readonly ate = input.required<string>();
  // Só nos Indicadores do cliente a tabela vira lista no celular; a ficha da equipe não muda
  readonly portal = input(false);
  // Na ficha da equipe, o contexto leva o token do acesso (ver `AcessoNaFicha.httpContext`)
  readonly contexto = input<HttpContext | undefined>(undefined);

  protected readonly dados = signal<IndicadoresDaAgenda | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly inteiro = inteiro;
  protected readonly porcentagem = percentual;
  // Só a resposta do pedido mais recente vale
  private pedido = 0;

  constructor() {
    effect(() => {
      const desde = this.desde();
      const ate = this.ate();
      const contexto = this.contexto();
      untracked(() => {
        const n = ++this.pedido;
        this.erro.set(null);
        this.servico.buscar(desde, ate, contexto).subscribe({
          next: (d) => {
            if (n === this.pedido) this.dados.set(d);
          },
          // Sem a função da agenda (404) ou sem permissão (403) a seção some, os indicadores do atendimento seguem na tela; qualquer outra falha (422, 500...) mostra o alerta
          error: (e: unknown) => {
            if (n !== this.pedido) return;
            this.dados.set(null);
            if (!(e instanceof HttpErrorResponse && (e.status === 403 || e.status === 404))) {
              this.erro.set(mensagemErro(e, 'Não foi possível carregar os indicadores da agenda.'));
            }
          },
        });
      });
    });
  }

  protected parteDoPercentual(d: IndicadoresDaAgenda): string {
    const p = d.fora_do_horario.percentual;
    return p === null ? '' : ` (${percentual(p)} das marcações da IA)`;
  }

  protected confirmacoes(d: IndicadoresDaAgenda): string {
    const c = d.confirmacao;
    if (c.pedidas === 0) return 'Nenhuma confirmação pedida';
    return `${inteiro(c.confirmadas)} de ${plural(c.pedidas, 'confirmação pedida', 'confirmações pedidas')}`;
  }

  protected faltas(d: IndicadoresDaAgenda): string {
    const total = d.faltas.atendidos + d.faltas.faltas;
    if (total === 0) return 'Nenhum atendimento registrado';
    const quantas = d.faltas.faltas === 0 ? 'Nenhuma falta' : plural(d.faltas.faltas, 'falta', 'faltas');
    return `${quantas} em ${plural(total, 'atendimento registrado', 'atendimentos registrados')}`;
  }
}
