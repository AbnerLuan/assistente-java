import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { catchError, distinctUntilChanged, of, switchMap } from 'rxjs';
import { CONTEXTO_JANELA, JanelaRef } from '../../atendimento/dialogo/janela-modal';
import { AgendaService } from './agenda.service';
import {
  AVISO_DE_SAUDE,
  BloqueioIn,
  BloqueioOut,
  CalendarioDaAgenda,
  LIMITE_DO_MOTIVO,
  MAXIMO_DE_DIAS_DO_BLOQUEIO,
} from './agenda.tipos';
import { textoDoErro } from './erros-do-calendario';
import { minutoAbsoluto } from './posicao-na-grade';
import { errosDoServidor } from './validacoes-da-agenda';

export interface ContextoDoBloquear {
  calendario: CalendarioDaAgenda;
  data: string;
  recursoId?: number | null;
}

export function frasePrevia(n: number): string {
  return `Há ${n} ${n === 1 ? 'compromisso' : 'compromissos'} neste período. ${n === 1 ? 'Ele continua marcado' : 'Eles continuam marcados'}: mova ou cancele um a um.`;
}

// Bloquear (spec AG3, DAG3.12): a agenda toda ou uma pessoa, sala ou aparelho; "Dia inteiro" (até 60 dias: férias) ou "Intervalo" (uma data, hora de
// início e de fim). Antes de gravar, avisa quantos compromissos já estão no período: eles continuam marcados.
@Component({
  selector: 'app-dialogo-bloquear',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['../cliente.css', './agenda.css', './cal-dialogo.css'],
  template: `
    <form class="cal-dialogo" novalidate (submit)="$event.preventDefault(); bloquear()" data-dialogo="bloquear">
      <h2 class="otz-secao__titulo" id="cal-bloquear-titulo">Bloquear horário</h2>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="cal-bloq-quem">Para quem</label>
        <select class="otz-campo__controle" id="cal-bloq-quem" data-campo="quem" (change)="quem.set(valor($event))">
          <option value="" [selected]="quem() === ''">A agenda toda</option>
          @for (r of recursos; track r.id) {
            <option [value]="r.id" [selected]="quem() === '' + r.id">{{ r.nome }}</option>
          }
        </select>
      </div>
      <div class="agenda-opcoes" role="radiogroup" aria-label="Tipo de bloqueio">
        <label class="agenda-opcao">
          <input type="radio" name="cal-bloq-tipo" data-tipo="dia" [checked]="diaInteiro()" (change)="diaInteiro.set(true)" />
          <span>Dia inteiro</span>
        </label>
        <label class="agenda-opcao">
          <input type="radio" name="cal-bloq-tipo" data-tipo="intervalo" [checked]="!diaInteiro()" (change)="diaInteiro.set(false)" />
          <span>Intervalo</span>
        </label>
      </div>
      <div class="agenda-linha">
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="cal-bloq-de">{{ diaInteiro() ? 'De' : 'Dia' }}</label>
          <input class="otz-campo__controle" id="cal-bloq-de" type="date" data-campo="de" [value]="de()" (input)="de.set(valor($event))" />
        </div>
        @if (diaInteiro()) {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-bloq-ate">Até</label>
            <input class="otz-campo__controle" id="cal-bloq-ate" type="date" data-campo="ate" [value]="ate()" (input)="ate.set(valor($event))" />
          </div>
        } @else {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-bloq-inicio">Das</label>
            <input class="otz-campo__controle" id="cal-bloq-inicio" type="time" step="300" data-campo="inicio" [value]="inicio()" (input)="inicio.set(valor($event))" />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="cal-bloq-fim">Até as</label>
            <input class="otz-campo__controle" id="cal-bloq-fim" type="time" step="300" data-campo="fim" [value]="fim()" (input)="fim.set(valor($event))" />
          </div>
        }
      </div>
      @if (erroDoPeriodo(); as e) {
        <p class="otz-campo__erro" role="alert" data-erro="periodo">{{ e }}</p>
      }
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="cal-bloq-motivo">Motivo (opcional)</label>
        <input
          class="otz-campo__controle"
          id="cal-bloq-motivo"
          type="text"
          autocomplete="off"
          data-campo="motivo"
          aria-describedby="cal-bloq-aviso"
          [maxLength]="limiteDoMotivo"
          [value]="motivo()"
          (input)="motivo.set(valor($event))"
        />
        <p class="otz-kpi__referencia" id="cal-bloq-aviso" data-aviso-saude>{{ avisoDeSaude }}</p>
      </div>
      @if (quantos() > 0) {
        <p class="otz-mensagem otz-mensagem--alerta" role="status" data-previa-bloqueio>
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span>{{ frase() }}</span>
        </p>
      }
      @if (erroGeral(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="geral">
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      <div class="cliente-acoes">
        <button type="button" class="otz-botao otz-botao--secundario cliente-alvo" data-cancelar (click)="ref.fechar()">Cancelar</button>
        <button type="submit" class="otz-botao cliente-alvo" data-bloquear [disabled]="!corpo() || ocupado()">Bloquear</button>
      </div>
    </form>
  `,
})
export class DialogoBloquear {
  protected readonly ref = inject<JanelaRef<BloqueioOut>>(JanelaRef);
  private readonly contexto = inject<ContextoDoBloquear>(CONTEXTO_JANELA);
  private readonly servico = inject(AgendaService);

