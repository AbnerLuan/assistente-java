import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpContext, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { NivelLog, OrigensLogs, PaginaLogs } from '../core/api';

// Spec 30: os logs do servidor (GET /api/logs). Só quem tem a função "logs" (ou o dono) chega a estas rotas.
export type NivelMinimo = 'INFO' | 'WARNING' | 'ERROR';
export type PeriodoLog = '1h' | '24h' | '7d' | 'intervalo';

// "Atualizar sozinho": a cada 10 s, pausado com a aba oculta.
export const INTERVALO_LOGS_MS = 10_000;
// Cópias das regras do servidor (rotas.py, registro_logs.py)
export const LIMITES_LOGS = { pagina: 200, paginaMax: 500, busca: 200, dias: 7 } as const;

export const NIVEIS_MINIMOS: { valor: NivelMinimo; rotulo: string }[] = [
  { valor: 'INFO', rotulo: 'Informação e acima' },
  { valor: 'WARNING', rotulo: 'Aviso e acima' },
  { valor: 'ERROR', rotulo: 'Só erros' },
];

export const PERIODOS: { valor: PeriodoLog; rotulo: string }[] = [
  { valor: '1h', rotulo: 'Última hora' },
  { valor: '24h', rotulo: '24 horas' },
  { valor: '7d', rotulo: '7 dias' },
  { valor: 'intervalo', rotulo: 'Intervalo' },
];

export const ROTULO_NIVEL: Record<NivelLog, string> = {
  INFO: 'Informação',
  WARNING: 'Aviso',
  ERROR: 'Erro',
  CRITICAL: 'Crítico',
};

export const ICONE_NIVEL: Record<NivelLog, string> = {
  INFO: 'pi-info-circle',
  WARNING: 'pi-exclamation-triangle',
  ERROR: 'pi-times-circle',
  CRITICAL: 'pi-ban',
};

export const TAG_NIVEL: Record<NivelLog, string> = {
  INFO: 'otz-tag--neutra',
  WARNING: 'otz-tag--andamento',
  ERROR: 'otz-tag--erro',
  CRITICAL: 'otz-tag--erro',
};

export interface FiltroLogs {
  nivel: NivelMinimo;
  origem: string;
  busca: string;
  periodo: PeriodoLog;
  // Só no período "intervalo": data e hora como o campo datetime-local entrega (hora do servidor, a das linhas)
  desde: string;
  ate: string;
  // Spec O, O6: só no Administração › Logs, para a equipe: os registros de um cliente, pela rota da equipe com o cliente no caminho (na ficha o campo não existe: o cliente é o do acesso). Nulo = todos
  clienteId?: number | null;
}

// Spec O, O6: o que muda quando os logs são lidos pela ficha de um cliente: o token do acesso da equipe a ele (F4); o servidor então devolve só as linhas desse cliente
export interface OpcoesDaLeituraDeLogs {
  context?: HttpContext;
}

export const FILTRO_PADRAO: FiltroLogs = {
  nivel: 'INFO',
  origem: '',
  busca: '',
  periodo: '24h',
  desde: '',
  ate: '',
};

const HORAS: Record<Exclude<PeriodoLog, 'intervalo'>, number> = { '1h': 1, '24h': 24, '7d': 24 * 7 };

// O servidor entende um instante com fuso (vira a hora dele); o período relativo não depende do fuso do navegador.
export function inicioDoPeriodo(periodo: Exclude<PeriodoLog, 'intervalo'>, agora: number = Date.now()): string {
  return new Date(agora - HORAS[periodo] * 3_600_000).toISOString();
}

// Spec 40, D3: o nome do módulo que escreveu o log, em palavras; o nome técnico vai no title. Módulo
// desconhecido aparece como veio.
const ORIGENS: [string, string][] = [
  ['assistente', 'Sistema'],
  ['modulos.atendimento.envio_massa', 'Envio em massa'],
  ['modulos.atendimento.gateway', 'Sistema da empresa'],
  ['modulos.atendimento.endpoint', 'Sistema da empresa'],
  ['modulos.atendimento.envio', 'Envio em massa'],
  ['modulos.atendimento.nuvem', 'IA na nuvem'],
  ['modulos.atendimento.tarefas', 'Tarefas do atendimento'],
  ['modulos.atendimento.transferencia', 'Transferência para colaborador'],
  ['modulos.atendimento', 'Atendimento'],
  ['roteamento', 'Roteamento das mensagens'],
  ['whatsapp', 'WhatsApp'],
  ['canal', 'Canal do WhatsApp'],
  ['evolution_admin', 'Conexão dos números'],
  ['numeros', 'Números'],
  ['agenda', 'Agenda'],
  ['central', 'Central'],
  ['agentes', 'Agentes'],
  ['custos', 'Custos'],
  ['registro_logs', 'Registro de logs'],
  ['rotas', 'Painel (API)'],
  ['main', 'Servidor'],
  ['uvicorn', 'Servidor web'],
  ['anthropic', 'IA (Anthropic)'],
  ['httpx', 'Chamadas externas'],
  ['httpcore', 'Chamadas externas'],
];

export function rotuloDaOrigem(origem: string): string {
  // O prefixo mais longo vence ("envio_massa" antes de "envio")
  const achado = [...ORIGENS]
    .sort((a, b) => b[0].length - a[0].length)
    .find(([prefixo]) => origem === prefixo || origem.startsWith(prefixo + '.'));
  return achado ? achado[1] : origem;
}

@Injectable({ providedIn: 'root' })
export class LogsService {
  private readonly http = inject(HttpClient);

  pagina(
    filtro: FiltroLogs,
    antesDe: number | null = null,
    limite: number = LIMITES_LOGS.pagina,
    automatica = false,
    opcoes: OpcoesDaLeituraDeLogs = {},
  ): Observable<PaginaLogs> {
    let params = new HttpParams().set('nivel', filtro.nivel).set('limite', String(limite));
    if (filtro.origem) params = params.set('origem', filtro.origem);
    const busca = filtro.busca.trim();
    if (busca) params = params.set('busca', busca);
    if (filtro.periodo === 'intervalo') {
      if (filtro.desde) params = params.set('desde', filtro.desde);
      if (filtro.ate) params = params.set('ate', filtro.ate);
    } else {
      params = params.set('desde', inicioDoPeriodo(filtro.periodo));
    }
    if (antesDe !== null) params = params.set('antes_de', String(antesDe));
    // Consulta do "Atualizar sozinho": o servidor não a grava na auditoria
    if (automatica) params = params.set('auto', '1');
    // Spec O, O6: o cliente escolhido vai no caminho da rota da equipe, nunca como parâmetro (o contrato não tem parâmetro de cliente)
    const url = filtro.clienteId ? `/api/equipe/clientes/${filtro.clienteId}/logs` : '/api/logs';
    return this.http.get<PaginaLogs>(url, { params, ...opcoes });
  }

  origens(opcoes: OpcoesDaLeituraDeLogs = {}): Observable<OrigensLogs> {
    return this.http.get<OrigensLogs>('/api/logs/origens', opcoes);
  }
}
