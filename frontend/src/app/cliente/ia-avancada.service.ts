import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

// Spec I3: o bloco "IA (avançado)" da ficha, aberto pela equipe no "Ver como" do cliente (editar). As rotas são as do número; só a equipe as alcança (o cliente recebe 403).
export interface DiferencaDoModelo {
  campo: 'ia_instrucoes' | 'ia_base' | 'mensagem_transferencia' | 'retomada';
  // "atualiza": o cliente não mexeu, o Aplicar troca; "mantem": o cliente escreveu o dele, o Aplicar deixa como está
  situacao: 'atualiza' | 'mantem';
  antes: unknown;
  depois: unknown;
}

export interface AgenteDoNumero {
  numero_id: number;
  segmento: string | null;
  nome_do_modelo: string | null;
  versao_do_cliente: number | null;
  versao_publicada: number | null;
  atualizacao: { de: number; para: number; diferencas: DiferencaDoModelo[] } | null;
  ajustes: { proprios: Record<string, unknown>; padrao: Record<string, unknown> };
  historico: { quando: string; quem: string; acao: string }[];
}

export interface AplicacaoDoModeloNova {
  atualizados: string[];
  mantidos: string[];
  versao: number;
}

export interface ConfigDaIa {
  ia_instrucoes: string | null;
  ia_base: string | null;
  // Spec U14: falso onde o Configurar a IA é a fonte (o servidor recusa gravar por aqui)
  ia_editavel_aqui?: boolean;
}

export interface PreviaDoContexto {
  regras_fixas_versao: number;
  segmento: string | null;
  segmento_versao: number | null;
  system: { type?: string; text?: string }[];
}

@Injectable({ providedIn: 'root' })
export class IaAvancadaService {
  private readonly http = inject(HttpClient);

  agente(numeroId: number): Observable<AgenteDoNumero> {
    return this.http.get<AgenteDoNumero>(`/api/atendimento/numeros/${numeroId}/agente`);
  }

  aplicar(numeroId: number, para: number): Observable<AplicacaoDoModeloNova> {
    return this.http.post<AplicacaoDoModeloNova>(
      `/api/atendimento/numeros/${numeroId}/agente/aplicar`,
      { para },
    );
  }

  config(numeroId: number): Observable<ConfigDaIa> {
    return this.http.get<ConfigDaIa>(`/api/atendimento/numeros/${numeroId}/config`);
  }

  // A mesma rota e a mesma validação da configuração do número (a que o painel do cliente usa por trás)
  gravarTextos(numeroId: number, corpo: ConfigDaIa): Observable<ConfigDaIa> {
    return this.http.put<ConfigDaIa>(`/api/atendimento/numeros/${numeroId}/config`, corpo);
  }

  previa(numeroId: number): Observable<PreviaDoContexto> {
    return this.http.get<PreviaDoContexto>(`/api/atendimento/numeros/${numeroId}/contexto`);
  }
}
