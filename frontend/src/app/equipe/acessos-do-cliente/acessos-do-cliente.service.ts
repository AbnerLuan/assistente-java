import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

// Spec O, O5: uma função extra de um cliente, como a equipe a vê em Acessos do cliente. As de "liga" têm só `ligada`; as de "limite" têm um número (`limite`, entre 1 e `maximo`).
export interface FuncaoExtra {
  funcao: string;
  rotulo: string;
  descricao: string;
  tipo: 'liga' | 'limite';
  ligada: boolean;
  limite: number | null;
  padrao: number;
  maximo: number | null;
  // O último registro (nulo enquanto a equipe nunca mexeu)
  motivo: string | null;
  por: string | null;
  em: string | null;
}

export interface MudancaDeAcesso {
  funcao: string;
  rotulo: string;
  ligada: boolean;
  limite: number | null;
  motivo: string;
  por: string | null;
  em: string;
}

export interface AcessosDoCliente {
  funcoes: FuncaoExtra[];
  historico: MudancaDeAcesso[];
}

export interface ClienteDaLista {
  id: number;
  nome: string;
  situacao: string;
}

export const MOTIVO_MINIMO = 3;
export const MOTIVO_MAXIMO = 500;

// Os acessos de um cliente (só a equipe; o servidor responde 403 "master" aos demais e a sessão de acesso). A mudança sempre leva o motivo.
@Injectable({ providedIn: 'root' })
export class AcessosDoClienteService {
  private readonly http = inject(HttpClient);

  clientes(): Observable<ClienteDaLista[]> {
    return this.http.get<ClienteDaLista[]>('/api/equipe/clientes');
  }

  acessos(clienteId: number): Observable<AcessosDoCliente> {
    return this.http.get<AcessosDoCliente>(`/api/equipe/clientes/${clienteId}/acessos`);
  }

  ligar(clienteId: number, funcao: string, ligada: boolean, motivo: string): Observable<FuncaoExtra> {
    return this.http.put<FuncaoExtra>(`/api/equipe/clientes/${clienteId}/acessos/${funcao}`, { ligada, motivo });
  }

  ajustarLimite(clienteId: number, funcao: string, limite: number, motivo: string): Observable<FuncaoExtra> {
    return this.http.put<FuncaoExtra>(`/api/equipe/clientes/${clienteId}/acessos/${funcao}`, { limite, motivo });
  }
}
