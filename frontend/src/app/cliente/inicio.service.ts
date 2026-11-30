import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';

// Spec P, D7: os números da promessa (GET /api/cliente/inicio). Só números: nunca telefone, nome de contato nem identificador.
export interface NumerosDoPeriodo {
  atendidas: number;
  // null só quando nenhum número ativo do cliente tem horário configurado (sem horário, tudo contaria como fora); a conta considera só os números com horário
  fora_do_horario: number | null;
  primeira_resposta_mediana_s: number | null;
}

export interface InicioDoCliente extends NumerosDoPeriodo {
  periodo: { desde: string; ate: string };
  esperando_agora: number;
  sem_resposta_agora: number;
  passadas_para_a_equipe: number;
  anterior: NumerosDoPeriodo;
  // Ficam null até o bloco "atendimento que vende": a tela esconde o cartão, sem número inventado (W1, D7).
  retomadas: { enviadas: number; responderam: number } | null;
  proximos_passos: { pre_agendados: number; marcados: number } | null;
}

export type DiasDoInicio = 7 | 30;

// O Início se atualiza neste intervalo (como a Visão geral da equipe).
export const INTERVALO_INICIO_MS = 60_000;

@Injectable({ providedIn: 'root' })
export class InicioService {
  private readonly http = inject(HttpClient);

  // Spec O, O7 (CAO7.3): sem número, a soma de todos os números do cliente; com número, só aquele
  carregar(dias: DiasDoInicio, numeroId: number | null = null): Observable<InicioDoCliente> {
    let params = new HttpParams().set('dias', String(dias));
    if (numeroId !== null) params = params.set('numero_id', String(numeroId));
    return this.http.get<InicioDoCliente>('/api/cliente/inicio', { params });
  }
}
