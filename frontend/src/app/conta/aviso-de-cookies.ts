import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { MedicaoService } from '../core/medicao.service';

// Spec medicao-do-cadastro (D3): o aviso de cookies do pixel da Meta. Só aparece com o pixel ligado no servidor e sem escolha feita; nada da Meta carrega antes do "Aceitar".
@Component({
  selector: 'app-aviso-de-cookies',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    .cookies {
      position: fixed;
      left: var(--dr-esp-3);
      right: var(--dr-esp-3);
      bottom: var(--dr-esp-3);
      z-index: 50;
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--dr-esp-3);
      max-width: 640px;
      margin: 0 auto;
      padding: var(--dr-esp-3) var(--dr-esp-4);
      background: var(--dr-petroleo);
      color: #fff;
      border-radius: var(--dr-raio-bloco);
      font-size: var(--dr-tx-14);
      line-height: var(--dr-lh-20);
    }
    .cookies p {
      flex: 1 1 260px;
      margin: 0;
    }
    .cookies a {
      color: inherit;
      text-decoration: underline;
    }
    .cookies__botoes {
      display: flex;
      gap: var(--dr-esp-2);
    }
  `,
  template: `
    @if (medicao.avisoVisivel()) {
      <div class="cookies" role="region" aria-label="Aviso de cookies" data-aviso-cookies>
        <p>
          Usamos o pixel da Meta para medir os anúncios, só se você permitir. Sem isso, nada da Meta é carregado.
          <a routerLink="/termos/privacidade" target="_blank" rel="noopener">Política de privacidade</a>.
        </p>
        <div class="cookies__botoes">
          <button class="dr-botao dr-botao--contorno" type="button" (click)="medicao.escolher('recusar')" data-recusar-cookies>Recusar</button>
          <button class="dr-botao" type="button" (click)="medicao.escolher('aceitar')" data-aceitar-cookies>Aceitar</button>
        </div>
      </div>
    }
  `,
})
export class AvisoDeCookies {
  protected readonly medicao = inject(MedicaoService);
}
