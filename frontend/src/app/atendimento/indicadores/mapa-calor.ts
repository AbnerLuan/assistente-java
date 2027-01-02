import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { DIAS_CURTOS, DIAS_DA_SEMANA, inteiro } from './formato';

const HORAS = Array.from({ length: 24 }, (_, h) => h);

// Opacidade da célula mais fraca com valor; a mais forte é a cor cheia.
const OPACIDADE_MINIMA = 0.12;
// Degraus da legenda, do mais fraco ao mais forte
const DEGRAUS = [0.25, 0.5, 0.75, 1];

// TODO(design-system): mapa de calor
// Dia da semana × hora (7 × 24). A intensidade é uma escala de opacidade sobre
// --otz-color-chart-1 (sem cor literal); célula sem mensagem fica no fundo sutil. O desenho é só
// visual (aria-hidden, com o valor no title de cada célula); os números estão na tabela alternativa.
@Component({
  selector: 'app-mapa-calor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './mapa-calor.css',
  template: `
    @if (rolagemAcessivel()) {
      <p class="mapa__dica" data-mapa-dica>Arraste para o lado para ver todas as horas.</p>
    }
    <div
      class="otz-tabela-rolagem"
      [attr.tabindex]="rolagemAcessivel() ? 0 : null"
      [attr.role]="rolagemAcessivel() ? 'region' : null"
      [attr.aria-label]="rolagemAcessivel() ? 'Mapa de horas: role para o lado. Os números estão na tabela abaixo.' : null"
      [attr.data-mapa-rolagem]="rolagemAcessivel() ? '' : null"
    >
      <div class="mapa" aria-hidden="true" data-mapa-visual>
        <span></span>
        @for (h of horas; track h) {
          <span class="mapa__hora">{{ h % 3 === 0 ? h + 'h' : '' }}</span>
        }
        @for (linha of linhas(); track linha.dia) {
          <span class="mapa__dia">{{ linha.curto }}</span>
          @for (c of linha.celulas; track c.hora) {
            <span class="mapa__celula" [title]="c.texto">
              @if (c.opacidade) {
                <span class="mapa__intensidade" [style.opacity]="c.opacidade"></span>
              }
            </span>
          }
        }
      </div>
    </div>
    <div class="mapa__legenda" aria-hidden="true">
      <span>0</span>
      <span class="mapa__celula mapa__amostra"></span>
      @for (o of degraus; track o) {
        <span class="mapa__celula mapa__amostra"><span class="mapa__intensidade" [style.opacity]="o"></span></span>
      }
      <span>{{ maiorTexto() }} {{ maior() === 1 ? 'mensagem' : 'mensagens' }}</span>
    </div>
    <details class="otz-acordeao__item">
      <summary class="otz-acordeao__pergunta">
        <i class="pi pi-table" aria-hidden="true"></i>Ver os números em tabela
      </summary>
      <div
        class="otz-tabela-rolagem"
        [attr.tabindex]="rolagemAcessivel() ? 0 : null"
        [attr.role]="rolagemAcessivel() ? 'region' : null"
        [attr.aria-label]="rolagemAcessivel() ? 'Tabela de mensagens por hora' : null"
      >
        <table class="otz-tabela otz-tabela--compacta" data-mapa>
          <caption class="otz-sr-only">{{ rotulo() }}</caption>
          <thead>
            <tr>
              <th scope="col">Dia</th>
              @for (h of horas; track h) {
                <th scope="col" class="otz-num">{{ h }}h</th>
              }
            </tr>
          </thead>
          <tbody>
            @for (linha of linhas(); track linha.dia) {
              <tr>
                <th scope="row" class="mapa__nome-dia">{{ linha.dia }}</th>
                @for (c of linha.celulas; track c.hora) {
                  <td class="otz-num">{{ c.valorTexto }}</td>
                }
              </tr>
            }
          </tbody>
        </table>
      </div>
    </details>
  `,
})
export class MapaCalor {
  // [dia da semana: 0 = segunda][hora 0..23]
  readonly mapa = input.required<number[][]>();
  readonly rotulo = input.required<string>();
  // Portal do cliente (spec UXC1): rolagem com foco pelo teclado, nome e aviso no celular; a operação não muda
  readonly rolagemAcessivel = input(false);
  protected readonly horas = HORAS;
  protected readonly degraus = DEGRAUS;

  protected readonly maior = computed(() => {
    const valores = (this.mapa() ?? []).flat().filter((v) => Number.isFinite(v));
    return Math.max(0, ...valores);
  });
  protected readonly maiorTexto = computed(() => inteiro(this.maior()));

  protected readonly linhas = computed(() => {
    const mapa = this.mapa() ?? [];
    const maior = this.maior();
    return DIAS_DA_SEMANA.map((dia, i) => ({
      dia,
      curto: DIAS_CURTOS[i],
      celulas: HORAS.map((hora) => {
        const bruto = mapa[i]?.[hora];
        const valor = Number.isFinite(bruto) && bruto > 0 ? bruto : 0;
        const opacidade = valor && maior ? OPACIDADE_MINIMA + (valor / maior) * (1 - OPACIDADE_MINIMA) : 0;
        return {
          hora,
          valor,
          valorTexto: inteiro(valor),
          opacidade: opacidade ? Math.round(opacidade * 100) / 100 : 0,
          texto: `${dia}, ${hora}h: ${inteiro(valor)} ${valor === 1 ? 'mensagem' : 'mensagens'}`,
        };
      }),
    }));
  });
}
