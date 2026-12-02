import { HttpClient } from '@angular/common/http';
import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { Conversa, LinhaLog } from '../../core/api';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { mensagemErro } from '../../shared/erro';
import { contatoDoWhatsapp } from '../../shared/formatos-da-equipe';
import {
  FILTRO_PADRAO,
  FiltroLogs,
  LIMITES_LOGS,
  LogsService,
  NIVEIS_MINIMOS,
  NivelMinimo,
  PERIODOS,
  PeriodoLog,
  ROTULO_NIVEL,
  rotuloDaOrigem,
} from '../../logs/logs.service';
import { AbasDaFicha } from '../abas-da-ficha';
import { EquipeService } from '../equipe.service';
import { AvisoDoAcesso } from '../operacao-na-ficha/aviso-do-acesso';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';
import { UsoDaIaNaAgenda } from './uso-da-ia-na-agenda';

type Parte = 'conversas' | 'logs' | 'uso-da-ia';

// Spec O, O6: o que o servidor devolve para o "ver como" é só o que é daquele cliente; a lista de conversas é a técnica (destino, autorização), lida pelo token do acesso da F4
@Component({
  selector: 'app-conversas-tecnicas-do-cliente',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="otz-card" aria-labelledby="tecnico-conversas-titulo" data-parte="conversas">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="tecnico-conversas-titulo">Conversas (técnico)</h2>
      </div>
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-conversas>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      } @else if (carregando()) {
        <p role="status" data-carregando-conversas>Carregando as conversas…</p>
      } @else if (!lista().length) {
        <p data-sem-conversas>Este cliente ainda não tem conversas.</p>
      } @else {
        <div class="otz-tabela-rolagem">
          <table class="otz-tabela otz-tabela--compacta" aria-labelledby="tecnico-conversas-titulo">
            <thead>
              <tr>
                <th scope="col">Conversa</th>
                <th scope="col">Número</th>
                <th scope="col">Destino</th>
                <th scope="col">Estado</th>
                <th scope="col">Última mensagem</th>
              </tr>
            </thead>
            <tbody>
              @for (c of lista(); track c.id) {
                <tr [attr.data-conversa]="c.id">
                  <td>{{ c.apelido || contato(c.jid) }}</td>
                  <td>{{ c.numero_apelido || 'Número ' + c.numero_id }}</td>
                  <td>{{ c.destino_nome || 'Sem destino' }}</td>
                  <td>
                    <span class="otz-tag otz-tag--pequena" [class]="c.autorizada ? 'otz-tag--concluido' : 'otz-tag--neutra'">{{ c.autorizada ? 'Autorizada' : 'Pendente' }}</span>
                  </td>
                  <td>{{ c.ultima_mensagem_em ? (c.ultima_mensagem_em | date: 'dd/MM/yyyy HH:mm') : 'Sem mensagens' }}</td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </section>
  `,
})
export class ConversasTecnicasDoCliente implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly acesso = inject(AcessoNaFicha);
  private readonly destruida = inject(DestroyRef);

  protected readonly lista = signal<Conversa[]>([]);
  protected readonly contato = contatoDoWhatsapp;
  protected readonly carregando = signal(true);
  protected readonly erro = signal<string | null>(null);

  ngOnInit(): void {
    this.http
      .get<Conversa[]>('/api/conversas', { context: this.acesso.httpContext() })
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (lista) => {
          this.lista.set(Array.isArray(lista) ? lista : []);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          this.erro.set(mensagemErro(e, 'Não foi possível carregar as conversas deste cliente.'));
          this.carregando.set(false);
        },
      });
  }
}

// Spec O, O6 (CAO6.1): os logs só deste cliente. O pedido leva o token do acesso da F4: o servidor devolve só as linhas do cliente do acesso (nunca as do sistema nem as de outro cliente) e
// ignora qualquer `cliente_id` que a tela mandasse. Filtros: nível e período.
@Component({
  selector: 'app-logs-do-cliente',
  imports: [DatePipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="otz-card" aria-label="Filtros dos logs do cliente">
      <form class="otz-filtros" novalidate (submit)="$event.preventDefault()">
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="tecnico-logs-nivel">Nível</label>
          <select class="otz-campo__controle" id="tecnico-logs-nivel" name="nivel" data-filtro="nivel" (change)="mudar({ nivel: nivelDe($event) })">
            @for (n of niveis; track n.valor) {
              <option [value]="n.valor" [selected]="filtro().nivel === n.valor">{{ n.rotulo }}</option>
            }
          </select>
        </div>
        <div class="otz-campo">
          <span class="otz-campo__rotulo" id="tecnico-logs-periodo-rotulo">Período</span>
          <span class="otz-segmentado" role="group" aria-labelledby="tecnico-logs-periodo-rotulo" data-filtro="periodo">
            @for (p of periodos; track p.valor) {
              <button type="button" class="otz-segmentado__opcao" [attr.aria-pressed]="filtro().periodo === p.valor" [attr.data-periodo]="p.valor" (click)="mudar({ periodo: p.valor })">
                {{ p.rotulo }}
              </button>
            }
          </span>
        </div>
        <div class="otz-campo">
          <label class="otz-campo__rotulo" for="tecnico-logs-origem">Origem</label>
          <select class="otz-campo__controle" id="tecnico-logs-origem" name="origem" data-filtro="origem" (change)="mudar({ origem: valorDe($event) })">
            <option value="" [selected]="filtro().origem === ''">Todas</option>
            <option value="agenda" [selected]="filtro().origem === 'agenda'">Agenda</option>
          </select>
        </div>
        @if (filtro().periodo === 'intervalo') {
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="tecnico-logs-desde">De</label>
            <input class="otz-campo__controle" id="tecnico-logs-desde" name="desde" type="datetime-local" [value]="filtro().desde" (change)="mudar({ desde: valorDe($event) })" />
          </div>
          <div class="otz-campo">
            <label class="otz-campo__rotulo" for="tecnico-logs-ate">Até</label>
            <input class="otz-campo__controle" id="tecnico-logs-ate" name="ate" type="datetime-local" [value]="filtro().ate" (change)="mudar({ ate: valorDe($event) })" />
          </div>
        }
        <div class="otz-campo">
          <button class="otz-botao" type="button" data-acao="atualizar" [disabled]="carregando()" (click)="buscar(null)">
            <i class="pi pi-refresh" aria-hidden="true"></i>Atualizar
          </button>
        </div>
      </form>
    </section>

    <section class="otz-card" aria-labelledby="tecnico-logs-titulo" data-parte="logs">
      <div class="otz-secao__cabecalho">
        <h2 class="otz-secao__titulo" id="tecnico-logs-titulo">Logs deste cliente</h2>
      </div>
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-logs>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      } @else if (carregando() && !linhas().length) {
        <p role="status" data-carregando-logs>Carregando os logs…</p>
      } @else if (!linhas().length) {
        <p data-sem-logs>Nenhum registro deste cliente no período. Os registros do sistema ficam em Administração › Logs.</p>
      } @else {
        <div class="otz-tabela-rolagem">
          <table class="otz-tabela otz-tabela--compacta" aria-labelledby="tecnico-logs-titulo">
            <thead>
              <tr>
                <th scope="col">Hora</th>
                <th scope="col">Nível</th>
                <th scope="col">Origem</th>
                <th scope="col">Mensagem</th>
              </tr>
            </thead>
            <tbody>
              @for (l of linhas(); track l.id) {
                <tr [attr.data-nivel]="l.nivel" [attr.data-id]="l.id">
                  <td>{{ l.criado_em | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                  <td>{{ rotuloNivel(l.nivel) }}</td>
                  <td [title]="l.origem">{{ rotuloOrigem(l.origem) }}</td>
                  <td>
                    <button type="button" class="logs__linha" data-acao="expandir" [attr.aria-expanded]="aberta(l.id)" (click)="alternar(l.id)">{{ primeiraLinha(l.mensagem) }}</button>
                  </td>
                </tr>
                @if (aberta(l.id)) {
                  <tr [attr.data-detalhe]="l.id">
                    <td colspan="4">
                      <pre data-bloco="mensagem">{{ l.mensagem }}</pre>
                      @if (l.traceback) {
                        <pre data-bloco="traceback">{{ l.traceback }}</pre>
                      }
                    </td>
                  </tr>
                }
              }
            </tbody>
          </table>
        </div>
        @if (proximo() !== null) {
          <div class="otz-secao__acoes">
            <button class="otz-botao otz-botao--secundario" type="button" data-acao="mais" [disabled]="carregando()" (click)="buscar(proximo())">
              <i class="pi pi-angle-down" aria-hidden="true"></i>Carregar mais
            </button>
          </div>
        }
      }
    </section>
  `,
})
export class LogsDoCliente implements OnInit {
  private readonly servico = inject(LogsService);
  private readonly acesso = inject(AcessoNaFicha);
  private readonly destruida = inject(DestroyRef);

  protected readonly niveis = NIVEIS_MINIMOS;
  protected readonly periodos = PERIODOS;
  protected readonly rotuloOrigem = rotuloDaOrigem;
  protected readonly filtro = signal<FiltroLogs>({ ...FILTRO_PADRAO });
  protected readonly linhas = signal<LinhaLog[]>([]);
  protected readonly proximo = signal<number | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal<string | null>(null);
  private readonly abertas = signal<ReadonlySet<number>>(new Set());
  // Só a resposta do pedido mais recente vale (troca de filtro com uma página a caminho)
  private pedido = 0;

  ngOnInit(): void {
    this.buscar(null);
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value ?? '';
  }

  protected nivelDe(evento: Event): NivelMinimo {
    const valor = this.valorDe(evento);
    return this.niveis.some((n) => n.valor === valor) ? (valor as NivelMinimo) : 'INFO';
  }

  protected rotuloNivel(nivel: string): string {
    return Object.hasOwn(ROTULO_NIVEL, nivel) ? ROTULO_NIVEL[nivel as keyof typeof ROTULO_NIVEL] : nivel;
  }

  protected primeiraLinha(mensagem: string): string {
    return mensagem.split('\n', 1)[0];
  }

  protected aberta(id: number): boolean {
    return this.abertas().has(id);
  }

  protected alternar(id: number): void {
    this.abertas.update((a) => {
      const nova = new Set(a);
      if (!nova.delete(id)) nova.add(id);
      return nova;
    });
  }

  protected mudar(parte: Partial<FiltroLogs> & { periodo?: PeriodoLog }): void {
    const novo = { ...this.filtro(), ...parte };
    if (JSON.stringify(novo) === JSON.stringify(this.filtro())) return;
    this.filtro.set(novo);
    // De/Até só valem no período "intervalo"
    if (novo.periodo !== 'intervalo' && ('desde' in parte || 'ate' in parte)) return;
    this.buscar(null);
  }

  protected buscar(antesDe: number | null): void {
    const pedido = ++this.pedido;
    this.carregando.set(true);
    this.erro.set(null);
    if (antesDe === null) {
      this.linhas.set([]);
      this.proximo.set(null);
      this.abertas.set(new Set());
    }
    this.servico
      .pagina(this.filtro(), antesDe, LIMITES_LOGS.pagina, false, { context: this.acesso.httpContext() })
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (p) => {
          if (pedido !== this.pedido) return;
          this.linhas.update((l) => [...l, ...(Array.isArray(p?.itens) ? p.itens : [])]);
          this.proximo.set(typeof p?.proximo === 'number' ? p.proximo : null);
          this.carregando.set(false);
        },
        error: (e: unknown) => {
          if (pedido !== this.pedido) return;
          this.erro.set(mensagemErro(e, 'Não foi possível carregar os logs deste cliente.'));
          this.carregando.set(false);
        },
      });
  }
}

