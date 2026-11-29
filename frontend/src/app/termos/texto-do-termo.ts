import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Bloco } from './markdown-de-termos';

// Q3, M1: o texto de um documento desenhado a partir dos blocos do conversor (nunca como HTML), igual na leitura pública
// e no painel. Sem rolagem própria: o texto corre na página. Cores herdadas de quem o contém (vale nos três temas do painel).
@Component({
  selector: 'app-texto-do-termo',
  imports: [RouterLink, NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'termo__texto', 'data-texto': '' },
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--dr-esp-3, 0.75rem);
      min-width: 0;
      overflow-wrap: anywhere;
    }
    h2,
    h3,
    p,
    ul,
    blockquote {
      margin: 0;
    }
    h2,
    h3 {
      font-family: var(--dr-fonte-titulo, inherit);
      color: inherit;
    }
    ul {
      padding-left: var(--dr-esp-5, 1.5rem);
    }
    blockquote {
      padding: var(--dr-esp-3, 0.75rem) var(--dr-esp-4, 1rem);
      border-left: 4px solid var(--dr-coral-700, currentColor);
      background: color-mix(in srgb, currentColor 8%, transparent);
    }
    /* Sem rolagem própria (Q3, M1): a tabela usa a largura da página e as células quebram a linha */
    .termo__tabela {
      max-width: 100%;
    }
    table {
      width: 100%;
      border-collapse: collapse;
      font-size: 0.9em;
    }
    th,
    td {
      padding: var(--dr-esp-2, 0.5rem) var(--dr-esp-3, 0.75rem);
      border: 1px solid color-mix(in srgb, currentColor 45%, transparent);
      text-align: left;
      vertical-align: top;
      overflow-wrap: break-word;
      min-width: 0;
    }
    th {
      background: color-mix(in srgb, currentColor 8%, transparent);
    }
    hr {
      width: 100%;
      border: 0;
      border-top: 1px solid color-mix(in srgb, currentColor 45%, transparent);
    }
  `,
  template: `
    @for (b of blocos(); track $index) {
      @switch (b.tipo) {
        @case ('titulo') {
          @if (b.nivel === 3) {
            <h3>
              <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: b.trechos }" />
            </h3>
          } @else {
            <h2 [attr.id]="'secao-' + $index" tabindex="-1">
              <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: b.trechos }" />
            </h2>
          }
        }
        @case ('paragrafo') {
          <p>
            <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: b.trechos }" />
          </p>
        }
        @case ('lista') {
          <ul>
            @for (item of b.itens; track $index) {
              <li>
                <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: item }" />
              </li>
            }
          </ul>
        }
        @case ('citacao') {
          <blockquote>
            @for (l of b.linhas; track $index) {
              <p>
                <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: l }" />
              </p>
            }
          </blockquote>
        }
        @case ('tabela') {
          <div class="termo__tabela" data-tabela>
            <table>
              <thead>
                <tr>
                  @for (c of b.cabecalho; track $index) {
                    <th scope="col">
                      <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: c }" />
                    </th>
                  }
                </tr>
              </thead>
              <tbody>
                @for (l of b.linhas; track $index) {
                  <tr>
                    @for (c of l; track $index) {
                      <td>
                        <ng-container [ngTemplateOutlet]="inline" [ngTemplateOutletContext]="{ t: c }" />
                      </td>
                    }
                  </tr>
                }
              </tbody>
            </table>
          </div>
        }
        @case ('linha') {
          <hr />
        }
      }
    }
    <!-- Cada trecho dentro de um elemento: o espaço do template fica em nós só de espaço, que o Angular descarta
         (texto solto levava o espaço junto e saía "Ltda ," depois do negrito) -->
    <ng-template #inline let-t="t">
      @for (x of t; track $index) {
        @switch (x.tipo) {
          @case ('negrito') {
            <strong>{{ x.texto }}</strong>
          }
          @case ('italico') {
            <em>{{ x.texto }}</em>
          }
          @case ('link') {
            @if (x.interno) {
              <a [routerLink]="x.href">{{ x.texto }}</a>
            } @else {
              <a [href]="x.href" rel="noopener" target="_blank">{{ x.texto }}</a>
            }
          }
          @default {
            <ng-container>{{ x.texto }}</ng-container>
          }
        }
      }
    </ng-template>
  `,
})
export class TextoDoTermo {
  readonly blocos = input.required<Bloco[]>();
}
