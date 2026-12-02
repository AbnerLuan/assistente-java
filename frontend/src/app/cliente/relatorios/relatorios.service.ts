import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';

// Spec R: os relatórios do cliente. Só números agregados: nunca nome, telefone, procedimento nem trecho de conversa (D12).
export type TipoDoRelatorio =
  'teste_d3' | 'teste_d10' | 'teste_d20' | 'mensal' | 'periodo' | 'previa';

export interface ItemDoRelatorio {
  id: number;
  tipo: TipoDoRelatorio;
  titulo: string;
  desde: string;
  ate: string;
  emitido_em: string;
}

export interface ConteudoDoRelatorio {
  desde: string;
  ate: string;
  dias: number;
  // O texto fixo do marco do teste; null no mensal, no período livre e na prévia.
  abertura: string | null;
  numeros: {
    atendidas: number;
    fora_do_horario: number;
    fora_do_horario_respondidas: number;
    primeira_resposta_mediana_s: number | null;
    passadas_para_a_equipe: number;
    contatos_novos: number;
  };
  // null: o bloco não existe para o cliente (a tela o esconde, sem número inventado).
  retomadas: { enviadas: number; responderam: number } | null;
  proximos_passos: { pre_agendados: number; marcados: number } | null;
  // 7 (segunda a domingo) x 24 (hora): só contagens de mensagens recebidas.
  mapa_hora: number[][];
  // Só no dia 20 e na prévia (R3, D7), e só com a chave ligada; nos outros tipos nenhuma das duas chaves vem.
  // Sem a conta, o motivo diz por quê: sem_valor_medio (a tela convida a informar) ou sem_proximo_passo (o bloco some).
  conta_em_reais?: ContaEmReais;
  conta_em_reais_motivo?: 'sem_valor_medio' | 'sem_proximo_passo';
  // Spec AG8 (DAG8.5): só quando a função da agenda estava ligada; sem ela a chave nem vem e o relatório é o de sempre. Percentuais de 0 a 100.
  agenda?: {
    marcados: { ia: number; painel: number; grupo: number; total: number };
    fora_do_horario: { total: number; percentual: number | null; feriado: number; fim_de_semana: number; noite: number };
    faltas: { atendidos: number; faltas: number; taxa: number | null; sem_registro: number };
    recuperados_pela_espera: number;
  };
}

// A estimativa com o valor que a clínica informou: tudo em centavos inteiros.
export interface ContaEmReais {
  avaliacoes: number;
  valor_medio_centavos: number;
  total_centavos: number;
  fora_do_horario: number;
}

export interface ConfigDoRelatorio {
  valor_medio_centavos: number | null;
}

export interface RelatorioCompleto {
  // Prévia ao vivo: sem id e sem data de emissão.
  id: number | null;
  tipo: TipoDoRelatorio;
  titulo: string;
  desde: string;
  ate: string;
  emitido_em: string | null;
  versao_do_calculo: number;
  identidade: { nome_exibicao: string; tem_logo: boolean };
  conteudo: ConteudoDoRelatorio;
}

const URL = '/api/cliente/relatorios';

@Injectable({ providedIn: 'root' })
export class RelatoriosService {
  private readonly http = inject(HttpClient);

  listar(): Observable<ItemDoRelatorio[]> {
    return this.http.get<ItemDoRelatorio[]>(URL);
  }

  // Spec O, O7 (CAO7.3): sem número, todos os números do cliente; com número, só aquele
  previa(desde: string, ate: string, numeroId: number | null = null): Observable<RelatorioCompleto> {
    let params = new HttpParams().set('desde', desde).set('ate', ate);
    if (numeroId !== null) params = params.set('numero_id', String(numeroId));
    return this.http.get<RelatorioCompleto>(`${URL}/previa`, { params });
  }

  abrir(id: number): Observable<RelatorioCompleto> {
    return this.http.get<RelatorioCompleto>(`${URL}/${id}`);
  }

  emitir(desde: string, ate: string): Observable<RelatorioCompleto> {
    return this.http.post<RelatorioCompleto>(URL, { desde, ate });
  }

  config(): Observable<ConfigDoRelatorio> {
    return this.http.get<ConfigDoRelatorio>(`${URL}/config`);
  }

  salvarConfig(valorMedioCentavos: number): Observable<ConfigDoRelatorio> {
    return this.http.put<ConfigDoRelatorio>(`${URL}/config`, {
      valor_medio_centavos: valorMedioCentavos,
    });
  }
}
