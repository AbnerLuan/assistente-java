import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { SeletorDeNumero } from './seletor-de-numero';
import { NumerosService } from '../numeros/numeros.service';
import { TEXTO_MINIMO } from './texto-minimo';
import { RouterLink } from '@angular/router';
import { interval } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AtendimentoService,
  FiltroAtendimento,
  INTERVALO_ATENDIMENTO_MS,
} from '../atendimento/atendimento.service';
import { ConversaAtendimento } from '../core/api';
import { nomeDoChat } from '../shared/telefone';
import {
  ROTULO_DA_SITUACAO,
  ROTULO_IA_DESLIGADA,
  seloDaConversa,
  situacaoDaConversa,
} from './rotulos-do-cliente';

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

// O filtro do servidor (estado) e a situação que a lista mostra
// ("Com a equipe" no servidor inclui quem espera)
const CHAVE_DO_FILTRO: Record<string, string[]> = {
  ia: ['ia'],
  humano: ['equipe', 'esperando'],
  aguardando: ['esperando'],
  silenciada: ['silenciada'],
};

// Conversas (spec P, D4): as do próprio cliente, por situação, na língua do dono do negócio. A lista se atualiza sozinha.
@Component({
  selector: 'app-conversas-do-cliente',
  imports: [RouterLink, DatePipe, SeletorDeNumero],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { class: 'cliente-larga' },
  styleUrl: './cliente.css',
  // As duas etiquetas da linha (IA desligada e a situação) ficam juntas e quebram sem estourar a largura (o cliente.css está no teto do orçamento)
  styles: [
    TEXTO_MINIMO,
    '.cliente-linha__tags { display: inline-flex; flex-wrap: wrap; gap: var(--otz-space-2xs); }',
  ],
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Conversas</h1>
    <app-seletor-de-numero
      [numeros]="numeros.lista()"
      [valor]="servico.filtro().numeroId"
      [comTodos]="true"
      idDoCampo="conversas-numero"
      (escolher)="escolherNumero($event)"
    />
    @if (mostrarFiltros()) {
    <div class="cliente-chips" role="group" aria-label="Situação da conversa">
      @for (f of filtros; track f.rotulo) {
        <button
          type="button"
          class="otz-chip-filtro cliente-alvo"
          [attr.aria-pressed]="servico.filtro().estado === f.estado"
          (click)="servico.filtrar({ estado: f.estado })"
        >
          {{ f.rotulo }}
          @if (contador(f); as n) {
            <span data-contador>{{ n }}</span>
          }
        </button>
      }
    </div>
    }
    @if (servico.erro(); as e) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro="conversas">
        <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
      </div>
    }
    @if (servico.carregando() && !servico.lista().length) {
      <div class="otz-estado" aria-busy="true"><p class="otz-estado__texto">Carregando…</p></div>
    } @else if (!servico.lista().length && !servico.erro()) {
      <div class="otz-estado" data-vazio>
        @if (semWhatsapp()) {
          <p class="otz-estado__titulo">Nenhuma conversa por aqui</p>
          <p class="otz-estado__texto" data-sem-whatsapp>
            Conecte o seu WhatsApp para as conversas aparecerem aqui.
          </p>
          @if (painel.temNoMenu('whatsapp')) {
            <a class="otz-botao cliente-alvo" routerLink="/cliente/whatsapp" data-conectar-whatsapp
              >Conectar WhatsApp</a
            >
          }
        } @else if (filtroAtivo()) {
          <p class="otz-estado__titulo">Nenhuma conversa neste filtro</p>
          <p class="otz-estado__texto">Escolha outro filtro para ver as demais.</p>
        } @else {
          <p class="otz-estado__titulo">Tudo certo</p>
          <p class="otz-estado__texto" data-tudo-certo>
            Assim que um cliente escrever, a conversa aparece aqui.
          </p>
        }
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
              <span class="cliente-linha__tags">
                @if (c.ia_desligada) {
                  <span class="otz-tag otz-tag--pequena otz-tag--neutra" data-ia-desligada>{{
                    iaDesligada
                  }}</span>
                }
                <span class="otz-tag otz-tag--pequena" [class]="tag(c)" data-situacao>{{
                  rotulo(c)
                }}</span>
              </span>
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
  protected readonly painel = inject(PainelDoClienteService);
  protected readonly numeros = inject(NumerosService);

  // Os números por situação vêm da última lista de "Todas" (a API não tem contagem): com filtro ativo, o filtro mostra o que a lista tem
  private readonly contagem = signal<Record<string, number> | null>(null);
  protected readonly filtroAtivo = computed(() => this.servico.filtro().estado !== null);
  // Os filtros só aparecem com conversas (ou com um filtro ativo, para dar o caminho de volta)
  protected readonly mostrarFiltros = computed(
    () => this.servico.lista().length > 0 || this.filtroAtivo() || !!this.servico.erro(),
  );
  // Sem número conectado (lista lida, nenhum conectado): o vazio manda conectar. Sem o item "Meu WhatsApp" no menu (recepção)
  // a pessoa não vê os números, e com erro na leitura não se sabe: nos dois casos o vazio é o neutro.
  protected readonly semWhatsapp = computed(
    () =>
      this.painel.temNoMenu('whatsapp') &&
      !this.numeros.carregando() &&
      !this.numeros.erro() &&
      !this.numeros.lista().some((n) => n.status === 'conectado'),
  );

  constructor() {
    effect(() => {
      if (this.servico.filtro().estado !== null) return;
      const lista = this.servico.lista();
      const c: Record<string, number> = { todas: lista.length };
      for (const x of lista) {
        const k = situacaoDaConversa(x);
        c[k] = (c[k] ?? 0) + 1;
      }
      this.contagem.set(c);
    });
  }

  // Spec O, O7 (CAO7.3): "Todos" (nulo) soma os números do cliente; escolher um filtra a lista no servidor
  protected escolherNumero(id: number | null): void {
    this.servico.filtrar({ numeroId: id });
  }

  protected contador(f: Filtro): string | null {
    const ativo = this.servico.filtro().estado;
    const c = this.contagem();
    if (ativo === f.estado) {
      const n = this.servico.lista().length;
      return n ? `${n}${this.servico.temMais() ? '+' : ''}` : null;
    }
    if (!c) return null;
    const n = f.estado === null ? c['todas'] : (CHAVE_DO_FILTRO[f.estado as string].reduce((t, k) => t + (c[k] ?? 0), 0));
    return n ? `${n}${this.servico.temMais() && ativo === null ? '+' : ''}` : null;
  }

  protected readonly nome = nomeDoChat;
  protected readonly iaDesligada = ROTULO_IA_DESLIGADA;
  // U4: o selo cruza a conversa com a resposta da IA no número dela
  protected readonly rotulo = (c: ConversaAtendimento) =>
    seloDaConversa(c, this.painel.iaDoNumero(c.numero_id)).rotulo;
  protected readonly tag = (c: ConversaAtendimento) =>
    seloDaConversa(c, this.painel.iaDoNumero(c.numero_id)).tag;

  ngOnInit(): void {
    // U4: o selo cruza a conversa com a resposta da IA no número (muda fora da tela): relê ao abrir a lista
    this.painel.carregar(true).subscribe();
    if (this.painel.temNoMenu('whatsapp')) this.numeros.carregar();
    this.servico.filtro.set({ numeroId: null, estado: null, busca: '' });
    this.servico.carregar();
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.servico.carregar(true));
  }
}
