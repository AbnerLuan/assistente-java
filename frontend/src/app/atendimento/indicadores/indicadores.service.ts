import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { HttpClient, HttpContext, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Indicadores, SaudeIndicadores, SemRespostaAgora, SombraIndicadores } from '../../core/api';
import { mensagemErro } from '../../shared/erro';
import { CONTEXTO_DA_FICHA } from '../contexto-da-ficha';

const BASE = '/api/atendimento/indicadores';

// Cópias de constantes do backend (cada campo diz o arquivo e a constante de origem): a ajuda e o
// seletor de período citam estes valores; trocar lá exige trocar aqui.
export const LIMITES_INDICADORES = {
  // modulos/atendimento/indicadores.py, SEM_RESPOSTA_MIN (15)
  semRespostaMin: 15,
  // modulos/atendimento/indicadores.py, PERIODO_MAX_DIAS (90)
  periodoMaxDias: 90,
  // modulos/atendimento/indicadores.py, PERIODO_PADRAO_DIAS (7)
  periodoPadraoDias: 7,
};

// "Sem resposta agora" e a saúde do sistema se atualizam sozinhos neste intervalo.
export const INTERVALO_INDICADORES_MS = 60_000;

// Linhas de "Sem resposta agora" na tela; "Ver todas" pede até o máximo da API.
export const SEM_RESPOSTA_NA_TELA = 10;
export const SEM_RESPOSTA_TODAS = 200;

export type PresetPeriodo = 'hoje' | '7d' | '30d' | 'personalizado';

export interface FiltroIndicadores {
  preset: PresetPeriodo;
  // AAAA-MM-DD; só valem no personalizado.
  desde: string | null;
  ate: string | null;
  numeroId: number | null;
}

export const FILTRO_INDICADORES_PADRAO: FiltroIndicadores = {
  preset: '7d',
  desde: null,
  ate: null,
  numeroId: null,
};

interface FiltroPedido {
  desde: string;
  ate: string;
  numeroId: number | null;
}

function mesmoFiltro(a: FiltroPedido | null, b: FiltroPedido | null): boolean {
  return !!a && !!b && a.desde === b.desde && a.ate === b.ate && a.numeroId === b.numeroId;
}

// Data local (do navegador) como AAAA-MM-DD, sem passar por UTC.
export function dataIso(d: Date): string {
  const mes = String(d.getMonth() + 1).padStart(2, '0');
  const dia = String(d.getDate()).padStart(2, '0');
  return `${d.getFullYear()}-${mes}-${dia}`;
}

function menosDias(d: Date, dias: number): Date {
  const copia = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  copia.setDate(copia.getDate() - dias);
  return copia;
}

// O período pedido ao servidor. Personalizado inválido devolve a mensagem para o usuário.
export function periodoDoFiltro(
  filtro: FiltroIndicadores,
  hoje = new Date(),
): { desde: string; ate: string } | { erro: string } {
  if (filtro.preset === 'hoje') return { desde: dataIso(hoje), ate: dataIso(hoje) };
  if (filtro.preset === '30d') return { desde: dataIso(menosDias(hoje, 29)), ate: dataIso(hoje) };
  if (filtro.preset === '7d') {
    return { desde: dataIso(menosDias(hoje, LIMITES_INDICADORES.periodoPadraoDias - 1)), ate: dataIso(hoje) };
  }
  const { desde, ate } = filtro;
  const valida = (v: string | null) => !!v && /^\d{4}-\d{2}-\d{2}$/.test(v) && !Number.isNaN(Date.parse(v));
  if (!valida(desde) || !valida(ate)) return { erro: 'Escolha as duas datas do período.' };
  if (desde! > ate!) return { erro: 'A data inicial precisa ser igual ou anterior à final.' };
  const dias = Math.round((Date.parse(ate!) - Date.parse(desde!)) / 86_400_000) + 1;
  if (dias > LIMITES_INDICADORES.periodoMaxDias) {
    return { erro: `Escolha um período de até ${LIMITES_INDICADORES.periodoMaxDias} dias.` };
  }
  return { desde: desde!, ate: ate! };
}

