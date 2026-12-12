import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { BloqueioOut, CompromissoOut } from './agenda.tipos';
import { CartaoDoCompromisso } from './cartao-do-compromisso';
import { LinhaDoAgora } from './linha-do-agora';
import { Faixa, colunasDeSobreposicao, horaDe, pedacoDoBloqueio, pedacoDoCompromisso, posicaoNaGrade } from './posicao-na-grade';

export interface ColunaDaGrade {
  chave: string;
  titulo: string;
  data: string;
  // A coluna é de quem atende (Dia) ou do dia (Semana); a célula tocada leva isto para o diálogo de marcar
  recursoId: number | null;
  compromissos: CompromissoOut[];
  bloqueios: BloqueioOut[];
  ehHoje: boolean;
  // Spec X lote 3 (DXL3.9): o dia sem expediente leva a marca "Fechado" (a coluna segue, os compromissos que houver continuam à vista)
  fechado?: boolean;
}

export interface CelulaTocada {
  data: string;
  hora: string;
  recursoId: number | null;
}

interface Posicionado {
  c: CompromissoOut;
  topo: number;
  altura: number;
  esquerda: number;
  largura: number;
  compacto: boolean;
}
interface BloqueioPosicionado {
  b: BloqueioOut;
  topo: number;
  altura: number;
}

// As colunas da grade do Dia e da Semana (spec AG3, DAG3.15): coluna de horas à esquerda, uma coluna por profissional (ou por dia), o compromisso
// posicionado por minuto, sobrepostos dividem a largura, e o bloqueio como faixa listrada com o motivo. Sem arrastar. Tocar num horário vazio abre o
// diálogo de marcar com aquela célula. Os traços são decoração (aria-hidden): quem usa leitor de tela vai pela Lista.
@Component({
  selector: 'app-colunas-da-grade',
  imports: [CartaoDoCompromisso, LinhaDoAgora],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrls: ['./cal-grade.css', './cal-bloqueio.css'],
  template: `
    <div class="cal-grade" [style.--cal-colunas]="colunas().length" role="group" aria-label="Grade do calendário" data-grade>
      <div class="cal-grade__cabecalho">
        <span class="cal-grade__canto" aria-hidden="true"></span>
        @for (col of colunas(); track col.chave) {
          <span class="cal-grade__titulo" [class.cal-grade__titulo--hoje]="col.ehHoje" [attr.data-titulo]="col.chave">{{ col.titulo }}@if (col.fechado) {
            <span class="cal-grade__fechado" data-fechado> · Fechado</span>
          }</span>
        }
      </div>
      <div class="cal-grade__corpo" [style.--cal-linhas]="linhas().length">
        <div class="cal-horas" aria-hidden="true">
          @for (l of linhas(); track l) {
            <span class="cal-horas__hora" [style.top.%]="topoDaLinha(l)">{{ horaDe(l) }}</span>
          }
        </div>
        @for (col of colunas(); track col.chave) {
          <div class="cal-coluna" [attr.data-coluna]="col.chave" (click)="tocar($event, col)">
            @for (l of linhas(); track l) {
              <span class="cal-traco" aria-hidden="true" [style.top.%]="topoDaLinha(l)"></span>
            }
            @for (p of bloqueiosDe(col); track p.b.id) {
              @if (podeMarcar()) {
                <button
                  type="button"
                  class="cal-bloqueio"
                  [style.top.%]="p.topo"
                  [style.height.%]="p.altura"
                  [attr.data-bloqueio]="p.b.id"
                  [attr.aria-label]="'Bloqueado' + (p.b.motivo ? ': ' + p.b.motivo : '')"
                  (click)="$event.stopPropagation(); abrirBloqueio.emit({ bloqueio: p.b, evento: $event })"
                >
                  <span class="cal-bloqueio__rotulo" aria-hidden="true">Bloqueado{{ p.b.motivo ? ': ' + p.b.motivo : '' }}</span>
                </button>
              } @else {
                <div
                  class="cal-bloqueio"
                  [style.top.%]="p.topo"
                  [style.height.%]="p.altura"
                  [attr.data-bloqueio]="p.b.id"
                  role="img"
                  [attr.aria-label]="'Bloqueado' + (p.b.motivo ? ': ' + p.b.motivo : '')"
                >
                  <span class="cal-bloqueio__rotulo" aria-hidden="true">Bloqueado{{ p.b.motivo ? ': ' + p.b.motivo : '' }}</span>
                </div>
              }
            }
            @for (p of posicionados(col); track p.c.id) {
              <div
                class="cal-posicao"
                [style.top.%]="p.topo"
                [style.height.%]="p.altura"
                [style.left.%]="p.esquerda"
                [style.width.%]="p.largura"
              >
                <app-cartao-do-compromisso
                  [c]="p.c"
                  [mostrarQuem]="mostrarQuem()"
                  [compacto]="p.compacto"
                  (abrir)="$event.stopPropagation(); abrirCompromisso.emit({ compromisso: p.c, evento: $event })"
                />
              </div>
            }
            @if (agora(); as a) {
              @if (a.data === col.data) {
                <app-linha-do-agora [minutos]="a.minutos" [faixa]="faixa()" />
              }
            }
          </div>
        }
      </div>
    </div>
  `,
})
export class ColunasDaGrade {
  readonly colunas = input.required<ColunaDaGrade[]>();
  readonly faixa = input.required<Faixa>();
  readonly passoMin = input(30);
  readonly mostrarQuem = input(false);
  // A hora de parede do fuso da agenda agora
  readonly agora = input<{ data: string; minutos: number } | null>(null);
  readonly podeMarcar = input(true);

