import { Injectable, effect, inject, signal, untracked } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Subscription, catchError, map, of, switchMap, timer } from 'rxjs';
import { PerfilInstalacao, Status } from './api';
import { AuthService } from './auth.service';

export const INTERVALO_STATUS_MS = 30_000;

// Spec 10: só os dois valores do contrato; ausente, null ou desconhecido é null (menu comum).
export function perfilDoStatus(s: Status | null | undefined): PerfilInstalacao | null {
  const p = s?.perfil;
  return p === 'PESSOAL' || p === 'ATENDIMENTO' ? p : null;
}

@Injectable({ providedIn: 'root' })
export class StatusService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);

  readonly status = signal<Status | null>(null);
  readonly erro = signal(false);

  private assinatura: Subscription | null = null;

  constructor() {
    // Só consulta com sessão ativa; ao sair, para o polling.
    effect(() => {
      const autenticado = this.auth.autenticado();
      untracked(() => (autenticado ? this.iniciar() : this.parar()));
    });
  }

  // Força uma consulta agora (ex.: depois de autorizar ou excluir uma conversa).
  atualizar(): void {
    if (!this.auth.autenticado()) return;
    this.assinatura?.unsubscribe();
    this.assinatura = null;
    this.iniciar();
  }

  private iniciar(): void {
    if (this.assinatura) return;
    this.assinatura = timer(0, INTERVALO_STATUS_MS)
      .pipe(
        switchMap(() =>
          this.http.get<unknown>('/api/status').pipe(
            // 200 com corpo que não é um objeto de status (vazio, null, proxy) conta como erro.
            map((s) => (s && typeof s === 'object' && !Array.isArray(s) ? (s as Status) : null)),
            catchError(() => of(null)),
          ),
        ),
      )
      .subscribe((s) => {
        if (s) {
          this.status.set(s);
          this.erro.set(false);
        } else {
          this.erro.set(true);
        }
      });
  }

  private parar(): void {
    this.assinatura?.unsubscribe();
    this.assinatura = null;
    this.status.set(null);
    this.erro.set(false);
  }
}
