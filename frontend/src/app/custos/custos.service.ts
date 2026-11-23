import { Injectable, inject, signal } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Custos } from '../core/api';
import { mensagemErro } from '../shared/erro';

export const DIAS_DA_SERIE = 30;
// Spec 40, D8: os períodos do seletor
export const PERIODOS_CUSTOS = [7, 30, 90] as const;

@Injectable({ providedIn: 'root' })
export class CustosService {
  private readonly http = inject(HttpClient);

  readonly custos = signal<Custos | null>(null);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);
  // O período da última carga pedida; a tela lê daqui os rótulos e a tabela
  readonly dias = signal<number>(DIAS_DA_SERIE);

  carregar(dias: number = this.dias()): void {
    this.dias.set(dias);
    this.carregando.set(true);
    this.erro.set(null);
    const params = new HttpParams().set('dias', dias);
    this.http.get<Custos>('/api/custos', { params }).subscribe({
      next: (c) => {
        // Resposta de um período antigo que chegou atrasada não pode sobrescrever a atual
        if (dias !== this.dias()) return;
        this.custos.set(c);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (dias !== this.dias()) return;
        this.erro.set(mensagemErro(e, 'Não foi possível carregar os custos.'));
        this.carregando.set(false);
      },
    });
  }
}
