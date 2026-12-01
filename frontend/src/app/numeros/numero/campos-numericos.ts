import { ConfigAtendimento, ConfigAtendimentoAlteracao } from '../../core/api';
import { ChaveAjuda } from '../../shared/ajuda';

// Os campos inteiros da configuração do número, com os limites do servidor (ConfigIn em rotas.py).
export type CampoNumerico =
  | 'agrupamento_s'
  | 'carencia_s'
  | 'retorno_ia_min'
  | 'max_respostas_hora'
  | 'max_turnos_ia'
  | 'alerta_sem_resposta_min';

export interface DefinicaoCampo {
  campo: CampoNumerico;
  rotulo: string;
  min: number;
  max: number;
  ajuda: ChaveAjuda;
}

export const CAMPOS: Record<CampoNumerico, DefinicaoCampo> = {
  agrupamento_s: {
    campo: 'agrupamento_s',
    rotulo: 'Agrupar mensagens do cliente (segundos)',
    min: 2,
    max: 120,
    ajuda: 'atendimento.config.agrupamento',
  },
  carencia_s: {
    campo: 'carencia_s',
    rotulo: 'Carência antes da IA (segundos)',
    min: 0,
    max: 1800,
    ajuda: 'atendimento.config.carencia',
  },
  retorno_ia_min: {
    campo: 'retorno_ia_min',
    rotulo: 'Volta para a IA sem a equipe responder (minutos)',
    min: 1,
    max: 1440,
    ajuda: 'atendimento.config.retorno',
  },
  max_respostas_hora: {
    campo: 'max_respostas_hora',
    rotulo: 'Máximo de respostas da IA por hora',
    min: 1,
    max: 500,
    ajuda: 'atendimento.config.maxHora',
  },
  max_turnos_ia: {
    campo: 'max_turnos_ia',
    rotulo: 'Máximo de respostas seguidas da IA',
    min: 2,
    max: 50,
    ajuda: 'atendimento.config.maxTurnos',
  },
  alerta_sem_resposta_min: {
    campo: 'alerta_sem_resposta_min',
    rotulo: 'Avisar de novo sem resposta (minutos)',
    min: 1,
    max: 240,
    ajuda: 'atendimento.config.alerta',
  },
};

export function textoDoCampo(config: ConfigAtendimento, campo: CampoNumerico): string {
  return String(config[campo]);
}

export function campoInvalido(valor: string, def: DefinicaoCampo): boolean {
  const v = valor.trim();
  return !/^\d{1,4}$/.test(v) || Number(v) < def.min || Number(v) > def.max;
}

// Os campos que mudaram em relação ao salvo, já como número.
export function mudancasNumericas(
  campos: DefinicaoCampo[],
  valores: Record<string, string>,
  atual: ConfigAtendimento | null,
): ConfigAtendimentoAlteracao {
  const saida: ConfigAtendimentoAlteracao = {};
  for (const { campo } of campos) {
    const valor = Number(valores[campo].trim());
    if (valor !== atual?.[campo]) saida[campo] = valor;
  }
  return saida;
}
