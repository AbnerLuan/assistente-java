import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import { DIAS_DA_SEMANA, DiaDaSemana, FaixaDeHorario, HorarioDoCliente } from './configurar.service';

export const ROTULO_DO_DIA: Record<DiaDaSemana, string> = {
  seg: 'Segunda',
  ter: 'Terça',
  qua: 'Quarta',
  qui: 'Quinta',
  sex: 'Sexta',
  sab: 'Sábado',
  dom: 'Domingo',
};

// Duas faixas por dia bastam para manhã e tarde; o que vier a mais do servidor é preservado na gravação
export interface DiaEditavel {
  dia: DiaDaSemana;
  aberto: boolean;
  faixas: FaixaDeHorario[];
}

// "08:00–12:00 e 13:30–18:00" ou "fechado"
export function resumoDoDia(faixas: FaixaDeHorario[]): string {
  const validas = faixas.filter(([a, b]) => a && b);
  return validas.length ? validas.map(([a, b]) => `${a}–${b}`).join(' e ') : 'fechado';
}

// O horário do servidor vira os sete dias editáveis
export function diasDoHorario(horario: HorarioDoCliente | null | undefined): DiaEditavel[] {
  return DIAS_DA_SEMANA.map((dia) => {
    const faixas = (horario?.[dia] ?? []).map((f) => [f[0], f[1]] as FaixaDeHorario);
    return { dia, aberto: faixas.length > 0, faixas };
  });
}

// O horário volta ao formato do servidor: só os dias abertos com faixa, e os feriados como estavam
export function horarioDosDias(dias: DiaEditavel[], feriados?: string[]): HorarioDoCliente {
  const horario: HorarioDoCliente = {};
  for (const d of dias) {
    horario[d.dia] = d.aberto ? d.faixas.filter(([a, b]) => a && b) : [];
  }
  if (feriados) horario.feriados = feriados;
  return horario;
}

// O bloco de dias e faixas do horário (spec AG2, DAG2.15): usado pelo número e pela agenda. Quem usa guarda o estado; aqui só se edita.
@Component({
  selector: 'app-editor-de-horario',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <ul class="cliente-lista">
      @for (d of dias(); track d.dia; let i = $index) {
        <li class="cliente-linha" [attr.data-dia]="d.dia">
          <label class="cliente-linha__topo">
            <span class="cliente-linha__nome">{{ rotuloDoDia[d.dia] }}</span>
            <input
              type="checkbox"
              [checked]="d.aberto"
              [attr.aria-label]="'Aberto na ' + rotuloDoDia[d.dia]"
              (change)="alternarDia(i, $any($event.target).checked)"
            />
          </label>
          @if (d.aberto) {
            @for (f of d.faixas; track $index; let j = $index) {
              <div class="cliente-acoes">
                <input
                  class="otz-campo__controle"
                  type="time"
                  [value]="f[0]"
                  [attr.aria-label]="'Abre, faixa ' + (j + 1) + ', ' + rotuloDoDia[d.dia]"
                  (input)="mudarHora(i, j, 0, valorDe($event))"
                />
                <span aria-hidden="true">às</span>
                <input
                  class="otz-campo__controle"
                  type="time"
                  [value]="f[1]"
                  [attr.aria-label]="'Fecha, faixa ' + (j + 1) + ', ' + rotuloDoDia[d.dia]"
                  (input)="mudarHora(i, j, 1, valorDe($event))"
                />
              </div>
            }
            @if (d.faixas.length < 2) {
              <button type="button" class="cliente-link" (click)="acrescentarFaixa(i)">
                Acrescentar outra faixa (depois do almoço, por exemplo)
              </button>
            }
          }
        </li>
      }
    </ul>
  `,
})
export class EditorDeHorario {
  readonly dias = input.required<DiaEditavel[]>();
  readonly diasMudaram = output<DiaEditavel[]>();

  protected readonly rotuloDoDia = ROTULO_DO_DIA;

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement).value;
  }

  protected alternarDia(indice: number, aberto: boolean): void {
    this.diasMudaram.emit(
      this.dias().map((d, i) =>
        i === indice
          ? {
              ...d,
              aberto,
              faixas: aberto && d.faixas.length === 0 ? [['08:00', '18:00']] : d.faixas,
            }
          : d,
      ),
    );
  }

  protected acrescentarFaixa(indice: number): void {
    this.diasMudaram.emit(
      this.dias().map((d, i) =>
        i === indice ? { ...d, faixas: [...d.faixas, ['13:30', '18:00'] as FaixaDeHorario] } : d,
      ),
    );
  }

  protected mudarHora(indice: number, faixa: number, ponta: 0 | 1, valor: string): void {
    this.diasMudaram.emit(
      this.dias().map((d, i) => {
        if (i !== indice) return d;
        const faixas = d.faixas.map(
          (f, j) =>
            (j === faixa ? (ponta === 0 ? [valor, f[1]] : [f[0], valor]) : f) as FaixaDeHorario,
        );
        return { ...d, faixas };
      }),
    );
  }
}
