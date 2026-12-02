import { HttpContext } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, effect, inject, input, signal, untracked } from '@angular/core';
import { inteiro } from '../../atendimento/indicadores/formato';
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
  template: `
    @if (dados(); as d) {
      <section class="otz-card" aria-labelledby="ind-agenda" data-bloco="agenda">
        <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ind-agenda">Agenda</h2></div>
        @if (d.fora_do_horario.total) {
          <p class="otz-kpi__valor" data-destaque-fora-do-horario>{{ frase(d) }}</p>
          <p class="otz-campo__ajuda" data-fora-do-horario-detalhe>
            {{ inteiro(d.fora_do_horario.noite) }} à noite, {{ inteiro(d.fora_do_horario.fim_de_semana) }} em fins de semana e
            {{ inteiro(d.fora_do_horario.feriado) }} em feriados.
          </p>
        } @else {
          <p data-sem-fora-do-horario>A IA não marcou horários fora do horário de atendimento neste período.</p>
        }
        <div class="cliente-grade">
          <section class="otz-kpi" data-cartao="agenda-marcados">
            <p class="otz-kpi__rotulo">Horários marcados</p>
            <p class="otz-kpi__valor">{{ inteiro(d.marcados.total) }}</p>
            <p class="otz-kpi__referencia">{{ d.marcados.ia }} pela IA, {{ d.marcados.painel }} pelo painel, {{ d.marcados.grupo }} pelo grupo</p>
          </section>
          <section class="otz-kpi" data-cartao="agenda-confirmacao">
            <p class="otz-kpi__rotulo">Confirmaram presença</p>
            <p class="otz-kpi__valor">{{ porcentagem(d.confirmacao.taxa) ?? '—' }}</p>
            <p class="otz-kpi__referencia">{{ d.confirmacao.confirmadas }} de {{ d.confirmacao.pedidas }} confirmações pedidas</p>
          </section>
          <section class="otz-kpi" data-cartao="agenda-faltas">
            <p class="otz-kpi__rotulo">Faltas</p>
            <p class="otz-kpi__valor">{{ porcentagem(d.faltas.taxa) ?? '—' }}</p>
            <p class="otz-kpi__referencia">{{ d.faltas.faltas }} faltas em {{ d.faltas.atendidos + d.faltas.faltas }} atendimentos registrados</p>
          </section>
          <section class="otz-kpi" data-cartao="agenda-espera">
            <p class="otz-kpi__rotulo">Recuperados pela lista de espera</p>
            <p class="otz-kpi__valor">{{ inteiro(d.recuperados_pela_espera) }}</p>
          </section>
        </div>
        @if (d.ocupacao.length) {
          <div class="otz-tabela-rolagem">
            <table class="otz-tabela otz-tabela--compacta" aria-label="Ocupação por profissional">
              <thead>
                <tr>
                  <th scope="col">Profissional</th>
                  <th scope="col" class="otz-num">Ocupação</th>
                </tr>
              </thead>
              <tbody>
                @for (o of d.ocupacao; track o.recurso_id) {
                  <tr data-ocupacao [attr.data-recurso]="o.recurso_id">
                    <td>{{ o.nome }}</td>
                    <td class="otz-num">{{ porcentagem(o.percentual) ?? '—' }}</td>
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
  // Na ficha da equipe, o contexto leva o token do acesso (ver `AcessoNaFicha.httpContext`)
  readonly contexto = input<HttpContext | undefined>(undefined);

  protected readonly dados = signal<IndicadoresDaAgenda | null>(null);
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
        this.servico.buscar(desde, ate, contexto).subscribe({
          next: (d) => {
            if (n === this.pedido) this.dados.set(d);
          },
          // Qualquer outra falha: a seção some (os indicadores do atendimento seguem na tela)
          error: () => {
            if (n === this.pedido) this.dados.set(null);
          },
        });
      });
    });
  }

  protected frase(d: IndicadoresDaAgenda): string {
    const f = d.fora_do_horario;
    const horarios = f.total === 1 ? 'horário' : 'horários';
    const parte = f.percentual === null ? '' : ` (${percentual(f.percentual)} das marcações da IA)`;
    return `A IA marcou ${inteiro(f.total)} ${horarios} fora do horário de atendimento${parte}`;
  }
}
