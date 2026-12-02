import { HttpClient, HttpContext, HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { inteiro, plural } from '../../atendimento/indicadores/formato';
import { FILTRO_INDICADORES_PADRAO, periodoDoFiltro } from '../../atendimento/indicadores/indicadores.service';
import { IndicadoresDaAgendaSecao } from '../../cliente/agenda/indicadores-da-agenda';
import { nomeDoCliente } from '../../core/nome-do-cliente';
import { mensagemErro } from '../../shared/erro';
import { AbasDaFicha } from '../abas-da-ficha';
import { EquipeService } from '../equipe.service';
import { AcessoNaFicha } from '../qualidade-da-ia/acesso-na-ficha';
import { VerComoService } from '../ver-como.service';
import { AvisoDoAcesso } from './aviso-do-acesso';

export const TEXTO_SO_MASTER = 'Só a equipe master vê esta informação.';

const ROTULO_MODO_DA_IA: Record<string, string> = { marca: 'Marca direto', sugere: 'Pré-agendamento', desligada: 'Desligada' };
const ROTULO_FUSO: Record<string, string> = { 'America/Sao_Paulo': 'Horário de Brasília (America/Sao_Paulo)' };

// Spec AG8 (DAG8.6): o retrato da agenda do cliente (GET /api/cliente/agenda/situacao). Só configuração e contagens: nenhum dado de contato. Com a função desligada só `ligada` vem.
export interface SituacaoDaAgenda {
  ligada: boolean;
  agenda_ativa?: boolean;
  modo_ia?: string;
  fuso?: string;
  servicos?: { ativos: number; marcaveis_pela_ia: number };
  recursos?: { profissionais: number; salas: number; equipamentos: number };
  numeros?: { total: number; numero_ids: number[] };
  grupo_configurado?: boolean;
  confirmacao?: { ativa: boolean; hora: string };
  lembrete?: { ativo: boolean; minutos_antes: number | null };
  lista_de_espera?: boolean;
  avisos_ao_dono?: boolean;
}

// Spec AG8 (DAG8.6, CAG8.3): a aba Agenda da ficha de UM cliente: a situação da agenda, os indicadores dos últimos 30 dias e o atalho "Abrir a agenda como o cliente" (o "Ver como" da F4, que abre
// a agenda dele numa aba nova com o acesso auditado). A equipe lê tudo pelo acesso da F4; nenhuma tabela da agenda é lida pela camada da equipe.
@Component({
  selector: 'app-agenda-do-cliente',
  imports: [RouterLink, AbasDaFicha, AvisoDoAcesso, IndicadoresDaAgendaSecao],
  changeDetection: ChangeDetectionStrategy.OnPush,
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
        <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Agenda</h1>
        <p class="otz-cabecalho-pagina__subtitulo" data-cliente>{{ nomeDoCliente(cliente()) }}</p>
      </div>
      <div class="otz-cabecalho-pagina__acoes">
        <a class="otz-botao otz-botao--secundario" [routerLink]="['/equipe/clientes', clienteId()]">Voltar à ficha</a>
      </div>
    </header>

    <app-abas-da-ficha [clienteId]="clienteId()" />

    <app-aviso-do-acesso [acesso]="acesso" />

    @if (acesso.modo()) {
      @if (erro(); as e) {
        <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-agenda>
          <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
        </div>
      } @else if (situacao(); as s) {
        <section class="otz-card" aria-labelledby="ficha-agenda-situacao" data-bloco="situacao">
          <div class="otz-secao__cabecalho"><h2 class="otz-secao__titulo" id="ficha-agenda-situacao">Situação</h2></div>
          @if (!s.ligada) {
            <p data-agenda-desligada>A agenda não está liberada para este cliente. Libere em Administração › Acessos do cliente.</p>
          } @else {
            <dl class="otz-lista-descricao" data-situacao>
              <div><dt>Agenda</dt><dd data-agenda-ativa>{{ s.agenda_ativa ? 'Ativa' : 'Inativa' }}</dd></div>
              <div><dt>Modo da IA</dt><dd data-modo-ia>{{ modoDaIa(s.modo_ia) }}</dd></div>
              <div><dt>Fuso</dt><dd data-fuso>{{ fuso(s.fuso) }}</dd></div>
              @if (s.servicos; as sv) {
                <div><dt>Serviços</dt><dd data-servicos>{{ plural(sv.ativos, 'ativo', 'ativos') }}, {{ plural(sv.marcaveis_pela_ia, 'marcável', 'marcáveis') }} pela IA</dd></div>
              }
              @if (s.recursos; as r) {
                <div><dt>Recursos</dt><dd data-recursos>{{ plural(r.profissionais, 'profissional', 'profissionais') }}, {{ plural(r.salas, 'sala', 'salas') }}, {{ plural(r.equipamentos, 'equipamento', 'equipamentos') }}</dd></div>
              }
              @if (s.numeros; as n) {
                <div><dt>Números apontados</dt><dd data-numeros>{{ inteiro(n.total) }}</dd></div>
              }
              @if (s.confirmacao; as c) {
                <div><dt>Confirmação</dt><dd data-confirmacao>{{ c.ativa ? 'Ligada, às ' + c.hora : 'Desligada' }}</dd></div>
              }
              @if (s.lembrete; as l) {
                <div><dt>Lembrete</dt><dd data-lembrete>{{ l.ativo ? l.minutos_antes + ' min antes' : 'Desligado' }}</dd></div>
              }
              @if (s.lista_de_espera !== undefined) {
                <div><dt>Lista de espera</dt><dd>{{ s.lista_de_espera ? 'Ligada' : 'Desligada' }}</dd></div>
              }
              @if (s.grupo_configurado !== undefined) {
                <div><dt>Grupo da equipe</dt><dd data-grupo>{{ s.grupo_configurado ? 'Configurado' : 'Sem grupo' }}</dd></div>
              }
              @if (s.avisos_ao_dono !== undefined) {
                <div><dt>Avisos ao dono</dt><dd>{{ s.avisos_ao_dono ? 'Ligados' : 'Desligados' }}</dd></div>
              }
            </dl>
            <div class="otz-secao__acoes">
              <button type="button" class="otz-botao" data-abrir-agenda [disabled]="verComo.abrindo() !== null" (click)="verComo.abrir(clienteId(), 'agenda')">
                <i class="pi pi-calendar" aria-hidden="true"></i>Abrir a agenda como o cliente
              </button>
            </div>
            @if (verComo.erro(); as e) {
              <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro-ver-como>
                <i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ e }}</span>
              </div>
            }
          }
        </section>
        @if (s.ligada && periodo(); as p) {
          <app-indicadores-da-agenda [desde]="p.desde" [ate]="p.ate" [contexto]="contexto()" />
        }
      } @else {
        <p role="status" data-carregando-agenda>Carregando…</p>
      }
    }
  `,
})
export class AgendaDoCliente implements OnInit {
  protected readonly acesso = inject(AcessoNaFicha);
  protected readonly verComo = inject(VerComoService);
  private readonly equipe = inject(EquipeService);
  private readonly http = inject(HttpClient);
  private readonly destruida = inject(DestroyRef);
  readonly clienteId = input.required<number>();

  protected readonly nomeDoCliente = nomeDoCliente;
  protected readonly plural = plural;
  protected readonly inteiro = inteiro;
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);
  protected readonly situacao = signal<SituacaoDaAgenda | null>(null);
  protected readonly erro = signal<string | null>(null);
  protected readonly contexto = signal<HttpContext | undefined>(undefined);
  protected modoDaIa(modo: string | undefined): string {
    if (!modo) return 'Sem definição';
    return Object.hasOwn(ROTULO_MODO_DA_IA, modo) ? ROTULO_MODO_DA_IA[modo] : modo;
  }

  protected fuso(fuso: string | undefined): string {
    if (!fuso) return 'Sem definição';
    return Object.hasOwn(ROTULO_FUSO, fuso) ? ROTULO_FUSO[fuso] : fuso;
  }

  private pedida = false;
  protected readonly periodo = computed(() => {
    const p = periodoDoFiltro({ ...FILTRO_INDICADORES_PADRAO, preset: '30d' });
    return 'erro' in p ? null : p;
  });

  constructor() {
    // O token só existe depois de o acesso abrir: o primeiro `modo` marca a hora de pedir (uma vez)
    effect(() => {
      if (!this.acesso.modo() || this.pedida) return;
      this.pedida = true;
      untracked(() => this.carregar());
    });
  }

  ngOnInit(): void {
    this.equipe.ficha(this.clienteId()).subscribe({ next: (f) => this.cliente.set(f.cliente), error: () => undefined });
    this.acesso.abrir(this.clienteId());
  }

  private carregar(): void {
    const contexto = this.acesso.httpContext();
    this.contexto.set(contexto);
    this.http
      .get<SituacaoDaAgenda>('/api/cliente/agenda/situacao', { context: contexto })
      .pipe(takeUntilDestroyed(this.destruida))
      .subscribe({
        next: (s) => this.situacao.set(s),
        error: (e: unknown) =>
          this.erro.set(
            e instanceof HttpErrorResponse && e.status === 404
              ? 'A agenda não está disponível para este cliente.'
              : e instanceof HttpErrorResponse && e.status === 403
                ? TEXTO_SO_MASTER
                : mensagemErro(e, 'Não foi possível carregar a agenda deste cliente.'),
          ),
      });
  }
}
