import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, shareReplay, tap } from 'rxjs';
import { Agente, AgenteEntrada, Conversa, Opcoes } from '../core/api';
import { mensagemErro } from '../shared/erro';

const BASE = '/api/agentes';

@Injectable({ providedIn: 'root' })
export class AgentesService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<Agente[]>([]);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  private opcoes$: Observable<Opcoes> | null = null;

  carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.http.get<Agente[]>(BASE).subscribe({
      next: (agentes) => {
        this.lista.set(agentes);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.erro.set(mensagemErro(e, 'Não foi possível carregar os agentes.'));
        this.carregando.set(false);
      },
    });
  }

  // Modelos, ferramentas e tipos de destino mudam só com deploy: uma consulta por sessão basta.
  opcoes(): Observable<Opcoes> {
    // shareReplay refaz a consulta se a anterior falhou, então erro não fica em cache. Com refCount,
    // a tela que sai com a consulta em voo (e sem outro interessado) a cancela (spec 24a, CA24a.25);
    // a resposta que já chegou continua em cache.
    this.opcoes$ ??= this.http
      .get<Opcoes>('/api/opcoes')
      .pipe(shareReplay({ bufferSize: 1, refCount: true }));
    return this.opcoes$;
  }

  obter(id: number): Observable<Agente> {
    return this.http.get<Agente>(`${BASE}/${id}`);
  }

  criar(dados: AgenteEntrada): Observable<Agente> {
    return this.http.post<Agente>(BASE, dados).pipe(tap((a) => this.substituir(a)));
  }

  salvar(id: number, dados: AgenteEntrada): Observable<Agente> {
    return this.http.put<Agente>(`${BASE}/${id}`, dados).pipe(tap((a) => this.substituir(a)));
  }

  excluir(id: number): Observable<void> {
    return this.http
      .delete<void>(`${BASE}/${id}`)
      .pipe(tap(() => this.lista.update((l) => l.filter((a) => a.id !== id))));
  }

  duplicar(id: number): Observable<Agente> {
    return this.http
      .post<Agente>(`${BASE}/${id}/duplicar`, {})
      .pipe(tap((a) => this.substituir(a)));
  }

  conversas(id: number): Observable<Conversa[]> {
    return this.http.get<Conversa[]>(`${BASE}/${id}/conversas`);
  }

  listar(): Observable<Agente[]> {
    return this.http.get<Agente[]>(BASE).pipe(tap((l) => this.lista.set(l)));
  }

  private substituir(agente: Agente): void {
    this.lista.update((l) => {
      const i = l.findIndex((a) => a.id === agente.id);
      if (i < 0) return [...l, agente];
      const copia = [...l];
      copia[i] = agente;
      return copia;
    });
  }
}