  protected readonly recursos = [...this.contexto.calendario.recursos].sort((a, b) => a.ordem - b.ordem || a.id - b.id);
  protected readonly limiteDoMotivo = LIMITE_DO_MOTIVO;
  protected readonly avisoDeSaude = AVISO_DE_SAUDE;

  protected readonly quem = signal(this.contexto.recursoId != null ? String(this.contexto.recursoId) : '');
  protected readonly diaInteiro = signal(true);
  protected readonly de = signal(this.contexto.data);
  protected readonly ate = signal(this.contexto.data);
  protected readonly inicio = signal('');
  protected readonly fim = signal('');
  protected readonly motivo = signal('');
  protected readonly quantos = signal(0);
  protected readonly ocupado = signal(false);
  protected readonly erroGeral = signal<string | null>(null);
  private readonly erroDoServidor = signal<string | null>(null);

  // O que a tela confere sozinha; o erro do servidor é outro e some a cada edição (não trava o botão: a pessoa pode tentar de novo)
  private readonly erroLocal = computed(() => {
    if (this.diaInteiro()) {
      if (!this.de() || !this.ate()) return null;
      const dias = (minutoAbsoluto(this.ate()) - minutoAbsoluto(this.de())) / 1440 + 1;
      if (dias < 1) return 'O último dia não pode ser antes do primeiro.';
      if (dias > MAXIMO_DE_DIAS_DO_BLOQUEIO) return `O bloqueio pode ter até ${MAXIMO_DE_DIAS_DO_BLOQUEIO} dias.`;
      return null;
    }
    if (this.inicio() && this.fim() && this.fim() <= this.inicio()) return 'O fim precisa ser depois do começo.';
    return null;
  });

  protected readonly erroDoPeriodo = computed(() => this.erroDoServidor() ?? this.erroLocal());

  // O corpo de bloquear (e da prévia): só existe com o período completo e sem erro
  protected readonly corpo = computed<BloqueioIn | null>(() => {
    if (this.erroLocal()) return null;
    const base = { recurso_id: this.quem() ? Number(this.quem()) : null, motivo: this.motivo().trim() };
    if (this.diaInteiro()) return this.de() && this.ate() ? { ...base, dia_inteiro: true, de: this.de(), ate: this.ate() } : null;
    return this.de() && this.inicio() && this.fim() ? { ...base, dia_inteiro: false, de: this.de(), inicio: this.inicio(), fim: this.fim() } : null;
  });

  protected readonly frase = computed(() => frasePrevia(this.quantos()));

  constructor() {
    // Qualquer edição do formulário limpa o erro que o servidor deu antes
    effect(() => {
      this.de();
      this.ate();
      this.inicio();
      this.fim();
      this.quem();
      this.motivo();
      this.diaInteiro();
      untracked(() => this.erroDoServidor.set(null));
    });
    toObservable(this.corpo)
      .pipe(
        // O motivo não muda a prévia
        distinctUntilChanged((a, b) => JSON.stringify({ ...a, motivo: '' }) === JSON.stringify({ ...b, motivo: '' })),
        switchMap((c) => {
          this.erroDoServidor.set(null);
          if (!c || this.erroLocal()) return of(null);
          return this.servico.previaDoBloqueio(c).pipe(catchError(() => of(null)));
        }),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe((p) => this.quantos.set(p?.compromissos.length ?? 0));
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected bloquear(): void {
    const corpo = this.corpo();
    if (!corpo || this.ocupado() || this.erroLocal()) return;
    this.ocupado.set(true);
    this.erroGeral.set(null);
    this.erroDoServidor.set(null);
    this.servico.bloquear(corpo).subscribe({
      next: (b) => {
        this.ocupado.set(false);
        this.ref.fechar(b);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        const campos = errosDoServidor(e, 'Não foi possível bloquear. Tente de novo.');
        const { _: geral, ...porCampo } = campos;
        const doPeriodo = Object.entries(porCampo).map(([, m]) => m).join(' ');
        if (doPeriodo) this.erroDoServidor.set(doPeriodo);
        this.erroGeral.set(geral ?? (doPeriodo ? null : textoDoErro(e, 'Não foi possível bloquear. Tente de novo.')));
      },
    });
  }
}
