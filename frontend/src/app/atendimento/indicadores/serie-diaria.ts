import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { IndicadoresPorDia } from '../../core/api';
import { diaCurto, inteiro } from './formato';

// TODO(design-system): gráfico de barras empilhadas
// Barras empilhadas por dia, nas cores de série do design system em ordem fixa: pela IA
// (--otz-color-chart-1), pelo colaborador (chart-2) e sem resposta (chart-3). O desenho é só visual
// (aria-hidden); os mesmos números estão na tabela alternativa logo abaixo. Acima de DIAS_COM_GAP
// dias a folga entre as barras cai para a espessura de uma borda (90 dias cabem em 360 px), e o
// total em cima de cada barra (rótulo direto) só aparece até DIAS_COM_ROTULO dias.
const DIAS_COM_GAP = 31;
const DIAS_COM_ROTULO = 14;

@Component({
  selector: 'app-serie-diaria',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './serie-diaria.css',
  template: `
    <div class="serie" aria-hidden="true">
      <ol class="serie__barras" [class.serie__barras--densa]="densa()" data-serie>
        @for (b of barras(); track b.dia) {
          <li class="serie__dia" [title]="b.texto">
            @if (b.conversas > 0) {
              <span class="serie__pilha" [style.height]="b.altura">
                @if (rotulada()) {
                  <span class="serie__total otz-num">{{ b.total }}</span>
                }
                @if (b.semResposta > 0) {
                  <span class="serie__parte serie__parte--3" [style.flex-grow]="b.semResposta"></span>
                }
                @if (b.colaborador > 0) {
                  <span class="serie__parte serie__parte--2" [style.flex-grow]="b.colaborador"></span>
                }
                @if (b.ia > 0) {
                  <span class="serie__parte serie__parte--1" [style.flex-grow]="b.ia"></span>
                }
              </span>
            } @else {
              <span class="serie__pilha serie__pilha--zero">
                @if (rotulada()) {
                  <span class="serie__total otz-num">0</span>
                }
              </span>
            }
          </li>
        }
      </ol>
      <div class="serie__eixo">
        <span>{{ inicio() }}</span>
        <span>{{ fim() }}</span>
      </div>
    </div>
    <ul class="serie__legenda" aria-label="Legenda">
      <li><span class="serie__amostra serie__parte--1" aria-hidden="true"></span>Pela IA</li>
      <li><span class="serie__amostra serie__parte--2" aria-hidden="true"></span>Pelo colaborador</li>
      <li><span class="serie__amostra serie__parte--3" aria-hidden="true"></span>Sem resposta</li>
    </ul>
    <details class="otz-acordeao__item">
      <summary class="otz-acordeao__pergunta">
        <i class="pi pi-table" aria-hidden="true"></i>Ver os números em tabela
      </summary>
      <div class="otz-tabela-rolagem">
        <table class="otz-tabela otz-tabela--compacta" data-serie-tabela>
          <caption class="otz-sr-only">{{ rotulo() }}</caption>
          <thead>
            <tr>
              <th scope="col">Dia</th>
              <th scope="col" class="otz-num">Conversas</th>
              <th scope="col" class="otz-num">Pela IA</th>
              <th scope="col" class="otz-num">Pelo colaborador</th>
              <th scope="col" class="otz-num">Sem resposta</th>
            </tr>
          </thead>
          <tbody>
            @for (b of barras(); track b.dia) {
              <tr>
                <th scope="row">{{ b.curto }}</th>
                <td class="otz-num">{{ b.total }}</td>
                <td class="otz-num">{{ inteiro(b.ia) }}</td>
                <td class="otz-num">{{ inteiro(b.colaborador) }}</td>
                <td class="otz-num">{{ inteiro(b.semResposta) }}</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    </details>
  `,
})
export class SerieDiaria {
  readonly dias = input.required<IndicadoresPorDia[]>();
  readonly rotulo = input.required<string>();
  protected readonly inteiro = inteiro;

  protected readonly densa = computed(() => this.dias().length > DIAS_COM_GAP);
  protected readonly rotulada = computed(() => this.dias().length <= DIAS_COM_ROTULO);

  protected readonly barras = computed(() => {
    const dias = this.dias();
    const maior = Math.max(0, ...dias.map((d) => d.conversas));
    return dias.map((d) => {
      // A API pode mandar partes que somam mais que o total: cada uma fica limitada ao que sobra
      const conversas = Math.max(0, d.conversas);
      const ia = Math.max(0, Math.min(d.respondidas_ia, conversas));
      const colaborador = Math.max(0, Math.min(d.respondidas_colaborador, conversas - ia));
      const semResposta = conversas - ia - colaborador;
      const texto = conversas === 1 ? '1 conversa' : `${inteiro(conversas)} conversas`;
      return {
        dia: d.dia,
        curto: diaCurto(d.dia),
        conversas,
        total: inteiro(conversas),
        ia,
        colaborador,
        semResposta,
        altura: maior > 0 ? `${Math.max(2, (conversas / maior) * 100)}%` : '0%',
        texto: `${diaCurto(d.dia)}: ${texto}, ${inteiro(ia)} pela IA, ${inteiro(colaborador)} pelo colaborador, ${inteiro(semResposta)} sem resposta`,
      };
    });
  });

  protected readonly inicio = computed(() => (this.dias()[0] ? diaCurto(this.dias()[0].dia) : ''));
  protected readonly fim = computed(() => {
    const ultimo = this.dias().at(-1);
    return ultimo ? diaCurto(ultimo.dia) : '';
  });
}
