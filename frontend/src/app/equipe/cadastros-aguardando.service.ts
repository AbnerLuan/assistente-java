import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { EMPTY, Subscription, catchError, of, switchMap, timer } from 'rxjs';
import { FilaDeCadastros } from '../core/api';
import { EquipeService } from './equipe.service';

// O contador do item "Cadastros" se atualiza neste intervalo enquanto o painel está aberto para a equipe.
export const INTERVALO_CADASTROS_MS = 60_000;

// Spec U3, D12 e CAU3.2: quantos cadastros aguardam a aprovação da equipe (da fila de GET /api/equipe/cadastros, a mesma da tela
// "Cadastros para aprovar"; desde a K1, só os de formulário enviado). O Shell liga o acompanhamento só para o administrador no ATENDIMENTO; falha de rede não derruba nem zera o número.
@Injectable({ providedIn: 'root' })
export class CadastrosAguardandoService {
  private readonly equipe = inject(EquipeService);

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
    this.acompanhamento = timer(0, INTERVALO_CADASTROS_MS)
      .pipe(
        switchMap(() =>
          this.equipe.cadastros().pipe(
            catchError((e: unknown) => {
              // 401, 403 e 404 não passam com o tempo (sessão vencida, sem permissão, rota inexistente): para de consultar. Rede e 5xx tentam de novo no próximo intervalo.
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
      .subscribe((fila: FilaDeCadastros | null) => {
        // Spec K1: o contador conta quem já enviou o formulário (esperando a equipe); quem ainda preenche não pede nada da equipe
        if (fila && Array.isArray(fila.cadastros)) this.total.set(fila.cadastros.filter((c) => c.formulario?.estado === 'enviado').length);
      });
  }
}
