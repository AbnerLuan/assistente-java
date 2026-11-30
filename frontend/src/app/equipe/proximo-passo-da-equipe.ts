import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { rotuloDoNicho } from '../shared/formatos-da-equipe';
import { ProximoPassoDaEquipe as CodigoDoPasso } from '../core/api';
import { VerComoService } from './ver-como.service';

// Spec K1, G4: depois de aprovar, o que a equipe ainda faz por conta própria. O botão abre o "Ver como" do cliente já na tela Configurar a IA (é lá que se aplicam as instruções);
// o aviso some quando o servidor deixa de mandar o passo (o modelo do nicho foi aplicado a um número do cliente).
@Component({
  selector: 'app-proximo-passo-da-equipe',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="otz-card" aria-labelledby="proximo-passo" data-proximo-passo>
      <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="proximo-passo">Próximo passo da equipe</h2></div>
      <p data-passo-titulo>{{ titulo() }}</p>
      <p class="otz-campo__ajuda" data-passo-ajuda>{{ ajuda() }}</p>
      @if (verComo.erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-passo>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      <div class="otz-secao__acoes">
        <button type="button" class="otz-botao" data-abrir-configuracao [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId(), 'configurar')">
          Abrir a configuração da IA
        </button>
        @if (comLinkDasRespostas()) {
          <a class="otz-botao otz-botao--secundario" data-ver-respostas [routerLink]="['/equipe/cadastros', clienteId()]">Respostas do cadastro</a>
        }
      </div>
    </section>
  `,
})
export class ProximoPassoDaEquipe {
  protected readonly verComo = inject(VerComoService);
  readonly clienteId = input.required<number>();
  readonly nicho = input<string | null>(null);
  readonly comLinkDasRespostas = input(false);
  // U13: o código que o servidor manda; sem ele vale o primeiro passo
  readonly passo = input<CodigoDoPasso>('aplicar_modelo');

  protected titulo(): string {
    if (this.passo() === 'preencher_servicos') return 'Preencher "Serviços e preços"';
    return `Aplicar o modelo de ${rotuloDoNicho(this.nicho() ?? 'estetica').toLowerCase()} e colar os serviços`;
  }

  protected ajuda(): string {
    if (this.passo() === 'preencher_servicos') {
      return 'O modelo do nicho já está no número do cliente, mas a base ainda não tem "Serviços e preços": sem isso a IA não responde. Abra a configuração da IA do cliente e escreva os serviços e preços que ele mandou no cadastro.';
    }
    return 'O cliente já foi aprovado, mas a IA dele ainda não tem o modelo do nicho. Abra a configuração da IA do cliente e deixe as instruções com o modelo e os serviços e preços que ele mandou no cadastro.';
  }
}