  readonly abrirCompromisso = output<{ compromisso: CompromissoOut; evento: MouseEvent }>();
  readonly abrirBloqueio = output<{ bloqueio: BloqueioOut; evento: MouseEvent }>();
  readonly tocarNaCelula = output<CelulaTocada>();

  protected readonly horaDe = horaDe;

  // Uma linha por hora cheia da faixa visível
  protected readonly linhas = computed(() => {
    const f = this.faixa();
    const saida: number[] = [];
    for (let m = f.inicio; m < f.fim; m += 60) saida.push(m);
    return saida;
  });

  protected topoDaLinha(minuto: number): number {
    return posicaoNaGrade({ inicio: minuto, fim: minuto }, this.faixa()).topo;
  }

  protected posicionados(col: ColunaDaGrade): Posicionado[] {
    const f = this.faixa();
    const itens = col.compromissos
      .map((c) => ({ c, p: pedacoDoCompromisso(c, col.data) }))
      .filter((x): x is { c: CompromissoOut; p: Faixa } => x.p !== null);
    const colunas = colunasDeSobreposicao(itens.map((x) => ({ id: x.c.id, inicio: x.p.inicio, fim: x.p.fim })));
    return itens.map(({ c, p }) => {
      const pos = posicaoNaGrade(p, f);
      const k = colunas.get(c.id) ?? { coluna: 0, colunas: 1 };
      return {
        c,
        topo: pos.topo,
        altura: pos.altura,
        esquerda: (k.coluna / k.colunas) * 100,
        largura: 100 / k.colunas,
        compacto: p.fim - p.inicio <= 30,
      };
    });
  }

  protected bloqueiosDe(col: ColunaDaGrade): BloqueioPosicionado[] {
    const saida: BloqueioPosicionado[] = [];
    for (const b of col.bloqueios) {
      const p = pedacoDoBloqueio(b, col.data);
      if (p) saida.push({ b, ...posicaoNaGrade(p, this.faixa()) });
    }
    return saida;
  }

  // O minuto tocado vira a hora (de passo em passo) da faixa visível; sem layout (altura 0) não faz nada
  protected tocar(evento: MouseEvent, col: ColunaDaGrade): void {
    if (!this.podeMarcar()) return;
    const alvo = evento.currentTarget as HTMLElement;
    const caixa = alvo.getBoundingClientRect();
    if (!caixa.height) return;
    const f = this.faixa();
    const bruto = f.inicio + ((evento.clientY - caixa.top) / caixa.height) * (f.fim - f.inicio);
    const passo = this.passoMin() || 30;
    const minuto = Math.min(Math.max(Math.floor(bruto / passo) * passo, f.inicio), f.fim - passo);
    this.tocarNaCelula.emit({ data: col.data, hora: horaDe(minuto), recursoId: col.recursoId });
  }
}