function textoDoErro(e: unknown, padrao: string): string {
  if (e instanceof HttpErrorResponse && e.status === 403) {
    return 'Seu usuário não tem acesso à visão geral do atendimento. Peça ao administrador do painel.';
  }
  return mensagemErro(e, padrao);
}

@Injectable({ providedIn: 'root' })
export class IndicadoresService {
  private readonly http = inject(HttpClient);
  // Spec O, O4: na aba Indicadores da ficha o serviço é uma instância própria da aba e cada pedido leva o token do acesso da equipe a esse cliente
  private readonly ficha = inject(CONTEXTO_DA_FICHA, { optional: true });
  // Ao sair da aba (ou trocar de cliente) o que ainda está em voo é cancelado: nada do cliente anterior chega ao novo
  private readonly destruida = inject(DestroyRef);

  private contexto(): { context?: HttpContext } {
    return this.ficha ? { context: this.ficha.httpContext() } : {};
  }

  readonly dados = signal<Indicadores | null>(null);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  readonly semResposta = signal<SemRespostaAgora | null>(null);
  readonly erroSemResposta = signal<string | null>(null);
  readonly todasSemResposta = signal(false);

  readonly exportando = signal(false);
  readonly erroExportar = signal<string | null>(null);

  // Só a resposta do pedido mais recente vale: a de antes de trocar o filtro é descartada.
  private carga = 0;
  private cargaSemResposta = 0;
  // O último pedido (é o que "Tentar de novo" refaz) e o filtro dos dados na tela, que só muda quando
  // uma carga chega: o ao vivo, a lista e a exportação seguem o que está na tela.
  private ultimo: FiltroPedido | null = null;
  private exibido: FiltroPedido | null = null;
  // O número do último pedido da lista "Sem resposta agora".
  private numeroDaLista: number | null | undefined = undefined;

  private params(desde: string, ate: string, numeroId: number | null): HttpParams {
    let params = new HttpParams().set('desde', desde).set('ate', ate);
    if (numeroId !== null) params = params.set('numero_id', String(numeroId));
    return params;
  }

  carregar(desde: string, ate: string, numeroId: number | null): void {
    const carga = ++this.carga;
    const pedido = { desde, ate, numeroId };
    this.ultimo = pedido;
    this.carregando.set(true);
    this.erro.set(null);
    this.http.get<Indicadores>(BASE, { params: this.params(desde, ate, numeroId), ...this.contexto() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (dados) => {
        if (carga !== this.carga) return;
        this.dados.set(dados);
        this.exibido = pedido;
        this.carregando.set(false);
        // Um "Ver todas" no meio da carga pediu a lista do número antigo
        if (this.numeroDaLista !== numeroId) this.carregarSemResposta(numeroId);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregando.set(false);
        // Spec 18: numa recarga (mesmo período e número) a tela continua com os dados que já mostrava,
        // e o erro aparece junto. Com outro filtro, os dados antigos enganariam: sai tudo e fica o erro.
        if (!mesmoFiltro(pedido, this.exibido)) {
          this.dados.set(null);
          this.exibido = null;
          this.cargaSemResposta++;
          this.semResposta.set(null);
        }
        this.erro.set(textoDoErro(e, 'Não foi possível carregar a visão geral.'));
      },
    });
    // Trocando de número com dados na tela, a lista (mais leve) chegaria antes e ficaria ao lado dos
    // destaques do número antigo: ela só é pedida no `next`, junto com os dados novos.
    if (this.dados() && numeroId !== this.exibido?.numeroId) {
      this.cargaSemResposta++;
      this.semResposta.set(null);
      this.erroSemResposta.set(null);
      this.numeroDaLista = undefined;
      return;
    }
    this.carregarSemResposta(numeroId);
  }

