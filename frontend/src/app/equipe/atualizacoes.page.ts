import { ChangeDetectionStrategy, Component, OnInit, computed, inject, signal } from '@angular/core';
import { ViewportScroller } from '@angular/common';
import { AtualizacaoDoSistema } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { AtualizacoesService, chaveDaAtualizacao } from './atualizacoes.service';
import { EquipeService } from './equipe.service';

type Filtro = 'todas' | 'clientes' | 'equipe';

const FILTROS: { id: Filtro; rotulo: string }[] = [
  { id: 'todas', rotulo: 'Todas' },
  { id: 'clientes', rotulo: 'Para clientes' },
  { id: 'equipe', rotulo: 'Para a equipe' },
];

// AAAA-MM-DD vira DD/MM/AAAA (a data do arquivo já é a de São Paulo, sem hora).
export function dataDaAtualizacao(iso: string): string {
  const [a, m, d] = iso.split('-');
  return a && m && d ? `${d}/${m}/${a}` : iso;
}

// Spec H: "Atualizações", o que mudou no sistema, por data, com filtro por público. Abrir a tela marca tudo como visto (o selo do menu some); as entradas que eram novas ao abrir
// continuam com a etiqueta "Novo" enquanto a tela está aberta.
@Component({
  selector: 'app-atualizacoes-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .atualizacoes__filtros {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
    }
    .atualizacoes__lista {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-md);
      list-style: none;
      margin: 0;
      padding: 0;
    }
    .atualizacoes__topo {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-sm);
    }
    .atualizacoes__linhas {
      margin: var(--otz-space-sm) 0;
      padding-left: var(--otz-space-lg);
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Atualizações</h1>
        <p class="otz-cabecalho-pagina__subtitulo">O que mudou no sistema, da mais recente para a mais antiga.</p>
      </div>
    </header>

    @if (carregando()) {
      <div class="otz-estado" role="status" aria-busy="true"><p class="otz-estado__titulo">Carregando as atualizações</p></div>
    } @else if (erro(); as mensagem) {
      <div class="otz-estado" role="alert" data-erro-carga>
        <p class="otz-estado__titulo">Não conseguimos carregar as atualizações</p>
        <p class="otz-estado__texto">{{ mensagem }}</p>
        <button class="otz-botao otz-botao--secundario" type="button" (click)="carregar()">Tentar de novo</button>
      </div>
    } @else {
      <div class="atualizacoes__filtros" role="group" aria-label="Para quem é a atualização">
        @for (f of filtros; track f.id) {
          <button
            type="button"
            class="otz-botao"
            [class.otz-botao--secundario]="filtro() !== f.id"
            [attr.data-filtro]="f.id"
            [attr.aria-pressed]="filtro() === f.id"
            (click)="filtro.set(f.id)"
          >
            {{ f.rotulo }}
          </button>
        }
      </div>
      @if (!visiveis().length) {
        <div class="otz-estado" data-vazia><p class="otz-estado__titulo">Nenhuma atualização para mostrar</p></div>
      } @else {
        <ul class="atualizacoes__lista">
          @for (a of visiveis(); track chave(a)) {
            <li class="otz-card" data-atualizacao [attr.id]="'att-' + a.numero">
              <div class="atualizacoes__topo">
                <span class="otz-campo__apoio" data-numero>#{{ a.numero }}</span>
                <strong data-titulo>{{ a.titulo }}</strong>
                <span class="otz-campo__apoio" data-data>{{ data(a.data) }}</span>
                @if (eraNova(a)) {
                  <span class="otz-tag otz-tag--novo otz-tag--pequena" data-novo>Novo</span>
                }
                @for (p of a.para; track p) {
                  <span class="otz-tag otz-tag--neutra otz-tag--pequena" data-para>{{ p === 'clientes' ? 'Para clientes' : 'Para a equipe' }}</span>
                }
              </div>
              <ul class="atualizacoes__linhas">
                @for (l of a.linhas; track $index) {
                  <li data-linha>{{ l }}</li>
                }
              </ul>
              @if (a.o_que_fazer) {
                <div class="otz-mensagem otz-mensagem--info" data-o-que-fazer>
                  <i class="pi pi-info-circle" aria-hidden="true"></i><span><strong>O que fazer:</strong> {{ a.o_que_fazer }}</span>
                </div>
              }
            </li>
          }
        </ul>
      }
    }
  `,
})
export class AtualizacoesPage implements OnInit {
  private readonly equipe = inject(EquipeService);
  private readonly vistas = inject(AtualizacoesService);
  private readonly rolagem = inject(ViewportScroller);

  protected readonly filtros = FILTROS;
  protected readonly filtro = signal<Filtro>('todas');
  protected readonly carregando = signal(true);
  protected readonly erro = signal<string | null>(null);
  private readonly lista = signal<AtualizacaoDoSistema[]>([]);
  // As que o membro ainda não tinha visto ao abrir a tela.
  private readonly novasNaAbertura = signal<string[]>([]);

  protected readonly visiveis = computed(() => {
    const filtro = this.filtro();
    return this.lista().filter((a) => filtro === 'todas' || a.para.includes(filtro));
  });

  ngOnInit(): void {
    this.carregar();
  }

  protected carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.equipe.atualizacoes().subscribe({
      next: (r) => {
        const lista = Array.isArray(r?.atualizacoes) ? r.atualizacoes : [];
        const vistas = this.vistas.chavesVistas();
        this.novasNaAbertura.set(lista.map(chaveDaAtualizacao).filter((c) => !vistas.includes(c)));
        this.lista.set(lista);
        this.vistas.marcarComoVistas(lista);
        this.carregando.set(false);
        // Link /equipe/atualizacoes#att-N: depois de desenhar a lista, rola até o item.
        const alvo = typeof location === 'undefined' ? '' : location.hash.slice(1);
        if (/^att-\d+$/.test(alvo)) {
          setTimeout(() => this.rolagem.scrollToAnchor(alvo));
        }
      },
      error: (e: unknown) => {
        this.erro.set(mensagemErro(e, 'Não foi possível carregar as atualizações. Tente de novo.'));
        this.carregando.set(false);
      },
    });
  }

  protected chave(a: AtualizacaoDoSistema): string {
    return chaveDaAtualizacao(a);
  }

  protected eraNova(a: AtualizacaoDoSistema): boolean {
    return this.novasNaAbertura().includes(chaveDaAtualizacao(a));
  }

  protected data(iso: string): string {
    return dataDaAtualizacao(iso);
  }
}
