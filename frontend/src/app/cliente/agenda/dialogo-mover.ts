import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, distinctUntilChanged, firstValueFrom, of, switchMap } from 'rxjs';
import { CONTEXTO_JANELA, JanelaRef } from '../../atendimento/dialogo/janela-modal';
import { Confirmacao } from '../../shared/confirmacao';
import { AgendaService } from './agenda.service';
import { CalendarioDaAgenda, CompromissoOut, ConflitoDaPrevia, HorarioSugerido, PreviaIn, PreviaOut, TipoDeRecurso } from './agenda.tipos';
import { nomeDoCompromisso } from './cartao-do-compromisso';
import { textoDoConflito } from './dialogo-marcar';
import { EscolhaDeHorario } from './escolha-de-horario';
import { TEXTO_DO_AVISO, conflitoDoServidor, textoDoErro } from './erros-do-calendario';
import { errosDoServidor } from './validacoes-da-agenda';
import { minutoAbsoluto } from './posicao-na-grade';

export interface ContextoDoMover {
  calendario: CalendarioDaAgenda;
  compromisso: CompromissoOut;
}

// Mover um compromisso (spec AG3, DAG3.5 e DAG3.6): dia, sugestões do motor e "Outro horário", com a mesma prévia, o mesmo aviso e o mesmo encaixe de marcar.
// Quem atende não muda. Conflito só passa com "Encaixar mesmo assim" e a confirmação; o 409 do servidor deixa o compromisso como estava.
@Component({
  selector: 'app-dialogo-mover',
  imports: [EscolhaDeHorario],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-dialogo.css'],
  template: `
    <form class="cal-dialogo" novalidate (submit)="$event.preventDefault(); mover(false)" data-dialogo="mover">
      <h2 class="otz-secao__titulo" id="cal-mover-titulo">Mover horário</h2>
      <p class="otz-kpi__referencia" data-resumo>
        {{ c.contato.nome }}, {{ nome }}: marcado para {{ diaAtual }} às {{ c.hora_local }}.
      </p>
      <app-escolha-de-horario idBase="cal-mover" [servicoId]="c.servico?.id ?? null" [recursoId]="recursoId" [compromissoId]="c.id" [ocultarSugestoes]="alternativas().length > 0" [(data)]="data" [(hora)]="hora" />

      <div class="cal-previa" aria-live="polite" data-previa>
        @if (previa(); as p) {
          @for (a of p.avisos; track a) {
            <p class="otz-mensagem otz-mensagem--alerta" data-aviso-previa [attr.data-aviso]="a">
              <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ textoDoAviso(a) }}</span>
            </p>
          }
        }
        @if (conflitos().length) {
          <div class="otz-mensagem otz-mensagem--alerta" data-conflitos>
            <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
            <div>
              <p>Já tem atendimento neste horário:</p>
              <ul class="cal-conflitos">
                @for (x of conflitos(); track x.compromisso_id) {
                  <li data-conflito>{{ textoDoConflito(x) }}</li>
                }
              </ul>
            </div>
          </div>
        }
        @if (alternativas().length) {
          <p class="otz-campo__rotulo" id="cal-alternativas-rotulo" data-alternativas-rotulo>Horários livres perto</p>
          <div class="cal-sugestoes" role="group" aria-labelledby="cal-alternativas-rotulo" data-alternativas>
            @for (a of alternativas(); track a.inicio) {
              <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-alternativa [attr.aria-label]="a.texto" (click)="usarAlternativa(a)">
                {{ a.data_local === data() ? a.hora_local : a.texto }}
              </button>
            }
          </div>
        }
      </div>

      @if (erroGeral(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="geral">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      <div class="cliente-acoes">
        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-cancelar (click)="ref.fechar()">Cancelar</button>
        @if (conflitos().length) {
          <button type="button" class="otz-botao cliente-alvo" data-encaixar [disabled]="!pronto() || ocupado()" (click)="encaixar()">Encaixar mesmo assim</button>
        } @else {
          <button type="submit" class="otz-botao cliente-alvo" data-mover [disabled]="!pronto() || ocupado()">
            {{ (previa()?.avisos?.length ?? 0) > 0 ? 'Mover mesmo assim' : 'Mover' }}
          </button>
        }
      </div>
    </form>
  `,
})
export class DialogoMover {
  protected readonly ref = inject<JanelaRef<CompromissoOut>>(JanelaRef);
  private readonly contexto = inject<ContextoDoMover>(CONTEXTO_JANELA);
  private readonly servico = inject(AgendaService);
  private readonly confirmacao = inject(Confirmacao);

