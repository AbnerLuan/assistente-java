import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { AceiteManualNovo, ClienteCriado, ClienteDoSuporte, ClienteNovo } from '../core/api';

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

  // Spec Suporte, S1: a lista da fotografia, na ordem de atenção (a ordem é do servidor); a situação filtra.
  clientesDoSuporte(situacao?: string): Observable<ClienteDoSuporte[]> {
    const params = situacao ? new HttpParams().set('situacao', situacao) : undefined;
    return this.http.get<ClienteDoSuporte[]>('/api/equipe/suporte/clientes', { params });
  }
}
