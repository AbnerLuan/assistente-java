import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { AjudaService } from './ajuda.service';
import { PainelDoClienteService } from './painel-do-cliente.service';

// Ajuda (spec P, P3, D13): vídeos curtos e textos, de um arquivo empacotado com o front (sem backend). O vídeo abre em nova aba; nenhum iframe de terceiro no painel.
@Component({
  selector: 'app-ajuda-do-cliente',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Ajuda</h1>
    @for (t of ajuda.topicos(); track t.id) {
      <section class="otz-card" [attr.aria-labelledby]="'ajuda-' + t.id" data-topico>
        <h2 class="otz-secao__titulo" [id]="'ajuda-' + t.id">{{ t.titulo }}</h2>
        <p>{{ t.texto }}</p>
        @if (t.video) {
          <a
            class="otz-botao otz-botao--secundario cliente-alvo"
            [href]="t.video"
            target="_blank"
            rel="noopener noreferrer"
            data-video
            ><i class="pi pi-play" aria-hidden="true"></i>Assistir ao vídeo</a
          >
        }
      </section>
    } @empty {
      @if (ajuda.carregado()) {
        <p class="otz-kpi__referencia" data-sem-ajuda>
          A ajuda não está disponível agora. Fale com a gente.
        </p>
      }
    }
    @if (painel.painel()?.suporte; as s) {
      <section class="otz-card" aria-labelledby="ajuda-suporte" data-suporte>
        <h2 class="otz-secao__titulo" id="ajuda-suporte">Ainda com dúvida?</h2>
        <p>Fale com a gente pelo WhatsApp.</p>
        <a class="otz-botao cliente-alvo" [href]="s.link" target="_blank" rel="noopener noreferrer"
          ><i class="pi pi-whatsapp" aria-hidden="true"></i>Fale com a gente</a
        >
      </section>
    }
  `,
})
export class AjudaPage {
  protected readonly ajuda = inject(AjudaService);
  protected readonly painel = inject(PainelDoClienteService);

  constructor() {
    this.ajuda.carregar();
  }
}
