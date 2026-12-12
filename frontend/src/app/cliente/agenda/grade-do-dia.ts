import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { BloqueioOut, CalendarioDaAgenda, CompromissoOut, RecursoDoCalendario } from './agenda.tipos';
import { CelulaTocada, ColunaDaGrade, ColunasDaGrade } from './colunas-da-grade';
import { Faixa, diaFechado, faixaDoIntervalo, pedacoDoBloqueio, pedacoDoCompromisso } from './posicao-na-grade';

// A visão Dia (spec AG3, DAG3.15): uma coluna por profissional ativo (ou por sala e aparelho, no alternador), na faixa do expediente do dia.
@Component({
  selector: 'app-grade-do-dia',
  imports: [ColunasDaGrade],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-colunas-da-grade
      [colunas]="colunas()"
      [faixa]="faixa()"
      [passoMin]="calendario().agenda.passo_min"
      [agora]="agora()"
      [podeMarcar]="podeMarcar()"
      (abrirCompromisso)="abrirCompromisso.emit($event)"
      (abrirBloqueio)="abrirBloqueio.emit($event)"
      (tocarNaCelula)="tocarNaCelula.emit($event)"
    />
  `,
})
export class GradeDoDia {
  readonly calendario = input.required<CalendarioDaAgenda>();
  readonly data = input.required<string>();
  readonly compromissos = input.required<CompromissoOut[]>();
  readonly bloqueios = input.required<BloqueioOut[]>();
  // Quais colunas: os profissionais ou as salas e aparelhos
  readonly grupo = input<'profissionais' | 'espacos'>('profissionais');
  // Só esta coluna (o filtro de quem atende)
  readonly filtro = input<number | null>(null);
  readonly agora = input<{ data: string; minutos: number } | null>(null);
  readonly podeMarcar = input(true);

  readonly abrirCompromisso = output<{ compromisso: CompromissoOut; evento: MouseEvent }>();
  readonly abrirBloqueio = output<{ bloqueio: BloqueioOut; evento: MouseEvent }>();
  readonly tocarNaCelula = output<CelulaTocada>();

  protected readonly recursos = computed<RecursoDoCalendario[]>(() =>
    this.calendario()
      // Com um recurso escolhido no filtro, o agrupamento não esconde a coluna dele (sala ou aparelho com "Profissionais" ficaria vazio)
      .recursos.filter((r) => this.filtro() !== null || (this.grupo() === 'profissionais' ? r.tipo === 'profissional' : r.tipo !== 'profissional'))
      .filter((r) => this.filtro() === null || r.id === this.filtro())
      .sort((a, b) => a.ordem - b.ordem || a.id - b.id),
  );

  protected readonly faixa = computed<Faixa>(() => {
    const cal = this.calendario();
    const ocupados: Faixa[] = [];
    for (const c of this.compromissos()) {
      const p = pedacoDoCompromisso(c, this.data());
      if (p) ocupados.push(p);
    }
    for (const b of this.bloqueios()) {
      const p = pedacoDoBloqueio(b, this.data());
      if (p && !(p.inicio === 0 && p.fim === 24 * 60)) ocupados.push(p);
    }
    return faixaDoIntervalo([
      { expedientes: [cal.agenda.expediente, ...this.recursos().map((r) => r.expediente)], data: this.data(), ocupados },
    ]);
  });

  protected readonly colunas = computed<ColunaDaGrade[]>(() => {
    const data = this.data();
    const cal = this.calendario();
    return this.recursos().map((r) => ({
      chave: `r${r.id}`,
      // Recurso desativado que ainda tem compromisso na janela: a coluna segue, marcada
      titulo: r.ativo === false ? `${r.nome} (inativo)` : r.nome,
      data,
      recursoId: r.id,
      compromissos: this.compromissos().filter((c) => c.recursos.some((x) => x.id === r.id)),
      bloqueios: this.bloqueios().filter((b) => b.recurso_id === null || b.recurso_id === r.id),
      ehHoje: data === cal.hoje,
      fechado: diaFechado([cal.agenda.expediente, r.expediente], data),
    }));
  });
}
