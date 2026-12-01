import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { mensagemErro } from '../shared/erro';
import { CobrancaDaEquipeService, LinhaDaPrevia } from './cobranca.service';

// Spec A, D5: a prévia da régua. As assinaturas cujo estado calculado hoje difere do gravado (o que a régua faria agora), sem gravar nada, em qualquer modo.
@Component({
  selector: 'app-previa-da-regua-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <header class="otz-cabecalho-pagina">
      <!-- Spec U5, U27 (CAU5.27.7): a explicação embaixo do título, não solta no canto direito do cabeçalho -->
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Prévia dos avisos de cobrança</h1>
        <p class="otz-cabecalho-pagina__subtitulo">O que os avisos de cobrança mudariam hoje; nada é gravado.</p>
      </div>
    </header>
    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
    }
    @if (linhas(); as l) {
      @if (l.length) {
        <ul data-previa>
          @for (x of l; track x.assinatura_id) {
            <li>
              <a [routerLink]="['/equipe/clientes', x.cliente_id, 'cobranca']">Cliente {{ x.cliente_id }}</a>
              · {{ x.de }} → {{ x.para }} · {{ x.dias_de_atraso }} dia(s) de atraso
            </li>
          }
        </ul>
      } @else {
        <p data-vazia>Nenhuma mudança hoje.</p>
      }
    }
  `,
})
export class PreviaDaReguaPage {
  protected readonly linhas = signal<LinhaDaPrevia[] | null>(null);
  protected readonly erro = signal('');

  constructor() {
    inject(CobrancaDaEquipeService)
      .previa()
      .subscribe({
        next: (l) => this.linhas.set(l),
        error: (e: unknown) => this.erro.set(mensagemErro(e, 'Não foi possível ler a prévia.')),
      });
  }
}
