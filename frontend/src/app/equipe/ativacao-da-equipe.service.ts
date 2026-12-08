import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { EstadoDaEtapa, EtapaDaAtivacao } from '../core/api';

// Spec X, lote 2 (DXL2.2): a equipe marca as duas etapas da ativação que ela mesma faz (serviços conferidos e conversa de ativação). Responde com as seis etapas.
@Injectable({ providedIn: 'root' })
export class AtivacaoDaEquipeService {
  private readonly http = inject(HttpClient);

  marcar(
    clienteId: number,
    etapa: 'servicos_conferidos' | 'conversa_de_ativacao',
    estado: EstadoDaEtapa,
    marcadaPara?: string | null,
  ): Observable<EtapaDaAtivacao[]> {
    const corpo: { estado: EstadoDaEtapa; marcada_para?: string | null } = { estado };
    if (etapa === 'conversa_de_ativacao') corpo.marcada_para = marcadaPara ?? null;
    return this.http.put<EtapaDaAtivacao[]>(`/api/equipe/clientes/${clienteId}/ativacao/etapas/${etapa}`, corpo);
  }
}
