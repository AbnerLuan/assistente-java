import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { DatePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { EMPTY, Observable, expand, interval, map, reduce } from 'rxjs';
import { DetalheLoteEnvio, EstadoItemEnvio, ItemEnvio } from '../../core/api';
import { EuService } from '../../core/eu.service';
import { BASE_DAS_CONVERSAS, BASE_DOS_ENVIOS, CONTEXTO_DOS_ENVIOS } from './contexto-dos-envios';
import { idDaRota } from '../../conversas/conversas.service';
import { Avisos } from '../../shared/avisos';
import { Confirmacao } from '../../shared/confirmacao';
import { textoDoErroEnvio } from './envio-novo.page';
import {
  EnviosService,
  ICONE_ESTADO_ITEM,
  ICONE_ESTADO_LOTE,
  INTERVALO_ENVIO_MS,
  ROTULO_ESTADO_ITEM,
  ROTULO_ESTADO_LOTE,
  ROTULO_MOTIVO_ITEM,
  ROTULO_MOTIVO_PAUSA,
  TAG_ESTADO_ITEM,
  TAG_ESTADO_LOTE,
  contagemDoLote,
  progressoDoLote,
  telefoneEnvio,
} from './envios.service';

// Ilustrações do design system, copiadas para public/otz (styles/otz/VERSAO.md)
const ILUSTRACOES = 'otz/ilustracoes';

const ORDEM_DAS_CONTAGENS: EstadoItemEnvio[] = [
  'enviado',
  'pendente',
  'enviando',
  'pulado',
  'falhou',
  'incerto',
  'cancelado',
];

type FiltroItens = 'todos' | 'falhou' | 'pulado' | 'enviado';

// Spec 26: andamento de um envio em massa; atualiza a cada 10 s enquanto está em andamento.
// TODO(design-system): barra de progresso (docs/pendencias.md, seção 10).
@Component({
  selector: 'app-envio-detalhe-page',
  imports: [DatePipe, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './envios.page.css',
  template: `
    @if (listaNoCelular) {
      <a class="cliente-voltar" [routerLink]="base"><i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar aos envios</a>
    }
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" tabindex="-1" #titulo>{{ lote()?.nome || 'Envio em massa' }}</h1>
        @if (lote(); as l) {
          <p class="otz-cabecalho-pagina__subtitulo">
            Pelo número {{ l.numero_apelido }}, criado por {{ l.login }} em {{ l.criado_em | date: 'dd/MM/yyyy HH:mm' }}.
          </p>
        }
      </div>
      @if (!listaNoCelular) {
        <div class="otz-cabecalho-pagina__acoes">
          <a class="otz-botao otz-botao--secundario" [routerLink]="base">
            <i class="pi pi-arrow-left" aria-hidden="true"></i>Voltar aos envios
          </a>
        </div>
      }
    </header>

    @if (carregando() && !lote()) {
      <section class="otz-card" aria-label="Envio">
        <div class="otz-estado" aria-busy="true">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/wait.svg'" alt="" />
          <p class="otz-estado__titulo">Carregando o envio</p>
          <span class="otz-esqueleto otz-esqueleto--bloco"></span>
        </div>
      </section>
    } @else if (erro() && !lote()) {
      <section class="otz-card" aria-label="Envio">
        <div class="otz-estado" role="alert">
          <img class="otz-estado__ilustracao" [src]="ilustracoes + '/generic-system-error.svg'" alt="" />
          <p class="otz-estado__titulo">Não conseguimos carregar o envio</p>
          <p class="otz-estado__texto">{{ erro() }}</p>
          <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
        </div>
      </section>
    } @else if (lote(); as l) {
      <section class="otz-card" aria-labelledby="det-titulo-andamento">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="det-titulo-andamento">Andamento</h2>
          <div class="otz-secao__contadores">
            <span class="otz-tag" [class]="tagLote()" data-estado-lote>
              <i class="pi" [class]="iconeLote()" aria-hidden="true"></i>{{ rotuloLote() }}
            </span>
          </div>
        </div>
        <div class="envios__secao">
          <progress
            class="envios__barra"
            [max]="progresso().total"
            [value]="progresso().feitos"
            [attr.aria-label]="'Progresso do envio'"
            data-barra
          >
            {{ progresso().feitos }} de {{ progresso().total }}
          </progress>
          <p class="envios__nota" data-progresso>{{ progresso().feitos }} de {{ progresso().total }} com desfecho</p>
          <ul class="envios__contagens" aria-label="Itens por estado">
            @for (c of contagens(); track c.estado) {
              <li [attr.data-contagem]="c.estado">
                <span class="otz-tag otz-tag--pequena" [class]="c.tag">
                  <i class="pi" [class]="c.icone" aria-hidden="true"></i>{{ c.rotulo }}
                </span>
                <strong>{{ c.n }}</strong>
              </li>
            }
          </ul>
          @if (l.estado === 'pausado' && l.pausa_motivo) {
            <div class="otz-mensagem otz-mensagem--alerta" role="status" data-pausa>
              <p class="envios__nota">{{ motivoPausa() }}</p>
            </div>
          }
          @if (l.estado === 'em_andamento' && l.proximo_envio_em) {
            <p class="envios__nota" data-proximo>
              Próximo envio a partir de <time [attr.datetime]="l.proximo_envio_em">{{ l.proximo_envio_em | date: 'dd/MM HH:mm:ss' }}</time>
              (intervalo de {{ l.intervalo_min_s }} a {{ l.intervalo_max_s }} s, entre {{ l.janela_inicio }} e {{ l.janela_fim }}).
            </p>
          }
          @if (erro()) {
            <p class="otz-campo__erro" role="alert" data-erro-acao>{{ erro() }}</p>
          }
          @if (podeEditar() && (l.estado === 'em_andamento' || l.estado === 'pausado')) {
            <div class="envios__linha">
              @if (l.estado === 'em_andamento') {
                <button class="otz-botao otz-botao--secundario" type="button" data-pausar [disabled]="ocupado()" (click)="pausar()">
                  <i class="pi pi-pause" aria-hidden="true"></i>Pausar
                </button>
                <p class="envios__nota" data-explica-pausar>
                  O lote para depois da mensagem em curso e retoma de onde parou
                </p>
              } @else {
                <button class="otz-botao" type="button" data-retomar [disabled]="ocupado()" (click)="retomar()">
                  <i class="pi pi-play" aria-hidden="true"></i>Retomar
                </button>
              }
              <button class="otz-botao otz-botao--secundario" type="button" data-cancelar [disabled]="ocupado()" (click)="cancelar()">
                <i class="pi pi-times-circle" aria-hidden="true"></i>Cancelar envio
              </button>
            </div>
          }
        </div>
      </section>

      <section class="otz-card" aria-labelledby="det-titulo-texto">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="det-titulo-texto">Mensagem</h2>
        </div>
        <p class="envios__mensagem" data-texto>{{ l.texto }}</p>
      </section>

      <section class="otz-card" aria-labelledby="det-titulo-itens">
        <div class="otz-secao__cabecalho">
          <h2 class="otz-secao__titulo" id="det-titulo-itens">Destinatários</h2>
        </div>
        <div class="otz-segmentado envios__filtro" role="group" aria-label="Mostrar destinatários">
          @for (f of filtros; track f.valor) {
            <button
              type="button"
              class="otz-segmentado__opcao"
              [attr.data-filtro-item]="f.valor"
              [attr.aria-pressed]="filtroItens() === f.valor"
              (click)="filtroItens.set(f.valor)"
            >
              {{ f.rotulo }}
            </button>
          }
        </div>
        <div class="otz-tabela-rolagem">
          <table role="table" [attr.data-lista-no-celular]="listaNoCelular ? '' : null" class="otz-tabela otz-tabela--compacta" aria-labelledby="det-titulo-itens">
            <thead role="rowgroup">
              <tr role="row">
                <th role="columnheader" scope="col">Telefone</th>
                <th role="columnheader" scope="col">Estado</th>
                <th role="columnheader" scope="col">Motivo</th>
                <th role="columnheader" scope="col">Enviado em</th>
                <th role="columnheader" scope="col">Conversa</th>
              </tr>
            </thead>
            <tbody role="rowgroup">
              @for (i of itensVisiveis(); track i.ordem) {
                <tr role="row" [attr.data-item]="i.ordem">
                  <td role="cell" class="envios__token"><code>{{ telefone(i) }}</code></td>
                  <td role="cell" data-rotulo="Estado">
                    <span class="otz-tag otz-tag--pequena" [class]="tagItem(i)">
                      <i class="pi" [class]="iconeItem(i)" aria-hidden="true"></i>{{ rotuloItem(i) }}
                    </span>
                  </td>
                  <td role="cell" data-rotulo="Motivo">{{ motivoItem(i) }}</td>
                  <td role="cell" data-rotulo="Enviado em">
                    @if (i.enviado_em) {
                      <time [attr.datetime]="i.enviado_em">{{ i.enviado_em | date: 'dd/MM HH:mm:ss' }}</time>
                    }
                  </td>
                  <td role="cell" data-rotulo="Conversa">
                    @if (podeVerConversa() && i.conversa_id; as conversa) {
                      <a [routerLink]="[baseDasConversas, conversa]" data-ver-conversa>Ver conversa</a>
                    }
                  </td>
                </tr>
              } @empty {
                <tr role="row">
                  <td role="cell" colspan="5" data-sem-itens>Nenhum destinatário neste filtro.</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      </section>
    }
  `,
})
export class EnvioDetalhePage {
  readonly id = input.required<string>();

  private readonly servico = inject(EnviosService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly avisos = inject(Avisos);
  private readonly eu = inject(EuService);
  // Spec O, O5: o painel do cliente e a ficha têm a base e as permissões próprias
  private readonly contexto = inject(CONTEXTO_DOS_ENVIOS, { optional: true });
  protected readonly base = this.contexto?.base ?? BASE_DOS_ENVIOS;
  protected readonly listaNoCelular = this.contexto?.listaNoCelular ?? false;
  protected readonly baseDasConversas = this.contexto ? this.contexto.conversas : BASE_DAS_CONVERSAS;
  private readonly destroyRef = inject(DestroyRef);

  protected readonly ilustracoes = ILUSTRACOES;
  protected readonly lote = signal<DetalheLoteEnvio | null>(null);
  protected readonly itens = signal<ItemEnvio[]>([]);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  // Spec 39, D8: filtro dos destinatários por estado
  protected readonly filtros: { valor: FiltroItens; rotulo: string }[] = [
    { valor: 'todos', rotulo: 'Todos' },
    { valor: 'falhou', rotulo: 'Só falhas' },
    { valor: 'pulado', rotulo: 'Pulados' },
    { valor: 'enviado', rotulo: 'Enviados' },
  ];
  protected readonly filtroItens = signal<FiltroItens>('todos');
  protected readonly itensVisiveis = computed(() => {
    const f = this.filtroItens();
    return f === 'todos' ? this.itens() : this.itens().filter((i) => i.estado === f);
  });
  protected readonly podeVerConversa = () => this.baseDasConversas !== null && this.eu.pode('atendimento_conversas');
  protected readonly podeEditar = () =>
    this.contexto?.podeEditar ? this.contexto.podeEditar() : this.eu.podeEditar('atendimento_envio_massa');

  protected readonly progresso = computed(() => {
    const l = this.lote();
    return l ? progressoDoLote(l) : { feitos: 0, total: 0 };
  });
  protected readonly contagens = computed(() => {
    const l = this.lote();
    if (!l) return [];
    return ORDEM_DAS_CONTAGENS.map((estado) => ({
      estado,
      n: contagemDoLote(l, estado),
      rotulo: ROTULO_ESTADO_ITEM[estado],
      icone: ICONE_ESTADO_ITEM[estado],
      tag: TAG_ESTADO_ITEM[estado],
    })).filter((c) => c.n > 0);
  });

  // Só a resposta da carga mais recente vale
  private carga = 0;
  private visita = 0;

  constructor() {
    effect(() => {
      const id = idDaRota(this.id());
      untracked(() => {
        this.visita++;
        this.lote.set(null);
        this.itens.set([]);
        this.erro.set(null);
        if (!Number.isNaN(id)) this.carregar();
        else this.erro.set('Envio não encontrado.');
      });
    });
    interval(INTERVALO_ENVIO_MS)
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        if (this.lote()?.estado === 'em_andamento' && !this.ocupado()) this.carregar(true);
      });
  }

  // Todas as páginas de itens (200 por vez, até 500 por envio) e o lote da primeira.
  private tudo(id: number): Observable<DetalheLoteEnvio> {
    return this.servico.detalhe(id, 200, -1).pipe(
      expand((pagina) => (pagina.proxima_pagina === null ? EMPTY : this.servico.detalhe(id, 200, pagina.proxima_pagina))),
      reduce((soma: DetalheLoteEnvio | null, pagina) => (soma ? { ...soma, itens: [...soma.itens, ...pagina.itens] } : pagina), null),
      map((r) => r as DetalheLoteEnvio),
    );
  }

  protected carregar(silencioso = false): void {
    const id = idDaRota(this.id());
    if (Number.isNaN(id)) return;
    const carga = ++this.carga;
    const visita = this.visita;
    if (!silencioso) {
      this.carregando.set(true);
      this.erro.set(null);
    }
    this.tudo(id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (d) => {
          if (carga !== this.carga || visita !== this.visita) return;
          this.aplicar(d);
          this.carregando.set(false);
          if (!silencioso) this.erro.set(null);
        },
        error: (e: unknown) => {
          if (carga !== this.carga || visita !== this.visita) return;
          this.carregando.set(false);
          if (!silencioso || !this.lote()) this.erro.set(textoDoErroEnvio(e, 'Não foi possível carregar o envio.'));
        },
      });
  }

  private aplicar(d: DetalheLoteEnvio): void {
    this.lote.set(d);
    this.itens.set(d.itens);
  }

  protected pausar(): void {
    this.agir('Envio pausado.', (id) => this.servico.pausar(id), 'Não foi possível pausar o envio.');
  }

  protected retomar(): void {
    this.agir('Envio retomado.', (id) => this.servico.retomar(id), 'Não foi possível retomar o envio.');
  }

  protected cancelar(): void {
    if (this.ocupado()) return;
    this.confirmacao
      .perguntar({
        titulo: 'Cancelar envio',
        mensagem:
          'Os telefones que ainda não receberam não receberão. O que já foi enviado continua enviado, ' +
          'e o envio em curso termina.',
        confirmar: 'Cancelar envio',
        cancelar: 'Voltar',
        perigo: true,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((sim) => {
        if (sim) this.agir('Envio cancelado.', (id) => this.servico.cancelar(id), 'Não foi possível cancelar o envio.');
      });
  }

  private agir(sucesso: string, chamada: (id: number) => Observable<DetalheLoteEnvio>, padrao: string): void {
    const id = idDaRota(this.id());
    if (Number.isNaN(id) || this.ocupado()) return;
    this.ocupado.set(true);
    this.erro.set(null);
    chamada(id).subscribe({
      next: () => {
        this.ocupado.set(false);
        this.avisos.sucesso(sucesso);
        if (!this.destroyRef.destroyed) this.carregar(true);
      },
      error: (e: unknown) => {
        this.ocupado.set(false);
        if (this.destroyRef.destroyed) return;
        this.erro.set(textoDoErroEnvio(e, padrao));
        this.carregar(true);
      },
    });
  }

  protected rotuloLote(): string {
    const e = this.lote()?.estado;
    return e && Object.hasOwn(ROTULO_ESTADO_LOTE, e) ? ROTULO_ESTADO_LOTE[e] : (e ?? '');
  }

  protected iconeLote(): string {
    const e = this.lote()?.estado;
    return e && Object.hasOwn(ICONE_ESTADO_LOTE, e) ? ICONE_ESTADO_LOTE[e] : 'pi-info-circle';
  }

  protected tagLote(): string {
    const e = this.lote()?.estado;
    return e && Object.hasOwn(TAG_ESTADO_LOTE, e) ? TAG_ESTADO_LOTE[e] : 'otz-tag--neutra';
  }

  protected motivoPausa(): string {
    const m = this.lote()?.pausa_motivo ?? '';
    return Object.hasOwn(ROTULO_MOTIVO_PAUSA, m) ? ROTULO_MOTIVO_PAUSA[m] : 'Envio pausado.';
  }

  protected telefone(i: ItemEnvio): string {
    return telefoneEnvio(i.telefone);
  }

  protected rotuloItem(i: ItemEnvio): string {
    return Object.hasOwn(ROTULO_ESTADO_ITEM, i.estado) ? ROTULO_ESTADO_ITEM[i.estado] : i.estado;
  }

  protected iconeItem(i: ItemEnvio): string {
    return Object.hasOwn(ICONE_ESTADO_ITEM, i.estado) ? ICONE_ESTADO_ITEM[i.estado] : 'pi-info-circle';
  }

  protected tagItem(i: ItemEnvio): string {
    return Object.hasOwn(TAG_ESTADO_ITEM, i.estado) ? TAG_ESTADO_ITEM[i.estado] : 'otz-tag--neutra';
  }

  protected motivoItem(i: ItemEnvio): string {
    if (!i.motivo) return '';
    return Object.hasOwn(ROTULO_MOTIVO_ITEM, i.motivo) ? ROTULO_MOTIVO_ITEM[i.motivo] : '';
  }
}
