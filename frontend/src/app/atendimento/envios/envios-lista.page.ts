import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { finalize, interval } from 'rxjs';
import { LoteEnvio } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { BASE_DOS_ENVIOS, CONTEXTO_DOS_ENVIOS } from './contexto-dos-envios';
import { mensagemErro } from '../../shared/erro';
import {
  EnviosService,
  INTERVALO_ENVIO_MS,
  ICONE_ESTADO_LOTE,
  ROTULO_ESTADO_LOTE,
  TAG_ESTADO_LOTE,
  enviadosDoLote,
} from './envios.service';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

// Spec 26: os envios em massa, do mais novo ao mais antigo.
@Component({
  selector: 'app-envios-lista-page',
  imports: [DatePipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './envios.page.css',
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        @if (!contexto?.semTituloNaLista) {
          <h1 class="otz-cabecalho-pagina__titulo">Envio em massa</h1>
        }
        <p class="otz-cabecalho-pagina__subtitulo">
          A mesma mensagem para uma lista de telefones, um de cada vez, com intervalo aleatório e só dentro do horário
          escolhido.
        </p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        @if (podeEditar()) {
          <a class="otz-botao" [routerLink]="[base + '/novo']" data-novo>
            <i class="pi pi-plus" aria-hidden="true"></i>Novo envio
          </a>
        }
      </div>
    </header>

    @if (carregando() && !lista().length) {
      <section class="otz-card" aria-label="Envios em massa">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando os envios</p>
          <span class="otz-esqueleto otz-esqueleto--titulo"></span>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (erro() && !lista().length) {
      <section class="otz-card" aria-label="Envios em massa">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar os envios</p>
          <p class="otz-estado__texto">{{ erro() }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
        </div>
      </section>
    } @else if (!visiveis().length && numeroFiltrado()) {
      <section class="otz-card" aria-label="Envios em massa">
        <div class="otz-estado" data-vazio-numero>
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/search.svg'" alt="" />
          <p class="otz-estado__titulo">Nenhum envio pelo número {{ numeroFiltrado() }}</p>
          <a class="otz-botao otz-botao--secundario" [routerLink]="base" (click)="numeroId.set(null)">
            Ver todos os envios
          </a>
        </div>
      </section>
    } @else if (!lista().length) {
      <section class="otz-card" aria-label="Envios em massa">
        <div class="otz-estado" data-vazio>
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/empty-state.svg'" alt="" />
          <p class="otz-estado__titulo">Nenhum envio em massa. Crie o primeiro.</p>
          @if (podeEditar()) {
            <a class="otz-botao" [routerLink]="[base + '/novo']">
              <i class="pi pi-plus" aria-hidden="true"></i>Novo envio
            </a>
          }
        </div>
      </section>
    } @else {
      <section class="otz-card" aria-labelledby="envios-titulo-lista">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="envios-titulo-lista">Envios</h2>
          @if (numeroFiltrado(); as n) {
            <div class="otz-secao__contadores" data-filtro-numero>
              <span class="otz-tag otz-tag--neutra">Só o número {{ n }}</span>
              <a [routerLink]="base" (click)="numeroId.set(null)">Ver todos</a>
            </div>
          }
        </div>
        <div class="otz-tabela-rolagem">
          <table role="table" [attr.data-lista-no-celular]="contexto?.listaNoCelular ? '' : null" class="otz-tabela" aria-labelledby="envios-titulo-lista">
            <thead role="rowgroup">
              <tr role="row">
                <th role="columnheader" scope="col">Envio</th>
                <th role="columnheader" scope="col">Número de origem</th>
                <th role="columnheader" scope="col">Progresso</th>
                <th role="columnheader" scope="col">Estado</th>
                <th role="columnheader" scope="col">Próximo envio</th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              @for (l of visiveis(); track l.id) {
                <tr role="row" [attr.data-lote]="l.id">
                  <td role="cell" class="envios__nome">
                    <a class="envios__link" [routerLink]="[base, l.id]">{{ titulo(l) }}</a>
                  </td>
                  <td role="cell" data-rotulo="Número de origem" class="envios__nome">{{ l.numero_apelido }}</td>
                  <td role="cell" data-rotulo="Progresso" data-progresso>{{ enviados(l) }} de {{ l.total }}</td>
                  <td role="cell" data-rotulo="Estado">
                    <span class="otz-tag otz-tag--pequena" [class]="tag(l)">
                      <i class="pi" [class]="icone(l)" aria-hidden="true"></i>{{ rotulo(l) }}
                    </span>
                  </td>
                  <td role="cell" data-rotulo="Próximo envio">
                    @if (l.estado === 'em_andamento' && l.proximo_envio_em) {
                      <time [attr.datetime]="l.proximo_envio_em">{{ l.proximo_envio_em | date: 'dd/MM HH:mm' }}</time>
                    } @else {
                      <span aria-label="sem próximo envio">-</span>
                    }
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>
    }
  `,
})
export class EnviosListaPage implements OnInit {
  private readonly servico = inject(EnviosService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly eu = inject(EuService);
  // Spec O, O5: o painel do cliente e a ficha têm a base e as permissões próprias
  protected readonly contexto = inject(CONTEXTO_DOS_ENVIOS, { optional: true });
  protected readonly base = this.contexto?.base ?? BASE_DOS_ENVIOS;

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly lista = signal<LoteEnvio[]>([]);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  // Pedido da lista em andamento (silencioso ou não): o polling não empilha outro por cima
  private emVoo = false;
  protected readonly podeEditar = () =>
    this.contexto?.podeEditar ? this.contexto.podeEditar() : this.eu.podeEditar('atendimento_envio_massa');

  private readonly rota = inject(ActivatedRoute, { optional: true });
  // Spec 39: o atalho da página do número chega com ?numero=ID (filtro inicial)
  protected readonly numeroId = signal<number | null>(null);
  protected readonly visiveis = computed(() => {
    const id = this.numeroId();
    return id === null ? this.lista() : this.lista().filter((l) => l.numero_id === id);
  });
  protected readonly numeroFiltrado = computed(() => {
    const id = this.numeroId();
    if (id === null) return null;
    return this.lista().find((l) => l.numero_id === id)?.numero_apelido ?? `nº ${id}`;
  });

  ngOnInit(): void {
    const pedido = Number(this.rota?.snapshot.queryParamMap.get('numero'));
    if (Number.isSafeInteger(pedido) && pedido > 0) this.numeroId.set(pedido);
    this.carregar();
    // Spec 33: enquanto houver envio em andamento, a lista se atualiza em silêncio (como o detalhe);
    // o takeUntilDestroyed para o polling ao sair da tela.
    interval(INTERVALO_ENVIO_MS)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe(() => {
        if (this.lista().some((l) => l.estado === 'em_andamento') && !this.emVoo) this.carregar(true);
      });
  }

  // silencioso: o polling não mostra "Carregando" nem troca a lista por erro (o erro é ignorado)
  protected carregar(silencioso = false): void {
    if (!silencioso) {
      this.carregando.set(true);
      this.erro.set(null);
    }
    this.emVoo = true;
    this.servico
      .listar()
      .pipe(
        finalize(() => (this.emVoo = false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (lista) => {
          this.lista.set(Array.isArray(lista) ? lista : []);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          if (silencioso) return;
          this.carregando.set(false);
          this.erro.set(mensagemErro(e, 'Não foi possível carregar os envios.'));
        },
      });
  }

  protected titulo(l: LoteEnvio): string {
    return l.nome || `Envio de ${l.criado_em.slice(8, 10)}/${l.criado_em.slice(5, 7)}`;
  }

  protected enviados(l: LoteEnvio): number {
    return enviadosDoLote(l);
  }

  protected rotulo(l: LoteEnvio): string {
    return Object.hasOwn(ROTULO_ESTADO_LOTE, l.estado) ? ROTULO_ESTADO_LOTE[l.estado] : l.estado;
  }

  protected icone(l: LoteEnvio): string {
    return Object.hasOwn(ICONE_ESTADO_LOTE, l.estado) ? ICONE_ESTADO_LOTE[l.estado] : 'pi-info-circle';
  }

  protected tag(l: LoteEnvio): string {
    return Object.hasOwn(TAG_ESTADO_LOTE, l.estado) ? TAG_ESTADO_LOTE[l.estado] : 'otz-tag--neutra';
  }
}
