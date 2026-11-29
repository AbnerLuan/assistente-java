import { Injectable, inject, signal } from '@angular/core';
import { CONTEXTO_DA_SOMBRA } from './contexto-da-sombra';
import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { AcaoEmpresa, AvaliacaoSugestao, ResumoSugestoes, Sugestao } from '../core/api';
import { mensagemErro } from '../shared/erro';
import { PresetPeriodo, periodoDoFiltro } from './indicadores/indicadores.service';

const BASE = '/api/atendimento/sugestoes';
export const PAGINA_SUGESTOES = 50;

export const ROTULO_AVALIACAO: Record<AvaliacaoSugestao, string> = {
  boa: 'Boa',
  aceitavel: 'Aceitável',
  ruim: 'Ruim',
};

export const ROTULO_ACAO: Record<AcaoEmpresa, string> = {
  responder: 'Responderia',
  nao_responder: 'Não responderia',
  transferir: 'Transferiria',
};

export interface FiltroSombra {
  numeroId: number | null;
  acao: AcaoEmpresa | null;
  semAvaliacao: boolean;
  comErro: boolean;
}

export const FILTRO_SOMBRA_VAZIO: FiltroSombra = { numeroId: null, acao: null, semAvaliacao: false, comErro: false };

// Spec 39, D7: o período do resumo usa os mesmos botões da Visão geral; null = tudo.
export type PeriodoSombra = Exclude<PresetPeriodo, 'personalizado'> | null;

// Intervalo da atualização automática da tela.
export const INTERVALO_SOMBRA_MS = 60_000;

@Injectable({ providedIn: 'root' })
export class SombraService {
  private readonly http = inject(HttpClient);
  // Spec O, O2: na ficha do cliente, os pedidos levam o token do acesso da equipe
  private readonly contexto = inject(CONTEXTO_DA_SOMBRA, { optional: true });

  readonly lista = signal<Sugestao[]>([]);
  readonly resumo = signal<ResumoSugestoes | null>(null);
  readonly filtro = signal<FiltroSombra>(FILTRO_SOMBRA_VAZIO);
  readonly periodo = signal<PeriodoSombra>(null);
  // Última atualização e, se a automática falhou com dados na tela, desde quando.
  readonly atualizadoEm = signal<Date | null>(null);
  readonly falhaDesde = signal<Date | null>(null);
  readonly carregando = signal(false);
  readonly carregandoMais = signal(false);
  readonly erro = signal<string | null>(null);
  // A última página veio cheia: pode haver mais.
  readonly temMais = signal(false);

  // Só a resposta da carga mais recente vale: a de antes de trocar o filtro é descartada.
  private carga = 0;
  // Sobe a cada avaliação (pedida ou gravada): descarta a lista silenciosa pedida antes dela
  private versao = 0;

  private opcoes(): { context?: HttpContext } {
    return this.contexto ? { context: this.contexto.httpContext() } : {};
  }

  private params(filtro: FiltroSombra): HttpParams {
    let params = new HttpParams().set('limite', String(PAGINA_SUGESTOES));
    if (filtro.numeroId !== null) params = params.set('numero_id', String(filtro.numeroId));
    if (filtro.acao !== null) params = params.set('acao', filtro.acao);
    if (filtro.semAvaliacao) params = params.set('sem_avaliacao', 'true');
    if (filtro.comErro) params = params.set('com_erro', 'true');
    // Spec 41 D2: "Tudo" (null) não manda desde
    const preset = this.periodo();
    if (preset !== null) {
      const p = periodoDoFiltro({ preset, desde: null, ate: null, numeroId: null });
      if ('desde' in p) params = params.set('desde', p.desde);
    }
    return params;
  }

