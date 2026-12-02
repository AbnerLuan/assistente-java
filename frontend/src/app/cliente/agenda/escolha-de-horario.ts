import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, model, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, combineLatest, of, switchMap, tap } from 'rxjs';
import { AgendaService } from './agenda.service';
import { HorarioSugerido } from './agenda.tipos';

// A data e o horário de um compromisso (spec AG3, DAG3.6): as sugestões do motor para o dia (botões) e o "Outro horário" (hora livre, de 5 em 5 minutos).
// Compromisso livre (sem serviço) não tem sugestões: só a hora digitada. Quem usa lê `data` e `hora` (AAAA-MM-DD e HH:MM, no fuso da agenda).
@Component({
  selector: 'app-escolha-de-horario',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cal-sugestoes.css',
  template: `
    <div class="agenda-linha">
      <div class="otz-campo">
        <label class="otz-campo__rotulo" [for]="idBase() + '-data'">Dia</label>
        <input class="otz-campo__controle" type="date" [id]="idBase() + '-data'" data-campo="data" [value]="data()" (input)="aoMudarData($event)" />
      </div>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" [for]="idBase() + '-hora'">Outro horário</label>
        <input
          class="otz-campo__controle"
          type="time"
          step="300"
          [id]="idBase() + '-hora'"
          data-campo="hora"
          [value]="hora()"
          (input)="aoMudarHora($event)"
        />
      </div>
    </div>
    @if (servicoId() !== null && !ocultarSugestoes()) {
      @if (carregando()) {
        <p class="otz-kpi__referencia" aria-busy="true">Buscando horários…</p>
      } @else if (sugestoes().length) {
        <div class="cal-sugestoes" role="group" [attr.aria-label]="'Horários sugeridos'" data-sugestoes>
          @for (s of sugestoes(); track s.inicio) {
            <button
              type="button"
              class="otz-botao otz-botao--secundario cliente-alvo"
              data-sugestao
              [attr.data-hora]="s.hora_local"
              [attr.aria-pressed]="hora() === s.hora_local"
              [attr.aria-label]="s.texto"
              (click)="hora.set(s.hora_local)"
            >
              {{ s.hora_local }}
            </button>
          }
        </div>
      } @else if (falhou()) {
        <p class="otz-kpi__referencia" data-sem-sugestoes>Não foi possível buscar os horários sugeridos. Digite o horário em "Outro horário".</p>
      } @else {
        <p class="otz-kpi__referencia" data-sem-sugestoes>Nenhum horário livre sugerido neste dia. Você pode digitar um em "Outro horário".</p>
      }
    }
  `,
})
export class EscolhaDeHorario {
  private readonly servico = inject(AgendaService);

  readonly idBase = input('horario');
  readonly servicoId = input<number | null>(null);
  // Quem atende escolhido (o motor só oferece com essa pessoa); null = qualquer um
  readonly recursoId = input<number | null>(null);
  // Em Mover: o compromisso que está sendo movido (o motor não o conta como ocupação)
  readonly compromissoId = input<number | null>(null);
  // Depois de um 409 as alternativas do servidor tomam o lugar das sugestões antigas (o horário escolhido não vale mais)
  readonly ocultarSugestoes = input(false);
  readonly data = model('');
  readonly hora = model('');

  protected readonly sugestoes = signal<HorarioSugerido[]>([]);
  protected readonly carregando = signal(false);
  protected readonly falhou = signal(false);
  protected readonly temSugestoes = computed(() => this.sugestoes().length > 0);

  constructor() {
    combineLatest([toObservable(this.servicoId), toObservable(this.data), toObservable(this.recursoId), toObservable(this.compromissoId)])
      .pipe(
        tap(() => this.falhou.set(false)),
        switchMap(([servicoId, data, recursoId, compromissoId]) => {
          if (servicoId === null || !data) {
            this.sugestoes.set([]);
            this.carregando.set(false);
            return of(null);
          }
          this.carregando.set(true);
          return this.servico.horarios(servicoId, data, recursoId, compromissoId).pipe(
            catchError(() => {
              this.falhou.set(true);
              return of([] as HorarioSugerido[]);
            }),
          );
        }),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe((lista) => {
        if (lista !== null) {
          this.sugestoes.set(lista);
          this.carregando.set(false);
        }
      });
  }

  protected aoMudarData(e: Event): void {
    this.data.set((e.target as HTMLInputElement).value);
    // A hora escolhida entre as sugestões de outro dia não vale mais
    this.hora.set('');
  }

  protected aoMudarHora(e: Event): void {
    this.hora.set((e.target as HTMLInputElement).value);
  }
}
