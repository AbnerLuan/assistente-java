import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { ClienteDoSuporte, SeloDeAtencao } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { formatarUsd } from '../shared/moeda';
import { EquipeService } from './equipe.service';
import { SeloDadosIncompletosComponent } from './selo-dados-incompletos';
import { VerComoService } from './ver-como.service';

const SELOS: Record<SeloDeAtencao, string> = {
  numero_desconectado: 'Número desconectado',
  falhas: 'Falhas',
  custo_80: 'Custo de IA a 80%',
  custo_100: 'Custo de IA no limite',
  fotografia_falhou: 'Dados desatualizados',
};

const ASSINATURAS: Record<string, string> = {
  sem_assinatura: 'Sem assinatura',
  teste: 'Em teste',
  ativa: 'Ativa',
  atrasada: 'Atrasada',
  suspensa: 'Suspensa',
  cancelada: 'Cancelada',
};

const STATUS_DO_NUMERO: Record<string, string> = {
  conectado: 'conectado',
  conectando: 'conectando',
  desconectado: 'desconectado',
  desconhecido: 'sem status',
};

const SITUACOES = ['ativo', 'pendente', 'suspenso', 'encerrado'];

// Spec Suporte, S1: a lista de clientes da equipe. Lê a fotografia (atualizada no servidor a cada 5 min), na ordem de atenção que o servidor decide; listar não é acesso ao cliente.
// Cartões no celular, tabela no computador. A ficha (S2) é o botão de cada cliente; o "ver como" entra com a S3.
@Component({
  selector: 'app-clientes-page',
  imports: [RouterLink, SeloDadosIncompletosComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .clientes__barra {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--otz-space-md);
      justify-content: space-between;
    }
    .clientes__selos {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-xs);
    }
    .clientes__selo {
      padding: 0 var(--otz-space-sm);
      border: var(--otz-border-width-thin) solid var(--otz-color-feedback-warning-border);
      border-radius: var(--otz-radius-lg, 999px);
      background-color: var(--otz-color-feedback-warning-bg);
      color: var(--otz-color-feedback-warning-text);
      font: var(--otz-typography-dense);
    }
    .clientes__cartoes {
      display: grid;
      gap: var(--otz-space-md);
    }
    .clientes__cartao {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
    }
    .clientes__cartao dl {
      display: grid;
      grid-template-columns: auto 1fr;
      gap: var(--otz-space-xs) var(--otz-space-md);
      margin: 0;
    }
    .clientes__cartao dt {
      color: var(--otz-color-text-secondary);
    }
    .clientes__cartao dd {
      margin: 0;
      text-align: right;
    }
    .clientes__tabela {
      display: none;
    }
    @media (min-width: 56rem) {
      .clientes__tabela {
        display: block;
      }
      .clientes__cartoes {
        display: none;
      }
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo">Clientes</h1>
        <p class="otz-cabecalho-pagina__subtitulo">
          A saúde de cada clínica num só lugar. Os números são uma fotografia, atualizada a cada poucos minutos.
        </p>
      </div>
      <!-- Spec U3, D12: "Novo cliente" e "Registrar aceite" saíram do menu e vivem aqui -->
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao" routerLink="/equipe/clientes/novo" data-novo-cliente>
          <i class="pi pi-user-plus" aria-hidden="true"></i>Novo cliente
        </a>
        <a class="otz-botao otz-botao--secundario" routerLink="/equipe/clientes/aceite" data-registrar-aceite>
          <i class="pi pi-file-edit" aria-hidden="true"></i>Registrar aceite
        </a>
      </div>
    </header>

    <section class="otz-card" aria-labelledby="clientes-lista">
      <div class="otz-secao__cabecalho clientes__barra">
        <h2 class="otz-secao__titulo" id="clientes-lista">Lista de clientes</h2>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="clientes-situacao">Situação</label>
          <select class="otz-campo__controle" id="clientes-situacao" (change)="filtrar($event)">
            <option value="">Todas</option>
            @for (s of situacoes; track s) {
              <option [value]="s" [selected]="situacao() === s">{{ s }}</option>
            }
          </select>
        </div>
      </div>

      @if (verComo.erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-ver-como>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      }
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      } @else if (carregando()) {
        <p role="status" data-carregando>Carregando…</p>
      } @else if (!clientes().length) {
        <p data-vazio>Nenhum cliente nesta situação.</p>
      } @else {
        @if (atualizadoHa(); as quando) {
          <p class="otz-campo__ajuda" data-atualizado>Atualizado há {{ quando }}.</p>
        }

        <div class="clientes__tabela otz-tabela-rolagem" data-tabela>
          <table class="otz-tabela">
            <thead>
              <tr>
                <th scope="col">Cliente</th>
                <th scope="col">Assinatura</th>
                <th scope="col">Números</th>
                <th scope="col">Última recebida</th>
                <th scope="col" class="otz-num">Falhas</th>
                <th scope="col" class="otz-num">Esperando</th>
                <th scope="col" class="otz-num">Custo de IA</th>
                <th scope="col" class="otz-num">Dia do teste</th>
                <th scope="col" class="otz-num">Suporte no mês</th>
                <th scope="col">Atenção</th>
                <th scope="col"><span class="otz-sr-only">Ações</span></th>
              </tr>
            </thead>
            <tbody>
              @for (c of clientes(); track c.id) {
                <tr data-cliente [attr.data-id]="c.id">
                  <th scope="row">
                    {{ c.nome }}<br /><small>{{ c.situacao }}</small>
                  </th>
                  <td>{{ assinatura(c) }}</td>
                  <td>{{ numeros(c) }}</td>
                  <td>{{ data(c.ultima_recebida_em) }}</td>
                  <td class="otz-num">{{ inteiro(c.falhas_24h) }}</td>
                  <td class="otz-num">{{ inteiro(c.esperando_agora) }}</td>
                  <td class="otz-num">{{ custo(c) }}</td>
                  <td class="otz-num">{{ inteiro(c.dia_do_teste) }}</td>
                  <td class="otz-num">{{ minutos(c) }}</td>
                  <td>
                    <span class="clientes__selos">
                      @for (s of c.atencao; track s) {
                        <span class="clientes__selo" data-selo>{{ rotuloDoSelo(s) }}</span>
                      }
                      <app-selo-dados-incompletos [faltando]="c.dados_faltando" />
                    </span>
                  </td>
                  <td>
                    <a class="otz-botao otz-botao--secundario" data-ficha [routerLink]="['/equipe/clientes', c.id]">Ficha</a>
                    <button
                      type="button"
                      class="otz-botao otz-botao--secundario"
                      data-ver-como
                      [disabled]="verComo.abrindo() !== null"
                      (click)="verComo.abrir(c.id)"
                    >
                      Ver como
                    </button>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>

        <div class="clientes__cartoes" data-cartoes>
          @for (c of clientes(); track c.id) {
            <article class="otz-card clientes__cartao" data-cartao [attr.data-id]="c.id">
              <h3 class="otz-secao__titulo">{{ c.nome }} <small>{{ c.situacao }}</small></h3>
              @if (c.atencao.length || c.dados_faltando?.length) {
                <span class="clientes__selos">
                  @for (s of c.atencao; track s) {
                    <span class="clientes__selo" data-selo>{{ rotuloDoSelo(s) }}</span>
                  }
                  <app-selo-dados-incompletos [faltando]="c.dados_faltando" />
                </span>
              }
              <dl>
                <dt>Assinatura</dt>
                <dd>{{ assinatura(c) }}</dd>
                <dt>Números</dt>
                <dd>{{ numeros(c) }}</dd>
                <dt>Última recebida</dt>
                <dd>{{ data(c.ultima_recebida_em) }}</dd>
                <dt>Falhas</dt>
                <dd>{{ inteiro(c.falhas_24h) }}</dd>
                <dt>Esperando</dt>
                <dd>{{ inteiro(c.esperando_agora) }}</dd>
                <dt>Custo de IA</dt>
                <dd>{{ custo(c) }}</dd>
                <dt>Dia do teste</dt>
                <dd>{{ inteiro(c.dia_do_teste) }}</dd>
                <dt>Suporte no mês</dt>
                <dd>{{ minutos(c) }}</dd>
              </dl>
              <a class="otz-botao otz-botao--secundario" data-ficha [routerLink]="['/equipe/clientes', c.id]">Ficha</a>
              <button
                type="button"
                class="otz-botao otz-botao--secundario"
                data-ver-como
                [disabled]="verComo.abrindo() !== null"
                (click)="verComo.abrir(c.id)"
              >
                Ver como
              </button>
            </article>
          }
        </div>
      }
    </section>
  `,
})
export class ClientesPage {
  private readonly equipe = inject(EquipeService);
  private readonly destruida = inject(DestroyRef);
  protected readonly verComo = inject(VerComoService);

  protected readonly situacoes = SITUACOES;
  protected readonly situacao = signal('');
  protected readonly clientes = signal<ClienteDoSuporte[]>([]);
  protected readonly carregando = signal(true);
  protected readonly erro = signal<string | null>(null);

  // A fotografia mais velha da lista, em texto ("3 min"); sem fotografia ainda, nada.
  protected readonly atualizadoHa = computed(() => {
    const idades = this.clientes()
      .map((c) => c.atualizado_ha_s)
      .filter((s): s is number => s !== null);
    if (!idades.length) return null;
    const segundos = Math.max(...idades);
    return segundos < 60 ? 'menos de 1 min' : `${Math.floor(segundos / 60)} min`;
  });

  constructor() {
    this.carregar();
  }

  protected filtrar(e: Event): void {
    this.situacao.set((e.target as HTMLSelectElement).value);
    this.carregar();
  }

  private carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.equipe
      .clientesDoSuporte(this.situacao() || undefined)
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (lista) => {
          this.clientes.set(lista);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.clientes.set([]);
          this.carregando.set(false);
          this.erro.set(
            e instanceof HttpErrorResponse && e.status === 404
              ? 'O suporte da equipe não está ligado nesta instalação.'
              : mensagemErro(e, 'Não foi possível carregar os clientes.'),
          );
        },
      });
  }

  protected rotuloDoSelo(s: SeloDeAtencao): string {
    return SELOS[s] ?? s;
  }

  protected assinatura(c: ClienteDoSuporte): string {
    return c.assinatura ? (ASSINATURAS[c.assinatura] ?? c.assinatura) : '—';
  }

  protected numeros(c: ClienteDoSuporte): string {
    if (c.numeros_total === null) return 'Sem fotografia ainda';
    if (c.numeros_total === 0) return 'Nenhum';
    const pior = c.numero_pior_status && c.numeros_conectados !== c.numeros_total ? ` (${STATUS_DO_NUMERO[c.numero_pior_status] ?? c.numero_pior_status})` : '';
    return `${c.numeros_conectados} de ${c.numeros_total} conectados${pior}`;
  }

  // "2026-10-15T13:50:00" -> "15/10 13:50"
  protected data(iso: string | null): string {
    const m = iso?.match(/^\d{4}-(\d{2})-(\d{2})T(\d{2}:\d{2})/);
    return m ? `${m[2]}/${m[1]} ${m[3]}` : '—';
  }

  protected inteiro(n: number | null): string {
    return n === null ? '—' : String(n);
  }

  protected custo(c: ClienteDoSuporte): string {
    if (c.custo_ia_mes_usd === null) return '—';
    const pct = c.custo_ia_percentual === null ? '' : ` (${c.custo_ia_percentual}%)`;
    return formatarUsd(Number(c.custo_ia_mes_usd)) + pct;
  }

  protected minutos(c: ClienteDoSuporte): string {
    return c.minutos_de_suporte_mes === null ? '—' : `${c.minutos_de_suporte_mes} min`;
  }
}
