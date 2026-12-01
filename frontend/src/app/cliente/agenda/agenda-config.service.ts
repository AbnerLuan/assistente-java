import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  AgendaConfigIn,
  ConfiguracaoDaAgendaOut,
  RecursoDaAgenda,
  RecursoDaAgendaIn,
  ServicoDaAgenda,
  ServicoDaAgendaIn,
  SituacaoDaAgenda,
  SugestaoDeServicos,
} from './agenda.tipos';

const BASE = '/api/cliente/agenda';

// Spec AG2: as nove rotas de configurar a agenda do cliente (sempre a agenda dele: as rotas não levam id de agenda).
@Injectable({ providedIn: 'root' })
export class AgendaConfigService {
  private readonly http = inject(HttpClient);

  obter(): Observable<ConfiguracaoDaAgendaOut> {
    return this.http.get<ConfiguracaoDaAgendaOut>(`${BASE}/configuracao`);
  }

  gravar(corpo: AgendaConfigIn): Observable<ConfiguracaoDaAgendaOut> {
    return this.http.put<ConfiguracaoDaAgendaOut>(`${BASE}/configuracao`, corpo);
  }

  criarRecurso(corpo: RecursoDaAgendaIn): Observable<RecursoDaAgenda> {
    return this.http.post<RecursoDaAgenda>(`${BASE}/recursos`, corpo);
  }

  gravarRecurso(id: number, corpo: RecursoDaAgendaIn): Observable<RecursoDaAgenda> {
    return this.http.put<RecursoDaAgenda>(`${BASE}/recursos/${id}`, corpo);
  }

  criarServico(corpo: ServicoDaAgendaIn): Observable<ServicoDaAgenda> {
    return this.http.post<ServicoDaAgenda>(`${BASE}/servicos`, corpo);
  }

  gravarServico(id: number, corpo: ServicoDaAgendaIn): Observable<ServicoDaAgenda> {
    return this.http.put<ServicoDaAgenda>(`${BASE}/servicos/${id}`, corpo);
  }

  ligar(): Observable<SituacaoDaAgenda> {
    return this.http.post<SituacaoDaAgenda>(`${BASE}/ligar`, {});
  }

  desligar(): Observable<SituacaoDaAgenda> {
    return this.http.post<SituacaoDaAgenda>(`${BASE}/desligar`, {});
  }

  // Nunca grava: só devolve nomes para a pessoa escolher (spec AG2, DAG2.11)
  sugerir(): Observable<SugestaoDeServicos> {
    return this.http.post<SugestaoDeServicos>(`${BASE}/servicos/sugestao`, {});
  }
}
