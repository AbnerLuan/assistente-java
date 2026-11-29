import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AtendimentoService,
  FiltroAtendimento,
  INTERVALO_ATENDIMENTO_MS,
} from '../atendimento/atendimento.service';
import { nomeDoChat } from '../shared/telefone';
import { ROTULO_DA_SITUACAO, TAG_DA_SITUACAO, situacaoDaConversa } from './rotulos-do-cliente';

interface Filtro {
  rotulo: string;
  estado: FiltroAtendimento['estado'];
}

// Os mesmos rótulos da etiqueta de cada conversa (D4)
const FILTROS: Filtro[] = [
  { rotulo: 'Todas', estado: null },
  { rotulo: ROTULO_DA_SITUACAO.ia, estado: 'ia' },
  { rotulo: ROTULO_DA_SITUACAO.equipe, estado: 'humano' },
  { rotulo: ROTULO_DA_SITUACAO.esperando, estado: 'aguardando' },
  { rotulo: ROTULO_DA_SITUACAO.silenciada, estado: 'silenciada' },
];

// Conversas (spec P, D4): as do próprio cliente, por situação, na língua da dona da clínica. A lista se atualiza sozinha.
@Component({
  selector: 'app-conversas-do-cliente',
  imports: [RouterLink, DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'cliente-larga' },
  styleUrl: './cliente.css',
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Conversas</h1>
    <div class="cliente-chips" role="group" aria-label="Situação da conversa">
      @for (f of filtros; track f.rotulo) {
        <button
          type="button"
          class="otz-chip-filtro cliente-alvo"
          [attr.aria-pressed]="servico.filtro().estado === f.estado"
          (click)="servico.filtrar({ estado: f.estado })"
        >
          {{ f.rotulo }}
        </button>
      }
    </div>
    @if (servico.erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="conversas">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }
    @if (servico.carregando() && !servico.lista().length) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else if (!servico.lista().length && !servico.erro()) {
      <div class="otz-estado" data-vazio>
        <p class="otz-estado__titulo">Nenhuma conversa por aqui</p>
        <p class="otz-estado__texto">As conversas do WhatsApp da clínica aparecem aqui.</p>
      </div>
    }
    <ul class="cliente-lista">
      @for (c of servico.lista(); track c.conversa_id) {
        <li>
          <a
            class="cliente-linha"
            [routerLink]="['/cliente/conversas', c.conversa_id]"
            data-conversa
          >
            <span class="cliente-linha__topo">
              <span class="cliente-linha__nome">{{ nome(c.jid, c.nome) }}</span>
              <span class="otz-tag otz-tag--pequena" [class]="tag(c)" data-situacao>{{
                rotulo(c)
              }}</span>
            </span>
            @if (c.ultima_mensagem) {
              <span class="cliente-linha__previa">{{ c.ultima_mensagem }}</span>
            }
            @if (c.ultima_mensagem_em) {
              <time class="otz-kpi__referencia" [attr.datetime]="c.ultima_mensagem_em">{{
                c.ultima_mensagem_em | date: 'dd/MM HH:mm'
              }}</time>
            }
          </a>
        </li>
      }
    </ul>
    @if (servico.temMais()) {
      <button
        type="button"
        class="otz-botao otz-botao--secundario cliente-alvo"
        [disabled]="servico.carregandoMais()"
        (click)="servico.carregarMais()"
      >
        {{ servico.carregandoMais() ? 'Carregando…' : 'Ver mais conversas' }}
      </button>
    }
  `,
})
export class ConversasPage implements OnInit {
  protected readonly servico = inject(AtendimentoService);
  protected readonly filtros = FILTROS;
  private readonly destroyRef = inject(DestroyRef);

  protected readonly nome = nomeDoChat;
  protected readonly rotulo = (c: Parameters<typeof situacaoDaConversa>[0]) =>
    ROTULO_DA_SITUACAO[situacaoDaConversa(c)];
  protected readonly tag = (c: Parameters<typeof situacaoDaConversa>[0]) =>
    TAG_DA_SITUACAO[situacaoDaConversa(c)];

  ngOnInit(): void {
    this.servico.filtro.set({ numeroId: null, estado: null, busca: '' });
    this.servico.carregar();
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.servico.carregar(true));
  }
}
