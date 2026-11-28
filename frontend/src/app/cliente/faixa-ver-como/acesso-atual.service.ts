import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { AcessoAberto, AcessoAtual } from '../../core/api';

// Spec Suporte, S3: as três rotas da própria sessão de acesso (GET/DELETE /api/equipe/acesso-atual e o "passar a editar"). Nada daqui guarda o token: quem o recebe o entrega ao AuthService.
@Injectable({ providedIn: 'root' })
export class AcessoAtualService {
  private readonly http = inject(HttpClient);

  atual(): Observable<AcessoAtual> {
    return this.http.get<AcessoAtual>('/api/equipe/acesso-atual');
  }

  encerrar(): Observable<void> {
    return this.http.delete<void>('/api/equipe/acesso-atual');
  }

  passarParaEditar(motivo: string): Observable<AcessoAberto> {
    return this.http.post<AcessoAberto>('/api/equipe/acesso-atual/editar', { motivo });
  }
}
