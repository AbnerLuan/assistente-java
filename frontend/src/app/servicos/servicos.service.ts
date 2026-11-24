import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { ResultadoTeste, Servico, ServicoEntrada } from '../core/api';
import { mensagemErro } from '../shared/erro';

const BASE = '/api/servicos';

// Quanto o bot espera o serviço responder. Cópia de constante do backend, citada só pela ajuda.
export const PRAZO_SERVICO = {
  // roteamento.py, TIMEOUT_SERVICO (10)
  segundos: 10,
};

@Injectable({ providedIn: 'root' })
export class ServicosService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<Servico[]>([]);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.http.get<Servico[]>(BASE).subscribe({
      next: (servicos) => {
        this.lista.set(servicos);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.erro.set(mensagemErro(e, 'Não foi possível carregar os serviços.'));
        this.carregando.set(false);
      },
    });
  }

  listar(): Observable<Servico[]> {
    return this.http.get<Servico[]>(BASE).pipe(tap((l) => this.lista.set(l)));
  }

  obter(id: number): Observable<Servico> {
    return this.http.get<Servico>(`${BASE}/${id}`);
  }

  criar(dados: ServicoEntrada): Observable<Servico> {
    return this.http.post<Servico>(BASE, dados).pipe(tap((s) => this.substituir(s)));
  }

  salvar(id: number, dados: ServicoEntrada): Observable<Servico> {
    return this.http.put<Servico>(`${BASE}/${id}`, dados).pipe(tap((s) => this.substituir(s)));
  }

  excluir(id: number): Observable<void> {
    return this.http
      .delete<void>(`${BASE}/${id}`)
      .pipe(tap(() => this.lista.update((l) => l.filter((s) => s.id !== id))));
  }

  testar(id: number): Observable<ResultadoTeste> {
    return this.http.post<ResultadoTeste>(`${BASE}/${id}/testar`, {});
  }

  // Spec 40, D7: testa a configuração do formulário, sem id e sem gravar nada.
  testarSemSalvar(
    config: Pick<ServicoEntrada, 'nome' | 'webhook_url' | 'headers' | 'permite_rede_interna'>,
  ): Observable<ResultadoTeste> {
    return this.http.post<ResultadoTeste>(`${BASE}/testar`, config);
  }

  private substituir(servico: Servico): void {
    this.lista.update((l) => {
      const i = l.findIndex((s) => s.id === servico.id);
      if (i < 0) return [...l, servico];
      const copia = [...l];
      copia[i] = servico;
      return copia;
    });
  }
}
