import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { BasesEmBlocoUnico, ClienteDoSuporte, SeloDeAtencao } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { cotacaoDoDolar } from '../shared/formatos-da-equipe';
import { formatarBrl } from '../shared/moeda';
import { EquipeService } from './equipe.service';
import { SeloContaDeTesteComponent } from './selo-conta-de-teste';
import { SeloDadosIncompletosComponent } from './selo-dados-incompletos';
import { VerComoService } from './ver-como.service';
import { ID_DA_INSTALACAO, nomeDoCliente } from '../core/nome-do-cliente';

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

// Spec K3: a situação vira etiqueta colorida (a cor nunca vai sozinha: o texto diz a situação).
export const ETIQUETA_DA_SITUACAO: Record<string, string> = {
  ativo: 'otz-tag--concluido',
  pendente: 'otz-tag--andamento',
  suspenso: 'otz-tag--erro',
  encerrado: 'otz-tag--neutra',
};

// Spec K3: o teste dura 30 dias; os últimos cinco (26 em diante) vão em destaque.
export const DIAS_DO_TESTE = 30;
export const DIAS_FINAIS_DO_TESTE = 5;

type Ordem = 'servidor' | 'nome' | 'dia' | 'custo';
const ORDENS: { valor: Ordem; rotulo: string }[] = [
  { valor: 'servidor', rotulo: 'O que pede atenção primeiro' },
  { valor: 'nome', rotulo: 'Nome (A a Z)' },
  { valor: 'dia', rotulo: 'Fim do teste mais perto' },
  { valor: 'custo', rotulo: 'Custo de IA (maior primeiro)' },
];

// Sem acento e sem caixa, para a busca achar "Clinica" em "Clínica".
function simples(t: string): string {
  return t.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().trim();
}

