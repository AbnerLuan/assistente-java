import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { DadosCadastraisService } from './dados-cadastrais.service';
import { DadosDeCobranca } from './dados-de-cobranca';
import { DadosDoNegocio } from './dados-do-negocio';
import { DadosDoResponsavel } from './dados-do-responsavel';

// Minha conta: os três blocos dos dados cadastrais (spec D, D2.1). Quem não é o responsável da conta (usuário convidado) recebe da API só o nome do negócio e vê só "Dados do negócio";
// no "Ver como" a ficha vem toda, mas sem "Editar".
@Component({
  selector: 'app-dados-cadastrais-blocos',
  imports: [DadosDoNegocio, DadosDoResponsavel, DadosDeCobranca],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    @if (servico.visao()) {
      <app-dados-do-negocio />
      @if (servico.completa()) {
        <app-dados-do-responsavel />
        <app-dados-de-cobranca />
      }
    } @else if (servico.falhou()) {
      <section class="cliente-secao" aria-labelledby="secao-dados-falhou" data-secao="dados-indisponiveis">
        <h2 class="cliente-secao__titulo" id="secao-dados-falhou">Dados do negócio</h2>
        <div class="otz-card">
          <p class="otz-kpi__referencia" data-dados-indisponiveis>
            Não foi possível ler os dados agora. Tente de novo em instantes.
          </p>
        </div>
      </section>
    }
  `,
})
export class DadosCadastraisBlocos {
  protected readonly servico = inject(DadosCadastraisService);

  constructor() {
    this.servico.carregar();
  }
}
