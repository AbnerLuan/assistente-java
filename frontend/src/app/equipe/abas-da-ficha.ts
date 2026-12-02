import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';

// Spec O, O2: as abas da ficha do cliente (as próximas entregas da O acrescentam as suas aqui; a O4 trouxe Conversas e Indicadores; a O3, WhatsApp e IA; a O5, Envio em massa; a O6, Técnico). Cada aba é uma rota filha do cliente.
@Component({
  selector: 'app-abas-da-ficha',
  imports: [RouterLink, RouterLinkActive],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // Spec U5, U26 (CAU5.26.1): as abas no desenho do design system (otz-abas); a aberta fica marcada (indicador e cor) e leva aria-current="page". Antes eram sete botões iguais:
  // a classe otz-botao--ativo nunca existiu no CSS. No celular a fila rola na horizontal em vez de quebrar em linhas.
  styles: `
    .otz-abas__aba {
      display: inline-flex;
      align-items: center;
      white-space: nowrap;
      text-decoration: none;
    }
    .otz-abas__aba[aria-current='page'] {
      border-color: var(--otz-tabs-indicator);
      color: var(--otz-tabs-text-active);
    }
  `,
  template: `
    <nav class="otz-abas" aria-label="Abas da ficha do cliente" data-abas-da-ficha>
      <a class="otz-abas__aba" data-aba="resumo" [routerLink]="['/equipe/clientes', clienteId()]"
        routerLinkActive [routerLinkActiveOptions]="{ exact: true }" ariaCurrentWhenActive="page">Resumo</a>
      <a class="otz-abas__aba" data-aba="qualidade-da-ia" [routerLink]="['/equipe/clientes', clienteId(), 'qualidade-da-ia']"
        routerLinkActive ariaCurrentWhenActive="page">Qualidade da IA</a>
      <a class="otz-abas__aba" data-aba="conversas" [routerLink]="['/equipe/clientes', clienteId(), 'conversas']"
        routerLinkActive ariaCurrentWhenActive="page">Conversas</a>
      <a class="otz-abas__aba" data-aba="indicadores" [routerLink]="['/equipe/clientes', clienteId(), 'indicadores']"
        routerLinkActive ariaCurrentWhenActive="page">Indicadores</a>
      <a class="otz-abas__aba" data-aba="whatsapp-e-ia" [routerLink]="['/equipe/clientes', clienteId(), 'whatsapp-e-ia']"
        routerLinkActive ariaCurrentWhenActive="page">WhatsApp e IA</a>
      <a class="otz-abas__aba" data-aba="agenda" [routerLink]="['/equipe/clientes', clienteId(), 'agenda']"
        routerLinkActive ariaCurrentWhenActive="page">Agenda</a>
      <a class="otz-abas__aba" data-aba="envio-em-massa" [routerLink]="['/equipe/clientes', clienteId(), 'envio-em-massa']"
        routerLinkActive ariaCurrentWhenActive="page">Envio em massa</a>
      <a class="otz-abas__aba" data-aba="tecnico" [routerLink]="['/equipe/clientes', clienteId(), 'tecnico']"
        routerLinkActive ariaCurrentWhenActive="page">Técnico</a>
    </nav>
  `,
})
export class AbasDaFicha {
  readonly clienteId = input.required<number>();
}
