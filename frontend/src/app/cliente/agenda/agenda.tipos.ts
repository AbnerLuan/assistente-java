import { HorarioDoCliente } from '../configurar.service';

// Spec AG2: os DTOs das rotas /api/cliente/agenda/... (snake_case, como o servidor manda).
export type ModoDaIa = 'marca' | 'sugere' | 'desligada';
export type TipoDeRecurso = 'profissional' | 'sala' | 'equipamento';

export interface AgendaDaConfiguracao {
  nome: string;
  fuso: string;
  expediente: HorarioDoCliente | null;
  ativa: boolean;
  ligada_em: string | null;
  modo_ia: ModoDaIa;
  antecedencia_min: number;
  horizonte_dias: number;
  passo_min: number;
  ofertas: number;
  max_futuros_por_contato: number;
  ia_altera_ate_horas: number;
  distribuicao: 'equilibrio' | 'prioridade';
  sugerir_apos_faltas: number | null;
  pendente_validade_min: number;
  confirmacao_ativa: boolean;
  confirmacao_hora: string;
  lembrete_min_antes: number | null;
  lista_de_espera: boolean;
  texto_confirmacao: string | null;
  texto_lembrete: string | null;
}

export interface RecursoDaAgenda {
  id: number;
  tipo: TipoDeRecurso;
  nome: string;
  expediente: HorarioDoCliente | null;
  ordem: number;
  ativo: boolean;
  compromissos_futuros: number;
}

export interface ServicoDaAgenda {
  id: number;
  nome: string;
  duracao_min: number;
  pausa_inicio_min: number | null;
  pausa_min: number | null;
  intervalo_depois_min: number;
  ia_pode_marcar: boolean;
  nota_para_ia: string | null;
  ativo: boolean;
  recurso_ids: number[];
  compromissos_futuros: number;
}

export interface ConfiguracaoDaAgendaOut {
  agenda: AgendaDaConfiguracao;
  recursos: RecursoDaAgenda[];
  servicos: ServicoDaAgenda[];
  fusos?: unknown[];
}

// Entradas: parciais; ativa e ligada_em não entram (ligar e desligar têm rota própria)
export type AgendaConfigIn = Partial<
  Omit<AgendaDaConfiguracao, 'ativa' | 'ligada_em'>
>;
export type RecursoDaAgendaIn = Partial<Omit<RecursoDaAgenda, 'id' | 'compromissos_futuros'>>;
export type ServicoDaAgendaIn = Partial<Omit<ServicoDaAgenda, 'id' | 'compromissos_futuros'>>;

export interface SituacaoDaAgenda {
  ativa: boolean;
  ligada_em: string | null;
}

export interface SugestaoDeServicos {
  nomes: string[];
  motivo: 'sem_servicos_na_base' | null;
}

// A lista de durações do serviço (minutos); fora dela vale "Outra" (5 a 480)
export const DURACOES_DO_SERVICO = [15, 20, 30, 40, 45, 50, 60, 75, 90, 120, 150, 180, 240];
export const DURACAO_MINIMA = 5;
export const DURACAO_MAXIMA = 480;
export const LIMITE_DO_NOME_DO_SERVICO = 80;
export const LIMITE_DO_NOME_DA_PESSOA = 60;
export const LIMITE_DA_NOTA = 200;
export const LIMITE_DE_PROFISSIONAIS = 20;
