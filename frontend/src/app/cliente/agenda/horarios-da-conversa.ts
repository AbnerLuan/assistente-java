import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { JanelaModal } from '../../atendimento/dialogo/janela-modal';
import { EuService } from '../../core/eu.service';
import { PainelDoClienteService } from '../painel-do-cliente.service';
import { AgendaService } from './agenda.service';
import { CompromissoOut, textoDasFaltas } from './agenda.tipos';
import { ROTULO_DA_SITUACAO, descricaoDoCompromisso, nomeDoCompromisso } from './cartao-do-compromisso';
import { DialogoMarcar } from './dialogo-marcar';

// O cartão "Horários" da conversa (spec AG3, DAG3.14): os próximos compromissos desta conversa (não cancelados, até 5, mais cedo primeiro) com link para a
// agenda, e "Marcar" com o contato da conversa já escolhido. Só existe com o item `agenda` no menu; conversa de número fora da agenda (404) não mostra o cartão.
@Component({
  selector: 'app-horarios-da-conversa',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './cal-pendentes.css'],
  template: `
    @if (visivel()) {
      <section class="cliente-caixa" aria-labelledby="horarios-titulo" data-horarios>
        <h2 class="otz-secao__titulo" id="horarios-titulo">Horários</h2>
        @if (erro()) {
          <p class="otz-kpi__referencia" role="alert" data-erro="horarios">Não foi possível ler os horários agora.</p>
        } @else if (itens().length) {
          <ul class="cal-pendentes">
            @for (c of itens(); track c.id) {
              <li class="cal-pendentes__item" data-horario [attr.data-compromisso]="c.id">
                <span>{{ resumo(c) }}</span>
                <a
                  class="otz-botao otz-botao--secundario cliente-alvo"
                  [routerLink]="['/cliente/agenda']"
                  [queryParams]="{ visao: 'lista', data: c.data_local }"
                  [attr.aria-label]="'Ver na agenda: ' + descricao(c)"
                  >Ver na agenda</a
                >
              </li>
            }
          </ul>
        } @else {
          <p class="otz-kpi__referencia" data-sem-horarios>Nenhum horário marcado para esta conversa.</p>
        }
        @if (faltas(); as f) {
          <p class="otz-kpi__referencia" data-faltas>{{ f }}</p>
        }
        @if (podeMarcar()) {
          <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-marcar [disabled]="abrindo()" (click)="marcar()">Marcar</button>
        }
      </section>
    }
  `,
})
export class HorariosDaConversa {
  private readonly servico = inject(AgendaService);
  private readonly painel = inject(PainelDoClienteService);
  private readonly eu = inject(EuService);
  private readonly janela = inject(JanelaModal);

  readonly conversaId = input.required<number>();
  // O nome como a conversa mostra (o diálogo de marcar começa com ele)
  readonly nome = input('');

  protected readonly itens = signal<CompromissoOut[]>([]);
  protected readonly visivel = signal(false);
  protected readonly erro = signal(false);
  protected readonly abrindo = signal(false);
  protected readonly descricao = descricaoDoCompromisso;
  // O contador de faltas da conversa (AG5): vem em cada compromisso da conversa; sem horário futuro, o servidor não o manda
  protected readonly faltas = computed(() => textoDasFaltas(this.itens()[0]?.contato.faltas_12_meses));

  constructor() {
    effect(() => {
      const id = this.conversaId();
      if (!this.painel.temNoMenu('agenda')) {
        this.visivel.set(false);
        return;
      }
      untracked(() => this.carregar(id));
    });
  }

  protected podeMarcar(): boolean {
    return this.eu.podeEditar('agenda') && this.painel.painel()?.ver_como?.modo !== 'ver';
  }

  protected resumo(c: CompromissoOut): string {
    const quem = c.recursos.map((r) => r.nome).join(' e ');
    const dia = c.data_local.split('-').reverse().slice(0, 2).join('/');
    const situacao = c.situacao === 'marcado' ? '' : `, ${ROTULO_DA_SITUACAO[c.situacao].toLowerCase()}`;
    return `${dia} às ${c.hora_local}, ${nomeDoCompromisso(c)}${quem ? `, com ${quem}` : ''}${situacao}`;
  }

  private carregar(id: number): void {
    this.erro.set(false);
    this.servico.compromissosDaConversa(id).subscribe({
      next: (lista) => {
        // Só os próximos, mais cedo primeiro, até 5 (o servidor já filtra; a tela garante o limite)
        this.itens.set([...lista].sort((a, b) => a.inicio.localeCompare(b.inicio)).slice(0, 5));
        this.visivel.set(true);
      },
      // 404: conversa de número que não aponta para a agenda (ou agenda indisponível): sem cartão
      error: (e: { status?: number }) => {
        if (e?.status === 404) this.visivel.set(false);
        else {
          this.erro.set(true);
          this.visivel.set(true);
        }
      },
    });
  }

  protected marcar(): void {
    this.abrindo.set(true);
    const origem = document.activeElement instanceof HTMLElement ? document.activeElement : null;
    this.servico.calendario().subscribe({
      next: (calendario) => {
        this.abrindo.set(false);
        this.janela
          .abrir<CompromissoOut>(DialogoMarcar, {
            contexto: { calendario, contato: { conversaId: this.conversaId(), nome: this.nome() } },
            idTitulo: 'cal-marcar-titulo',
            origem: origem ?? undefined,
          })
          .subscribe((c) => c && this.carregar(this.conversaId()));
      },
      error: () => {
        this.abrindo.set(false);
        this.erro.set(true);
      },
    });
  }
}
