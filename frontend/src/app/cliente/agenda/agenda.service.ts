import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { ConversaAtendimento } from '../../core/api';
import {
  BloqueioIn,
  BloqueioOut,
  CalendarioDaAgenda,
  CancelarOut,
  CompromissoOut,
  EntradaDaEspera,
  EntradaIn,
  HojeNaAgenda,
  ListaDeEsperaOut,
  RelatorioDeFaltas,
  HorarioSugerido,
  MarcacaoIn,
  MoverIn,
  PreviaDoBloqueio,
  PreviaIn,
  PreviaOut,
} from './agenda.tipos';

const BASE = '/api/cliente/agenda';

// Spec AG3: o calendário. Datas "AAAA-MM-DD" e horas "AAAA-MM-DDTHH:MM" sempre no fuso da agenda (o servidor converte).
@Injectable({ providedIn: 'root' })
export class AgendaService {
  private readonly http = inject(HttpClient);

  calendario(): Observable<CalendarioDaAgenda> {
    return this.http.get<CalendarioDaAgenda>(BASE);
  }

  compromissos(de: string, ate: string, recursoId: number | null, cancelados: boolean): Observable<CompromissoOut[]> {
    let params = new HttpParams().set('de', de).set('ate', ate);
    if (recursoId !== null) params = params.set('recurso_id', recursoId);
    if (cancelados) params = params.set('cancelados', true);
    return this.http.get<CompromissoOut[]>(`${BASE}/compromissos`, { params });
  }

  compromissosDaConversa(conversaId: number): Observable<CompromissoOut[]> {
    return this.http.get<CompromissoOut[]>(`${BASE}/compromissos`, { params: new HttpParams().set('conversa_id', conversaId) });
  }

  bloqueios(de: string, ate: string): Observable<BloqueioOut[]> {
    return this.http.get<BloqueioOut[]>(`${BASE}/bloqueios`, { params: new HttpParams().set('de', de).set('ate', ate) });
  }

  // recurso_id: quem a equipe escolheu (o motor só oferece com essa pessoa); compromisso_id: em Mover, o próprio compromisso não conta como ocupado
  horarios(servicoId: number, data: string, recursoId: number | null, compromissoId: number | null = null): Observable<HorarioSugerido[]> {
    let params = new HttpParams().set('servico_id', servicoId).set('data', data);
    if (recursoId !== null) params = params.set('recurso_id', recursoId);
    if (compromissoId !== null) params = params.set('compromisso_id', compromissoId);
    return this.http.get<HorarioSugerido[]>(`${BASE}/horarios`, { params });
  }

  // A rota que já existe (nome sem acento e telefone com ou sem o nono dígito); só com atendimento_conversas
  buscarConversas(busca: string): Observable<ConversaAtendimento[]> {
    return this.http.get<ConversaAtendimento[]>('/api/atendimento/conversas', { params: new HttpParams().set('busca', busca).set('limite', 8) });
  }

  // Spec AG5: o relatório de faltas do período (datas AAAA-MM-DD no fuso da agenda, inclusivas, até 366 dias)
  faltas(de: string, ate: string): Observable<RelatorioDeFaltas> {
    return this.http.get<RelatorioDeFaltas>(`${BASE}/faltas`, { params: new HttpParams().set('de', de).set('ate', ate) });
  }

  // Spec AG6: a lista de espera (entradas ativas e ofertadas e o indicador de horários recuperados)
  espera(): Observable<ListaDeEsperaOut> {
    return this.http.get<ListaDeEsperaOut>(`${BASE}/espera`);
  }

  incluirNaEspera(corpo: EntradaIn): Observable<EntradaDaEspera> {
    return this.http.post<EntradaDaEspera>(`${BASE}/espera`, corpo);
  }

  tirarDaEspera(id: number): Observable<void> {
    return this.http.delete<void>(`${BASE}/espera/${id}`);
  }

  hoje(): Observable<HojeNaAgenda> {
    return this.http.get<HojeNaAgenda>(`${BASE}/hoje`);
  }

  previa(corpo: PreviaIn): Observable<PreviaOut> {
    return this.http.post<PreviaOut>(`${BASE}/compromissos/previa`, corpo);
  }

  marcar(corpo: MarcacaoIn): Observable<CompromissoOut> {
    return this.http.post<CompromissoOut>(`${BASE}/compromissos`, corpo);
  }

  mover(id: number, corpo: MoverIn): Observable<CompromissoOut> {
    return this.http.post<CompromissoOut>(`${BASE}/compromissos/${id}/mover`, corpo);
  }

  cancelar(id: number, avisarContato: boolean): Observable<CancelarOut> {
    return this.http.post<CancelarOut>(`${BASE}/compromissos/${id}/cancelar`, { avisar_contato: avisarContato });
  }

  // aprovar, confirmar, atendido e falta: sem corpo, devolvem o compromisso
  acao(id: number, acao: 'aprovar' | 'confirmar' | 'atendido' | 'falta'): Observable<CompromissoOut> {
    return this.http.post<CompromissoOut>(`${BASE}/compromissos/${id}/${acao}`, {});
  }

  previaDoBloqueio(corpo: BloqueioIn): Observable<PreviaDoBloqueio> {
    return this.http.post<PreviaDoBloqueio>(`${BASE}/bloqueios/previa`, corpo);
  }

  bloquear(corpo: BloqueioIn): Observable<BloqueioOut> {
    return this.http.post<BloqueioOut>(`${BASE}/bloqueios`, corpo);
  }

  removerBloqueio(id: number): Observable<void> {
    return this.http.delete<void>(`${BASE}/bloqueios/${id}`);
  }
}
