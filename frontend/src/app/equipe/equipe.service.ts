import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { AcessoAberto, AceiteManualNovo, AtendimentoNovo, ClienteCriado, ClienteDoSuporte, ClienteNovo, FichaDoCliente } from '../core/api';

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

  // Spec Suporte, S2: a ficha vem toda da camada da equipe (abrir a ficha não é acesso ao cliente).
  ficha(clienteId: number): Observable<FichaDoCliente> {
    return this.http.get<FichaDoCliente>(`/api/equipe/suporte/clientes/${clienteId}`);
  }

  // Spec Suporte, S2, D6 e D7: o registro não se edita; o resumo é texto livre e nunca é guardado fora da tela que o digitou.
  registrarAtendimento(clienteId: number, atendimento: AtendimentoNovo): Observable<{ id: number; em: string; canal: string; minutos: number }> {
    return this.http.post<{ id: number; em: string; canal: string; minutos: number }>(
      `/api/equipe/suporte/clientes/${clienteId}/atendimentos`,
      atendimento,
    );
  }

  // Spec F4, D9: abre o acesso da equipe a um cliente (60 min, `ver` ou `editar`) e devolve o token dele; a abertura fica na auditoria do cliente.
  abrirAcesso(clienteId: number, modo: 'ver' | 'editar', motivo?: string): Observable<AcessoAberto> {
    return this.http.post<AcessoAberto>(`/api/equipe/clientes/${clienteId}/acesso`, motivo ? { modo, motivo } : { modo });
  }
}
