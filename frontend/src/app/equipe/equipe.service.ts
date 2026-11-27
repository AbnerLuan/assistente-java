import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AceiteManualNovo,
  ClienteCriado,
  ClienteNovo,
  DecisaoDoCadastro,
  FichaDoCadastro,
  FilaDeCadastros,
} from '../core/api';

// Spec C1: rotas da equipe sobre clientes. Nada daqui guarda a resposta: a senha temporária fica só na tela que a pediu.
@Injectable({ providedIn: 'root' })
export class EquipeService {
  private readonly http = inject(HttpClient);

  criarCliente(cliente: ClienteNovo): Observable<ClienteCriado> {
    return this.http.post<ClienteCriado>('/api/equipe/clientes', cliente);
  }

  registrarAceite(clienteId: number, aceite: AceiteManualNovo): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>(`/api/equipe/clientes/${clienteId}/aceites`, aceite);
  }

  // Spec C3: a fila de aprovação (só a equipe; o servidor responde 403 "master" aos demais)
  cadastros(): Observable<FilaDeCadastros> {
    return this.http.get<FilaDeCadastros>('/api/equipe/cadastros');
  }

  cadastro(id: number): Observable<FichaDoCadastro> {
    return this.http.get<FichaDoCadastro>(`/api/equipe/cadastros/${id}`);
  }

  aprovar(id: number): Observable<DecisaoDoCadastro> {
    return this.http.post<DecisaoDoCadastro>(`/api/equipe/cadastros/${id}/aprovar`, {});
  }

  recusar(id: number, motivo: string): Observable<DecisaoDoCadastro> {
    return this.http.post<DecisaoDoCadastro>(`/api/equipe/cadastros/${id}/recusar`, { motivo });
  }
}
