import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { rotuloDoNicho } from '../shared/formatos-da-equipe';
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
      <p class="otz-campo__ajuda">
        O cliente já foi aprovado, mas a IA dele ainda não tem o modelo do nicho. Abra a configuração da IA do cliente e deixe as instruções com o modelo e os serviços e
        preços que ele mandou no cadastro.
      </p>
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

  protected titulo(): string {
    return `Aplicar o modelo de ${rotuloDoNicho(this.nicho() ?? 'estetica').toLowerCase()} e colar os serviços`;
  }
}