  // silencioso: a atualização automática não mostra "Carregando", mantém as páginas já abertas e, se falhar,
  // só avisa que perdeu a conexão.
  carregar(silencioso = false): void {
    // A carga silenciosa não invalida "Carregar mais" nem o resumo: só a normal (troca de filtro) incrementa
    const carga = silencioso ? this.carga : ++this.carga;
    const versao = this.versao;
    const filtro = this.filtro();
    if (!silencioso) {
      this.carregando.set(true);
      this.carregandoMais.set(false);
      this.erro.set(null);
    }
    this.http.get<Sugestao[]>(BASE, { params: this.params(filtro), ...this.opcoes() }).subscribe({
      next: (lista) => {
        if (carga !== this.carga) return;
        // Resposta silenciosa velha: uma avaliação gravada depois do pedido, ou uma carga normal em curso
        if (silencioso && (versao !== this.versao || this.carregando())) return;
        if (silencioso && this.lista().length > lista.length) {
          const ids = new Set(lista.map((s) => s.id));
          this.lista.set([...lista, ...this.lista().filter((s) => !ids.has(s.id) && s.id < (lista.at(-1)?.id ?? 0))]);
        } else {
          this.lista.set(lista);
          this.temMais.set(lista.length === PAGINA_SUGESTOES);
        }
        this.carregando.set(false);
        this.atualizadoEm.set(new Date());
        this.falhaDesde.set(null);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        if (silencioso && this.carregando()) return;
        this.carregando.set(false);
        if (silencioso && this.lista().length) {
          if (!this.falhaDesde()) this.falhaDesde.set(new Date());
          return;
        }
        this.lista.set([]);
        this.temMais.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível carregar as sugestões do modo sombra.'));
      },
    });
    this.carregarResumo();
  }

  carregarMais(): void {
    const ultima = this.lista().at(-1);
    if (!ultima || this.carregandoMais() || this.carregando()) return;
    const carga = this.carga;
    this.carregandoMais.set(true);
    const params = this.params(this.filtro()).set('antes_de', String(ultima.id));
    this.http.get<Sugestao[]>(BASE, { params, ...this.opcoes() }).subscribe({
      next: (lista) => {
        if (carga !== this.carga) return;
        const vistos = new Set(this.lista().map((s) => s.id));
        this.lista.update((atual) => [...atual, ...lista.filter((s) => !vistos.has(s.id))]);
        this.temMais.set(lista.length === PAGINA_SUGESTOES);
        this.carregandoMais.set(false);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregandoMais.set(false);
        this.erro.set(mensagemErro(e, 'Não foi possível carregar mais sugestões.'));
      },
    });
  }

  carregarResumo(): void {
    const carga = this.carga;
    const numeroId = this.filtro().numeroId;
    let params = new HttpParams();
    if (numeroId !== null) params = params.set('numero_id', String(numeroId));
    const preset = this.periodo();
    if (preset !== null) {
      const p = periodoDoFiltro({ preset, desde: null, ate: null, numeroId: null });
      if ('desde' in p) params = params.set('desde', p.desde);
    }
    this.http.get<ResumoSugestoes>(`${BASE}/resumo`, { params, ...this.opcoes() }).subscribe({
      next: (resumo) => {
        if (carga === this.carga) this.resumo.set(resumo);
      },
      // O resumo é complemento: sem ele, a lista continua
      error: () => {
        if (carga === this.carga) this.resumo.set(null);
      },
    });
  }

  definirPeriodo(periodo: PeriodoSombra): void {
    this.periodo.set(periodo);
    // A lista e o resumo, de volta à primeira página
    this.carregar();
  }

  filtrar(parcial: Partial<FiltroSombra>): void {
    this.filtro.update((f) => ({ ...f, ...parcial }));
    this.carregar();
  }

  avaliar(id: number, avaliacao: AvaliacaoSugestao, nota: string | null): Observable<Sugestao> {
    this.versao++;
    return this.http.post<Sugestao>(`${BASE}/${id}/avaliacao`, { avaliacao, nota }, this.opcoes());
  }

  // A sugestão avaliada volta do servidor: troca na lista e atualiza o resumo.
  aplicar(sugestao: Sugestao): void {
    this.versao++;
    this.lista.update((lista) => lista.map((s) => (s.id === sugestao.id ? sugestao : s)));
    this.carregarResumo();
  }
}
