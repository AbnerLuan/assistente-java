import { ChangeDetectionStrategy, Component, computed, inject, OnInit, signal } from '@angular/core';
import { NumerosService } from '../numeros/numeros.service';
import { NumerosIgnorados } from './numeros-ignorados';
import { SeletorDeNumero } from './seletor-de-numero';

// Spec G (G3): a lista de números que a IA não responde numa página própria (/cliente/numeros-ignorados), do primeiro número conectado do cliente. A etapa
// "Números ignorados" de Configurar a IA usa o mesmo componente.
@Component({
  selector: 'app-numeros-ignorados-page',
  imports: [NumerosIgnorados, SeletorDeNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Números ignorados</h1>
    <app-seletor-de-numero
      [numeros]="numeros.lista()"
      [valor]="numeroId()"
      idDoCampo="ignorados-numero"
      (escolher)="escolhido.set($event)"
    />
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
  // Spec O, O7: cada número tem a sua lista; o primeiro vale até a pessoa escolher outro
  protected readonly escolhido = signal<number | null>(null);
  protected readonly numeroId = computed(() => {
    const lista = this.numeros.lista();
    const id = this.escolhido();
    return id !== null && lista.some((n) => n.id === id) ? id : (lista[0]?.id ?? null);
  });

  ngOnInit(): void {
    this.numeros.carregar();
  }
}
