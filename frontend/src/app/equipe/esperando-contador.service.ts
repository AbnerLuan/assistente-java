import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { EMPTY, Subscription, catchError, of, switchMap, timer } from 'rxjs';

// A leitura passa por todos os clientes (GET /api/equipe/esperando): o contador do menu consulta de minuto em minuto, não a cada 30 s como a fila de um cliente.
export const INTERVALO_ESPERANDO_CONTADOR_MS = 60_000;

// Spec U5, U24: quantas conversas esperam a equipe, em todos os clientes (o contador do item "Esperando a equipe"). O Shell liga só para a equipe no ATENDIMENTO; falha de rede não zera o número.
@Injectable({ providedIn: 'root' })
export class EsperandoContadorService {
  private readonly http = inject(HttpClient);

  // null: ainda não consultou (o menu não mostra contador).
  readonly total = signal<number | null>(null);
  readonly temFila = computed(() => (this.total() ?? 0) > 0);

  private acompanhamento: Subscription | null = null;

  acompanhar(ativo: boolean): void {
    if (!ativo) {
      this.acompanhamento?.unsubscribe();
      this.acompanhamento = null;
      this.total.set(null);
      return;
    }
    if (this.acompanhamento) return;
    this.acompanhamento = timer(0, INTERVALO_ESPERANDO_CONTADOR_MS)
      .pipe(
        switchMap(() =>
          this.http.get<{ total?: unknown }>('/api/equipe/esperando').pipe(
            catchError((e: unknown) => {
              // 401, 403 e 404 não passam com o tempo: para de consultar. Rede e 5xx tentam de novo no próximo intervalo.
              if (e instanceof HttpErrorResponse && [401, 403, 404].includes(e.status)) {
                this.acompanhamento?.unsubscribe();
                this.acompanhamento = null;
                this.total.set(null);
                return EMPTY;
              }
              return of(null);
            }),
          ),
        ),
      )
      .subscribe((fila) => {
        if (fila && typeof fila.total === 'number') this.total.set(fila.total);
      });
  }
}
