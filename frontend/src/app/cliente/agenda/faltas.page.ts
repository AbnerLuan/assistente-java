import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { mensagemErro } from '../../shared/erro';
import { NaoEncontradaPage } from '../../layout/nao-encontrada.page';
import { AgendaService } from './agenda.service';
import { RelatorioDeFaltas } from './agenda.tipos';

type Atalho = 7 | 30 | 90 | 'personalizado';

function dia(d: Date): string {
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
}

export function percentual(taxa: number): string {
  return `${taxa.toLocaleString('pt-BR', { minimumFractionDigits: 1, maximumFractionDigits: 1 })}%`;
}

// Agenda › Faltas (spec AG5, DG5.12): o período (7, 30, 90 dias ou personalizado), o total de compromissos já passados, as faltas, a taxa e a tabela por serviço.
// Quem passou sem ninguém marcar atendido nem falta aparece à parte ("sem registro") e fica fora da taxa.
@Component({
  selector: 'app-faltas-da-agenda',
  imports: [RouterLink, NaoEncontradaPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-pagina.css'],
  template: `
    @if (naoEncontrada()) {
      <app-nao-encontrada-page />
    } @else {
      <div class="agenda-topo">
        <h1 class="otz-cabecalho-pagina__titulo">Faltas</h1>
        <div class="cliente-acoes">
          <a class="otz-botao otz-botao--secundario cliente-alvo" routerLink="/cliente/agenda" data-voltar>Voltar à agenda</a>
        </div>
      </div>

      <div class="cal-visoes agenda-periodos" role="group" aria-label="Período" data-periodos>
        @for (a of atalhos; track a.valor) {
          <button
            type="button"
            class="otz-botao cliente-alvo"
            [class.otz-botao--secundario]="atalho() !== a.valor"
            [attr.aria-pressed]="atalho() === a.valor"
            [attr.data-periodo]="a.valor"
            (click)="escolher(a.valor)"
          >
            {{ a.rotulo }}
          </button>
        }
      </div>
      @if (atalho() === 'personalizado') {
        <div class="agenda-linha" data-personalizado>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="fal-de">De</label>
            <input class="otz-campo__controle" type="date" id="fal-de" [value]="de()" (input)="de.set(valorDe($event))" />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="fal-ate">Até</label>
            <input class="otz-campo__controle" type="date" id="fal-ate" [value]="ate()" (input)="ate.set(valorDe($event))" />
          </div>
          <button type="button" class="otz-botao cliente-alvo" data-aplicar (click)="carregar()">Ver</button>
        </div>
      }

      @if (erro(); as mensagem) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="faltas">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ mensagem }}</span>
        </div>
      } @else if (relatorio(); as r) {
        <section class="otz-card" aria-labelledby="fal-resumo">
          <h2 class="otz-secao__titulo" id="fal-resumo">Resumo</h2>
          <dl class="agenda-resumo" data-resumo>
            <dt>Compromissos que já passaram</dt>
            <dd data-total>{{ r.total }}</dd>
            <dt>Atendidos</dt>
            <dd data-atendidos>{{ r.atendidos }}</dd>
            <dt>Faltas</dt>
            <dd data-faltas>{{ r.faltas }}</dd>
            <dt>Taxa de faltas</dt>
            <dd data-taxa>{{ taxa(r) }}</dd>
            <dt>Sem registro</dt>
            <dd data-sem-registro>{{ r.sem_registro }}</dd>
          </dl>
          <p class="otz-kpi__referencia">Sem registro: passou do horário e ninguém marcou atendido nem falta. Esses ficam fora da taxa.</p>
        </section>

        <section class="otz-card" aria-labelledby="fal-servicos">
          <h2 class="otz-secao__titulo" id="fal-servicos">Por serviço</h2>
          @if (r.por_servico.length) {
            <div class="otz-tabela-rolagem" tabindex="0" role="region" aria-label="Tabela de faltas por serviço">
            <table role="table" data-lista-no-celular class="otz-tabela" data-por-servico>
              <thead role="rowgroup">
                <tr role="row">
                  <th role="columnheader" scope="col">Serviço</th>
                  <th role="columnheader" scope="col">Total</th>
                  <th role="columnheader" scope="col">Faltas</th>
                  <th role="columnheader" scope="col">Taxa</th>
                  <th role="columnheader" scope="col">Sem registro</th>
                </tr>
              </thead>
              <tbody role="rowgroup">
                @for (s of r.por_servico; track s.servico_id ?? 'sem-servico') {
                  <tr role="row" data-servico-linha>
                    <th role="rowheader" scope="row">{{ s.nome }}</th>
                    <td role="cell" data-rotulo="Total">{{ s.total }}</td>
                    <td role="cell" data-rotulo="Faltas">{{ s.faltas }}</td>
                    <td role="cell" data-rotulo="Taxa">{{ taxa(s) }}</td>
                    <td role="cell" data-rotulo="Sem registro">{{ s.sem_registro }}</td>
                  </tr>
                }
              </tbody>
            </table>
            </div>
          } @else {
            <p class="otz-kpi__referencia" data-vazio>Nenhum compromisso passado neste período.</p>
          }
        </section>
      } @else {
        <p class="otz-kpi__referencia" role="status">Carregando…</p>
      }
    }
  `,
})
export class FaltasDaAgendaPage implements OnInit {
  private readonly servico = inject(AgendaService);

  protected readonly atalhos: { valor: Atalho; rotulo: string }[] = [
    { valor: 7, rotulo: '7 dias' },
    { valor: 30, rotulo: '30 dias' },
    { valor: 90, rotulo: '90 dias' },
    { valor: 'personalizado', rotulo: 'Personalizado' },
  ];
  protected readonly atalho = signal<Atalho>(30);
  protected readonly de = signal('');
  protected readonly ate = signal('');
  protected readonly relatorio = signal<RelatorioDeFaltas | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly naoEncontrada = signal(false);
  protected readonly pct = percentual;

  // Sem atendido nem falta no período não há taxa: "—" em vez de "0,0%"
  protected taxa(x: { atendidos: number; faltas: number; taxa: number }): string {
    return x.atendidos + x.faltas === 0 ? '—' : percentual(x.taxa);
  }

  ngOnInit(): void {
    this.escolher(30);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  // O fuso da agenda vale no servidor; "hoje" aqui é o do aparelho, e o período inclui hoje
  protected escolher(valor: Atalho): void {
    this.atalho.set(valor);
    if (valor === 'personalizado') return;
    const hoje = new Date();
    const inicio = new Date(hoje);
    inicio.setDate(hoje.getDate() - (valor - 1));
    this.de.set(dia(inicio));
    this.ate.set(dia(hoje));
    void this.carregar();
  }

  protected async carregar(): Promise<void> {
    this.erro.set(null);
    this.relatorio.set(null);
    try {
      this.relatorio.set(await firstValueFrom(this.servico.faltas(this.de(), this.ate())));
    } catch (e) {
      if ((e as { status?: number })?.status === 404) this.naoEncontrada.set(true);
      else this.erro.set(mensagemErro(e, 'Não foi possível ler as faltas. Tente de novo.'));
    }
  }
}
