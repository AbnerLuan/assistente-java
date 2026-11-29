import { ChangeDetectionStrategy, Component, OnInit, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { TEXTO_MINIMO } from './texto-minimo';
import { RouterLink } from '@angular/router';
import { AguardandoService } from '../atendimento/aguardando.service';
import { nomeDoChat } from '../shared/telefone';
import { motivoDaFila, motivoEhAutomatico } from './rotulos-do-cliente';

// Esperando você (spec P, D4): quem a IA passou para a equipe e ninguém respondeu, com o tempo de espera. Abrir a conversa é a única ação.
@Component({
  selector: 'app-esperando-do-cliente',
  imports: [RouterLink, DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './cliente.css',
  styles: TEXTO_MINIMO,
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Esperando você</h1>
    <p class="otz-kpi__referencia" data-subtitulo>
      Clientes que a IA passou para a equipe e ainda não tiveram resposta.
    </p>
    @if (fila.erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="fila">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }
    @if (fila.carregando() && !fila.lista().length) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else if (!fila.lista().length && !fila.erro()) {
      <div class="otz-estado" data-vazio>
        <i class="pi pi-check-circle" aria-hidden="true" data-icone-em-dia></i>
        <p class="otz-estado__titulo">Ninguém esperando por você</p>
        <p class="otz-estado__texto">
          Quando a IA passar uma conversa para a sua equipe, ela aparece aqui.
        </p>
      </div>
    }
    <ul class="cliente-lista">
      @for (c of fila.lista(); track c.conversa_id) {
        <li>
          <a class="cliente-linha" [routerLink]="['/cliente/conversas', c.conversa_id]" data-espera>
            <span class="cliente-linha__topo">
              <span class="cliente-linha__nome">{{ nome(c.telefone, c.nome) }}</span>
              <span class="otz-tag otz-tag--externo otz-tag--pequena"
                ><i class="pi pi-clock" aria-hidden="true"></i>desde
                {{ c.desde | date: 'dd/MM HH:mm' }}</span
              >
            </span>
            <span class="cliente-linha__previa"
              >{{ quemPassou(c.motivo) }}: {{ motivo(c.motivo) }}</span
            >
            @if (c.ultima_mensagem) {
              <span class="cliente-linha__previa">“{{ c.ultima_mensagem }}”</span>
            }
          </a>
        </li>
      }
    </ul>
  `,
})
export class EsperandoPage implements OnInit {
  protected readonly fila = inject(AguardandoService);
  protected readonly motivo = motivoDaFila;

  // "A IA passou" só quando o motivo é um dos automáticos do sistema; o resto (a equipe, o motivo livre, sem motivo) é só "Passou"
  protected quemPassou(motivo: string | null): string {
    return motivoEhAutomatico(motivo) ? 'A IA passou para a equipe' : 'Passou para a equipe';
  }

  ngOnInit(): void {
    this.fila.carregar();
  }

  // O telefone vem só com dígitos (ou o identificador cru, se o contato não tem telefone): a tela mostra o nome, ou o telefone formatado
  protected nome(telefone: string, apelido: string | null): string {
    return nomeDoChat(/^\d+$/.test(telefone) ? `${telefone}@s.whatsapp.net` : telefone, apelido);
  }
}
