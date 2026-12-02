import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

// Spec I2: Configurações › IA. As rotas são só da equipe; gravar e publicar, só do administrador (o servidor responde 403 "administrador").
export interface VersaoPublicada {
  versao: number;
  publicado_em: string;
  publicado_por: string | null;
  motivo: string;
  tamanho?: number;
  texto?: string;
}

export interface RegrasFixas {
  publicada: VersaoPublicada & { texto: string };
  rascunho: { texto: string; base_versao: number | null; atualizado_em: string; atualizado_por: string | null } | null;
  pode_publicar: boolean;
  texto_max: number;
}

export interface SecaoDeBase {
  chave: string;
  titulo: string;
  texto: string;
}

export interface Retomada {
  apos_dias: number;
  texto: string;
}

export interface ModeloEmEdicao {
  nome: string;
  regras: string;
  instrucoes: string;
  base_secoes: SecaoDeBase[];
  retomadas: Retomada[];
  mensagem_transferencia: string;
  ajustes: Record<string, string | number>;
}

export type ModeloPublicado = ModeloEmEdicao & VersaoPublicada;

export interface SegmentoNaLista {
  segmento: string;
  nome: string | null;
  versao: number | null;
  com_rascunho: boolean;
  clientes: number;
  numeros: number;
}

export interface SegmentoDaEquipe {
  segmento: string;
  publicada: ModeloPublicado | null;
  rascunho: (ModeloEmEdicao & { base_versao: number | null; atualizado_em: string; atualizado_por: string | null }) | null;
  uso: { clientes: number; numeros: number };
  pode_publicar: boolean;
  texto_max: number;
}

export interface CampoDeAjuste {
  chave: string;
  rotulo: string;
  explicacao: string;
  tipo: 'modelo' | 'decimal' | 'inteiro';
  minimo: number | null;
  maximo: number | null;
  padrao: string | number;
}

export interface AjustesPadrao {
  publicada: VersaoPublicada | null;
  valores: Record<string, string | number>;
  campos: CampoDeAjuste[];
  modelos: { id: string; nome: string }[];
  historico: (VersaoPublicada & { ajustes: Record<string, string | number> })[];
  pode_publicar: boolean;
}

export interface PreviaDoContexto {
  system: { type: string; text: string }[];
}

const BASE = '/api/equipe/ia';

@Injectable({ providedIn: 'root' })
export class ConfiguracoesDaIaService {
  private readonly http = inject(HttpClient);

  static caminhoDasRegras(): string {
    return `${BASE}/regras-fixas`;
  }

  static caminhoDasRegrasDaAgenda(): string {
    return `${BASE}/regras-da-agenda`;
  }

  static caminhoDoSegmento(segmento: string): string {
    return `${BASE}/segmentos/${encodeURIComponent(segmento)}`;
  }

  regras(): Observable<RegrasFixas> {
    return this.http.get<RegrasFixas>(`${BASE}/regras-fixas`);
  }

  regrasDaAgenda(): Observable<RegrasFixas> {
    return this.http.get<RegrasFixas>(ConfiguracoesDaIaService.caminhoDasRegrasDaAgenda());
  }

  segmentos(): Observable<SegmentoNaLista[]> {
    return this.http.get<SegmentoNaLista[]>(`${BASE}/segmentos`);
  }

  segmento(segmento: string): Observable<SegmentoDaEquipe> {
    return this.http.get<SegmentoDaEquipe>(ConfiguracoesDaIaService.caminhoDoSegmento(segmento));
  }

  ajustes(): Observable<AjustesPadrao> {
    return this.http.get<AjustesPadrao>(`${BASE}/ajustes-padrao`);
  }

  publicarAjustes(corpo: { ajustes: Record<string, string | number>; motivo: string }): Observable<AjustesPadrao> {
    return this.http.put<AjustesPadrao>(`${BASE}/ajustes-padrao`, corpo);
  }

  // As operações iguais nas regras fixas e no modelo de um segmento: `caminho` é o de uma das duas funções estáticas acima.
  salvarRascunho<T>(caminho: string, corpo: object): Observable<T> {
    return this.http.put<T>(`${caminho}/rascunho`, corpo);
  }

  descartarRascunho(caminho: string): Observable<void> {
    return this.http.delete<void>(`${caminho}/rascunho`);
  }

  previa(caminho: string, corpo: object): Observable<PreviaDoContexto> {
    return this.http.post<PreviaDoContexto>(`${caminho}/previa`, corpo);
  }

  publicar(caminho: string, corpo: object): Observable<{ versao: number }> {
    return this.http.post<{ versao: number }>(`${caminho}/publicar`, corpo);
  }

  versoes(caminho: string): Observable<VersaoPublicada[]> {
    return this.http.get<VersaoPublicada[]>(`${caminho}/versoes`);
  }

  versao<T>(caminho: string, versao: number): Observable<T> {
    return this.http.get<T>(`${caminho}/versoes/${versao}`);
  }

  voltar(caminho: string, versao: number, corpo: { motivo: string; confirmar_texto_pendente?: boolean }): Observable<{ versao: number }> {
    return this.http.post<{ versao: number }>(`${caminho}/versoes/${versao}/voltar`, corpo);
  }
}
