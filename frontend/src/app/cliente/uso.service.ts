import { Injectable, computed, inject, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { catchError, of } from 'rxjs';

// Spec P, P3 (D9): o uso da IA no mês, sem dólar. A franquia só informa; quem bloqueia é o servidor.
export type SituacaoDoUso = 'normal' | 'alto' | 'no_limite';

export interface UsoDaIa {
  mes: string;
  respostas_da_ia: number;
  franquia: number | null;
  situacao: SituacaoDoUso;
}

export interface FaixaDoUso {
  tom: 'alerta' | 'erro';
  texto: string;
}

export const TEXTO_DO_USO_ALTO = 'Seu uso está alto este mês.';
export const TEXTO_DO_LIMITE =
  'A IA atingiu o limite do plano neste mês e está passando as conversas para a sua equipe. Fale com a gente.';

function valido(corpo: unknown): corpo is UsoDaIa {
  const u = corpo as Partial<UsoDaIa> | null;
  return (
    !!u &&
    typeof u === 'object' &&
    typeof u.respostas_da_ia === 'number' &&
    (u.situacao === 'normal' || u.situacao === 'alto' || u.situacao === 'no_limite')
  );
}

export function faixaDoUso(uso: UsoDaIa | null): FaixaDoUso | null {
  if (uso?.situacao === 'alto') return { tom: 'alerta', texto: TEXTO_DO_USO_ALTO };
  if (uso?.situacao === 'no_limite') return { tom: 'erro', texto: TEXTO_DO_LIMITE };
  return null;
}

// "2026-10" -> "outubro de 2026"
export function mesPorExtenso(mes: string): string {
  const m = /^(\d{4})-(\d{2})$/.exec(mes);
  if (!m) return mes;
  const nomes = [
    'janeiro',
    'fevereiro',
    'março',
    'abril',
    'maio',
    'junho',
    'julho',
    'agosto',
    'setembro',
    'outubro',
    'novembro',
    'dezembro',
  ];
  const nome = nomes[Number(m[2]) - 1];
  return nome ? `${nome} de ${m[1]}` : mes;
}

@Injectable({ providedIn: 'root' })
export class UsoService {
  private readonly http = inject(HttpClient);
  readonly uso = signal<UsoDaIa | null>(null);
  readonly falhou = signal(false);
  readonly faixa = computed(() => faixaDoUso(this.uso()));

  // Erro ou resposta estranha: nenhuma faixa e nenhum alarme (o uso é informação, nunca bloqueia a tela).
  carregar(): void {
    this.http
      .get<unknown>('/api/cliente/uso')
      .pipe(catchError(() => of(null)))
      .subscribe((corpo) => {
        this.falhou.set(!valido(corpo));
        this.uso.set(valido(corpo) ? corpo : null);
      });
  }

  limpar(): void {
    this.uso.set(null);
    this.falhou.set(false);
  }
}
