import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { PainelDoClienteService } from './painel-do-cliente.service';
import { AntesDeConectar } from './antes-de-conectar';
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
import { contatoDoWhatsapp } from '../shared/formatos-da-equipe';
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
  imports: [RouterLink, DatePipe, SeletorDeNumero, AntesDeConectar],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // As duas etiquetas da linha (IA pausada e a situação) ficam juntas e quebram sem estourar a largura (o cliente.css está no teto do orçamento)
  styleUrls: ['./cliente.css', './conversas.page.css'],
  styles: [TEXTO_MINIMO],
  template: `
    <h1 class="otz-cabecalho-pagina__titulo">Conversas</h1>
    <app-seletor-de-numero
      [numeros]="numeros.lista()"
      [valor]="servico.filtro().numeroId"
      [comTodos]="true"
      idDoCampo="conversas-numero"
      (escolher)="escolherNumero($event)"
    />
    <form class="conversas-busca" role="search" aria-label="Buscar conversas" (submit)="buscar($event, campoBusca.value)" data-busca>
      <label class="otz-sr-only" for="conversas-busca">Buscar por nome ou número</label>
      <input
        #campoBusca
        id="conversas-busca"
        class="otz-campo__controle"
        type="search"
        placeholder="Buscar por nome ou número"
        maxlength="100"
        autocomplete="off"
        [value]="servico.filtro().busca"
      />
      <button type="submit" class="otz-botao otz-botao--secundario cliente-alvo">
        <i class="pi pi-search" aria-hidden="true"></i>Buscar
      </button>
    </form>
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
    @if (painel.antesDeConectar()) {
      <!-- Spec X, lote 2 (DXL2.5): um sinal só para "antes de conectar" -->
      <app-antes-de-conectar />
    } @else if (servico.carregando() && !servico.lista().length) {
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
        } @else if (buscaAtiva()) {
          <p class="otz-estado__titulo" data-sem-resultado>Nenhuma conversa encontrada</p>
          <p class="otz-estado__texto">Confira o nome ou o número, ou limpe a busca para ver todas.</p>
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
    <ul class="cliente-lista conversas-lista">
      @for (c of servico.lista(); track c.conversa_id) {
        <li>
          <a
            class="conversas-linha"
            [class.conversas-linha--nao-lida]="c.nao_lida"
            [routerLink]="['/cliente/conversas', c.conversa_id]"
            data-conversa
          >
            <span class="conversas-linha__nome">
              @if (c.nao_lida) {
                <span class="conversas-linha__ponto" data-nao-lida aria-hidden="true"></span>
                <span class="otz-sr-only">Não lida: </span>
              }
              {{ nome(c.jid, c.nome) }}
            </span>
            @if (mostrarNumero()) {
              <span class="conversas-linha__numero" data-numero>{{ c.numero_apelido }}</span>
            }
            <span class="conversas-linha__previa">{{ c.ultima_mensagem }}</span>
            <span class="conversas-linha__tags">
              @if (c.ia_desligada) {
                <span class="otz-tag otz-tag--pequena otz-tag--neutra" data-ia-desligada>{{ iaDesligada }}</span>
              }
              <span class="otz-tag otz-tag--pequena" [class]="tag(c)" data-situacao>{{ rotulo(c) }}</span>
            </span>
            @if (c.ultima_mensagem_em) {
              <time class="conversas-linha__hora" [attr.datetime]="c.ultima_mensagem_em">{{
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
  protected readonly filtroAtivo = computed(() => this.servico.filtro().estado !== null || this.buscaAtiva());
  protected readonly buscaAtiva = computed(() => !!this.servico.filtro().busca.trim());
  // U17: com "Todos" os números, cada linha diz de qual número é a conversa (o seletor só existe com mais de um número)
  protected readonly mostrarNumero = computed(
    () => this.servico.filtro().numeroId === null && this.numeros.lista().length > 1,
  );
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
      if (this.servico.filtro().estado !== null || this.buscaAtiva()) return;
      const lista = this.servico.lista();
      const c: Record<string, number> = { todas: lista.length };
      for (const x of lista) {
        const k = situacaoDaConversa(x);
        c[k] = (c[k] ?? 0) + 1;
      }
      this.contagem.set(c);
    });
  }

  // U17: a busca por nome ou número (o servidor compara o apelido sem acento e o número sem a pontuação)
  protected buscar(evento: Event, busca: string): void {
    evento.preventDefault();
    this.servico.filtrar({ busca });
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

  // U17: o apelido; sem ele, o número como a pessoa lê, "(85) 98466-2609"
  protected readonly nome = (jid: string, apelido?: string | null) => (typeof apelido === 'string' ? apelido.trim() : '') || contatoDoWhatsapp(jid);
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
    // A busca fica ao voltar da conversa; o número e a situação recomeçam em "Todos"
    this.servico.filtro.set({ numeroId: null, estado: null, busca: this.servico.filtro().busca });
    this.servico.carregar();
    interval(INTERVALO_ATENDIMENTO_MS)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => this.servico.carregar(true));
  }
}