  recarregar(): void {
    if (this.ultimo) this.carregar(this.ultimo.desde, this.ultimo.ate, this.ultimo.numeroId);
  }

  // A atualização automática: só a saúde (e o sombra) e a lista ao vivo, sem refazer o resto.
  atualizarAoVivo(): void {
    const exibido = this.exibido;
    // Com uma carga em andamento, ela mesma traz a saúde e a lista; a resposta do ao vivo, de outro
    // filtro, poderia chegar depois e se misturar aos dados novos.
    if (!exibido || !this.dados() || this.carregando()) return;
    const carga = this.carga;
    const params = this.params(exibido.desde, exibido.ate, exibido.numeroId).set('so_saude', 'true');
    this.http.get<{ saude: SaudeIndicadores; sombra: SombraIndicadores }>(BASE, { params, ...this.contexto() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (r) => {
        if (carga !== this.carga) return;
        this.dados.update((d) => (d ? { ...d, saude: r.saude, sombra: r.sombra } : d));
      },
      // Falha passageira: fica a saúde anterior, e o próximo ciclo tenta de novo
      error: () => undefined,
    });
    this.carregarSemResposta(exibido.numeroId);
  }

  // Spec 18: cada visita à tela começa com as 10 primeiras, mesmo que a anterior tenha pedido todas.
  voltarAoInicioDaLista(): void {
    this.todasSemResposta.set(false);
    // A lista longa e o erro da visita anterior não ficam na tela: a seção mostra que carrega.
    this.cargaSemResposta++;
    this.semResposta.set(null);
    this.erroSemResposta.set(null);
  }

  verTodasSemResposta(): void {
    this.todasSemResposta.set(true);
    this.carregarSemResposta();
  }

  // Sem argumento, segue o número dos dados na tela (ou, antes da primeira carga, o do pedido).
  carregarSemResposta(numeroId: number | null = (this.exibido ?? this.ultimo)?.numeroId ?? null): void {
    const carga = ++this.cargaSemResposta;
    // A lista (ou o erro) de outro número não fica ao lado dos dados deste enquanto o pedido corre.
    if (numeroId !== this.numeroDaLista) {
      this.semResposta.set(null);
      this.erroSemResposta.set(null);
    }
    this.numeroDaLista = numeroId;
    let params = new HttpParams().set(
      'limite',
      String(this.todasSemResposta() ? SEM_RESPOSTA_TODAS : SEM_RESPOSTA_NA_TELA),
    );
    if (numeroId !== null) params = params.set('numero_id', String(numeroId));
    this.http.get<SemRespostaAgora>(`${BASE}/sem-resposta`, { params, ...this.contexto() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (r) => {
        if (carga !== this.cargaSemResposta) return;
        this.semResposta.set(r);
        this.erroSemResposta.set(null);
      },
      error: (e: unknown) => {
        if (carga !== this.cargaSemResposta) return;
        this.erroSemResposta.set(textoDoErro(e, 'Não foi possível carregar quem está sem resposta.'));
      },
    });
  }

  // O CSV vem com a sessão (cabeçalho do interceptor): baixado como blob e salvo pelo navegador.
  exportar(): void {
    const ultimo = this.exibido;
    if (!ultimo || this.exportando()) return;
    this.exportando.set(true);
    this.erroExportar.set(null);
    const params = this.params(ultimo.desde, ultimo.ate, ultimo.numeroId);
    this.http.get(`${BASE}.csv`, { params, responseType: 'blob', ...this.contexto() }).pipe(takeUntilDestroyed(this.destruida)).subscribe({
      next: (blob) => {
        this.exportando.set(false);
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = `indicadores-${ultimo.desde}-a-${ultimo.ate}.csv`;
        a.click();
        URL.revokeObjectURL(url);
      },
      error: (e: unknown) => {
        this.exportando.set(false);
        this.erroExportar.set(textoDoErro(e, 'Não foi possível exportar o CSV.'));
      },
    });
  }
}
