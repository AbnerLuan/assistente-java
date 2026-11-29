import { ChangeDetectionStrategy, Component, computed, inject, OnInit } from '@angular/core';
import { NumerosService } from '../numeros/numeros.service';
import { NumerosIgnorados } from './numeros-ignorados';

// Spec G (G3): a lista de números que a IA não responde numa página própria (/cliente/numeros-ignorados), do primeiro número conectado do cliente. A etapa
// "Números ignorados" de Configurar a IA usa o mesmo componente.
@Component({
  selector: 'app-numeros-ignorados-page',
  imports: [NumerosIgnorados],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Números ignorados</h1>
    @if (numeroId(); as id) {
      <app-numeros-ignorados [numeroId]="id" />
    } @else if (!numeros.carregando()) {
      <div class="otz-estado" data-sem-numero>
        <p class="otz-estado__texto">
          Conecte o seu WhatsApp para montar a lista de números que a IA não responde.
        </p>
      </div>
    }
  `,
})
export class NumerosIgnoradosPage implements OnInit {
  protected readonly numeros = inject(NumerosService);
  protected readonly numeroId = computed(() => this.numeros.lista()[0]?.id ?? null);

  ngOnInit(): void {
    this.numeros.carregar();
  }
}
