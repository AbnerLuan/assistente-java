import { Injectable, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, tap } from 'rxjs';
import { SenhaProvisoria, UsuarioCriado, UsuarioEntrada, UsuarioPainel } from '../core/api';
import { mensagemErro } from '../shared/erro';

const BASE = '/api/usuarios';

// Spec 13: usuários do painel. Só o administrador chega a estas rotas.
@Injectable({ providedIn: 'root' })
export class UsuariosService {
  private readonly http = inject(HttpClient);

  readonly lista = signal<UsuarioPainel[]>([]);
  readonly carregando = signal(false);
  readonly erro = signal<string | null>(null);

  carregar(): void {
    this.carregando.set(true);
    this.erro.set(null);
    this.http.get<UsuarioPainel[]>(BASE).subscribe({
      next: (lista) => {
        this.lista.set(Array.isArray(lista) ? lista : []);
        this.carregando.set(false);
      },
      error: (e: unknown) => {
        this.erro.set(mensagemErro(e, 'Não foi possível carregar os usuários.'));
        this.carregando.set(false);
      },
    });
  }

  criar(entrada: UsuarioEntrada): Observable<UsuarioCriado> {
    return this.http.post<UsuarioCriado>(BASE, entrada).pipe(tap(() => this.carregar()));
  }

  atualizar(id: number, entrada: Partial<UsuarioEntrada>): Observable<UsuarioPainel> {
    return this.http.put<UsuarioPainel>(`${BASE}/${id}`, entrada).pipe(tap(() => this.carregar()));
  }

  excluir(id: number): Observable<void> {
    return this.http.delete<void>(`${BASE}/${id}`).pipe(tap(() => this.carregar()));
  }

  redefinirSenha(id: number): Observable<SenhaProvisoria> {
    return this.http
      .post<SenhaProvisoria>(`${BASE}/${id}/senha`, {})
      .pipe(tap(() => this.carregar()));
  }
}
