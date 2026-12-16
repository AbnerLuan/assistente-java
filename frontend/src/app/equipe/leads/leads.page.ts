import { ChangeDetectionStrategy, Component, DestroyRef, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router } from '@angular/router';
import { catchError, map, of, switchMap, tap } from 'rxjs';
import { FiltroDeLeads, LeadDoSite, ListaDeLeads, MotivoDaPerda, NichoDoLead, StatusDoLead } from '../../core/api';
import { Confirmacao } from '../../shared/confirmacao';
import { apararComoServidor, caracteres } from '../../shared/aparar';
import { LeadNovo } from './lead-novo';
import {
  LeadsNovosService,
  LeadsService,
  MOTIVOS_DA_PERDA,
  NICHOS_DO_LEAD,
  PERIODOS_DO_LEAD,
  STATUS_DO_LEAD,
  STATUS_PADRAO,
  classeDoStatus,
  erroDosLeads,
  notaCortada,
  origemDoLead,
  quandoRelativo,
  rotuloDoMotivo,
  rotuloDoNicho,
  rotuloDoStatus,
  rotuloDoVolume,
  whatsappFormatado,
} from './leads.service';

const LIMITE_DA_NOTA = 500;
const PERIODOS_VALIDOS = [7, 30, 90];

// O filtro como a URL o guarda: sem "status" é o padrão (novo e em contato); "todos" é sem filtro de status.
export function filtroDaUrl(query: { get(nome: string): string | null }): FiltroDeLeads {
  const bruto = query.get('status');
  const validos = STATUS_DO_LEAD.map((s) => s.valor);
  const status: StatusDoLead[] =
    bruto === null ? [...STATUS_PADRAO] : bruto === 'todos' ? [] : (bruto.split(',').filter((s) => (validos as string[]).includes(s)) as StatusDoLead[]);
  const nicho = query.get('nicho') ?? '';
  const dias = Number(query.get('dias'));
  const pagina = Math.floor(Number(query.get('pagina')));
  return {
    status: bruto !== null && bruto !== 'todos' && !status.length ? [...STATUS_PADRAO] : status,
    nicho: NICHOS_DO_LEAD.some((n) => n.valor === nicho) ? (nicho as NichoDoLead) : '',
    dias: PERIODOS_VALIDOS.includes(dias) ? dias : 0,
    busca: (query.get('busca') ?? '').slice(0, 60),
    pagina: Number.isFinite(pagina) && pagina >= 1 ? pagina : 1,
  };
}

// Os parâmetros da URL de um filtro: só o que foge do padrão aparece.
export function queryDoFiltro(filtro: FiltroDeLeads): Record<string, string | null> {
  const padrao = filtro.status.length === STATUS_PADRAO.length && STATUS_PADRAO.every((s) => filtro.status.includes(s));
  return {
    status: padrao ? null : filtro.status.length ? filtro.status.join(',') : 'todos',
    nicho: filtro.nicho || null,
    dias: filtro.dias ? String(filtro.dias) : null,
    busca: filtro.busca.trim() || null,
    pagina: filtro.pagina > 1 ? String(filtro.pagina) : null,
  };
}

type Modo = 'status' | 'nota';

