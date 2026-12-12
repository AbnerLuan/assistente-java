import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { BloqueioOut, CalendarioDaAgenda, CompromissoOut } from './agenda.tipos';
import { CelulaTocada, ColunaDaGrade, ColunasDaGrade } from './colunas-da-grade';
import { Faixa, diaFechado, faixaDoIntervalo, pedacoDoBloqueio, pedacoDoCompromisso, rotuloCurtoDoDia, somarDias } from './posicao-na-grade';

// A visão Semana (spec AG3, DAG3.15): sete colunas, de segunda a domingo, de um recurso por vez (o filtro escolhe).
@Component({
  selector: 'app-grade-da-semana',
  imports: [ColunasDaGrade],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-colunas-da-grade
      [colunas]="colunas()"
      [faixa]="faixa()"
      [passoMin]="calendario().agenda.passo_min"
      [mostrarQuem]="true"
      [agora]="agora()"
      [podeMarcar]="podeMarcar()"
      (abrirCompromisso)="abrirCompromisso.emit($event)"
      (abrirBloqueio)="abrirBloqueio.emit($event)"
      (tocarNaCelula)="tocarNaCelula.emit($event)"
    />
  `,
})
export class GradeDaSemana {
  readonly calendario = input.required<CalendarioDaAgenda>();
  // A segunda-feira da semana
  readonly inicio = input.required<string>();
  readonly recursoId = input.required<number>();
  readonly compromissos = input.required<CompromissoOut[]>();
  readonly bloqueios = input.required<BloqueioOut[]>();
  readonly agora = input<{ data: string; minutos: number } | null>(null);
  readonly podeMarcar = input(true);

  readonly abrirCompromisso = output<{ compromisso: CompromissoOut; evento: MouseEvent }>();
  readonly abrirBloqueio = output<{ bloqueio: BloqueioOut; evento: MouseEvent }>();
  readonly tocarNaCelula = output<CelulaTocada>();

  protected readonly datas = computed(() => Array.from({ length: 7 }, (_, i) => somarDias(this.inicio(), i)));

  private readonly doRecurso = computed(() => this.compromissos().filter((c) => c.recursos.some((r) => r.id === this.recursoId())));
  private readonly bloqueiosDoRecurso = computed(() => this.bloqueios().filter((b) => b.recurso_id === null || b.recurso_id === this.recursoId()));

  // Uma faixa só para a semana toda: do menor início ao maior fim entre os dias
  protected readonly faixa = computed<Faixa>(() => {
    const cal = this.calendario();
    const recurso = cal.recursos.find((r) => r.id === this.recursoId());
    const dias = [];
    for (const data of this.datas()) {
      const ocupados: Faixa[] = [];
      for (const c of this.doRecurso()) {
        const p = pedacoDoCompromisso(c, data);
        if (p) ocupados.push(p);
      }
      for (const b of this.bloqueiosDoRecurso()) {
        const p = pedacoDoBloqueio(b, data);
        if (p && !(p.inicio === 0 && p.fim === 24 * 60)) ocupados.push(p);
      }
      dias.push({ expedientes: [cal.agenda.expediente, recurso?.expediente], data, ocupados });
    }
    return faixaDoIntervalo(dias);
  });

  private readonly expedientesDoRecurso = computed(() => {
    const cal = this.calendario();
    return [cal.agenda.expediente, cal.recursos.find((r) => r.id === this.recursoId())?.expediente];
  });

  protected readonly colunas = computed<ColunaDaGrade[]>(() =>
    this.datas().map((data) => ({
      chave: `d${data}`,
      titulo: rotuloCurtoDoDia(data),
      data,
      recursoId: this.recursoId(),
      compromissos: this.doRecurso().filter((c) => pedacoDoCompromisso(c, data) !== null),
      bloqueios: this.bloqueiosDoRecurso(),
      ehHoje: data === this.calendario().hoje,
      fechado: diaFechado(this.expedientesDoRecurso(), data),
    })),
  );
}
