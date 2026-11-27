import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { AceiteDoCliente, ContaDoCliente, TermoVigente } from '../core/api';

// Spec C1: os termos (públicos) e os aceites do cliente da sessão.
@Injectable({ providedIn: 'root' })
export class ContaService {
  private readonly http = inject(HttpClient);

  // prefixo_conexao: com o que o identificador de uma conexão nova começa (vazio para o cliente da instalação)
  conta(): Observable<ContaDoCliente> {
    return this.http.get<ContaDoCliente>('/api/conta');
  }

  termos(): Observable<TermoVigente[]> {
    return this.http.get<TermoVigente[]>('/api/conta/termos');
  }

  texto(documento: string, versao: string): Observable<string> {
    return this.http.get(
      `/api/conta/termos/${encodeURIComponent(documento)}/${encodeURIComponent(versao)}`,
      { responseType: 'text' },
    );
  }

  aceites(): Observable<AceiteDoCliente[]> {
    return this.http.get<AceiteDoCliente[]>('/api/conta/aceites');
  }

  aceitar(documentos: { documento: string; versao: string }[]): Observable<{ ok: boolean }> {
    return this.http.post<{ ok: boolean }>('/api/conta/aceites', { documentos });
  }
}
