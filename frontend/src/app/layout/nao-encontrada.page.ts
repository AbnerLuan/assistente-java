import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';

// Spec U3, D11 e CAU3.7: endereço que não existe no app. Antes a rota curinga devolvia a tela inicial em silêncio, e quem digitou errado ou seguiu um link velho
// não percebia. O botão leva ao início ("/" decide a tela principal de cada perfil; o painel do cliente passa o dele em data.inicio).
@Component({
  selector: 'app-nao-encontrada-page',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="otz-estado" role="status" data-nao-encontrada>
      <img class="otz-estado__ilustracao" src="otz/ilustracoes/search.svg" alt="" />
      <h1 class="otz-estado__titulo">Página não encontrada</h1>
      <p class="otz-estado__texto">O endereço que você abriu não existe neste painel. Ele pode ter mudado ou ter sido digitado errado.</p>
      <a class="otz-botao" [routerLink]="inicio" data-ir-para-o-inicio>
        <i class="pi pi-home" aria-hidden="true"></i>Ir para o início
      </a>
    </div>
  `,
})
export class NaoEncontradaPage {
  protected readonly inicio: string = inject(ActivatedRoute).snapshot.data['inicio'] ?? '/';
}
