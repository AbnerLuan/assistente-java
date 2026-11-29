import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MarcaService } from '../core/marca.service';
import { MolduraDeEntrada } from '../shared/entrada/moldura-de-entrada';
import { NaoEncontradaPage } from './nao-encontrada.page';

// Spec Z, E14: a "Página não encontrada" de quem está sem sessão. No ATENDIMENTO sai na moldura da marca (cabeçalho curto com o logo) e o botão leva ao login (a raiz,
// sem sessão, é o login); no PESSOAL (sem a marca) fica a tela de sempre dos cascos.
@Component({
  selector: 'app-nao-encontrada-publica-page',
  imports: [RouterLink, MolduraDeEntrada, NaoEncontradaPage],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (marca.perfil() === 'ATENDIMENTO') {
      <app-moldura-de-entrada>
        <div class="dr-cabecalho" role="status" data-nao-encontrada>
          <h1 class="dr-titulo">Página não encontrada</h1>
          <p class="dr-subtitulo">O endereço que você abriu não existe. Ele pode ter mudado ou ter sido digitado errado.</p>
        </div>
        <a class="dr-botao" routerLink="/login" data-ir-para-o-inicio>Ir para o início</a>
      </app-moldura-de-entrada>
    } @else {
      <app-nao-encontrada-page />
    }
  `,
})
export class NaoEncontradaPublicaPage {
  protected readonly marca = inject(MarcaService);
}
