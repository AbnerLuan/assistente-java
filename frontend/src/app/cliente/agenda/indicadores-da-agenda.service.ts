import { HttpClient, HttpContext, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, of, throwError } from 'rxjs';

// Spec AG8 (DAG8.4): os indicadores da agenda (GET /api/cliente/indicadores/agenda). Só números; os percentuais vêm com uma casa e nulos sem com o que dividir.
export interface PorOrigemDaAgenda {
  ia: number;
  painel: number;
  grupo: number;
  total: number;
}

export interface IndicadoresDaAgenda {
  periodo: { desde: string; ate: string; dias: number };
  marcados: PorOrigemDaAgenda;
  fora_do_horario: { total: number; percentual: number | null; feriado: number; fim_de_semana: number; noite: number };
  remarcados: PorOrigemDaAgenda;
  cancelados: PorOrigemDaAgenda;
  expirados: number;
  confirmacao: { pedidas: number; confirmadas: number; taxa: number | null };
  faltas: { atendidos: number; faltas: number; taxa: number | null; sem_registro: number };
  recuperados_pela_espera: number;
  ocupacao: { recurso_id: number; nome: string; minutos_de_expediente: number; minutos_ocupados: number; percentual: number | null }[];
}

@Injectable({ providedIn: 'root' })
export class IndicadoresDaAgendaService {
  private readonly http = inject(HttpClient);

  // O 404 (função da agenda desligada ou chave geral desligada) vira null: a seção some, sem erro. O 403 (sem permissão de ver indicadores) também.
  buscar(desde: string, ate: string, context?: HttpContext): Observable<IndicadoresDaAgenda | null> {
    const params = new HttpParams().set('desde', desde).set('ate', ate);
    return this.http.get<IndicadoresDaAgenda>('/api/cliente/indicadores/agenda', { params, context }).pipe(
      map((d): IndicadoresDaAgenda | null => d),
      catchError((e: unknown) =>
        e instanceof HttpErrorResponse && (e.status === 404 || e.status === 403) ? of(null) : throwError(() => e),
      ),
    );
  }
}
