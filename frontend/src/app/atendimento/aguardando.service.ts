import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Subscription, catchError, of, switchMap, timer } from 'rxjs';
import { ClienteAguardando } from '../core/api';
import { mensagemErro } from '../shared/erro';

const URL = '/api/atendimento/aguardando';

// O contador do menu se atualiza neste intervalo enquanto o painel está aberto no ATENDIMENTO.
export const INTERVALO_AGUARDANDO_MS = 30_000;

// Fila "Aguardando atendente" (spec 07): clientes transferidos que o atendente ainda não respondeu,
// a espera mais longa primeiro. O Shell liga o acompanhamento só no perfil ATENDIMENTO, com sessão.
@Injectable({ providedIn: 'root' })
export class AguardandoService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<ClienteAguardando[]>([]);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);
  // Spec 37, D2: quando a fila foi atualizada e, se a atualização falhou com a fila na tela, desde quando.
  readonly atualizadoEm = signal<Date | null>(null);
  readonly falhaDesde = signal<Date | null>(null);
  // null: ainda não consultou (o menu não mostra contador).
  readonly total = signal<number | null>(null);

  readonly temFila = computed(() => (this.total() ?? 0) > 0);

  private acompanhamento: Subscription | null = null;
  // Só a resposta da carga mais recente vale.
  private carga = 0;

  // silencioso: a atualização periódica não mostra "Carregando" nem troca a lista por um erro.
  carregar(silencioso = false): void {
    const carga = ++this.carga;
    if (!silencioso) {
      this.carregando.set(true);
      this.erro.set(null);
    }
    this.http.get<ClienteAguardando[]>(URL).subscribe({
      next: (lista) => {
        if (carga !== this.carga) return;
        this.aplicar(lista);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        if (carga !== this.carga) return;
        this.carregando.set(false);
        if (!silencioso || !this.lista().length) {
          this.erro.set(mensagemErro(e, 'Não foi possível carregar a fila de clientes aguardando.'));
        } else if (!this.falhaDesde()) {
          this.falhaDesde.set(new Date());
        }
      },
    });
  }

  // Liga (ou desliga) a consulta periódica do contador.
  acompanhar(ativo: boolean): void {
    if (!ativo) {
      this.acompanhamento?.unsubscribe();
      this.acompanhamento = null;
      this.carga++;
      this.lista.set([]);
      this.total.set(null);
      this.erro.set(null);
      this.carregando.set(false);
      return;
    }
    if (this.acompanhamento) return;
    this.acompanhamento = timer(0, INTERVALO_AGUARDANDO_MS)
      .pipe(switchMap(() => this.http.get<ClienteAguardando[]>(URL).pipe(catchError(() => of(null)))))
      .subscribe((lista) => {
        if (lista) this.aplicar(lista);
      });
  }

  private aplicar(lista: ClienteAguardando[]): void {
    const valida = Array.isArray(lista) ? lista : [];
    this.lista.set(valida);
    this.total.set(valida.length);
    this.erro.set(null);
    this.atualizadoEm.set(new Date());
    this.falhaDesde.set(null);
  }
}
