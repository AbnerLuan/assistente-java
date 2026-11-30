import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

// Spec O, O2: as abas da ficha do cliente (as próximas entregas da O acrescentam as suas aqui; a O4 trouxe Conversas e Indicadores; a O3, WhatsApp e IA; a O5, Envio em massa; a O6, Técnico). Cada aba é uma rota filha do cliente.
@Component({
  selector: 'app-abas-da-ficha',
  imports: [RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    nav {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
    }
  `,
  template: `
    <nav aria-label="Abas da ficha do cliente" data-abas-da-ficha>
      <a class="otz-botao otz-botao--secundario" data-aba="resumo" [routerLink]="['/equipe/clientes', clienteId()]"
        routerLinkActive="otz-botao--ativo" [routerLinkActiveOptions]="{ exact: true }" ariaCurrentWhenActive="page">Resumo</a>
      <a class="otz-botao otz-botao--secundario" data-aba="qualidade-da-ia" [routerLink]="['/equipe/clientes', clienteId(), 'qualidade-da-ia']"
        routerLinkActive="otz-botao--ativo" ariaCurrentWhenActive="page">Qualidade da IA</a>
      <a class="otz-botao otz-botao--secundario" data-aba="conversas" [routerLink]="['/equipe/clientes', clienteId(), 'conversas']"
        routerLinkActive="otz-botao--ativo" ariaCurrentWhenActive="page">Conversas</a>
      <a class="otz-botao otz-botao--secundario" data-aba="indicadores" [routerLink]="['/equipe/clientes', clienteId(), 'indicadores']"
        routerLinkActive="otz-botao--ativo" ariaCurrentWhenActive="page">Indicadores</a>
      <a class="otz-botao otz-botao--secundario" data-aba="whatsapp-e-ia" [routerLink]="['/equipe/clientes', clienteId(), 'whatsapp-e-ia']"
        routerLinkActive="otz-botao--ativo" ariaCurrentWhenActive="page">WhatsApp e IA</a>
      <a class="otz-botao otz-botao--secundario" data-aba="envio-em-massa" [routerLink]="['/equipe/clientes', clienteId(), 'envio-em-massa']"
        routerLinkActive="otz-botao--ativo" ariaCurrentWhenActive="page">Envio em massa</a>
      <a class="otz-botao otz-botao--secundario" data-aba="tecnico" [routerLink]="['/equipe/clientes', clienteId(), 'tecnico']"
        routerLinkActive="otz-botao--ativo" ariaCurrentWhenActive="page">Técnico</a>
    </nav>
  `,
})
export class AbasDaFicha {
  readonly clienteId = input.required<number>();
}