// Spec O, O6: a aba Técnico da ficha de UM cliente: Conversas (técnico) e Logs, só do cliente, lidos pelo acesso da F4 (só de ver, auditado). Os logs do sistema (sem cliente) e os dos outros
// clientes nunca aparecem aqui; ficam em Administração › Logs.
@Component({
  selector: 'app-tecnico-do-cliente',
  imports: [RouterLink, AbasDaFicha, AvisoDoAcesso, ConversasTecnicasDoCliente, LogsDoCliente, UsoDaIaNaAgenda],
  changeDetection: ChangeDetectionStrategy.OnPush,
  // O AcessoNaFicha vem do pai da ficha (FichaDoClienteRaiz): um acesso por visita, não por aba (spec U5 lote 3, U7)
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div>
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Técnico</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    <app-aviso-do-acesso [acesso]="acesso" />

    @if (acesso.modo()) {
      <span class="otz-segmentado" role="group" aria-label="Parte da aba">
        <button type="button" class="otz-segmentado__opcao" data-parte-botao="conversas" [attr.aria-pressed]="parte() === 'conversas'" (click)="parte.set('conversas')">Conversas (técnico)</button>
        <button type="button" class="otz-segmentado__opcao" data-parte-botao="logs" [attr.aria-pressed]="parte() === 'logs'" (click)="parte.set('logs')">Logs</button>
        <button type="button" class="otz-segmentado__opcao" data-parte-botao="uso-da-ia" [attr.aria-pressed]="parte() === 'uso-da-ia'" (click)="parte.set('uso-da-ia')">Uso da IA na agenda</button>
      </span>
      @if (parte() === 'conversas') {
        <app-conversas-tecnicas-do-cliente />
      } @else if (parte() === 'uso-da-ia') {
        <app-uso-da-ia-na-agenda />
      } @else {
        <app-logs-do-cliente />
      }
    }
  `,
})
export class TecnicoDoCliente implements OnInit {
  protected readonly acesso = inject(AcessoNaFicha);
  private readonly equipe = inject(EquipeService);
  readonly clienteId = input.required<number>();

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);
  protected readonly parte = signal<Parte>('conversas');

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
    this.acesso.abrir(this.clienteId());
  }
}