  protected readonly c = this.contexto.compromisso;
  protected readonly nome = nomeDoCompromisso(this.c);
  protected readonly textoDoConflito = textoDoConflito;
  protected readonly diaAtual = this.c.data_local.split('-').reverse().slice(0, 2).join('/');
  // O motor prefere quem já atende este compromisso
  protected readonly recursoId = this.c.recursos.find((r) => r.tipo === 'profissional')?.id ?? this.c.recursos[0]?.id ?? null;

  protected readonly data = signal(this.c.data_local);
  protected readonly hora = signal('');
  protected readonly previa = signal<PreviaOut | null>(null);
  protected readonly alternativas = signal<HorarioSugerido[]>([]);
  private readonly conflitosDo409 = signal<ConflitoDaPrevia[] | null>(null);
  protected readonly conflitos = computed(() => this.conflitosDo409() ?? this.previa()?.conflitos ?? []);
  protected readonly ocupado = signal(false);
  protected readonly erroGeral = signal<string | null>(null);

  protected readonly pronto = computed(() => !!this.data() && !!this.hora());

  // O corpo da prévia: o mesmo de marcar com o compromisso que está sendo movido
  private readonly corpoDaPrevia = computed<PreviaIn | null>(() => {
    if (!this.pronto()) return null;
    const recursos: Partial<Record<TipoDeRecurso, number>> = {};
    for (const r of this.c.recursos) recursos[r.tipo] = r.id;
    const contato: PreviaIn['contato'] = { nome: this.c.contato.nome };
    if (this.c.contato.conversa_id !== null) contato.conversa_id = this.c.contato.conversa_id;
    const corpo: PreviaIn = {
      compromisso_id: this.c.id,
      servico_id: this.c.servico?.id ?? null,
      inicio: `${this.data()}T${this.hora()}`,
      recursos,
      contato,
      observacao: '',
      encaixe: false,
    };
    if (!this.c.servico) {
      corpo.titulo = this.c.titulo ?? '';
      corpo.duracao_min = minutoAbsoluto(this.c.fim) - minutoAbsoluto(this.c.inicio);
    }
    return corpo;
  });

  constructor() {
    toObservable(this.corpoDaPrevia)
      .pipe(
        distinctUntilChanged((a, b) => a?.inicio === b?.inicio),
        switchMap((corpo) => {
          this.conflitosDo409.set(null);
          return corpo ? this.servico.previa(corpo).pipe(catchError(() => of(null))) : of(null);
        }),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe((p) => {
        if (p) this.alternativas.set([]);
        this.previa.set(p);
      });
  }

  protected textoDoAviso(a: string): string {
    return TEXTO_DO_AVISO[a] ?? a;
  }

  protected usarAlternativa(a: HorarioSugerido): void {
    this.data.set(a.data_local);
    this.hora.set(a.hora_local);
    this.alternativas.set([]);
  }

  protected async encaixar(): Promise<void> {
    const com = [...new Set(this.conflitos().map((x) => x.contato_nome))].join(' e ');
    const ok = await firstValueFrom(
      this.confirmacao.perguntar({
        titulo: 'Encaixar o horário?',
        mensagem: `Vai ficar mais de um atendimento no mesmo horário com ${com}. Confirmar o encaixe?`,
        confirmar: 'Confirmar o encaixe',
        cancelar: 'Voltar',
      }),
    );
    if (ok) this.mover(true);
  }

  protected mover(encaixe: boolean): void {
    if (!this.pronto() || this.ocupado()) return;
    if (!encaixe && this.conflitos().length) return;
    this.ocupado.set(true);
    this.erroGeral.set(null);
    this.servico.mover(this.c.id, { inicio: `${this.data()}T${this.hora()}`, encaixe }).subscribe({
      next: (novo) => {
        this.ocupado.set(false);
        this.ref.fechar(novo);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        const conflito = conflitoDoServidor(e);
        if (conflito) {
          this.conflitosDo409.set(conflito.conflitos);
          this.alternativas.set(conflito.alternativas);
          this.erroGeral.set(conflito.detail);
          return;
        }
        const campos = errosDoServidor(e, 'Não foi possível mover. Tente de novo.');
        this.erroGeral.set(Object.values(campos).join(' ') || textoDoErro(e, 'Não foi possível mover. Tente de novo.'));
      },
    });
  }
}