// Spec LD, LD4: a tela "Leads do site" da equipe. Lista (mais nova primeiro) com filtros na URL, "Abrir conversa" (o link wa.me já vem na lista e abre em nova aba no próprio clique, sem esperar a
// API; a chamada que muda o status sai em paralelo), mudar status (com motivo quando perdido), anotar e, no "…", apagar (só o dono; o servidor confere). O WhatsApp aparece aqui e só aqui:
// o e-mail de aviso nunca o leva.
@Component({
  selector: 'app-leads-page',
  imports: [LeadNovo],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--otz-space-lg);
      min-width: 0;
    }
    .leads__filtros {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(11rem, 1fr));
      gap: var(--otz-space-md);
      align-items: end;
    }
    .leads__topo {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-sm);
      align-items: center;
      justify-content: space-between;
    }
    .leads__acoes {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-xs);
      align-items: center;
    }
    .leads__mais {
      position: relative;
    }
    .leads__mais > summary {
      list-style: none;
      cursor: pointer;
    }
    .leads__mais > summary::-webkit-details-marker {
      display: none;
    }
    .leads__mais-menu {
      position: absolute;
      right: 0;
      z-index: 2;
      display: flex;
      flex-direction: column;
      min-width: 9rem;
      padding: var(--otz-space-xs);
      border: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
      background-color: var(--otz-color-bg-surface);
    }
    .leads__nota {
      max-width: 16rem;
      overflow-wrap: anywhere;
    }
    .leads__whatsapp {
      white-space: nowrap;
    }
    .leads__editor {
      display: flex;
      flex-wrap: wrap;
      gap: var(--otz-space-md);
      align-items: flex-end;
    }
    .leads__editor .otz-campo {
      min-width: 12rem;
    }
    .leads__editor--nota .otz-campo {
      flex: 1 1 24rem;
    }
    .leads__paginas {
      display: flex;
      gap: var(--otz-space-sm);
      align-items: center;
      justify-content: flex-end;
    }
    /* No celular (390 px) cada lead vira um cartão, com "Abrir conversa" como botão principal */
    @media (max-width: 640px) {
      .leads__tabela thead {
        position: absolute;
        width: 1px;
        height: 1px;
        overflow: hidden;
        clip-path: inset(50%);
      }
      .leads__tabela,
      .leads__tabela tbody,
      .leads__tabela tr,
      .leads__tabela td {
        display: block;
        width: 100%;
      }
      .leads__tabela tr.leads__linha {
        display: flex;
        flex-direction: column;
        gap: var(--otz-space-2xs);
        padding: var(--otz-space-md);
        margin-block-end: var(--otz-space-sm);
        border: var(--otz-border-width-thin) solid var(--otz-color-border-subtle);
        border-radius: var(--otz-radius-md);
      }
      .leads__tabela td {
        height: auto;
        padding: var(--otz-space-2xs) var(--otz-space-none);
        border-top: none;
      }
      .leads__tabela td[data-rotulo]::before {
        content: attr(data-rotulo) ': ';
        color: var(--otz-color-text-secondary);
        font-size: var(--otz-font-size-sm);
      }
      .leads__tabela td.leads__celula-acoes {
        order: -1;
      }
      .leads__tabela td.leads__celula-acoes::before,
      .leads__tabela td.leads__celula-nome::before {
        content: none;
      }
      .leads__celula-nome {
        font-weight: var(--otz-font-weight-medium);
      }
      .leads__abrir {
        width: 100%;
        justify-content: center;
      }
      .leads__acoes {
        flex-direction: column;
        align-items: stretch;
      }
      .leads__nota {
        max-width: none;
      }
      .leads__tabela tr.leads__editor-linha {
        display: block;
        margin-block-end: var(--otz-space-sm);
      }
    }
  `,
  template: `
    <header class="otz-cabecalho-pagina">
      <div class="leads__topo">
        <div>
          <h1 class="otz-cabecalho-pagina__titulo" data-titulo>Leads do site</h1>
          <p class="otz-cabecalho-pagina__subtitulo">
            Quem deixou o contato no formulário da página de venda, ou chamou pelo botão do WhatsApp. O WhatsApp só aparece aqui: o e-mail de aviso não o leva.
          </p>
        </div>
        <button class="otz-botao" type="button" data-cadastrar-lead (click)="cadastrando.set(!cadastrando())">
          <i class="pi pi-plus" aria-hidden="true"></i>Cadastrar lead
        </button>
      </div>
    </header>

    @if (cadastrando()) {
      <app-lead-novo (criado)="aoCadastrar()" (cancelado)="cadastrando.set(false)" />
    }

    <form class="otz-card leads__filtros" data-filtros (submit)="buscar($event)" role="search" aria-label="Filtros dos leads">
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="leads-status">Status</label>
        <select class="otz-campo__controle" id="leads-status" data-filtro-status (change)="mudarStatus($event)">
          <option value="padrao" [selected]="valorDoStatus() === 'padrao'">Novos e em contato</option>
          @for (s of statusDisponiveis; track s.valor) {
            <option [value]="s.valor" [selected]="valorDoStatus() === s.valor">{{ s.rotulo }}</option>
          }
          <option value="todos" [selected]="valorDoStatus() === 'todos'">Todos</option>
        </select>
      </div>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="leads-nicho">Tipo de negócio</label>
        <select class="otz-campo__controle" id="leads-nicho" data-filtro-nicho (change)="mudarNicho($event)">
          <option value="" [selected]="filtro().nicho === ''">Todos</option>
          @for (n of nichos; track n.valor) {
            <option [value]="n.valor" [selected]="filtro().nicho === n.valor">{{ n.rotulo }}</option>
          }
        </select>
      </div>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="leads-periodo">Período</label>
        <select class="otz-campo__controle" id="leads-periodo" data-filtro-dias (change)="mudarDias($event)">
          @for (p of periodos; track p.valor) {
            <option [value]="p.valor" [selected]="filtro().dias === p.valor">{{ p.rotulo }}</option>
          }
        </select>
      </div>
      <div class="otz-campo">
        <label class="otz-campo__rotulo" for="leads-busca">Buscar por nome ou número</label>
        <input class="otz-campo__controle" id="leads-busca" type="search" maxlength="60" autocomplete="off" data-filtro-busca [value]="busca()" (input)="busca.set(valorDe($event))" />
      </div>
      <div class="leads__acoes">
        <button class="otz-botao otz-botao--secundario" type="submit" data-buscar>Buscar</button>
      </div>
    </form>

    @if (erro()) {
      <div class="otz-mensagem otz-mensagem--erro" role="alert" data-erro><i class="pi pi-times-circle" aria-hidden="true"></i><span>{{ erro() }}</span></div>
    }

    @if (carregando() && !lista()) {
      <section class="otz-card" aria-label="Leads"><div class="otz-estado" aria-busy="true"><p class="otz-estado__titulo">Carregando os leads</p></div></section>
    } @else if (lista(); as l) {
      @if (!l.leads.length) {
        <section class="otz-card" aria-label="Leads">
          <div class="otz-estado" data-vazio>
            @if (temFiltroAlemDoPadrao()) {
              <p class="otz-estado__titulo">Nenhum lead com esses filtros</p>
              <p class="otz-estado__texto">Mude os filtros para ver os outros.</p>
            } @else {
              <p class="otz-estado__titulo">Nenhum lead ainda. Quem preencher o formulário do site aparece aqui.</p>
            }
          </div>
        </section>
      } @else {
        <section class="otz-card" aria-label="Leads">
          <p class="otz-kpi__referencia" data-total>{{ l.total }} {{ l.total === 1 ? 'lead' : 'leads' }}</p>
          <div class="otz-tabela-rolagem">
            <table class="otz-tabela leads__tabela" data-tabela>
              <thead>
                <tr>
                  <th scope="col">Quando</th>
                  <th scope="col">Nome</th>
                  <th scope="col">WhatsApp</th>
                  <th scope="col">Negócio</th>
                  <th scope="col">Mensagens por dia</th>
                  <th scope="col">Status</th>
                  <th scope="col">Origem</th>
                  <th scope="col">Nota</th>
                  <th scope="col">Ações</th>
                </tr>
              </thead>
              <tbody>
                @for (lead of l.leads; track lead.id) {
                  <tr class="leads__linha" [attr.data-lead]="lead.id">
                    <td data-rotulo="Quando" data-quando [title]="lead.atualizado_em">{{ quando(lead) }}</td>
                    <td class="leads__celula-nome" data-nome>{{ lead.nome }}@if (lead.envios > 1) { <span class="otz-kpi__referencia"> · {{ lead.envios }} envios</span> }</td>
                    <td class="leads__whatsapp" data-rotulo="WhatsApp" data-whatsapp>{{ whatsapp(lead) }}</td>
                    <td data-rotulo="Negócio" data-nicho>{{ nicho(lead) }}</td>
                    <td data-rotulo="Mensagens por dia" data-volume>{{ volume(lead) }}</td>
                    <td data-rotulo="Status">
                      <span class="otz-tag otz-tag--pequena" [class]="classe(lead)" data-status>{{ rotuloStatus(lead) }}</span>
                      @if (lead.motivo_perda) { <span class="otz-kpi__referencia" data-motivo> · {{ motivo(lead) }}</span> }
                    </td>
                    <td data-rotulo="Origem" data-origem>{{ origem(lead) }}</td>
                    <td class="leads__nota" data-rotulo="Nota" data-nota [title]="lead.nota ?? ''">{{ nota(lead) }}</td>
                    <td class="leads__celula-acoes">
                      <div class="leads__acoes">
                        <a
                          class="otz-botao leads__abrir"
                          data-abrir-conversa
                          [href]="lead.link_conversa"
                          target="_blank"
                          rel="noopener noreferrer"
                          (click)="abrirConversa(lead)"
                          ><i class="pi pi-whatsapp" aria-hidden="true"></i>Abrir conversa</a
                        >
                        <button class="otz-botao otz-botao--secundario" type="button" data-mudar-status (click)="abrirEditor(lead, 'status')">Mudar status</button>
                        <button class="otz-botao otz-botao--secundario" type="button" data-anotar (click)="abrirEditor(lead, 'nota')">Anotar</button>
                        <details class="leads__mais" data-mais>
                          <summary class="otz-botao otz-botao--secundario otz-botao--icone" aria-label="Mais ações" title="Mais ações"><i class="pi pi-ellipsis-h" aria-hidden="true"></i></summary>
                          <div class="leads__mais-menu">
                            <button class="otz-botao otz-botao--perigo" type="button" data-apagar (click)="apagar(lead)">Apagar</button>
                          </div>
                        </details>
                      </div>
                    </td>
                  </tr>
                  @if (editor(); as e) {
                    @if (e.id === lead.id) {
                      <tr class="leads__editor-linha" data-editor>
                        <td colspan="9">
                          <form class="leads__editor" [class.leads__editor--nota]="e.modo === 'nota'" (submit)="salvarEditor($event, lead)">
                            @if (e.modo === 'status') {
                              <div class="otz-campo">
                                <label class="otz-campo__rotulo" [for]="'status-' + lead.id">Status</label>
                                <select class="otz-campo__controle" [id]="'status-' + lead.id" data-editor-status (change)="editarStatus($event)">
                                  @for (s of statusDisponiveis; track s.valor) {
                                    <option [value]="s.valor" [selected]="s.valor === e.status">{{ s.rotulo }}</option>
                                  }
                                </select>
                              </div>
                              @if (e.status === 'perdido') {
                                <div class="otz-campo" [class.otz-campo--invalido]="erroDoEditor()">
                                  <label class="otz-campo__rotulo" [for]="'motivo-' + lead.id">Motivo da perda</label>
                                  <select class="otz-campo__controle" [id]="'motivo-' + lead.id" data-editor-motivo (change)="editarMotivo($event)">
                                    <option value="" [selected]="!e.motivo">Escolha o motivo</option>
                                    @for (m of motivos; track m.valor) {
                                      <option [value]="m.valor" [selected]="m.valor === e.motivo">{{ m.rotulo }}</option>
                                    }
                                  </select>
                                  @if (erroDoEditor()) {
                                    <p class="otz-campo__erro" role="alert" data-erro-editor><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erroDoEditor() }}</span></p>
                                  }
                                </div>
                              }
                            } @else {
                              <div class="otz-campo" [class.otz-campo--invalido]="erroDoEditor()">
                                <label class="otz-campo__rotulo" [for]="'nota-' + lead.id">Nota (até 500 caracteres)</label>
                                <textarea class="otz-campo__controle" rows="3" maxlength="500" [id]="'nota-' + lead.id" data-editor-nota [value]="e.nota" (input)="editarNota($event)"></textarea>
                                @if (erroDoEditor()) {
                                  <p class="otz-campo__erro" role="alert" data-erro-editor><i class="pi pi-exclamation-circle" aria-hidden="true"></i><span>{{ erroDoEditor() }}</span></p>
                                }
                              </div>
                            }
                            <div class="leads__acoes">
                              <button class="otz-botao" type="submit" data-salvar-editor [disabled]="salvando()">Salvar</button>
                              <button class="otz-botao otz-botao--secundario" type="button" data-cancelar-editor (click)="editor.set(null)">Cancelar</button>
                            </div>
                          </form>
                        </td>
                      </tr>
                    }
                  }
                }
              </tbody>
            </table>
          </div>
          @if (l.total > l.por_pagina) {
            <div class="leads__paginas" data-paginas>
              <button class="otz-botao otz-botao--secundario" type="button" data-pagina-anterior [disabled]="l.pagina <= 1" (click)="irParaPagina(l.pagina - 1)">Anterior</button>
              <span class="otz-kpi__referencia">Página {{ l.pagina }} de {{ totalDePaginas(l) }}</span>
              <button class="otz-botao otz-botao--secundario" type="button" data-pagina-proxima [disabled]="l.pagina >= totalDePaginas(l)" (click)="irParaPagina(l.pagina + 1)">Próxima</button>
            </div>
          }
        </section>
      }
    }
  `,
})
export class LeadsPage {
  private readonly servico = inject(LeadsService);
  private readonly novos = inject(LeadsNovosService);
  private readonly confirmacao = inject(Confirmacao);
  private readonly rota = inject(ActivatedRoute);
  private readonly roteador = inject(Router);
  private readonly destruir = inject(DestroyRef);

  protected readonly statusDisponiveis = STATUS_DO_LEAD;
  protected readonly nichos = NICHOS_DO_LEAD;
  protected readonly periodos = PERIODOS_DO_LEAD;
  protected readonly motivos = MOTIVOS_DA_PERDA;

  protected readonly filtro = signal<FiltroDeLeads>(filtroDaUrl(new URLSearchParams()));
  protected readonly busca = signal('');
  protected readonly lista = signal<ListaDeLeads | null>(null);
  protected readonly carregando = signal(false);
  protected readonly erro = signal('');
  protected readonly agora = signal(new Date());
  protected readonly cadastrando = signal(false);
  protected readonly editor = signal<{ id: number; modo: Modo; status: StatusDoLead; motivo: MotivoDaPerda | ''; nota: string } | null>(null);
  protected readonly erroDoEditor = signal('');
  protected readonly salvando = signal(false);

  // Cada mudança da URL recarrega; só a resposta da carga mais recente vale (o switchMap descarta a anterior).
  constructor() {
    this.rota.queryParamMap
      .pipe(
        map((q) => filtroDaUrl(q)),
        tap((f) => {
          this.filtro.set(f);
          this.busca.set(f.busca);
          this.carregando.set(true);
          this.erro.set('');
        }),
        switchMap((f) =>
          this.servico.listar(f).pipe(
            catchError((e: unknown) => {
              this.erro.set(erroDosLeads(e));
              return of(null);
            }),
          ),
        ),
        takeUntilDestroyed(this.destruir),
      )
      .subscribe((lista) => this.receber(lista));
  }

  private receber(lista: ListaDeLeads | null): void {
    this.carregando.set(false);
    if (!lista) return;
    this.lista.set(lista);
    this.agora.set(new Date());
    this.novos.atualizar(lista.novos);
  }

  private recarregar(): void {
    this.servico.listar(this.filtro()).subscribe({
      next: (lista) => this.receber(lista),
      error: (e: unknown) => this.erro.set(erroDosLeads(e)),
    });
  }

  // --- filtros (ficam na URL) ---

  protected valorDoStatus(): string {
    const s = this.filtro().status;
    if (!s.length) return 'todos';
    if (s.length === STATUS_PADRAO.length && STATUS_PADRAO.every((x) => s.includes(x))) return 'padrao';
    return s[0];
  }

  protected temFiltroAlemDoPadrao(): boolean {
    const f = this.filtro();
    return !!(f.nicho || f.dias || f.busca.trim()) || (f.status.length > 0 && this.valorDoStatus() !== 'padrao');
  }

  private ir(mudanca: Partial<FiltroDeLeads>): void {
    const novo = { ...this.filtro(), pagina: 1, ...mudanca };
    void this.roteador.navigate([], { relativeTo: this.rota, queryParams: queryDoFiltro(novo) });
  }

  protected valorDe(evento: Event): string {
    return (evento.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected mudarStatus(evento: Event): void {
    const v = this.valorDe(evento);
    this.ir({ status: v === 'padrao' ? [...STATUS_PADRAO] : v === 'todos' ? [] : [v as StatusDoLead] });
  }

  protected mudarNicho(evento: Event): void {
    this.ir({ nicho: this.valorDe(evento) as NichoDoLead | '' });
  }

  protected mudarDias(evento: Event): void {
    this.ir({ dias: Number(this.valorDe(evento)) });
  }

  protected buscar(evento: Event): void {
    evento.preventDefault();
    this.ir({ busca: this.busca() });
  }

  protected irParaPagina(pagina: number): void {
    this.ir({ pagina });
  }

  protected totalDePaginas(l: ListaDeLeads): number {
    return Math.max(1, Math.ceil(l.total / l.por_pagina));
  }

  // --- o que cada linha mostra ---

  protected quando(l: LeadDoSite): string {
    return quandoRelativo(l.atualizado_em, this.agora());
  }
  protected whatsapp(l: LeadDoSite): string {
    return whatsappFormatado(l.whatsapp);
  }
  protected nicho(l: LeadDoSite): string {
    return rotuloDoNicho(l.nicho);
  }
  protected volume(l: LeadDoSite): string {
    return rotuloDoVolume(l.volume);
  }
  protected rotuloStatus(l: LeadDoSite): string {
    return rotuloDoStatus(l.status);
  }
  protected classe(l: LeadDoSite): string {
    return classeDoStatus(l.status);
  }
  protected motivo(l: LeadDoSite): string {
    return rotuloDoMotivo(l.motivo_perda);
  }
  protected origem(l: LeadDoSite): string {
    return origemDoLead(l);
  }
  protected nota(l: LeadDoSite): string {
    return notaCortada(l.nota);
  }

  // --- ações ---

  // O link já veio na lista e o <a target="_blank"> o abre no próprio clique (sem esperar a API, para não cair no bloqueio de pop-up); aqui só sai, em paralelo, a chamada que muda o status.
  protected abrirConversa(lead: LeadDoSite): void {
    this.servico.abrirConversa(lead.id).subscribe({
      next: () => this.recarregar(),
      error: (e: unknown) => this.erro.set(erroDosLeads(e)),
    });
  }

  protected abrirEditor(lead: LeadDoSite, modo: Modo): void {
    this.erroDoEditor.set('');
    this.editor.set({ id: lead.id, modo, status: lead.status, motivo: lead.motivo_perda ?? '', nota: lead.nota ?? '' });
  }

  protected editarStatus(evento: Event): void {
    this.editor.update((e) => (e ? { ...e, status: this.valorDe(evento) as StatusDoLead } : e));
    this.erroDoEditor.set('');
  }

  protected editarMotivo(evento: Event): void {
    this.editor.update((e) => (e ? { ...e, motivo: this.valorDe(evento) as MotivoDaPerda | '' } : e));
    this.erroDoEditor.set('');
  }

  protected editarNota(evento: Event): void {
    this.editor.update((e) => (e ? { ...e, nota: this.valorDe(evento) } : e));
    this.erroDoEditor.set('');
  }

  protected salvarEditor(evento: Event, lead: LeadDoSite): void {
    evento.preventDefault();
    const e = this.editor();
    if (!e || e.id !== lead.id || this.salvando()) return;
    let mudanca;
    if (e.modo === 'status') {
      if (e.status === 'perdido' && !e.motivo) {
        this.erroDoEditor.set('Escolha o motivo da perda.');
        return;
      }
      mudanca = e.status === 'perdido' ? { status: e.status, motivo_perda: e.motivo as MotivoDaPerda } : { status: e.status };
    } else {
      const nota = apararComoServidor(e.nota);
      if (caracteres(nota) > LIMITE_DA_NOTA) {
        this.erroDoEditor.set('A nota tem no máximo 500 caracteres.');
        return;
      }
      mudanca = { nota: nota === '' ? null : nota };
    }
    this.salvando.set(true);
    this.servico.alterar(lead.id, mudanca).subscribe({
      next: () => {
        this.salvando.set(false);
        this.editor.set(null);
        this.recarregar();
      },
      error: (erro: unknown) => {
        this.salvando.set(false);
        this.erroDoEditor.set(erroDosLeads(erro));
      },
    });
  }

  protected apagar(lead: LeadDoSite): void {
    this.confirmacao
      .perguntar({
        titulo: `Apagar o lead ${lead.nome}?`,
        mensagem: 'O lead sai do sistema de vez: nome, número e nota. Não tem volta. Só o dono da equipe apaga.',
        confirmar: 'Apagar de vez',
        perigo: true,
      })
      .subscribe((sim) => {
        if (!sim) return;
        this.erro.set('');
        this.servico.apagar(lead.id).subscribe({
          next: () => this.recarregar(),
          error: (e: unknown) => this.erro.set(erroDosLeads(e)),
        });
      });
  }

  protected aoCadastrar(): void {
    this.cadastrando.set(false);
    this.recarregar();
  }
}
