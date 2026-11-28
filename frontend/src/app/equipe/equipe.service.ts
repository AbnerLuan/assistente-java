import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AceiteManualNovo,
  AtendimentoNovo,
  ClienteCriado,
  ClienteDoSuporte,
  ClienteNovo,
  DecisaoDoCadastro,
  FichaDoCadastro,
  FichaDoCliente,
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
}
