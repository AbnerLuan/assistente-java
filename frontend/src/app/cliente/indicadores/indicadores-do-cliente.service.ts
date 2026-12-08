import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { mensagemErro } from '../../shared/erro';

// Spec O, O4 (CAO4.2): os indicadores do painel do cliente, na língua do dono e só dos números dele (GET /api/cliente/indicadores). Nada de saúde do sistema, p90, falha ou custo.
export interface IndicadoresDoCliente {
  periodo: { desde: string; ate: string; dias: number };
  numero_id: number | null;
  numeros: { numero_id: number; apelido: string }[];
  conversas_atendidas: number;
  // [dia da semana: 0 = segunda][hora 0..23], em mensagens do contato
  mapa_hora: number[][];
  por_dia: { dia: string; conversas: number; respondidas_ia: number; respondidas_equipe: number }[];
  resolvidas_pela_ia: { ligada: boolean; conversas: number; resolvidas: number; taxa: number | null };
  // total = passagens; conversas = as conversas distintas que passaram (11 passagens em 5 conversas)
  transferencias: {
    total: number;
    conversas?: number;
    por_motivo: { motivo: string; texto: string; total: number }[];
    // Spec X lote 3 (DXL3.5): a equipe escreveu ou assumiu pelo painel; não é passagem
    assumidas_pela_equipe?: { total: number; conversas: number };
  };
  espera_apos_transferencia: { mediana_s: number | null; amostras: number };
  // Spec X lote 3 (DXL3.8): do período; null com a função desligada ou com um número escolhido (contam o cliente inteiro)
  retomadas?: { enviadas: number; responderam: number } | null;
  avaliacoes?: { marcados: number; pre_agendados: number } | null;
}

export interface PorAtendente {
  periodo: { desde: string; ate: string; dias: number };
  numero_id: number | null;
  atendentes: { nome: string; conversas: number; respostas: number; tempo_de_resposta_mediana_s: number | null }[];
}

const BASE = '/api/cliente/indicadores';

interface Pedido {
  desde: string;
  ate: string;
  numeroId: number | null;
}

function params(p: Pedido): HttpParams {
  let h = new HttpParams().set('desde', p.desde).set('ate', p.ate);
  if (p.numeroId !== null) h = h.set('numero_id', String(p.numeroId));
  return h;
}

@Injectable({ providedIn: 'root' })
export class IndicadoresDoClienteService {
  private readonly http = inject(HttpClient);

  readonly dados = signal<IndicadoresDoCliente | null>(null);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);
  // null: ainda não carregou (ou não é o responsável); a lista vazia é "ninguém da equipe respondeu no período"
  readonly atendentes = signal<PorAtendente | null>(null);
  readonly exportando = signal(false);
  readonly erroExportar = signal<string | null>(null);

  // Só a resposta do pedido mais recente vale: a de antes de trocar o período é descartada
  private carga = 0;
  private cargaAtendentes = 0;
  private exibido: Pedido | null = null;

  carregar(desde: string, ate: string, numeroId: number | null, comAtendentes: boolean): void {
    const carga = ++this.carga;
    const pedido = { desde, ate, numeroId };
    this.carregando.set(true);
    this.erro.set(null);
    this.http.get<IndicadoresDoCliente>(BASE, { params: params(pedido) }).subscribe({
      next: (dados) => {
        if (carga !== this.carga) return;
        this.dados.set(dados);
        this.exibido = pedido;
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregando.set(false);
        // Com outro período, os números antigos enganariam: saem e fica o erro
        this.dados.set(null);
        this.exibido = null;
        this.erro.set(
          e instanceof HttpErrorResponse && e.status === 403
            ? 'Seu usuário não tem acesso aos indicadores. Peça ao responsável da conta.'
            : mensagemErro(e, 'Não foi possível carregar os indicadores.'),
        );
      },
    });
    this.carregarAtendentes(pedido, comAtendentes);
  }

  // Só o responsável da conta recebe; o servidor responde 403 aos outros (e a tela nem pergunta)
  private carregarAtendentes(pedido: Pedido, comAtendentes: boolean): void {
    const carga = ++this.cargaAtendentes;
    this.atendentes.set(null);
    if (!comAtendentes) return;
    this.http.get<PorAtendente>(`${BASE}/por-atendente`, { params: params(pedido) }).subscribe({
      next: (r) => {
        if (carga === this.cargaAtendentes) this.atendentes.set(r);
      },
      error: () => {
        if (carga === this.cargaAtendentes) this.atendentes.set(null);
      },
    });
  }

  // O CSV vem com a sessão (cabeçalho do interceptor): baixado como blob e salvo pelo navegador
  exportar(): void {
    const ultimo = this.exibido;
    if (!ultimo || this.exportando()) return;
    this.exportando.set(true);
    this.erroExportar.set(null);
    this.http.get(`${BASE}.csv`, { params: params(ultimo), responseType: 'blob' }).subscribe({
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
        this.erroExportar.set(mensagemErro(e, 'Não foi possível baixar o CSV.'));
      },
    });
  }
}
