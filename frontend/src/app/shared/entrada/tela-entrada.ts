import { ChangeDetectionStrategy, Component, input } from '@angular/core';

// TODO(design-system): tela de entrada fora da casca. Fundo, coluna centralizada e cabeçalho de
// página das telas sem topo nem menu (Login, Entrar, Trocar senha, Sem acesso), local até o design
// system ter o layout dele (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-tela-entrada',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './tela-entrada.css',
  template: `
    <main class="tela-entrada">
      <div class="tela-entrada__coluna">
        <header class="otz-cabecalho-pagina">
          <div>
            <h1 class="otz-cabecalho-pagina__titulo">{{ titulo() }}</h1>
            @if (subtitulo()) {
              <p class="otz-cabecalho-pagina__subtitulo">{{ subtitulo() }}</p>
            }
          </div>
        </header>
        <ng-content />
      </div>
    </main>
  `,
})
export class TelaEntrada {
  readonly titulo = input.required<string>();
  readonly subtitulo = input<string>();
}