// Spec Suporte, S1: a lista de clientes da equipe. Lê a fotografia (atualizada no servidor a cada 5 min), na ordem de atenção que o servidor decide; listar não é acesso ao cliente.
// Cartões no celular, tabela no computador. A ficha (S2) é o botão de cada cliente; o "ver como" entra com a S3.
@Component({
  selector: 'app-clientes-page',
  imports: [RouterLink, SeloDadosIncompletosComponent, SeloContaDeTesteComponent],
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
    /* Spec U5, U25: os selos ficam numa linha só (a coluna cresce, o selo não quebra) */
    .clientes__selos {
      display: flex;
      flex-wrap: nowrap;
      align-items: center;
      gap: var(--otz-space-xs);
      white-space: nowrap;
    }
    /* Spec U5, U25: "Sem assinatura" é o que pede ação da equipe: etiqueta de alerta (o texto diz; a cor ajuda) */
    .clientes__assinatura--alerta {
      margin: 0;
      font: var(--otz-typography-dense);
      font-weight: 700;
      white-space: nowrap;
    }
    .clientes__selo {
      padding: 0 var(--otz-space-sm);
      border: var(--otz-border-width-thin) solid var(--otz-color-feedback-warning-border);
      border-radius: var(--otz-radius-lg, 999px);
      background-color: var(--otz-color-feedback-warning-bg);
      color: var(--otz-color-feedback-warning-text);
      font: var(--otz-typography-dense);
    }
    .clientes__filtros {
      display: flex;
      flex-wrap: wrap;
      align-items: flex-end;
      gap: var(--otz-space-md);
    }
    .clientes__etiqueta {
      margin-left: var(--otz-space-xs);
      font: var(--otz-typography-dense);
      vertical-align: middle;
    }
    .clientes__dia--final {
      color: var(--otz-color-feedback-warning-text);
      font-weight: 700;
    }
    td.clientes__dia--final {
      background-color: var(--otz-color-feedback-warning-bg);
    }
    .clientes__tabela [data-dia] {
      white-space: nowrap;
    }
    /* Spec K3: a primeira coluna sem o fundo de cabeçalho que o th de linha herdava */
    .clientes__tabela tbody th {
      background-color: transparent;
      border-top: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
      font: var(--otz-typography-dense);
      font-weight: 600;
      white-space: nowrap;
    }
    /* Spec U5, U25: "Ficha" e "Ver como" lado a lado, alinhados, sem aumentar a altura da linha */
    .clientes__acoes {
      display: flex;
      flex-wrap: nowrap;
      align-items: center;
      gap: var(--otz-space-xs);
    }
    /* A coluna das ações fica à vista ao rolar a tabela: "Ficha" e "Ver como" nunca somem à direita */
    .clientes__tabela td:last-child,
    .clientes__tabela th:last-child {
      position: sticky;
      right: 0;
      background-color: var(--otz-color-bg-surface);
      box-shadow: calc(var(--otz-border-width-thin) * -1) 0 0 var(--otz-color-border-subtle);
    }
    .clientes__tabela th:last-child {
      background-color: var(--otz-table-header-bg);
    }
    .clientes__acoes .otz-botao {
      min-height: var(--otz-control-height);
      padding: var(--otz-space-none) var(--otz-space-sm);
      font-size: var(--otz-font-size-sm, var(--otz-font-size-md));
      white-space: nowrap;
    }
    /* Spec U5, U25: "Registrar aceite" com contorno na cor da marca (a coral da ação principal), fundo da superfície e texto padrão */
    .clientes__aceite {
      border-width: var(--otz-border-width-medium, 2px);
      border-color: var(--otz-color-action-primary-bg);
      background-color: var(--otz-color-bg-surface);
      color: var(--otz-color-text-default);
    }
    .clientes__aceite:hover,
    .clientes__aceite:active {
      border-color: var(--otz-color-action-primary-bg-hover);
      background-color: var(--otz-color-bg-tint);
      color: var(--otz-color-text-default);
    }
    /* Fix 390 px: a trilha do grid é 1fr com mínimo 0 (a automática crescia até o conteúdo mais largo, com os selos em linha única, e o cartão passava da tela) */
    .clientes__cartoes {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--otz-space-md);
    }
    .clientes__cartao {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-sm);
      min-width: 0;
    }
    .clientes__cartao .otz-secao__titulo,
    .clientes__cartao dd {
      overflow-wrap: break-word;
    }
    /* No cartão os selos e as ações quebram de linha em vez de alargar o cartão (na tabela seguem em linha única) */
    .clientes__cartao .clientes__selos,
    .clientes__cartao .clientes__acoes {
      flex-wrap: wrap;
    }
    .clientes__cartao dl {
      display: grid;
      /* Duas trilhas de mínimo 0: no celular o menu lateral deixa o cartão estreito e o rótulo mais longo ("Esperando a equipe") não pode tomar o valor */
      grid-template-columns: minmax(0, 2fr) minmax(0, 3fr);
      gap: var(--otz-space-xs) var(--otz-space-md);
      margin: 0;
    }
    .clientes__cartao .clientes__assinatura--alerta {
      white-space: normal;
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
          A saúde de cada cliente num só lugar. Os números são uma atualização recente, refeita a cada poucos minutos.
        </p>
      </div>
      <!-- Spec U3, D12: "Novo cliente" e "Registrar aceite" saíram do menu e vivem aqui -->
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao" routerLink="/equipe/clientes/novo" data-novo-cliente>
          <i class="pi pi-user-plus" aria-hidden="true"></i>Novo cliente
        </a>
        <a class="otz-botao clientes__aceite" routerLink="/equipe/clientes/aceite" data-registrar-aceite>
          <i class="pi pi-file-edit" aria-hidden="true"></i>Registrar aceite
        </a>
      </div>
    </header>

    @if (basesEmBlocoUnico(); as b) {
      @if (b.total > 0) {
        <div class="otz-mensagem otz-mensagem--alerta" role="status" data-aviso-bloco-unico>
          <i class="pi pi-exclamation-triangle" aria-hidden="true"></i>
          <span>
            <strong data-contas-bloco-unico>{{ b.total }}</strong>
            {{ b.total === 1 ? 'conta com a base em bloco único' : 'contas com a base em bloco único' }}: a IA não acha os serviços até o texto ser distribuído nas seções.
            @for (c of b.contas; track c.cliente_id; let ultimo = $last) {
              <a [routerLink]="['/equipe/clientes', c.cliente_id]">{{ c.nome }}</a>{{ ultimo ? '.' : ', ' }}
            }
          </span>
        </div>
      }
    }

    <section class="otz-card" aria-labelledby="clientes-lista">
      <div class="otz-secao__cabecalho clientes__barra">
        <h2 class="otz-secao__titulo" id="clientes-lista">Lista de clientes</h2>
      </div>

      <div class="clientes__filtros">
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="clientes-busca">Buscar pelo nome</label>
          <input
            class="otz-campo__controle"
            id="clientes-busca"
            type="search"
            autocomplete="off"
            data-busca
            [value]="busca()"
            (input)="busca.set($any($event.target).value)"
          />
        </div>
        <!-- Spec U5, U25: "Situação" junto de Buscar e Ordenar -->
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="clientes-situacao">Situação</label>
          <select class="otz-campo__controle" id="clientes-situacao" (change)="filtrar($event)">
            <option value="">Todas</option>
            @for (s of situacoes; track s) {
              <option [value]="s" [selected]="situacao() === s">{{ rotuloDaSituacao(s) }}</option>
            }
          </select>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="clientes-ordem">Ordenar por</label>
          <select class="otz-campo__controle" id="clientes-ordem" data-ordem (change)="ordem.set($any($event.target).value)">
            @for (o of ordens; track o.valor) {
              <option [value]="o.valor" [selected]="ordem() === o.valor">{{ o.rotulo }}</option>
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
      } @else if (!visiveis().length) {
        <p data-vazio-busca>Nenhum cliente com esse nome.</p>
      } @else {
        @if (atualizadoHa(); as quando) {
          <p class="otz-campo__ajuda" data-atualizado>Atualizado há {{ quando }}.</p>
        }

        <div class="clientes__tabela otz-tabela-rolagem" data-tabela>
          <table class="otz-tabela">
            <thead>
              <tr>
                <th scope="col">Cliente</th>
                @if (haAtencao()) {
                  <th scope="col">Atenção</th>
                }
                <th scope="col">Assinatura</th>
                <th scope="col">Números</th>
                <th scope="col">Última recebida</th>
                <th scope="col" class="otz-num">Falhas</th>
                <th scope="col" class="otz-num">Esperando a equipe</th>
                <th scope="col" class="otz-num">Sem resposta agora</th>
                <th scope="col" class="otz-num">Custo de IA</th>
                <th scope="col" class="otz-num">Dia do teste</th>
                <th scope="col" class="otz-num">Suporte no mês</th>
                <th scope="col"><span class="otz-sr-only">Ações</span></th>
              </tr>
            </thead>
            <tbody>
              @for (c of visiveis(); track c.id) {
                <tr data-cliente [attr.data-id]="c.id">
                  <th scope="row">
                    {{ nome(c) }}
                    <span class="otz-tag clientes__etiqueta" [class]="etiqueta(c)" data-situacao>{{ rotuloDaSituacao(c.situacao) }}</span>
                    @if (c.conta_de_teste) {
                      <app-selo-conta-de-teste />
                    }
                  </th>
                  @if (haAtencao()) {
                    <td>
                      <span class="clientes__selos">
                        @for (s of c.atencao; track s) {
                          <span class="clientes__selo" data-selo>{{ rotuloDoSelo(s) }}</span>
                        }
                        <app-selo-dados-incompletos [faltando]="demonstracao(c) ? null : c.dados_faltando" />
                      </span>
                    </td>
                  }
                  <td>
                    @if (demonstracao(c)) {
                      —
                    } @else if (c.assinatura === 'sem_assinatura') {
                      <span class="otz-tag otz-tag--erro clientes__assinatura--alerta" data-sem-assinatura><i class="pi pi-exclamation-triangle" aria-hidden="true"></i>{{ assinatura(c) }}</span>
                    } @else {
                      {{ assinatura(c) }}
                    }
                  </td>
                  <td>{{ numeros(c) }}</td>
                  <td>{{ data(c.ultima_recebida_em) }}</td>
                  <td class="otz-num">{{ inteiro(c.falhas_24h) }}</td>
                  <td class="otz-num">{{ inteiro(c.esperando_agora) }}</td>
                  <td class="otz-num">{{ inteiro(c.sem_resposta_agora) }}</td>
                  <td class="otz-num">{{ custo(c) }}</td>
                  <td class="otz-num" [class.clientes__dia--final]="diaFinal(c)" data-dia>{{ diaDoTeste(c) }}</td>
                  <td class="otz-num">{{ minutos(c) }}</td>
                  <td>
                    <div class="clientes__acoes">
                      <a class="otz-botao otz-botao--secundario" data-ficha [routerLink]="['/equipe/clientes', c.id]">Ficha</a>
                      @if (demonstracao(c)) {
                        <a class="otz-botao otz-botao--secundario" data-abrir-demonstracao routerLink="/">Abrir demonstração</a>
                      } @else {
                        <button
                          type="button"
                          class="otz-botao otz-botao--secundario"
                          data-ver-como
                          [disabled]="verComo.abrindo() !== null"
                          (click)="verComo.abrir(c.id)"
                        >
                          Ver como
                        </button>
                      }
                    </div>
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>

        <div class="clientes__cartoes" data-cartoes>
          @for (c of visiveis(); track c.id) {
            <article class="otz-card clientes__cartao" data-cartao [attr.data-id]="c.id">
              <h3 class="otz-secao__titulo">
                {{ nome(c) }}
                <span class="otz-tag clientes__etiqueta" [class]="etiqueta(c)" data-situacao>{{ rotuloDaSituacao(c.situacao) }}</span>
                    @if (c.conta_de_teste) {
                      <app-selo-conta-de-teste />
                    }
              </h3>
              @if (c.atencao.length || c.dados_faltando?.length) {
                <span class="clientes__selos">
                  @for (s of c.atencao; track s) {
                    <span class="clientes__selo" data-selo>{{ rotuloDoSelo(s) }}</span>
                  }
                  <app-selo-dados-incompletos [faltando]="demonstracao(c) ? null : c.dados_faltando" />
                </span>
              }
              <dl>
                <dt>Assinatura</dt>
                <dd>
                  @if (demonstracao(c)) {
                    —
                  } @else if (c.assinatura === 'sem_assinatura') {
                    <span class="otz-tag otz-tag--erro clientes__assinatura--alerta" data-sem-assinatura><i class="pi pi-exclamation-triangle" aria-hidden="true"></i>{{ assinatura(c) }}</span>
                  } @else {
                    {{ assinatura(c) }}
                  }
                </dd>
                <dt>Números</dt>
                <dd>{{ numeros(c) }}</dd>
                <dt>Última recebida</dt>
                <dd>{{ data(c.ultima_recebida_em) }}</dd>
                <dt>Falhas</dt>
                <dd>{{ inteiro(c.falhas_24h) }}</dd>
                <dt>Esperando a equipe</dt>
                <dd>{{ inteiro(c.esperando_agora) }}</dd>
                <dt>Sem resposta agora</dt>
                <dd>{{ inteiro(c.sem_resposta_agora) }}</dd>
                <dt>Custo de IA</dt>
                <dd>{{ custo(c) }}</dd>
                <dt>Dia do teste</dt>
                <dd [class.clientes__dia--final]="diaFinal(c)" data-dia>{{ diaDoTeste(c) }}</dd>
                <dt>Suporte no mês</dt>
                <dd>{{ minutos(c) }}</dd>
              </dl>
              <div class="clientes__acoes">
                <a class="otz-botao otz-botao--secundario" data-ficha [routerLink]="['/equipe/clientes', c.id]">Ficha</a>
                @if (demonstracao(c)) {
                  <a class="otz-botao otz-botao--secundario" data-abrir-demonstracao routerLink="/">Abrir demonstração</a>
                } @else {
                  <button
                    type="button"
                    class="otz-botao otz-botao--secundario"
                    data-ver-como
                    [disabled]="verComo.abrindo() !== null"
                    (click)="verComo.abrir(c.id)"
                  >
                    Ver como
                  </button>
                }
              </div>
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
  protected readonly ordens = ORDENS;
  protected readonly busca = signal('');
  protected readonly ordem = signal<Ordem>('servidor');
  private readonly cotacao = cotacaoDoDolar();
  protected readonly situacao = signal('');
  protected readonly clientes = signal<ClienteDoSuporte[]>([]);
  protected readonly carregando = signal(true);
  protected readonly erro = signal<string | null>(null);
  protected readonly nome = nomeDoCliente;
  // Spec U14: a contagem de contas com a base em bloco único; se falhar, a lista segue sem o aviso
  protected readonly basesEmBlocoUnico = signal<BasesEmBlocoUnico | null>(null);

  // Spec K3: busca e ordenação no navegador, sobre a lista já carregada (o servidor só filtra a situação). "servidor" é a ordem de atenção que ele manda.
  protected readonly visiveis = computed(() => {
    const termo = simples(this.busca());
    const lista = this.clientes().filter((c) => !termo || simples(nomeDoCliente(c)).includes(termo));
    switch (this.ordem()) {
      case 'nome':
        return [...lista].sort((a, b) => nomeDoCliente(a).localeCompare(nomeDoCliente(b), 'pt-BR', { sensitivity: 'base' }));
      case 'dia':
        // os que estão perto de fechar os 30 dias primeiro; sem teste em andamento por último
        return [...lista].sort((a, b) => (b.dia_do_teste ?? -1) - (a.dia_do_teste ?? -1));
      case 'custo':
        return [...lista].sort((a, b) => Number(b.custo_ia_mes_usd ?? -1) - Number(a.custo_ia_mes_usd ?? -1));
      default:
        return lista;
    }
  });

  // Spec K3: a coluna "Atenção" só existe quando algum cliente da lista pede atenção.
  protected readonly haAtencao = computed(() => this.visiveis().some((c) => c.atencao.length > 0 || !!c.dados_faltando?.length));

  // A atualização mais velha da lista, em texto ("3 min"); sem fotografia ainda, nada.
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
    this.equipe
      .basesEmBlocoUnico()
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({ next: (b) => this.basesEmBlocoUnico.set(b), error: () => undefined });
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

  protected etiqueta(c: ClienteDoSuporte): string {
    return ETIQUETA_DA_SITUACAO[c.situacao] ?? 'otz-tag--neutra';
  }

  // Spec X, lote 4, X16: a conta de demonstração é a instalação (cliente 1): não tem assinatura nem cadastro a preencher, e abre direto (nada de "Ver como")
  protected demonstracao(c: ClienteDoSuporte): boolean {
    return c.id === ID_DA_INSTALACAO;
  }

  protected rotuloDaSituacao(situacao: string): string {
    return situacao ? situacao.charAt(0).toUpperCase() + situacao.slice(1) : '—';
  }

  // "Dia 27 de 30"; sem teste em andamento (dia 0 ou sem dado), traço
  protected diaDoTeste(c: ClienteDoSuporte): string {
    const d = c.dia_do_teste;
    if (d === null || d < 1) return '—';
    return d > DIAS_DO_TESTE ? `Passou dos ${DIAS_DO_TESTE} dias` : `Dia ${d} de ${DIAS_DO_TESTE}`;
  }

  protected diaFinal(c: ClienteDoSuporte): boolean {
    return c.dia_do_teste !== null && c.dia_do_teste > DIAS_DO_TESTE - DIAS_FINAIS_DO_TESTE;
  }

  protected rotuloDoSelo(s: SeloDeAtencao): string {
    return SELOS[s] ?? s;
  }

  protected assinatura(c: ClienteDoSuporte): string {
    return c.assinatura ? (ASSINATURAS[c.assinatura] ?? c.assinatura) : '—';
  }

  protected numeros(c: ClienteDoSuporte): string {
    if (c.numeros_total === null) return 'Sem atualização ainda';
    if (c.numeros_total === 0) return 'Nenhum';
    const pior = c.numero_pior_status && c.numeros_conectados !== c.numeros_total ? ` (${STATUS_DO_NUMERO[c.numero_pior_status] ?? c.numero_pior_status})` : '';
    return `${c.numeros_conectados} de ${c.numeros_total} conectados${pior}`;
  }

  // "2026-10-15T13:50:00" -> "15/10 13:50"
  protected data(iso: string | null): string {
    const m = iso?.match(/^\d{4}-(\d{2})-(\d{2})T(\d{2}:\d{2})/);
    return m ? `${m[2]}/${m[1]} ${m[3]}` : '—';
  }

  protected inteiro(n: number | null | undefined): string {
    return n == null ? '—' : String(n);
  }

  protected custo(c: ClienteDoSuporte): string {
    if (c.custo_ia_mes_usd === null) return '—';
    const pct = c.custo_ia_percentual == null ? '' : ` (${c.custo_ia_percentual}% do limite)`;
    return formatarBrl(Number(c.custo_ia_mes_usd) * this.cotacao) + pct;
  }

  protected minutos(c: ClienteDoSuporte): string {
    return c.minutos_de_suporte_mes === null ? '—' : `${c.minutos_de_suporte_mes} min`;
  }
}
